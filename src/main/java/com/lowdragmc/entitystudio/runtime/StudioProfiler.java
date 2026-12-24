package com.lowdragmc.entitystudio.runtime;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.Nullable;

/**
 * What EntityStudio costs, on both of its clocks.
 *
 * <p>Exists before any optimisation does, on purpose. Every item in doc 08 §2–§4 has a real price —
 * a custom vertex format to maintain, a second render path to keep working under Sodium, an SSBO
 * layout to get right — and picking which to pay for from intuition is how projects optimise the
 * wrong half.
 *
 * <p>Two clocks: the frame (evaluate, skin, submit; client only) and the tick — the component pump, which is the
 * entire server-side cost of this mod. One class rather than two because they answer one question, "what does this
 * mod cost", and a second profiler would be a second thing to start, stop and forget.
 *
 * <p>The tick half is per side. A single-player game runs the integrated server and the client in one process on two
 * threads, both pumping trees: shared accumulators would lose updates and report a number that is neither side's.
 * Separate ones cost nothing and answer the question a dedicated server has: what do I pay, with no rendering at all.
 *
 * <p>Each side's counters are written by one thread and read by another, with no synchronisation. Only one thread
 * ever writes a given set, so nothing is lost or torn — but the reader has no happens-before edge, so a sample can be
 * a few writes behind. Right for a profiler, wrong for anything a decision depends on: making these volatile would
 * put a store barrier in the pump, which is the very thing being measured.
 *
 * <p>Costs nothing when disabled: one volatile read on each boundary.
 */
public final class StudioProfiler {

    /**
     * One window of the frame clock, already averaged per frame. Client only — a server has none.
     *
     * <p>Which are wall clock and which are work: {@link #totalMsPerFrame()} is the cost —
     * {@code pass + wait + skin + submit}, all of it measured on the render thread. {@code pass} alone is not: the frame
     * pass starts its workers and walks away, so quoting it would report the deferral as if it were a saving.
     * {@code wait} is what the deferral did not hide.
     *
     * <p>Everything else is summed across whatever threads did the work, so with parallel evaluation
     * on, {@code prep + eval} exceeds the wall clock — by design, and by roughly the factor the
     * parallelism achieved. Reporting only that sum would make the parallel version look slower
     * than the serial one it beats.
     *
     * @param prepMsPerFrame  the render-thread half: asset resolution, layer upkeep, and the Event
     *                        Graph. {@code eventMsPerFrame} is a slice of this
     * @param evalMsPerFrame  advancing the pose graph and producing a pose
     * @param poseMsPerFrame  a slice of {@code evalMsPerFrame}: interpolation and the local →
     *                        model space pass. Split out because it is the part update-rate
     *                        throttling cannot skip, so the ratio between it and the rest is what
     *                        decides how much throttling can ever be worth
     * @param evaluationsPerFrame how many animators produced a pose. Against {@code animatorsPerFrame},
     *                        this is the throttling actually happening rather than being configured
     */
    public record Sample(
            int frames,
            int entities,
            double passMsPerFrame,
            double waitMsPerFrame,
            double prepMsPerFrame,
            double evalMsPerFrame,
            double poseMsPerFrame,
            double eventMsPerFrame,
            double skinMsPerFrame,
            double submitMsPerFrame,
            double drawCallsPerFrame,
            double animatorsPerFrame,
            double evaluationsPerFrame,
            double windowSeconds) {
        /** What the whole mod cost this frame, in wall clock — including the wait. */
        public double totalMsPerFrame() {
            return passMsPerFrame + waitMsPerFrame + skinMsPerFrame + submitMsPerFrame;
        }

        public double fps() {
            return windowSeconds <= 0 ? 0 : frames / windowSeconds;
        }

        /** How many animators one evaluation covers — 1.0 means nothing is being throttled. */
        public double evaluationRatio() {
            return evaluationsPerFrame <= 0 ? 0 : animatorsPerFrame / evaluationsPerFrame;
        }

        @Override
        public String toString() {
            // event is a SLICE of prep and pose is a SLICE of eval, not further terms
            return String.format(
                    "entities=%d frames=%d pass=%.3fms wait=%.3fms [prep=%.3fms (event=%.3fms) "
                            + "eval=%.3fms (pose=%.3fms)] skin=%.3fms submit=%.3fms total=%.3fms "
                            + "anim=%.0f eval=%.0f (1:%.2f) draws=%.1f fps=%.1f",
                    entities,
                    frames,
                    passMsPerFrame,
                    waitMsPerFrame,
                    prepMsPerFrame,
                    eventMsPerFrame,
                    evalMsPerFrame,
                    poseMsPerFrame,
                    skinMsPerFrame,
                    submitMsPerFrame,
                    totalMsPerFrame(),
                    animatorsPerFrame,
                    evaluationsPerFrame,
                    evaluationRatio(),
                    drawCallsPerFrame,
                    fps());
        }
    }

