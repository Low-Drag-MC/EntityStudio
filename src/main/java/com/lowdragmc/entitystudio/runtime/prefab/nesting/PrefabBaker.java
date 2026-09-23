package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>Reads a saved tree, placing every nested prefab it names</b> — the "bake" of doc 42 §4.
 *
 * <p>A record in the file becomes the objects it stands for: a copy of the nested prefab's
 * already-baked template, every object answering to {@code occurrence ^ its own id} (§2.3), every
 * reference in the copied data re-pointed the same way, and then the record's differences made —
 * objects and components left out, values changed, objects and components added. What comes out is
 * an ordinary tree; the world never sees a record.
 *
 * <p>Every placed object carries a {@link PrefabLink} back to where it came from, which is what the
 * editor and {@link PrefabWriter} need. An entity's tree is a copy and does not carry them.
 *
 * <p>Nothing a record says is ever dropped. A change the source no longer has a place for is kept on
 * the occurrence ({@link PrefabInstanceHandle}) and written back as it was; a record whose source
 * cannot be read at all — it is not installed, or it contains itself — becomes a stand-in object
 * that writes the whole record back untouched (doc 42 §4.3, §4.4).
 */
public final class PrefabBaker {

    /** The nested prefabs a file names, already baked — and null for one that is missing or cyclic. */
    @FunctionalInterface
    public interface Templates {
        @Nullable
        ESObject template(ResourceLocation id);
    }

    private final Templates templates;

    public PrefabBaker(Templates templates) {
        this.templates = templates;
    }

    /** The tree a saved entry describes: an object, or a record — which is how a variant's root is saved. */
    public ESObject read(CompoundTag entry) {
        return readEntry(entry, null, 0);
    }

    private ESObject readEntry(CompoundTag entry, @Nullable UUID parent, int index) {
        if (PrefabInstanceRecord.isRecord(entry)) {
            return place(entry);
        }
        return ESObject.deserialize(entry, parent, index, this::readEntry);
    }

    /**
     * Places one occurrence for an <b>author</b> ({@link PrefabUtility#instantiatePrefab}): null when
     * the prefab cannot be read. A file that names a missing prefab gets a stand-in that keeps what it
     * said; an author asking for one that is not there gets nothing, and is told.
     */
    @Nullable
    public ESObject place(PrefabInstanceRecord record) {
        ESObject template = templates.template(record.prefab());
        return template == null ? null : new Placement(record, template).place();
    }

    private ESObject place(CompoundTag entry) {
        PrefabInstanceRecord record = PrefabInstanceRecord.read(entry);
        if (record == null) {
            return standIn(entry, null, "is not a nested prefab this build can read");
        }
        ESObject template = templates.template(record.prefab());
        if (template == null) {
            return standIn(entry, record, "names " + record.prefab()
                    + ", which is not installed here or contains the prefab it is in");
        }
        return new Placement(record, template).place();
    }

    /**
     * What stands where a nested prefab could not be placed: an empty object that saves back the
     * record it was read from, so opening and saving a prefab on a machine missing one of its parts
     * does not delete that part for everybody (the same rule {@code UnknownComponent} keeps).
     */
    private static ESObject standIn(CompoundTag entry, @Nullable PrefabInstanceRecord record, String why) {
        String named = record == null ? "?" : record.prefab().toString();
        EntityStudio.LOGGER.error("[es] a nested prefab {} — it is kept as it was saved, and nothing is placed", why);
        PrefabInstanceHandle handle = new PrefabInstanceHandle(
                record == null ? ResourceLocation.withDefaultNamespace("missing") : record.prefab(),
                record == null ? UUID.randomUUID() : record.instance(), record, entry.copy());
        ESObject stand = new ESObject("Missing Prefab (" + named + ")");
        stand.setPrefabLink(new PrefabLink(handle, stand.uuid(), List.of()));
        handle.setRoot(stand);
        return stand;
    }

