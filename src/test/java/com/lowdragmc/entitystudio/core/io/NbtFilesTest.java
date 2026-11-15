package com.lowdragmc.entitystudio.core.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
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
}
