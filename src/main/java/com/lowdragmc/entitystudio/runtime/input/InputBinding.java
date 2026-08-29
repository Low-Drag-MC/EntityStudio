package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One line of an {@link InputContextDef}: this key, feeding this action, shaped like this.
 *
 * <p>Unreal's {@code FEnhancedActionKeyMapping} in full — the {@link KeySpec} is the {@code FKey},
 * the {@link InputMappingDef} is everything else.
 */
public record InputBinding(KeySpec key, InputMappingDef mapping) {

    public String actionId() {
        return mapping.actionId();
    }

    /**
     * <b>The editable row: which key, which action, and this binding's own two chains.</b>
     *
     * <p>⚠️ <b>The per-binding chains are not decoration.</b> Negate on S and swizzle on A is
     * <i>how</i> four keys become one two-dimensional Move. Chains on the action alone would apply
     * to every key feeding it, so S and A could not differ, and one action per direction would be
     * the only arrangement left — which is the design Enhanced Input exists to replace.
     *
     * <p>A record, so the key and the action are changed by building a new one; the chains are
     * mutable lists inside the mapping and are edited in place.
     */
    static Configurator configurator(Supplier<InputBinding> getter, Consumer<InputBinding> setter) {
        ConfiguratorGroup row = new ConfiguratorGroup("es.input.binding", false);

        // Which kind of key, carrying that kind's candidates beneath it. Changing "key binding" to
        // "raw key" has to replace the candidate list too: a value left over from the other
        // namespace parses, resolves to nothing, and reports no error anywhere.
        row.addConfigurators(new ConfiguratorSelectorConfigurator<>("es.input.key_source",
                () -> getter.get().key().kind(),
                kind -> setter.accept(new InputBinding(firstOf(kind), getter.get().mapping())),
                KeySpec.VANILLA, true, KeyCatalogue.KINDS, kind -> kind,
                (kind, rows) -> rows.addConfigurators(new SelectorConfigurator<>("es.input.key",
                        () -> getter.get().key().value(),
                        value -> setter.accept(new InputBinding(
                                new KeySpec(kind + ":" + value), getter.get().mapping())),
                        "", true, KeyCatalogue.candidates(kind), KeyCatalogue.labeller()))));

        row.addConfigurators(new SelectorConfigurator<>("es.input.action",
                () -> getter.get().actionId(),
                action -> setter.accept(new InputBinding(getter.get().key(), remap(getter, action))),
                "", true, InputAssets.actionIds(), id -> id));

        // and the mapping's own @Configurable fields — its two chains, each a polymorphic list
        ConfiguratorParser.createConfigurators(row, getter.get().mapping());
        return row;
    }

    /**
     * Repoints a key at another action, <b>keeping the chains</b>.
     *
     * <p>They belong to the binding, not to whichever action it happened to name: silently dropping
     * a negate because somebody changed the action is an edit nobody asked for.
     */
    private static InputMappingDef remap(Supplier<InputBinding> getter, String action) {
        InputMappingDef replacement = new InputMappingDef(action);
        replacement.triggers().addAll(getter.get().mapping().triggers());
        replacement.modifiers().addAll(getter.get().mapping().modifiers());
        return replacement;
    }

    private static KeySpec firstOf(String kind) {
        List<String> candidates = KeyCatalogue.candidates(kind);
        return new KeySpec(kind + ":" + (candidates.isEmpty() ? "" : candidates.get(0)));
    }
}