    /** {@code a ^ b}, all 128 bits — the id an occurrence gives each object it places (doc 42 §2.3). */
    public static UUID xor(UUID a, UUID b) {
        return new UUID(a.getMostSignificantBits() ^ b.getMostSignificantBits(),
                a.getLeastSignificantBits() ^ b.getLeastSignificantBits());
    }

    /** One record being placed: a copy of its template, shaped by what the record says. */
    private final class Placement implements ESObject.CopyPlan {

        private final PrefabInstanceRecord record;
        private final ESObject template;
        private final PrefabInstanceHandle handle;
        /** template id → the id it answers to here */
        private final Map<UUID, UUID> ids = new HashMap<>();
        /** template id → the object placed for it */
        private final Map<UUID, ESObject> placed = new HashMap<>();

        private final Map<UUID, List<PrefabInstanceRecord.Modification>> ofObject = new LinkedHashMap<>();
        private final Map<PrefabInstanceRecord.ComponentKey, List<PrefabInstanceRecord.Modification>> ofComponent =
                new LinkedHashMap<>();
        /** modifications not yet applied — what is left at the end did not apply */
        private final Set<PrefabInstanceRecord.Modification> pending = new HashSet<>();
        private final Set<UUID> removedObjects;
        private final Set<PrefabInstanceRecord.ComponentKey> removedComponents;
        private final Set<UUID> removedObjectsSeen = new HashSet<>();
        private final Set<PrefabInstanceRecord.ComponentKey> removedComponentsSeen = new HashSet<>();

        Placement(PrefabInstanceRecord record, ESObject template) {
            this.record = record;
            this.template = template;
            this.handle = new PrefabInstanceHandle(record.prefab(), record.instance(), record, null);
            for (PrefabInstanceRecord.Modification modification : record.modified()) {
                pending.add(modification);
                if (modification.component() == null) {
                    ofObject.computeIfAbsent(modification.target(), key -> new ArrayList<>()).add(modification);
                } else {
                    ofComponent.computeIfAbsent(
                            new PrefabInstanceRecord.ComponentKey(modification.target(), modification.component()),
                            key -> new ArrayList<>()).add(modification);
                }
            }
            this.removedObjects = new HashSet<>(record.removedObjects());
            this.removedComponents = new HashSet<>(record.removedComponents());
        }

        ESObject place() {
            handle.setTemplate(template);
            template.forEachInSubtree(object -> ids.put(object.uuid(), xor(record.instance(), object.uuid())));
            // the occurrence's top is never left out: removing it is removing the occurrence, which
            // is the containing prefab not saving the record at all
            removedObjects.remove(template.uuid());
            ESObject root = template.copy(this);
            handle.setRoot(root);
            addComponents();
            addObjects();
            collectUnused();
            return root;
        }

        // ---- the copy ----

        @Override
        public UUID idOf(ESObject original) {
            return ids.get(original.uuid());
        }

        @Override
        public boolean keeps(ESObject original) {
            if (removedObjects.contains(original.uuid())) {
                removedObjectsSeen.add(original.uuid());
                return false;
            }
            return true;
        }

        @Override
        public CompoundTag ownProperties(ESObject original, CompoundTag properties) {
            return patched(properties, ofObject.get(original.uuid()));
        }

        @Override
        public boolean keeps(ESObject original, ESComponent component) {
            PrefabInstanceRecord.ComponentKey key =
                    new PrefabInstanceRecord.ComponentKey(original.uuid(), component.id());
            if (removedComponents.contains(key)) {
                removedComponentsSeen.add(key);
                return false;
            }
            return true;
        }

        @Override
        public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
            // into this occurrence's ids first, so the changes — which are in them already — land on
            // data that means what they mean
            CompoundTag here = ESReferences.remap(data, ids);
            return patched(here, ofComponent.get(
                    new PrefabInstanceRecord.ComponentKey(original.uuid(), component.id())));
        }

