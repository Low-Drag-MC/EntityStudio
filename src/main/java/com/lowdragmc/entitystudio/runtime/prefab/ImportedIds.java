package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>The ids an import gives what it builds</b> — worked out from where each thing is, not rolled
 * at random (doc 42 §2.4).
 *
 * <p>An object's id comes from the source it was imported from and its <b>name path</b>: every name
 * from the top down, each with how many siblings of that name came before it. A component's comes
 * from its object's id and its place among the components of its kind there. So importing a model
 * again gives every object the id it had — which is what lets a variant of the model's prefab, whose
 * overrides name objects by id, keep them when the model is re-imported with a bone added. Renaming
 * a bone gives it a new id, and an override of it waits unused for the old name to come back: the
 * same thing Unity does, for the same reason.
 */
public final class ImportedIds {

    private ImportedIds() {
    }

    /**
     * A copy of {@code tree} answering to the ids an import of {@code source} gives it; references
     * inside it follow.
     *
     * @param source what the tree was imported from, as the import names it — a source model's id
     */
    public static ESObject assign(ESObject tree, String source) {
        Map<ESObject, UUID> objects = new IdentityHashMap<>();
        name(tree, "import|" + segment(source), objects);
        Map<UUID, UUID> remap = new HashMap<>();
        // per object, as a reference to a component names it: a component id is only unique on its object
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

    /**
     * A name as one step of a path, told apart from any other path whatever it holds: a bone called
     * {@code a#0/b} is not {@code b} under {@code a}.
     */
    private static String segment(String name) {
        return name.length() + ":" + name;
    }

    private static UUID nameUuid(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));
    }
}
