package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>A nested prefab, as the prefab that contains it saves it</b>: which prefab, which occurrence of
 * it, and how this occurrence differs from it (doc 42 §3). Unity's {@code PrefabInstance} with its
 * {@code m_Modification}; the file holds this where it would otherwise hold a whole subtree.
 *
 * <p>Every id in here is in the <b>source's</b> id space — the id the object or component has inside
 * the nested prefab — except the values of {@link #modified}, which are what the containing prefab
 * sees and so are in its own space. That split is Unity's too, and it is what lets a modification
 * name an object inside a prefab nested inside the nested one: that object's id in the source is
 * already the derived one (doc 42 §2.3).
 *
 * <p>There is no separate list of overrides that no longer apply. An entry whose target the source
 * no longer has is an ordinary entry that did not apply this time; it is written back exactly where
 * it was and tried again on the next load, so it comes back to life if its target does. Unity keeps
 * such overrides in {@code m_Modifications} too.
 */
public final class PrefabInstanceRecord {

    /** The key that makes a child entry a record rather than an object. */
    public static final String PREFAB_KEY = "prefab";

    /** One changed value: of an object's own properties when {@code component} is null. */
    public record Modification(UUID target, @Nullable UUID component, NbtPatch.Change change) {
    }

    /** A component of the source, by the object it is on and its own id. */
    public record ComponentKey(UUID target, UUID component) {
    }

    /**
     * A component the containing prefab put on one of the source's objects.
     *
     * @param after     the source component it sits after, or null for first
     * @param component the component's envelope, exactly as an object saves one: {@code {id, type, data}}
     */
    public record AddedComponent(UUID target, @Nullable UUID after, CompoundTag component) {
    }

    /**
     * An object the containing prefab put under one of the source's objects.
     *
     * @param after  the source child it sits after, or null for first
     * @param object the whole object, saved as the containing prefab saves any of its own — so it may
     *               carry nested prefabs of its own
     */
    public record AddedObject(UUID target, @Nullable UUID after, CompoundTag object) {
    }

    private final ResourceLocation prefab;
    private final UUID instance;
    private final List<Modification> modified;
    private final List<UUID> removedObjects;
    private final List<ComponentKey> removedComponents;
    private final List<AddedComponent> addedComponents;
    private final List<AddedObject> addedObjects;

    public PrefabInstanceRecord(ResourceLocation prefab, UUID instance, List<Modification> modified,
                                List<UUID> removedObjects, List<ComponentKey> removedComponents,
                                List<AddedComponent> addedComponents, List<AddedObject> addedObjects) {
        this.prefab = prefab;
        this.instance = instance;
        this.modified = List.copyOf(modified);
        this.removedObjects = List.copyOf(removedObjects);
        this.removedComponents = List.copyOf(removedComponents);
        this.addedComponents = List.copyOf(addedComponents);
        this.addedObjects = List.copyOf(addedObjects);
    }

    /** A fresh occurrence of {@code prefab}, differing from it in nothing. */
    public static PrefabInstanceRecord of(ResourceLocation prefab, UUID instance) {
        return new PrefabInstanceRecord(prefab, instance, List.of(), List.of(), List.of(), List.of(), List.of());
    }

    public ResourceLocation prefab() {
        return prefab;
    }

    /** This occurrence's identity: every source object's id here is {@code instance ^ its own}. */
    public UUID instance() {
        return instance;
    }

    public List<Modification> modified() {
        return modified;
    }

    public List<UUID> removedObjects() {
        return removedObjects;
    }

    public List<ComponentKey> removedComponents() {
        return removedComponents;
    }

    public List<AddedComponent> addedComponents() {
        return addedComponents;
    }

    public List<AddedObject> addedObjects() {
        return addedObjects;
    }

    /** Whether this occurrence differs from its source in anything at all. */
    public boolean isPristine() {
        return modified.isEmpty() && removedObjects.isEmpty() && removedComponents.isEmpty()
                && addedComponents.isEmpty() && addedObjects.isEmpty();
    }

    // ---- the file ----

    /** Whether a child entry of a saved object is a record rather than an object. */
    public static boolean isRecord(CompoundTag entry) {
        return entry.contains(PREFAB_KEY, Tag.TAG_STRING);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString(PREFAB_KEY, prefab.toString());
        tag.putString("instance", instance.toString());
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

    /**
     * The record a saved entry describes, or null when it is not one — a missing or malformed prefab
     * id or instance id. A single damaged entry inside an otherwise good record is skipped, the way a
     * damaged reference reads as unset: one bad line must not take the whole nested prefab with it.
     */
    @Nullable
    public static PrefabInstanceRecord read(CompoundTag tag) {
        ResourceLocation prefab = ResourceLocation.tryParse(tag.getString(PREFAB_KEY));
        UUID instance = uuid(tag.getString("instance"));
        if (prefab == null || instance == null) {
            return null;
        }
        List<Modification> modified = new ArrayList<>();
        for (CompoundTag entry : compounds(tag, "modified")) {
            UUID target = uuid(entry.getString("target"));
            NbtPatch.Change change = NbtPatch.Change.read(entry);
            if (target != null && change != null) {
                modified.add(new Modification(target, uuid(entry.getString("component")), change));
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
                addedComponents.add(new AddedComponent(target, uuid(entry.getString("after")),
                        entry.getCompound("component").copy()));
            }
        }
        List<AddedObject> addedObjects = new ArrayList<>();
        for (CompoundTag entry : compounds(tag, "addedObjects")) {
            UUID target = uuid(entry.getString("target"));
            if (target != null && entry.contains("object", Tag.TAG_COMPOUND)) {
                addedObjects.add(new AddedObject(target, uuid(entry.getString("after")),
                        entry.getCompound("object").copy()));
            }
        }
        return new PrefabInstanceRecord(prefab, instance, modified, removedObjects, removedComponents,
                addedComponents, addedObjects);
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
