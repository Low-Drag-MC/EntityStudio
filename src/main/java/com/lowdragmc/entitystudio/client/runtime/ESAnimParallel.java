package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * <b>Runs the worker half of a frame on more than one core</b> — Unreal's
 * {@code ParallelAnimationEvaluation}, with the same shape and the same boundary.
 *
 * <p>At 1726 entities the frame pass was 6.17 ms on one thread while every other core sat idle. What
 * makes it splittable is not that animation is magically thread-safe — it is not, and assuming so is
 * how this goes wrong — but that the work was <b>separated</b> first: everything that reads the world
 * or touches structure shared between entities happens in {@link ESComponent#updateFrame}, and only
 * what is provably per-entity is handed here. See {@link ESComponent#evaluateFrame()} for the
 * contract and {@code AnimGraphInstance.runEventGraphs} for the piece that could not cross.
 *
 * <h2>⚠️ Why joining inside the frame is what makes this safe</h2>
 *
 * <p>Minecraft's client tick runs <b>on the render thread</b>, and it has already run by the time the
 * frame pass starts ({@code Minecraft.runTick:1167} against {@code fireRenderFramePre:1199}). So for
 * the whole of the render, nothing is mutating client-side entities, levels or blocks: a worker
 * reading an entity's position cannot be racing the writer, because the writer is this thread and it
 * is busy drawing. What must not happen is work outliving the frame — the next tick would then be
 * writing what a worker is still reading — which is what {@link #await()} at every pose reader, and
 * the backstop in {@code ESFrameDriver}, are for.
 *
 * <p>⚠️ It is therefore <b>not</b> a blocking fork-join any more. {@link #submit} starts the work and
 * returns, the render thread goes off to draw the sky and the opaque terrain, and the first thing to
 * want a pose waits. On the measured scene that hid most of the remaining cost behind chunk draws.
 *
 * <h2>The pool</h2>
 *
 * <p>Its own, rather than {@code Util.backgroundExecutor()}: that one is shared with chunk
 * serialisation, texture loading and whatever else, and a frame that blocks on a queue behind a
 * multi-second task would be a stutter with no visible cause.
 *
 * <p>⚠️ <b>A fixed pool with its threads already started, not a {@code ForkJoinPool}.</b> A
 * fork-join pool creates workers on demand and hands a submission to whichever one is awake; with
 * five milliseconds of work split eight ways it ran <b>all of it on one thread</b>, repeatably — and
 * a recursive split, which is the shape fork-join is meant for, made no difference. The submitter
 * blocks immediately, so nothing was ever active enough to signal the other seven awake. This is a
 * flat parallel-for over independent items, which has nothing for work stealing to do anyway, so a
 * pool that simply has N threads already waiting is both simpler and the one that actually spreads.
 * ⚠️ It went unnoticed for a whole round of measurements because a pool that silently uses one
 * thread still produces correct poses — only the numbers were wrong.
 *
 * <p>⚠️ <b>Deliberately far smaller than the machine</b> — see {@link #setWorkerCount}. The caller
 * takes a slice itself rather than waiting idle.
 */
public final class ESAnimParallel {

    /**
     * Below this many components, one thread is faster than the hand-off.
     *
     * <p>Not a tuned number so much as a floor: a handful of entities is the ordinary case (a player
     * and two pigs), the whole point of this is crowds, and paying pool latency to split six items
     * would make the common case worse to make the rare case better.
     */
    private static final int MIN_PER_SLICE = 16;

    private static volatile boolean enabled = true;

    static {
        // ⚠️ Pushed rather than defaulted on both sides. The Event Graph half lives in `runtime`,
        // which a dedicated server loads and which has no frame pass at all, so its own default has
        // to be "no" — and two independent defaults that have to agree is exactly how a switch ends
        // up half on. This class is loaded by the frame driver's first `enabled()`, before anything
        // has asked a runner whether it is ready.
        com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.setWorkerExecutionAllowed(enabled);
    }

    @org.jetbrains.annotations.Nullable
    private static ThreadPoolExecutor pool;
    /** One complaint per session: work that throws does it for every entity, every frame. */
    private static boolean reported;

    private ESAnimParallel() {}

    public static boolean enabled() {
        return enabled;
    }

    /**
     * Turns parallel evaluation off (or back on) — for the benchmark's before/after, and as the first
     * thing to try when an add-on's component turns out not to honour the contract.
     */
    public static void setEnabled(boolean value) {
        enabled = value;
        // the Event Graph half only leaves the render thread when there is a worker to leave it for,
        // because getting it there means sealing a structure that is otherwise free to grow
        com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.setWorkerExecutionAllowed(value);
    }

    /** How many threads are available besides the caller's. 0 means everything runs inline. */
    public static int workerCount() {
        return enabled ? poolOf().getCorePoolSize() : 0;
    }

    /** 0 = choose from the core count. See {@link #setWorkerCount}. */
    private static volatile int requestedWorkers;

    /**
     * How many worker threads to use, or 0 to choose automatically.
     *
     * <p><b>This is a knob because the right answer moved twice while it was being measured.</b> On a
     * 24-core machine, 1510 subjects (frame cost = pass + wait, fps beside it):
     *
     * <pre>
     *   2 threads → 2.73 ms,  91 fps
     *   4 threads → 1.95 ms, 104 fps
     *   8 threads → 1.73 ms, 102 fps
     *  16 threads → 1.48 ms, 107 fps
     * </pre>
     *
     * <p>So it flattens after about four, and going wider is not the problem it first looked like.
     * ⚠️ An earlier sweep said a wide pool was <i>much</i> worse — that measurement was of a
     * {@code ForkJoinPool} that was not distributing the work at all, and the lesson from it is about
     * the pool implementation rather than about thread counts. Eight is the default because it is on
     * the flat part with the smallest footprint; the work is memory-bound, so the returns past it are
     * small and the cores are worth more to the render and chunk threads.
     */
    public static void setWorkerCount(int count) {
        if (count != requestedWorkers) {
            requestedWorkers = count;
            ThreadPoolExecutor old = pool;
            pool = null;
            if (old != null) {
                old.shutdown();
            }
        }
    }

    private static ThreadPoolExecutor poolOf() {
        ThreadPoolExecutor current = pool;
        if (current == null) {
            int requested = requestedWorkers;
            // Half the machine, capped at eight — on the flat part of the sweep in setWorkerCount,
            // and the smallest count that is on it.
            int threads =
                    requested > 0 ? requested : Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8);
            final int[] index = {0};
            current = new ThreadPoolExecutor(
                    threads, threads, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), runnable -> {
                        var thread = new Thread(runnable, "es-anim-" + index[0]++);
                        // daemon so a hung evaluation can never keep the game from closing
                        thread.setDaemon(true);
                        return thread;
                    });
            // ⚠️ Started now, not on first use. A pool that grows lazily gives the first frames to
            // whichever thread exists at that moment, and the first frames of a crowd appearing are
            // exactly the ones that need the help.
            current.prestartAllCoreThreads();
            pool = current;
        }
        return current;
    }

    /** In flight between {@link #submit} and {@link #await}; null when nothing is outstanding. */
    @org.jetbrains.annotations.Nullable
    private static Future<?>[] inFlight;

    /**
     * Starts the work and <b>returns before it has finished</b>. Pair with {@link #await}.
     *
     * <h2>⚠️ Why it is safe to let the render thread walk away</h2>
     *
     * <p>Look at where this is called from. {@code Minecraft.runTick} processes network tasks
     * ({@code :1161}), then runs the client tick ({@code :1167}), and only then fires
     * {@code RenderFrameEvent.Pre} ({@code :1199}) and renders ({@code :1201}). <b>Every write to the
     * client world has already happened</b> by the time this is called, and the next one cannot start
     * until the render thread comes back round to {@code runTick}. So the workers have the world to
     * themselves for the whole of the render, not merely for the length of a blocking call.
     *
     * <p>And there is real work in between. {@code LevelRenderer.renderLevel} draws the sky
     * ({@code :964}) and all three opaque terrain layers ({@code :972–976}) before it touches the
     * first entity ({@code :1041}) — several milliseconds of chunk draws that used to happen
     * <i>after</i> the render thread had finished waiting for poses nobody had asked for yet.
     *
     * <p>Unreal does the same thing for the same reason: it kicks
     * {@code ParallelAnimationEvaluationTask} off and calls
     * {@code CompleteParallelAnimationEvaluation} when the pose is actually needed, rather than at
     * the point it was requested.
     *
     * @return how many slices the work was split into; 1 means it ran inline and there is nothing to
     *         await
     */
    public static int submit(List<ESComponent> work) {
        int size = work.size();
        if (size == 0) {
            return 1;
        }
        if (!enabled || size < MIN_PER_SLICE * 2) {
            runRange(work, 0, size);
            return 1;
        }
        ExecutorService workers = poolOf();
        int parallelism = poolOf().getCorePoolSize();
        int slices = Math.min(parallelism, size / MIN_PER_SLICE);
        if (slices <= 1) {
            runRange(work, 0, size);
            return 1;
        }
        // Contiguous slices, one per thread. Even by count rather than by cost — a subject at full
        // rate does three times the work of one being throttled — but they are interleaved in the
        // list by entity, not sorted by rate, so the imbalance averages out across a crowd.
        Future<?>[] submitted = new Future<?>[slices];
        for (int slice = 0; slice < slices; slice++) {
            int from = size * slice / slices;
            int to = size * (slice + 1) / slices;
            submitted[slice] = workers.submit(() -> runRange(work, from, to));
        }
        inFlight = submitted;
        return slices;
    }

    /**
     * Blocks until everything {@link #submit} started has finished. Idempotent, and free when there
     * is nothing outstanding — which is the common case, since it is called defensively from
     * everywhere a pose can be read.
     *
     * <p><b>Every reader of a pose must go through here first</b>, and it is deliberately cheap
     * rather than clever: one null check. The alternative — remembering which call sites can see a
     * half-written pose — is the sort of thing that is right until somebody adds a call site.
     *
     * <p>In practice there are four: {@code ESMountRenderer.drawMounts}, which covers every draw of
     * every tree including {@code StudioEntity}'s own renderer; {@code ColliderOutlines.render}, the
     * F3+B pass, which runs at {@code AFTER_ENTITIES} and reads collider placements and physics chains
     * on a frame that may have drawn no mount at all; {@code ESCameraDriver}, which places a prefab's
     * camera inside {@code Camera.setup}, before any of those; and the backstop in
     * {@code ESFrameDriver} for the frame where nothing drew anything. Which gives the invariant
     * anything else can rely on: <b>whenever the render thread is not inside
     * {@code gameRenderer.render}, no work is outstanding</b> — so a test step or an editor panel
     * reading a pose between frames does not have to know any of this exists.
     */
    public static void await() {
        Future<?>[] tasks = inFlight;
        if (tasks == null) {
            return;
        }
        inFlight = null;
        long started = com.lowdragmc.entitystudio.runtime.StudioProfiler.begin();
        for (Future<?> task : tasks) {
            try {
                task.get();
            } catch (Exception e) {
                // runRange already caught anything the components threw, so a failure here is the
                // pool itself, and taking the frame down over it helps nobody
                Thread.currentThread().interrupt();
            }
        }
        com.lowdragmc.entitystudio.runtime.StudioProfiler.endWait(started);
    }

    /**
     * One thread's share.
     *
     * <p>⚠️ Each component is guarded on its own. A single blueprint that throws must not take the
     * rest of the slice with it — the entities after it in the list would freeze in whatever pose
     * they were in, which looks like a rendering bug and is nothing of the kind.
     */
    private static void runRange(List<ESComponent> work, int from, int to) {
        for (int i = from; i < to; i++) {
            try {
                work.get(i).evaluateFrame();
            } catch (Exception e) {
                if (!reported) {
                    reported = true;
                    EntityStudio.LOGGER.warn("frame evaluation threw on {}", work.get(i), e);
                }
            }
        }
    }
}
