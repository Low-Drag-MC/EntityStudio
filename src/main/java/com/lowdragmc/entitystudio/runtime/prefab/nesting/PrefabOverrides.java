package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A snapshot of what one occurrence overrides, computed by diffing it against its template (doc 42 §6).
 * Computing it is expensive: take one, query it, take another after the tree may have changed.
 */
public final class PrefabOverrides {

    private final PrefabInstanceHandle handle;
    private final PrefabInstanceRecord record;
    /** source id → used modifications of that object and its components */
    private final Map<UUID, List<PrefabInstanceRecord.Modification>> byTarget = new HashMap<>();
    /** modifications whose path ends in a list's size (not a compound key named "size") */
    private final Set<PrefabInstanceRecord.Modification> listSizes = new HashSet<>();

    private PrefabOverrides(PrefabInstanceHandle handle) {
        this.handle = handle;
        this.record = PrefabWriter.recordOf(handle);
        Occurrence occurrence = Occurrence.of(handle);
        for (PrefabInstanceRecord.Modification modification : record.modified()) {
            if (handle.isUnused(modification)) {
                continue;
            }
            byTarget.computeIfAbsent(modification.target(), key -> new ArrayList<>())
                    .add(modification);
            if (occurrence != null
                    && NbtPatch.SIZE.equals(modification.change().path().getLast())) {
                ESObject live = occurrence.liveOf(modification.target());
                ESComponent component = live == null || modification.component() == null
                        ? null
                        : live.componentById(modification.component());
                CompoundTag data = live == null
                        ? null
                        : component != null
                                ? component.serialize()
                                : modification.component() == null ? live.ownProperties() : null;
                if (data != null
                        && NbtPatch.isListSize(data, modification.change().path())) {
                    listSizes.add(modification);
                }
            }
        }
    }

    /** Null when {@code object} belongs to no occurrence. */
    @Nullable
    public static PrefabOverrides of(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : new PrefabOverrides(link.instance());
    }

    public static PrefabOverrides of(PrefabInstanceHandle handle) {
        return new PrefabOverrides(handle);
    }

    public PrefabInstanceHandle handle() {
        return handle;
    }

    /** The record as it would be saved, unused entries included. */
    public PrefabInstanceRecord record() {
        return record;
    }

    /** Unity's {@code IsDefaultOverride}: the top's name, position or rotation. */
    public boolean isDefaultOverride(PrefabInstanceRecord.Modification modification) {
        ESObject template = handle.template();
        List<String> path = modification.change().path();
        return template != null
                && modification.component() == null
                && modification.target().equals(template.uuid())
                && !path.isEmpty()
                && PrefabUtility.DEFAULT_OVERRIDE_KEYS.contains(path.getFirst());
    }

    public boolean isUnused(PrefabInstanceRecord.Modification modification) {
        return handle.isUnused(modification);
    }

    /** Unity's {@code HasPrefabInstanceAnyOverrides}; unused overrides do not count. */
    public boolean hasAnyOverrides(boolean includeDefaultOverrides) {
        for (List<PrefabInstanceRecord.Modification> modifications : byTarget.values()) {
            for (PrefabInstanceRecord.Modification modification : modifications) {
                if (includeDefaultOverrides || !isDefaultOverride(modification)) {
                    return true;
                }
            }
        }
        return !removedObjects().isEmpty()
                || record.removedComponents().stream().anyMatch(key -> !handle.isUnused(key))
                || record.addedComponents().stream().anyMatch(added -> !handle.isUnused(added))
                || record.addedObjects().stream().anyMatch(added -> !handle.isUnused(added));
    }

    /** Whether {@code object}'s properties, components' data or component set differ from its source. */
    public boolean isOverridden(ESObject object, boolean includeDefaultOverrides) {
        UUID source = sourceId(object);
        if (source == null) {
            return false;
        }
        for (PrefabInstanceRecord.Modification modification : byTarget.getOrDefault(source, List.of())) {
            if (includeDefaultOverrides || !isDefaultOverride(modification)) {
                return true;
            }
        }
        for (PrefabInstanceRecord.ComponentKey removed : record.removedComponents()) {
            if (removed.target().equals(source) && !handle.isUnused(removed)) {
                return true;
            }
        }
        for (PrefabInstanceRecord.AddedComponent added : record.addedComponents()) {
            if (added.target().equals(source) && !handle.isUnused(added)) {
                return true;
            }
        }
        return false;
    }

