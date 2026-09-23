package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>What one occurrence of a nested prefab changes, as of the moment it was asked</b> — what the
 * Hierarchy draws bold, what the Inspector marks, what the Overrides list lists (doc 42 §6.1–§6.3).
 *
 * <p>A snapshot, because working it out means comparing the whole occurrence with its template, and
 * a panel asking per row per frame would do that hundreds of times a second. Take one, ask it
 * everything, take another when the tree may have changed.
 *
 * <p>An override is a value that differs from the source, found by comparing — not a flag an edit
 * sets ({@link PrefabWriter}). So a value changed and changed back is no override, and there is no
 * edit that can forget to report itself.
 */
public final class PrefabOverrides {

    private final PrefabInstanceHandle handle;
    private final PrefabInstanceRecord record;
    /** source id → the modifications of that object and of its components */
    private final Map<UUID, List<PrefabInstanceRecord.Modification>> byTarget = new HashMap<>();

    private PrefabOverrides(PrefabInstanceHandle handle) {
        this.handle = handle;
        this.record = PrefabWriter.recordOf(handle);
        for (PrefabInstanceRecord.Modification modification : record.modified()) {
            byTarget.computeIfAbsent(modification.target(), key -> new ArrayList<>()).add(modification);
        }
    }

    /** The overrides of the occurrence {@code object} belongs to, or null when it belongs to none. */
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

    /** The whole of it, as the occurrence would be saved — the unused entries included. */
    public PrefabInstanceRecord record() {
        return record;
    }

    /**
     * Whether {@code modification} is one of the top's default overrides — Unity's
     * {@code IsDefaultOverride}: its name, position and rotation. Every occurrence has its own (that
     * is what placing one somewhere means), so Revert All and Apply All leave them alone and the
     * Overrides list does not count them (doc 42 §5.3).
     */
    public boolean isDefaultOverride(PrefabInstanceRecord.Modification modification) {
        ESObject template = handle.template();
        List<String> path = modification.change().path();
        return template != null && modification.component() == null
                && modification.target().equals(template.uuid())
                && !path.isEmpty() && PrefabUtility.DEFAULT_OVERRIDE_KEYS.contains(path.getFirst());
    }

    /** Whether {@code modification} is waiting for something the source no longer has (doc 42 §5.4). */
    public boolean isUnused(PrefabInstanceRecord.Modification modification) {
        return handle.unusedModified().contains(modification);
    }

    /** Whether the occurrence changes anything at all — Unity's {@code HasPrefabInstanceAnyOverrides}. */
    public boolean hasAnyOverrides(boolean includeDefaultOverrides) {
        for (PrefabInstanceRecord.Modification modification : record.modified()) {
            if (includeDefaultOverrides || !isDefaultOverride(modification)) {
                return true;
            }
        }
        return !record.removedObjects().isEmpty() || !record.removedComponents().isEmpty()
                || !record.addedComponents().isEmpty() || !record.addedObjects().isEmpty();
    }

