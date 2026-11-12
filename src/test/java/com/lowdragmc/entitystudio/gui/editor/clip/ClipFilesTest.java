package com.lowdragmc.entitystudio.gui.editor.clip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import java.io.File;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    /** {@code SourceCache.cacheRoot} for a game in {@code .}, spelt out so this needs no game directory. */
    private static final File CACHE = new File("ldlib2/assets/entitystudio/cache");

    /**
     * The rule that stops an edited clip from being deleted by the next re-import:
     * {@code SourceCache.ensureParsed} removes {@code cache/<uuid>} whole and rebuilds it.
     */
    @Test
    void anythingUnderTheCacheIsOffLimits() {
        assertTrue(ClipFiles.isInside(
                new File("ldlib2/assets/entitystudio/cache/abcd-1234/animation/Walk.es_animation.nbt"), CACHE));
        assertTrue(
                ClipFiles.isInside(new File("ldlib2/assets/entitystudio/cache"), CACHE),
                "the cache root itself is not a place to save either");
        assertTrue(
                ClipFiles.isInside(new File("ldlib2/assets/entitystudio/cache/abcd/deeply/nested/thing.nbt"), CACHE),
                "depth does not make it safe; the whole folder goes");
        assertTrue(
                ClipFiles.isInside(
                        new File("ldlib2/assets/entitystudio/cache/../cache/abcd/Walk.es_animation.nbt"), CACHE),
                "nor does spelling the way there differently");
    }

    @Test
    void ordinaryLibraryFoldersAreFine() {
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/ldlib2/resources/global/Walk.es_animation.nbt"), CACHE));
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/entitystudio/prefabs/character.esprefab"), CACHE));
        assertFalse(ClipFiles.isInside(null, CACHE));
    }

    /**
     * ⭐ A folder of the author's own that is <b>called</b> {@code cache} is not the cache — nobody rebuilds it.
     * This used to refuse every folder of that name, and one that merely has "cache" inside its name was
     * only ever safe by luck.
     */
    @Test
    void aFolderThatIsOnlyNamedLikeTheCacheIsNotTheCache() {
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/ldlib2/resources/cache/Walk.es_animation.nbt"), CACHE));
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/my_mod/cache/Walk.es_animation.nbt"), CACHE));
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/my_cached_takes/Walk.es_animation.nbt"), CACHE));
        assertFalse(ClipFiles.isInside(new File("ldlib2/assets/entitystudio/cachexyz/Walk.es_animation.nbt"), CACHE));
    }

    /** And the public check asks about that folder, wherever the game's assets are. */
    @Test
    void theCheckIsAboutTheGamesOwnCacheFolder(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            assertTrue(ClipFiles.isInsideCache(assets.resolve("entitystudio/cache/abcd/animation/Walk.es_animation.nbt")
                    .toFile()));
            assertFalse(ClipFiles.isInsideCache(assets.resolve("ldlib2/resources/cache/Walk.es_animation.nbt")
                    .toFile()));
        } finally {
            AssetsDir.restore();
        }
    }

    @Test
    void theExtensionIsAppendedOnceAndOnlyWhenItIsMissing() {
        File dir = new File("some/dir");
        assertEquals(new File(dir, "Walk.es_animation.nbt"), ClipFiles.withExtension(new File(dir, "Walk")));
        assertEquals(
                new File(dir, "Walk.es_animation.nbt"),
                ClipFiles.withExtension(new File(dir, "Walk.es_animation.nbt")));
    }

    @Test
    void plainNameStripsTheWholeSuffixNotJustTheLastDot() {
        assertEquals("Walk", ClipFiles.plainName(new File("x/Walk.es_animation.nbt")));
        assertEquals(
                "Walk.es_mesh.nbt",
                ClipFiles.plainName(new File("x/Walk.es_mesh.nbt")),
                "a file of another type is left entirely alone — only this type's suffix is ours to"
                        + " remove, and lopping off the last dot would hand back a name that then"
                        + " gets .es_animation.nbt appended to it");
    }
}
