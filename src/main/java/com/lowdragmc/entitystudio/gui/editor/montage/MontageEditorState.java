package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineState;
import org.jetbrains.annotations.Nullable;

/**
 * What the montage editor's panels agree on that is not the montage: the transport and snapping
 * ({@code TimelineState}) and the preview rig, which lives on the document because it is saved
 * with it (the clip editor learned that the hard way — see {@code ClipDocument.previewMeshRef}).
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

    public String previewMeshRef() {
        return document.previewMeshRef();
    }

    public void setPreviewMeshRef(@Nullable String ref) {
        document.setPreviewMeshRef(ref);
        notifyChanged();
    }

    public String previewSkeletonRef() {
        return document.previewSkeletonRef();
    }

    public void setPreviewSkeletonRef(@Nullable String ref) {
        document.setPreviewSkeletonRef(ref);
        notifyChanged();
    }

    /** Quietly, on open: a montage that recorded no rig gets one guessed, without becoming dirty. */
    public void setPreviewRigIfUnset(@Nullable String meshRef, @Nullable String skeletonRef) {
        document.setPreviewRigIfUnset(meshRef, skeletonRef);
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