    /**
     * Whether {@code object} differs from its source: its own properties, its components' data, a
     * component added to it or taken off it. What the Hierarchy draws bold.
     */
    public boolean isOverridden(ESObject object, boolean includeDefaultOverrides) {
        UUID source = sourceId(object);
        if (source == null) {
            return false;
        }
        for (PrefabInstanceRecord.Modification modification : byTarget.getOrDefault(source, List.of())) {
            if (!isUnused(modification) && (includeDefaultOverrides || !isDefaultOverride(modification))) {
                return true;
            }
        }
        for (PrefabInstanceRecord.ComponentKey removed : record.removedComponents()) {
            if (removed.target().equals(source)) {
                return true;
            }
        }
        for (PrefabInstanceRecord.AddedComponent added : record.addedComponents()) {
            if (added.target().equals(source)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The modifications of {@code component}'s data — or, for null, of {@code object}'s own
     * properties. Their paths are what an Inspector row is matched against.
     */
    public List<PrefabInstanceRecord.Modification> modificationsOf(ESObject object, @Nullable ESComponent component) {
        UUID source = sourceId(object);
        if (source == null) {
            return List.of();
        }
        List<PrefabInstanceRecord.Modification> out = new ArrayList<>();
        for (PrefabInstanceRecord.Modification modification : byTarget.getOrDefault(source, List.of())) {
            UUID of = modification.component();
            if (isUnused(modification)) {
                continue;
            }
            if (component == null ? of == null : component.id().equals(of)) {
                out.add(modification);
            }
        }
        return out;
    }

    /** Whether anything under {@code key} — a row's top-level key — is changed there. */
    public boolean isOverridden(ESObject object, @Nullable ESComponent component, String key) {
        return isOverridden(object, component, List.of(key));
    }

    /**
     * Whether anything at or under {@code path} of {@code component}'s data — or, for null, of
     * {@code object}'s own properties — is changed there. An empty path is anything at all. What an
     * Inspector row is marked by: the path is the row's.
     */
    public boolean isOverridden(ESObject object, @Nullable ESComponent component, List<String> path) {
        for (PrefabInstanceRecord.Modification modification : modificationsOf(object, component)) {
            List<String> at = modification.change().path();
            // a list's size is a change of the list it is the size of
            List<String> of = !at.isEmpty() && NbtPatch.SIZE.equals(at.getLast()) ? at.subList(0, at.size() - 1) : at;
            if (of.size() >= path.size() ? of.subList(0, path.size()).equals(path) : path.subList(0, of.size()).equals(of)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code object}'s source's component with that id — for naming one the occurrence took off.
     * The source's own: look, never change.
     */
    @Nullable
    public ESComponent sourceComponent(ESObject object, UUID id) {
        UUID source = sourceId(object);
        ESObject template = handle.template();
        ESObject sourceObject = source == null || template == null ? null : template.findByUuid(source);
        return sourceObject == null ? null : Occurrence.component(sourceObject, id);
    }

    /** Whether {@code component} is one the occurrence added — Unity's {@code IsAddedComponentOverride}. */
    public boolean isAdded(ESComponent component) {
        ESObject owner = component.owner();
        UUID source = owner == null ? null : sourceId(owner);
        if (source == null) {
            return false;
        }
        ESObject template = handle.template();
        ESObject sourceObject = template == null ? null : template.findByUuid(source);
        return sourceObject != null && Occurrence.component(sourceObject, component.id()) == null;
    }

    /** Whether {@code object} is the top of something the occurrence added — Unity's {@code IsAddedGameObjectOverride}. */
    public boolean isAdded(ESObject object) {
        Occurrence occurrence = Occurrence.of(handle);
        return occurrence != null && occurrence.isAddedTop(object);
    }

    /** The ids of the components {@code object}'s source has and it does not. */
    public List<UUID> removedComponents(ESObject object) {
        UUID source = sourceId(object);
        if (source == null) {
            return List.of();
        }
        List<UUID> out = new ArrayList<>();
        for (PrefabInstanceRecord.ComponentKey removed : record.removedComponents()) {
            if (removed.target().equals(source) && !handle.unusedRemovedComponents().contains(removed)) {
                out.add(removed.component());
            }
        }
        return out;
    }

    /** The source ids of the objects the occurrence left out — each the top of what went. */
    public List<UUID> removedObjects() {
        List<UUID> out = new ArrayList<>();
        for (UUID removed : record.removedObjects()) {
            if (!handle.unusedRemovedObjects().contains(removed)) {
                out.add(removed);
            }
        }
        return out;
    }

    /** The added objects' tops, in the tree. */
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

    /** Whether anything the record says could not be applied this time. */
    public boolean hasUnused() {
        return handle.hasUnused();
    }

    /** The object of the occurrence placed from the source's object {@code source}; null when it was left out. */
    @Nullable
    public ESObject liveObject(UUID source) {
        Occurrence occurrence = Occurrence.of(handle);
        return occurrence == null ? null : occurrence.liveOf(source);
    }

    /** The source's own object {@code source} — for naming one the occurrence left out. Look, never change. */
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
