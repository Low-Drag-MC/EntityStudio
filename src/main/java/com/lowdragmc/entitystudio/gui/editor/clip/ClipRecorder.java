package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Record mode's input: <b>the correction a joint's current pose implies</b>.
 *
 * <p>It writes nothing into the clip. The timeline's Additive Layer Track row polls
 * {@link #correctionOf} once per tick while its record button is on, compares the answer against
 * what its curves already produce, and keys the difference — Photon's {@code pollRecording}. It is a
 * poll rather than a callback because a callback has to be wired from every place a pose can change
 * (the gizmo, the Details pane, a script), and the one that gets forgotten fails silently.
 *
 * <h2>How the drag gets here: {@link JointPoseHandle}</h2>
 *
 * <p>The gizmo is pointed at a {@link JointPoseHandle}, not at the bone's {@code ESTransform}. That
 * is possible because LDLib2's {@code ITransform} separated "what a gizmo drags" from "a scene
 * object's transform", and it is <b>necessary</b> because {@code ESTransform} refuses world writes
 * while an animation is driving the bone — correctly, for the scene editor, and fatally for a clip
 * editor whose whole purpose is to state a pose it wants keyed.
 *
 * <p>⚠️ Before {@code ITransform} this went through a shadow transform on the scene proxy, and the
 * value survived exactly one frame before the proxy reconciled it away. The handle removed that
 * race: nothing but this class can overwrite the held pose, so there is no window to miss.
 *
 * <h2>Why a bone cannot simply be moved</h2>
 *
 * <p>A bone an animation is driving takes its world matrix from the {@code ModelPose}, not from its
 * own TRS — {@code ESTransform.localToWorld()} reads the pose directly, and its world setters refuse
 * outright. So the drag is not a transform edit here: it is held in {@link #posedJoint} until the
 * poll has turned it into a keyframe, and the pose then recomputes <i>from</i> that key. That is why
 * it stays.
 *
 * <p>The acceptance test is not "the bone moved" — it is <b>move the playhead away and back, and the
 * pose is still there</b>. The first is true of a broken implementation too.
 *
 * <h2>⚠️ It records a correction, not a pose</h2>
 *
 * <p>What gets keyed is an {@linkplain ClipDocument.AdditivePath additive layer} key, not a base
 * keyframe. That is the point of the layer and it is what Unreal does when you pose a bone in its
 * Animation Sequence editor: the animation stays as the animator made it and the fix lives beside
 * it, removable, one row on the timeline. Writing into the base would silently edit imported mocap
 * and leave no way back — and the timeline shows no base bone rows at all, exactly as Unreal's does
 * not, so the author could not even see what they had changed.
 *
 * <p>Because the preview plays the <b>baked</b> clip, the pose already includes whatever correction
 * is there. So the reported value is the inverse composition against the <i>source</i> pose
 * ({@link AdditiveBake#inverseCompose}) — "the correction that produces what you are looking at" —
 * rather than a delta stacked on the last one, which would double every time you nudged a bone twice.
 */
public final class ClipRecorder {

    private final ClipEditorState state;
    private final ClipPreviewPanel preview;

    /** What the gizmo is on, so it is re-targeted only when it actually has to move. */
    @Nullable
    private String targetedJoint;
    /** The rig the gizmo target was resolved against; a preview model swap invalidates it. */
    @Nullable
    private Skeleton targetedRig;
    /** The handle currently under the gizmo, kept so a test can drive exactly what the gizmo drives. */
    @Nullable
    private JointPoseHandle handle;

    /**
     * The local pose the gizmo (or the Details pane) last stated, and which joint it was for.
     *
     * <p><b>Released by agreement, not by a timer.</b> Once the rig's own pose matches what is held
     * here, the key has landed and the hold has nothing left to say — see {@link #posedLocal}. A
     * countdown would have been the obvious thing and would have been wrong in both directions: too
     * short and the drag is lost, too long and letting go of the record button leaves a stale pose
     * that keys itself the next time anything moves.
     */
    @Nullable
    private String posedJoint;
    private final Vector3f posedT = new Vector3f();
    private final Quaternionf posedR = new Quaternionf();
    private final Vector3f posedS = new Vector3f(1f, 1f, 1f);

    /** How close the live pose has to get before the held one is considered landed. */
    private static final float SETTLED_EPSILON = 1e-4f;

    private ClipRecorder(ClipEditorState state, ClipPreviewPanel preview) {
        this.state = state;
        this.preview = preview;
    }

    /**
     * Wires the gizmo to follow the focused joint for the life of this editor.
     *
     * <p>One owner for the gizmo target on purpose: the skeleton tree, the timeline and the details
     * panel all change what is focused, and three callers each setting the gizmo themselves is how
     * they come to disagree about what it is on.
     */
    public static ClipRecorder attach(ClipEditorState state, ClipPreviewPanel preview) {
        ClipRecorder recorder = new ClipRecorder(state, preview);
        state.addListener(recorder::retargetIfNeeded);
        return recorder;
    }

    /** Takes the gizmo off before the preview tree goes away with the closing document. */
    public void detach() {
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.setTransformGizmoTarget(null);
        }
        targetedJoint = null;
        targetedRig = null;
        handle = null;
        posedJoint = null;
    }

    private void retargetIfNeeded() {
        String joint = state.focusedJoint();
        Skeleton rig = preview.skeleton();
        if (java.util.Objects.equals(joint, targetedJoint) && rig == targetedRig) {
            return;
        }
        targetedJoint = joint;
        targetedRig = rig;
        handle = joint == null ? null : new JointPoseHandle(state, this, joint);
        preview.focusJoint(handle);
    }

    /** What the gizmo is dragging, or null. Public so a scenario can drive the real entry point. */
    @Nullable
    public JointPoseHandle handle() {
        return handle;
    }

    // ------------------------------------------------------------------ the pose being stated

    /** Records a pose the author dragged or typed. The poll is what turns it into a key. */
    public void capture(String jointName, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        posedJoint = jointName;
        posedT.set(translation);
        posedR.set(rotation);
        posedS.set(scale);
    }

    /** Drops the held pose — used when a record session ends without it ever being keyed. */
    public void clearPosed() {
        posedJoint = null;
    }

    /** Whether a pose is being held for a joint — a test hook, and what the Details pane greys on. */
    public boolean isHolding(@Nullable String jointName) {
        return posedJoint != null && posedJoint.equals(jointName);
    }

    // ------------------------------------------------------------------ reading the rig

    private static final Vector3f NO_SCALE = new Vector3f(1f, 1f, 1f);

    /**
     * The joint's matrix in the preview tree's root space, or null when nothing is previewed.
     *
     * <p>Straight off {@code ESTransform.localToWorld()}, which for a driven bone <b>is</b> the
     * pose's answer. Before {@code ITransform} the editor had to fold that back into a shadow
     * transform by hand every frame; it never has to now.
     */
    @Nullable
    public Matrix4f jointWorld(String jointName, Matrix4f dest) {
        ESTransform transform = boneTransform(jointName);
        return transform == null ? null : dest.set(transform.localToWorld());
    }

    /** The space the joint's local pose is expressed in — its parent's matrix. */
    @Nullable
    public Matrix4f jointParentSpace(String jointName, Matrix4f dest) {
        ESTransform transform = boneTransform(jointName);
        return transform == null ? null : transform.parentSpace(dest);
    }

    /**
     * The joint's <b>local, parent-relative</b> pose right now: the held one while it still says
     * something the rig does not, otherwise the rig's own.
     *
     * <p>⚠️ Not {@code ESTransform.localPosition()}. For a bone an animation is driving, that field
     * is the bone's <i>reference</i> pose and says nothing about where the bone is — the pose is in
     * {@code localToWorld()}. Reading the field would put the gizmo on the T-pose while the
     * character stands somewhere else.
     *
     * <p>The hold releases itself the moment the two agree: that is the signal the key landed and
     * the pose recomputed <i>from</i> it.
     *
     * @return false when nothing is previewed, so a caller can tell that from "no correction"
     */
    public boolean posedLocal(String jointName, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        ESTransform transform = boneTransform(jointName);
        if (transform == null) {
            return false;
        }
        Matrix4f world = new Matrix4f(transform.localToWorld());
        Matrix4f local = transform.parentSpace(new Matrix4f()).invert().mul(world);
        local.getTranslation(translation);
        local.getScale(scale);
        local.getUnnormalizedRotation(rotation).normalize();
        if (!jointName.equals(posedJoint)) {
            return true;
        }
        if (translation.distanceSquared(posedT) <= SETTLED_EPSILON * SETTLED_EPSILON
                && scale.distanceSquared(posedS) <= SETTLED_EPSILON * SETTLED_EPSILON
                && Math.abs(rotation.dot(posedR)) >= 1f - SETTLED_EPSILON) {
            posedJoint = null;   // landed
            return true;
        }
        translation.set(posedT);
        rotation.set(posedR);
        scale.set(posedS);
        return true;
    }

    @Nullable
    private ESTransform boneTransform(String jointName) {
        ESObject bone = preview.boneObject(preview.jointIndex(jointName));
        return bone == null ? null : bone.transform();
    }

    // ------------------------------------------------------------------ the poll's answer

    /**
     * The correction that would produce the joint's current pose, for one axis set.
     *
     * @return null when nothing is previewed, so the caller can tell "no correction" (all zeros, or
     *         all ones for scale) from "there is nothing to look at"
     */
    @Nullable
    public float[] correctionOf(String jointName, ClipDocument.AdditivePath path) {
        Vector3f posedTranslation = new Vector3f();
        Quaternionf posedRotation = new Quaternionf();
        Vector3f posedScale = new Vector3f(NO_SCALE);
        if (!posedLocal(jointName, posedTranslation, posedRotation, posedScale)) {
            return null;
        }
        float time = state.snap(state.playhead());
        Vector3f baseT = new Vector3f();
        Quaternionf baseR = new Quaternionf();
        Vector3f baseS = new Vector3f(NO_SCALE);
        AdditiveBake.baseTransform(state.document.sourceAsset(), preview.skeleton(), jointName, time,
                baseT, baseR, baseS);

        Vector3f offset = new Vector3f();
        Quaternionf turn = new Quaternionf();
        Vector3f resize = new Vector3f();
        AdditiveBake.inverseCompose(baseT, baseR, baseS, posedTranslation, posedRotation, posedScale,
                offset, turn, resize);
        return switch (path) {
            case TRANSLATION -> new float[]{offset.x, offset.y, offset.z};
            case ROTATION -> AdditiveBake.quaternionToEuler(turn);
            case SCALE -> new float[]{resize.x, resize.y, resize.z};
        };
    }
}
