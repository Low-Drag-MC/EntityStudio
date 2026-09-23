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
 * <b>A tree becoming an occurrence of a prefab</b> — Unity's {@code ConvertToPrefabInstance} and
 * {@code ReplacePrefabAssetOfPrefabInstance} with their settings (doc 42 §8). {@link PrefabUtility}
 * is the way in.
 *
 * <p>Both go the same way: a fresh occurrence of the prefab is placed, its objects are paired with
 * the tree's ({@link NameMatch}), and what the settings keep is carried onto the pairs. Whatever then
 * differs from the prefab is an override, worked out by {@link PrefabWriter} as for any occurrence —
 * nothing here decides what an override is. Every reference to one of the tree's objects, inside what
 * is carried over or anywhere else in the document, is re-pointed at its pair.
 *
 * <p>The tree itself is not touched: the work is done on a copy, and the caller swaps the new
 * occurrence in — and can swap the old tree back.
 */
final class PrefabConversion {

    private final ResourceLocation prefab;
    /** the new occurrence */
    private final ESObject placed;
    /** the copy of the tree being carried over; paths in the report are named from its top */
    private final ESObject from;
    /**
     * Whether everything in the new occurrence is re-pointed at the end, or only what was carried over
     * from the tree. A converted tree's ids are its own, which the prefab's data never names; a replaced
     * occurrence's ids are derived from the old prefab's, and the new prefab may share some of those
     * (one saved as a copy of the other) — its own data must not be read as naming the old one's.
     */
    private final boolean repointEverything;
    /** what was carried over and still names the tree's objects, when not everything is re-pointed */
    private final List<ESComponent> carriedComponents = new ArrayList<>();
    private final List<ESObject> carriedObjects = new ArrayList<>();
    /** an object of the tree's → the id of its pair */
    private final Map<UUID, UUID> ids = new HashMap<>();
    /** per object of the tree's (by its id), its components' ids → their pairs' */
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

    /** See {@link PrefabUtility#convertToPrefabInstance}. */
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
        // a copy that keeps ids and nested prefabs: the tree stays whole, for an undo to put back
        ESObject from = baker.read(new PrefabWriter().writeDetached(plain));
        // an object of a prefab nested in the tree is not the tree's to pair: it goes over with its
        // occurrence, which keeps its link (Unity unpacks it first instead — see doc 42 §10)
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
                    // the prefab's values — but where the tree stood is its own, as in Unity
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
                // Unity: what the tree did not have appears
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

    /** With the prefab's values taken, each of the tree's that differs is not kept — said, value by value. */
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

