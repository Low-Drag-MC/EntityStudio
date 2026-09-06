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
 * <p>⚠️ Three fields are {@link Configurable}, so the pane draws the bone's <b>pose</b>: where the
 * bone actually is at the playhead, in its parent's space. That is what Unreal's bone details shows
 * and where it shows it — {@code UBoneProxy::Tick} copies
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
     * {@link ITransform}'s local rule — and, for two of the three, the rows the Details pane draws.
     *
     * <p>LDLib2's own {@code transform.*} keys, so a bone's transform is labelled and laid out
     * exactly like every other transform in this editor rather than being a second, uglier answer to
     * the same question.
     */
    @Configurable(name = "transform.position", tips = "transform.position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localPosition = new Vector3f();
    // ⚠️ Declaration order is ROW order — ConfiguratorParser walks the declared fields — so these
    // three stay in the order every other transform in the editor shows them: position, rotation,
    // scale.

    /** Not {@link Configurable}: the pane edits {@link #rotationDegrees}. See there. */
    private final Quaternionf localRotation = new Quaternionf();

    /**
     * ⚠️⚠️ <b>The rotation the pane edits is euler degrees, and it is the authority while it is
     * being edited.</b> A {@code Quaternionf} field would be drawn by LDLib2's
     * {@code QuaternionAccessor}, which reads {@code getEulerAnglesXYZ} to display and rebuilds a
     * quaternion with {@code rotateXYZ} to write. That round trip is not the identity: a decomposition
     * is only unique inside {@code X,Z ∈ [-180,180], Y ∈ [-90,90]}, so typing 100 into Y produced a
     * perfectly good rotation that came back out as a different triple — and the row jumped to it on
     * the next poll, which is "值会被飞".
     *
     * <p>Photon has no such problem for exactly one reason: it stores rotations as euler
     * {@code Vector3f} and never decomposes one ({@code ShapeSetting.rotation} and friends). Unreal
     * does the same — {@code UBoneProxy::Rotation} is an {@code FRotator}. So the field is the euler,
     * and {@link #refreshFromRig()} only overwrites it when the rig means something else; see there.
     *
     * <p>Same convention as everything else in this editor: degrees, XYZ, applied in that order
     * ({@code AdditiveBake.eulerToQuaternion}), which is also what {@code QuaternionAccessor} showed —
     * so the numbers on screen did not change meaning.
     */
    @Configurable(name = "transform.rotation", tips = "transform.rotation.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE}, wheel = 1)
    private final Vector3f rotationDegrees = new Vector3f();

    @Configurable(name = "transform.scale", tips = "transform.scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localScale = new Vector3f(1, 1, 1);

    /**
     * How many refreshes a just-typed rotation is believed over a rig that does not show it yet.
     *
     * <p>⚠️ The "it already says this" guard in {@link #refreshFromRig()} has a hole one frame wide.
     * The row is written on a UI tick and the rig is re-evaluated on the next <i>frame</i>; when a
     * frame takes longer than a tick — four test clients sharing a machine, or a heavy scene — the
     * pane's next tick reads the rig <b>before</b> that frame, finds the old rotation, and dutifully
     * overwrites the typed euler with the old one's decomposition. When the rig then catches up the
     * guard compares that stale triple with the new rotation, disagrees again, and settles on the
     * new rotation's canonical triple — Y=100 comes back as Y=80 with X and Z flipped, exactly the
     * jump the guard exists to stop, only now it needs a slow frame to show. This is the other half
     * of Unreal's {@code bManipulating}: a write the pane itself just made is trusted for a moment
     * over what the rig has got round to showing. Ten ticks is half a second, far longer than any
     * frame; after that the rig is the truth again, so a write that never lands cannot pin a lie.
     */
    private static final int TYPED_GRACE_TICKS = 10;
    private int typedGraceLeft;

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
        if (!read()) {
            return;
        }
        // ⚠️ The euler is rewritten only when the rig actually means a different rotation from the
        // one already shown. Decomposing unconditionally is what made a typed value jump: the author
        // writes Y=100, the pose becomes exactly that, and the next poll re-decomposes it into the
        // equivalent canonical triple and displays THAT. This is Unreal's `bManipulating` guard
        // ({@code BoneProxy.cpp:54}) without needing a mode — "it already says this" is a question
        // the values can answer on their own.
        if (sameRotation(AdditiveBake.eulerToQuaternion(
                new float[]{rotationDegrees.x, rotationDegrees.y, rotationDegrees.z}), localRotation)) {
            typedGraceLeft = 0;   // the rig shows what the row says; nothing is owed
            return;
        }
        if (typedGraceLeft > 0) {
            // the row's own write has not reached the rig yet — see TYPED_GRACE_TICKS
            typedGraceLeft--;
            return;
        }
        float[] euler = AdditiveBake.quaternionToEuler(localRotation);
        rotationDegrees.set(euler[0], euler[1], euler[2]);
    }

    /** q and -q are the same rotation, so compare the axis-angle rather than the components. */
    private static boolean sameRotation(Quaternionf a, Quaternionf b) {
        float dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w;
        return Math.abs(dot) > 1f - 1e-5f;
    }

    /**
     * What the rows are <b>currently showing</b>, without going back to the rig — a test hook.
     *
     * <p>Deliberately not the {@link ITransform} getters: those re-read, so they would answer "what
     * is the bone doing" when the question is "what does the pane say the bone is doing". Those are
     * the same thing only while something keeps calling {@link #refreshFromRig()}, which is the part
     * worth being able to check.
     */
    /**
     * The <b>euler degrees the rotation row is showing</b> — a test hook, and the only thing that can
     * catch the bug it exists for. {@link #rowValues} hands back a quaternion, and a re-canonicalised
     * triple is the <i>same rotation</i>: a test comparing rotations cannot tell "100 about Y" from
     * the equivalent triple it used to jump to. The numbers on screen are the symptom.
     */
    public void rowEuler(Vector3f dest) {
        dest.set(rotationDegrees);
    }

    public void rowValues(Vector3f position, Quaternionf rotation, Vector3f scale) {
        position.set(localPosition);
        rotation.set(AdditiveBake.eulerToQuaternion(
                new float[]{rotationDegrees.x, rotationDegrees.y, rotationDegrees.z}));
        scale.set(localScale);
    }

    // ------------------------------------------------------------------ what the Details rows write

    // ⚠️ Separate methods from the ITransform setters below, and that separation is load-bearing
    // twice over.
    //
    // The gizmo writes `position(v)`, `rotation(q)` and `localScale(v)` (TransformGizmo:363/383/405)
    // — many times per frame, for the length of a drag. These are called once, when a field is
    // committed. So this is the only path that can honestly push ONE undo entry per edit; doing it in
    // the shared setters would push a few hundred per drag.
    //
    // And the rotation row hands back EULER, which is the value the author typed rather than a
    // decomposition of a quaternion nobody asked to be re-canonicalised. See rotationDegrees.

    @ConfigSetter(field = "localPosition")
    public void setRowPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        recorder.poseUndoable("es.clip.edit.pose_bone", jointName, () -> {
            read();
            recorder.pose(jointName, value, localRotation, localScale,
                    ClipDocument.AdditivePath.TRANSLATION);
        });
    }

    @ConfigSetter(field = "rotationDegrees")
    public void setRowRotation(Vector3f degrees) {
        if (!writable()) {
            return;
        }
        recorder.poseUndoable("es.clip.edit.pose_bone", jointName, () -> {
            read();
            rotationDegrees.set(degrees);
            recorder.pose(jointName, localPosition, AdditiveBake.eulerToQuaternion(
                            new float[]{degrees.x, degrees.y, degrees.z}), localScale,
                    ClipDocument.AdditivePath.ROTATION);
        });
        typedGraceLeft = TYPED_GRACE_TICKS;
    }

    @ConfigSetter(field = "localScale")
    public void setRowScale(Vector3f value) {
        if (!writable()) {
            return;
        }
        recorder.poseUndoable("es.clip.edit.pose_bone", jointName, () -> {
            read();
            recorder.pose(jointName, localPosition, localRotation, value,
                    ClipDocument.AdditivePath.SCALE);
        });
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

    // ⚠️ Each one names the axis set it is allowed to change. Every one of these gets the other two
    // out of a decomposed pose matrix, which does not survive being recomposed exactly — so without
    // the limit, turning a bone wrote a few parts in 10⁵ of translation as well, onto a channel the
    // author had never touched. See ClipRecorder.pose.

    @Override
    public void localPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, value, localRotation, localScale,
                ClipDocument.AdditivePath.TRANSLATION);
    }

    @Override
    public void localRotation(Quaternionf value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, value, localScale,
                ClipDocument.AdditivePath.ROTATION);
    }

    @Override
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