    /**
     * One window of the tick clock, for one side.
     *
     * @param componentTicksPerTick how many {@code updateTick} calls were made (a class that does not
     *                              override the hook is not in the ticking list) — a count, not a cost. The
     *                              tick time beside it is dominated by what the movement solver and
     *                              {@code entity.move()} do inside one of those calls, so this number
     *                              falling a long way and {@code msPerTick} barely moving is the expected
     *                              result.
     */
    public record TickSample(
            boolean clientSide,
            int ticks,
            int entities,
            double componentTicksPerTick,
            double msPerTick,
            double windowSeconds) {
        public double tps() {
            return windowSeconds <= 0 ? 0 : ticks / windowSeconds;
        }

        @Override
        public String toString() {
            return String.format(
                    "%s: ticks=%d entities=%d components=%.1f/tick %.3fms/tick tps=%.1f",
                    clientSide ? "client" : "server", ticks, entities, componentTicksPerTick, msPerTick, tps());
        }
    }

    /** Everything one side accumulates on the tick clock. */
    private static final class TickCounters {
        private long nanos;
        private long componentTicks;
        private int ticks;
        private int peakEntities;
        private long start;
        private int entitiesThisTick;
        private long lastGameTime = Long.MIN_VALUE;
        private long windowStartNanos = System.nanoTime();

        void reset() {
            nanos = 0;
            componentTicks = 0;
            ticks = 0;
            peakEntities = 0;
            entitiesThisTick = 0;
            lastGameTime = Long.MIN_VALUE;
            windowStartNanos = System.nanoTime();
        }
    }

    /** [0] = server, [1] = client. Indexed rather than branched, so the hot path has no if-else. */
    private static final TickCounters[] TICKS = {new TickCounters(), new TickCounters()};

    /** Volatile: the server thread reads what the client thread wrote when the bench starts. */
    private static volatile boolean enabled;

    /**
     * The frame-clock accumulators that a worker thread can reach.
     *
     * <p>Atomic because the frame pass is not single-threaded: plain longs would not throw under parallel
     * evaluation, they would quietly report a wrong number, which is the failure a profiler must not have. The start
     * stamp is the caller's local, not a field, which removes the interleaving rather than tolerating it.
     */
    private static final AtomicLong PREP_NANOS = new AtomicLong();

    private static final AtomicLong EVAL_NANOS = new AtomicLong();
    private static final AtomicLong POSE_NANOS = new AtomicLong();
    private static final AtomicLong ANIMATORS = new AtomicLong();
    private static final AtomicLong EVALUATIONS = new AtomicLong();

    /** Wall clock of the whole frame pass, taken on the render thread. See {@link Sample}. */
    private static long passNanos;
    /**
     * How long the render thread ended up waiting for the workers it started.
     *
     * <p>Its own number, and not folded into {@link #passNanos}, because the two answer different
     * questions: the pass is what the frame spent starting the work, the wait is what it spent
     * finding out the terrain took less time than the animation did. Reporting only the pass would
     * make the work look free by deferring the join.
     */
    private static long waitNanos;

    private static long skinNanos;
    private static long submitNanos;
    private static long drawCalls;
    private static int frames;
    private static int peakEntities;
    private static long windowStartNanos;

    private static long skinStart;
    private static long submitStart;

    // ---- frame spikes: the one thing a window average cannot show ----
    //
    // Everything above is accumulated and then divided by the frame count: a single 200 ms frame in a
    // window of two hundred moves the average by one millisecond and is invisible to every other reading
    // here. An intermittent hitch can only be looked at if something records it when it happens.

    /** Nanoseconds a frame may take before it is recorded; 0 is off, which is the default. */
    private static volatile long spikeThresholdNanos;
    /** Sees what they are spent on; null while nobody watches. */
    @Nullable
    private static volatile FrameSampler sampler;

    private static final Spike[] SPIKES = new Spike[16];
    private static int spikeCount;
    private static int spikeNext;
    private static long lastFrameAtNanos;
    // the accumulators as they were at the previous frame boundary, so a spike can be attributed to
    // its own frame rather than to the window
    private static long prevPass;
    private static long prevWait;
    private static long prevSkin;
    private static long prevSubmit;
    private static long prevPrep;
    private static long prevEval;
    private static long prevDraws;

