package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One row of a trigger or modifier list: which kind it is, and that kind's own fields.</b>
 *
 * <p>Four lists in this package need exactly this — an action's two chains and every binding's two —
 * and all four are polymorphic over a registry, so the row has to ask "which kind" before it can ask
 * anything else. {@link ConfiguratorSelectorConfigurator} is LDLib2's answer to precisely that
 * shape: a selector that rebuilds the rows beneath it when the selection changes.
 *
 * <p>The fields come from {@link ConfiguratorParser}, so a trigger is editable because it declared
 * {@code @Configurable} fields — the same declaration that gave it serialisation. <b>A third-party
 * trigger needs no code here at all</b>, which is the whole reason the chain is a registry rather
 * than an enum.
 *
 * <p>⚠️ Both entry points are called from a {@code @ConfigList} method, which LDLib2 finds
 * reflectively <b>on the class that declares the field</b>. That is why {@link InputActionDef} and
 * {@link InputMappingDef} each carry four one-line methods rather than pointing at this directly.
 */
final class InputChains {

    private InputChains() {}

    /**
     * The row.
     *
     * @param registered what the kind menu offers, by registry id
     * @param factory    turns a chosen id into a fresh instance
     * @param idOf       an instance's registry id, so the menu can show which one this is
     */
    static <T> Configurator row(
            Supplier<T> getter,
            Consumer<T> setter,
            Set<String> registered,
            Function<String, T> factory,
            Function<T, String> idOf) {
        List<String> ids = sorted(registered);
        String fallback = ids.isEmpty() ? "" : ids.get(0);
        return new ConfiguratorSelectorConfigurator<>(
                "es.input.kind",
                () -> {
                    T current = getter.get();
                    return current == null ? fallback : idOf.apply(current);
                },
                chosen -> {
                    // a different kind is a different object: its fields have nothing to do with the
                    // old one's, so it is replaced rather than converted
                    T made = factory.apply(chosen);
                    if (made != null) {
                        setter.accept(made);
                    }
                },
                fallback,
                true,
                ids,
                id -> id,
                (chosen, rows) -> {
                    T current = getter.get();
                    if (current != null) {
                        ConfiguratorParser.createConfigurators(rows, current);
                    }
                });
    }

    /** What the {@code +} button adds: the first registered kind, or nothing if none is. */
    @Nullable
    static <T> T first(Set<String> registered, Function<String, T> factory) {
        List<String> ids = sorted(registered);
        return ids.isEmpty() ? null : factory.apply(ids.get(0));
    }

    /** Ordered, so a menu does not reshuffle between sessions. */
    private static List<String> sorted(Set<String> ids) {
        return ids.stream().sorted().toList();
    }
}
