package com.lowdragmc.entitystudio.client.render;

import java.util.Arrays;
import java.util.Locale;

/**
 * How many submesh draws took each {@link RenderPath}; always on, on purpose.
 *
 * <p>The tiers differ in cost, never in appearance, so a screenshot, a frame time and a check count cannot tell them
 * apart. Without a counter, "the compute path is running" is a belief. Counting only the CPU fallback (the one case
 * that had burnt us) was not enough.
 *
 * <p>Not on {@code StudioProfiler}: that is a sampling window with an {@code enabled} flag, and these have to answer
 * during an ordinary scenario that never turned profiling on. Plain ints: anything with a memory barrier would pay for
 * a guarantee nobody needs.
 *
 * <p>Render thread only, like everything else in this package: one writer, one reader, same thread.
 */
public final class RenderPaths {

    private static final int PATHS = RenderPath.values().length;

    /** Since the last {@link #resetTotals()} — what a scenario asserts against. */
    private static final int[] TOTALS = new int[PATHS];
    /** The frame that has finished most recently — what Display Info shows. */
    private static final int[] LAST_FRAME = new int[PATHS];
    /** Accumulating for the frame in progress; rolled into {@link #LAST_FRAME} by {@link #endFrame}. */
    private static final int[] THIS_FRAME = new int[PATHS];

    /** Draw calls issued since the last reset, and in the frame that finished most recently. */
    private static int drawCallTotal;

    private static int drawCallsLastFrame;
    private static int drawCallsThisFrame;

    private RenderPaths() {}

    /**
     * Records one submesh draw.
     *
     * <p>Counted where the path is decided, which for a batched draw is when the subject is queued rather than when
     * the call goes out, so this runs once per submesh either way and {@link #countDrawCall()} once per call. One
     * instanced call can carry a thousand submeshes, and a single number would hide exactly what batching changes.
     */
    public static void count(RenderPath path) {
        TOTALS[path.ordinal()]++;
        THIS_FRAME[path.ordinal()]++;
    }

    /**
     * A cloth's section drawn, besides its path: blended into the pool by the GPU, or on the CPU (doc 72 §4.7). Apart
     * from {@link RenderPath} because a cloth is a stage on top of one, and its fallback is the CPU path counted there.
     */
    public static void countCloth(boolean onGpu) {
        if (onGpu) {
            clothOnGpu++;
        } else {
            clothOnCpu++;
        }
    }

    /** Cloth sections drawn on the GPU, or on the CPU, since the last reset. */
    public static int clothTotal(boolean onGpu) {
        return onGpu ? clothOnGpu : clothOnCpu;
    }

    private static int clothOnGpu;
    private static int clothOnCpu;

    /**
     * A pass drawn as {@code es:lit} because its own shader's program could not be built (doc 77 §3.6): plain rather
     * than lost, and counted, since plain looks like working to anything that only checks something was drawn.
     */
    public static void countPlainFallback() {
        plainFallbacks++;
    }

    /** Passes drawn plain since the last reset — see {@link #countPlainFallback()}. */
    public static int plainFallbacks() {
        return plainFallbacks;
    }

    private static int plainFallbacks;

    /** Records one draw call reaching the driver, whatever it carried. */
    public static void countDrawCall() {
        drawCallTotal++;
        drawCallsThisFrame++;
    }

    /** Submesh draws on that path since the last reset. */
    public static int total(RenderPath path) {
        return TOTALS[path.ordinal()];
    }

    /** Submesh draws on that path in the most recently finished frame. */
    public static int lastFrame(RenderPath path) {
        return LAST_FRAME[path.ordinal()];
    }

    /** Draw calls since the last reset. */
    public static int drawCalls() {
        return drawCallTotal;
    }

    /** Draw calls in the most recently finished frame. */
    public static int drawCallsLastFrame() {
        return drawCallsLastFrame;
    }

    /**
     * Rolls the frame in progress into {@link #lastFrame}, from the one place that already knows a frame ended,
     * beside the other per-frame upkeep.
     */
    public static void endFrame() {
        System.arraycopy(THIS_FRAME, 0, LAST_FRAME, 0, PATHS);
        Arrays.fill(THIS_FRAME, 0);
        drawCallsLastFrame = drawCallsThisFrame;
        drawCallsThisFrame = 0;
    }

    /** Starts the totals afresh — what a scenario does before the steps it means to measure. */
    public static void resetTotals() {
        Arrays.fill(TOTALS, 0);
        drawCallTotal = 0;
        clothOnGpu = 0;
        clothOnCpu = 0;
        plainFallbacks = 0;
    }

    /** One line naming every non-zero path — for a log, a failure message, or Display Info. */
    public static String summary() {
        StringBuilder out = new StringBuilder();
        for (RenderPath path : RenderPath.values()) {
            if (TOTALS[path.ordinal()] == 0) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append(path.name().toLowerCase(Locale.ROOT)).append('=').append(TOTALS[path.ordinal()]);
        }
        if (clothOnGpu + clothOnCpu > 0) {
            out.append(out.isEmpty() ? "" : ", ")
                    .append("cloth on gpu=")
                    .append(clothOnGpu)
                    .append(", cloth on cpu=")
                    .append(clothOnCpu);
        }
        return out.isEmpty() ? "nothing drawn" : out.toString();
    }
}
