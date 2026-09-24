package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Unity's {@code ConvertToPrefabInstance} and {@code ReplacePrefabAssetOfPrefabInstance} (doc 42 §8):
 * place a fresh occurrence, pair its objects with the tree's ({@link NameMatch}), carry over what the
 * settings keep and re-point references. Works on a copy; the caller swaps the result in.
 */
final class PrefabConversion {

    private final ResourceLocation prefab;
    private final ESObject placed;
    /** the copy being carried over; report paths are named from its top */
    private final ESObject from;
    /**
     * Whether to re-point the whole new occurrence or only what was carried over. A replaced occurrence's
     * ids derive from the old prefab's, which the new prefab may share, so its own data must not be touched.
     */
    private final boolean repointEverything;
    private final List<ESComponent> carriedComponents = new ArrayList<>();
    private final List<ESObject> carriedObjects = new ArrayList<>();
    /** tree object id → its pair's id */
    private final Map<UUID, UUID> ids = new HashMap<>();
    /** tree object id → (component id → its pair's id) */
    private final Map<UUID, Map<UUID, UUID>> componentIds = new HashMap<>();

    private int paired;
    private final List<String> added = new ArrayList<>();
    private final List<String> removed = new ArrayList<>();
    private final List<String> addedComponents = new ArrayList<>();
    private final List<String> removedComponents = new ArrayList<>();
    private final List<String> appeared = new ArrayList<>();
    private final List<String> ambiguous = new ArrayList<>();
    private final List<String> orderNotKept = new ArrayList<>();
    private final List<String> notKept = new ArrayList<>();

    private PrefabConversion(ResourceLocation prefab, ESObject placed, ESObject from, boolean repointEverything) {
        this.prefab = prefab;
        this.placed = placed;
        this.from = from;
        this.repointEverything = repointEverything;
    }

    // ---- ConvertToPrefabInstance ----

    static ConversionResult convert(ESObject plain, ResourceLocation prefab, ConvertToPrefabInstanceSettings settings,
                                    PrefabBaker.Templates templates) {
        if (plain.prefabLink() != null) {
            return ConversionResult.refusal("'" + plain.name() + "' is part of a nested prefab already");
        }
        PrefabBaker baker = new PrefabBaker(templates);
        ESObject placed = baker.place(PrefabInstanceRecord.of(prefab, UUID.randomUUID()));
        if (placed == null) {
            return ConversionResult.refusal(prefab + " cannot be read");
        }
        // a copy keeping ids and nested prefabs, so the original stays whole for undo
        ESObject from = baker.read(new PrefabWriter().writeDetached(plain));
        // nested occurrences keep their link and go over whole (Unity unpacks them first, doc 42 §10)
        NameMatch match = NameMatch.of(from, placed, settings.objectMatchMode(), object -> object.prefabLink() == null);
        PrefabConversion conversion = new PrefabConversion(prefab, placed, from, true);
        conversion.noteAmbiguities(match);

        Map<ESObject, Map<ESComponent, ESComponent>> components = new IdentityHashMap<>();
        match.pairs.forEach((ours, theirs) -> {
            Map<ESComponent, ESComponent> pairs = NameMatch.components(ours, theirs);
            components.put(ours, pairs);
            conversion.pair(ours, theirs, pairs);
        });
        String assetName = placed.name();
        boolean keepValues = settings.recordPropertyOverridesOfMatches();
        match.pairs.forEach((ours, theirs) -> {
            Map<ESComponent, ESComponent> pairs = components.get(ours);
            if (keepValues) {
                theirs.applyOwnProperties(ours.ownProperties());
            } else {
                conversion.sayValuesNotKept(ours, theirs, pairs);
                if (ours == from) {
                    // the prefab's values, but the tree keeps where it stood (as in Unity)
                    theirs.transform().localPosition().set(ours.transform().localPosition());
                    theirs.transform().localRotation().set(ours.transform().localRotation());
                    theirs.transform().localScale().set(ours.transform().localScale());
                }
            }
            conversion.carryComponents(ours, theirs, pairs, mine -> keepValues ? null : List.of(), mine -> false,
                    settings.componentsNotMatchedBecomesOverride(),
                    its -> settings.prefabObjectsNotMatchedBecomesOverride() && !pairs.containsValue(its), true);
            if (!settings.prefabObjectsNotMatchedBecomesOverride()) {
                for (ESComponent its : theirs.components()) {
                    if (!pairs.containsValue(its) && !conversion.isCarried(its)) {
                        conversion.appeared.add(conversion.pathOf(ours) + ": " + its.type());
                    }
                }
            }
            conversion.checkChildOrder(ours, match.pairs);
            conversion.checkPlace(ours, theirs, match.pairs);
        });
        placed.setName(settings.changeRootNameToAssetName() ? assetName : from.name());
        conversion.moveExtras(match, settings.objectsNotMatchedBecomesOverride());
        for (ESObject missing : match.toOnly) {
            if (!settings.prefabObjectsNotMatchedBecomesOverride()) {
                conversion.appeared.add(conversion.pathOf(missing));
                continue;
            }
            if (conversion.holdsAPair(missing, match)) {
                conversion.notKept.add(conversion.pathOf(missing) + " — the tree has no such object, but it holds "
                        + "objects the tree has, so it stays");
                continue;
            }
            conversion.removed.add(conversion.pathOf(missing));
            missing.setParent(null, false);
        }
        return conversion.finish(plain, settings.logInfo());
    }

