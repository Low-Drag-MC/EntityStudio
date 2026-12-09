package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

/**
 * Reading and writing a {@code .esprefab}, a document whose whole content is one object tree (doc 17).
 *
 * <p>A handle plus static IO rather than the tree as the resource value: the resource panel lists every prefab and
 * would otherwise deserialise all of them to draw a row of names. In {@code runtime} because a client that never
 * opened the editor still has to load these to draw its entities.
 */
public record PrefabFile(File file) {

    public static final String EXTENSION = ".esprefab";
    private static final String VERSION_KEY = "version";
    private static final String ROOT_KEY = "root";
    /**
     * 8: a child entry may be a nested prefab record (doc 42 §3); older builds refuse the file rather than drop
     * records on save.
     *
     * <p>7: every distance in a tree is in blocks, the import scale baked through the skeleton, vertices and clips
     * rather than left on the rig's root joint, so a collider radius of 0.3 is 0.3 blocks.
     *
     * <p>4: asset references are paths, and components name the objects they drive (a skinned renderer its
     * {@code bones[]}, an animation its rig), both baked at import.
     *
     * <p>An older tree is read as it is, not converted.
     */
    public static final int VERSION = 8;

    /** Display name: the file name without the extension. */
    public String name() {
        String fileName = file.getName();
        return fileName.endsWith(EXTENSION) ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
    }

    /**
     * Reads the tree without a library: nested prefabs become stand-ins. Use
     * {@link #readTree(PrefabBaker.Templates)} for a tree that will be used.
     *
     * @return null when missing or unreadable
     */
    @Nullable
    public ESObject readTree() {
        return readTree(id -> null);
    }

    @Nullable
    public ESObject readTree(PrefabBaker.Templates templates) {
        CompoundTag tag = readTag();
        return tag == null ? null : fromTag(tag, templates);
    }

    /** Null when missing or unreadable. */
    @Nullable
    public CompoundTag readTag() {
        try {
            // through the namespace's layers: one a mod's jar ships is read from there
            return AssetFile.readNbt(file);
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read prefab {}", file, e);
            return null;
        }
    }

    public boolean write(ESObject root) {
        return writeTag(toTag(root));
    }

    /** Written beside the file and moved over it, so a crash or a concurrent read never sees half a prefab. */
    boolean writeTag(CompoundTag tag) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("cannot create " + parent);
            }
            Path temp = file.toPath().resolveSibling(file.getName() + ".tmp");
            NbtIo.write(tag, temp);
            try {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write prefab {}", file, e);
            return false;
        }
    }

    /**
     * The whole {@code .esprefab} format, in one place. Static and separate from the file IO because the editor, whose
     * document is a prefab ({@code ESPrefabProject}), produces it too; otherwise a project would be saved in LDLib2's
     * {@code {meta, data}} envelope and the format would differ by who wrote it, failing as a prefab that draws
     * nothing.
     */
    public static CompoundTag toTag(ESObject root) {
        return wrap(new PrefabWriter().write(root));
    }

    /** A file holding {@code rootEntry}, a tree as {@link PrefabWriter} writes one. */
    public static CompoundTag wrap(CompoundTag rootEntry) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(VERSION_KEY, VERSION);
        tag.put(ROOT_KEY, rootEntry);
        return tag;
    }

    /** The inverse, without a library: nested prefabs become stand-ins. */
    @Nullable
    public static ESObject fromTag(@Nullable CompoundTag tag) {
        return fromTag(tag, id -> null);
    }

    /** Null for a tag that is not a prefab or is from a newer build. */
    @Nullable
    public static ESObject fromTag(@Nullable CompoundTag tag, PrefabBaker.Templates templates) {
        if (tag == null || !tag.contains(ROOT_KEY)) {
            return null;
        }
        int version = tag.getInt(VERSION_KEY);
        if (version > VERSION) {
            // written by a newer build: refuse rather than load a tree whose unknown keys the next save would drop
            EntityStudio.LOGGER.error("A prefab is version {} but this build understands {}", version, VERSION);
            return null;
        }
        return new PrefabBaker(templates).read(tag.getCompound(ROOT_KEY));
    }
}
