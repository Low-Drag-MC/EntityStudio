package com.lowdragmc.entitystudio.core.clip;

/**
 * Per-track sampling state owned by the caller (one instance per playing clip instance).
 * A {@link Clip} itself is immutable and shared; cursors make sequential playback O(1)
 * per track without putting mutable state on the clip.
 */
public final class SampleCursors {
    final int[] cursor;
    final float[] scratch = new float[4];

    public SampleCursors(Clip clip) {
        this(clip.trackCount());
    }

    public SampleCursors(int trackCount) {
        cursor = new int[trackCount];
        reset();
    }

    /** Invalidates all cursors (e.g. after a scrub/seek far away). Sampling still works without this. */
    public void reset() {
        java.util.Arrays.fill(cursor, -1);
    }
}
