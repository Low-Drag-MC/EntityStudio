package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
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
 * <p>{@link Configurable} rather than nine hand-rolled number rows: the Details pane shows this
 * object and LDLib2 draws its own three-component transform widgets, the same ones every other
 * transform in the editor uses.
 */
public final class BonePose implements IConfigurable {

    /** What the values mean when nothing has been moved. */
    public static final BonePose IDENTITY = new BonePose();

    @Configurable(name = "es.clip.bone.offset", tips = "es.clip.bone.offset.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f translation = new Vector3f();

    /**
     * ⚠️ Euler <b>degrees</b>, XYZ — not a quaternion.
     *
     * <p>Unreal's rotation curve is three {@code FVectorCurve} components in degrees
     * ({@code AnimCurveTypes.h:302-337}), and a correction is exactly the case where someone wants
     * to type "-8 degrees about X". A quaternion cannot be keyed component-wise into anything an
     * author can reason about.
     */
    @Configurable(name = "es.clip.bone.turn", tips = "es.clip.bone.turn.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE}, wheel = 1)
    private final Vector3f rotation = new Vector3f();

    @Configurable(name = "es.clip.bone.resize", tips = "es.clip.bone.resize.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f scale = new Vector3f(1f, 1f, 1f);

    /** Called whenever any of the three changes, so the preview can re-pose. */
    private transient Runnable onChanged = () -> {
    };

    public BonePose() {
    }

    public BonePose(BonePose other) {
        set(other);
    }

    public void setOnChanged(Runnable onChanged) {
        this.onChanged = onChanged;
    }

    public Vector3f translation() {
        return translation;
    }

    public Vector3f rotation() {
        return rotation;
    }

    public Vector3f scale() {
        return scale;
    }

    @ConfigSetter(field = "translation")
    public void translation(Vector3f value) {
        translation.set(value);
        onChanged.run();
    }

    @ConfigSetter(field = "rotation")
    public void rotation(Vector3f value) {
        rotation.set(value);
        onChanged.run();
    }

    @ConfigSetter(field = "scale")
    public void scale(Vector3f value) {
        scale.set(value);
        onChanged.run();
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
