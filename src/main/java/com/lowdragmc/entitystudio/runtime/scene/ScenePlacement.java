package com.lowdragmc.entitystudio.runtime.scene;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
 * One time a scene was put into a level (doc 65 §8.3, §10.20): which scene, the box it filled, turned and mirrored how,
 * and what became of its objects — the entity each is now, by the object's id, its UUID in the scene; its anchors, as
 * points; the objects kept to be brought in later. What plays the scene finds its people and places by it: this arena's
 * boss, whichever of the arenas it is.
 */
public final class ScenePlacement {

    /** An anchor of the scene, where the placement put it. */
    public record Anchor(UUID id, String name, List<String> tags, Vec3 pos, float yaw, float pitch) {}

    private final int id;
    private final ResourceLocation scene;
    private final BoundingBox box;
    private final Rotation rotation;
    private final Mirror mirror;
    private final Map<UUID, UUID> objects;
    private final List<Anchor> anchors;
    private final Map<UUID, CompoundTag> later;

    ScenePlacement(
            int id,
            ResourceLocation scene,
            BoundingBox box,
            Rotation rotation,
            Mirror mirror,
            Map<UUID, UUID> objects,
            List<Anchor> anchors,
            Map<UUID, CompoundTag> later) {
        this.id = id;
        this.scene = scene;
        this.box = box;
        this.rotation = rotation;
        this.mirror = mirror;
        this.objects = new LinkedHashMap<>(objects);
        this.anchors = List.copyOf(anchors);
        this.later = new LinkedHashMap<>(later);
    }

    /**
     * What a level a scene is played in as it is — not turned, its objects' entities those of the scene themselves —
     * notes, as a world it is put into would: its stand-ins left out, its anchors points, the objects for later kept.
     * A simulation's.
     */
    static ScenePlacement asPlayed(
            int id, ResourceLocation scene, BoundingBox bounds, SceneObjects of, HolderLookup.Provider registries) {
        Map<UUID, UUID> objects = new LinkedHashMap<>();
        List<Anchor> anchors = new ArrayList<>();
        Map<UUID, CompoundTag> later = new LinkedHashMap<>();
        of.forEach((object, save) -> {
            if (SceneObjects.isMarked(save, SceneObjects.EDITOR_ONLY)) {
                return;
            }
            if (SceneObjects.isAnchor(save)) {
                anchors.add(SceneObjects.anchorOf(object, save, registries));
            } else if (SceneObjects.isMarked(save, SceneObjects.SPAWN_LATER)) {
                later.put(object, SceneObjects.unmarked(save.copy()));
            } else {
                objects.put(object, object);
            }
        });
        return new ScenePlacement(id, scene, bounds, Rotation.NONE, Mirror.NONE, objects, anchors, later);
    }

    /** Its number in its level, from 1. */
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

    /** The entity each placed object is, by the object's id. */
    public Map<UUID, UUID> objects() {
        return Collections.unmodifiableMap(objects);
    }

    /** The entity the object {@code object} became, while it is loaded. */
    public Optional<Entity> entity(ServerLevel level, UUID object) {
        UUID entity = objects.get(object);
        return entity == null ? Optional.empty() : Optional.ofNullable(level.getEntity(entity));
    }

    /** The placed objects that are loaded now, named {@code name} — their own name, as the Runtime pane shows it. */
    public List<Entity> named(ServerLevel level, String name) {
        List<Entity> found = new ArrayList<>();
        for (UUID entity : objects.values()) {
            Entity there = level.getEntity(entity);
            if (there != null
                    && there.getCustomName() != null
                    && name.equals(there.getCustomName().getString())) {
                found.add(there);
            }
        }
        return found;
    }

    public List<Anchor> anchors() {
        return anchors;
    }

    /** The first anchor named {@code name}. */
    public Optional<Anchor> anchor(String name) {
        return anchors.stream().filter(anchor -> anchor.name().equals(name)).findFirst();
    }

    /** The objects kept to be brought in later ({@link SceneObjects#SPAWN_LATER}), by id. */
    public Set<UUID> later() {
        return Collections.unmodifiableSet(later.keySet());
    }

    /** The save of an object kept for later, placed — taken: it is brought in once. */
    @Nullable
    CompoundTag takeLater(UUID object) {
        return later.remove(object);
    }

    void placed(UUID object, UUID entity) {
        objects.put(object, entity);
    }

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", id);
        tag.putString("scene", scene.toString());
        tag.put("box", new IntArrayTag(new int[] {box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()
        }));
        tag.putString("rotation", rotation.getSerializedName());
        tag.putString("mirror", mirror.getSerializedName());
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
            ListTag tags = new ListTag();
            anchor.tags().forEach(name -> tags.add(StringTag.valueOf(name)));
            one.put("tags", tags);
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
        later.forEach((object, save) -> {
            CompoundTag one = new CompoundTag();
            one.putUUID("object", object);
            one.put("save", save.copy());
            laterList.add(one);
        });
        tag.put("later", laterList);
        return tag;
    }

    /** What {@link #write} wrote; null for what cannot be read. */
    @Nullable
    static ScenePlacement read(CompoundTag tag) {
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
            List<String> tags = new ArrayList<>();
            ListTag tagList = one.getList("tags", Tag.TAG_STRING);
            for (int t = 0; t < tagList.size(); t++) {
                tags.add(tagList.getString(t));
            }
            anchors.add(new Anchor(
                    one.getUUID("id"),
                    one.getString("name"),
                    tags,
                    new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)),
                    one.getFloat("yaw"),
                    one.getFloat("pitch")));
        }
        Map<UUID, CompoundTag> later = new LinkedHashMap<>();
        ListTag laterList = tag.getList("later", Tag.TAG_COMPOUND);
        for (int i = 0; i < laterList.size(); i++) {
            CompoundTag one = laterList.getCompound(i);
            if (one.hasUUID("object")) {
                later.put(one.getUUID("object"), one.getCompound("save"));
            }
        }
        return new ScenePlacement(
                tag.getInt("id"),
                scene,
                new BoundingBox(box[0], box[1], box[2], box[3], box[4], box[5]),
                byName(Rotation.values(), tag.getString("rotation"), Rotation.NONE),
                byName(Mirror.values(), tag.getString("mirror"), Mirror.NONE),
                objects,
                anchors,
                later);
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
        return "#" + id + " " + scene + " at " + box.minX() + " " + box.minY() + " " + box.minZ() + " ("
                + box.getXSpan() + "x" + box.getYSpan() + "x" + box.getZSpan() + ")";
    }
}