    /** Reports each of the tree's values that the prefab's value replaces. */
    private void sayValuesNotKept(ESObject ours, ESObject theirs, Map<ESComponent, ESComponent> pairs) {
        for (NbtPatch.Change change : NbtPatch.diff(theirs.ownProperties(), ours.ownProperties())) {
            boolean placement = ours == from && !change.path().isEmpty()
                    && List.of("t", "r", "s", "name").contains(change.path().getFirst());
            if (!placement) {
                notKept.add(pathOf(ours) + ": object · " + change.describePath() + " — the prefab's value is taken");
            }
        }
        pairs.forEach((mine, its) -> {
            CompoundTag wanted = ESReferences.remap(mine.serialize(), ids, componentIds);
            for (NbtPatch.Change change : NbtPatch.diff(its.serialize(), wanted)) {
                notKept.add(pathOf(ours) + ": " + mine.type() + " · " + change.describePath() + " — the prefab's value is taken");
            }
        });
    }

    // ---- ReplacePrefabAssetOfPrefabInstance ----

    static ConversionResult replace(ESObject instanceRoot, ResourceLocation prefab, PrefabReplacingSettings settings,
                                    PrefabBaker.Templates templates) {
        Occurrence occurrence = Occurrence.of(instanceRoot);
        if (occurrence == null || occurrence.root != instanceRoot) {
            return ConversionResult.refusal("'" + instanceRoot.name() + "' is not the top of a nested prefab");
        }
        if (instanceRoot.parent() == null) {
            // Unity refuses a variant's root in Prefab Mode
            return ConversionResult.refusal("'" + instanceRoot.name() + "' is the root of the prefab being edited, "
                    + "which is a variant of " + occurrence.handle.prefab() + "; what it is a variant of is not replaced");
        }
        if (occurrence.handle.prefab().equals(prefab)) {
            return new ConversionResult(instanceRoot, null, null, List.of());
        }
        UUID instance = occurrence.handle.instance();
        PrefabBaker baker = new PrefabBaker(templates);
        // same instance id: the occurrence keeps its identity
        ESObject placed = baker.place(PrefabInstanceRecord.of(prefab, instance));
        ESObject target = templates.template(prefab);
        if (placed == null || target == null) {
            return ConversionResult.refusal(prefab + " cannot be read");
        }
        ESObject from = baker.read(new PrefabWriter().writeDetached(instanceRoot));
        Occurrence old = Occurrence.of(from);
        if (old == null) {
            return ConversionResult.refusal(occurrence.handle.prefab() + " cannot be read");
        }
        PrefabConversion conversion = new PrefabConversion(prefab, placed, from, false);
        // pair the two prefabs by their own names, so an occurrence's renames do not break pairing
        NameMatch match = NameMatch.of(old.template, target, settings.objectMatchMode(), object -> true);
        conversion.noteAmbiguities(match);
        boolean keepValues = !settings.clears(PrefabOverridesOption.CLEAR_NON_DEFAULT_PROPERTY_OVERRIDES);

        Map<ESObject, ESObject> live = new LinkedHashMap<>();   // old occurrence's object → new one's
        Map<ESObject, Map<ESComponent, ESComponent>> components = new IdentityHashMap<>();
        Set<ESComponent> removedThere = Collections.newSetFromMap(new IdentityHashMap<>());
        match.pairs.forEach((source, now) -> {
            ESObject theirs = placed.findByUuid(PrefabBaker.xor(instance, now.uuid()));
            if (theirs == null) {
                return;   // already left out with an ancestor
            }
            ESObject ours = old.liveOf(source.uuid());
            if (ours == null) {
                if (!settings.clears(PrefabOverridesOption.CLEAR_REMOVED_OBJECTS)) {
                    conversion.removed.add(conversion.pathOf(theirs));
                    theirs.setParent(null, false);
                }
                return;
            }
            live.put(ours, theirs);
            Map<ESComponent, ESComponent> pairs = new IdentityHashMap<>();
            NameMatch.components(source, now).forEach((sourceComponent, nowComponent) -> {
                ESComponent mine = Occurrence.component(ours, sourceComponent.id());
                ESComponent its = Occurrence.component(theirs, nowComponent.id());
                if (its == null) {
                    return;
                }
                if (mine != null) {
                    pairs.put(mine, its);
                } else if (!settings.clears(PrefabOverridesOption.CLEAR_REMOVED_COMPONENTS)) {
                    removedThere.add(its);
                }
            });
            components.put(ours, pairs);
            conversion.pair(ours, theirs, pairs);
        });
        live.forEach((ours, theirs) -> {
            ESObject source = old.sourceOf(ours);
            // only what the occurrence changed; the rest is the new prefab's
            List<List<String>> own = new ArrayList<>();
            for (NbtPatch.Change change : NbtPatch.diff(source.ownProperties(), ours.ownProperties())) {
                if (keepValues && ours != from) {
                    own.add(change.path());
                }
            }
            if (ours == from) {
                // default overrides: the top keeps where it stood regardless
                own.add(List.of("t"));
                own.add(List.of("r"));
                if (!settings.changeRootNameToAssetName()) {
                    own.add(List.of("name"));
                }
                if (keepValues) {
                    for (NbtPatch.Change change : NbtPatch.diff(source.ownProperties(), ours.ownProperties())) {
                        String key = change.path().isEmpty() ? "" : change.path().getFirst();
                        if (!PrefabUtility.DEFAULT_OVERRIDE_KEYS.contains(key)) {
                            own.add(change.path());
                        }
                    }
                }
            }
            if (!own.isEmpty()) {
                CompoundTag theirsOwn = theirs.ownProperties();
                theirs.applyOwnProperties(NbtPatch.apply(theirsOwn,
                        PrefabUtility.changesUnder(theirsOwn, ours.ownProperties(), own)).tag());
            }
            Map<ESComponent, ESComponent> pairs = components.get(ours);
            conversion.carryComponents(ours, theirs, pairs,
                    mine -> keepValues ? pathsOf(NbtPatch.diff(old.pristine(Occurrence.component(source, mine.id())),
                            mine.serialize())) : List.of(),
                    mine -> Occurrence.component(source, mine.id()) != null,
                    !settings.clears(PrefabOverridesOption.CLEAR_ADDED_COMPONENTS), removedThere::contains, false);
        });
        // components added to an old-prefab object with no pair are lost; say so
        for (ESObject gone : match.fromOnly) {
            gone.forEachInSubtree(source -> {
                ESObject ours = old.liveOf(source.uuid());
                if (ours == null) {
                    return;
                }
                for (ESComponent mine : ours.components()) {
                    if (Occurrence.component(source, mine.id()) == null) {
                        conversion.notKept.add(conversion.pathOf(ours) + ": " + mine.type() + " — added by the occurrence, and "
                                + prefab + " has no '" + source.name() + "' to put it on");
                    }
                }
            });
        }
        // Unity deletes no property override: those without a counterpart stay, unused
        if (keepValues) {
            conversion.keepUnused(old, match, live, placed);
        }
        if (!settings.clears(PrefabOverridesOption.CLEAR_ADDED_OBJECTS)) {
            conversion.moveAdded(old, live);
        }
        return conversion.finish(instanceRoot, settings.logInfo());
    }

