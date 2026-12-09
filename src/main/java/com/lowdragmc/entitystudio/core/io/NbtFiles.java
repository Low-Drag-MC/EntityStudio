package com.lowdragmc.entitystudio.core.io;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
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

    /**
     * The file's compound, or null when there is no such file — as {@code NbtIo.read(Path)} answers.
     *
     * @throws IOException also for a file that is not whole NBT. Vanilla reports a file cut short inside a tag as a
     *     crash ({@code ReportedNbtException}, unchecked), and one being rewritten as it is read (an asset saved by the
     *     editor while a server runs it) is exactly that: unchecked, it went through every caller that handles an
     *     unreadable file and took the server's tick down. Any unchecked failure of the reader, not only that one:
     *     building the crash report can fail too (outside a launched game it throws "Game version not set").
     */
    @Nullable
    public static CompoundTag read(Path path) throws IOException {
        if (!Files.exists(path)) {
            return null;
        }
        return read(Files.newInputStream(path), path);
    }

    /** {@link #read(Path)} off a stream, which is closed after: a file a pack hands out. {@code source} names it. */
    public static CompoundTag read(InputStream stream, Object source) throws IOException {
        try (var in = new DataInputStream(new FastBufferedInputStream(stream))) {
            return NbtIo.read(in, NbtAccounter.unlimitedHeap());
        } catch (RuntimeException e) {
            throw new IOException("not a whole NBT file: " + source, e);
        }
    }
}
