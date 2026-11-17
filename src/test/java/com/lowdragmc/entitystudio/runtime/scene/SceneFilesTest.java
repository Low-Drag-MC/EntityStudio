package com.lowdragmc.entitystudio.runtime.scene;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A scene's file and what a client may name one by: its id, and the key its kept blocks are under. */
class SceneFilesTest {

    private static CompoundTag scene(int version, String marker) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(SceneFile.VERSION_KEY, version);
        tag.putString("marker", marker);
        return tag;
    }

    @Test
    void readsBackWhatWasWritten(@TempDir Path dir) {
        File file = dir.resolve("arenas/wither.esscene").toFile();
        assertTrue(SceneFile.write(file, scene(SceneFile.VERSION, "a")), "its folder made on the way");
        assertEquals(scene(SceneFile.VERSION, "a"), SceneFile.read(file));
        assertFalse(new File(file.getPath() + ".tmp").exists(), "nothing left beside it");
    }

    @Test
    void aNewerBuildsSceneIsNotRead(@TempDir Path dir) {
        File file = dir.resolve("newer.esscene").toFile();
        SceneFile.write(file, scene(SceneFile.VERSION + 1, "a"));
        assertNull(SceneFile.read(file), "its keys the next save would drop");
        assertNull(SceneFile.read(dir.resolve("missing.esscene").toFile()));
    }

    @Test
    void aFailedWriteLeavesTheSceneAndNoHalfCopy(@TempDir Path dir) throws Exception {
        // a folder where the file goes: written beside it, the move over it fails
        Path file = dir.resolve("blocked.esscene");
        Files.createDirectories(file.resolve("inside"));
        assertFalse(SceneFile.write(file.toFile(), scene(SceneFile.VERSION, "a")));
        assertTrue(Files.isDirectory(file), "what was there is still there");
        assertFalse(Files.exists(dir.resolve("blocked.esscene.tmp")), "and the half copy is gone");
    }

    @Test
    void aSceneIdCannotReachPastItsFolder() {
        assertDoesNotThrow(() -> SceneLoader.checkId(ResourceLocation.fromNamespaceAndPath("es", "arenas/wither")));
        for (String path : new String[] {"../escape", "arenas/../../escape", "arenas//wither", "./here", "arenas/"}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> SceneLoader.checkId(ResourceLocation.fromNamespaceAndPath("es", path)),
                    path);
        }
    }

    @Test
    void aKeptKeyIsOnlyWhatKeyOfMakes() {
        UUID document = UUID.randomUUID();
        String byId = SceneRecovery.keyOf(Optional.of(ResourceLocation.fromNamespaceAndPath("es", "a/b")), document);
        String unsaved = SceneRecovery.keyOf(Optional.empty(), document);
        assertEquals("es+a+b", byId);
        assertEquals(byId, SceneRecovery.checkKey(byId));
        assertEquals(unsaved, SceneRecovery.checkKey(unsaved));
        for (String key :
                new String[] {"con", "nul", "..", "../x", "a/b", "a\\b", "", "Es+a", "a+" + "x".repeat(300)}) {
            assertThrows(IllegalArgumentException.class, () -> SceneRecovery.checkKey(key), key);
        }
    }
}
