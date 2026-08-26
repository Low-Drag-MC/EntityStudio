package com.lowdragmc.entitystudio.core.clip;

/**
 * Per-track sampling state owned by the caller (one instance per playing clip instance).
 * A {@link Clip} itself is immutable and shared; cursors make sequential playback O(1)
 * per track without putting mutable state on the clip.
 */
public final class SampleCursors {
    final int[] cursor;
    /** The same trick for the clip's named curves, which are sampled on the same schedule. */
    final int[] curveCursor;
    final float[] scratch = new float[4];

    public SampleCursors(Clip clip) {
        this(clip.trackCount(), clip.curveCount());
    }

    public SampleCursors(int trackCount) {
        this(trackCount, 0);
    }

    public SampleCursors(int trackCount, int curveCount) {
        cursor = new int[trackCount];
        curveCursor = new int[curveCount];
        reset();
    }

    /** Invalidates all cursors (e.g. after a scrub/seek far away). Sampling still works without this. */
    public void reset() {
        java.util.Arrays.fill(cursor, -1);
        java.util.Arrays.fill(curveCursor, -1);
    }

    /**
     * Samples one of the clip's named curves at {@code t}, advancing this instance's cursor for it.
     *
     * <p>On {@link SampleCursors} rather than on {@link Clip} so the cursor array can stay
     * package-private — the same arrangement {@link Clip#sample} uses for tracks. One curve at a
     * time rather than all of them, so a caller that accumulates into its own table needs no
     * intermediate array.
     */
    public float sampleCurve(Clip clip, int curveIndex, float t) {
        curveCursor[curveIndex] = clip.curve(curveIndex).sample(t, curveCursor[curveIndex], scratch);
        return scratch[0];
    }
}
