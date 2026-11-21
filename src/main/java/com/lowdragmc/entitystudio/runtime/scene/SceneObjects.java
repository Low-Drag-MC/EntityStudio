package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.world.phys.Vec3;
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

    /**
     * An object only the editor has (doc 65 §5.3): a stand-in to work by. Neither a simulation of the scene nor a world it
     * is put into has it. One of the entity's own tags, so seen in its data and changed by {@code /tag} too.
     */
    public static final String EDITOR_ONLY = "es.editor_only";

    /**
     * An object a world the scene is put into does not get at once: kept with the placement for what plays the scene to
     * bring in ({@link ScenePlacement#spawn}) — a boss after its cutscene. Not in a simulation of the scene either.
     */
    public static final String SPAWN_LATER = "es.spawn_later";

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

    /** Each object's save, by its id. Not copies: read them only. */
    public void forEach(BiConsumer<UUID, CompoundTag> each) {
        byId.forEach(each);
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

    /**
     * What the level's loaded entities are now, over what was noted of them — riding changed too, as a command changes
     * it unheard: each saved once, on its own or inside what it rides. One riding a player, whom no save carries, is
     * kept as it was last noted.
     */
    public void refresh(ServerLevel level) {
        // what rode the objects as noted: one let off since is an object of its own
        Map<UUID, CompoundTag> carried = new LinkedHashMap<>();
        Map<UUID, CompoundTag> roots = new LinkedHashMap<>();
        Set<UUID> riding = new HashSet<>();
        for (Map.Entry<UUID, CompoundTag> noted : byId.entrySet()) {
            Entity entity = level.getEntity(noted.getKey());
            if (entity == null || entity.isRemoved()) {
                continue;
            }
            Entity root = entity.getRootVehicle();
            CompoundTag now = roots.containsKey(root.getUUID()) ? roots.get(root.getUUID()) : save(root);
            if (now == null) {
                continue;
            }
            ridersIn(noted.getValue(), carried);
            roots.put(root.getUUID(), now);
            if (root != entity) {
                riding.add(noted.getKey());
            }
        }
        riding.forEach(byId::remove);
        byId.putAll(roots);
        carried.forEach((id, last) -> {
            Entity rider = level.getEntity(id);
            Entity root = rider == null || rider.isRemoved() ? null : rider.getRootVehicle();
            if (root == null || byId.containsKey(root.getUUID())) {
                return;
            }
            CompoundTag now = save(root);
            if (now != null) {
                byId.put(root.getUUID(), now);
            } else {
                byId.putIfAbsent(id, last);
            }
        });
    }

    /** Every rider in {@code save}, riders' riders too, by id: each as it was saved. */
    private static void ridersIn(CompoundTag save, Map<UUID, CompoundTag> into) {
        ListTag riders = save.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) {
            CompoundTag rider = riders.getCompound(i);
            if (rider.hasUUID(Entity.UUID_TAG)) {
                into.put(rider.getUUID(Entity.UUID_TAG), rider);
            }
            ridersIn(rider, into);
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
        return generation(false);
    }

    /**
     * {@link #forGeneration}, for a level the scene is played in: its stand-ins and the objects kept for later left
     * out, as a world it is put into leaves them (doc 65 §10.20).
     */
    public Generation forPlay() {
        return generation(true);
    }

    private Generation generation(boolean played) {
        Long2ObjectMap<List<CompoundTag>> byColumn = new Long2ObjectOpenHashMap<>();
        for (CompoundTag save : byId.values()) {
            if (played && (isMarked(save, EDITOR_ONLY) || isMarked(save, SPAWN_LATER))) {
                continue;
            }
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

    /** Whether a save is marked {@code mark} — {@link #EDITOR_ONLY}, {@link #SPAWN_LATER}. */
    public static boolean isMarked(CompoundTag save, String mark) {
        ListTag tags = save.getList("Tags", Tag.TAG_STRING);
        for (int i = 0; i < tags.size(); i++) {
            if (mark.equals(tags.getString(i))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAnchor(CompoundTag save) {
        return EntityType.getKey(ESEntities.SCENE_ANCHOR.get()).toString().equals(save.getString(Entity.ID_TAG));
    }

    /** An anchor's save, its marks taken off, as a placement's point, where it stands in the scene. */
    static ScenePlacement.Anchor anchorOf(UUID id, CompoundTag save, HolderLookup.Provider registries) {
        double[] at = position(save);
        ListTag turn = save.getList("Rotation", Tag.TAG_FLOAT);
        return new ScenePlacement.Anchor(
                id,
                nameOf(save, registries),
                tagsOf(save),
                new Vec3(at[0], at[1], at[2]),
                turn.getFloat(0),
                turn.getFloat(1));
    }

    /** The own name in a save; blank for none, or one that cannot be read. */
    static String nameOf(CompoundTag save, HolderLookup.Provider registries) {
        if (!save.contains("CustomName", Tag.TAG_STRING)) {
            return "";
        }
        try {
            Component name = Component.Serializer.fromJson(save.getString("CustomName"), registries);
            return name == null ? "" : name.getString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** The tags in a save, as {@link Entity#getTags} has them once it is loaded. */
    static List<String> tagsOf(CompoundTag save) {
        List<String> tags = new ArrayList<>();
        ListTag tagList = save.getList("Tags", Tag.TAG_STRING);
        for (int i = 0; i < tagList.size(); i++) {
            tags.add(tagList.getString(i));
        }
        return List.copyOf(tags);
    }

    /** What a simulation of the scene, and a world it is put into, leave out at first: a stand-in, one brought in later. */
    public static boolean leftOutOfPlay(Entity entity) {
        return entity.getTags().contains(EDITOR_ONLY) || entity.getTags().contains(SPAWN_LATER);
    }

    /** {@code save} without the scene's own marks, its riders' too: what a world gets once the object is in it. */
    public static CompoundTag unmarked(CompoundTag save) {
        ListTag tags = save.getList("Tags", Tag.TAG_STRING);
        tags.removeIf(tag -> EDITOR_ONLY.equals(tag.getAsString()) || SPAWN_LATER.equals(tag.getAsString()));
        if (tags.isEmpty()) {
            save.remove("Tags");
        }
        ListTag riders = save.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) {
            unmarked(riders.getCompound(i));
        }
        return save;
    }
}