    /**
     * Keeps as unused, by their old source ids: what the old occurrence already could not apply, and each
     * of its changes to something the new prefab has no pair for.
     */
    private void keepUnused(Occurrence old, NameMatch match, Map<ESObject, ESObject> live, ESObject newTop) {
        PrefabInstanceHandle handle = newTop.prefabLink().instance();
        PrefabInstanceHandle.Unused already = old.handle.unused();
        already.modified().forEach(handle::addUnused);
        already.removedObjects().forEach(handle::addUnusedRemovedObject);
        already.removedComponents().forEach(handle::addUnusedRemovedComponent);
        already.addedComponents().forEach(handle::addUnused);
        already.addedObjects().forEach(handle::addUnused);
        int kept = already.modified().size() + already.removedObjects().size() + already.removedComponents().size()
                + already.addedComponents().size() + already.addedObjects().size();
        if (kept > 0) {
            notKept.add(kept + " override(s) the old occurrence could not apply either — kept as unused");
        }
        Set<UUID> pairedSources = new java.util.HashSet<>();
        match.pairs.keySet().forEach(source -> pairedSources.add(source.uuid()));
        for (PrefabInstanceRecord.Modification modification : PrefabWriter.recordOf(old.handle).modified()) {
            if (already.modified().contains(modification)) {
                continue;
            }
            UUID target = modification.target();
            boolean onAPair = pairedSources.contains(target);
            if (onAPair && modification.component() != null) {
                ESObject ours = old.liveOf(target);
                ESComponent mine = ours == null ? null : Occurrence.component(ours, modification.component());
                ESObject theirs = ours == null ? null : live.get(ours);
                onAPair = mine != null && theirs != null
                        && componentIds.getOrDefault(ours.uuid(), Map.of()).containsKey(mine.id());
            }
            if (!onAPair) {
                handle.addUnused(modification);
                ESObject ours = old.liveOf(target);
                notKept.add((ours != null ? pathOf(ours) : String.valueOf(target)) + " — " + prefab
                        + " has nothing it could be carried to; kept as an unused override");
            }
        }
    }

