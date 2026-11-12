package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The physics asset an editor tab is working on: a detached copy, a version every edit bumps, and whole-asset snapshots
 * through the codec for undo — the skeleton editor's contract, so a field added to the asset later cannot be forgotten by
 * undo.
 */
public final class PhysicsAssetDocument {

    private final PhysicsAsset asset;
    /** What it is shown on — not part of the asset: the library's editor sidecar keeps it (doc 56 §4) */
    private PreviewSubject previewSubject = PreviewSubject.NONE;
    /** What the preview plays (UE's preview animation): a clip asset, or "" for the reference pose; the sidecar's too */
    private String previewAnimation = "";

    private int version;

    public PhysicsAssetDocument(PhysicsAsset asset) {
        this.asset = asset;
    }

    /** The working copy itself — edit it inside the view's edit bracket, which bumps the version. */
    public PhysicsAsset asset() {
        return asset;
    }

    /** A copy to save, so the tab keeps editing its own. */
    public PhysicsAsset toAsset() {
        return asset.copy();
    }

    public int version() {
        return version;
    }

    public void changed() {
        version++;
    }

    public CompoundTag snapshot() {
        return PhysicsAssetCodec.write(asset);
    }

    public void restore(CompoundTag snapshot) {
        asset.set(PhysicsAssetCodec.read(snapshot));
        version++;
    }

    public PreviewSubject previewSubject() {
        return previewSubject;
    }

    /** A view setting, no edit: the version is not bumped. */
    public void setPreviewSubject(@Nullable PreviewSubject subject) {
        previewSubject = subject == null ? PreviewSubject.NONE : subject;
    }

    public String previewAnimation() {
        return previewAnimation;
    }

    /** A view setting, no edit. */
    public void setPreviewAnimation(@Nullable String clipRef) {
        previewAnimation = clipRef == null ? "" : clipRef;
    }
}
