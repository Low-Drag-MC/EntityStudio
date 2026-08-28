package com.lowdragmc.entitystudio.runtime;

/**
 * What EntityStudio costs, on both of its clocks.
 *
 * <p>Exists before any optimisation does, on purpose. Every item in doc 08 §2–§4 has a real price —
 * a custom vertex format to maintain, a second render path to keep working under Sodium, an SSBO
 * layout to get right — and picking which to pay for from intuition is how projects optimise the
 * wrong half.
 *
 * <h2>Two clocks, and until 2026-08-25 only one of them was measured</h2>
 *
 * <p>The <b>frame</b> half (evaluate, skin, submit) has been measured since doc 08. The <b>tick</b>
 * half — the component pump, which is the entire server-side cost of this mod — <b>had no
 * instrumentation at all</b>, so every claim about what a component tick costs was counted from the
 * source rather than measured. That is the same shape as the benchmark that measured nothing for
 * weeks; see {@code entitystudio-testing-lessons}.
 *
 * <p>The two are kept in one class rather than two because they answer one question — "what does
 * this mod cost" — and a second profiler beside this one would be a second thing to start, stop and
 * forget.
 *
 * <h2>⚠️ The tick half is per side, and that is not a nicety</h2>
 *
 * <p>A single-player game runs the integrated server and the client in one process on two threads,
 * both pumping trees. Shared accumulators would lose updates and, worse, would report a number that
 * is neither side's. Separate ones cost nothing and answer the question a dedicated server actually
 * has: what do <i>I</i> pay, with no rendering at all.
 *
 * <p>⚠️ <b>Each side's counters are written by one thread and read by another, with no
 * synchronisation.</b> Only one thread ever writes a given set, so nothing is lost or torn — but the
 * reader has no happens-before edge, so a sample can be a few writes behind. That is the right trade
 * for a profiler and would be the wrong one for anything a decision depends on: making these
 * volatile would put a store barrier in the pump, which is the very thing being measured.
 *
 * <p>Costs nothing when disabled: one volatile read on each boundary.
 */
public final class StudioProfiler {