    /** Moves the occurrence's added objects under their parent's pair, or under the new top when there is none (as Unity). */
    private void moveAdded(Occurrence old, Map<ESObject, ESObject> live) {
        List<ESObject> tops = new ArrayList<>();
        from.forEachInSubtree(object -> {
            if (old.isAddedTop(object)) {
                tops.add(object);
            }
        });
        for (ESObject top : tops) {
            ESObject theirs = live.get(top.parent());
            added.add(pathOf(top) + (theirs == null ? " (under the top: " + prefab + " has no '" + top.parent().name() + "')" : ""));
            ESObject parent = theirs != null ? theirs : placed;
            top.setParent(null, false);
            parent.addChild(top);
            carriedObjects.add(top);
        }
    }

    private static List<List<String>> pathsOf(List<NbtPatch.Change> changes) {
        List<List<String>> paths = new ArrayList<>(changes.size());
        for (NbtPatch.Change change : changes) {
            paths.add(change.path());
        }
        return paths;
    }

    // ---- shared steps ----

    private void noteAmbiguities(NameMatch match) {
        for (NameMatch.Ambiguity ambiguity : match.ambiguous) {
            ambiguous.add(pathOf(ambiguity.parent()) + "/" + ambiguity.name() + " — " + ambiguity.here()
                    + " here, " + ambiguity.there() + " in " + prefab);
        }
    }

    private void pair(ESObject ours, ESObject theirs, Map<ESComponent, ESComponent> components) {
        paired++;
        ids.put(ours.uuid(), theirs.uuid());
        Map<UUID, UUID> byId = new HashMap<>();
        components.forEach((mine, its) -> byId.put(mine.id(), its.id()));
        componentIds.put(ours.uuid(), byId);
    }

    /** Which paths of a paired component to carry over; null for all, empty for none. */
    @FunctionalInterface
    private interface Carried {
        @Nullable
        List<List<String>> pathsOf(ESComponent mine);
    }

