package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Pairs one tree's objects with another's by an {@link ObjectMatchMode}; the tops always pair. By
 * hierarchy, the n-th child of a name pairs with the n-th of that name under the paired parent (the same
 * scheme {@code ImportedIds} uses).
 */
final class NameMatch {

    /** A name carried by several objects: under {@code parent} (by hierarchy) or anywhere (by name). */
    record Ambiguity(ESObject parent, String name, int here, int there) {}

    /** from → to, in {@code from}'s order */
    final Map<ESObject, ESObject> pairs = new LinkedHashMap<>();
    /** unpaired objects of {@code from} whose parent is paired */
    final List<ESObject> fromOnly = new ArrayList<>();
    /** the same for {@code to} */
    final List<ESObject> toOnly = new ArrayList<>();

    final List<Ambiguity> ambiguous = new ArrayList<>();

    private NameMatch() {}

    /** @param takesPart which of {@code from}'s objects may pair; one that may not stays unpaired with its subtree */
    static NameMatch of(ESObject from, ESObject to, ObjectMatchMode mode, Predicate<ESObject> takesPart) {
        NameMatch match = new NameMatch();
        Map<ESObject, ESObject> found = new IdentityHashMap<>();
        found.put(from, to);
        switch (mode) {
            case BY_HIERARCHY -> match.byHierarchy(from, to, takesPart, found);
            case BY_NAME -> match.byName(from, to, takesPart, found);
            case NO_MATCHING_PERFORMED -> {}
        }
        from.forEachInSubtree(object -> {
            ESObject partner = found.get(object);
            if (partner != null) {
                match.pairs.put(object, partner);
            } else if (object.parent() != null && found.containsKey(object.parent())) {
                match.fromOnly.add(object);
            }
        });
        Map<ESObject, Boolean> taken = new IdentityHashMap<>();
        found.values().forEach(partner -> taken.put(partner, true));
        to.forEachInSubtree(object -> {
            if (!taken.containsKey(object) && object.parent() != null && taken.containsKey(object.parent())) {
                match.toOnly.add(object);
            }
        });
        return match;
    }

    private void byHierarchy(ESObject from, ESObject to, Predicate<ESObject> takesPart, Map<ESObject, ESObject> found) {
        Map<String, List<ESObject>> theirs = byName(to.childObjects(), object -> true);
        Map<String, List<ESObject>> ours = byName(from.childObjects(), takesPart);
        for (Map.Entry<String, List<ESObject>> entry : ours.entrySet()) {
            List<ESObject> there = theirs.getOrDefault(entry.getKey(), List.of());
            if (entry.getValue().size() > 1 || there.size() > 1) {
                ambiguous.add(
                        new Ambiguity(from, entry.getKey(), entry.getValue().size(), there.size()));
            }
        }
        for (Map.Entry<String, List<ESObject>> entry : ours.entrySet()) {
            List<ESObject> there = theirs.getOrDefault(entry.getKey(), List.of());
            List<ESObject> here = entry.getValue();
            for (int i = 0; i < here.size() && i < there.size(); i++) {
                found.put(here.get(i), there.get(i));
                byHierarchy(here.get(i), there.get(i), takesPart, found);
            }
        }
    }

    private void byName(ESObject from, ESObject to, Predicate<ESObject> takesPart, Map<ESObject, ESObject> found) {
        Map<String, List<ESObject>> ours = new LinkedHashMap<>();
        collect(from, takesPart, ours);
        Map<String, List<ESObject>> theirs = new LinkedHashMap<>();
        collect(to, object -> true, theirs);
        for (Map.Entry<String, List<ESObject>> entry : ours.entrySet()) {
            List<ESObject> there = theirs.get(entry.getKey());
            if (there == null) {
                continue;
            }
            if (entry.getValue().size() > 1 || there.size() > 1) {
                ambiguous.add(
                        new Ambiguity(from, entry.getKey(), entry.getValue().size(), there.size()));
                continue; // Unity: "the match cannot be performed"
            }
            found.put(entry.getValue().getFirst(), there.getFirst());
        }
    }

    /** Every object below {@code top} by name, not descending into objects that do not take part. */
    private static void collect(ESObject top, Predicate<ESObject> takesPart, Map<String, List<ESObject>> into) {
        for (ESObject child : top.childObjects()) {
            if (takesPart.test(child)) {
                into.computeIfAbsent(child.name(), name -> new ArrayList<>()).add(child);
                collect(child, takesPart, into);
            }
        }
    }

    private static Map<String, List<ESObject>> byName(List<ESObject> children, Predicate<ESObject> takesPart) {
        Map<String, List<ESObject>> byName = new LinkedHashMap<>();
        for (ESObject child : children) {
            if (takesPart.test(child)) {
                byName.computeIfAbsent(child.name(), name -> new ArrayList<>()).add(child);
            }
        }
        return byName;
    }

    /** Pairs components by id first (unpacked/copied objects keep them), then the rest by kind and order. */
    static Map<ESComponent, ESComponent> components(ESObject from, ESObject to) {
        Map<ESComponent, ESComponent> pairs = new IdentityHashMap<>();
        Set<ESComponent> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ESComponent component : from.components()) {
            for (ESComponent candidate : to.components()) {
                if (!taken.contains(candidate)
                        && candidate.id().equals(component.id())
                        && candidate.type().equals(component.type())) {
                    pairs.put(component, candidate);
                    taken.add(candidate);
                    break;
                }
            }
        }
        Map<String, List<ESComponent>> theirs = new LinkedHashMap<>();
        for (ESComponent component : to.components()) {
            if (!taken.contains(component)) {
                theirs.computeIfAbsent(component.type(), type -> new ArrayList<>())
                        .add(component);
            }
        }
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (ESComponent component : from.components()) {
            if (pairs.containsKey(component)) {
                continue;
            }
            int index = seen.merge(component.type(), 1, Integer::sum) - 1;
            List<ESComponent> there = theirs.getOrDefault(component.type(), List.of());
            if (index < there.size()) {
                pairs.put(component, there.get(index));
            }
        }
        return pairs;
    }
}
