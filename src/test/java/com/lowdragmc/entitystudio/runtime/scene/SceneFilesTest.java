package com.lowdragmc.entitystudio.runtime.scene;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounterException;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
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

    /** {@code ..} is a namespace an id may have: as a folder, it is the one the assets are in. */
    @Test
    void aSceneIdsNamespaceCannotReachPastTheAssets() {
        assertEquals(
                ResourceLocation.fromNamespaceAndPath("..", "x"),
                ResourceLocation.tryParse("..:x"),
                "an id the game takes");
        for (String namespace : new String[] {"..", "."}) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, "x");
            assertThrows(IllegalArgumentException.class, () -> SceneLoader.checkId(id), namespace);
        }
        assertDoesNotThrow(() -> SceneLoader.checkId(ResourceLocation.fromNamespaceAndPath("a.b-c", "x")));
    }

    /** Read with a limit, a scene whose tag takes more than it is none — whole without one. */
    @Test
    void aSceneTakingMoreThanItsLimitIsNotRead(@TempDir Path dir) {
        File file = dir.resolve("large.esscene").toFile();
        CompoundTag tag = scene(SceneFile.VERSION, "a");
        tag.putLongArray("terrain", new long[4096]);
        assertTrue(SceneFile.write(file, tag));
        assertEquals(tag, SceneFile.read(file), "no limit");
        assertEquals(tag, SceneFile.read(file, SceneClips.MAX_READ_BYTES), "a paste's");
        assertNull(SceneFile.read(file, 1024), "past it");
    }

    /**
     * A structure file of a few bytes saying it holds more longs than an array can is turned down by the game's count of
     * what that would take, before any of it is made — a few bytes inflating to gigabytes no different. A small one reads.
     */
    @Test
    void aStructureFileAskingForMoreThanAPasteTakesIsNotRead(@TempDir Path dir) throws IOException {
        Path bomb = dir.resolve("bomb.nbt");
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(bomb)))) {
            out.writeByte(Tag.TAG_COMPOUND);
            out.writeUTF("");
            out.writeByte(Tag.TAG_LONG_ARRAY);
            out.writeUTF("cells");
            out.writeInt(Integer.MAX_VALUE);
        }
        assertThrows(NbtAccounterException.class, () -> SceneClips.readTag(bomb));
        Path small = dir.resolve("small.nbt");
        CompoundTag tag = scene(1, "a");
        NbtIo.writeCompressed(tag, small);
        assertEquals(tag, SceneClips.readTag(small));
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
