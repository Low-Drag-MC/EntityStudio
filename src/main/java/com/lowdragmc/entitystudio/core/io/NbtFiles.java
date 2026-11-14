package com.lowdragmc.entitystudio.core.io;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.FastBufferedInputStream;
import org.jetbrains.annotations.Nullable;

/**
 * Reading an uncompressed NBT file, buffered.
 *
 * <p>Vanilla's {@code NbtIo.read(Path)} reads straight off the file stream, so each {@code int} of an int array is four
 * one-byte reads, each a call into the OS — and a clip or a mesh is mostly int arrays: decoding one clip took ~41 ms,
 * nearly all of it there (doc 66 §3.1). Its writer buffers; its reader does not.
 */
public final class NbtFiles {

    private NbtFiles() {}

    /** The file's compound, or null when there is no such file — as {@code NbtIo.read(Path)} answers. */
    @Nullable
    public static CompoundTag read(Path path) throws IOException {
        if (!Files.exists(path)) {
            return null;
        }
        try (var in = new DataInputStream(new FastBufferedInputStream(Files.newInputStream(path)))) {
            return NbtIo.read(in, NbtAccounter.unlimitedHeap());
        }
    }
}
