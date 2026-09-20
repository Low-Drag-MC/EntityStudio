package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The damage-formula picker</b> — every calculation the project has, from either route.
 *
 * <p>⚠️⚠️ <b>Two routes, one field.</b> A formula is either registered from Java
 * ({@link Executions#define}, which is how the four built-in ones arrive) or authored as an
 * {@code es_calculation} asset. Both are first-class and an author choosing one should not have to
 * know which kind they are looking at — so the field lists both, and says which is which in the
 * <i>list</i> rather than in the field. The field holds the value; the list explains it.
 *
 * <p>⚠️ A search box rather than a dropdown, for the reason {@link AttributeConfigurator} gives: how
 * many formulas a project has is up to the project.
 *
 * <p>⚠️ A name nothing answers to yet is still offered as itself — an effect may be written before
 * the formula it names, and an author can do the two in either order.
 */
public class CalculationConfigurator extends SearchComponentConfigurator<String> {

    public CalculationConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate,
                                   boolean allowNone) {
        super(name, supplier, onUpdate, new Search(allowNone), true);
    }

    /** What a <b>list row</b> reads: the name and where it comes from. */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.literal("<none>  — this row only applies its conditional effects");
        }
        if (Executions.has(id)) {
            return Component.literal(id + "  — built in");
        }
        return Component.literal(id + "  — es_calculation");
    }

    /** Every formula on offer: the registered ones first, then the authored ones. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(Executions.all());
        // ⚠️ The ref, not the display name — an effect names a formula by reference, and a picker
        // that offered names would put something unresolvable into the asset.
        for (var entry : AssetLookup.listRefs(CalculationResource.INSTANCE)) {
            if (!ids.contains(entry.getKey())) {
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
