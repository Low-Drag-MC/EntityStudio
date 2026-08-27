package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.ITransform;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the viewport's gizmo actually drags in the clip editor: <b>a joint's pose</b>, not a
 * transform.
 *
 * <p>This exists because of LDLib2's {@code ITransform}, and it is the thing that interface was
 * separated out for — its own javadoc says so: <i>"anything else with a transform of its own can
 * implement it instead of mirroring one"</i>, and <i>"one whose world matrix comes from somewhere
 * else entirely — a bone driven by an animation — is entitled to refuse"</i>.
 *
 * <h2>⚠️ Why the bone's own {@code ESTransform} cannot be the target here</h2>
 *
 * <p>{@code ESTransform} <b>refuses</b> world-space writes while an animation is driving the bone,
 * and that is right for the scene editor: there is nothing to write to, and the pose would overwrite
 * it on the next frame. But a clip editor is exactly the case where the drag <i>is</i> meaningful —
 * it is not trying to move the bone, it is stating a pose. Pointing the gizmo at the
 * {@code ESTransform} would make the drag do nothing at all, silently.
 *
 * <p>So the gizmo is pointed at this instead. It <b>reads</b> the joint's live pose (so the gizmo
 * sits on the posed bone, not on its reference pose) and <b>writes</b> a {@link BonePose} — Unreal's
 * modify-bone override, which the bake composes back on immediately, so the bone lands where it was
 * dragged and stays there until it is keyed or reset.
 *
 * <h2>⚠️ There is no mode to arm first</h2>
 *
 * <p>A drag always takes, on any bone, at any time — which is Unreal's behaviour and the only
 * behaviour an author can discover. The previous version required a record button on a timeline row
 * to be armed first, and a drag outside that did nothing whatsoever and said nothing: exactly what a
 * broken gizmo looks like. The only refusal left is a read-only clip, which cannot be edited at all
 * and says so everywhere else too.
 *
 * <h2>Local, parent-relative — because that is what a correction is</h2>
 *
 * <p>The gizmo drags in world space; an additive correction composes against the joint's <b>local</b>
 * base transform ({@code AdditiveBake.inverseCompose}). So the world write is converted through the
 * parent's matrix here, once, rather than at the three places that would otherwise each need to.
 *
 * <h2>It is also what the Details pane shows — Unreal's {@code UBoneProxy}</h2>
 *
 * <p>⚠️ The three fields are {@link Configurable}, so the pane draws the bone's <b>pose</b>: where
 * the bone actually is at the playhead, in its parent's space. That is what Unreal's bone details
 * shows and where it shows it — {@code UBoneProxy::Tick} copies
 * {@code Component->GetBoneSpaceTransforms()[BoneIndex]} into {@code Location/Rotation/Scale} every
 * frame ({@code BoneProxy.cpp:52-105}), and editing one applies the difference to the modify-bone
 * override ({@code :561-629}).
 *
 * <p>The previous version showed the {@link BonePose} instead — the <b>correction</b>. On a clip that
 * is plainly animating, every row read {@code 0,0,0 / 0,0,0 / 1,1,1} at every frame, because that is
 * what an unmodified correction is. It is also a number nobody needs to see: a correction only has to
 * exist at the moment Key turns it into a keyframe.
 */
public final class JointPoseHandle implements ITransform, IConfigurable {

    private final ClipEditorState state;
    private final ClipRecorder recorder;
    private final String jointName;

