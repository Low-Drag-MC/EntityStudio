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
 * nothing here decides what an override is. Every reference to one of the tree's objects, inside the
 * tree or anywhere else in the document, is re-pointed at its pair.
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
    /** an object of the tree's → the id of its pair */
    private final Map<UUID, UUID> ids = new HashMap<>();
    /** per object of the tree's (by its id), its components' ids → their pairs' */
    private final Map<UUID, Map<UUID, UUID>> componentIds = new HashMap<>();

    private int paired;
    private final List<String> added = new ArrayList<>();
    private final List<String> removed = new ArrayList<>();
    private final List<String> addedComponents = new ArrayList<>();
    private final List<String> removedComponents = new ArrayList<>();
    private final List<String> ambiguous = new ArrayList<>();
    private final List<String> orderNotKept = new ArrayList<>();
    private final List<String> notKept = new ArrayList<>();

    private PrefabConversion(ResourceLocation prefab, ESObject placed, ESObject from) {
        this.prefab = prefab;
        this.placed = placed;
        this.from = from;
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
        PrefabConversion conversion = new PrefabConversion(prefab, placed, from);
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
            if (keepValues) {
                theirs.applyOwnProperties(ours.ownProperties());
            } else if (ours == from) {
                // the prefab's values — but where the tree stood is its own, as in Unity
                theirs.transform().localPosition().set(ours.transform().localPosition());
                theirs.transform().localRotation().set(ours.transform().localRotation());
                theirs.transform().localScale().set(ours.transform().localScale());
            }
            Map<ESComponent, ESComponent> pairs = components.get(ours);
            conversion.carryComponents(ours, theirs, pairs, mine -> keepValues ? null : List.of(), mine -> false,
                    settings.componentsNotMatchedBecomesOverride(),
                    its -> settings.prefabObjectsNotMatchedBecomesOverride() && !pairs.containsValue(its), true);
            conversion.checkChildOrder(ours, match.pairs);
        });
        placed.setName(settings.changeRootNameToAssetName() ? assetName : from.name());
        conversion.moveExtras(match, settings.objectsNotMatchedBecomesOverride());
        for (ESObject missing : match.toOnly) {
            if (!settings.prefabObjectsNotMatchedBecomesOverride()) {
                continue;   // Unity: what the tree did not have appears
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
            return new ConversionResult(instanceRoot, null, null, Map.of());   // Unity: the same asset changes nothing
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
        PrefabConversion conversion = new PrefabConversion(prefab, placed, from);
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
                boolean isDefault = ours == from && !change.path().isEmpty()
                        && PrefabUtility.DEFAULT_OVERRIDE_KEYS.contains(change.path().getFirst());
                boolean isName = ours == from && change.path().equals(List.of("name"));
                if ((keepValues || isDefault) && !(isName && settings.changeRootNameToAssetName())) {
                    own.add(change.path());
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
        // what the occurrence changed about something the new prefab does not have stays, unused — Unity
        // deletes no property override from what is saved; what it added there is lost
        if (keepValues) {
            conversion.keepUnused(old, match, live, placed);
        }
        if (!settings.clears(PrefabOverridesOption.CLEAR_ADDED_OBJECTS)) {
            conversion.moveAdded(old, live);
        }
        return conversion.finish(instanceRoot, settings.logInfo());
    }

    /**
     * The old occurrence's changes to things the new prefab has no pair for, kept on the new
     * occurrence as unused ones — named by their old source ids, which the new prefab does not have —
     * with whatever the old occurrence could not apply either.
     */
    private void keepUnused(Occurrence old, NameMatch match, Map<ESObject, ESObject> live, ESObject newTop) {
        PrefabInstanceHandle handle = newTop.prefabLink().instance();
        Set<UUID> pairedSources = new java.util.HashSet<>();
        match.pairs.keySet().forEach(source -> pairedSources.add(source.uuid()));
        for (PrefabInstanceRecord.Modification modification : PrefabWriter.recordOf(old.handle).modified()) {
            UUID target = modification.target();
            boolean onAPair = pairedSources.contains(target);
            if (onAPair && modification.component() != null) {
                ESObject ours = old.liveOf(target);
                ESComponent mine = ours == null ? null : Occurrence.component(ours, modification.component());
                ESObject theirs = ours == null ? null : live.get(ours);
                onAPair = mine != null && theirs != null;
                if (onAPair) {
                    Map<UUID, UUID> byId = componentIds.getOrDefault(ours.uuid(), Map.of());
                    onAPair = byId.containsKey(mine.id());
                }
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
            ESComponent copy = ESObject.readComponent(ESObject.writeComponent(mine), theirs.uuid(), 0);
            theirs.addComponent(copy);
            if (copy.owner() != theirs) {
                notKept.add(pathOf(ours) + ": " + mine.type() + " — the prefab's object cannot take another of its kind");
                continue;
            }
            theirs.setComponentIndex(copy, anchor == null ? 0 : theirs.components().indexOf(anchor) + 1);
            anchor = copy;
            addedComponents.add(pathOf(ours) + ": " + mine.type());
        }
        if (checkOrder && !inOrder) {
            orderNotKept.add(pathOf(ours) + " (components)");
        }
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
     * Every reference to one of the tree's objects re-pointed at its pair — in the new occurrence,
     * and in the rest of the document around the tree — and the occurrence put where the tree was.
     */
    private ConversionResult finish(ESObject original, boolean log) {
        placed.forEachInSubtree(object -> repoint(object, null));
        Map<ESComponent, CompoundTag> repointed = new IdentityHashMap<>();
        ESObject document = original;
        while (document.parent() != null) {
            document = document.parent();
        }
        if (document != original) {
            document.forEachInSubtree(object -> {
                if (object != original && !object.isDescendantOf(original)) {
                    repoint(object, repointed);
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
                addedComponents, removedComponents, ambiguous, orderNotKept, notKept);
        if (log) {
            EntityStudio.LOGGER.info("[es] '{}' is {}", original.name(), report.describe());
        }
        return new ConversionResult(placed, null, report, repointed);
    }

    private void repoint(ESObject object, @Nullable Map<ESComponent, CompoundTag> before) {
        for (ESComponent component : object.components()) {
            CompoundTag data = component.serialize();
            CompoundTag remapped = ESReferences.remap(data, ids, componentIds);
            if (!remapped.equals(data)) {
                if (before != null) {
                    before.put(component, data);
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