    /** Used modifications of {@code component}'s data, or of the object's own properties when null. */
    public List<PrefabInstanceRecord.Modification> modificationsOf(ESObject object, @Nullable ESComponent component) {
        UUID source = sourceId(object);
        if (source == null) {
            return List.of();
        }
        List<PrefabInstanceRecord.Modification> out = new ArrayList<>();
        for (PrefabInstanceRecord.Modification modification : byTarget.getOrDefault(source, List.of())) {
            UUID of = modification.component();
            if (component == null ? of == null : component.id().equals(of)) {
                out.add(modification);
            }
        }
        return out;
    }

    public boolean isOverridden(ESObject object, @Nullable ESComponent component, String key) {
        return isOverridden(object, component, List.of(key));
    }

    /** Whether anything at, under or above {@code path} changed; an empty path matches anything. */
    public boolean isOverridden(ESObject object, @Nullable ESComponent component, List<String> path) {
        for (PrefabInstanceRecord.Modification modification : modificationsOf(object, component)) {
            List<String> at = modification.change().path();
            // a list's size change belongs to the list
            List<String> of = listSizes.contains(modification) ? at.subList(0, at.size() - 1) : at;
            if (of.size() >= path.size()
                    ? of.subList(0, path.size()).equals(path)
                    : path.subList(0, of.size()).equals(of)) {
                return true;
            }
        }
        return false;
    }

    /** The source's component with that id (read-only: it belongs to the template). */
    @Nullable
    public ESComponent sourceComponent(ESObject object, UUID id) {
        UUID source = sourceId(object);
        ESObject template = handle.template();
        ESObject sourceObject = source == null || template == null ? null : template.findByUuid(source);
        return sourceObject == null ? null : sourceObject.componentById(id);
    }

    /** Unity's {@code IsAddedComponentOverride}. */
    public boolean isAdded(ESComponent component) {
        ESObject owner = component.owner();
        UUID source = owner == null ? null : sourceId(owner);
        if (source == null) {
            return false;
        }
        ESObject template = handle.template();
        ESObject sourceObject = template == null ? null : template.findByUuid(source);
        return sourceObject != null && sourceObject.componentById(component.id()) == null;
    }

    /** Unity's {@code IsAddedGameObjectOverride}. */
    public boolean isAdded(ESObject object) {
        Occurrence occurrence = Occurrence.of(handle);
        return occurrence != null && occurrence.isAddedTop(object);
    }

    public List<UUID> removedComponents(ESObject object) {
        UUID source = sourceId(object);
        if (source == null) {
            return List.of();
        }
        List<UUID> out = new ArrayList<>();
        for (PrefabInstanceRecord.ComponentKey removed : record.removedComponents()) {
            if (removed.target().equals(source) && !handle.isUnused(removed)) {
                out.add(removed.component());
            }
        }
        return out;
    }

    /** Source ids of the removed subtrees' tops. */
    public List<UUID> removedObjects() {
        List<UUID> out = new ArrayList<>();
        for (UUID removed : record.removedObjects()) {
            if (!handle.isUnusedRemovedObject(removed)) {
                out.add(removed);
            }
        }
        return out;
    }

    public List<ESObject> addedObjects() {
        Occurrence occurrence = Occurrence.of(handle);
        if (occurrence == null) {
            return List.of();
        }
        List<ESObject> out = new ArrayList<>();
        occurrence.root.forEachInSubtree(object -> {
            if (occurrence.isAddedTop(object)) {
                out.add(object);
            }
        });
        return out;
    }

    public boolean hasUnused() {
        return handle.hasUnused();
    }

    /** The live object placed from source object {@code source}; null when left out. */
    @Nullable
    public ESObject liveObject(UUID source) {
        Occurrence occurrence = Occurrence.of(handle);
        return occurrence == null ? null : occurrence.liveOf(source);
    }

    /** The template's object (read-only). */
    @Nullable
    public ESObject sourceObject(UUID source) {
        ESObject template = handle.template();
        return template == null ? null : template.findByUuid(source);
    }

    @Nullable
    private UUID sourceId(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null || link.instance() != handle ? null : link.source();
    }
}