    /**
     * Carries {@code ours}'s components onto {@code theirs}: paired data per {@code carried}; unpaired ones
     * of the tree's own (not {@code fromTheOldPrefab}) added after their nearest paired predecessor when
     * {@code keepAdded}; theirs that {@code leaveOut} names removed.
     *
     * @param checkOrder report lost component order (a plain tree's order is its own; an occurrence's is its prefab's)
     */
    private void carryComponents(ESObject ours, ESObject theirs, Map<ESComponent, ESComponent> pairs, Carried carried,
                                 Predicate<ESComponent> fromTheOldPrefab, boolean keepAdded,
                                 Predicate<ESComponent> leaveOut, boolean checkOrder) {
        List<ESComponent> sources = new ArrayList<>(theirs.components());
        // removals first: an added one may replace a removed one of a single-instance kind
        for (ESComponent its : sources) {
            if (leaveOut.test(its)) {
                removedComponents.add(pathOf(ours) + ": " + its.type());
                theirs.removeComponent(its);
            }
        }
        ESComponent anchor = null;
        int last = -1;
        boolean inOrder = true;
        for (ESComponent mine : List.copyOf(ours.components())) {
            ESComponent its = pairs.get(mine);
            if (its != null) {
                List<List<String>> paths = carried.pathsOf(mine);
                if (paths == null) {
                    its.deserialize(mine.serialize());
                } else if (!paths.isEmpty()) {
                    // compare in the new occurrence's ids
                    CompoundTag now = its.serialize();
                    CompoundTag wanted = ESReferences.remap(mine.serialize(), ids, componentIds);
                    its.deserialize(NbtPatch.apply(now, PrefabUtility.changesUnder(now, wanted, paths)).tag());
                }
                int at = sources.indexOf(its);
                inOrder &= at > last;
                last = at;
                anchor = its;
                continue;
            }
            if (fromTheOldPrefab.test(mine)) {
                continue;   // no pair in the new prefab: its changes stay unused
            }
            if (!keepAdded) {
                notKept.add(pathOf(ours) + ": " + mine.type() + " — the prefab's object has none, and unmatched "
                        + "components are not kept");
                continue;
            }
            CompoundTag envelope = ESObject.writeComponent(mine);
            if (Occurrence.component(theirs, mine.id()) != null) {
                // component ids are only unique per object: give the added one a fresh id and re-point to it
                UUID fresh = UUID.randomUUID();
                envelope.putString("id", fresh.toString());
                componentIds.computeIfAbsent(ours.uuid(), key -> new HashMap<>()).put(mine.id(), fresh);
            }
            ESComponent copy = ESObject.readComponent(envelope, theirs.uuid(), 0);
            String refusal = theirs.addRefusalReason(copy);
            if (refusal != null) {
                notKept.add(pathOf(ours) + ": " + mine.type() + " — the prefab's object cannot take it: " + refusal);
                continue;
            }
            theirs.addComponent(copy);
            theirs.setComponentIndex(copy, anchor == null ? 0 : theirs.components().indexOf(anchor) + 1);
            anchor = copy;
            carriedComponents.add(copy);
            addedComponents.add(pathOf(ours) + ": " + mine.type());
        }
        if (checkOrder && !inOrder) {
            orderNotKept.add(pathOf(ours) + " (components)");
        }
    }

    private boolean isCarried(ESComponent component) {
        for (ESComponent carried : carriedComponents) {
            if (carried == component) {
                return true;
            }
        }
        return false;
    }

    private void checkChildOrder(ESObject ours, Map<ESObject, ESObject> pairs) {
        int last = -1;
        ESObject theirs = pairs.get(ours);
        for (ESObject child : ours.childObjects()) {
            ESObject its = pairs.get(child);
            if (its == null || its.parent() != theirs) {
                continue;
            }
            if (its.siblingIndex() < last) {
                orderNotKept.add(pathOf(ours) + " (children)");
                return;
            }
            last = its.siblingIndex();
        }
    }

    /** Reports an object paired under a different parent (by-name matching): it stays where the prefab has it. */
    private void checkPlace(ESObject ours, ESObject theirs, Map<ESObject, ESObject> pairs) {
        if (ours == from || ours.parent() == null) {
            return;
        }
        ESObject parentThere = pairs.get(ours.parent());
        if (parentThere != theirs.parent()) {
            orderNotKept.add(pathOf(ours) + " — the prefab has it under '"
                    + (theirs.parent() == null ? "?" : theirs.parent().name()) + "', so that is where it is");
        }
    }

