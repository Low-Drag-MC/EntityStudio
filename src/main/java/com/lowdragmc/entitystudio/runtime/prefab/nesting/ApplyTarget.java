package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The prefab at one Apply level, opened for writing (doc 42 §6.4). Level 0 is the occurrence's prefab,
 * each further level one nested prefab inwards. A live object's id there is its live id XOR the composed
 * instance ids down to the level, so identity survives re-placing. Values naming objects outside the
 * target are refused (as Unity does).
 */
final class ApplyTarget {

    final Occurrence occurrence;
    final int level;
    final ResourceLocation prefab;
    private final List<PrefabLink.Step> steps;
    private final UUID key;
    private final PrefabUtility.Library library;
    final ESObject root;
    /** live id → id in the target, for live objects that are part of it */
    private final Map<UUID, UUID> ids = new HashMap<>();
    /** every other document object: the target cannot refer to these */
    private final Set<UUID> outside = new HashSet<>();

    @Nullable
    private String refused;

    // what became the source's own and so is no longer the occurrence's addition or removal
    /** by source object and id: component ids are only unique per object */
    private final Set<PrefabInstanceRecord.ComponentKey> appliedComponents = new HashSet<>();

    private final Set<PrefabInstanceRecord.ComponentKey> appliedComponentRemovals = new HashSet<>();
    private final Set<String> appliedObjects = new HashSet<>();
    private final Set<UUID> appliedObjectRemovals = new HashSet<>();

    private ApplyTarget(
            Occurrence occurrence,
            int level,
            List<PrefabLink.Step> steps,
            ResourceLocation prefab,
            PrefabUtility.Library library,
            ESObject root) {
        this.occurrence = occurrence;
        this.level = level;
        this.steps = List.copyOf(steps.subList(0, level));
        this.prefab = prefab;
        this.library = library;
        this.root = root;
        UUID composed = occurrence.handle.instance();
        for (PrefabLink.Step step : this.steps) {
            composed = PrefabBaker.xor(composed, step.instance());
        }
        this.key = composed;
        ESObject document = occurrence.root;
        while (document.parent() != null) {
            document = document.parent();
        }
        document.forEachInSubtree(this::sort);
    }

    /** Null when the object has no such level or the prefab cannot be read. */
    @Nullable
    static ApplyTarget open(
            Occurrence occurrence, List<PrefabLink.Step> steps, int level, PrefabUtility.Library library) {
        if (level < 0 || level > steps.size()) {
            return null;
        }
        ResourceLocation prefab =
                level == 0 ? occurrence.handle.prefab() : steps.get(level - 1).prefab();
        ESObject root = PrefabFile.fromTag(library.read(prefab), library);
        return root == null ? null : new ApplyTarget(occurrence, level, steps, prefab, library, root);
    }

    /** Classifies {@code object} as in the target or outside, by its nearest ancestor-or-self of the occurrence. */
    private void sort(ESObject object) {
        for (ESObject at = object; at != null; at = at.parent()) {
            PrefabLink link = at.prefabLink();
            if (link != null && link.instance() == occurrence.handle) {
                if (inLevel(link)) {
                    ids.put(object.uuid(), PrefabBaker.xor(object.uuid(), key));
                    // an added occurrence of another prefab keeps its identity too
                    PrefabLink own = object.prefabLink();
                    if (own != null && own.instance() != occurrence.handle && own.isRootOf(object)) {
                        UUID instance = own.instance().instance();
                        ids.put(instance, PrefabBaker.xor(instance, key));
                    }
                    return;
                }
                break;
            }
        }
        outside.add(object.uuid());
    }

