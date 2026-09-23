package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>Saves a tree, writing every occurrence of a nested prefab as a record</b> — the inverse of
 * {@link PrefabBaker} (doc 42 §3, §5).
 *
 * <p>What a record holds is worked out, not remembered: the occurrence as it is now is compared with
 * the template it was placed from, placed the same way, and whatever differs is the override. There
 * is no step where an edit "records" itself, and that is deliberate — the gizmo, a component's switch,
 * an Inspector row and a line of Java all change a tree without telling anybody, and a comparison is
 * the only thing that cannot miss one of them. It is Unreal's rule too: an override is a value that
 * differs from the archetype (doc 42 §5.1).
 *
 * <p>⚠️ Against the template it was <b>placed from</b> ({@link PrefabInstanceHandle#template()}), not
 * whatever the library holds now. If the nested prefab was saved again in the meantime, comparing
 * with the new one would call everything it gained "removed here" and silently drop everything it
 * lost; compared with the old one, the record says only what this occurrence changed, and the next
 * read places it over the new source — which is exactly how an edit to a nested prefab reaches the
 * prefabs that contain it.
 *
 * <p>Whatever the record said that could not be applied when it was read is written back with the
 * rest, so an override waiting for its target to come back survives being opened and saved.
 */
public final class PrefabWriter {

    /** The saved form of a tree — a record at the top if the tree is itself an occurrence (a variant). */
    public CompoundTag write(ESObject root) {
        return writeEntry(root);
    }

    /** Set while {@link #writeDetached} runs: what is being copied out of the tree it is in. */
    @Nullable
    private ESObject detachedFrom;

    /**
     * {@code object} saved as a tree of its own — what a copy of it is read back from
     * ({@link PrefabUtility#duplicate}). As {@link #write}, except that the objects of an occurrence
     * whose top is outside {@code object} are written as plain objects without a word: the copy is
     * not part of that occurrence, and nobody moved anything.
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
            boolean copying = detachedFrom != null && (top == null || !top.isDescendantOf(detachedFrom));
            if (!copying) {
                // A source object of an occurrence, under something that is not part of it. Only a tree
                // edited against the rules gets here — the editor refuses to move such an object — and
                // the occurrence it came from will place it back where it was on the next load. Its
                // current content is saved as an object of this prefab rather than lost.
                EntityStudio.LOGGER.warn("[es] '{}' came from {} but was moved out of it; it is saved as "
                        + "an object of its own", child.name(), link.instance().prefab());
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

    /**
     * <b>What one occurrence changes, as of now</b> — the record it would be saved as. What the
     * editor marks, what Revert and Apply work from, and what an occurrence is re-placed from when
     * its source changes (doc 42 §5, §6).
     *
     * <p>For a stand-in (its source could not be read) this is the record it was read from, which is
     * all there is to say about it.
     */
    public static PrefabInstanceRecord recordOf(PrefabInstanceHandle handle) {
        ESObject template = handle.template();
        if (template == null || !handle.isPlaced()) {
            // placed without a template is a stand-in, or a handle built by hand; there is nothing
            // to compare against, so what it was read from is what it says
            PrefabInstanceRecord loaded = handle.loaded();
            return loaded != null ? loaded : PrefabInstanceRecord.of(handle.prefab(), handle.instance());
        }
        return new PrefabWriter().new Difference(handle, template).record();
    }

    /** One occurrence against its template. */
    private final class Difference {

        private final PrefabInstanceHandle handle;
        private final ESObject template;
        /** template id → the id it answers to in this occurrence */
        private final Map<UUID, UUID> ids = new HashMap<>();
        /** source id → the object of this occurrence that came from it */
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
            template.forEachInSubtree(object -> ids.put(object.uuid(), PrefabBaker.xor(handle.instance(), object.uuid())));
            ESObject root = handle.root();
            if (root != null) {
                // everything under the top, not only what is still where it was put: an object moved
                // somewhere else in the occurrence is still one of its objects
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
            return new PrefabInstanceRecord(handle.prefab(), handle.instance(), modified, removedObjects,
                    removedComponents, addedComponents, addedObjects);
        }

        private void compare(ESObject source, @Nullable ESObject sourceParent) {
            ESObject object = live.get(source.uuid());
            if (object == null) {
                removedObjects.add(source.uuid());   // and everything under it goes with it
                return;
            }
            if (sourceParent != null && !cameFrom(object.parent(), sourceParent)) {
                EntityStudio.LOGGER.warn("[es] '{}' of {} was moved to another parent; an occurrence can "
                        + "only say where its source put it, so it will be back there when this is read",
                        object.name(), handle.prefab());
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
                // the source's data in this occurrence's ids, or every reference would read as changed
                CompoundTag pristine = ESReferences.remap(component.serialize(), ids);
                for (NbtPatch.Change change : NbtPatch.diff(pristine, here.serialize())) {
                    modified.add(new PrefabInstanceRecord.Modification(source.uuid(), component.id(), change));
                }
            }
            // what the object has that its source does not: added, each after the source component
            // nearest before it
            UUID after = null;
            for (ESComponent component : object.components()) {
                if (sources.contains(component.id())) {
                    after = component.id();
                    continue;
                }
                addedComponents.add(new PrefabInstanceRecord.AddedComponent(source.uuid(), after,
                        ESObject.writeComponent(component)));
            }
        }

        private void compareChildren(ESObject source, ESObject object) {
            UUID after = null;
            for (ESObject child : object.childObjects()) {
                PrefabLink link = child.prefabLink();
                if (link != null && link.instance() == handle) {
                    after = link.source();   // one of the source's own; compare() visits it
                    continue;
                }
                addedObjects.add(new PrefabInstanceRecord.AddedObject(source.uuid(), after, writeEntry(child)));
            }
        }
    }
}