    /**
     * Something a slow frame was spent on.
     *
     * @param what in plain words
     * @param where the code it went to, and the mod's that asked for it when that is another
     */
    public record Cause(String what, String where, double ms, List<StackTraceElement> stack) {
        @Override
        public String toString() {
            return String.format("%.1f ms %s%s", ms, what, where.isEmpty() ? "" : ": " + where);
        }
    }

    /**
     * One frame that took too long, and what EntityStudio was doing during it.
     *
     * <p>{@link #wallMs} is the whole frame and {@link #ourMs} is our share of it, and the
     * first question this exists to answer is which of the two the problem is in. A 180 ms frame
     * with {@code ourMs} at 0.9 is not an EntityStudio problem — {@link #causes} says whose, most first.
     */
    public record Spike(
            double wallMs,
            double ourMs,
            double passMs,
            double waitMs,
            double skinMs,
            double submitMs,
            double prepMs,
            double evalMs,
            int entities,
            long drawCalls,
            List<Cause> causes) {
        @Override
        public String toString() {
            return String.format(
                    "%.1f ms frame, ours %.2f ms [pass %.2f wait %.2f skin %.2f "
                            + "submit %.2f | prep %.2f eval %.2f] entities=%d draws=%d",
                    wallMs, ourMs, passMs, waitMs, skinMs, submitMs, prepMs, evalMs, entities, drawCalls);
        }
    }

    /**
     * Starts recording frames slower than {@code thresholdMs} — and the profiler with it, because a
     * spike with no breakdown only says that something was slow.
     *
     * <p>{@code thresholdMs <= 0} stops both. Nothing here is on by default and nothing here runs
     * when it is off: {@link #onFrame} returns on {@code enabled} before it reaches any of it.
     *
     * <p>Off clears what was recorded, as starting does. Reading the frames back does not
     * need it switched off — the report is available while it watches — so keeping them would
     * only leave a stale list that reads as a live one.
     *
     * @param log where each is written down with where in the code it was, or null
     */
    public static void watchSpikes(double thresholdMs, @Nullable Path log) {
        stop();
        synchronized (SPIKES) {
            spikeCount = 0;
            spikeNext = 0;
        }
        lastFrameAtNanos = 0;
        if (thresholdMs <= 0) {
            return;
        }
        start();
        long threshold = (long) (thresholdMs * 1_000_000L);
        sampler = new FrameSampler(threshold, log);
        spikeThresholdNanos = threshold;
    }

    public static boolean watchingSpikes() {
        return spikeThresholdNanos > 0;
    }

    /** The recorded spikes, worst first. Empty when nothing has been over the threshold. */
    public static List<Spike> spikes() {
        List<Spike> out = new ArrayList<>();
        synchronized (SPIKES) {
            for (int i = 0; i < spikeCount; i++) {
                out.add(SPIKES[i]);
            }
        }
        out.sort((a, b) -> Double.compare(b.wallMs(), a.wallMs()));
        return out;
    }

    /**
     * Records this frame if it was slow, and remembers where the accumulators stood either way.
     *
     * <p>Deltas are floored at zero: {@link #sampleAndReset} can land between two frames and
     * take the accumulators back to nothing, and a spike reporting negative milliseconds would be
     * read as a bug in the thing being measured.
     */
    private static void recordFrame(int entitiesAnimated) {
        long now = System.nanoTime();
        long pass = passNanos;
        long wait = waitNanos;
        long skin = skinNanos;
        long submit = submitNanos;
        long prep = PREP_NANOS.get();
        long eval = EVAL_NANOS.get();
        long draws = drawCalls;
        FrameSampler sampling = sampler;
        if (sampling == null) {
            return;
        }
        boolean first = lastFrameAtNanos == 0;
        long wall = first ? 0 : now - lastFrameAtNanos;
        if (first) {
            sampling.watch(Thread.currentThread(), now);
        }
        boolean slow = wall > spikeThresholdNanos;
        List<Cause> causes = sampling.frameEnds(now, slow);
        if (slow) {
            double passMs = ms(pass - prevPass);
            double waitMs = ms(wait - prevWait);
            double skinMs = ms(skin - prevSkin);
            double submitMs = ms(submit - prevSubmit);
            Spike spike = new Spike(
                    wall / 1_000_000.0,
                    passMs + waitMs + skinMs + submitMs,
                    passMs,
                    waitMs,
                    skinMs,
                    submitMs,
                    ms(prep - prevPrep),
                    ms(eval - prevEval),
                    entitiesAnimated,
                    Math.max(0, draws - prevDraws),
                    causes);
            synchronized (SPIKES) {
                SPIKES[spikeNext] = spike;
                spikeNext = (spikeNext + 1) % SPIKES.length;
                spikeCount = Math.min(spikeCount + 1, SPIKES.length);
            }
            sampling.write(spike);
        }
        lastFrameAtNanos = now;
        prevPass = pass;
        prevWait = wait;
        prevSkin = skin;
        prevSubmit = submit;
        prevPrep = prep;
        prevEval = eval;
        prevDraws = draws;
    }

