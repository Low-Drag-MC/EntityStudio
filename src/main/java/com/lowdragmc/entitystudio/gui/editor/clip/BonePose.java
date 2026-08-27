package com.lowdragmc.entitystudio.gui.editor.clip;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A bone the author has moved but not yet keyed — Unreal's {@code FAnimNode_ModifyBone}.
 *
 * <h2>The interaction this exists to make possible</h2>
 *
 * <p>In Unreal you drag a bone in the viewport <b>whenever you like</b>, it stays where you put it
 * while the animation keeps playing around it, and then you press <b>Key</b> to commit it. There is
 * no mode to arm first. {@code UAnimPreviewInstance} is that in two pieces:
 * {@code BoneControllers} (these) are applied on top of the evaluated pose every frame
 * ({@code FAnimPreviewInstanceProxy::ApplyBoneControllers}, {@code AnimPreviewInstance.cpp:203}),
 * and {@code SetKey()} converts them into transform curves at the current time
 * ({@code :339-403}) and then clears them.
 *
 * <p>⚠️ The previous version of this editor invented a different model — arm a record button on a
 * timeline row, then drag — and it was unusable: a drag outside record mode did nothing at all and
 * said nothing, which is indistinguishable from a broken gizmo. This is the third time inventing
 * where copying was available.
 *
 * <h2>⚠️ It is a correction, not a pose, and it is time-independent</h2>
 *
 * <p>The values here are the same thing an {@linkplain ClipDocument.AdditivePath additive layer}
 * key holds: an offset, a turn in euler degrees, and a scale factor, composed onto whatever the
 * clip already produces for that joint. Time-independent because Unreal's is: a modify-bone node
 * has no notion of the current frame, it just runs. Scrubbing therefore carries the drag with you
 * until you key it — which is what makes "pose it here, scrub there, key it there" work.
 *
 * <p>⚠️ <b>Nothing shows these numbers, and nothing should.</b> They were {@code @Configurable} for a
 * while and the Details pane drew them — so selecting a bone on a clip that was plainly animating
 * showed {@code 0,0,0 / 0,0,0 / 1,1,1} at every frame. That is the correct value of a correction
 * nobody has made yet, and it is useless: the pane is where "where is this bone" is answered. Unreal
 * shows the bone's <i>pose</i> there and never shows a modify-bone node's fields at all. See
 * {@link JointPoseHandle}.
 */
public final class BonePose {

    /** What the values mean when nothing has been moved. */
    public static final BonePose IDENTITY = new BonePose();

    private final Vector3f translation = new Vector3f();

    /**
     * ⚠️ Euler <b>degrees</b>, XYZ — not a quaternion.
     *
     * <p>Unreal's rotation curve is three {@code FVectorCurve} components in degrees
     * ({@code AnimCurveTypes.h:302-337}), and a correction is exactly the case where someone wants
     * to type "-8 degrees about X". A quaternion cannot be keyed component-wise into anything an
     * author can reason about.
     */
    private final Vector3f rotation = new Vector3f();

    private final Vector3f scale = new Vector3f(1f, 1f, 1f);

    public BonePose() {
    }

    public BonePose(BonePose other) {
        set(other);
    }

    /**
     * Live, and mutated in place by whoever poses the bone — {@link ClipRecorder#pose}. The caller
     * tells the document afterwards ({@link ClipDocument#posesChanged}), because it also knows
     * whether anything else has to be told.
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
        return AdditiveBake.eulerToQuaternion(new float[]{rotation.x, rotation.y, rotation.z});
    }

    /** {@code {tx,ty,tz}}, {@code {rx,ry,rz}} degrees or {@code {sx,sy,sz}} for one path. */
    public float[] valuesFor(ClipDocument.AdditivePath path) {
        return switch (path) {
            case TRANSLATION -> new float[]{translation.x, translation.y, translation.z};
            case ROTATION -> new float[]{rotation.x, rotation.y, rotation.z};
            case SCALE -> new float[]{scale.x, scale.y, scale.z};
        };
    }

    @Override
    public String toString() {
        return "BonePose[t=" + translation + ", r=" + rotation + "deg, s=" + scale + "]";
    }
}
