package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import org.jetbrains.annotations.Nullable;

/**
 * The cloth an editor tab works on: a detached copy, the one the preview wears too ({@code wearCloth}), so what is
 * painted or typed is what the preview shows; a version every edit bumps, for the dirty flag; and what it is previewed
 * on, which is the library's editor sidecar's, not the cloth's.
 */
public final class ClothDocument {

    private final ClothAsset asset;
    private ClothAsset saved;
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    private String previewAnimation = "";
    private int version;
    private int dirtyVersion = -1;
    private boolean dirty;

    public ClothDocument(ClothAsset asset) {
        this.asset = asset;
        this.saved = asset.copy();
    }

    /** The working copy itself: change it through the view's edits, which bump the version and record the undo. */
    public ClothAsset asset() {
        return asset;
    }

    /** A copy to save, so the tab keeps editing its own. */
    public ClothAsset toAsset() {
        return asset.copy();
    }

    public int version() {
        return version;
    }

    /** Something changed — an edit, an undo — so the dirty flag is worked out again. */
    public void changed() {
        version++;
    }

    public void markSaved() {
        saved = asset.copy();
        dirtyVersion = -1;
    }

    /** Unsaved when it differs from what was saved: an edit undone back to it is not one. */
    public boolean isDirty() {
        if (dirtyVersion != version) {
            dirtyVersion = version;
            dirty = !saved.equals(asset);
        }
        return dirty;
    }

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    /** A view setting, no edit. */
    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    /**
     * The skeleton the mesh is shown on when there is no model or prefab to show it on — the mesh alone, its bones
     * found by name; {@code ""} for none.
     */
    public String previewSkeleton() {
        return previewSkeleton;
    }

    /** A view setting, no edit. */
    public void setPreviewSkeleton(@Nullable String skeletonRef) {
        previewSkeleton = skeletonRef == null ? "" : skeletonRef;
    }

    private String previewSkeleton = "";

    public String previewAnimation() {
        return previewAnimation;
    }

    /** A view setting, no edit. */
    public void setPreviewAnimation(@Nullable String clipRef) {
        previewAnimation = clipRef == null ? "" : clipRef;
    }
}
