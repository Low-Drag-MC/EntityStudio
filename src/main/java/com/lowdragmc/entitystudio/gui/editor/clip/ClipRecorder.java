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
 * Posing bones, and turning a pose into a keyframe — Unreal's {@code UAnimPreviewInstance}.
 *
 * <h2>⚠️ The model, copied rather than invented</h2>
 *
 * <p>Two tiers, and this is the whole interaction:
 *
 * <ol>
 *   <li><b>Drag a bone whenever you like.</b> It becomes a {@link BonePose} — Unreal's
 *       {@code FAnimNode_ModifyBone} — which the bake composes on top of the clip at every time, so
 *       the bone stays where you put it and the animation keeps playing around it. No mode to arm
 *       first ({@code AnimPreviewInstance.cpp:203}).</li>
 *   <li><b>Press Key.</b> Every posed bone becomes an additive keyframe at the playhead, and the
 *       poses are cleared because the curve now produces the same thing
 *       ({@code FAnimPreviewInstanceProxy::SetKeyImplementation}, {@code :339-403}).</li>
 * </ol>
 *
 * <p>The previous version of this class had a <b>record button</b> to arm first, which is Photon's
 * shape for recording a live particle object and is not Unreal's for editing an animation. Dragging
 * a bone outside that mode did nothing whatsoever and reported nothing, which is exactly what a
 * broken gizmo looks like.
 *
 * <h2>⚠️ A selected but unmoved bone still gets a key</h2>
 *
 * <p>An identity one, which is Unreal's rule ({@code :379-393}: <i>"if they're selected, we should
 * add to the modifyBone list even if they're not modified, so that they can key that point"</i>).
 * That is how an author pins "no correction here" on a frame — without it there is no way to make a
 * correction end, because one key holds for the whole clip.
 *
 * <h2>⚠️ It keys a correction, not a pose</h2>
 *
 * <p>Into the {@linkplain ClipDocument.AdditivePath additive layer}, never into the base tracks. The
 * animation stays as the animator made it and the fix lives beside it, removable, one row on the
 * timeline. Writing into the base would silently rewrite imported mocap with no way back — and the
 * timeline shows no base bone rows at all, exactly as Unreal's does not, so the author could not
 * even see what they had changed.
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
        // The begin/end pair a gizmo drag never had: the viewport's own mouse down and up, in the
        // capture phase so nothing in between can swallow them. Whatever the drag did to the focused
        // bone between the two becomes ONE history step — see dragEnded.
        SceneEditor sceneEditor = preview.sceneEditor();
        if (sceneEditor != null) {
            sceneEditor.addEventListener(
                    com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_DOWN, e -> recorder.dragBegan(), true);
            sceneEditor.addEventListener(
                    com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_UP, e -> recorder.dragEnded(), true);
        }
        return recorder;
    }

    /** The bone the mouse went down on and how it stood — the "before" of a gizmo drag. */
    @Nullable
    private String dragJoint;

    @Nullable
    private BonePose dragBefore;

    private void dragBegan() {
        dragEnded(); // a release the viewport never saw (the cursor left it) still closes its drag
        dragJoint = targetedJoint;
        dragBefore = dragJoint == null ? null : new BonePose(state.document.posedBone(dragJoint));
    }

    /**
     * Closes the drag: if the focused bone stands differently from when the mouse went down, that is
     * one undo step — the gizmo wrote the pose many times a frame on the way, and none of those
     * writes is a step of its own. A click that moved nothing records nothing.
     */
    private void dragEnded() {
        String joint = dragJoint;
        BonePose before = dragBefore;
        dragJoint = null;
        dragBefore = null;
        if (joint == null || before == null) {
            return;
        }
        BonePose after = new BonePose(state.document.posedBone(joint));
        if (before.translation().equals(after.translation())
                && before.rotation().equals(after.rotation())
                && before.scale().equals(after.scale())) {
            return;
        }
        poseHistory.record("es.clip.edit.pose_bone", joint, before, after);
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

    public ClipEditorState state() {
        return state;
    }

    // ------------------------------------------------------------------ posing

    /**
     * Moves a joint to a local, parent-relative pose — what the gizmo and the Details rows both do.
     *
     * <p>Stored as the <b>difference</b> from what the clip currently produces there, because that
     * is what a correction is and what gets keyed. Composed straight back on by the bake, so the
     * bone lands exactly where it was put.
     */
    public void pose(String jointName, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        pose(jointName, translation, rotation, scale, null);
    }

    /**
     * The same, writing <b>one</b> axis set.
     *
     * <p>⚠️ This is not an optimisation, it is what stops a rotate-only drag writing junk into the
     * translation. The caller's translation and scale come from decomposing the joint's pose matrix,
     * so recomposing them into a correction goes through a matrix inverse, a multiply and a
     * decomposition and comes back a few parts in 10⁵ away from where it started. That is invisible
     * in the viewport, and it is not invisible on the timeline: the translation row auto-scales to
     * its own content, so three keys holding 1e-4, -2e-4, 1e-4 draw as a mountain range on a channel
     * the author never touched. It was reported exactly that way.
     *
     * <p>Unreal writes one component too, for the same reason and by the same rule — Location edits
     * touch {@code ModifyBone.Translation}, Rotation edits touch {@code ModifyBone.Rotation}, Scale
     * edits touch {@code ModifyBone.Scale}, and never each other ({@code BoneProxy.cpp:561-629}).
     *
     * @param only the only axis set this write may change, or null for all three
     */
    public void pose(
            String jointName,
            Vector3f translation,
            Quaternionf rotation,
            Vector3f scale,
            @Nullable ClipDocument.AdditivePath only) {
        ClipDocument document = state.document;
        float time = state.snap(state.playhead());

        // ⚠️ Derived from the TARGET and the DOCUMENT, never from the rendered pose. A gizmo drag
        // writes many times per frame while the preview re-bakes once, so a delta measured against
        // "where the bone is right now" would compound: the first write of a frame would land, and
        // every later one would be measured against a pose that had not caught up yet. Both inputs
        // here are stable within a frame, so writing twice with the same target is a no-op — which
        // is also what `FAnimNode_ModifyBone` is: an absolute override, not an accumulated nudge.
        Vector3f baseT = new Vector3f();
        Quaternionf baseR = new Quaternionf();
        Vector3f baseS = new Vector3f(1f, 1f, 1f);
        AdditiveBake.baseTransform(document.sourceAsset(), preview.skeleton(), jointName, time, baseT, baseR, baseS);

        // the whole correction the target implies, then the part of it the keys do not already say
        Vector3f totalT = new Vector3f();
        Quaternionf totalR = new Quaternionf();
        Vector3f totalS = new Vector3f(1f, 1f, 1f);
        AdditiveBake.inverseCompose(baseT, baseR, baseS, translation, rotation, scale, totalT, totalR, totalS);

        float[] keyedT = new float[3];
        float[] keyedR = new float[3];
        float[] keyedS = new float[3];
        document.sampleAdditive(jointName, ClipDocument.AdditivePath.TRANSLATION, time, keyedT);
        document.sampleAdditive(jointName, ClipDocument.AdditivePath.ROTATION, time, keyedR);
        document.sampleAdditive(jointName, ClipDocument.AdditivePath.SCALE, time, keyedS);

        Vector3f offset = new Vector3f();
        Quaternionf turn = new Quaternionf();
        Vector3f resize = new Vector3f();
        AdditiveBake.inverseCompose(
                new Vector3f(keyedT[0], keyedT[1], keyedT[2]),
                AdditiveBake.eulerToQuaternion(keyedR),
                new Vector3f(keyedS[0], keyedS[1], keyedS[2]),
                totalT,
                totalR,
                totalS,
                offset,
                turn,
                resize);

        BonePose posed = document.posedBone(jointName);
        if (only == null || only == ClipDocument.AdditivePath.TRANSLATION) {
            posed.translation().set(offset);
        }
        if (only == null || only == ClipDocument.AdditivePath.ROTATION) {
            float[] euler = AdditiveBake.quaternionToEuler(turn);
            posed.rotation().set(euler[0], euler[1], euler[2]);
        }
        if (only == null || only == ClipDocument.AdditivePath.SCALE) {
            posed.scale().set(resize);
        }
        document.posesChanged();
        state.notifyChanged();
    }

    /**
     * How an already-applied pose becomes one undo step. Installed by {@link ClipEditorView}.
     *
     * <p>⚠️ A pose is not a document edit — it cannot be saved, and {@code ClipDocument.snapshot()}
     * deliberately does not carry it — so the editor's snapshot-based history cannot see one. It is
     * still something the author did and expects Ctrl+Z to take back, which is Unreal's position
     * too: a bone-details edit opens a real transaction on the preview instance
     * ({@code BoneProxy.cpp:501-532}). So this records the pose itself, before and after.
     */
    public interface PoseHistory {
        void record(String nameKey, String joint, BonePose before, BonePose after);
    }

    private PoseHistory poseHistory = (nameKey, joint, before, after) -> {};

    public void setPoseHistory(PoseHistory history) {
        this.poseHistory = history;
    }

    /**
     * Runs a pose change and records <b>one</b> undo step for it.
     *
     * <p>⚠️ Only the Details rows go through this, not the gizmo. A drag writes many times per frame
     * for as long as it lasts; one entry per write would bury the history under a few hundred
     * indistinguishable steps. Unreal brackets its slider drags with an explicit begin/end
     * ({@code OnSliderMovementStateChanged}); a gizmo drag here is bracketed by the viewport's mouse
     * down and up instead — see {@link #attach} — and lands as one step from those.
     */
    public void poseUndoable(String nameKey, String jointName, Runnable apply) {
        BonePose before = new BonePose(state.document.posedBone(jointName));
        apply.run();
        poseHistory.record(nameKey, jointName, before, new BonePose(state.document.posedBone(jointName)));
    }

    /** Drops every un-keyed pose — Unreal's Reset. */
    public void resetPosed() {
        state.document.clearPosed();
        state.notifyChanged();
    }

    // ------------------------------------------------------------------ keying

    /**
     * Turns every posed bone into an additive key at the playhead, and clears the poses.
     *
     * <p>⚠️ The <b>focused</b> joint is keyed even when it has not been moved, with an identity
     * correction — Unreal's rule and the only way to say "the correction ends here". Without it a
     * single key holds for the whole clip, because sampling clamps at the ends.
     *
     * @return how many joints were keyed, so a caller can say nothing happened
     */
    public int keySelected() {
        if (!state.writable) {
            return 0;
        }
        ClipDocument document = state.document;
        float time = state.snap(state.playhead());
        java.util.List<String> joints = new java.util.ArrayList<>();
        for (var entry : document.posedBones().entrySet()) {
            if (!entry.getValue().isIdentity()) {
                joints.add(entry.getKey());
            }
        }
        String focused = state.focusedJoint();
        if (focused != null && !joints.contains(focused)) {
            joints.add(focused);
        }
        if (joints.isEmpty()) {
            return 0;
        }
        // ⚠️ No history entry is pushed here. The caller wraps this in ClipEditorView.edit, which
        // snapshots the whole document — one entry for one press of Key, however many bones it took.
        for (String joint : joints) {
            foldPoseIntoKeys(document, joint, document.posedBones().getOrDefault(joint, BonePose.IDENTITY), time);
        }
        document.clearPosed();
        state.notifyChanged();
        return joints.size();
    }

    /**
     * Writes {@code keyed ⊗ posed} into all three of a joint's correction channels at {@code time}.
     *
     * <p>⚠️ <b>The composition is {@link AdditiveBake#composeCorrection}, the same call the bake
     * makes.</b> It has to be the same call and not merely the same arithmetic: the preview shows
     * {@code keyed ⊗ posed}, so the key must <i>be</i> {@code keyed ⊗ posed}, and two copies of the
     * formula is two things that can drift. When they drift the character twitches at the instant of
     * keying — the pose the author just spent a minute on jumps somewhere else as they commit it.
     *
     * <p>All three paths, even the ones the pose leaves alone, because that is Unreal's rule: a
     * keyed bone gets a whole {@code FTransform}, and a path with no correction keys at identity,
     * which is what lets a correction end ({@code AnimPreviewInstance.cpp:379-393}).
     *
     * <p>Package-visible so the invariant above can be tested without a running editor.
     */
    static void foldPoseIntoKeys(ClipDocument document, String joint, BonePose posed, float time) {
        // ⚠️ Sampled ONCE, before anything is written. The offset composition is turned by the
        // keyed rotation, so writing the rotation channel first would turn the offset by the value
        // that already includes this very pose.
        float[] keyedRotation = new float[3];
        document.sampleAdditive(joint, ClipDocument.AdditivePath.ROTATION, time, keyedRotation);
        float[][] folded = new float[3][];
        for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
            float[] keyed = new float[3];
            document.sampleAdditive(joint, path, time, keyed);
            AdditiveBake.composeCorrection(keyed, posed, path, keyedRotation);
            folded[path.ordinal()] = keyed;
        }
        for (ClipDocument.AdditivePath path : ClipDocument.AdditivePath.values()) {
            document.insertKey(document.ensureAdditiveChannel(joint, path), time, folded[path.ordinal()]);
        }
    }

    // ------------------------------------------------------------------ reading the rig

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
     * The joint's <b>local, parent-relative</b> pose right now — poses and all.
     *
     * <p>⚠️ Not {@code ESTransform.localPosition()}. For a bone an animation is driving, that field
     * is the bone's <i>reference</i> pose and says nothing about where the bone is — the pose is in
     * {@code localToWorld()}. Reading the field would put the gizmo on the T-pose while the
     * character stands somewhere else.
     *
     * @return false when nothing is previewed
     */
    public boolean posedLocal(String jointName, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        return clipPose(jointName, translation, rotation, scale);
    }

    /** What the rig shows for this joint, which already includes any un-keyed pose (the bake folds it in). */
    private boolean clipPose(String jointName, Vector3f translation, Quaternionf rotation, Vector3f scale) {
        ESTransform transform = boneTransform(jointName);
        if (transform == null) {
            return false;
        }
        Matrix4f world = new Matrix4f(transform.localToWorld());
        Matrix4f local = transform.parentSpace(new Matrix4f()).invert().mul(world);
        local.getTranslation(translation);
        local.getScale(scale);
        local.getUnnormalizedRotation(rotation).normalize();
        return true;
    }

    @Nullable
    private ESTransform boneTransform(String jointName) {
        ESObject bone = preview.boneObject(preview.jointIndex(jointName));
        return bone == null ? null : bone.transform();
    }

    /**
     * The correction that would produce the joint's current pose, for one axis set.
     *
     * @return null when nothing is previewed
     */
    @Nullable
    public float[] correctionOf(String jointName, ClipDocument.AdditivePath path) {
        Vector3f posedTranslation = new Vector3f();
        Quaternionf posedRotation = new Quaternionf();
        Vector3f posedScale = new Vector3f(1f, 1f, 1f);
        if (!clipPose(jointName, posedTranslation, posedRotation, posedScale)) {
            return null;
        }
        float time = state.snap(state.playhead());
        Vector3f baseT = new Vector3f();
        Quaternionf baseR = new Quaternionf();
        Vector3f baseS = new Vector3f(1f, 1f, 1f);
        AdditiveBake.baseTransform(
                state.document.sourceAsset(), preview.skeleton(), jointName, time, baseT, baseR, baseS);

        Vector3f offset = new Vector3f();
        Quaternionf turn = new Quaternionf();
        Vector3f resize = new Vector3f();
        AdditiveBake.inverseCompose(
                baseT, baseR, baseS, posedTranslation, posedRotation, posedScale, offset, turn, resize);
        return switch (path) {
            case TRANSLATION -> new float[] {offset.x, offset.y, offset.z};
            case ROTATION -> AdditiveBake.quaternionToEuler(turn);
            case SCALE -> new float[] {resize.x, resize.y, resize.z};
        };
    }
}
