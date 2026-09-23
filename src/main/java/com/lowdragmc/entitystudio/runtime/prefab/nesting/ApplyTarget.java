package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>One prefab opened to take an Apply</b> — its tree as the editor would open it, and how the ids
 * of the occurrence being applied from read there (doc 42 §6.4).
 *
 * <p>The level says which prefab. 0 is the one the occurrence is of; 1 is the prefab nested in that
 * one which the object came from, and so on inwards — Unity's "Apply to Prefab 'X'" and "Apply as
 * Override in Prefab 'Y'". An object of the level's occurrence answers there to its live id XOR a
 * key: the occurrence's id and every inner occurrence's id down to the level. XOR composes, which is
 * the reason ids are derived the way they are (§2.3): an object applied from here keeps its identity
 * when the occurrence is placed again from what it was applied to.
 *
 * <p>Whatever is written is the <b>live</b> value, re-pointed into the target's ids. A value naming
 * an object the target does not have — something of the containing prefab's own, or of another
 * occurrence — is refused rather than written as a reference to nothing (Unity refuses the same).
 */
final class ApplyTarget {

    final Occurrence occurrence;
    final int level;
    final ResourceLocation prefab;
    private final List<PrefabLink.Step> steps;
    private final UUID key;
    private final PrefabUtility.Library library;
    /** The prefab being written, opened with every prefab nested in it placed. */
    final ESObject root;
    /** live id → id in the opened prefab, for every live object that is part of it */
    private final Map<UUID, UUID> ids = new HashMap<>();
    /** every other object of the document: what the opened prefab cannot refer to */
    private final Set<UUID> outside = new HashSet<>();
    @Nullable
    private String refused;

    // what was made the source's own, and so is no longer the occurrence's to add or take away
    private final Set<UUID> appliedComponents = new HashSet<>();
    private final Set<PrefabInstanceRecord.ComponentKey> appliedComponentRemovals = new HashSet<>();
    private final Set<String> appliedObjects = new HashSet<>();
    private final Set<UUID> appliedObjectRemovals = new HashSet<>();

