package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/**
 * What a scene's edit level had when its player left the world with its blocks unsaved (doc 65 §10.6) — the level goes
 * with them, and the editor that still has the scene open could not be asked first. Kept beside the game, not among the
 * assets, until the scene goes into an edit level again and the editor asks whether to take it back, as an editor's
 * autosave is offered after a crash.
 *
 * <p>One per scene: kept under its id, or for a scene never saved, under the document that had it open. A scene file as
 * saving writes one, with when it was kept.
 */
public final class SceneRecovery {

    private static final String KEPT_AT = "kept_at";

    private SceneRecovery() {}

    public static File folder() {
        return FMLPaths.GAMEDIR
                .get()
                .resolve("entitystudio")
                .resolve("scene_recovery")
                .toFile();
    }

    /** What a scene's recovery is kept under: its id, or for one never saved, its document. File-name safe. */
    public static String keyOf(Optional<ResourceLocation> scene, UUID document) {
        return scene.map(id -> id.getNamespace() + "+" + id.getPath().replace('/', '+'))
                .orElseGet(() -> "unsaved+" + document);
    }

    /**
     * {@code key} as {@link #keyOf} makes one: a file's name in the folder, never a path out of it — a client names it.
     *
     * @throws IllegalArgumentException for anything else
     */
    public static String checkKey(String key) {
        // the '+' keyOf always puts in also rules out a device name Windows reserves (con, nul, ...)
        if (key.length() > 256 || !key.matches("[a-z0-9_.-]+\\+[a-z0-9_.+-]+")) {
            throw new IllegalArgumentException("not a scene recovery key: " + key);
        }
        return key;
    }

    public static File fileFor(String key) {
        return new File(folder(), key + SceneFile.EXTENSION);
    }

    public static boolean exists(String key) {
        return fileFor(key).isFile();
    }

    /** Kept, replacing what was kept before under the key. @return whether it was written */
    public static boolean write(String key, SceneSettings settings, CompoundTag terrain, ListTag objects) {
        File file = fileFor(key);
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) {
            EntityStudio.LOGGER.error("[es] could not make {} to keep a scene's unsaved changes", file.getParentFile());
            return false;
        }
        CompoundTag tag = SceneFile.compose(settings, terrain, objects);
        tag.putLong(KEPT_AT, System.currentTimeMillis());
        return SceneFile.write(file, tag);
    }

    /** What was kept under the key, as a scene file; null when nothing was, or it cannot be read. */
    @Nullable
    public static CompoundTag read(String key) {
        File file = fileFor(key);
        return file.isFile() ? SceneFile.read(file) : null;
    }

    /** When it was kept, in milliseconds since the epoch. */
    public static long keptAt(CompoundTag kept) {
        return kept.getLong(KEPT_AT);
    }

    public static void move(String from, String to) {
        try {
            Files.move(fileFor(from).toPath(), fileFor(to).toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            EntityStudio.LOGGER.error("[es] could not move the kept blocks {} to {}", from, to, e);
        }
    }

    public static void delete(String key) {
        File file = fileFor(key);
        if (file.isFile() && !file.delete()) {
            EntityStudio.LOGGER.warn("[es] could not delete the kept blocks {}", file);
        }
    }
}
