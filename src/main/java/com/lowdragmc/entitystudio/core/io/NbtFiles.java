package com.lowdragmc.entitystudio.core.io;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.FastBufferedInputStream;
import org.jetbrains.annotations.Nullable;

/**
 * Reading an uncompressed NBT file, buffered; writing one so that no reader sees half of it, or, one that can be made
 * again, without waiting on the disk.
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

    /**
     * {@code NbtIo.write(CompoundTag, Path)} without its {@code SYNC}: the file is handed to the system and not waited on
     * to reach the disk, two thirds of what writing a small file cost (doc 45 §10.1). Only for what can be made again:
     * a crash just after may leave it cut short or zero-filled.
     */
    public static void writeUnsynced(CompoundTag tag, Path path) throws IOException {
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
            NbtIo.write(tag, out);
        }
    }

    /** {@link #read(Path)} off a stream, which is closed after: a file a pack hands out. {@code source} names it. */
    public static CompoundTag read(InputStream stream, Object source) throws IOException {
        try (var in = new DataInputStream(new FastBufferedInputStream(stream))) {
            return NbtIo.read(in, NbtAccounter.unlimitedHeap());
        } catch (RuntimeException e) {
            throw new NotWhole(source, e);
        }
    }

    /**
     * {@link #read(Path)}, the bytes taken off the disk first: what fails after is the bytes, {@link NotWhole}, and
     * what fails before is the disk. Bytes left after the compound are {@link NotWhole} too: a file whose end a crash
     * left zero-filled reads as a compound that ends early.
     */
    @Nullable
    public static CompoundTag readWhole(Path path) throws IOException {
        if (!Files.exists(path)) {
            return null;
        }
        var bytes = new ByteArrayInputStream(Files.readAllBytes(path));
        CompoundTag tag;
        try {
            tag = NbtIo.read(new DataInputStream(bytes), NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            throw new NotWhole(path, e);
        }
        if (bytes.available() > 0) {
            throw new NotWhole(path + ": " + bytes.available() + " bytes after its end");
        }
        return tag;
    }

    /** The bytes are not one whole NBT compound: cut short, zero-filled, or not NBT at all. */
    public static final class NotWhole extends IOException {
        public NotWhole(String message) {
            super("not a whole NBT file: " + message);
        }

        NotWhole(Object source, Throwable cause) {
            super("not a whole NBT file: " + source, cause);
        }
    }

    private static final int REPLACE_ATTEMPTS = 10;

    /**
     * Writes the compound beside {@code file} and moves it over it, so a crash or a reader at the same moment never
     * sees half a file. Nothing is left beside it when this fails.
     *
     * <p>⚠️ Windows refuses to replace a file anything has open ({@code AccessDeniedException}), so the move is tried
     * again for up to about half a second: an asset another write finished two seconds before was briefly held, and
     * the install writing it failed (multi-client run, 12-15).
     */
    public static void writeReplacing(CompoundTag tag, Path file, boolean compressed) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            if (compressed) {
                NbtIo.writeCompressed(tag, temp);
            } else {
                NbtIo.write(tag, temp);
            }
            replace(temp, file);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private static void replace(Path from, Path to) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (AccessDeniedException e) {
                if (attempt == REPLACE_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(attempt * 10L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
