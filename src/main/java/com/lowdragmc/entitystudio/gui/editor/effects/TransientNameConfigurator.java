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
 * The name of a scoped modifier's temporary variable, offering the names the formula declares —
 * Unreal's {@code ValidTransientAggregatorIdentifiers}, an editor-only class default on the
 * calculation. A transient the formula never asks for silently does nothing.
 *
 * <p>A search box rather than a dropdown, and what was typed is still offered: an effect may be
 * written before the formula declares the name.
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
