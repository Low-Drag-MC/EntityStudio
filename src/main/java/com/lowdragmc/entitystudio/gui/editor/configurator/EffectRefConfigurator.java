package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The effect picker</b> — every effect the project has, from either route.
 *
 * <p>⚠️⚠️ It was the plain library picker until effects gained a Java registry
 * ({@link GameplayEffects}), and at that moment it became wrong in exactly the way the ability and
 * attribute-set fields already were: a widget that browses the resource panel can only offer the
 * authored ones, so a registered effect would have been <b>unpickable</b> on every field that names
 * one — an ability's cost, a formula's conditional, an attack window's payload.
 *
 * <p>⚠️ Registry first in the list, because that is the order a reference resolves in.
 */
public class EffectRefConfigurator extends SearchComponentConfigurator<String> {

    public EffectRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, new Search(), true);
    }

    /** What a <b>list row</b> reads: the name and where it comes from. */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.literal("<none>");
        }
        if (GameplayEffects.has(id)) {
            return Component.literal(id + "  — registered in Java");
        }
        return Component.literal(id + "  — es_effect");
    }

    /** Every effect on offer: the registered ones first, then the authored ones. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(GameplayEffects.all());
        for (var entry : AssetLookup.listRefs(EffectResource.INSTANCE)) {
            if (!ids.contains(entry.getKey())) {
                ids.add(entry.getKey());
            }
        }
        return ids;
    }

    private record Search() implements ISearchConfigurator<String> {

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
            // ⚠️ "<none>" is a real answer on most effect fields — an ability with no cost, a window
            // that applies nothing — so the empty search offers it.
            if (wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
