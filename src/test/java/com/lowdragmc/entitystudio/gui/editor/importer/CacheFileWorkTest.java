package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.material.MaterialData;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A cache's files written and deleted several at a time: all of them, into folders none of them has made yet. */
class CacheFileWorkTest {

    @TempDir
    Path folder;

    @Test
    void manyWritesIntoOneNewFolderAllLand() throws IOException {
        File into = folder.resolve("cache").resolve("material").toFile();
        List<CacheFileWork.Task> writes = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            String name = "M" + i;
            File file = new File(into, name + ImportedKind.MATERIAL.extension());
            writes.add(() -> ImportedKind.MATERIAL.write(file, MaterialData.defaultMaterial(name)));
        }
        CacheFileWork.runAll(writes);
        for (int i = 0; i < 200; i++) {
            var wrapper = NbtIo.read(new File(into, "M" + i + ImportedKind.MATERIAL.extension()).toPath());
            assertEquals("M" + i, ((MaterialData) ImportedKind.MATERIAL.decode(wrapper.getCompound("data"))).name());
        }
    }

    @Test
    void aFailureIsThrownOnceEveryOtherTaskHasRun() {
        AtomicInteger ran = new AtomicInteger();
        List<CacheFileWork.Task> tasks = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            int at = i;
            tasks.add(() -> {
                if (at == 10 || at == 70) {
                    throw new IOException("task " + at);
                }
                ran.incrementAndGet();
            });
        }
        IOException thrown = assertThrows(IOException.class, () -> CacheFileWork.runAll(tasks));
        assertEquals("task 10", thrown.getMessage(), "the first in the list's order");
        assertEquals(98, ran.get());
    }

    @Test
    void aFewRunInTurnAndStopAtTheFirstFailure() {
        AtomicInteger ran = new AtomicInteger();
        List<CacheFileWork.Task> tasks = List.of(
                ran::incrementAndGet,
                () -> {
                    throw new IOException("second");
                },
                ran::incrementAndGet);
        IOException thrown = assertThrows(IOException.class, () -> CacheFileWork.runAll(tasks));
        assertEquals("second", thrown.getMessage());
        assertEquals(1, ran.get(), "as the cache was written before: one at a time, stopping there");
    }

    @Test
    void deletingTakesNestedFoldersAndTheirFiles() throws IOException {
        Path root = folder.resolve("cache");
        for (int d = 0; d < 4; d++) {
            Path dir = root.resolve("kind" + d).resolve("deeper");
            Files.createDirectories(dir);
            for (int i = 0; i < 20; i++) {
                Files.writeString(dir.resolve("f" + i), "x");
                Files.writeString(dir.getParent().resolve("g" + i), "y");
            }
        }
        Files.createDirectories(root.resolve("empty"));
        CacheFileWork.deleteRecursively(root.toFile());
        assertFalse(Files.exists(root));
        assertTrue(Files.exists(folder), "only what was asked");
    }

    @Test
    void deletingAFileTakesIt() throws IOException {
        Path file = Files.writeString(folder.resolve("loose"), "x");
        CacheFileWork.deleteRecursively(file.toFile());
        assertFalse(Files.exists(file));
    }

    @Test
    void deletingWhatIsNotThereDoesNothing() {
        File missing = folder.resolve("missing").toFile();
        CacheFileWork.deleteRecursively(missing);
        assertFalse(missing.exists());
    }
}
