package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * Everything the clip editor's five panels have to agree on that is not part of the clip: the playhead, the
 * viewport options, which bone is focused. The transport, the snapping and the notify flashing are
 * {@link TimelineState}'s, shared with the montage editor; what is here is the clip editor's own. Panels talk
 * through this rather than to each other, so adding a sixth does not mean wiring it to five.
 *
 * <p>The timeline's selection is deliberately not here. An earlier version held the selected keys and notifies so
 * the Details pane could read them, and one selection model shared by three kinds of row meant none could have its
 * own marquee, multi-select or idea of "selected", and every new row kind had to negotiate with the others. Photon's
 * answer, followed now: selection lives in the row's own UI state, and whoever selects something pushes what to
 * show via {@code ClipTimelineContext.inspectProperty}. The Details pane knows about none of them.
 *
 * <p>{@link #focusedJoint} is not an exception: a focused bone is shared by the skeleton tree, the viewport gizmo and
 * the "+" on Additive Layer Tracks, none of which is a timeline row.
 */
public final class ClipEditorState extends TimelineState {

    public final ClipDocument document;

    // The preview rig is not here but on ClipDocument, because it is saved with the clip (see
    // ClipDocument.previewSubject); here it lasted as long as the tab.
    //
    // Nothing checks that the subject and a skeleton override belong together, and nothing can: a mesh's skin table
    // is resolved against the skeleton by joint name, so a mismatch is a character with some vertices collapsed onto
    // the origin rather than an error.

    @Nullable
    private String focusedJoint;

    /**
     * A clip of an import whose source can be written: only its Enable Root Motion and Force Root Lock can be changed,
     * and they are saved with the source and kept through every re-import ({@code ImportedClips}). False for a clip that
     * is {@link #writable}, which saves everything to its own file.
     */
    public final boolean importFlagsWritable;

    public ClipEditorState(ClipDocument document, boolean writable) {
        this(document, writable, false);
    }

    public ClipEditorState(ClipDocument document, boolean writable, boolean importFlagsWritable) {
        super(writable);
        this.document = document;
        this.importFlagsWritable = !writable && importFlagsWritable;
    }

    /** Whether Save has anything it can write: the whole clip, or an import's clip's root motion. */
    public boolean savable() {
        return writable || importFlagsWritable;
    }

    @Override
    public TimelineDocument timelineDocument() {
        return document;
    }

    // ------------------------------------------------------------------ preview subject

    /**
     * What the viewport does with the clip's extracted travel, and whether it draws it.
     *
     * <p>Viewport preferences, not clip data, so deliberately not in the document or the file. Unreal keeps the same
     * two in {@code UPersonaOptions} rather than on the asset, for the same reason: how you are looking at a clip
     * today is not a property of the clip. They last as long as the tab, unlike the preview subject and skeleton,
     * which are in the file because "what to show this on" is a fact about the clip.
     *
     * <p>Not dead options: the travel curve once moved nothing and was drawn nowhere, so the editor showed a clip
     * that crosses a room exactly like one that walks on the spot.
     */
    // Loop and Reset by default, not Ignore. Persona asks for LoopAndReset from the start
    // (UDebugSkelMeshComponent's RequestedProcessRootMotionMode) and only falls back to Ignore while the asset has no
    // root motion, which RootMotionPreview.place does on its own by moving nothing when the clip has no travel
    // curve. Opening a clip that crosses a room and seeing it walk on the spot was the complaint.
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
    // Read straight out of EditorPrefs rather than copied into a field: they are the editor's settings, not this
    // clip's, so they outlive the tab and every open tab agrees. Nothing here is saved with the clip.

    /**
     * The viewport's effects follow the playhead rather than wall-clock time — the "FX Scrub" option on the View
     * menu. On by default: an author scrubbing over an effect notify is looking at the effect, and wall-clock time
     * shows them a different one each time.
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
     * Each time round, the last round's effects are cleared — "Clear FX On Loop". On by default: without it a looping
     * preview stacks one copy of every effect per round, which is never what the clip does in a game.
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