    /**
     * One window of the frame clock, already averaged per frame. Client only — a server has none.
     *
     * <h2>⚠️ Which of these are wall clock and which are work</h2>
     *
     * <p>{@link #passMsPerFrame} is measured once, on the render thread, around the whole frame pass:
     * it is <b>how much longer a frame took because of this mod</b>, and it is the only number to
     * quote as a cost. Everything else is summed across whatever threads did the work, so with
     * parallel evaluation on, {@code prep + eval} exceeds {@code pass} — by design, and by roughly the
     * factor the parallelism achieved. Reporting only the sum would have made the parallel version
     * look slower than the serial one it beats.
     *
     * @param prepMsPerFrame  the render-thread half: asset resolution, layer upkeep, and the Event
     *                        Graph. {@code eventMsPerFrame} is a slice of this
     * @param evalMsPerFrame  advancing the pose graph and producing a pose
     * @param poseMsPerFrame  a <b>slice of</b> {@code evalMsPerFrame}: interpolation and the local →
     *                        model space pass. Split out because it is the part update-rate
     *                        throttling cannot skip, so the ratio between it and the rest is what
     *                        decides how much throttling can ever be worth
     * @param evaluationsPerFrame how many animators produced a pose. Against {@code animatorsPerFrame},
     *                        this is the throttling actually happening rather than being configured
     */
    public record Sample(int frames, int entities, double passMsPerFrame, double waitMsPerFrame,
                         double prepMsPerFrame,
                         double evalMsPerFrame, double poseMsPerFrame, double eventMsPerFrame,
                         double skinMsPerFrame, double submitMsPerFrame, double drawCallsPerFrame,
                         double animatorsPerFrame, double evaluationsPerFrame,
                         double windowSeconds) {
        /** What the whole mod cost this frame, in wall clock — <b>including the wait</b>. */
        public double totalMsPerFrame() {
            return passMsPerFrame + waitMsPerFrame + skinMsPerFrame + submitMsPerFrame;
        }

        /** The work done, summed over threads — larger than {@link #totalMsPerFrame} when parallel. */
        public double workMsPerFrame() {
            return prepMsPerFrame + evalMsPerFrame + skinMsPerFrame + submitMsPerFrame;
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
                    entities, frames, passMsPerFrame, waitMsPerFrame, prepMsPerFrame, eventMsPerFrame,
                    evalMsPerFrame,
                    poseMsPerFrame, skinMsPerFrame, submitMsPerFrame, totalMsPerFrame(),
                    animatorsPerFrame, evaluationsPerFrame, evaluationRatio(), drawCallsPerFrame, fps());
        }
    }

    /**
     * One window of the tick clock, for one side.
     *
     * @param componentTicksPerTick how many {@code updateTick} calls were made. <b>The number this was
     *                              added to move, and it moved</b>: five of the eight component types
     *                              had an empty {@code updateTick} and were virtual-called into once
     *                              per instance per tick. A class that does not override the hook is
     *                              not in the ticking list at all — which is now read off the class
     *                              rather than declared. A sixth stands itself down once it has resolved
     *                              ({@code PrefabInstanceComponent}).
     *
     *                              <p>⚠️ It is a <b>count, not a cost</b>. The tick time beside it is
     *                              dominated by what the movement solver and {@code entity.move()} do
     *                              inside one of those calls, so this number falling a long way and
     *                              {@code msPerTick} barely moving is the expected result, not a
     *                              disappointing one.
     */
    public record TickSample(boolean clientSide, int ticks, int entities,
                             double componentTicksPerTick, double msPerTick, double windowSeconds) {
        public double tps() {
            return windowSeconds <= 0 ? 0 : ticks / windowSeconds;
        }

        @Override
        public String toString() {
            return String.format("%s: ticks=%d entities=%d components=%.1f/tick %.3fms/tick tps=%.1f",
                    clientSide ? "client" : "server", ticks, entities,
                    componentTicksPerTick, msPerTick, tps());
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
     * <p>⚠️ <b>Atomic because the frame pass is not single-threaded any more.</b> These used to be
     * plain {@code static long}s with a matching {@code static long} start stamp, which under parallel
     * evaluation would not have thrown or corrupted anything — it would have quietly reported a
     * <i>wrong number</i>, which is the failure mode a profiler must not have. The start stamp is now
     * the caller's local instead of a field, which removes the interleaving rather than tolerating it.
     */
    private static final java.util.concurrent.atomic.AtomicLong PREP_NANOS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong EVAL_NANOS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong POSE_NANOS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong ANIMATORS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong EVALUATIONS =
            new java.util.concurrent.atomic.AtomicLong();

    /** Wall clock of the whole frame pass, taken on the render thread. See {@link Sample}. */
    private static long passNanos;
    /**
     * How long the render thread ended up <b>waiting</b> for the workers it started.
     *
     * <p>Its own number, and not folded into {@link #passNanos}, because the two answer different
     * questions: the pass is what the frame spent starting the work, the wait is what it spent
     * finding out the terrain took less time than the animation did. A version that reported only
     * the pass would look like it had made the work free by deferring the join.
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

    private StudioProfiler() {
    }

    /** Starts a fresh measurement window on both clocks. */
    public static void start() {
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.setProfileEventGraph(true);
        // Drain before the first sample. The counter is a running total that anything calling
        // update() adds to, so whatever accumulated before this call would otherwise land in the
        // first reading and show up as a spike that never happened.
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.takeEventGraphNanos();
        enabled = true;
        reset();
        TICKS[0].reset();
        TICKS[1].reset();
    }

    public static void stop() {
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.setProfileEventGraph(false);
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
     * <p>⚠️ <b>The measurement is inside the number.</b> Two {@code nanoTime()} calls per entity per
     * tick — at two thousand entities that is four thousand a tick, roughly 0.1 ms of the reading.
     * About 2% at the scale {@code es_bench} runs, which is fine for comparing before and after and
     * is <b>not</b> fine for quoting as an absolute. Say "about", or bracket the level instead.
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
     * <p>⚠️ <b>Gated on the game time, and the first reading this produced is why.</b>
     * {@code LevelTickEvent.Post} fires <b>once per dimension</b> — an integrated server has three —
     * so counting the event reported the server ticking at 60 Hz and divided every per-tick figure by
     * three. A dedicated server with a modded dimension pack would have divided by more. The game
     * time is the same for every dimension of one tick, so it is what "a tick" means.
     *
     * <p>Entity count is a peak rather than an average, for the same reason the frame side's is: the
     * number that matters is how many were being pumped when this cost was paid, and an average over
     * a window where entities were still spawning understates it. It accumulates <i>across</i> the
     * dimensions of one tick, which is right — they are one tick's worth of work.
     */
    public static void onLevelTick(boolean clientSide, long gameTime) {
        if (!enabled) {
            return;
        }
        TickCounters counters = TICKS[clientSide ? 1 : 0];
        if (gameTime == counters.lastGameTime) {
            return;   // another dimension of the same tick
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
        TickSample sample = new TickSample(clientSide, counters.ticks, counters.peakEntities,
                (double) counters.componentTicks / t, counters.nanos / 1_000_000.0 / t, seconds);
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
     * <p>Its own counter because it is the part <b>update-rate throttling cannot skip</b>: skipping
     * an evaluation still leaves a pose to interpolate and compose every frame. Until this was split
     * out, "evaluation costs 5.98 ms" gave no way to tell whether throttling could remove five of
     * them or one — every rate tier chosen before measuring it would have been a guess.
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
    }

    /** Averages the frame clock for the window so far, then starts a new one. */
    public static Sample sampleAndReset() {
        double seconds = (System.nanoTime() - windowStartNanos) / 1_000_000_000.0;
        int f = Math.max(1, frames);
        // drained from core, which is where the Event Graph actually runs — see
        // AnimGraphInstance.setProfileEventGraph
        long eventNanos = com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance
                .takeEventGraphNanos();
        Sample sample = new Sample(frames, peakEntities,
                passNanos / 1_000_000.0 / f,
                waitNanos / 1_000_000.0 / f,
                PREP_NANOS.get() / 1_000_000.0 / f,
                EVAL_NANOS.get() / 1_000_000.0 / f,
                POSE_NANOS.get() / 1_000_000.0 / f,
                eventNanos / 1_000_000.0 / f,
                skinNanos / 1_000_000.0 / f,
                submitNanos / 1_000_000.0 / f, (double) drawCalls / f,
                (double) ANIMATORS.get() / f, (double) EVALUATIONS.get() / f, seconds);
        reset();
        return sample;
    }
}
