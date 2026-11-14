package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.core.io.AssetNames;

/**
 * A texture extracted from the source file. Where the bytes land (project texture resource, disk path) is the editor's
 * decision when committing an import; the importer only extracts.
 */
public record ImportedTexture(String name, String mimeType, byte[] data) {

    /**
     * The file this texture is written as, by the same rule as every other asset name. A separate lowercasing ASCII
     * allowlist while the lookup used the raw name wrote "Merlin" as "merlin.png" and asked for "Merlin.png" (fine on a
     * case-insensitive filesystem, not on Linux), and made a non-ASCII name unfindable.
     */
    public String fileName() {
        String name = AssetNames.fileSafe(this.name);
        if (!name.endsWith(".png") && !name.endsWith(".jpg")) {
            name += mimeType.contains("jpeg") ? ".jpg" : ".png";
        }
        return name;
    }
}
