package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>One row of an {@code ai_perception}'s sense list</b>: which sense, then that sense's own dials — the shape
 * {@code InputChains} gives a trigger, since the list is polymorphic over a registry ({@link AISenses}). A sense another
 * mod declares is offered and edited with no code here: its {@code @Configurable} fields are its rows.
 */
final class SenseConfigRows {

    private SenseConfigRows() {}

    static Configurator row(Supplier<AISenseConfig> getter, Consumer<AISenseConfig> setter) {
        List<String> ids = AISenses.configTypes();
        String fallback = ids.isEmpty() ? "" : ids.get(0);
        return new ConfiguratorSelectorConfigurator<>(
                "es.ai_perception.sense",
                () -> {
                    AISenseConfig current = getter.get();
                    return current == null ? fallback : current.configType();
                },
                chosen -> {
                    // another sense is another config: its dials have nothing to do with the old one's
                    AISenseConfig made = AISenses.createConfig(chosen);
                    if (made != null) {
                        setter.accept(made);
                    }
                },
                fallback,
                true,
                ids,
                AISenses::displayKey,
                (chosen, rows) -> {
                    AISenseConfig current = getter.get();
                    if (current != null) {
                        ConfiguratorParser.createConfigurators(rows, current);
                    }
                });
    }
}
