package com.lowdragmc.entitystudio.gui.editor.importer;

import java.io.File;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * Format-agnostic import entry point (design doc 02).
 *
 * <p>This used to be an interface with one implementation and a comment about other formats plugging
 * in "should the need ever arise" — while three separate places matched {@code \.(gltf|glb)$} by
 * hand to work out what a source file was called without its extension. The need arose, and the
 * comment was the only thing holding the design together. Now the list of formats is here, and so is
 * every question the rest of the editor asks about one.
 */
public interface ModelImporter {

    /**
     * Every format that can be imported, in the order they are offered.
     *
     * <p>⚠️ A file is matched against these in order, so a new entry must not claim an extension an
     * earlier one already handles.
     */
    List<ModelImporter> ALL = List.of(new GltfImporter(), new ObjImporter());

    boolean supports(File source);

    /** Pure conversion: same source + same settings -> same result. Never throws for content
     * problems — those become {@link ImportIssue}s in the result. */
    ImportResult importModel(File source, ImportSettings settings);

    /**
     * A number that changes when what this importer writes changes.
     *
     * <p>Part of a cache's key beside the source's own hash: a cache entry is only still valid if
     * the same importer would write the same files. Without it, a fix to what an import lifts leaves
     * every already-imported source on the old answer until somebody deletes its folder by hand.
     */
    int formatVersion();

    /** Which importer handles this file, or null. */
    @Nullable
    static ModelImporter forFile(File source) {
        for (ModelImporter importer : ALL) {
            if (importer.supports(source)) {
                return importer;
            }
        }
        return null;
    }

    /** Whether anything can import it — what a file picker and a drag-and-drop both ask. */
    static boolean isSupported(String fileName) {
        return forFile(new File(fileName)) != null;
    }

    /** Every extension that can be imported, with the dot — for a file dialog's filter. */
    static String[] extensions() {
        return new String[] {".gltf", ".glb", ".obj"};
    }

    /**
     * A source file's name without its extension — the base every derived asset is named from.
     *
     * <p>⚠️ Here rather than at each call site. Three places matched {@code \.(gltf|glb)$}
     * independently, so adding a format meant finding all three, and missing one would name a
     * model's cache folder {@code "prop.obj"} while its prefab looked for {@code "prop"} — two
     * strings that disagree in a way nothing checks.
     */
    static String baseName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (String extension : extensions()) {
            if (lower.endsWith(extension)) {
                return fileName.substring(0, fileName.length() - extension.length());
            }
        }
        return fileName;
    }
}
