package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deterministic ids for a tree built in code (doc 42 §2.4; the built-in prefabs, which both sides build on
 * their own): objects from a source key and their name path (each segment with its same-name sibling index),
 * components from their object and index of kind. Building again keeps ids, so overrides survive; a
 * renamed object gets a new id.
 */
public final class ImportedIds {

    private ImportedIds() {
    }

    /** A copy of {@code tree} with import ids for {@code source}; inner references follow. */
    public static ESObject assign(ESObject tree, String source) {
        Map<ESObject, UUID> objects = new IdentityHashMap<>();
        name(tree, "import|" + segment(source), objects);
        Map<UUID, UUID> remap = new HashMap<>();
        Map<UUID, Map<UUID, UUID>> componentRemap = new HashMap<>();
        Map<ESComponent, UUID> components = new IdentityHashMap<>();
        objects.forEach((object, id) -> {
            remap.put(object.uuid(), id);
            Map<UUID, UUID> own = componentRemap.computeIfAbsent(object.uuid(), key -> new HashMap<>());
            Map<String, Integer> seen = new HashMap<>();
            for (ESComponent component : object.components()) {
                int index = seen.merge(component.type(), 1, Integer::sum) - 1;
                UUID componentId = nameUuid(id + "|" + segment(component.type()) + "#" + index);
                components.put(component, componentId);
                own.put(component.id(), componentId);
            }
        });
        ESObject copy = tree.copy(new ESObject.CopyPlan() {
            @Override
            public UUID idOf(ESObject original) {
                return objects.get(original);
            }

            @Override
            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
                return ESReferences.remap(data, remap, componentRemap);
            }

            @Override
            public UUID componentIdOf(ESObject original, ESComponent component) {
                return components.get(component);
            }
        });
        if (copy == null) {
            throw new IllegalStateException("a plain copy leaves nothing out");
        }
        return copy;
    }

    private static void name(ESObject object, String path, Map<ESObject, UUID> into) {
        into.put(object, nameUuid(path));
        Map<String, Integer> seen = new HashMap<>();
        List<ESObject> children = object.childObjects();
        for (ESObject child : children) {
            int index = seen.merge(child.name(), 1, Integer::sum) - 1;
            name(child, path + "/" + segment(child.name()) + "#" + index, into);
        }
    }

    /** Length-prefixed, so a bone named {@code a#0/b} is not {@code b} under {@code a}. */
    private static String segment(String name) {
        return name.length() + ":" + name;
    }

    private static UUID nameUuid(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }
}
