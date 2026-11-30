package com.lowdragmc.entitystudio.core.clip;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Arrays;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
    final Vector3f retargetVec = new Vector3f();
    final Quaternionf retargetQuat = new Quaternionf();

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
        Arrays.fill(cursor, -1);
        Arrays.fill(curveCursor, -1);
        if (baseCursors != null) {
            baseCursors.reset();
        }
    }

    /**
     * Scratch for an additive clip whose base pose moves with it ({@link AdditiveBasePose#ANIM_SCALED}).
     *
     * <p>Here rather than on {@link AdditiveSampler} because a sampler is shared by every entity
     * playing the clip while this object belongs to one playing instance — the evaluator runs in
     * parallel, and a scratch pose on the shared object would be two threads writing one array.
     * Allocated on first use, so a clip that is not additive never pays for it.
     */
    private LocalPose additiveBase;

    private SampleCursors baseCursors;

    LocalPose additiveBase(int joints) {
        if (additiveBase == null || additiveBase.size() != joints) {
            additiveBase = new LocalPose(joints);
        }
        return additiveBase;
    }

    SampleCursors additiveBaseCursors(Clip baseClip) {
        if (baseCursors == null || baseCursors.cursor.length != baseClip.trackCount()) {
            baseCursors = new SampleCursors(baseClip);
        }
        return baseCursors;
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
