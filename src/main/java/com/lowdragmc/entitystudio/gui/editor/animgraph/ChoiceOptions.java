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

    /**
     * The same from a plain getter and setter — for a setting whose value is wrapped, and so cannot
     * hand over its {@code IFieldValueConfigurable} directly (see {@code PinnableOptions}).
     */
    public static IConfigurable build(Supplier<String> get, java.util.function.Consumer<String> set,
                                      List<String> choices) {
        return build(get, set, choices, s -> s);
    }

    /** The same, {@code label} mapping a stored choice to the lang key it is shown by. */
    public static IConfigurable build(Supplier<String> get, java.util.function.Consumer<String> set,
                                      List<String> choices, java.util.function.Function<String, String> label) {
        String fallback = choices.isEmpty() ? "" : choices.getFirst();
        return IConfigurable.create(group -> group.addConfigurator(new SelectorConfigurator<>(
                "",
                () -> {
                    String value = get.get();
                    return value == null || value.isEmpty() ? fallback : value;
                },
                set, fallback, true, choices, label)));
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
