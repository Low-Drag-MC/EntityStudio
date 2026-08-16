package com.lowdragmc.entitystudio.gui.editor.importer;

import java.io.File;

/**
 * Format-agnostic import entry point. Phase 1 ships {@link GltfImporter} only; other formats
 * (should the need ever arise) plug in here without touching the asset model (design doc 02).
 */
public interface ModelImporter {
    boolean supports(File source);

    /** Pure conversion: same source + same settings -> same result. Never throws for content
     * problems — those become {@link ImportIssue}s in the result. */
    ImportResult importModel(File source, ImportSettings settings);
}