    /**
     * Moves each unpaired tree object hanging off a paired one under that pair, after its nearest paired
     * sibling; or reports it left behind when {@code keep} is off. Paired objects inside it stay behind.
     */
    private void moveExtras(NameMatch match, boolean keep) {
        Set<ESObject> extras = Collections.newSetFromMap(new IdentityHashMap<>());
        extras.addAll(match.fromOnly);
        List<Map.Entry<ESObject, ESObject>> pairs = new ArrayList<>(match.pairs.entrySet());
        for (Map.Entry<ESObject, ESObject> pair : pairs) {
            ESObject ours = pair.getKey();
            ESObject theirs = pair.getValue();
            ESObject anchor = null;
            for (ESObject child : List.copyOf(ours.childObjects())) {
                ESObject its = match.pairs.get(child);
                if (its != null) {
                    if (its.parent() == theirs) {
                        anchor = its;
                    }
                    continue;
                }
                if (!extras.contains(child)) {
                    continue;
                }
                if (!keep) {
                    notKept.add(pathOf(child) + " — the prefab has no such object, and unmatched objects are not kept");
                    continue;
                }
                added.add(pathOf(child));
                List<ESObject> pairedInside = new ArrayList<>();
                child.forEachInSubtree(inside -> {
                    if (inside != child && match.pairs.containsKey(inside)) {
                        pairedInside.add(inside);
                    }
                });
                pairedInside.forEach(inside -> inside.setParent(null, false));
                child.setParent(null, false);
                theirs.addChild(child);
                child.setSiblingIndex(anchor == null ? 0 : anchor.siblingIndex() + 1);
                anchor = child;
                carriedObjects.add(child);
            }
        }
    }

    private boolean holdsAPair(ESObject object, NameMatch match) {
        Set<ESObject> theirs = Collections.newSetFromMap(new IdentityHashMap<>());
        theirs.addAll(match.pairs.values());
        boolean[] found = {false};
        object.forEachInSubtree(inside -> found[0] |= theirs.contains(inside));
        return found[0];
    }

    /** Re-points references to the tree's objects (in the occurrence and the rest of the document) and swaps the occurrence in. */
    private ConversionResult finish(ESObject original, boolean log) {
        if (repointEverything) {
            placed.forEachInSubtree(object -> repoint(object.components(), null));
        } else {
            repoint(carriedComponents, null);
            carriedObjects.forEach(top -> top.forEachInSubtree(object -> repoint(object.components(), null)));
        }
        List<ConversionResult.Repointed> repointed = new ArrayList<>();
        ESObject document = original;
        while (document.parent() != null) {
            document = document.parent();
        }
        if (document != original) {
            document.forEachInSubtree(object -> {
                if (object != original && !object.isDescendantOf(original)) {
                    repoint(object.components(), repointed);
                }
            });
            ESObject parent = original.parent();
            int index = original.siblingIndex();
            original.setParent(null, false);
            parent.addChild(placed);
            placed.setSiblingIndex(index);
        }
        List<String> overridden = new ArrayList<>();
        PrefabOverrides now = PrefabOverrides.of(placed);
        for (PrefabInstanceRecord.Modification modification : now.record().modified()) {
            if (now.isDefaultOverride(modification) || now.isUnused(modification)) {
                continue;
            }
            ESObject object = now.liveObject(modification.target());
            ESComponent component = object == null || modification.component() == null ? null
                    : Occurrence.component(object, modification.component());
            overridden.add((object == null ? "?" : pathOf(object)) + ": " + (component == null ? "object" : component.type())
                    + " · " + modification.change().describePath());
        }
        ConversionReport report = new ConversionReport(prefab, paired, overridden.size(), overridden, added, removed,
                addedComponents, removedComponents, appeared, ambiguous, orderNotKept, notKept);
        if (log) {
            EntityStudio.LOGGER.info("[es] '{}' is {}", original.name(), report.describe());
        }
        return new ConversionResult(placed, null, report, List.copyOf(repointed));
    }

    private void repoint(List<ESComponent> components, @Nullable List<ConversionResult.Repointed> before) {
        for (ESComponent component : List.copyOf(components)) {
            CompoundTag data = component.serialize();
            CompoundTag remapped = ESReferences.remap(data, ids, componentIds);
            if (!remapped.equals(data)) {
                if (before != null && component.owner() != null) {
                    before.add(new ConversionResult.Repointed(component.owner(), component.id(), data, remapped));
                }
                component.deserialize(remapped);
            }
        }
    }

    /** Slash path from the top of {@code object}'s tree ({@link #from} or {@link #placed}). */
    private String pathOf(ESObject object) {
        List<String> names = new ArrayList<>();
        for (ESObject at = object; at != null; at = at.parent()) {
            names.add(at.name());
            if (at == from || at == placed) {
                break;
            }
        }
        Collections.reverse(names);
        return String.join("/", names);
    }
}
