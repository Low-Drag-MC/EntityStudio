package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>Re-points every object reference in a piece of saved component data</b> — for the two operations
 * that give a tree's objects new ids: an author duplicating something, and a nested prefab being
 * placed inside another (doc 42 §2.6).
 *
 * <h2>Why on the saved data, and for every component at once</h2>
 *
 * <p>It used to be a method each component had to override, and remember to: a skinned mesh rewrote
 * its bones, a script its variables — and the Animation Blueprint, which holds the same kind of
 * variables, never did, so an object reference an author set on one pointed at nothing on every
 * entity in the world. A rule that has to be remembered per class is a rule some class forgets.
 *
 * <p>Working on the saved form instead reaches everything a component persists — annotated fields,
 * lists of them, and the hand-written maps under {@code _additional} — without the component doing
 * anything. It is the shape of Unreal's instancing graph, which re-points every object pointer that
 * names a subobject of the template, whoever holds it.
 *
 * <h2>What counts as a reference</h2>
 *
 * <p>A value that <b>is</b> the id of an object in the map: the string form ({@link ESObjectRef}
 * writes a bare uuid string) or the four-int form ({@code putUUID}, which {@link ESComponentRef} uses).
 * Nothing else is touched. That is an exact identity match on a 122-bit random value, not a guess —
 * a value that is not a reference cannot equal an object's uuid unless it was copied from it, which
 * is to say unless it is one.
 */
public final class ESReferences {

    /** The length of {@code UUID.toString()}; anything else is not the string form of one. */
    private static final int UUID_STRING_LENGTH = 36;

    private ESReferences() {
    }

    /**
     * A copy of {@code data} with every reference to a key of {@code oldToNew} replaced by its value.
     * The input is not modified — it is usually a template's, and a template is never written to.
     */
    public static CompoundTag remap(CompoundTag data, Map<UUID, UUID> oldToNew) {
        return (CompoundTag) remapTag(data, oldToNew, Map.of());
    }

    /**
     * As {@link #remap(CompoundTag, Map)}, with components given new ids too — {@code components} is,
     * per object's <b>old</b> id, each of its components' old id → new id.
     *
     * <p>Per object, because a component id is only unique on its object: a copy keeps its
     * components' ids ({@link ESObject#copyWithNewIds}), so two objects of one tree can each hold a
     * component with the same id, and a reference to one of them is told apart by the object it
     * names. So the component half of an {@link ESComponentRef} — {@code {object, component}} — is
     * re-pointed by the object it names, then the object half as any other reference.
     */
    public static CompoundTag remap(CompoundTag data, Map<UUID, UUID> oldToNew,
                                    Map<UUID, Map<UUID, UUID>> components) {
        return (CompoundTag) remapTag(data, oldToNew, components);
    }

    private static Tag remapTag(Tag tag, Map<UUID, UUID> oldToNew, Map<UUID, Map<UUID, UUID>> components) {
        if (tag instanceof CompoundTag compound && !components.isEmpty()
                && compound.hasUUID("object") && compound.hasUUID("component")) {
            // an ESComponentRef: its component answers to the object it names
            UUID object = compound.getUUID("object");
            UUID component = compound.getUUID("component");
            UUID newComponent = components.getOrDefault(object, Map.of()).get(component);
            CompoundTag out = compound.copy();
            out.putUUID("object", oldToNew.getOrDefault(object, object));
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

    /**
     * Which of {@code ids} {@code tag} refers to, by the same rule {@link #remap} re-points by —
     * what an Apply asks before it writes a value into another prefab, which has none of the objects
     * that are not its own.
     */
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
