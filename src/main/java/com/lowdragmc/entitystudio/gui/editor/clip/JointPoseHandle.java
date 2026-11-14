package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.ITransform;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the viewport's gizmo drags in the clip editor: a joint's pose, not a transform. LDLib2's {@code ITransform} was
 * separated out for exactly this; its javadoc says "anything else with a transform of its own can implement it
 * instead of mirroring one", and that one "whose world matrix comes from somewhere else entirely — a bone driven by
 * an animation — is entitled to refuse".
 *
 * <p>The bone's own {@code ESTransform} cannot be the target. It refuses world-space writes while an animation drives
 * the bone, which is right for the scene editor (the pose would overwrite the write on the next frame), but in a clip
 * editor the drag states a pose, and pointed at the {@code ESTransform} it would silently do nothing. So the gizmo is
 * pointed at this instead: it reads the joint's live pose (so the gizmo sits on the posed bone, not its reference
 * pose) and writes a {@link BonePose}, Unreal's modify-bone override, which the bake composes back on at once, so the
 * bone lands where it was dragged and stays there until it is keyed or reset.
 *
 * <p>No mode to arm first: a drag always takes, on any bone, at any time, as in Unreal (see {@link ClipRecorder}). The
 * only refusal left is a read-only clip, which cannot be edited at all and says so everywhere else too.
 *
 * <p>Local, parent-relative, because that is what a correction is: the gizmo drags in world space, and an additive
 * correction composes against the joint's local base transform ({@code AdditiveBake.inverseCompose}), so the world
 * write is converted through the parent's matrix here, once, rather than in three places.
 *
 * <p>It is also what the Details pane shows, as Unreal's {@code UBoneProxy}: three fields are {@link Configurable}, so
 * the pane draws the bone's pose, where it is at the playhead in its parent's space. {@code UBoneProxy::Tick} copies
 * {@code Component->GetBoneSpaceTransforms()[BoneIndex]} into {@code Location/Rotation/Scale} every frame, and editing
 * one applies the difference to the modify-bone override ({@code PostEditChangeProperty}). Showing the
 * {@link BonePose}, the correction, instead read {@code 0,0,0 / 0,0,0 / 1,1,1} at every frame on a plainly animating
 * clip; a correction only has to exist at the moment Key turns it into a keyframe.
 */
public final class JointPoseHandle implements ITransform, IConfigurable {

    private final ClipEditorState state;
    private final ClipRecorder recorder;
    private final String jointName;

