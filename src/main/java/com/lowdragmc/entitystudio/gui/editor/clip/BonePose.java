package com.lowdragmc.entitystudio.gui.editor.clip;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A bone the author has moved but not yet keyed — Unreal's {@code FAnimNode_ModifyBone}.
 *
 * <p>As in Unreal, a bone is dragged in the viewport whenever you like, stays put while the animation plays around
 * it, and Key commits it; there is no mode to arm first (see {@link ClipRecorder}). {@code UAnimPreviewInstance}'s
 * {@code BoneControllers} (these) are applied on top of the evaluated pose every frame
 * ({@code FAnimPreviewInstanceProxy::ApplyBoneControllers}), and {@code SetKey} converts them into transform curves
 * at the current time and then clears them.
 *
 * <p>A correction, not a pose, and time-independent. The values are what an
 * {@linkplain ClipDocument.AdditivePath additive layer} key holds (an offset, a turn in euler degrees, a scale
 * factor), composed onto whatever the clip already produces for that joint. Time-independent because Unreal's
 * modify-bone node has no notion of the current frame either: scrubbing carries the drag along until it is keyed,
 * which is what makes "pose it here, scrub there, key it there" work.
 *
 * <p>Nothing shows these numbers, and nothing should. When they were {@code @Configurable} the Details pane drew
 * them, and selecting a bone on a plainly animating clip showed {@code 0,0,0 / 0,0,0 / 1,1,1} at every frame:
 * correct for a correction nobody has made, and useless where the pane should say where the bone is. Unreal shows
 * the bone's pose there and never a modify-bone node's fields. See {@link JointPoseHandle}.
 */
public final class BonePose {

    /** What the values mean when nothing has been moved. */
    public static final BonePose IDENTITY = new BonePose();

    private final Vector3f translation = new Vector3f();

    /** Euler degrees, XYZ — not a quaternion, for the reason given on {@link ClipDocument.AdditivePath}. */
    private final Vector3f rotation = new Vector3f();

    private final Vector3f scale = new Vector3f(1f, 1f, 1f);

    public BonePose() {}

    public BonePose(BonePose other) {
        set(other);
    }

    /**
     * Live, and mutated in place by whoever poses the bone ({@link ClipRecorder#pose}). The caller tells the
     * document afterwards ({@link ClipDocument#posesChanged}), because it also knows whether anything else has to be
     * told.
     */
    public Vector3f translation() {
        return translation;
    }

    public Vector3f rotation() {
        return rotation;
    }

    public Vector3f scale() {
        return scale;
    }

    public void set(BonePose other) {
        translation.set(other.translation);
        rotation.set(other.rotation);
        scale.set(other.scale);
    }

    public void reset() {
        translation.set(0f, 0f, 0f);
        rotation.set(0f, 0f, 0f);
        scale.set(1f, 1f, 1f);
    }

    /** Whether this moves the bone at all. Below this, a drag is a click that did not quite miss. */
    private static final float EPSILON = 1e-5f;

    public boolean isIdentity() {
        return translation.lengthSquared() <= EPSILON * EPSILON
                && rotation.lengthSquared() <= EPSILON * EPSILON
                && Math.abs(scale.x - 1f) <= EPSILON
                && Math.abs(scale.y - 1f) <= EPSILON
                && Math.abs(scale.z - 1f) <= EPSILON;
    }

    /** The turn as a quaternion, in the convention the bake composes with. */
    public Quaternionf turn() {
        return AdditiveBake.eulerToQuaternion(new float[] {rotation.x, rotation.y, rotation.z});
    }

    /** {@code {tx,ty,tz}}, {@code {rx,ry,rz}} degrees or {@code {sx,sy,sz}} for one path. */
    public float[] valuesFor(ClipDocument.AdditivePath path) {
        return switch (path) {
            case TRANSLATION -> new float[] {translation.x, translation.y, translation.z};
            case ROTATION -> new float[] {rotation.x, rotation.y, rotation.z};
            case SCALE -> new float[] {scale.x, scale.y, scale.z};
        };
    }

    @Override
    public String toString() {
        return "BonePose[t=" + translation + ", r=" + rotation + "deg, s=" + scale + "]";
    }
}
