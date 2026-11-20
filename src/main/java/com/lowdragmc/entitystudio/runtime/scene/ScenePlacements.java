package com.lowdragmc.entitystudio.runtime.scene;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The scenes put into a level and what became of them (doc 65 §8.3, §10.20), saved with it: found by their number
 * ({@link ScenePlacement#id}).
 *
 * <pre>{@code
 * ScenePlacing.place(level, sceneId, at, Rotation.NONE, Mirror.NONE)
 *         .thenAccept(placed -> placed.entity(level, bossObjectId).ifPresent(boss -> ...));
 * ScenePlacements.spawn(level, placementId, laterObjectId);   // one kept for later, brought in now
 * }</pre>
 */
public final class ScenePlacements extends SavedData {

    private static final String ID = "es_scene_placements";

    private final Map<Integer, ScenePlacement> byId = new LinkedHashMap<>();
    private int nextId = 1;

    private ScenePlacements() {}

    public static ScenePlacements of(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(ScenePlacements::new, ScenePlacements::load), ID);
    }

    public Optional<ScenePlacement> get(int id) {
        return Optional.ofNullable(byId.get(id));
    }

    public Collection<ScenePlacement> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    int takeId() {
        setDirty();
        return nextId++;
    }

    void add(ScenePlacement placement) {
        byId.put(placement.id(), placement);
        setDirty();
    }

    /**
     * An object of placement {@code id} kept for later ({@link SceneObjects#SPAWN_LATER}) brought into {@code level} now,
     * where the placement put it: once — after that, it is one of the placement's objects. Empty when it is not kept, or
     * could not be made.
     */
    public static Optional<Entity> spawn(ServerLevel level, int id, UUID object) {
        ScenePlacements placements = of(level);
        ScenePlacement placement = placements.byId.get(id);
        CompoundTag save = placement == null ? null : placement.takeLater(object);
        if (save == null) {
            return Optional.empty();
        }
        placements.setDirty();
        Entity made = ScenePlacing.bringIn(level, save);
        if (made == null) {
            return Optional.empty();
        }
        placement.placed(object, made.getUUID());
        return Optional.of(made);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("next_id", nextId);
        ListTag list = new ListTag();
        byId.values().forEach(placement -> list.add(placement.write()));
        tag.put("placements", list);
        return tag;
    }

    private static ScenePlacements load(CompoundTag tag, HolderLookup.Provider registries) {
        ScenePlacements placements = new ScenePlacements();
        ListTag list = tag.getList("placements", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ScenePlacement placement = ScenePlacement.read(list.getCompound(i));
            if (placement != null) {
                placements.byId.put(placement.id(), placement);
            }
        }
        placements.nextId = Math.max(tag.getInt("next_id"), 1);
        return placements;
    }
}