    /**
     * The joint's local pose. Scratch for the read accessors — handed straight back, per
     * {@link ITransform}'s local rule — and the rows the Details pane draws.
     *
     * <p>LDLib2's own {@code transform.*} keys, so a bone's transform is labelled and laid out
     * exactly like every other transform in this editor rather than being a second, uglier answer to
     * the same question. The rotation is a quaternion for the same reason: LDLib2 shows one as euler
     * degrees, which is what an author types.
     */
    @Configurable(name = "transform.position", tips = "transform.position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localPosition = new Vector3f();
    @Configurable(name = "transform.rotation", tips = "transform.rotation.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE}, wheel = 1)
    private final Quaternionf localRotation = new Quaternionf();
    @Configurable(name = "transform.scale", tips = "transform.scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localScale = new Vector3f(1, 1, 1);

    JointPoseHandle(ClipEditorState state, ClipRecorder recorder, String jointName) {
        this.state = state;
        this.recorder = recorder;
        this.jointName = jointName;
    }

    public String jointName() {
        return jointName;
    }

    // ------------------------------------------------------------------ reading

    /** Refreshes the scratch from the joint's current pose. @return false when there is no rig. */
    private boolean read() {
        return recorder.posedLocal(jointName, localPosition, localRotation, localScale);
    }

    /**
     * Pulls the pose into the fields — {@code UBoneProxy::Tick}, and for its reason.
     *
     * <p>A configurator row reads the <b>field</b>, not a getter ({@code ConfiguratorParser:124-130}),
     * so nothing shows the bone moving unless something writes the field. Called once a tick by the
     * pane that draws it; a bone nobody is looking at is not read at all.
     */
    public void refreshFromRig() {
        read();
    }

    /**
     * What the rows are <b>currently showing</b>, without going back to the rig — a test hook.
     *
     * <p>Deliberately not the {@link ITransform} getters: those re-read, so they would answer "what
     * is the bone doing" when the question is "what does the pane say the bone is doing". Those are
     * the same thing only while something keeps calling {@link #refreshFromRig()}, which is the part
     * worth being able to check.
     */
    public void rowValues(Vector3f position, Quaternionf rotation, Vector3f scale) {
        position.set(localPosition);
        rotation.set(localRotation);
        scale.set(localScale);
    }

    @Override
    public Vector3f localPosition() {
        read();
        return localPosition;
    }

    @Override
    public Quaternionf localRotation() {
        read();
        return localRotation;
    }

    @Override
    public Vector3f localScale() {
        read();
        return localScale;
    }

    @Override
    public Vector3f position() {
        Matrix4f world = recorder.jointWorld(jointName, new Matrix4f());
        return world == null ? new Vector3f() : world.getTranslation(new Vector3f());
    }

    @Override
    public Quaternionf rotation() {
        Matrix4f world = recorder.jointWorld(jointName, new Matrix4f());
        return world == null ? new Quaternionf()
                : world.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    // ------------------------------------------------------------------ writing

    // ⚠️ @ConfigSetter, so a number typed into the Details pane goes down the same path a gizmo drag
    // does — one writer for "put this bone here", not two. The read() first is what keeps the other
    // two axis sets at the pose rather than at whatever the fields last held.
    //
    // ⚠️ And each one names the axis set it is allowed to change. Every one of these gets the other
    // two out of a decomposed pose matrix, which does not survive being recomposed exactly — so
    // without the limit, turning a bone wrote a few parts in 10⁵ of translation as well, onto a
    // channel the author had never touched. See ClipRecorder.pose.

    @Override
    @ConfigSetter(field = "localPosition")
    public void localPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, value, localRotation, localScale,
                ClipDocument.AdditivePath.TRANSLATION);
    }

    @Override
    @ConfigSetter(field = "localRotation")
    public void localRotation(Quaternionf value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, value, localScale,
                ClipDocument.AdditivePath.ROTATION);
    }

    @Override
    @ConfigSetter(field = "localScale")
    public void localScale(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, localRotation, value,
                ClipDocument.AdditivePath.SCALE);
    }

    @Override
    public void position(Vector3f worldPosition) {
        if (!writable()) {
            return;
        }
        Matrix4f parent = recorder.jointParentSpace(jointName, new Matrix4f());
        if (parent == null || !read()) {
            return;
        }
        Vector3f local = parent.invert().transformPosition(new Vector3f(worldPosition));
        recorder.pose(jointName, local, localRotation, localScale,
                ClipDocument.AdditivePath.TRANSLATION);
    }

    @Override
    public void rotation(Quaternionf worldRotation) {
        if (!writable()) {
            return;
        }
        Matrix4f parent = recorder.jointParentSpace(jointName, new Matrix4f());
        if (parent == null || !read()) {
            return;
        }
        Quaternionf parentRotation = parent.getUnnormalizedRotation(new Quaternionf()).normalize();
        Quaternionf local = parentRotation.invert().mul(worldRotation, new Quaternionf());
        recorder.pose(jointName, localPosition, local, localScale,
                ClipDocument.AdditivePath.ROTATION);
    }

    private boolean writable() {
        return state.writable;
    }
}
