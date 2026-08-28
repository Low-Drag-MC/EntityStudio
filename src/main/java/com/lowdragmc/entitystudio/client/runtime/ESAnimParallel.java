package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;

import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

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
 * <p>Minecraft's client tick runs <b>on the render thread</b>. So for as long as this method has not
 * returned, nothing is mutating client-side entities, levels or blocks: a worker reading an entity's
 * position or a mover's state cannot be racing the writer, because the writer is the thread blocked
 * in here. A fire-and-forget version that collected results next frame would lose exactly that, and
 * would lose it silently.
 *
 * <p>That is also why this is a fork-join and not a queue: the poses have to be finished before
 * anything draws them, and the drawing is a few hundred microseconds later on this same thread.
 *
 * <h2>The pool</h2>
 *
 * <p>Its own, rather than {@code Util.backgroundExecutor()}: that one is shared with chunk
 * serialisation, texture loading and whatever else, and a frame that blocks on a queue behind a
 * multi-second task would be a stutter with no visible cause. Sized to leave the render thread a
 * core of its own, and it takes a slice itself rather than waiting idle.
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
    @org.jetbrains.annotations.Nullable
    private static ForkJoinPool pool;
    /** One complaint per session: work that throws does it for every entity, every frame. */
    private static boolean reported;

    private ESAnimParallel() {
    }

    public static boolean enabled() {
        return enabled;
    }

    /**
     * Turns parallel evaluation off (or back on) — for the benchmark's before/after, and as the first
     * thing to try when an add-on's component turns out not to honour the contract.
     */
    public static void setEnabled(boolean value) {
        enabled = value;
    }

    /** How many threads are available besides the caller's. 0 means everything runs inline. */
    public static int workerCount() {
        return enabled ? poolOf().getParallelism() : 0;
    }

    private static ForkJoinPool poolOf() {
        ForkJoinPool current = pool;
        if (current == null) {
            // one core left for the render thread, which is about to be blocked here but still has
            // the rest of the frame to draw
            int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
            current = new ForkJoinPool(threads, forkJoinPool -> {
                var thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(forkJoinPool);
                thread.setName("es-anim-" + thread.getPoolIndex());
                // daemon so a hung evaluation can never keep the game from closing
                thread.setDaemon(true);
                return thread;
            }, null, false);
            pool = current;
        }
        return current;
    }

    /**
     * Runs {@link ESComponent#evaluateFrame()} on every component in {@code work}, and does not
     * return until all of them have finished.
     *
     * <p>The list is consumed but not cleared — the caller owns it and reuses it, so that a crowd
     * does not allocate a new one sixty times a second.
     *
     * @return how many threads shared the work, including the caller's — 1 means it ran inline
     */
    public static int run(List<ESComponent> work) {
        int size = work.size();
        if (size == 0) {
            return 1;
        }
        if (!enabled || size < MIN_PER_SLICE * 2) {
            runRange(work, 0, size);
            return 1;
        }
        ForkJoinPool workers = poolOf();
        int slices = Math.min(workers.getParallelism() + 1, size / MIN_PER_SLICE);
        if (slices <= 1) {
            runRange(work, 0, size);
            return 1;
        }
        ForkJoinTask<?>[] submitted = new ForkJoinTask<?>[slices - 1];
        for (int slice = 1; slice < slices; slice++) {
            int from = size * slice / slices;
            int to = size * (slice + 1) / slices;
            submitted[slice - 1] = workers.submit(() -> runRange(work, from, to));
        }
        // the caller takes the first slice instead of blocking straight away: at four cores that is
        // a quarter of the work that would otherwise be waiting on the other three
        runRange(work, 0, size / slices);
        for (ForkJoinTask<?> task : submitted) {
            // quietly: runRange already caught anything the components threw, so a failure here is
            // the pool itself, and taking the frame down over it helps nobody
            task.quietlyJoin();
        }
        return slices;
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
