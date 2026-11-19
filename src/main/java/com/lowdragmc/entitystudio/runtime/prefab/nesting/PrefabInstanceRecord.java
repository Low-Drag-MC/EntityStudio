package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A nested occurrence as saved by its containing prefab — Unity's {@code PrefabInstance} + {@code m_Modification}
 * (doc 42 §3). Ids are in the source's id space; modification values are in the container's. Entries that
 * do not apply are kept in place and retried on the next load.
 */
public final class PrefabInstanceRecord {

    /** The key that makes a child entry a record rather than an object. */
    public static final String PREFAB_KEY = "prefab";

    /** A changed value; of the object's own properties when {@code component} is null. */
    public record Modification(UUID target, @Nullable UUID component, NbtPatch.Change change) {}

    public record ComponentKey(UUID target, UUID component) {}

    /**
     * @param after     the source component it follows, or null for first
     * @param component the component envelope {@code {id, type, data}}
     */
    public record AddedComponent(UUID target, @Nullable UUID after, CompoundTag component) {}

    /**
     * @param after  the source child it follows, or null for first
     * @param object the saved object, which may hold nested records
     */
    public record AddedObject(UUID target, @Nullable UUID after, CompoundTag object) {}

    /**
     * What an occurrence changes of its prefab, without saying which prefab or under what id: what a record holds
     * besides, and what a mount keeps of its own (doc 65 §10.19), saved under the same keys.
     */
    public record Changes(
            List<Modification> modified,
            List<UUID> removedObjects,
            List<ComponentKey> removedComponents,
            List<AddedComponent> addedComponents,
            List<AddedObject> addedObjects) {

        public static final Changes NONE = new Changes(List.of(), List.of(), List.of(), List.of(), List.of());

        public Changes {
            modified = List.copyOf(modified);
            removedObjects = List.copyOf(removedObjects);
            removedComponents = List.copyOf(removedComponents);
            addedComponents = List.copyOf(addedComponents);
            addedObjects = List.copyOf(addedObjects);
        }

        public boolean isEmpty() {
            return modified.isEmpty()
                    && removedObjects.isEmpty()
                    && removedComponents.isEmpty()
                    && addedComponents.isEmpty()
                    && addedObjects.isEmpty();
        }

        /** Into {@code tag}, a list per kind; nothing for a kind there is none of. */
        public void write(CompoundTag tag) {
            if (!modified.isEmpty()) {
                ListTag list = new ListTag();
                for (Modification modification : modified) {
                    CompoundTag entry = modification.change().write();
                    entry.putString("target", modification.target().toString());
                    if (modification.component() != null) {
                        entry.putString("component", modification.component().toString());
                    }
                    list.add(entry);
                }
                tag.put("modified", list);
            }
            if (!removedObjects.isEmpty()) {
                ListTag list = new ListTag();
                for (UUID id : removedObjects) {
                    list.add(StringTag.valueOf(id.toString()));
                }
                tag.put("removedObjects", list);
            }
            if (!removedComponents.isEmpty()) {
                ListTag list = new ListTag();
                for (ComponentKey key : removedComponents) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("target", key.target().toString());
                    entry.putString("component", key.component().toString());
                    list.add(entry);
                }
                tag.put("removedComponents", list);
            }
            if (!addedComponents.isEmpty()) {
                ListTag list = new ListTag();
                for (AddedComponent added : addedComponents) {
                    CompoundTag entry = anchored(added.target(), added.after());
                    entry.put("component", added.component().copy());
                    list.add(entry);
                }
                tag.put("addedComponents", list);
            }
            if (!addedObjects.isEmpty()) {
                ListTag list = new ListTag();
                for (AddedObject added : addedObjects) {
                    CompoundTag entry = anchored(added.target(), added.after());
                    entry.put("object", added.object().copy());
                    list.add(entry);
                }
                tag.put("addedObjects", list);
            }
        }

