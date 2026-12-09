package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * The {@code .esscene} format (doc 65 §10.4): {@code {version, settings, terrain, objects}} as gzip NBT, the terrain
 * by far the largest part. One file per scene, as Unity's scene asset is.
 */
public final class SceneFile {

    public static final String EXTENSION = ".esscene";
    public static final int VERSION = 1;

    public static final String VERSION_KEY = "version";
    public static final String SETTINGS_KEY = "settings";
    public static final String TERRAIN_KEY = "terrain";
    public static final String OBJECTS_KEY = "objects";

    private SceneFile() {}

    /** A scene file's tag: its settings, its terrain as {@link SceneTerrain#write} wrote it, and its objects. */
    public static CompoundTag compose(SceneSettings settings, CompoundTag terrain, ListTag objects) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(VERSION_KEY, VERSION);
        tag.put(SETTINGS_KEY, settings.write());
        tag.put(TERRAIN_KEY, terrain);
        tag.put(OBJECTS_KEY, objects);
        return tag;
    }

    public static SceneSettings settings(CompoundTag tag) {
        return SceneSettings.read(tag.getCompound(SETTINGS_KEY));
    }

    public static CompoundTag terrain(CompoundTag tag) {
        return tag.getCompound(TERRAIN_KEY);
    }

    public static ListTag objects(CompoundTag tag) {
        return tag.getList(OBJECTS_KEY, Tag.TAG_COMPOUND);
    }

    /** Null when missing, unreadable, or written by a newer build, whose keys the next save would drop. */
    @Nullable
    public static CompoundTag read(File file) {
        return read(file, Long.MAX_VALUE);
    }

    /**
     * {@link #read(File)}, null too when its tag would take more than {@code maxBytes} by the game's own count: stopped
     * there, not inflated whole first.
     */
    @Nullable
    public static CompoundTag read(File file, long maxBytes) {
        if (!AssetFiles.isFile(file)) {
            return null;
        }
        try (InputStream in = AssetFiles.open(file)) {
            CompoundTag tag = NbtIo.readCompressed(in, NbtAccounter.create(maxBytes));
            if (tag.getInt(VERSION_KEY) > VERSION) {
                EntityStudio.LOGGER.error(
                        "[es] scene {} is version {} but this build understands {}",
                        file,
                        tag.getInt(VERSION_KEY),
                        VERSION);
                return null;
            }
            return tag;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("[es] could not read scene {}", file, e);
            return null;
        }
    }

    /** Written beside the file and moved over it, so a crash or a concurrent read never sees half a scene. */
    public static boolean write(File file, CompoundTag tag) {
        if (AssetFile.refusesWrite(file)) {
            return false;
        }
        Path temp = file.toPath().resolveSibling(file.getName() + ".tmp");
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("cannot create " + parent);
            }
            NbtIo.writeCompressed(tag, temp);
            try {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception e) {
            EntityStudio.LOGGER.error("[es] could not write scene {}", file, e);
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // the half-written copy is left; the scene itself is untouched
            }
            return false;
        }
    }
}
