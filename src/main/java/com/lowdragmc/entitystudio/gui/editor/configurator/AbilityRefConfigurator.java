package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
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
 * <b>The ability picker</b> — every ability a body can be granted, from either route.
 *
 * <p>⚠️⚠️ <b>Why this is not the plain asset picker.</b> An ability is either registered from Java
 * ({@link GameplayAbilities#define}, doc 33 §20 — which is Unreal's own route for engine abilities)
 * or authored as an {@code es_ability} asset. The library picker browses assets and only assets, so
 * on the field that grants them it would have made a Java ability <b>unpickable</b> — offering the
 * drawn ones and pretending the written ones do not exist.
 *
 * <p>⚠️ Registry first in the list, because that is the order {@code AbilitySystemComponent}
 * resolves them in: a file must not silently take over a name a mod registered. The list saying so
 * is how an author finds out before they hit it.
 */
public class AbilityRefConfigurator extends SearchComponentConfigurator<String> {

    public AbilityRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(name, supplier, onUpdate, new Search(), true);
    }

    /** What a <b>list row</b> reads: the name and where it comes from. */
    public static Component describe(String id) {
        if (id.isEmpty()) {
            return Component.literal("<none>");
        }
        if (GameplayAbilities.has(id)) {
            return Component.literal(id + "  — written in Java");
        }
        return Component.literal(id + "  — es_ability");
    }

    /** Every ability on offer: the registered ones first, then the authored ones. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(GameplayAbilities.all());
        for (var entry : AssetLookup.listRefs(AbilityResource.INSTANCE)) {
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
        }
    }
}