    private static double ms(long nanos) {
        return Math.max(0L, nanos) / 1_000_000.0;
    }

    private StudioProfiler() {}

    /** Starts a fresh measurement window on both clocks. */
    public static void start() {
        AnimGraphInstance.setProfileEventGraph(true);
        // Drain before the first sample. The counter is a running total that anything calling
        // update() adds to, so whatever accumulated before this call would otherwise land in the
        // first reading and show up as a spike that never happened.
        AnimGraphInstance.takeEventGraphNanos();
        enabled = true;
        reset();
        TICKS[0].reset();
        TICKS[1].reset();
    }

    /** Watching for slow frames with it; those recorded can still be read. */
    public static void stop() {
        spikeThresholdNanos = 0;
        if (sampler != null) {
            sampler.stop();
            sampler = null;
        }
        AnimGraphInstance.setProfileEventGraph(false);
        enabled = false;
    }

    private static void reset() {
        PREP_NANOS.set(0);
        EVAL_NANOS.set(0);
        POSE_NANOS.set(0);
        ANIMATORS.set(0);
        EVALUATIONS.set(0);
        passNanos = 0;
        waitNanos = 0;
        skinNanos = 0;
        submitNanos = 0;
        drawCalls = 0;
        frames = 0;
        peakEntities = 0;
        windowStartNanos = System.nanoTime();
    }

    // ---- the tick clock: both sides ----

    /**
     * One entity's trees are about to be pumped.
     *
     * <p>Per entity rather than per level because that is where the pump is driven from
     * ({@code EntityTickEvent.Post}), and a level-wide bracket would have to assume an ordering the
     * event does not promise.
     *
     * <p>The measurement is inside the number. Two {@code nanoTime()} calls per entity per
     * tick — at two thousand entities that is four thousand a tick, roughly 0.1 ms of the reading.
     * About 2% at the scale {@code es_bench} runs, which is fine for comparing before and after and
     * not for quoting as an absolute. Say "about", or bracket the level instead.
     */
    public static void beginEntityTick(boolean clientSide) {
        if (enabled) {
            TICKS[clientSide ? 1 : 0].start = System.nanoTime();
        }
    }

    /**
     * That entity's trees are done, and they made {@code componentTicks} calls.
     *
     * @param componentTicks counted by the pump rather than by a static the walk increments — two
     *                       threads pump trees in a single-player game, and a shared counter would
     *                       report a number that is neither side's
     */
    public static void endEntityTick(boolean clientSide, int componentTicks) {
        if (!enabled) {
            return;
        }
        TickCounters counters = TICKS[clientSide ? 1 : 0];
        counters.nanos += System.nanoTime() - counters.start;
        counters.componentTicks += componentTicks;
        counters.entitiesThisTick++;
    }

    /**
     * One side finished a level tick, at game time {@code gameTime}.
     *
     * <p>Gated on the game time: {@code LevelTickEvent.Post} fires once per dimension — an integrated
     * server has three, a modded pack more — so counting the event reported the server ticking at 60 Hz
     * and divided every per-tick figure by three. The game time is the same for every dimension of one
     * tick, so it is what "a tick" means.
     *
     * <p>Entity count is a peak rather than an average, for the same reason the frame side's is: the
     * number that matters is how many were being pumped when this cost was paid, and an average over
     * a window where entities were still spawning understates it. It accumulates across the
     * dimensions of one tick, which is right — they are one tick's worth of work.
     */
    public static void onLevelTick(boolean clientSide, long gameTime) {
        if (!enabled) {
            return;
        }
        TickCounters counters = TICKS[clientSide ? 1 : 0];
        if (gameTime == counters.lastGameTime) {
            return; // another dimension of the same tick
        }
        counters.lastGameTime = gameTime;
        counters.ticks++;
        counters.peakEntities = Math.max(counters.peakEntities, counters.entitiesThisTick);
        counters.entitiesThisTick = 0;
    }

