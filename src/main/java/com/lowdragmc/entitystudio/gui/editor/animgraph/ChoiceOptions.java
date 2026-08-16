package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;

import java.util.List;
import java.util.function.Supplier;

/**
 * Dropdown UI for a node's STRING option (a {@link SelectorConfigurator} over choices) —
 * fixed lists (loop modes) or lazily computed ones (asset names, resolved every time the
 * inspector row is built so freshly imported assets appear).
 */
public final class ChoiceOptions {

    private ChoiceOptions() {
    }

    public static IConfigurable build(IFieldValueConfigurable value, List<String> choices) {
        return build(value, () -> choices, s -> s);
    }

    public static IConfigurable build(IFieldValueConfigurable value, Supplier<List<String>> choices) {
        return build(value, choices, s -> s);
    }

    /** {@code label} maps the stored raw value (e.g. a resource path) to its displayed text. */
    public static IConfigurable build(IFieldValueConfigurable value, Supplier<List<String>> choices,
                                      java.util.function.Function<String, String> label) {
        List<String> resolved = choices.get();
        String fallback = resolved.isEmpty() ? "" : resolved.getFirst();
        return IConfigurable.create(group -> group.addConfigurator(new SelectorConfigurator<>(
                "",
                () -> value.getValue() instanceof String s ? s : fallback,
                value::setValue,
                fallback, value.forceUpdate(),
                resolved,
                label)));
    }
}
