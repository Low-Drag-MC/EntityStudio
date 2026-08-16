package com.lowdragmc.entitystudio.gui.editor.importer;

/**
 * A texture extracted from the source file. Where the bytes land (project texture resource,
 * disk path) is the editor's decision when committing an import — the importer only extracts.
 */
public record ImportedTexture(String name, String mimeType, byte[] data) {
}
