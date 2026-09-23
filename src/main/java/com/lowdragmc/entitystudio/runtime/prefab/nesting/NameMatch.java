package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * <b>Which object of one tree is which object of another</b> — how the objects of a tree are found
 * again in a prefab it becomes an occurrence of (doc 42 §8), by one of Unity's
 * {@link ObjectMatchMode}s. The two tops are always each other.
 *
 * <p>By hierarchy, an object is found by its whole name path: under a pair, the n-th child of a name
 * on one side with the n-th of that name on the other, and nothing under an object without a partner.
 * That is what an import gives ids by ({@code ImportedIds}), so a tree once copied from a model finds
 * the model's objects again however they were reordered, and a renamed one is simply not found. By
 * name, where an object hangs is not asked at all, and a name more than one object carries finds
 * nothing.
 */
final class NameMatch {

    /**
     * {@code name} is carried by more than one object on one side or the other: under {@code parent}
     * (of the {@code from} side) when matching by hierarchy, anywhere when by name.
     */
    record Ambiguity(ESObject parent, String name, int here, int there) {
    }

    /** from → to, for every pair, in {@code from}'s order from the top down */
    final Map<ESObject, ESObject> pairs = new LinkedHashMap<>();
    /** every object of {@code from} without a partner whose parent has one — each goes with what is under it */
    final List<ESObject> fromOnly = new ArrayList<>();
    /** the same for {@code to} */
    final List<ESObject> toOnly = new ArrayList<>();
    final List<Ambiguity> ambiguous = new ArrayList<>();

    private NameMatch() {
    }

    /**
     * Pairs {@code from}'s objects with {@code to}'s.
     *
     * @param takesPart which objects of {@code from} may be paired at all; one that may not is left
     *                  unpaired, and so is everything under it
     */
    static NameMatch of(ESObject from, ESObject to, ObjectMatchMode mode, Predicate<ESObject> takesPart) {
        NameMatch match = new NameMatch();
        Map<ESObject, ESObject> found = new IdentityHashMap<>();
        found.put(from, to);
        switch (mode) {
            case BY_HIERARCHY -> match.byHierarchy(from, to, takesPart, found);
            case BY_NAME -> match.byName(from, to, takesPart, found);
            case NO_MATCHING_PERFORMED -> {
            }
        }
        // in from's order, and the unpaired ones hanging off a pair, on both sides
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
                ambiguous.add(new Ambiguity(from, entry.getKey(), entry.getValue().size(), there.size()));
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
                ambiguous.add(new Ambiguity(from, entry.getKey(), entry.getValue().size(), there.size()));
                continue;   // Unity: "the match cannot be performed"
            }
            found.put(entry.getValue().getFirst(), there.getFirst());
        }
    }

    /** Every object below {@code top} by name — not below one that does not take part. */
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

    /**
     * {@code from}'s components paired with {@code to}'s. First by id, where one of the tree's still
     * has the prefab's id — an object unpacked from it, or copied out of it, keeps its components' ids,
     * and pairing those by place could pair a second one of a kind with the first. Then the rest by
     * kind, the n-th left of a kind with the n-th left of that kind: the components of an object are
     * not named, and a kind that allows only one is the usual case, where this is exact.
     */
    static Map<ESComponent, ESComponent> components(ESObject from, ESObject to) {
        Map<ESComponent, ESComponent> pairs = new IdentityHashMap<>();
        java.util.Set<ESComponent> taken = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (ESComponent component : from.components()) {
            for (ESComponent candidate : to.components()) {
                if (!taken.contains(candidate) && candidate.id().equals(component.id())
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
                theirs.computeIfAbsent(component.type(), type -> new ArrayList<>()).add(component);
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
