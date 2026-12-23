package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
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
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * A scene's objects (doc 65 §5.3, §10.8): its entities (prefab bodies, vanilla and other mods' entities), each as its
 * save, keyed by its UUID, which is the object's id. In edit space, as the terrain is.
 *
 * <p>An edit level's are kept here as they change, not read off the level: an entity far from the player is not loaded,
 * and a save must still have it. Loaded ones are read again when it matters ({@link #refresh}), since what a name tag
 * or a command changes fires no event.
 */
public final class SceneObjects {

    /**
     * Entity tag for a stand-in only the editor has: neither a simulation of the scene nor a world it is put into gets
     * it. A plain entity tag, so {@code /tag} changes it too.
     */
    public static final String EDITOR_ONLY = "es.editor_only";

    /**
     * Entity tag for an object a world does not get at once: kept with the placement for the game to bring in later
     * ({@link ScenePlacement#spawn}), a boss after its cutscene. Not in a simulation of the scene either.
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

    /** Not copies: read them only. */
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
     * Saves the loaded entities again over what was noted, riding included (a command changes it unheard): each saved
     * once, on its own or inside what it rides. One riding a player, whom no save carries, keeps its last noted save;
     * one a sequence previewed there plays on is as it was before ({@link SequencePreviews#savedAsItWas}).
     */
    public void refresh(ServerLevel level) {
        // what rode the objects as noted: one let off since is an object of its own
        Map<UUID, CompoundTag> carried = new LinkedHashMap<>();
        Map<UUID, CompoundTag> roots = new LinkedHashMap<>();
        Map<UUID, CompoundTag> asBefore = new HashMap<>();
        Map<UUID, CompoundTag> rodeBefore = new HashMap<>();
        for (UUID id : byId.keySet()) {
            Entity entity = level.getEntity(id);
            CompoundTag before = entity == null ? null : SequencePreviews.savedAsItWas(entity);
            if (before != null) {
                asBefore.put(id, before);
                ridersIn(before, rodeBefore);
            }
        }
        Set<UUID> riding = new HashSet<>();
        for (Map.Entry<UUID, CompoundTag> noted : byId.entrySet()) {
            Entity entity = level.getEntity(noted.getKey());
            if (entity == null || entity.isRemoved()) {
                continue;
            }
            CompoundTag before = asBefore.get(noted.getKey());
            Entity root = before != null ? entity : entity.getRootVehicle();
            if (rodeBefore.containsKey(noted.getKey())) {
                riding.add(noted.getKey());
                continue;
            }
            if (root != entity && asBefore.containsKey(root.getUUID())) {
                continue; // got on for the preview only: as noted
            }
            CompoundTag now = before != null
                    ? before
                    : roots.containsKey(root.getUUID()) ? roots.get(root.getUUID()) : save(root);
            if (now == null) {
                continue;
            }
            if (before == null && !asBefore.isEmpty()) {
                letOff(now, rider -> asBefore.containsKey(rider) || rodeBefore.containsKey(rider));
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
            if (root == null || byId.containsKey(root.getUUID()) || rodeBefore.containsKey(id)) {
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

    /** Takes the riders {@code whose} names out of {@code save}, with what rides them. */
    private static void letOff(CompoundTag save, Predicate<UUID> whose) {
        ListTag riders = save.getList(Entity.PASSENGERS_TAG, Tag.TAG_COMPOUND);
        riders.removeIf(rider -> whose.test(((CompoundTag) rider).getUUID(Entity.UUID_TAG)));
        riders.forEach(rider -> letOff((CompoundTag) rider, whose));
    }

    /** Every rider in {@code save}, riders' riders too, by id. */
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

    /** Copies of those standing inside {@code bounds}, as a scene file keeps them. */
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

    /** By chunk column, for a level generated from them. A copy: generation's threads read it. */
    public Generation forGeneration() {
        return generation(false);
    }

    /**
     * {@link #forGeneration} for a level the scene is played in: stand-ins and objects kept for later left out, as a
     * world it is put into leaves them (doc 65 §10.20).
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

    /** The objects a level starts with, put into each chunk as it is generated, as saved entities built on load. */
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
     * What the History calls it, as the Runtime pane does: its own name, a body's prefab, or its type. Either the name
     * itself or a translation key; a client shows both.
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

    /** Its type's translation key, for one known only by its save. */
    public static String describe(CompoundTag save) {
        return EntityType.by(save).map(EntityType::getDescriptionId).orElse(save.getString(Entity.ID_TAG));
    }

    /** The prefab a save's body wears (its first mount), or null for none: a vanilla entity, a bare one. */
    @Nullable
    public static ResourceLocation prefabOf(CompoundTag save) {
        ResourceLocation key = NeoForgeRegistries.ATTACHMENT_TYPES.getKey(ESAttachments.MOUNTS.get());
        Tag mounts = key == null
                ? null
                : save.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY).get(key.toString());
        return mounts == null
                ? null
                : ESMounts.CODEC
                        .parse(NbtOps.INSTANCE, mounts)
                        .result()
                        .filter(worn -> !worn.isEmpty())
                        .map(worn -> worn.mounts().get(0).prefab())
                        .orElse(null);
    }

    /** @param mark {@link #EDITOR_ONLY} or {@link #SPAWN_LATER} */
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

    /** An anchor as a placement's point, where it stands in the scene; {@code save} already {@link #unmarked}. */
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

    /** The custom name in a save; blank for none, or one that cannot be read. */
    public static String nameOf(CompoundTag save, HolderLookup.Provider registries) {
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

    /** What a simulation of the scene and a world it is put into leave out at first: stand-ins, ones for later. */
    public static boolean leftOutOfPlay(Entity entity) {
        return entity.getTags().contains(EDITOR_ONLY) || entity.getTags().contains(SPAWN_LATER);
    }

    /**
     * Takes the scene's marks off {@code save} and its riders, in place, and returns it: what a world gets once the
     * object is in it.
     */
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
