package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.io.AssetNames;

/**
 * A texture extracted from the source file. Where the bytes land (project texture resource,
 * disk path) is the editor's decision when committing an import — the importer only extracts.
 */
public record ImportedTexture(String name, String mimeType, byte[] data) {

    /**
     * The file this texture is written as.
     *
     * <p>The same rule every other asset name goes through. It used to be a lowercasing ASCII
     * allowlist while the LOOKUP used the raw name — so a texture called "Merlin" was written as
     * "merlin.png" and asked for as "Merlin.png", which a case-insensitive filesystem forgives and
     * Linux does not, and a non-ASCII name was destroyed on the way out and unfindable on the way back.
     */
    public String fileName() {
        String name = AssetNames.fileSafe(this.name);
        if (!name.endsWith(".png") && !name.endsWith(".jpg")) {
            name += mimeType.contains("jpeg") ? ".jpg" : ".png";
        }
        return name;
    }
}
