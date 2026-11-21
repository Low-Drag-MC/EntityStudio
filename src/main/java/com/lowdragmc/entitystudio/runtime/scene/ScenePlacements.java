package com.lowdragmc.entitystudio.runtime.scene;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The scenes put into a level and what became of them (doc 65 §8.3, §10.20, §10.26), saved with it — one table a
 * level, in its {@code data} folder. Each kept till it is released: a placement's record is a handle what plays the
 * scene holds for as long as it needs it — read its anchors and let go at once, or keep it for the fight in the arena
 * and let go after. Its number is never given to another. A placement asked to keep no record (doc 65 §10.27) is in
 * none of this: only handed back, and nothing of it saved.
 *
 * <pre>{@code
 * ScenePlacing.place(level, sceneId, at, Rotation.NONE, Mirror.NONE).thenAccept(placed -> {
 *     Vec3 spot = placed.anchor("boss_spot").map(ScenePlacement.Anchor::pos).orElseThrow();
 *     placed.spawn(level, kept -> kept.name().equals("boss"));   // the ones kept for later, brought in now
 *     placed.release();                                          // done with it: the spot is still a Vec3
 * });
 * ScenePlacements.of(level).placementOf(boss);                   // the arena the boss came with
 * }</pre>
 */
public final class ScenePlacements extends SavedData {

    private static final String ID = "es_scene_placements";

    private final LinkedHashMap<Integer, ScenePlacement> byId = new LinkedHashMap<>();
    /** The placement each entity came in with, by its UUID: made from the records, not saved. */
    private final Map<UUID, ScenePlacement> byEntity = new HashMap<>();

    private int nextId = 1;

    ScenePlacements() {}

    public static ScenePlacements of(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(ScenePlacements::new, ScenePlacements::load), ID);
    }

    public Optional<ScenePlacement> get(int id) {
        return Optional.ofNullable(byId.get(id));
    }

    /** Every one kept, in the order they were put in. */
    public Collection<ScenePlacement> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    /** The ones of {@code scene}, newest first. */
    public List<ScenePlacement> ofScene(ResourceLocation scene) {
        return newestFirst(placement -> placement.scene().equals(scene));
    }

    /** The ones whose box holds {@code pos}, newest first: the one put in last is on top. */
    public List<ScenePlacement> at(BlockPos pos) {
        return newestFirst(placement -> placement.box().isInside(pos));
    }

    /** The ones whose box meets {@code box}, newest first. */
    public List<ScenePlacement> touching(BoundingBox box) {
        return newestFirst(placement -> placement.box().intersects(box));
    }

    /**
     * The one {@code entity} came in with: one of its objects, or one kept for later and brought in since. Empty for
     * any other, and once that placement is released.
     */
    public Optional<ScenePlacement> placementOf(Entity entity) {
        return Optional.ofNullable(byEntity.get(entity.getUUID()));
    }

    /**
     * Placement {@code id} let go of: its record forgotten, the objects it kept for later with it. What it put in stays
     * where it is, and what was read from it — an anchor's place — is as good as before. @return whether there was one
     */
    public boolean release(int id) {
        ScenePlacement placement = byId.remove(id);
        if (placement == null) {
            return false;
        }
        placement.objects().values().forEach(entity -> byEntity.remove(entity, placement));
        placement.forgotten();
        setDirty();
        return true;
    }

    private List<ScenePlacement> newestFirst(Predicate<ScenePlacement> match) {
        List<ScenePlacement> found = new ArrayList<>();
        for (ScenePlacement placement : byId.sequencedValues().reversed()) {
            if (match.test(placement)) {
                found.add(placement);
            }
        }
        return found;
    }

    int takeId() {
        setDirty();
        return nextId++;
    }

    void add(ScenePlacement placement) {
        byId.put(placement.id(), placement);
        placement.objects().values().forEach(entity -> byEntity.put(entity, placement));
        placement.markRecorded();
        setDirty();
    }

    /** {@code entity} comes in with {@code placement}: noted before it is in the level, so its first tick finds it. */
    void noteEntity(ScenePlacement placement, UUID entity) {
        byEntity.put(entity, placement);
        setDirty();
    }

    /** {@code entity}, noted for {@code placement}, did not come in after all. */
    void forgetEntity(ScenePlacement placement, UUID entity) {
        byEntity.remove(entity, placement);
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
        int next = Math.max(tag.getInt("next_id"), 1);
        ListTag list = tag.getList("placements", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ScenePlacement placement = ScenePlacement.read(placements, list.getCompound(i));
            if (placement != null) {
                placements.byId.put(placement.id(), placement);
                placement.objects().values().forEach(entity -> placements.byEntity.put(entity, placement));
                placement.markRecorded();
                next = Math.max(next, placement.id() + 1);
            }
        }
        placements.nextId = next;
        return placements;
    }
}