        @Override
        public void copied(ESObject original, ESObject copy) {
            placed.put(original.uuid(), copy);
            copy.setPrefabLink(new PrefabLink(handle, original.uuid(), PrefabLink.deeper(original)));
        }

        private CompoundTag patched(CompoundTag data, @Nullable List<PrefabInstanceRecord.Modification> modifications) {
            if (modifications == null) {
                return data;
            }
            List<NbtPatch.Change> changes = new ArrayList<>(modifications.size());
            for (PrefabInstanceRecord.Modification modification : modifications) {
                changes.add(modification.change());
            }
            NbtPatch.Result result = NbtPatch.apply(data, changes);
            for (int i = 0; i < modifications.size(); i++) {
                if (!result.unused().contains(changes.get(i))) {
                    pending.remove(modifications.get(i));
                }
            }
            return result.tag();
        }

        // ---- what the record adds ----

        private void addComponents() {
            // the components each anchor has had added after it so far, so that several added after
            // one source component keep the order the record lists them in
            Map<Object, ESComponent> lastAfter = new HashMap<>();
            for (PrefabInstanceRecord.AddedComponent added : record.addedComponents()) {
                ESObject target = placed.get(added.target());
                if (target == null) {
                    handle.addUnused(added);
                    continue;
                }
                ESComponent component = ESObject.readComponent(added.component(), target.uuid(), 0);
                target.addComponent(component);
                if (component.owner() != target) {
                    handle.addUnused(added);   // refused: the object already has one of that kind
                    continue;
                }
                Object anchorKey = List.of(target.uuid(), String.valueOf(added.after()));
                ESComponent previous = lastAfter.get(anchorKey);
                int index = previous != null ? target.components().indexOf(previous) + 1
                        : added.after() == null ? 0 : indexAfter(target, added.after());
                target.setComponentIndex(component, index);
                lastAfter.put(anchorKey, component);
            }
        }

        /** Right after the component with that id; the end when the source no longer has it. */
        private int indexAfter(ESObject object, UUID after) {
            List<ESComponent> components = object.components();
            for (int i = 0; i < components.size(); i++) {
                if (components.get(i).id().equals(after)) {
                    return i + 1;
                }
            }
            return components.size();
        }

        private void addObjects() {
            Map<Object, ESObject> lastAfter = new HashMap<>();
            for (PrefabInstanceRecord.AddedObject added : record.addedObjects()) {
                ESObject parent = placed.get(added.target());
                if (parent == null) {
                    handle.addUnused(added);
                    continue;
                }
                ESObject child = readEntry(added.object(), parent.uuid(), parent.childObjects().size());
                parent.addChild(child);
                Object anchorKey = List.of(parent.uuid(), String.valueOf(added.after()));
                ESObject previous = lastAfter.get(anchorKey);
                int index;
                if (previous != null) {
                    index = previous.siblingIndex() + 1;
                } else if (added.after() == null) {
                    index = 0;
                } else {
                    ESObject anchor = placed.get(added.after());
                    index = anchor != null && anchor.parent() == parent
                            ? anchor.siblingIndex() + 1 : parent.childObjects().size() - 1;
                }
                child.setSiblingIndex(index);
                lastAfter.put(anchorKey, child);
            }
        }

        private void collectUnused() {
            for (PrefabInstanceRecord.Modification modification : record.modified()) {
                if (pending.contains(modification)) {
                    handle.addUnused(modification);
                }
            }
            for (UUID id : record.removedObjects()) {
                if (!removedObjectsSeen.contains(id)) {
                    handle.addUnusedRemovedObject(id);
                }
            }
            for (PrefabInstanceRecord.ComponentKey key : record.removedComponents()) {
                if (!removedComponentsSeen.contains(key)) {
                    handle.addUnusedRemovedComponent(key);
                }
            }
        }
    }
}
