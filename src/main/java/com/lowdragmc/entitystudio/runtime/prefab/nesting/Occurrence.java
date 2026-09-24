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
 * A placed occurrence read against its template. Template data is re-pointed into the occurrence's ids,
 * so it compares directly with live data.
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

    /** Null for a tree's own object and for a stand-in (placed nothing). */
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

    /** The template object {@code live} was placed from; null when this occurrence did not place it. */
    @Nullable
    ESObject sourceOf(ESObject live) {
        PrefabLink link = live.prefabLink();
        return link == null || link.instance() != handle ? null : template.findByUuid(link.source());
    }

    /** The live object placed from template object {@code source}; null when left out. */
    @Nullable
    ESObject liveOf(UUID source) {
        UUID id = ids.get(source);
        return id == null ? null : root.findByUuid(id);
    }

    /** A template component's data in this occurrence's ids. */
    CompoundTag pristine(ESComponent source) {
        return ESReferences.remap(source.serialize(), ids);
    }

    @Nullable
    static ESComponent component(ESObject object, UUID id) {
        for (ESComponent component : object.components()) {
            if (component.id().equals(id)) {
                return component;
            }
        }
        return null;
    }

    /** Whether {@code child} is the top of an object added under this occurrence. */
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
