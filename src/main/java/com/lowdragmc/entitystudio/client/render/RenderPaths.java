package com.lowdragmc.entitystudio.client.render;

import java.util.Arrays;
import java.util.Locale;

/**
 * How many submesh draws took each {@link RenderPath} — always on, and deliberately so.
 *
 * <p>This replaces {@code MeshDrawing.cpuSkinFallbackCount()}, which counted one of the four cases
 * because that was the one that had burnt us. The lesson generalises: <b>the tiers differ in cost,
 * never in appearance</b>, so a screenshot, a frame time and a check count are all equally incapable
 * of telling them apart. Without a counter, "the compute path is running" is a belief.
 *
 * <p>Not on {@code StudioProfiler}: that is a sampling window with an {@code enabled} flag, and
 * these have to answer during an ordinary scenario that never turned profiling on. It is also the
 * reason they are plain ints — a scenario asks once per step, a draw increments once per submesh,
 * and anything with a memory barrier in it would be paying for a guarantee nobody needs.
 *
 * <p>⚠️ Render thread only, like everything else in this package. One writer, one reader, same
 * thread.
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

    private RenderPaths() {
    }

    /**
     * Records one submesh draw.
     *
     * <p>⚠️ Counted where the path is <b>decided</b>, which for a batched draw is when the subject is
     * queued rather than when the call goes out — so this runs once per submesh either way, and
     * {@link #countDrawCall()} runs once per call. Keeping the two apart is the point: one instanced
     * call can carry a thousand submeshes, and a single number would hide exactly what batching
     * changes.
     */
    public static void count(RenderPath path) {
        TOTALS[path.ordinal()]++;
        THIS_FRAME[path.ordinal()]++;
    }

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
     * Rolls the frame in progress into {@link #lastFrame}.
     *
     * <p>Called from the one place that already knows a frame ended, beside the other per-frame
     * upkeep — there is no second definition of "the frame ended" in this package.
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
            out.append(path.name().toLowerCase(Locale.ROOT)).append('=')
                    .append(TOTALS[path.ordinal()]);
        }
        return out.isEmpty() ? "nothing drawn" : out.toString();
    }
}
