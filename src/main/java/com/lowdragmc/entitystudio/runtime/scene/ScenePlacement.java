package com.lowdragmc.entitystudio.runtime.scene;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One time a scene was put into a level (doc 65 §8.3, §10.20, §10.26): which scene, its box, rotation and mirror, and
 * what became of its objects: the entity each is now, keyed by the object's id (its UUID in the scene); its anchors as
 * points; the objects kept to be brought in later. The game finds its people and places through it: this arena's boss,
 * whichever arena it is.
 *
 * <p>Its record is kept with its level till released ({@link #release}), found by position and by entity, and saved. A
 * released one can still be read but brings nothing more in. One placed keeping no record (doc 65 §10.27) exists only
 * as the object handed back: usable while held, found by nothing, saved nowhere.
 */
public final class ScenePlacement {

    /** An anchor of the scene, where the placement put it; yaw and pitch are Minecraft's. */
    public record Anchor(UUID id, String name, List<String> tags, Vec3 pos, float yaw, float pitch) {

        public Anchor {
            tags = List.copyOf(tags);
        }
    }

    /** An object kept to be brought in later ({@link SceneObjects#SPAWN_LATER}). */
    public record Kept(UUID id, String name, List<String> tags) {

        public Kept {
            tags = List.copyOf(tags);
        }
    }

    /** A kept object and its save, already where the placement put it. */
    record Later(Kept kept, CompoundTag save) {}

    /**
     * Its level's table, even when not recorded in it: it tells which level this was put into, the only level its
     * kept objects may come into.
     */
    private final ScenePlacements table;

    private final int id;
    private final ResourceLocation scene;
    private final BoundingBox box;
    private final Rotation rotation;
    private final Mirror mirror;
    private final Map<UUID, UUID> objects;
    private final List<Anchor> anchors;
    private final Map<UUID, Later> later = new LinkedHashMap<>();
    /** In its table (added or loaded) and not released. */
    private boolean recorded;

    private boolean released;

    ScenePlacement(
            ScenePlacements table,
            int id,
            ResourceLocation scene,
            BoundingBox box,
            Rotation rotation,
            Mirror mirror,
            Map<UUID, UUID> objects,
            List<Anchor> anchors,
            List<Later> later) {
        this.table = table;
        this.id = id;
        this.scene = scene;
        this.box = box;
        this.rotation = rotation;
        this.mirror = mirror;
        this.objects = new LinkedHashMap<>(objects);
        this.anchors = new ArrayList<>(anchors);
        later.forEach(this::keep);
    }

    /**
     * The record of a simulation's level made from the scene itself: not turned, each object's entity the object
     * itself. Otherwise as a world it is put into notes it: stand-ins left out, anchors as points, ones for later kept.
     */
    static ScenePlacement asPlayed(
            ScenePlacements table,
            int id,
            ResourceLocation scene,
            BoundingBox bounds,
            SceneObjects of,
            HolderLookup.Provider registries) {
        Map<UUID, UUID> objects = new LinkedHashMap<>();
        List<Anchor> anchors = new ArrayList<>();
        List<Later> later = new ArrayList<>();
        of.forEach((object, save) -> {
            if (SceneObjects.isMarked(save, SceneObjects.EDITOR_ONLY)) {
                return;
            }
            if (SceneObjects.isAnchor(save)) {
                anchors.add(SceneObjects.anchorOf(object, SceneObjects.unmarked(save.copy()), registries));
            } else if (SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER)) {
                CompoundTag unmarked = SceneObjects.unmarked(save.copy());
                later.add(new Later(
                        new Kept(object, SceneObjects.nameOf(unmarked, registries), SceneObjects.tagsOf(unmarked)),
                        unmarked));
            } else {
                objects.put(object, object);
            }
        });
        return new ScenePlacement(table, id, scene, bounds, Rotation.NONE, Mirror.NONE, objects, anchors, later);
    }

    /** Its number in its level, from 1, never reused; 0 for one placed keeping no record. */
    public int id() {
        return id;
    }

    public ResourceLocation scene() {
        return scene;
    }

    public BoundingBox box() {
        return box;
    }

    public Rotation rotation() {
        return rotation;
    }

    public Mirror mirror() {
        return mirror;
    }

    /** Whether its record is kept in its level. Not once released, nor ever for one placed keeping none. */
    public boolean recorded() {
        return recorded;
    }

    /** A released one can still be read but brings nothing more in. */
    public boolean released() {
        return released;
    }

    /**
     * Lets go of its record ({@link ScenePlacements#release}), and of the objects it kept for later. What it put in
     * stays, and what was read from it (an anchor's place) is as good as before.
     *
     * @return whether it had one kept to let go of
     */
    public boolean release() {
        return recorded && table.release(id);
    }

    /** Object id to the UUID of the entity it became. */
    public Map<UUID, UUID> objects() {
        return Collections.unmodifiableMap(objects);
    }

    /** Empty for an object not placed, or while its entity is not loaded. */
    public Optional<Entity> entity(ServerLevel level, UUID object) {
        UUID entity = objects.get(object);
        return entity == null ? Optional.empty() : Optional.ofNullable(level.getEntity(entity));
    }

    /** The loaded placed objects whose custom name is {@code name}. */
    public List<Entity> named(ServerLevel level, String name) {
        return loaded(level, there -> name.equals(ScenePlacing.nameOf(there)));
    }

    /** The loaded placed objects with the entity tag {@code tag}, as {@code /tag} sets it. */
    public List<Entity> tagged(ServerLevel level, String tag) {
        return loaded(level, there -> there.getTags().contains(tag));
    }

    /** The loaded placed objects that {@code match}, in the order they were placed. */
    public List<Entity> loaded(ServerLevel level, Predicate<Entity> match) {
        List<Entity> found = new ArrayList<>();
        for (UUID entity : objects.values()) {
            Entity there = level.getEntity(entity);
            if (there != null && match.test(there)) {
                found.add(there);
            }
        }
        return found;
    }

    public List<Anchor> anchors() {
        return Collections.unmodifiableList(anchors);
    }

    /** Where the scene's own origin, its numbers' zero, was put: the scene's (0, 0, 0) where the placement put it. */
    private Vec3 sceneOrigin = Vec3.ZERO;

    private float sceneOriginYaw;

    /**
     * Where the scene's own origin (what its editor's numbers measure from) is in the level: what is laid out "at the
     * scene's origin" (a sequence previewed in the scene, doc 69 §32) is laid out here wherever the scene was put.
     */
    public Vec3 sceneOrigin() {
        return sceneOrigin;
    }

    /** The way the scene's own forward (south) faces in the level, turned and mirrored as the placement was. */
    public float sceneOriginYaw() {
        return sceneOriginYaw;
    }

    void setSceneOrigin(Vec3 at, float yaw) {
        sceneOrigin = at;
        sceneOriginYaw = yaw;
        changed();
    }

    /** The first of that name. */
    public Optional<Anchor> anchor(String name) {
        return anchors.stream().filter(anchor -> anchor.name().equals(name)).findFirst();
    }

    /** The anchors tagged {@code tag}, in the scene's order. */
    public List<Anchor> anchorsTagged(String tag) {
        return anchors.stream().filter(anchor -> anchor.tags().contains(tag)).toList();
    }

    /** The objects kept for later and not brought in yet. */
    public List<Kept> later() {
        return later.values().stream().map(Later::kept).toList();
    }

    /**
     * Brings the kept object {@code object} into {@code level} now, where the placement put it, with a new UUID. Once
     * only: from then on it is one of the placed objects. Empty when it is not (or no longer) kept, the record was
     * released, {@code level} is not the one it was put into, or it could not be made or added.
     */
    public Optional<Entity> spawn(ServerLevel level, UUID object) {
        if (released || ScenePlacements.of(level) != table || !later.containsKey(object)) {
            return Optional.empty();
        }
        Later kept = later.remove(object);
        changed();
        Entity made = ScenePlacing.makeKept(level, kept.save());
        if (made == null) {
            return Optional.empty();
        }
        // noted before it is in, as the placement notes each of its own: a mod hearing it join finds what brought it in
        placed(object, made.getUUID());
        if (!ScenePlacing.bringIn(level, made)) {
            unplaced(object, made.getUUID());
            return Optional.empty();
        }
        return Optional.of(made);
    }

    /** {@link #spawn(ServerLevel, UUID)} for each kept object {@code which} picks, in order. */
    public List<Entity> spawn(ServerLevel level, Predicate<Kept> which) {
        List<Entity> made = new ArrayList<>();
        for (Kept kept : later()) {
            if (which.test(kept)) {
                spawn(level, kept.id()).ifPresent(made::add);
            }
        }
        return made;
    }

    void markRecorded() {
        recorded = true;
    }

    void forgotten() {
        recorded = false;
        released = true;
        later.clear();
    }

    private void changed() {
        if (recorded) {
            table.setDirty();
        }
    }

    // noted as each object goes in: a recorded one is in its table before the first does, so a level saved part-way
    // saves the rest next time

    void addAnchor(Anchor anchor) {
        anchors.add(anchor);
        changed();
    }

    void keep(Later kept) {
        later.put(kept.kept().id(), kept);
        changed();
    }

    /** Called before {@code entity} is in the level, so its first tick finds it. */
    void placed(UUID object, UUID entity) {
        objects.put(object, entity);
        if (recorded) {
            table.noteEntity(this, entity);
        }
    }

    /** {@link #placed} undone: the entity did not go in after all. */
    void unplaced(UUID object, UUID entity) {
        objects.remove(object);
        if (recorded) {
            table.forgetEntity(this, entity);
        }
    }

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", id);
        tag.putString("scene", scene.toString());
        tag.put("box", new IntArrayTag(new int[] {box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()
        }));
        tag.putString("rotation", rotation.getSerializedName());
        tag.putString("mirror", mirror.getSerializedName());
        ListTag origin = new ListTag();
        origin.add(DoubleTag.valueOf(sceneOrigin.x));
        origin.add(DoubleTag.valueOf(sceneOrigin.y));
        origin.add(DoubleTag.valueOf(sceneOrigin.z));
        tag.put("origin", origin);
        tag.putFloat("originYaw", sceneOriginYaw);
        ListTag objectList = new ListTag();
        objects.forEach((object, entity) -> {
            CompoundTag pair = new CompoundTag();
            pair.putUUID("object", object);
            pair.putUUID("entity", entity);
            objectList.add(pair);
        });
        tag.put("objects", objectList);
        ListTag anchorList = new ListTag();
        for (Anchor anchor : anchors) {
            CompoundTag one = new CompoundTag();
            one.putUUID("id", anchor.id());
            one.putString("name", anchor.name());
            one.put("tags", writeTags(anchor.tags()));
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(anchor.pos().x));
            pos.add(DoubleTag.valueOf(anchor.pos().y));
            pos.add(DoubleTag.valueOf(anchor.pos().z));
            one.put("pos", pos);
            one.putFloat("yaw", anchor.yaw());
            one.putFloat("pitch", anchor.pitch());
            anchorList.add(one);
        }
        tag.put("anchors", anchorList);
        ListTag laterList = new ListTag();
        later.values().forEach(one -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("object", one.kept().id());
            entry.putString("name", one.kept().name());
            entry.put("tags", writeTags(one.kept().tags()));
            entry.put("save", one.save().copy());
            laterList.add(entry);
        });
        tag.put("later", laterList);
        return tag;
    }

    /** Null for what cannot be read. */
    @Nullable
    static ScenePlacement read(ScenePlacements table, CompoundTag tag) {
        ResourceLocation scene = ResourceLocation.tryParse(tag.getString("scene"));
        int[] box = tag.getIntArray("box");
        if (scene == null || box.length != 6) {
            return null;
        }
        Map<UUID, UUID> objects = new LinkedHashMap<>();
        ListTag objectList = tag.getList("objects", Tag.TAG_COMPOUND);
        for (int i = 0; i < objectList.size(); i++) {
            CompoundTag pair = objectList.getCompound(i);
            if (pair.hasUUID("object") && pair.hasUUID("entity")) {
                objects.put(pair.getUUID("object"), pair.getUUID("entity"));
            }
        }
        List<Anchor> anchors = new ArrayList<>();
        ListTag anchorList = tag.getList("anchors", Tag.TAG_COMPOUND);
        for (int i = 0; i < anchorList.size(); i++) {
            CompoundTag one = anchorList.getCompound(i);
            ListTag pos = one.getList("pos", Tag.TAG_DOUBLE);
            if (!one.hasUUID("id") || pos.size() != 3) {
                continue;
            }
            anchors.add(new Anchor(
                    one.getUUID("id"),
                    one.getString("name"),
                    readTags(one),
                    new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)),
                    one.getFloat("yaw"),
                    one.getFloat("pitch")));
        }
        List<Later> later = new ArrayList<>();
        ListTag laterList = tag.getList("later", Tag.TAG_COMPOUND);
        for (int i = 0; i < laterList.size(); i++) {
            CompoundTag one = laterList.getCompound(i);
            if (one.hasUUID("object")) {
                later.add(new Later(
                        new Kept(one.getUUID("object"), one.getString("name"), readTags(one)),
                        one.getCompound("save")));
            }
        }
        ScenePlacement placement = new ScenePlacement(
                table,
                tag.getInt("id"),
                scene,
                new BoundingBox(box[0], box[1], box[2], box[3], box[4], box[5]),
                byName(Rotation.values(), tag.getString("rotation"), Rotation.NONE),
                byName(Mirror.values(), tag.getString("mirror"), Mirror.NONE),
                objects,
                anchors,
                later);
        ListTag origin = tag.getList("origin", Tag.TAG_DOUBLE);
        if (origin.size() == 3) {
            placement.sceneOrigin = new Vec3(origin.getDouble(0), origin.getDouble(1), origin.getDouble(2));
            placement.sceneOriginYaw = tag.getFloat("originYaw");
        }
        return placement;
    }

    private static ListTag writeTags(List<String> tags) {
        ListTag list = new ListTag();
        tags.forEach(name -> list.add(StringTag.valueOf(name)));
        return list;
    }

    private static List<String> readTags(CompoundTag one) {
        List<String> tags = new ArrayList<>();
        ListTag list = one.getList("tags", Tag.TAG_STRING);
        for (int t = 0; t < list.size(); t++) {
            tags.add(list.getString(t));
        }
        return tags;
    }

    private static <T extends Enum<T> & StringRepresentable> T byName(T[] values, String name, T fallback) {
        for (T value : values) {
            if (value.getSerializedName().equals(name)) {
                return value;
            }
        }
        return fallback;
    }

    @Override
    public String toString() {
        return (id > 0 ? "#" + id : "(no record)") + " " + scene + " at " + box.minX() + " " + box.minY() + " "
                + box.minZ() + " (" + box.getXSpan() + "x" + box.getYSpan() + "x" + box.getZSpan() + ")";
    }
}
