package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.calculation.CalculationLookup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The name of a scoped modifier's temporary variable</b> — and, crucially, <b>the names the
 * formula it belongs to actually recognises</b>.
 *
 * <p>Unreal's {@code ValidTransientAggregatorIdentifiers}, which is a class default on the
 * calculation and is editor-only there too: it exists so that this field is a choice rather than a
 * guess. A transient whose name the formula never asks for is a modifier that <b>silently does
 * nothing</b> — the effect saves, the hit lands, the number is simply not the one the author meant.
 *
 * <p>⚠️ A search box rather than a dropdown, and what was typed is still offered: an effect may be
 * written before the formula declares the name, and an author can do the two in either order. The
 * list is the explanation, the field is the value — the rule this project keeps relearning.
 */
public final class TransientNameConfigurator {

    private TransientNameConfigurator() {
    }

    public static SearchComponentConfigurator<String> of(String name, Supplier<String> supplier,
                                                         Consumer<String> onUpdate,
                                                         Supplier<String> formula) {
        return new SearchComponentConfigurator<>(name, supplier, onUpdate,
                new Search(formula), true);
    }

    /** What a list row reads. */
    public static Component describe(String formulaRef, String value) {
        if (value.isEmpty()) {
            return Component.literal("<none>");
        }
        for (GameplayTag declared : CalculationLookup.settingsOf(formulaRef).transientNames().explicit()) {
            if (declared.toString().equalsIgnoreCase(value)) {
                return Component.literal(value + "  — the formula reads this");
            }
        }
        return Component.literal(value + "  — ⚠ the formula does not read this");
    }

    private record Search(Supplier<String> formula)
            implements SearchComponentConfigurator.ISearchConfigurator<String> {

        @Override
        public String defaultValue() {
            return "";
        }

        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        @Override
        public Component mapping(@NotNull String value) {
            return describe(formula.get(), value);
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (GameplayTag declared
                    : CalculationLookup.settingsOf(formula.get()).transientNames().explicit()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                String id = declared.toString();
                if (wanted.isEmpty() || id.toLowerCase(Locale.ROOT).contains(wanted)) {
                    handler.acceptResult(id);
                    exact |= id.equalsIgnoreCase(wanted);
                }
            }
            if (!exact && !wanted.isEmpty()) {
                handler.acceptResult(wanted);
            }
            if (wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
