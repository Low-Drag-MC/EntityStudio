package com.lowdragmc.entitystudio.client.runtime;

/**
 * Per-frame cost of the animated-entity path (design doc 08 §6).
 *
 * <p>Exists before any optimisation does, on purpose. Every item in doc 08 §2–§4 has a real price
 * — a custom vertex format to maintain, a second render path to keep working under Sodium, an
 * SSBO layout to get right — and picking which to pay for from intuition is how projects optimise
 * the wrong half. This measures the two halves separately (evaluating the graph versus skinning
 * and submitting geometry) because they are optimised by completely different work.
 *
 * <p>Costs nothing when disabled: one boolean test on each boundary.
 */
public final class StudioProfiler {

    /** One window's worth of measurements, already averaged per frame. */
    public record Sample(int frames, int entities, double evalMsPerFrame, double eventMsPerFrame,
                         double skinMsPerFrame, double submitMsPerFrame, double drawCallsPerFrame,
                         double windowSeconds) {
        public double totalMsPerFrame() {
            return evalMsPerFrame + skinMsPerFrame + submitMsPerFrame;
        }

        public double fps() {
            return windowSeconds <= 0 ? 0 : frames / windowSeconds;
        }

        @Override
        public String toString() {
            // event is a SLICE of eval, not another term: the Event Graph runs inside update()
            return String.format(
                    "entities=%d frames=%d eval=%.3fms (event=%.3fms) skin=%.3fms submit=%.3fms "
                            + "total=%.3fms draws=%.1f fps=%.1f",
                    entities, frames, evalMsPerFrame, eventMsPerFrame, skinMsPerFrame,
                    submitMsPerFrame, totalMsPerFrame(), drawCallsPerFrame, fps());
        }
    }

    private static boolean enabled;
    private static long evalNanos;
    private static long skinNanos;
    private static long submitNanos;
    private static long drawCalls;
    private static int frames;
    private static int peakEntities;
    private static long windowStartNanos;

    private static long evalStart;
    private static long skinStart;
    private static long submitStart;

    private StudioProfiler() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Starts a fresh measurement window. */
    public static void start() {
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.setProfileEventGraph(true);
        // Drain before the first sample. The counter is a running total that anything calling
        // update() adds to, so whatever accumulated before this call would otherwise land in the
        // first reading and show up as a spike that never happened.
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.takeEventGraphNanos();
        enabled = true;
        reset();
    }

    public static void stop() {
        com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance.setProfileEventGraph(false);
        enabled = false;
    }

    private static void reset() {
        evalNanos = 0;
        skinNanos = 0;
        submitNanos = 0;
        drawCalls = 0;
        frames = 0;
        peakEntities = 0;
        windowStartNanos = System.nanoTime();
    }

    public static void beginEval() {
        if (enabled) {
            evalStart = System.nanoTime();
        }
    }

    public static void endEval() {
        if (enabled) {
            evalNanos += System.nanoTime() - evalStart;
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

    /** Averages for the window so far, then starts a new one. */
    public static Sample sampleAndReset() {
        double seconds = (System.nanoTime() - windowStartNanos) / 1_000_000_000.0;
        int f = Math.max(1, frames);
        // drained from core, which is where the Event Graph actually runs — see
        // AnimGraphInstance.setProfileEventGraph
        long eventNanos = com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance
                .takeEventGraphNanos();
        Sample sample = new Sample(frames, peakEntities,
                evalNanos / 1_000_000.0 / f, eventNanos / 1_000_000.0 / f,
                skinNanos / 1_000_000.0 / f,
                submitNanos / 1_000_000.0 / f, (double) drawCalls / f, seconds);
        reset();
        return sample;
    }
}
