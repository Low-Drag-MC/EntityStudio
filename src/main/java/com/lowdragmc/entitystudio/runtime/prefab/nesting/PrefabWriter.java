package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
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
 * Saves a tree, writing each nested occurrence as a record — the inverse of {@link PrefabBaker} (doc 42 §5).
 * Overrides are computed, not recorded: the occurrence is diffed against the template it was
 * <b>placed from</b> (not the library's current one), so any kind of edit is caught and a newer source
 * is not misread as removals. Unused overrides are written back as they were read.
 */
public final class PrefabWriter {

    /** A variant's root is written as a record. */
    public CompoundTag write(ESObject root) {
        return writeEntry(root);
    }

    @Nullable
    private ESObject detachedFrom;

    /**
     * As {@link #write}, for copying {@code object} out of its tree ({@link PrefabUtility#duplicate}):
     * objects of an occurrence whose top is outside it are written as plain objects, silently.
     */
    public CompoundTag writeDetached(ESObject object) {
        detachedFrom = object;
        try {
            return writeEntry(object);
        } finally {
            detachedFrom = null;
        }
    }

    private CompoundTag writeEntry(ESObject object) {
        PrefabLink link = object.prefabLink();
        if (link != null && link.isRootOf(object)) {
            return writeRecord(link.instance());
        }
        return object.serialize(this::writeChild);
    }

    @Nullable
    private CompoundTag writeChild(ESObject child) {
        PrefabLink link = child.prefabLink();
        if (link != null && !link.isRootOf(child)) {
            ESObject top = link.instance().root();
            boolean recorded = top != null
                    && child.isDescendantOf(top)
                    && (detachedFrom == null || top == detachedFrom || top.isDescendantOf(detachedFrom));
            if (recorded) {
                // moved within its own occurrence: its record still has it, and puts it back where its source has it
                EntityStudio.LOGGER.warn(
                        "[es] '{}' of {} was moved within it; it is saved where its prefab puts it",
                        child.name(),
                        link.instance().prefab());
                return null;
            }
            boolean copying = detachedFrom != null && (top == null || !top.isDescendantOf(detachedFrom));
            if (!copying) {
                // moved out of its occurrence against the editor's rules: save it as a plain object rather than lose it
                EntityStudio.LOGGER.warn(
                        "[es] '{}' came from {} but was moved out of it; it is saved as " + "an object of its own",
                        child.name(),
                        link.instance().prefab());
            }
            return child.serialize(this::writeChild);
        }
        return writeEntry(child);
    }

    private CompoundTag writeRecord(PrefabInstanceHandle handle) {
        CompoundTag unreadable = handle.unreadable();
        if (unreadable != null) {
            return unreadable;
        }
        return recordOf(handle).write();
    }

    /** The record the occurrence would be saved as now; for a stand-in, the record it was read from. */
    public static PrefabInstanceRecord recordOf(PrefabInstanceHandle handle) {
        ESObject template = handle.template();
        if (template == null || !handle.isPlaced()) {
            PrefabInstanceRecord loaded = handle.loaded();
            return loaded != null ? loaded : PrefabInstanceRecord.of(handle.prefab(), handle.instance());
        }
        return new PrefabWriter().new Difference(handle, template).record();
    }

    private final class Difference {

        private final PrefabInstanceHandle handle;
        private final ESObject template;
        /** template id → id in this occurrence */
        private final Map<UUID, UUID> ids = new HashMap<>();
        /** source id → live object */
        private final Map<UUID, ESObject> live = new HashMap<>();

        private final List<PrefabInstanceRecord.Modification> modified = new ArrayList<>();
        private final List<UUID> removedObjects = new ArrayList<>();
        private final List<PrefabInstanceRecord.ComponentKey> removedComponents = new ArrayList<>();
        private final List<PrefabInstanceRecord.AddedComponent> addedComponents = new ArrayList<>();
        private final List<PrefabInstanceRecord.AddedObject> addedObjects = new ArrayList<>();

        Difference(PrefabInstanceHandle handle, ESObject template) {
            this.handle = handle;
            this.template = template;
        }

        PrefabInstanceRecord record() {
            template.forEachInSubtree(
                    object -> ids.put(object.uuid(), PrefabBaker.xor(handle.instance(), object.uuid())));
            ESObject root = handle.root();
            if (root != null) {
                // the whole subtree: a moved object is still the occurrence's
                root.forEachInSubtree(object -> {
                    PrefabLink link = object.prefabLink();
                    if (link != null && link.instance() == handle) {
                        live.put(link.source(), object);
                    }
                });
            }
            compare(template, null);

            modified.addAll(handle.unusedModified());
            removedObjects.addAll(handle.unusedRemovedObjects());
            removedComponents.addAll(handle.unusedRemovedComponents());
            addedComponents.addAll(handle.unusedAddedComponents());
            addedObjects.addAll(handle.unusedAddedObjects());
            return new PrefabInstanceRecord(
                    handle.prefab(),
                    handle.instance(),
                    modified,
                    removedObjects,
                    removedComponents,
                    addedComponents,
                    addedObjects);
        }

        private void compare(ESObject source, @Nullable ESObject sourceParent) {
            ESObject object = live.get(source.uuid());
            if (object == null) {
                removedObjects.add(source.uuid()); // its subtree goes with it
                return;
            }
            if (sourceParent != null && !cameFrom(object.parent(), sourceParent)) {
                EntityStudio.LOGGER.warn(
                        "[es] '{}' of {} was moved to another parent; an occurrence can "
                                + "only say where its source put it, so it will be back there when this is read",
                        object.name(),
                        handle.prefab());
            }
            for (NbtPatch.Change change : NbtPatch.diff(source.ownProperties(), object.ownProperties())) {
                modified.add(new PrefabInstanceRecord.Modification(source.uuid(), null, change));
            }
            compareComponents(source, object);
            compareChildren(source, object);
            for (ESObject child : source.childObjects()) {
                compare(child, source);
            }
        }

        private boolean cameFrom(@Nullable ESObject parent, ESObject sourceParent) {
            PrefabLink link = parent == null ? null : parent.prefabLink();
            return link != null && link.instance() == handle && link.source().equals(sourceParent.uuid());
        }

        private void compareComponents(ESObject source, ESObject object) {
            Map<UUID, ESComponent> theirs = new HashMap<>();
            for (ESComponent component : object.components()) {
                theirs.put(component.id(), component);
            }
            Set<UUID> sources = new HashSet<>();
            for (ESComponent component : source.components()) {
                sources.add(component.id());
                ESComponent here = theirs.get(component.id());
                if (here == null) {
                    removedComponents.add(new PrefabInstanceRecord.ComponentKey(source.uuid(), component.id()));
                    continue;
                }
                // in this occurrence's ids, or every reference would read as changed
                CompoundTag pristine = ESReferences.remap(component.serialize(), ids);
                for (NbtPatch.Change change : NbtPatch.diff(pristine, here.serialize())) {
                    modified.add(new PrefabInstanceRecord.Modification(source.uuid(), component.id(), change));
                }
            }
            // added components, each anchored after the nearest source component before it
            UUID after = null;
            for (ESComponent component : object.components()) {
                if (sources.contains(component.id())) {
                    after = component.id();
                    continue;
                }
                addedComponents.add(new PrefabInstanceRecord.AddedComponent(
                        source.uuid(), after, ESObject.writeComponent(component)));
            }
        }

        private void compareChildren(ESObject source, ESObject object) {
            UUID after = null;
            for (ESObject child : object.childObjects()) {
                PrefabLink link = child.prefabLink();
                if (link != null && link.instance() == handle) {
                    after = link.source(); // one of the source's own; compare() visits it
                    continue;
                }
                addedObjects.add(new PrefabInstanceRecord.AddedObject(source.uuid(), after, writeEntry(child)));
            }
        }
    }
}
