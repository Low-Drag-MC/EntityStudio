package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's objects (doc 65 §5.3, §10.8): its entities — prefab bodies, vanilla and other mods' entities with what they
 * wear — each as its save, by its UUID, which is the object's id. In edit space, as the terrain is.
 *
 * <p>An edit level's are kept here as they change, not read off the level: an entity whose chunk is far from the player
 * is not loaded, and a save must still have it. A loaded one is read again when it matters — what a name tag or a
 * command changed on it goes by no event.
 */
public final class SceneObjects {

    private final Map<UUID, CompoundTag> byId = new LinkedHashMap<>();

    public static SceneObjects read(ListTag saves) {
        SceneObjects objects = new SceneObjects();
        for (int i = 0; i < saves.size(); i++) {
            CompoundTag save = saves.getCompound(i);
            if (save.hasUUID(Entity.UUID_TAG)) {
                objects.byId.put(save.getUUID(Entity.UUID_TAG), save.copy());
            }
        }
        return objects;
    }

    /** Not a player, and not riding: what a vehicle carries is saved with the vehicle. */
    public static boolean isObject(Entity entity) {
        return !(entity instanceof Player) && !entity.isPassenger();
    }

    @Nullable
    public static CompoundTag save(Entity entity) {
        if (!isObject(entity)) {
            return null;
        }
        CompoundTag save = new CompoundTag();
        // not saveAsPassenger: one removed a moment ago is no longer "to be saved", and its removal is what is noted
        save.putString(Entity.ID_TAG, EntityType.getKey(entity.getType()).toString());
        entity.saveWithoutId(save);
        return save;
    }

    public SceneObjects copy() {
        SceneObjects copy = new SceneObjects();
        byId.forEach((id, save) -> copy.byId.put(id, save.copy()));
        return copy;
    }

    public void put(UUID id, CompoundTag save) {
        byId.put(id, save);
    }

    public void remove(UUID id) {
        byId.remove(id);
    }

    @Nullable
    public CompoundTag get(UUID id) {
        return byId.get(id);
    }

    public int size() {
        return byId.size();
    }

    /** What the level's loaded entities are now, over what was noted of them. */
    public void refresh(ServerLevel level) {
        for (UUID id : List.copyOf(byId.keySet())) {
            Entity entity = level.getEntity(id);
            CompoundTag now = entity == null || entity.isRemoved() ? null : save(entity);
            if (now != null) {
                byId.put(id, now);
            }
        }
    }

    /** Those standing inside {@code bounds}, as a scene file keeps them. */
    public ListTag write(BoundingBox bounds) {
        ListTag out = new ListTag();
        for (CompoundTag save : byId.values()) {
            double[] at = position(save);
            if (bounds.isInside(BlockPos.containing(at[0], at[1], at[2]))) {
                out.add(save.copy());
            }
        }
        return out;
    }

    /** By chunk column, for a level being made of them: read from generation's threads, so a copy of its own. */
    public Generation forGeneration() {
        Long2ObjectMap<List<CompoundTag>> byColumn = new Long2ObjectOpenHashMap<>();
        for (CompoundTag save : byId.values()) {
            double[] at = position(save);
            long column = ChunkPos.asLong(SectionPos.posToSectionCoord(at[0]), SectionPos.posToSectionCoord(at[2]));
            byColumn.computeIfAbsent(column, key -> new ArrayList<>()).add(save.copy());
        }
        return new Generation(byColumn);
    }

    private static double[] position(CompoundTag save) {
        ListTag pos = save.getList("Pos", Tag.TAG_DOUBLE);
        return pos.size() == 3
                ? new double[] {pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)}
                : new double[] {0, 0, 0};
    }

    /** The objects a level starts with, put in each chunk as it is made — as its own saved entities, built on load. */
    public record Generation(Long2ObjectMap<List<CompoundTag>> byColumn) {

        public static final Generation NONE = new Generation(new Long2ObjectOpenHashMap<>());

        public void place(ChunkAccess chunk) {
            List<CompoundTag> here = byColumn.get(chunk.getPos().toLong());
            if (here != null && chunk instanceof ProtoChunk generating) {
                here.forEach(save -> generating.addEntity(save.copy()));
            }
        }
    }

    /**
     * What the History calls it, as the Runtime pane does: its own name, a body's prefab, or its type's — the name
     * itself, or a translation key, which a client shows either way.
     */
    static String name(Entity entity) {
        Component custom = entity.getCustomName();
        if (custom != null) {
            return custom.getString();
        }
        ResourceLocation prefab = entity instanceof StudioBodied body ? body.prefabRef() : null;
        return prefab != null
                ? PrefabLoader.displayName(prefab)
                : entity.getType().getDescriptionId();
    }

    /** Its type's name, as a translation key: for one known only by its save. */
    static String describe(CompoundTag save) {
        return EntityType.by(save).map(EntityType::getDescriptionId).orElse(save.getString(Entity.ID_TAG));
    }
}
