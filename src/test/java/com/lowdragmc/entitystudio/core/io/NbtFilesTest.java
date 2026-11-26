package com.lowdragmc.entitystudio.core.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link NbtFiles#read}: vanilla's {@code NbtIo.read(Path)}, buffered. */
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
}
