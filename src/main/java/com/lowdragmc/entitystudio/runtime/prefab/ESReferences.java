package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Re-points object references in saved component data, for every component at once (doc 42 §2.6) —
 * the shape of Unreal's instancing graph. A reference is any value equal to a mapped object id, as a
 * uuid string ({@link ESObjectRef}) or a 4-int array ({@link ESComponentRef}).
 */
public final class ESReferences {

    private static final int UUID_STRING_LENGTH = 36;

    private ESReferences() {}

    /** A copy of {@code data} with every reference to a key of {@code oldToNew} replaced; the input is untouched. */
    public static CompoundTag remap(CompoundTag data, Map<UUID, UUID> oldToNew) {
        return (CompoundTag) remapTag(data, oldToNew, Map.of());
    }

    /**
     * As above, also re-pointing {@link ESComponentRef} components: {@code components} maps each object's
     * old id to its components' old → new ids (component ids are only unique per object).
     */
    public static CompoundTag remap(CompoundTag data, Map<UUID, UUID> oldToNew, Map<UUID, Map<UUID, UUID>> components) {
        return (CompoundTag) remapTag(data, oldToNew, components);
    }

    private static Tag remapTag(Tag tag, Map<UUID, UUID> oldToNew, Map<UUID, Map<UUID, UUID>> components) {
        if (tag instanceof CompoundTag compound
                && !components.isEmpty()
                && compound.hasUUID("object")
                && compound.hasUUID("component")) {
            // an ESComponentRef: its component answers to the object it names
            UUID object = compound.getUUID("object");
            UUID component = compound.getUUID("component");
            UUID newComponent = components.getOrDefault(object, Map.of()).get(component);
            CompoundTag out = compound.copy();
            out.putUUID("object", oldToNew.getOrDefault(object, object));
            out.putUUID("component", newComponent != null ? newComponent : component);
            return out;
        }
        if (tag instanceof CompoundTag compound
                && compound.hasUUID("object")
                && !compound.contains("component")
                && compound.contains("type", Tag.TAG_STRING)
                && oldToNew.containsKey(compound.getUUID("object"))) {
            // an old {object, type, index} ESComponentRef derives its component id from the object: convert first
            UUID object = compound.getUUID("object");
            UUID component =
                    ESComponent.legacyId(object, compound.getString("type"), Math.max(0, compound.getInt("index")));
            UUID newComponent = components.getOrDefault(object, Map.of()).get(component);
            CompoundTag out = new CompoundTag();
            out.putUUID("object", oldToNew.get(object));
            out.putUUID("component", newComponent != null ? newComponent : component);
            return out;
        }
        if (tag instanceof CompoundTag compound) {
            CompoundTag out = new CompoundTag();
            for (String key : compound.getAllKeys()) {
                out.put(key, remapTag(compound.get(key), oldToNew, components));
            }
            return out;
        }
        if (tag instanceof ListTag list) {
            ListTag out = new ListTag();
            for (Tag element : list) {
                out.add(remapTag(element, oldToNew, components));
            }
            return out;
        }
        if (tag instanceof StringTag string) {
            UUID replacement = replacement(string.getAsString(), oldToNew);
            return replacement == null ? tag : StringTag.valueOf(replacement.toString());
        }
        if (tag instanceof IntArrayTag ints && ints.size() == 4) {
            UUID replacement = oldToNew.get(UUIDUtil.uuidFromIntArray(ints.getAsIntArray()));
            return replacement == null ? tag.copy() : new IntArrayTag(UUIDUtil.uuidToIntArray(replacement));
        }
        return tag.copy();
    }

    private static UUID replacement(String value, Map<UUID, UUID> oldToNew) {
        if (value.length() != UUID_STRING_LENGTH) {
            return null;
        }
        try {
            return oldToNew.get(UUID.fromString(value));
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    /** Which of {@code ids} {@code tag} refers to, by the same rule as {@link #remap}. */
    public static Set<UUID> mentions(Tag tag, Set<UUID> ids) {
        Set<UUID> found = new LinkedHashSet<>();
        collectMentions(tag, ids, found);
        return found;
    }

    private static void collectMentions(Tag tag, Set<UUID> ids, Set<UUID> into) {
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                collectMentions(compound.get(key), ids, into);
            }
        } else if (tag instanceof ListTag list) {
            for (Tag element : list) {
                collectMentions(element, ids, into);
            }
        } else if (tag instanceof StringTag string && string.getAsString().length() == UUID_STRING_LENGTH) {
            try {
                UUID id = UUID.fromString(string.getAsString());
                if (ids.contains(id)) {
                    into.add(id);
                }
            } catch (IllegalArgumentException notAUuid) {
                // not one
            }
        } else if (tag instanceof IntArrayTag ints && ints.size() == 4) {
            UUID id = UUIDUtil.uuidFromIntArray(ints.getAsIntArray());
            if (ids.contains(id)) {
                into.add(id);
            }
        }
    }
}
