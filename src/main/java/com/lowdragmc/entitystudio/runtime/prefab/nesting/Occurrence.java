package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * <b>One placed occurrence, read against the template it was placed from</b> — which template object
 * a live object came from, and what a component's data would be had nothing been changed. The reading
 * half of what {@link PrefabUtility} does to an occurrence (doc 42 §6.4).
 *
 * <p>Everything is in the occurrence's own ids: a template's data is re-pointed on the way out, the
 * way placing it was, so it compares with — and can be written straight into — the live data.
 */
final class Occurrence {

    final PrefabInstanceHandle handle;
    final ESObject template;
    final ESObject root;
    /** template id → the id it answers to here */
    final Map<UUID, UUID> ids = new HashMap<>();

    private Occurrence(PrefabInstanceHandle handle, ESObject template, ESObject root) {
        this.handle = handle;
        this.template = template;
        this.root = root;
        template.forEachInSubtree(object -> ids.put(object.uuid(), PrefabBaker.xor(handle.instance(), object.uuid())));
    }

    /** The occurrence {@code object} belongs to; null for a tree's own object and for a stand-in, which placed nothing. */
    @Nullable
    static Occurrence of(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : of(link.instance());
    }

    @Nullable
    static Occurrence of(PrefabInstanceHandle handle) {
        ESObject template = handle.template();
        ESObject root = handle.root();
        return template == null || root == null || !handle.isPlaced() ? null : new Occurrence(handle, template, root);
    }

    /** The template object {@code live} was placed from; null for an object this occurrence did not place. */
    @Nullable
    ESObject sourceOf(ESObject live) {
        PrefabLink link = live.prefabLink();
        return link == null || link.instance() != handle ? null : template.findByUuid(link.source());
    }

    /** The live object placed from the template object {@code source}; null when this occurrence left it out. */
    @Nullable
    ESObject liveOf(UUID source) {
        UUID id = ids.get(source);
        return id == null ? null : root.findByUuid(id);
    }

    /** What {@code source} — a component of a template object — says, in this occurrence's ids. */
    CompoundTag pristine(ESComponent source) {
        return ESReferences.remap(source.serialize(), ids);
    }

    /** The component of {@code object} with that id, or null when it has none. */
    @Nullable
    static ESComponent component(ESObject object, UUID id) {
        for (ESComponent component : object.components()) {
            if (component.id().equals(id)) {
                return component;
            }
        }
        return null;
    }

    /** Whether {@code child} hangs directly off one of this occurrence's objects without being one — an added object's top. */
    boolean isAddedTop(ESObject child) {
        ESObject parent = child.parent();
        if (parent == null) {
            return false;
        }
        PrefabLink parentLink = parent.prefabLink();
        PrefabLink link = child.prefabLink();
        return parentLink != null && parentLink.instance() == handle && (link == null || link.instance() != handle);
    }
}
