package com.lowdragmc.entitystudio.core.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link NbtFiles}: vanilla's {@code NbtIo.read(Path)}, buffered; {@link NbtFiles#writeReplacing}; and the write
 * without {@code SYNC}.
 */
class NbtFilesTest {

    @Test
    void aMissingFileIsNothing(@TempDir Path dir) throws Exception {
        assertNull(NbtFiles.read(dir.resolve("missing.nbt")));
    }

    @Test
    void readsBackWhatVanillaWrote(@TempDir Path dir) throws Exception {
        int[] samples = new int[100_000];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = i * 31;
        }
        CompoundTag written = new CompoundTag();
        written.putIntArray("samples", samples);
        written.putString("name", "walk");
        Path file = dir.resolve("clip.nbt");
        NbtIo.write(written, file);

        CompoundTag read = NbtFiles.read(file);
        assertEquals(written, read);
        assertArrayEquals(samples, read.getIntArray("samples"));
        assertEquals(NbtIo.read(file), read, "what vanilla's own read gives");
    }

    /** Byte for byte what vanilla writes, and over a longer file, only what was written this time. */
    @Test
    void writesWhatVanillaWritesWithoutWaitingOnTheDisk(@TempDir Path dir) throws Exception {
        CompoundTag longer = new CompoundTag();
        longer.putIntArray("samples", new int[1000]);
        CompoundTag written = new CompoundTag();
        written.putString("name", "walk");
        Path vanilla = dir.resolve("vanilla.nbt");
        Path file = dir.resolve("cached.nbt");
        NbtIo.write(written, vanilla);
        NbtFiles.writeUnsynced(longer, file);
        NbtFiles.writeUnsynced(written, file);

        assertArrayEquals(Files.readAllBytes(vanilla), Files.readAllBytes(file));
        assertEquals(written, NbtFiles.read(file));
    }

    /** Cut short inside a tag, vanilla throws an unchecked crash report; here it is the checked unreadable file. */
    @Test
    void aFileCutShortIsAnIOException(@TempDir Path dir) throws Exception {
        CompoundTag written = new CompoundTag();
        written.putIntArray("samples", new int[1000]);
        Path file = dir.resolve("half.nbt");
        NbtIo.write(written, file);
        byte[] whole = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(whole, whole.length / 2));

        // ReportedNbtException in a launched game; here building its crash report fails first, unchecked too
        assertThrows(RuntimeException.class, () -> NbtIo.read(file), "vanilla's own read: unchecked");
        assertThrows(IOException.class, () -> NbtFiles.read(file));
    }

    @Test
    void writesOverWhatIsThereAndLeavesNothingBeside(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("nested").resolve("a.esprefab");
        NbtFiles.writeReplacing(named("first"), file, false);
        NbtFiles.writeReplacing(named("second"), file, false);
        assertEquals(named("second"), NbtFiles.read(file));
        assertFalse(Files.exists(file.resolveSibling("a.esprefab.tmp")));

        Path scene = dir.resolve("a.esscene");
        NbtFiles.writeReplacing(named("scene"), scene, true);
        assertEquals(named("scene"), NbtIo.readCompressed(scene, NbtAccounter.unlimitedHeap()));
        assertFalse(Files.exists(dir.resolve("a.esscene.tmp")));
    }

    /** java.io's readers open without delete sharing, so Windows refuses to replace the file under one. */
    @Test
    void waitsOutAReaderThatLetsGoSoon(@TempDir Path dir) throws Exception {
        assumeTrue(isWindows());
        Path file = dir.resolve("a.esprefab");
        NbtFiles.writeReplacing(named("first"), file, false);
        FileInputStream reader = new FileInputStream(file.toFile());
        Thread letGo = new Thread(() -> {
            try {
                Thread.sleep(60);
                reader.close();
            } catch (Exception ignored) {
                // the write below fails on its own if the reader never lets go
            }
        });
        letGo.start();
        try {
            NbtFiles.writeReplacing(named("second"), file, false);
        } finally {
            letGo.join();
            reader.close();
        }
        assertEquals(named("second"), NbtFiles.read(file));
    }

    @Test
    void aReaderThatNeverLetsGoFailsTheWriteAndLeavesTheFile(@TempDir Path dir) throws Exception {
        assumeTrue(isWindows());
        Path file = dir.resolve("a.esprefab");
        NbtFiles.writeReplacing(named("first"), file, false);
        try (FileInputStream ignored = new FileInputStream(file.toFile())) {
            assertThrows(AccessDeniedException.class, () -> NbtFiles.writeReplacing(named("second"), file, false));
        }
        assertEquals(named("first"), NbtFiles.read(file));
        assertFalse(Files.exists(dir.resolve("a.esprefab.tmp")));
    }

    private static CompoundTag named(String name) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        return tag;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
    }
}
