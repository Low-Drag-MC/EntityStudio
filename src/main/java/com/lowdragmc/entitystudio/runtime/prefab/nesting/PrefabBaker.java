package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Reads a saved tree, placing each nested record (doc 42 §4): a copy of the baked template with ids
 * {@code instance ^ source id}, references re-pointed, then the record's changes applied. Placed objects
 * carry a {@link PrefabLink}. Nothing is dropped: changes that do not apply stay on the
 * {@link PrefabInstanceHandle}, and an unreadable record becomes a stand-in that saves it back unchanged.
 */
public final class PrefabBaker {

    /** Baked templates by id; null for a missing or cyclic prefab. */
    @FunctionalInterface
    public interface Templates {
        @Nullable
        ESObject template(ResourceLocation id);
    }

    private final Templates templates;

    public PrefabBaker(Templates templates) {
        this.templates = templates;
    }

    /** Reads an entry; a variant's root is saved as a record. */
    public ESObject read(CompoundTag entry) {
        return readEntry(entry, null, 0);
    }

    private ESObject readEntry(CompoundTag entry, @Nullable UUID parent, int index) {
        if (PrefabInstanceRecord.isRecord(entry)) {
            return place(entry);
        }
        return ESObject.deserialize(entry, parent, index, this::readEntry);
    }

    /** Places one occurrence; null (no stand-in) when the prefab cannot be read. */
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
            return standIn(
                    entry,
                    record,
                    "names " + record.prefab() + ", which is not installed here or contains the prefab it is in");
        }
        return new Placement(record, template).place();
    }

    private static final Set<String> SAID = ConcurrentHashMap.newKeySet();

    /**
     * An empty object that saves back the record it was read from (the same rule as
     * {@code UnknownComponent}), with an id derived from the record so every read agrees.
     */
    private static ESObject standIn(CompoundTag entry, @Nullable PrefabInstanceRecord record, String why) {
        String named = record == null ? "?" : record.prefab().toString();
        if (SAID.add(why)) {
            EntityStudio.LOGGER.error(
                    "[es] a nested prefab {} — it is kept as it was saved, and nothing is placed", why);
        }
        PrefabInstanceHandle handle = new PrefabInstanceHandle(
                record == null ? ResourceLocation.withDefaultNamespace("missing") : record.prefab(),
                record == null ? UUID.randomUUID() : record.instance(),
                record,
                entry.copy());
        UUID id = record == null
                ? UUID.randomUUID()
                : UUID.nameUUIDFromBytes(("stand-in|" + record.instance()).getBytes(StandardCharsets.UTF_8));
        ESObject stand = new ESObject("Missing Prefab (" + named + ")").copy(new ESObject.CopyPlan() {
            @Override
            public UUID idOf(ESObject original) {
                return id;
            }
        });
        stand.setPrefabLink(new PrefabLink(handle, stand.uuid(), List.of()));
        handle.setRoot(stand);
        return stand;
    }

    /** 128-bit XOR: an occurrence's id for each object it places (doc 42 §2.3). */
    public static UUID xor(UUID a, UUID b) {
        return new UUID(
                a.getMostSignificantBits() ^ b.getMostSignificantBits(),
                a.getLeastSignificantBits() ^ b.getLeastSignificantBits());
    }

    private final class Placement implements ESObject.CopyPlan {

        private final PrefabInstanceRecord record;
        private final ESObject template;
        private final PrefabInstanceHandle handle;
        /** template id → id here */
        private final Map<UUID, UUID> ids = new HashMap<>();
        /** template id → placed object */
        private final Map<UUID, ESObject> placed = new HashMap<>();

        private final Map<UUID, List<PrefabInstanceRecord.Modification>> ofObject = new LinkedHashMap<>();
        private final Map<PrefabInstanceRecord.ComponentKey, List<PrefabInstanceRecord.Modification>> ofComponent =
                new LinkedHashMap<>();
        /** what remains at the end did not apply */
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
                    ofObject.computeIfAbsent(modification.target(), key -> new ArrayList<>())
                            .add(modification);
                } else {
                    ofComponent
                            .computeIfAbsent(
                                    new PrefabInstanceRecord.ComponentKey(
                                            modification.target(), modification.component()),
                                    key -> new ArrayList<>())
                            .add(modification);
                }
            }
            this.removedObjects = new HashSet<>(record.removedObjects());
            this.removedComponents = new HashSet<>(record.removedComponents());
        }

        ESObject place() {
            handle.setTemplate(template);
            template.forEachInSubtree(object -> ids.put(object.uuid(), xor(record.instance(), object.uuid())));
            // the top is never left out: removing it means not saving the record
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
            // re-point first: the changes are already in this occurrence's ids
            CompoundTag here = ESReferences.remap(data, ids);
            return patched(
                    here, ofComponent.get(new PrefabInstanceRecord.ComponentKey(original.uuid(), component.id())));
        }

        @Override
        public void copied(ESObject original, ESObject copy) {
            placed.put(original.uuid(), copy);
            copy.setPrefabLink(new PrefabLink(handle, original.uuid(), PrefabLink.deeper(original)));
            // a change the object or its component did not take (a key it no longer reads) is kept as unused
            keepWhatDidNotHold(copy.ownProperties(), ofObject.get(original.uuid()));
            for (ESComponent component : original.components()) {
                List<PrefabInstanceRecord.Modification> modifications =
                        ofComponent.get(new PrefabInstanceRecord.ComponentKey(original.uuid(), component.id()));
                ESComponent placedComponent = copy.componentById(component.id());
                if (modifications != null && placedComponent == null) {
                    pending.addAll(modifications); // left out, or refused by the object
                } else if (modifications != null) {
                    keepWhatDidNotHold(placedComponent.serialize(), modifications);
                }
            }
        }

        private void keepWhatDidNotHold(
                CompoundTag data, @Nullable List<PrefabInstanceRecord.Modification> modifications) {
            if (modifications == null) {
                return;
            }
            for (PrefabInstanceRecord.Modification modification : modifications) {
                if (!pending.contains(modification) && !NbtPatch.holds(data, modification.change())) {
                    pending.add(modification);
                }
            }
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

        // ---- additions ----

        private void addComponents() {
            // last component added per anchor, so several after one anchor keep the record's order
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
                    handle.addUnused(added); // refused: the object already has one of that kind
                    continue;
                }
                Object anchorKey = List.of(target.uuid(), String.valueOf(added.after()));
                ESComponent previous = lastAfter.get(anchorKey);
                int index = previous != null
                        ? target.components().indexOf(previous) + 1
                        : added.after() == null ? 0 : indexAfter(target, added.after());
                target.setComponentIndex(component, index);
                lastAfter.put(anchorKey, component);
            }
        }

        /** Right after the component with that id; the end when it is gone. */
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
                ESObject child = readEntry(
                        added.object(), parent.uuid(), parent.childObjects().size());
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
                            ? anchor.siblingIndex() + 1
                            : parent.childObjects().size() - 1;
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
