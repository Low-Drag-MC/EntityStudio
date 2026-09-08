package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.RootMotionPreview;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import org.jetbrains.annotations.Nullable;

/**
 * What the montage editor's panels agree on that is not the montage: the transport and snapping
 * ({@code TimelineState}) and the preview rig, which lives on the document because it is saved
 * with it (the clip editor learned that the hard way — see {@code ClipDocument.previewSubject}).
 */
public final class MontageEditorState extends TimelineState {

    public final MontageDocument document;

    public MontageEditorState(MontageDocument document, boolean writable) {
        super(writable);
        this.document = document;
    }

    @Override
    public TimelineDocument timelineDocument() {
        return document;
    }

    /** The montage behind a timeline — what a row editor has instead of a typed context. */
    public static MontageDocument documentOf(ClipTimelineContext ctx) {
        return ((MontageEditorState) ctx.state()).document;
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

    /** Quietly, on open: a montage that recorded no subject gets one guessed, without becoming dirty. */
    public void setPreviewIfUnset(PreviewSubject subject, @Nullable String skeletonRef) {
        document.setPreviewIfUnset(subject, skeletonRef);
        notifyChanged();
    }

    /**
     * What the preview body does with the montage's root motion — Persona's "Process Root Motion",
     * the same three modes the clip editor offers, and the same default: Loop and Reset, so a
     * montage that lunges is seen lunging and comes back when it restarts. A view setting, not
     * saved with the montage.
     */
    private RootMotionPreview.Process rootMotionProcess = RootMotionPreview.Process.LOOP_AND_RESET;

    public RootMotionPreview.Process rootMotionProcess() {
        return rootMotionProcess;
    }

    public void setRootMotionProcess(RootMotionPreview.Process process) {
        this.rootMotionProcess = process == null ? RootMotionPreview.Process.LOOP_AND_RESET : process;
        notifyChanged();
    }

    /**
     * Persona's transport loop, on by default as its single-node preview is: a chain that ends —
     * the last section blends out — starts the montage over rather than stopping at the end. A
     * view setting, not saved with the montage.
     */
    private boolean loopPlayback = true;

    public boolean loopPlayback() {
        return loopPlayback;
    }

    public void setLoopPlayback(boolean value) {
        if (value == loopPlayback) {
            return;
        }
        loopPlayback = value;
        notifyChanged();
    }

    /**
     * The viewport's effects stand for the playhead rather than for wall-clock time — the "FX Scrub"
     * switch on its top bar. Off by default: it pauses and re-simulates the particle scene on every
     * move of a paused playhead, which is work an author only wants while they are looking at an
     * effect. A view setting, not saved with the montage.
     */
    private boolean scrubFx;

    public boolean scrubFx() {
        return scrubFx;
    }

    public void setScrubFx(boolean scrub) {
        if (scrub == scrubFx) {
            return;
        }
        scrubFx = scrub;
        notifyChanged();
    }

    /**
     * Each time round the montage takes the last round's effects with it — the "Clear FX On Loop"
     * switch. Off by default, because an effect that outlives its montage on purpose (a lingering
     * trail) is an author's choice; on, three loops show one of everything rather than three.
     */
    private boolean clearFxOnLoop;

    public boolean clearFxOnLoop() {
        return clearFxOnLoop;
    }

    public void setClearFxOnLoop(boolean clear) {
        if (clear == clearFxOnLoop) {
            return;
        }
        clearFxOnLoop = clear;
        notifyChanged();
    }

    /** The viewport draws the rig's bones while a bone is focused — the "Bones" switch on its top bar. A view setting. */
    private boolean showSkeleton = true;

    public boolean showSkeleton() {
        return showSkeleton;
    }

    public void setShowSkeleton(boolean show) {
        if (show == showSkeleton) {
            return;
        }
        showSkeleton = show;
        notifyChanged();
    }

    /** The bone the Skeleton pane is on, drawn white in the viewport; null when none is. */
    @Nullable
    private String focusedBone;

    @Nullable
    public String focusedBone() {
        return focusedBone;
    }

    public void setFocusedBone(@Nullable String bone) {
        if (java.util.Objects.equals(bone, focusedBone)) {
            return;
        }
        focusedBone = bone;
        notifyChanged();
    }

    public String previewSlot() {
        return document.previewSlot();
    }

    public void setPreviewSlot(@Nullable String slot) {
        document.setPreviewSlot(slot);
        notifyChanged();
    }
}
