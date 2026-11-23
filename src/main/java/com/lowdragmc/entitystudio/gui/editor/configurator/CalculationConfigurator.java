package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.effects.EditorEffectLibrary;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

/**
 * The damage-formula picker: every calculation the project has, from either route.
 *
 * <p>A formula is either registered from Java ({@link Executions#register}, as the four built-in ones are) or authored as
 * an {@code es_calculation} asset. Both are first-class, so the field lists both and the list, not the field, says
 * which is which. The field holds the value; the list explains it.
 *
 * <p>A search box rather than a dropdown, for the reason {@link AttributeConfigurator} gives: how many formulas a
 * project has is up to the project.
 *
 * <p>A name nothing answers to yet is still offered as itself, so an effect and the formula it names can be written in
 * either order.
 */
public class CalculationConfigurator extends SearchComponentConfigurator<String> {

    public CalculationConfigurator(
            String name, Supplier<String> supplier, Consumer<String> onUpdate, boolean allowNone) {
        super(name, supplier, onUpdate, new Search(allowNone), true);
    }

    /** What a list row reads: the name and where it comes from. */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.translatable("es.calculation.describe.none");
        }
        if (Executions.has(id)) {
            return Component.translatable(
                    "es.calculation.describe.built_in", EditorEffectLibrary.INSTANCE.nameOf(id) + " (" + id + ")");
        }
        return Component.translatable("es.calculation.describe.asset", id);
    }

    /** Every formula on offer: the registered ones first, then the authored ones. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(Executions.all());
        // the ref, not the display name: an effect names a formula by reference, and a name would be unresolvable
        for (var entry : AssetLookup.listRefs(CalculationResource.INSTANCE)) {
            // the panel lists the registered ones too, under its own spelling: offered once, by their id
            if (!ids.contains(entry.getKey()) && !Executions.has(entry.getKey())) {
                ids.add(entry.getKey());
            }
        }
        return ids;
    }

    private record Search(boolean allowNone) implements ISearchConfigurator<String> {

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
            return describe(value);
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (String id : allIds()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (wanted.isEmpty() || id.toLowerCase(Locale.ROOT).contains(wanted)) {
                    handler.acceptResult(id);
                    exact |= id.equalsIgnoreCase(wanted);
                }
            }
            if (!exact && !wanted.isEmpty()) {
                handler.acceptResult(wanted);
            }
            if (allowNone && wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
