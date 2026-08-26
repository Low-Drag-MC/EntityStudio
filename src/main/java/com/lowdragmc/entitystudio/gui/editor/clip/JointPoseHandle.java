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
 * it on the next frame. But a clip editor in record mode is exactly the case where the drag <i>is</i>
 * meaningful — it is not trying to move the bone, it is stating a pose it wants keyed. Pointing the
 * gizmo at the {@code ESTransform} would make the drag do nothing at all, silently.
 *
 * <p>So the gizmo is pointed at this instead. It <b>reads</b> the joint's live pose (so the gizmo
 * sits on the posed bone, not on its reference pose) and <b>writes</b> into {@link ClipRecorder},
 * whose per-tick poll turns it into an additive keyframe. The bone's transform is never written to
 * by anything here — the pose recomputes from the key, which is what makes the change stay.
 *
 * <h2>⚠️ A write outside record mode is refused, not swallowed</h2>
 *
 * <p>Same rule as {@code ESTransform}'s, for the same reason: with nothing recording there is
 * nowhere for the value to go, and a gizmo that appeared to move a bone that is not being recorded
 * would be a lie the author only discovers when they scrub away. The Details pane says it in words
 * ({@code es.clip.details.pose_locked}); this is the half that enforces it.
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
        recorder.capture(jointName, value, localRotation, localScale);
    }

    @Override
    public void localRotation(Quaternionf value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.capture(jointName, localPosition, value, localScale);
    }

    @Override
    public void localScale(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.capture(jointName, localPosition, localRotation, value);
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
        recorder.capture(jointName, local, localRotation, localScale);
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
        recorder.capture(jointName, localPosition, local, localScale);
    }

    private boolean writable() {
        return state.writable && state.isRecording();
    }
}
