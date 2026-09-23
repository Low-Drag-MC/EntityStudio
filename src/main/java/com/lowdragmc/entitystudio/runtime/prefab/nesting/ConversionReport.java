package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * <b>What making a tree an occurrence of a prefab found</b> — which of its objects the prefab has,
 * and what became of everything else (doc 42 §8). Meant to be read by a person before anything is
 * written, so every line names things by their path from the top.
 *
 * @param prefab            what the tree is now an occurrence of
 * @param paired            objects found in the prefab, the top included
 * @param overrides         values that differ from the prefab's and are overrides now — not counting the
 *                          top's name, position and rotation, which every occurrence has of its own
 * @param overridden        each of those, as {@code path: what · where in it}
 * @param added             objects the prefab does not have, added by the occurrence now
 * @param removed           objects of the prefab the tree did not have, left out by the occurrence now
 * @param addedComponents   {@code path: kind} of each component the prefab's object does not have
 * @param removedComponents {@code path: kind} of each component of the prefab's the object did not have
 * @param appeared          objects and {@code path: kind} components of the prefab's the tree did not have,
 *                          there now because the settings do not leave them out — as Unity's Reconnect does
 * @param ambiguous         names more than one sibling carries, on one side or both — paired in order,
 *                          which is right unless those very siblings were reordered
 * @param orderNotKept      objects whose children or components were in an order other than the
 *                          prefab's, or under another parent; an occurrence cannot reorder or move its
 *                          prefab's things, so the prefab's order and place is what it has
 * @param notKept           what could not be carried over, and why — an override of something the new
 *                          prefab does not have, a value of the tree's the settings take the prefab's for
 */
public record ConversionReport(ResourceLocation prefab, int paired, int overrides, List<String> overridden,
                               List<String> added, List<String> removed,
                               List<String> addedComponents, List<String> removedComponents, List<String> appeared,
                               List<String> ambiguous, List<String> orderNotKept, List<String> notKept) {

    public ConversionReport {
        overridden = List.copyOf(overridden);
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        addedComponents = List.copyOf(addedComponents);
        removedComponents = List.copyOf(removedComponents);
        appeared = List.copyOf(appeared);
        ambiguous = List.copyOf(ambiguous);
        orderNotKept = List.copyOf(orderNotKept);
        notKept = List.copyOf(notKept);
    }

    /** Whether everything was found where the prefab has it: nothing added, left out, new, guessed at or lost. */
    public boolean isExact() {
        return added.isEmpty() && removed.isEmpty() && addedComponents.isEmpty() && removedComponents.isEmpty()
                && appeared.isEmpty() && ambiguous.isEmpty() && orderNotKept.isEmpty() && notKept.isEmpty();
    }

    /** The report as lines of text, one heading per kind of finding that has any. */
    public String describe() {
        StringBuilder out = new StringBuilder();
        out.append("an occurrence of ").append(prefab).append(": ").append(paired).append(" object(s) found in it, ")
                .append(overrides).append(" value(s) of theirs differing from it\n");
        section(out, "values differing from it, kept as overrides", overridden);
        section(out, "added (the prefab does not have them)", added);
        section(out, "left out (the prefab has them, the tree did not)", removed);
        section(out, "components added", addedComponents);
        section(out, "components left out", removedComponents);
        section(out, "the prefab's, which the tree did not have — there now", appeared);
        section(out, "names more than one sibling has — paired in order", ambiguous);
        section(out, "order the prefab's cannot express — the prefab's is kept", orderNotKept);
        section(out, "not carried over", notKept);
        return out.toString();
    }

    private static void section(StringBuilder out, String heading, List<String> lines) {
        if (lines.isEmpty()) {
            return;
        }
        out.append("  ").append(heading).append(":\n");
        for (String line : lines) {
            out.append("    ").append(line).append('\n');
        }
    }
}