    /** Averages one side's tick clock for the window so far, then starts a new one. */
    public static TickSample sampleTicksAndReset(boolean clientSide) {
        TickCounters counters = TICKS[clientSide ? 1 : 0];
        double seconds = (System.nanoTime() - counters.windowStartNanos) / 1_000_000_000.0;
        int t = Math.max(1, counters.ticks);
        TickSample sample = new TickSample(
                clientSide,
                counters.ticks,
                counters.peakEntities,
                (double) counters.componentTicks / t,
                counters.nanos / 1_000_000.0 / t,
                seconds);
        counters.reset();
        return sample;
    }

    // ---- the frame clock: client only ----

    /**
     * A start stamp for one of the {@code end*} calls below, or 0 when profiling is off.
     *
     * <p>Returned rather than stored, so that two threads bracketing the same phase cannot overwrite
     * each other's start — see the note on the accumulators.
     */
    public static long begin() {
        return enabled ? System.nanoTime() : 0L;
    }

    /**
     * The render-thread half of one animator's frame: resolution, layer upkeep, the Event Graph.
     *
     * @param start from {@link #begin()}; 0 is ignored, which is the disabled case
     */
    public static void endPrepare(long start) {
        if (start != 0L) {
            PREP_NANOS.addAndGet(System.nanoTime() - start);
        }
    }

    /** Advancing the pose graph and producing a pose — the half that can run on a worker. */
    public static void endEval(long start) {
        if (start != 0L) {
            EVAL_NANOS.addAndGet(System.nanoTime() - start);
        }
    }

    /**
     * The slice of {@link #endEval} spent turning a local pose into a model-space one.
     *
     * <p>Its own counter because it is the part update-rate throttling cannot skip: skipping
     * an evaluation still leaves a pose to interpolate and compose every frame. Without the split, an
     * evaluation total gives no way to tell how much of it throttling could ever remove.
     */
    public static void endPose(long start) {
        if (start != 0L) {
            POSE_NANOS.addAndGet(System.nanoTime() - start);
        }
    }

    /** One animator was asked for a frame, and whether it actually produced a pose. */
    public static void countAnimator(boolean evaluated) {
        if (enabled) {
            ANIMATORS.incrementAndGet();
            if (evaluated) {
                EVALUATIONS.incrementAndGet();
            }
        }
    }

    /** Wall clock of the frame pass on the render thread. Does not include {@link #endWait}. */
    public static void endPass(long start) {
        if (start != 0L) {
            passNanos += System.nanoTime() - start;
        }
    }

    /** How long the render thread blocked for workers it had already started. */
    public static void endWait(long start) {
        if (start != 0L) {
            waitNanos += System.nanoTime() - start;
        }
    }

    public static void beginSkin() {
        if (enabled) {
            skinStart = System.nanoTime();
        }
    }

    public static void endSkin() {
        if (enabled) {
            skinNanos += System.nanoTime() - skinStart;
        }
    }

    public static void beginSubmit() {
        if (enabled) {
            submitStart = System.nanoTime();
        }
    }

    public static void endSubmit() {
        if (enabled) {
            submitNanos += System.nanoTime() - submitStart;
        }
    }

    public static void countDraw() {
        if (enabled) {
            drawCalls++;
        }
    }

    /**
     * Called once per rendered frame.
     *
     * <p>Entity count is tracked as a peak rather than an average because the number that matters
     * is "how many were being animated when this cost was paid" — an average over a window where
     * entities were still spawning understates it.
     */
    public static void onFrame(int entitiesAnimated) {
        if (!enabled) {
            return;
        }
        frames++;
        peakEntities = Math.max(peakEntities, entitiesAnimated);
        if (spikeThresholdNanos > 0) {
            recordFrame(entitiesAnimated);
        }
    }

    /** Averages the frame clock for the window so far, then starts a new one. */
    public static Sample sampleAndReset() {
        double seconds = (System.nanoTime() - windowStartNanos) / 1_000_000_000.0;
        int f = Math.max(1, frames);
        // drained from core, which is where the Event Graph actually runs — see
        // AnimGraphInstance.setProfileEventGraph
        long eventNanos = AnimGraphInstance.takeEventGraphNanos();
        Sample sample = new Sample(
                frames,
                peakEntities,
                passNanos / 1_000_000.0 / f,
                waitNanos / 1_000_000.0 / f,
                PREP_NANOS.get() / 1_000_000.0 / f,
                EVAL_NANOS.get() / 1_000_000.0 / f,
                POSE_NANOS.get() / 1_000_000.0 / f,
                eventNanos / 1_000_000.0 / f,
                skinNanos / 1_000_000.0 / f,
                submitNanos / 1_000_000.0 / f,
                (double) drawCalls / f,
                (double) ANIMATORS.get() / f,
                (double) EVALUATIONS.get() / f,
                seconds);
        reset();
        return sample;
    }
}
