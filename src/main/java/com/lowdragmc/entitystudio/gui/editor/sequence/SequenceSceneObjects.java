package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.lowdraglib2.utils.AssetFiles;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The objects of a sequence's preview scene (doc 69 §31), as its file has them, for the pickers of its origin and of
 * who plays its roles. The file is read again only once it has changed.
 */
final class SequenceSceneObjects {

    /** How often the file is looked at: every row asks every tick, and a look at a file may take milliseconds. */
    private static final long LOOKS_EVERY_MS = 500;

    private SequenceSceneObjects() {}

    /**
     * @param label  its name, else what it is (a prefab's name, an entity's type), with where it stands: two of a kind
     *               are told apart by it
     * @param anchor a point of the scene rather than a body
     * @param later  kept for later: in the scene's preview only once a role is played by it
     * @param at     where it stands, in the scene's numbers
     * @param yaw    the way it faces, in degrees as an entity's
     */
    record Entry(UUID id, String label, boolean anchor, boolean later, Vec3 at, float yaw) {}

    @Nullable
    private static ResourceLocation readScene;

    private static long readStamp;
    private static long lookedAt;
    private static List<Entry> read = List.of();

    /** Its objects, anchors and bodies alike, in the file's order; empty with no scene, or one that cannot be read. */
    static synchronized List<Entry> of(@Nullable ResourceLocation scene) {
        if (scene == null) {
            return List.of();
        }
        long now = Util.getMillis();
        if (scene.equals(readScene) && now - lookedAt < LOOKS_EVERY_MS) {
            return read;
        }
        File file;
        try {
            file = SceneLoader.fileFor(SceneLoader.checkId(scene));
        } catch (IllegalArgumentException e) {
            return List.of();
        }
        lookedAt = now;
        long stamp = AssetFiles.isFile(file) ? AssetFiles.lastModified(file) : -1L;
        if (scene.equals(readScene) && stamp == readStamp) {
            return read;
        }
        readScene = scene;
        readStamp = stamp;
        read = stamp < 0 ? List.of() : list(SceneFile.read(file));
        return read;
    }

    @Nullable
    static Entry find(@Nullable ResourceLocation scene, @Nullable UUID id) {
        if (id == null) {
            return null;
        }
        for (Entry entry : of(scene)) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    private static List<Entry> list(@Nullable CompoundTag file) {
        List<Entry> entries = new ArrayList<>();
        if (file == null) {
            return entries;
        }
        var level = Minecraft.getInstance().level;
        HolderLookup.Provider registries = level == null ? null : level.registryAccess();
        ListTag saves = SceneFile.objects(file);
        for (int i = 0; i < saves.size(); i++) {
            CompoundTag save = saves.getCompound(i);
            if (save.hasUUID("UUID")) {
                ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
                ListTag turn = save.getList("Rotation", Tag.TAG_FLOAT);
                entries.add(new Entry(
                        save.getUUID("UUID"),
                        labelOf(save, registries),
                        SceneObjects.isAnchor(save),
                        SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER),
                        pos.size() == 3 ? new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)) : Vec3.ZERO,
                        turn.getFloat(0)));
            }
        }
        return List.copyOf(entries);
    }

    private static String labelOf(CompoundTag save, @Nullable HolderLookup.Provider registries) {
        String name = registries == null ? "" : SceneObjects.nameOf(save, registries);
        if (name.isBlank()) {
            ResourceLocation prefab = SceneObjects.prefabOf(save);
            name = prefab != null ? PrefabLoader.displayName(prefab) : I18n.get(SceneObjects.describe(save));
        }
        ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
        if (pos.size() == 3) {
            BlockPos at = BlockPos.containing(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2));
            name += "  (" + at.getX() + ", " + at.getY() + ", " + at.getZ() + ")";
        }
        return name;
    }
}
