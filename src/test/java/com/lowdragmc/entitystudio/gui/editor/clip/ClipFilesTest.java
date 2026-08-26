package com.lowdragmc.entitystudio.gui.editor.clip;

import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The path rules a clip copy has to obey. All of it is pure {@link File} arithmetic on purpose —
 * the one thing that must never be wrong here is which folders are off limits, and that answer
 * should not need a game directory to give.
 */
class ClipFilesTest {

    @Test
    void theExtensionIsDerivedFromTheResourceNameAndNotSpeltOut() {
        assertEquals(".es_animation.nbt", ClipFiles.EXTENSION);
    }

    /**
     * The rule that stops an edited clip from being deleted by the next re-import:
     * {@code SourceCache.ensureParsed} removes {@code cache/<uuid>} whole and rebuilds it.
     */
    @Test
    void anythingUnderACacheFolderIsOffLimits() {
        assertTrue(ClipFiles.isInsideCache(
                new File("ldlib2/assets/entitystudio/cache/abcd-1234/animation/Walk.es_animation.nbt")));
        assertTrue(ClipFiles.isInsideCache(new File("ldlib2/assets/entitystudio/cache")),
                "the cache root itself is not a place to save either");
        assertTrue(ClipFiles.isInsideCache(
                new File("ldlib2/assets/entitystudio/cache/abcd/deeply/nested/thing.nbt")),
                "depth does not make it safe; the whole folder goes");
    }

    @Test
    void ordinaryLibraryFoldersAreFine() {
        assertFalse(ClipFiles.isInsideCache(
                new File("ldlib2/assets/ldlib2/resources/global/Walk.es_animation.nbt")));
        assertFalse(ClipFiles.isInsideCache(
                new File("ldlib2/assets/entitystudio/prefabs/character.esprefab")));
        assertFalse(ClipFiles.isInsideCache(null));
    }

    /**
     * A folder that merely has "cache" inside its name is not the cache — the check is on the path
     * SEGMENT, so a perfectly reasonable folder called "cached_takes" stays usable.
     */
    @Test
    void aFolderThatOnlyLooksLikeTheCacheIsNotTheCache() {
        assertFalse(ClipFiles.isInsideCache(new File("ldlib2/assets/my_cached_takes/Walk.es_animation.nbt")));
        assertFalse(ClipFiles.isInsideCache(new File("ldlib2/assets/cachexyz/Walk.es_animation.nbt")));
    }

    @Test
    void theExtensionIsAppendedOnceAndOnlyWhenItIsMissing() {
        File dir = new File("some/dir");
        assertEquals(new File(dir, "Walk.es_animation.nbt"),
                ClipFiles.withExtension(new File(dir, "Walk")));
        assertEquals(new File(dir, "Walk.es_animation.nbt"),
                ClipFiles.withExtension(new File(dir, "Walk.es_animation.nbt")));
    }

    @Test
    void plainNameStripsTheWholeSuffixNotJustTheLastDot() {
        assertEquals("Walk", ClipFiles.plainName(new File("x/Walk.es_animation.nbt")));
        assertEquals("Walk.es_mesh.nbt", ClipFiles.plainName(new File("x/Walk.es_mesh.nbt")),
                "a file of another type is left entirely alone — only this type's suffix is ours to"
                        + " remove, and lopping off the last dot would hand back a name that then"
                        + " gets .es_animation.nbt appended to it");
    }
}