    /** See {@link PrefabUtility#replacePrefabAssetOfPrefabInstance}. */
    static ConversionResult replace(ESObject instanceRoot, ResourceLocation prefab, PrefabReplacingSettings settings,
                                    PrefabBaker.Templates templates) {
        Occurrence occurrence = Occurrence.of(instanceRoot);
        if (occurrence == null || occurrence.root != instanceRoot) {
            return ConversionResult.refusal("'" + instanceRoot.name() + "' is not the top of a nested prefab");
        }
        if (instanceRoot.parent() == null) {
            // Unity refuses a variant's root in Prefab Mode: the variant would stop being one of its base
            return ConversionResult.refusal("'" + instanceRoot.name() + "' is the root of the prefab being edited, "
                    + "which is a variant of " + occurrence.handle.prefab() + "; what it is a variant of is not replaced");
        }
        if (occurrence.handle.prefab().equals(prefab)) {
            return new ConversionResult(instanceRoot, null, null, List.of());   // Unity: the same asset changes nothing
        }
        UUID instance = occurrence.handle.instance();
        PrefabBaker baker = new PrefabBaker(templates);
        // the same occurrence, of another prefab: it keeps its identity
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
        // the two prefabs' objects paired by the names they have there: an occurrence renaming one of
        // them does not make it another object
        NameMatch match = NameMatch.of(old.template, target, settings.objectMatchMode(), object -> true);
        conversion.noteAmbiguities(match);
        boolean keepValues = !settings.clears(PrefabOverridesOption.CLEAR_NON_DEFAULT_PROPERTY_OVERRIDES);

        Map<ESObject, ESObject> live = new LinkedHashMap<>();   // the old occurrence's object → the new one's
        Map<ESObject, Map<ESComponent, ESComponent>> components = new IdentityHashMap<>();
        Set<ESComponent> removedThere = Collections.newSetFromMap(new IdentityHashMap<>());
        match.pairs.forEach((source, now) -> {
            ESObject theirs = placed.findByUuid(PrefabBaker.xor(instance, now.uuid()));
            if (theirs == null) {
                return;   // left out already, with an object above it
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
                    removedThere.add(its);   // the occurrence took it off
                }
            });
            components.put(ours, pairs);
            conversion.pair(ours, theirs, pairs);
        });
        live.forEach((ours, theirs) -> {
            ESObject source = old.sourceOf(ours);
            // only what the occurrence changes: everything else is the new prefab's to say
            List<List<String>> own = new ArrayList<>();
            for (NbtPatch.Change change : NbtPatch.diff(source.ownProperties(), ours.ownProperties())) {
                if (keepValues && ours != from) {
                    own.add(change.path());
                }
            }
            if (ours == from) {
                // the top's place and name are every occurrence's own (Unity's default overrides): where it
                // stood it stays, whether or not that differed from the old prefab's root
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
        // an object of the old prefab's the new one has no pair for: what the occurrence added to it goes
        // with it, and is said to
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
        // what the occurrence changed about something the new prefab does not have stays, unused — Unity
        // deletes no property override from what is saved
        if (keepValues) {
            conversion.keepUnused(old, match, live, placed);
        }
        if (!settings.clears(PrefabOverridesOption.CLEAR_ADDED_OBJECTS)) {
            conversion.moveAdded(old, live);
        }
        return conversion.finish(instanceRoot, settings.logInfo());
    }

    /**
     * On the new occurrence, kept as unused — named by their old source ids, which the new prefab does
     * not have: everything the old occurrence could not apply already, of every kind, and each of its
     * changes to something the new prefab has no pair for.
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

    /**
     * What the occurrence added under each of its objects, moved over under the pair — or, for an
     * object the new prefab has no pair for, under the new top, as Unity does.
     */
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

    // ---- the shared steps ----

    private void noteAmbiguities(NameMatch match) {
        for (NameMatch.Ambiguity ambiguity : match.ambiguous) {
            ambiguous.add(pathOf(ambiguity.parent()) + "/" + ambiguity.name() + " — " + ambiguity.here()
                    + " here, " + ambiguity.there() + " in " + prefab);
        }
    }

    /** Remembers a pair: references to {@code ours}, and to its paired components, go to {@code theirs} and its. */
    private void pair(ESObject ours, ESObject theirs, Map<ESComponent, ESComponent> components) {
        paired++;
        ids.put(ours.uuid(), theirs.uuid());
        Map<UUID, UUID> byId = new HashMap<>();
        components.forEach((mine, its) -> byId.put(mine.id(), its.id()));
        componentIds.put(ours.uuid(), byId);
    }

    /** Which paths of a paired component of ours to carry over; null for all of it, empty for none. */
    @FunctionalInterface
    private interface Carried {
        @Nullable
        List<List<String>> pathsOf(ESComponent mine);
    }

    /**
     * {@code ours}'s components onto {@code theirs}: a paired one's data (all of it, or the paths
     * {@code carried} says); one without a pair that is the tree's own — not {@code fromTheOldPrefab}
     * — added after the nearest one before it that has one, when {@code keepAdded}; and each of
     * theirs {@code leaveOut} says the tree did not have, taken off.
     *
     * @param checkOrder whether the tree's order of the paired ones is the tree's own to lose — for a
     *                   plain tree it is; an occurrence's order was its prefab's
     */
    private void carryComponents(ESObject ours, ESObject theirs, Map<ESComponent, ESComponent> pairs, Carried carried,
                                 Predicate<ESComponent> fromTheOldPrefab, boolean keepAdded,
                                 Predicate<ESComponent> leaveOut, boolean checkOrder) {
        List<ESComponent> sources = new ArrayList<>(theirs.components());
        // what the tree did not have goes first: one of the tree's own may be what took its place, and
        // an object refuses a second of a kind that allows one — an animation blueprint where the
        // import put an animation component is exactly that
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
                    // references re-pointed first, so the comparison is in the new occurrence's ids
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
                continue;   // the old prefab's, which the new one has no pair for: what it changed stays unused
            }
            if (!keepAdded) {
                notKept.add(pathOf(ours) + ": " + mine.type() + " — the prefab's object has none, and unmatched "
                        + "components are not kept");
                continue;
            }
            CompoundTag envelope = ESObject.writeComponent(mine);
            if (Occurrence.component(theirs, mine.id()) != null) {
                // a component id is only unique on its object, and the prefab's already has this one: the
                // added one answers to another, and references to it follow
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

    /**
     * An object found under another parent than the one the prefab has it under — only matching by
     * name finds one — is where the prefab has it now: an occurrence cannot move its prefab's objects.
     */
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
     * Every object of the tree without a pair, hanging off one with a pair: moved, whole, under that
     * one's pair — after the pair of the nearest child before it that is also there, so it keeps its
     * place among the prefab's — or, when {@code keep} is off, left behind. A paired object somewhere
     * inside one (only when matching by name) does not go with it: its pair has what it said.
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

    /** Whether any object under {@code object} (of the prefab's side) is a pair of the tree's. */
    private boolean holdsAPair(ESObject object, NameMatch match) {
        Set<ESObject> theirs = Collections.newSetFromMap(new IdentityHashMap<>());
        theirs.addAll(match.pairs.values());
        boolean[] found = {false};
        object.forEachInSubtree(inside -> found[0] |= theirs.contains(inside));
        return found[0];
    }

    /**
     * Every reference to one of the tree's objects re-pointed at its pair — in what the new occurrence
     * took from the tree, and in the rest of the document around the tree — and the occurrence put
     * where the tree was.
     */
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

    /** Names from the top of whichever tree {@code object} is in, down to it. */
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