        /** What {@link #write} wrote; a damaged entry is skipped. */
        public static Changes read(CompoundTag tag) {
            List<Modification> modified = new ArrayList<>();
            for (CompoundTag entry : compounds(tag, "modified")) {
                UUID target = uuid(entry.getString("target"));
                NbtPatch.Change change = NbtPatch.Change.read(entry);
                UUID component = uuid(entry.getString("component"));
                // a damaged component id must not turn into a change of the object's own properties
                boolean damaged =
                        component == null && !entry.getString("component").isEmpty();
                if (target != null && change != null && !damaged) {
                    modified.add(new Modification(target, component, change));
                }
            }
            List<UUID> removedObjects = new ArrayList<>();
            ListTag removed = tag.getList("removedObjects", Tag.TAG_STRING);
            for (int i = 0; i < removed.size(); i++) {
                UUID id = uuid(removed.getString(i));
                if (id != null) {
                    removedObjects.add(id);
                }
            }
            List<ComponentKey> removedComponents = new ArrayList<>();
            for (CompoundTag entry : compounds(tag, "removedComponents")) {
                UUID target = uuid(entry.getString("target"));
                UUID component = uuid(entry.getString("component"));
                if (target != null && component != null) {
                    removedComponents.add(new ComponentKey(target, component));
                }
            }
            List<AddedComponent> addedComponents = new ArrayList<>();
            for (CompoundTag entry : compounds(tag, "addedComponents")) {
                UUID target = uuid(entry.getString("target"));
                if (target != null && entry.contains("component", Tag.TAG_COMPOUND)) {
                    addedComponents.add(new AddedComponent(
                            target,
                            uuid(entry.getString("after")),
                            entry.getCompound("component").copy()));
                }
            }
            List<AddedObject> addedObjects = new ArrayList<>();
            for (CompoundTag entry : compounds(tag, "addedObjects")) {
                UUID target = uuid(entry.getString("target"));
                if (target != null && entry.contains("object", Tag.TAG_COMPOUND)) {
                    addedObjects.add(new AddedObject(
                            target,
                            uuid(entry.getString("after")),
                            entry.getCompound("object").copy()));
                }
            }
            Changes read = new Changes(modified, removedObjects, removedComponents, addedComponents, addedObjects);
            return read.isEmpty() ? NONE : read;
        }
    }

    private final ResourceLocation prefab;
    private final UUID instance;
    private final Changes changes;

    public PrefabInstanceRecord(ResourceLocation prefab, UUID instance, Changes changes) {
        this.prefab = prefab;
        this.instance = instance;
        this.changes = changes;
    }

    public PrefabInstanceRecord(
            ResourceLocation prefab,
            UUID instance,
            List<Modification> modified,
            List<UUID> removedObjects,
            List<ComponentKey> removedComponents,
            List<AddedComponent> addedComponents,
            List<AddedObject> addedObjects) {
        this(prefab, instance, new Changes(modified, removedObjects, removedComponents, addedComponents, addedObjects));
    }

    public static PrefabInstanceRecord of(ResourceLocation prefab, UUID instance) {
        return new PrefabInstanceRecord(prefab, instance, Changes.NONE);
    }

    public ResourceLocation prefab() {
        return prefab;
    }

    /** Each source object's id here is {@code instance ^ its own}. */
    public UUID instance() {
        return instance;
    }

    public Changes changes() {
        return changes;
    }

    public List<Modification> modified() {
        return changes.modified();
    }

    public List<UUID> removedObjects() {
        return changes.removedObjects();
    }

    public List<ComponentKey> removedComponents() {
        return changes.removedComponents();
    }

    public List<AddedComponent> addedComponents() {
        return changes.addedComponents();
    }

    public List<AddedObject> addedObjects() {
        return changes.addedObjects();
    }

    public boolean isPristine() {
        return changes.isEmpty();
    }

    // ---- the file ----

    public static boolean isRecord(CompoundTag entry) {
        return entry.contains(PREFAB_KEY, Tag.TAG_STRING);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString(PREFAB_KEY, prefab.toString());
        tag.putString("instance", instance.toString());
        changes.write(tag);
        return tag;
    }

    private static CompoundTag anchored(UUID target, @Nullable UUID after) {
        CompoundTag entry = new CompoundTag();
        entry.putString("target", target.toString());
        if (after != null) {
            entry.putString("after", after.toString());
        }
        return entry;
    }

    /** Null when the prefab or instance id is malformed; a damaged entry inside is skipped. */
    @Nullable
    public static PrefabInstanceRecord read(CompoundTag tag) {
        ResourceLocation prefab = ResourceLocation.tryParse(tag.getString(PREFAB_KEY));
        UUID instance = uuid(tag.getString("instance"));
        if (prefab == null || instance == null) {
            return null;
        }
        return new PrefabInstanceRecord(prefab, instance, Changes.read(tag));
    }

    private static List<CompoundTag> compounds(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        List<CompoundTag> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(list.getCompound(i));
        }
        return out;
    }

    @Nullable
    private static UUID uuid(String value) {
        if (value.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PrefabInstanceRecord record && write().equals(record.write());
    }

    @Override
    public int hashCode() {
        return write().hashCode();
    }

    @Override
    public String toString() {
        return "PrefabInstanceRecord(" + prefab + ", " + instance + ")";
    }
}
