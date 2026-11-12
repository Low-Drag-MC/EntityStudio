package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * Everything the clip editor's five panels have to agree on that is <b>not</b> part of the clip:
 * the playhead, which model is being previewed, how the timeline snaps, which bone is focused.
 * The transport, the snapping and the notify flashing are {@link TimelineState}'s — shared with
 * the montage editor; what is here is the clip's own.
 *
 * <p>Kept apart from {@link ClipDocument} because none of it belongs in the asset. A preview model
 * is not a property of a clip (see {@link PreviewSubject}); neither is a playhead. Panels talk
 * through this rather than to each other, so adding a sixth one does not mean wiring it to five.
 *
 * <h2>⚠️ What is deliberately NOT here: the timeline's selection</h2>
 *
 * <p>An earlier version of this class held the selected keys and the selected notifies, so that the
 * Details pane could read them. That is the wrong shape and it cost real features: one selection
 * model shared by three kinds of row means none of them can have its own marquee, its own
 * multi-select or its own idea of what "selected" means, and every new row kind has to negotiate
 * with the other two.
 *
 * <p>Photon's answer, which this now follows: <b>selection lives in the row's own UI state, and
 * whoever selects something pushes what to show</b> via
 * {@code ClipTimelineContext.inspectProperty}. The Details pane displays what it was handed and
 * knows about none of them.
 *
 * <p>{@link #focusedJoint} stays, and it is not an exception: a focused bone is shared by the
 * skeleton tree, the viewport gizmo and the "+" on Additive Layer Tracks, none of which is a
 * timeline row. It is the one selection that genuinely has three owners.
 */
public final class ClipEditorState extends TimelineState {

    public final ClipDocument document;

    // ⚠️ The preview rig is NOT here. It lives on ClipDocument, because it is saved with the clip
    // — see ClipDocument.previewSubject. Holding it here meant it lasted exactly as long as the tab.
    //
    // One subject (a Source Model whole, or a Prefab) and, apart from it, a skeleton override for a
    // clip authored against a rig that is not the subject's own. ⚠️ Nothing checks that the two
    // belong together, and nothing can: a mesh's skin table is resolved against the skeleton by joint
    // NAME, so a mismatch is a character with some of its vertices collapsed onto the origin rather
    // than an error.

    @Nullable
    private String focusedJoint;

    public ClipEditorState(ClipDocument document, boolean writable) {
        super(writable);
        this.document = document;
    }

    @Override
    public TimelineDocument timelineDocument() {
        return document;
    }

    // ------------------------------------------------------------------ preview subject

    /**
     * What the viewport does with the clip's extracted travel, and whether it draws it.
     *
     * <p><b>Viewport preferences, not clip data</b>, so they are deliberately not in the document
     * and not in the file. Unreal keeps the same two in {@code UPersonaOptions} rather than on the
     * asset, and for the same reason: how you are looking at a clip today is not a property of the
     * clip. They therefore last as long as the tab, which is the closest thing this editor has to an
     * options store — unlike the preview mesh and skeleton, which <i>are</i> in the file because
     * "what to show this on" is a fact about the clip.
     *
     * <p>⚠️ This replaces a comment claiming a toggle here would be dead ("a clip with root motion
     * is already in place"). That was true of {@code AnimationComponent} and it was the bug: the
     * travel curve existed, moved nothing, and was drawn nowhere, so the editor showed a clip that
     * crosses a room exactly as it shows one that walks on the spot.
     */
    // ⚠️ Loop and Reset by default, not Ignore. Persona asks for LoopAndReset from the start
    // (DebugSkelMeshComponent.cpp: RequestedProcessRootMotionMode = LoopAndReset) and only falls
    // back to Ignore while the asset has no root motion — which RootMotionPreview.offset does on
    // its own, by moving nothing when the clip has no travel curve. Opening a clip that crosses
    // a room and seeing it walk on the spot was the complaint; the answer is the default.
    private RootMotionPreview.Process rootMotionProcess = RootMotionPreview.Process.LOOP_AND_RESET;

    private RootMotionPreview.Visualize rootMotionShow = RootMotionPreview.Visualize.TRAJECTORY;

    public RootMotionPreview.Process rootMotionProcess() {
        return rootMotionProcess;
    }

    public void setRootMotionProcess(RootMotionPreview.Process process) {
        this.rootMotionProcess = process;
        notifyChanged();
    }

    public RootMotionPreview.Visualize rootMotionShow() {
        return rootMotionShow;
    }

    public void setRootMotionShow(RootMotionPreview.Visualize show) {
        this.rootMotionShow = show;
        notifyChanged();
    }

    // ------------------------------------------------------------------ the View menu
    //
    // ⚠️ Read straight out of EditorPrefs rather than copied into a field: they are the editor's
    // settings and not this clip's, so they outlive the tab and every open tab agrees with every
    // other one. Nothing here is saved with the clip.

    /**
     * The viewport's effects stand for the playhead rather than for wall-clock time — the "FX Scrub"
     * option on the View menu. On by default: an author scrubbing over an effect notify is looking
     * at the effect, and a scene running on wall-clock time shows them a different one each time.
     */
    public boolean scrubFx() {
        return EditorPrefs.flag(EditorPrefs.FX_SCRUB, true);
    }

    public void setScrubFx(boolean scrub) {
        if (scrub == scrubFx()) {
            return;
        }
        EditorPrefs.setFlag(EditorPrefs.FX_SCRUB, scrub);
        notifyChanged();
    }

    /**
     * Each time round the clip takes the last round's effects with it — "Clear FX On Loop". On by
     * default: without it a looping preview stacks one copy of every effect per round, which is
     * never what the clip does in a game.
     */
    public boolean clearFxOnLoop() {
        return EditorPrefs.flag(EditorPrefs.FX_CLEAR_ON_LOOP, true);
    }

    public void setClearFxOnLoop(boolean clear) {
        if (clear == clearFxOnLoop()) {
            return;
        }
        EditorPrefs.setFlag(EditorPrefs.FX_CLEAR_ON_LOOP, clear);
        notifyChanged();
    }

    /** The viewport draws the rig's bones while a joint is focused — the "Bones" option on the View menu. */
    public boolean showSkeleton() {
        return EditorPrefs.flag(EditorPrefs.SHOW_SKELETON, true);
    }

    public void setShowSkeleton(boolean show) {
        if (show == showSkeleton()) {
            return;
        }
        EditorPrefs.setFlag(EditorPrefs.SHOW_SKELETON, show);
        notifyChanged();
    }

    public PreviewSubject previewSubject() {
        return document.previewSubject();
    }

    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        document.setPreviewSubject(subject);
        notifyChanged();
    }

    public String previewSkeletonRef() {
        return document.previewSkeletonRef();
    }

    public void setPreviewSkeletonRef(@Nullable String ref) {
        document.setPreviewSkeletonRef(ref);
        notifyChanged();
    }

    /** Both at once, as an edit — the "Reset to Auto" button. */
    public void setPreview(PreviewSubject subject, @Nullable String skeletonRef) {
        setPreviewSubject(subject);
        setPreviewSkeletonRef(skeletonRef);
    }

    /** Both at once, only what the clip did not carry — opening a tab; see {@code ClipDocument.setPreviewIfUnset}. */
    public void setPreviewIfUnset(PreviewSubject subject, @Nullable String skeletonRef) {
        document.setPreviewIfUnset(subject, skeletonRef);
        notifyChanged();
    }

    // ------------------------------------------------------------------ focused joint

    /** The joint the skeleton tree, the viewport gizmo and the Details pane all agree is selected. */
    @Nullable
    public String focusedJoint() {
        return focusedJoint;
    }

    public void setFocusedJoint(@Nullable String joint) {
        if (Objects.equals(joint, focusedJoint)) {
            return;
        }
        focusedJoint = joint;
        notifyChanged();
    }
}