    /**
     * The joint's local pose. Scratch for the read accessors (handed straight back, per {@link ITransform}'s local
     * rule) and, for two of the three, the rows the Details pane draws. LDLib2's own {@code transform.*} keys, so a
     * bone's transform is labelled and laid out like every other transform in this editor.
     */
    @Configurable(name = "transform.position", tips = "transform.position.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localPosition = new Vector3f();
    // Declaration order is row order (ConfiguratorParser walks the declared fields), so these three stay in the
    // order every other transform in the editor shows: position, rotation, scale.

    /** Not {@link Configurable}: the pane edits {@link #rotationDegrees}. See there. */
    private final Quaternionf localRotation = new Quaternionf();

    /**
     * The rotation the pane edits is euler degrees, and it is the authority while it is being edited. A
     * {@code Quaternionf} field would be drawn by LDLib2's {@code QuaternionAccessor}, which displays
     * {@code getEulerAnglesXYZ} and writes back with {@code rotateXYZ}. That round trip is not the identity: a
     * decomposition is only unique inside {@code X,Z ∈ [-180,180], Y ∈ [-90,90]}, so typing 100 into Y gave a good
     * rotation that came back out as a different triple, and the row jumped to it on the next poll.
     *
     * <p>Photon avoids this by storing rotations as euler {@code Vector3f} and never decomposing one
     * ({@code ShapeSetting.rotation} and friends); Unreal's {@code UBoneProxy::Rotation} is likewise an
     * {@code FRotator}. So the field is the euler, and {@link #refreshFromRig()} only overwrites it when the rig means
     * something else.
     *
     * <p>Degrees, XYZ, applied in that order ({@code AdditiveBake.eulerToQuaternion}), as everywhere else in this
     * editor and as {@code QuaternionAccessor} showed, so the numbers on screen did not change meaning.
     */
    @Configurable(name = "transform.rotation", tips = "transform.rotation.tips")
    @ConfigNumber(
            range = {-Float.MAX_VALUE, Float.MAX_VALUE},
            wheel = 1)
    private final Vector3f rotationDegrees = new Vector3f();

    @Configurable(name = "transform.scale", tips = "transform.scale.tips")
    @ConfigNumber(range = {-Float.MAX_VALUE, Float.MAX_VALUE})
    private final Vector3f localScale = new Vector3f(1, 1, 1);

    /**
     * How many refreshes a just-typed rotation is believed over a rig that does not show it yet.
     *
     * <p>The "it already says this" guard in {@link #refreshFromRig()} has a hole one frame wide. The row is written
     * on a UI tick and the rig re-evaluated on the next frame; when a frame takes longer than a tick (a heavy scene,
     * several clients sharing a machine), the pane's next tick reads the rig before that frame, finds the old
     * rotation, and overwrites the typed euler with the old one's decomposition. When the rig catches up, the guard
     * compares that stale triple with the new rotation, disagrees, and settles on the new rotation's canonical
     * triple: Y=100 comes back as Y=80 with X and Z flipped, the very jump the guard exists to stop. This is the other
     * half of Unreal's {@code bManipulating}: a write the pane just made is trusted for a moment over what the rig
     * shows. Ten ticks is half a second, far longer than any frame; after that the rig is the truth again, so a write
     * that never lands cannot pin a lie.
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
     * Pulls the pose into the fields — {@code UBoneProxy::Tick}, for its reason: a configurator row reads the field,
     * not a getter, so nothing shows the bone moving unless something writes the field. Called once a tick by the
     * pane that draws it; a bone nobody is looking at is not read at all.
     */
    public void refreshFromRig() {
        if (!read()) {
            return;
        }
        // The euler is rewritten only when the rig means a different rotation from the one shown. Decomposing
        // unconditionally made a typed value jump: Y=100 becomes the pose, and the next poll re-decomposes it into
        // the equivalent canonical triple and displays that. Unreal's `bManipulating` guard in UBoneProxy::Tick,
        // without needing a mode: "it already says this" is a question the values can answer on their own.
        if (sameRotation(
                AdditiveBake.eulerToQuaternion(new float[] {rotationDegrees.x, rotationDegrees.y, rotationDegrees.z}),
                localRotation)) {
            typedGraceLeft = 0; // the rig shows what the row says; nothing is owed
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

    // ------------------------------------------------------------------ what the Details rows write

    // Separate from the ITransform setters below, for two reasons. The gizmo writes `position(v)`, `rotation(q)`
    // and `localScale(v)` many times per frame for the length of a drag; these are called once, when a field is
    // committed, so this is the only path that can push one undo entry per edit (in the shared setters it would
    // push hundreds per drag). And the rotation row hands back euler, the value the author typed, rather than a
    // decomposition of a quaternion nobody asked to be re-canonicalised (see rotationDegrees).

    @ConfigSetter(field = "localPosition")
    public void setRowPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        recorder.poseUndoable("es.clip.edit.pose_bone", jointName, () -> {
            read();
            recorder.pose(jointName, value, localRotation, localScale, ClipDocument.AdditivePath.TRANSLATION);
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
            recorder.pose(
                    jointName,
                    localPosition,
                    AdditiveBake.eulerToQuaternion(new float[] {degrees.x, degrees.y, degrees.z}),
                    localScale,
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
            recorder.pose(jointName, localPosition, localRotation, value, ClipDocument.AdditivePath.SCALE);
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
        return world == null
                ? new Quaternionf()
                : Rotations.of(world, new Quaternionf()).normalize();
    }

    // ------------------------------------------------------------------ writing

    // Each one names the axis set it may change: the other two come out of a decomposed pose matrix, which does
    // not survive being recomposed exactly, so turning a bone would also write noise into translation. See
    // ClipRecorder.pose.

    @Override
    public void localPosition(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, value, localRotation, localScale, ClipDocument.AdditivePath.TRANSLATION);
    }

    @Override
    public void localRotation(Quaternionf value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, value, localScale, ClipDocument.AdditivePath.ROTATION);
    }

    @Override
    public void localScale(Vector3f value) {
        if (!writable()) {
            return;
        }
        read();
        recorder.pose(jointName, localPosition, localRotation, value, ClipDocument.AdditivePath.SCALE);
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
        Vector3f local = AffineInverse.invert(parent).transformPosition(new Vector3f(worldPosition));
        recorder.pose(jointName, local, localRotation, localScale, ClipDocument.AdditivePath.TRANSLATION);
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
        Quaternionf parentRotation = Rotations.of(parent, new Quaternionf()).normalize();
        Quaternionf local = parentRotation.invert().mul(worldRotation, new Quaternionf());
        recorder.pose(jointName, localPosition, local, localScale, ClipDocument.AdditivePath.ROTATION);
    }

    private boolean writable() {
        return state.writable;
    }
}
