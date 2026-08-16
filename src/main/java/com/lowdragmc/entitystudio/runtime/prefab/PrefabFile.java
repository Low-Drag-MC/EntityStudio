package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * Reading and writing a {@code .esprefab} — a document whose whole content is one object tree
 * (design doc 17).
 *
 * <p>Deliberately a handle plus static IO rather than "the tree itself is the resource value":
 * the resource panel lists every prefab in the library and would otherwise deserialise all of
 * them just to draw a row of names. The tree is read when something actually needs it.
 *
 * <p>Lives in {@code runtime} because the entity path has to load these without the editor —
 * a client that has never opened the editor still has to draw its entities.
 */
public record PrefabFile(File file) {

    public static final String EXTENSION = ".esprefab";
    private static final String VERSION_KEY = "version";
    private static final String ROOT_KEY = "root";
    /**
     * 4 — asset references are paths, and components name the objects they drive: a skinned
     * renderer carries its {@code bones[]} and an animation its rig, both baked at import.
     *
     * <p>An older tree still loads. Its name references still resolve while nothing collides, and
     * unbound bones show as unbound in the inspector with a warning to match. An older file that an
     * <i>import</i> generated is regenerated instead, since re-deriving it costs nothing and
     * leaving it would mean a character in its bind pose — or, worse, another model's geometry.
     */
    public static final int VERSION = 4;

    /** Display name: the file name without the extension. */
    public String name() {
        String fileName = file.getName();
        return fileName.endsWith(EXTENSION)
                ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
    }

    /** The version this file was written with, or 0 when it is missing or unreadable. */
    public int version() {
        try {
            CompoundTag tag = NbtIo.read(file.toPath());
            return tag == null ? 0 : tag.getInt(VERSION_KEY);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Reads the object tree.
     *
     * @return null when the file is missing or unreadable — callers degrade rather than throw,
     *         because a prefab referenced by an entity may simply not be installed on this client
     */
    @Nullable
    public ESObject readTree() {
        try {
            CompoundTag tag = NbtIo.read(file.toPath());
            if (tag == null || !tag.contains(ROOT_KEY)) {
                return null;
            }
            int version = tag.getInt(VERSION_KEY);
            if (version > VERSION) {
                // written by a newer build: refuse rather than silently loading a tree whose
                // unknown keys we would drop on the next save
                EntityStudio.LOGGER.error("Prefab {} is version {} but this build understands {}",
                        file, version, VERSION);
                return null;
            }
            return ESObject.deserialize(tag.getCompound(ROOT_KEY));
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to read prefab {}", file, e);
            return null;
        }
    }

    public boolean write(ESObject root) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new java.io.IOException("cannot create " + parent);
            }
            CompoundTag tag = new CompoundTag();
            tag.putInt(VERSION_KEY, VERSION);
            tag.put(ROOT_KEY, root.serialize());
            NbtIo.write(tag, file.toPath());
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("Failed to write prefab {}", file, e);
            return false;
        }
    }
}