    private ApplyTarget(Occurrence occurrence, int level, List<PrefabLink.Step> steps, ResourceLocation prefab,
                        PrefabUtility.Library library, ESObject root) {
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

    /**
     * Opens the prefab at {@code level} along {@code steps} — the inner steps of the object the
     * Apply starts from — or null when the level is not one the object has, or the prefab cannot be read.
     */
    @Nullable
    static ApplyTarget open(Occurrence occurrence, List<PrefabLink.Step> steps, int level, PrefabUtility.Library library) {
        if (level < 0 || level > steps.size()) {
            return null;
        }
        ResourceLocation prefab = level == 0 ? occurrence.handle.prefab() : steps.get(level - 1).prefab();
        ESObject root = PrefabFile.fromTag(library.read(prefab), library);
        return root == null ? null : new ApplyTarget(occurrence, level, steps, prefab, library, root);
    }

    /** Files {@code object} as part of the target or not, by the nearest object of the occurrence at or above it. */
    private void sort(ESObject object) {
        for (ESObject at = object; at != null; at = at.parent()) {
            PrefabLink link = at.prefabLink();
            if (link != null && link.instance() == occurrence.handle) {
                if (inLevel(link)) {
                    ids.put(object.uuid(), PrefabBaker.xor(object.uuid(), key));
                    // an occurrence of another prefab, added in there: it keeps its identity too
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

    /** Why the Apply was refused, or null while nothing has been. */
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

    /** The opened prefab's object for a live one of the level; null when it has none. */
    @Nullable
    ESObject counterpart(ESObject live) {
        UUID id = ids.get(live.uuid());
        return id == null ? null : root.findByUuid(id);
    }

    /** The opened prefab's object for a template object of the occurrence, which may be one it left out. */
    @Nullable
    ESObject counterpartOfSource(UUID source) {
        return root.findByUuid(PrefabBaker.xor(PrefabBaker.xor(occurrence.handle.instance(), source), key));
    }

    /** {@code tag} in the target's ids — or null, and the Apply refused, when it names what the target has not got. */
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

    // ---- what can be applied ----

    /**
     * Writes the live values under {@code prefixes} of {@code component}'s data — or, for null, of
     * {@code live}'s own properties — into the target. An empty prefix is all of it.
     */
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
            ESComponent sourceComponent = Occurrence.component(source, component.id());
            targetComponent = Occurrence.component(target, component.id());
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
            target.applyOwnProperties(NbtPatch.apply(target.ownProperties(), changes).tag());
        } else {
            targetComponent.deserialize(NbtPatch.apply(targetComponent.serialize(), changes).tag());
        }
        return true;
    }

    /** Adds a copy of a component the occurrence added, where it sits among the source's own. */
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
            return refuse("'" + target.name() + "' in " + prefab + " cannot take '" + component.type() + "': " + refusal);
        }
        target.addComponent(copy);
        // after the nearest component before it that the target has too
        List<ESComponent> components = live.components();
        int index = 0;
        for (int i = components.indexOf(component) - 1; i >= 0; i--) {
            ESComponent before = Occurrence.component(target, components.get(i).id());
            if (before != null && before != copy) {
                index = target.components().indexOf(before) + 1;
                break;
            }
        }
        target.setComponentIndex(copy, index);
        appliedComponents.add(component.id());
        return true;
    }

    /** Takes a component the occurrence took off its source off the target as well. */
    boolean removeComponent(ESObject live, UUID componentId) {
        ESObject target = counterpart(live);
        ESComponent there = target == null ? null : Occurrence.component(target, componentId);
        ESObject source = occurrence.sourceOf(live);
        if (there == null || source == null) {
            return refuse("the component is not part of " + prefab);
        }
        target.removeComponent(there);
        appliedComponentRemovals.add(new PrefabInstanceRecord.ComponentKey(source.uuid(), componentId));
        return true;
    }

    /** Adds a copy of an object the occurrence added — with anything under it — where it sits. */
    boolean addObject(ESObject added) {
        ESObject parent = added.parent();
        ESObject target = parent == null ? null : counterpart(parent);
        if (target == null) {
            return refuse("'" + added.name() + "' does not hang off an object of " + prefab);
        }
        // a nested prefab in it that holds the target would make the target hold itself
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
        // after the nearest sibling before it that the target has too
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

    /** Takes an object the occurrence left out — {@code source} is its template id — out of the target too. */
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
     * {@code record} — what the occurrence changed against what it was placed from — less what was
     * just made the source's own: the objects and components it added, which the source now has, and
     * the ones it took away, which the source no longer has. What is left is placed on the new source.
     *
     * <p>Without this, an added object would come back twice — once as the source's, once as an
     * addition — and every removal would linger as an override of something that is not there.
     * Changed values need nothing: a value the source now has is no override, by comparison.
     */
    PrefabInstanceRecord withoutApplied(PrefabInstanceRecord record) {
        List<PrefabInstanceRecord.AddedComponent> addedComponents = new ArrayList<>();
        for (PrefabInstanceRecord.AddedComponent added : record.addedComponents()) {
            if (!appliedComponents.contains(idOf(added.component()))) {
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
        return new PrefabInstanceRecord(record.prefab(), record.instance(), record.modified(), removedObjects,
                removedComponents, addedComponents, addedObjects);
    }

    @Nullable
    private static UUID idOf(CompoundTag envelope) {
        try {
            return UUID.fromString(envelope.getString("id"));
        } catch (IllegalArgumentException notOne) {
            return null;
        }
    }

    /** An added object, as the record will name it: its id, or the occurrence it is the top of. */
    private static String identity(ESObject added) {
        PrefabLink link = added.prefabLink();
        return link != null && link.isRootOf(added) ? "instance:" + link.instance().instance() : "object:" + added.uuid();
    }

    private static String identity(CompoundTag entry) {
        if (PrefabInstanceRecord.isRecord(entry)) {
            PrefabInstanceRecord record = PrefabInstanceRecord.read(entry);
            return record == null ? "?" : "instance:" + record.instance();
        }
        return "object:" + entry.getString("uuid");
    }

    /** Saves the target. */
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
