package com.lowdragmc.entitystudio.gui.editor.clip;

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
 */
public final class JointPoseHandle implements ITransform {

    private final ClipEditorState state;
    private final ClipRecorder recorder;
    private final String jointName;

    /** Scratch for the read accessors. Handed straight back, per {@link ITransform}'s local rule. */
    private final Vector3f localPosition = new Vector3f();
    private final Quaternionf localRotation = new Quaternionf();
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

    @Override
    public void localPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, value, localRotation, localScale);
    }

    @Override
    public void localRotation(Quaternionf value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, value, localScale);
    }

    @Override
    public void localScale(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, localRotation, value);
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
        recorder.pose(jointName, local, localRotation, localScale);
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
        recorder.pose(jointName, localPosition, local, localScale);
    }

    private boolean writable() {
        return state.writable;
    }
}