    private boolean inLevel(PrefabLink link) {
        List<PrefabLink.Step> inner = link.inner();
        if (inner.size() < steps.size()) {
            return false;
        }
        for (int i = 0; i < steps.size(); i++) {
            PrefabLink.Step mine = steps.get(i);
            PrefabLink.Step theirs = inner.get(i);
            if (!mine.prefab().equals(theirs.prefab()) || !mine.instance().equals(theirs.instance())) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    String refused() {
        return refused;
    }

    private boolean refuse(String why) {
        if (refused == null) {
            refused = why;
        }
        return false;
    }

    @Nullable
    ESObject counterpart(ESObject live) {
        UUID id = ids.get(live.uuid());
        return id == null ? null : root.findByUuid(id);
    }

    /** The target's object for a template object of the occurrence, possibly one it left out. */
    @Nullable
    ESObject counterpartOfSource(UUID source) {
        return root.findByUuid(PrefabBaker.xor(PrefabBaker.xor(occurrence.handle.instance(), source), key));
    }

    /** {@code tag} in the target's ids; null (and refused) when it names something outside the target. */
    @Nullable
    private Tag toTarget(Tag tag) {
        Set<UUID> named = ESReferences.mentions(tag, outside);
        if (!named.isEmpty()) {
            refuse("it refers to an object that is not part of " + prefab);
            return null;
        }
        CompoundTag wrapped = new CompoundTag();
        wrapped.put("v", tag);
        return ESReferences.remap(wrapped, ids).get("v");
    }

    // ---- applying ----

    /** Writes live values under {@code prefixes} (of the component, or own properties when null); empty prefix = all. */
    boolean setProperties(ESObject live, @Nullable ESComponent component, List<List<String>> prefixes) {
        ESObject source = occurrence.sourceOf(live);
        ESObject target = counterpart(live);
        if (source == null || target == null) {
            return refuse("'" + live.name() + "' is not part of " + prefab);
        }
        CompoundTag pristine;
        CompoundTag current;
        ESComponent targetComponent = null;
        if (component == null) {
            pristine = source.ownProperties();
            current = live.ownProperties();
        } else {
            ESComponent sourceComponent = source.componentById(component.id());
            targetComponent = target.componentById(component.id());
            if (sourceComponent == null || targetComponent == null) {
                return refuse("'" + component.type() + "' on '" + live.name() + "' is not part of " + prefab);
            }
            pristine = occurrence.pristine(sourceComponent);
            current = component.serialize();
        }
        List<NbtPatch.Change> changes = new ArrayList<>();
        for (NbtPatch.Change change : PrefabUtility.changesUnder(pristine, current, prefixes)) {
            if (change.value() == null) {
                changes.add(change);
                continue;
            }
            Tag value = toTarget(change.value());
            if (value == null) {
                return false;
            }
            changes.add(NbtPatch.Change.set(change.path(), value));
        }
        if (changes.isEmpty()) {
            return true;
        }
        if (targetComponent == null) {
            target.applyOwnProperties(
                    NbtPatch.apply(target.ownProperties(), changes).tag());
        } else {
            targetComponent.deserialize(
                    NbtPatch.apply(targetComponent.serialize(), changes).tag());
        }
        return true;
    }

    boolean addComponent(ESComponent component) {
        ESObject live = component.owner();
        ESObject source = live == null ? null : occurrence.sourceOf(live);
        ESObject target = live == null ? null : counterpart(live);
        if (source == null || target == null) {
            return refuse("the object '" + component.type() + "' is on is not part of " + prefab);
        }
        Tag data = toTarget(component.serialize());
        if (data == null) {
            return false;
        }
        CompoundTag envelope = ESObject.writeComponent(component);
        envelope.put("data", data);
        ESComponent copy = ESObject.readComponent(envelope, target.uuid(), 0);
        String refusal = target.addRefusalReason(copy);
        if (refusal != null) {
            return refuse(
                    "'" + target.name() + "' in " + prefab + " cannot take '" + component.type() + "': " + refusal);
        }
        target.addComponent(copy);
        // after the nearest preceding component the target also has
        List<ESComponent> components = live.components();
        int index = 0;
        for (int i = components.indexOf(component) - 1; i >= 0; i--) {
            ESComponent before = target.componentById(components.get(i).id());
            if (before != null && before != copy) {
                index = target.components().indexOf(before) + 1;
                break;
            }
        }
        target.setComponentIndex(copy, index);
        appliedComponents.add(new PrefabInstanceRecord.ComponentKey(source.uuid(), component.id()));
        return true;
    }

    boolean removeComponent(ESObject live, UUID componentId) {
        ESObject target = counterpart(live);
        ESComponent there = target == null ? null : target.componentById(componentId);
        ESObject source = occurrence.sourceOf(live);
        if (there == null || source == null) {
            return refuse("the component is not part of " + prefab);
        }
        target.removeComponent(there);
        appliedComponentRemovals.add(new PrefabInstanceRecord.ComponentKey(source.uuid(), componentId));
        return true;
    }

    boolean addObject(ESObject added) {
        ESObject parent = added.parent();
        ESObject target = parent == null ? null : counterpart(parent);
        if (target == null) {
            return refuse("'" + added.name() + "' does not hang off an object of " + prefab);
        }
        // a nested prefab inside it that holds the target would be a cycle
        List<ResourceLocation> held = new ArrayList<>();
        added.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link != null && link.isRootOf(object)) {
                held.add(link.instance().prefab());
            }
        });
        for (ResourceLocation inside : held) {
            if (PrefabUtility.wouldNest(prefab, inside, library)) {
                return refuse("'" + added.name() + "' holds " + inside + ", which is or holds " + prefab
                        + " — it would contain itself");
            }
        }
        Tag entry = toTarget(new PrefabWriter().write(added));
        if (!(entry instanceof CompoundTag saved)) {
            return false;
        }
        ESObject copy = new PrefabBaker(library).read(saved);
        target.addChild(copy);
        // after the nearest preceding sibling the target also has
        List<ESObject> siblings = parent.childObjects();
        int index = 0;
        for (int i = siblings.indexOf(added) - 1; i >= 0; i--) {
            ESObject before = counterpart(siblings.get(i));
            if (before != null && before.parent() == target) {
                index = before.siblingIndex() + 1;
                break;
            }
        }
        copy.setSiblingIndex(index);
        appliedObjects.add(identity(added));
        return true;
    }

    /** @param source the removed object's template id */
    boolean removeObject(UUID source) {
        ESObject there = counterpartOfSource(source);
        if (there == null || there.parent() == null) {
            return refuse("the object is not part of " + prefab);
        }
        there.setParent(null, false);
        appliedObjectRemovals.add(source);
        return true;
    }

    /**
     * {@code record} minus the additions and removals just applied, to be placed on the new source.
     * Otherwise applied additions would appear twice; changed values drop out by comparison anyway.
     */
    PrefabInstanceRecord withoutApplied(PrefabInstanceRecord record) {
        List<PrefabInstanceRecord.AddedComponent> addedComponents = new ArrayList<>();
        for (PrefabInstanceRecord.AddedComponent added : record.addedComponents()) {
            if (!appliedComponents.contains(
                    new PrefabInstanceRecord.ComponentKey(added.target(), idOf(added.component())))) {
                addedComponents.add(added);
            }
        }
        List<PrefabInstanceRecord.AddedObject> addedObjects = new ArrayList<>();
        for (PrefabInstanceRecord.AddedObject added : record.addedObjects()) {
            if (!appliedObjects.contains(identity(added.object()))) {
                addedObjects.add(added);
            }
        }
        List<PrefabInstanceRecord.ComponentKey> removedComponents = new ArrayList<>(record.removedComponents());
        removedComponents.removeAll(appliedComponentRemovals);
        List<UUID> removedObjects = new ArrayList<>(record.removedObjects());
        removedObjects.removeAll(appliedObjectRemovals);
        return new PrefabInstanceRecord(
                record.prefab(),
                record.instance(),
                record.modified(),
                removedObjects,
                removedComponents,
                addedComponents,
                addedObjects);
    }

    @Nullable
    private static UUID idOf(CompoundTag envelope) {
        try {
            return UUID.fromString(envelope.getString("id"));
        } catch (IllegalArgumentException notOne) {
            return null;
        }
    }

    /** An added object as the record names it: its id, or its occurrence's instance. */
    private static String identity(ESObject added) {
        PrefabLink link = added.prefabLink();
        return link != null && link.isRootOf(added)
                ? "instance:" + link.instance().instance()
                : "object:" + added.uuid();
    }

    private static String identity(CompoundTag entry) {
        if (PrefabInstanceRecord.isRecord(entry)) {
            PrefabInstanceRecord record = PrefabInstanceRecord.read(entry);
            return record == null ? "?" : "instance:" + record.instance();
        }
        return "object:" + entry.getString("uuid");
    }

    boolean save() {
        if (refused != null) {
            return false;
        }
        if (!library.write(prefab, PrefabFile.toTag(root))) {
            return refuse("could not save " + prefab);
        }
        return true;
    }
}
