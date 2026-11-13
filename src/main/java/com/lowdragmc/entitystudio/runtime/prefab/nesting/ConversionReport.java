package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * What a convert or replace found, for a person to read; entries are named by path from the top.
 *
 * @param overrides    differing values now kept as overrides, not counting the top's default overrides
 * @param appeared     the prefab's objects/components the tree lacked, present now
 * @param ambiguous    names more than one object carries: siblings by hierarchy, paired in order; anywhere by
 *                     name, not paired
 * @param orderNotKept order or parent the prefab's structure cannot express; the prefab's is kept
 * @param notKept      what could not be carried over, and why
 */
public record ConversionReport(
        ResourceLocation prefab,
        int paired,
        int overrides,
        List<String> overridden,
        List<String> added,
        List<String> removed,
        List<String> addedComponents,
        List<String> removedComponents,
        List<String> appeared,
        List<String> ambiguous,
        List<String> orderNotKept,
        List<String> notKept) {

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

    public boolean isExact() {
        return added.isEmpty()
                && removed.isEmpty()
                && addedComponents.isEmpty()
                && removedComponents.isEmpty()
                && appeared.isEmpty()
                && ambiguous.isEmpty()
                && orderNotKept.isEmpty()
                && notKept.isEmpty();
    }

    public String describe() {
        StringBuilder out = new StringBuilder();
        out.append("an occurrence of ")
                .append(prefab)
                .append(": ")
                .append(paired)
                .append(" object(s) found in it, ")
                .append(overrides)
                .append(" value(s) of theirs differing from it\n");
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
