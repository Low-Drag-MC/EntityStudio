package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * One line of an {@link InputContextDef}: this key, feeding this action, shaped like this. Unreal's
 * {@code FEnhancedActionKeyMapping} in full — the {@link KeySpec} is the {@code FKey}, the {@link InputMappingDef}
 * everything else.
 */
public record InputBinding(KeySpec key, InputMappingDef mapping) {

    public String actionId() {
        return mapping.actionId();
    }

    /**
     * The editable row: kind of key, key, action, and this binding's two chains (see {@link InputMappingDef} for why
     * chains are per binding). The only place in the project where a key is chosen.
     *
     * <p>A record, so the key and the action are changed by building a new one; the chains are mutable lists inside
     * the mapping and are edited in place.
     */
    static Configurator configurator(Supplier<InputBinding> getter, Consumer<InputBinding> setter) {
        ConfiguratorGroup row = new ConfiguratorGroup("es.input.binding", false);
        // titled by its key and its action, so a folded list says which row is which; again when either changes
        InputBinding[] titled = {getter.get()};
        row.setLabel(title(titled[0]));
        row.addEventListener(UIEvents.TICK, event -> {
            InputBinding now = getter.get();
            if (!now.key().equals(titled[0].key()) || !now.actionId().equals(titled[0].actionId())) {
                titled[0] = now;
                row.setLabel(title(now));
            }
        });

        ConfiguratorSelectorConfigurator<KeyKind> kinds = new ConfiguratorSelectorConfigurator<>(
                "es.input.key_kind",
                () -> getter.get().key().kind(),
                kind -> setter.accept(withKind(getter.get(), kind)),
                KeyKind.VANILLA,
                true,
                List.of(KeyKind.values()),
                kind -> Component.translatable(kind.translationKey()).getString(),
                (kind, rows) -> rows.addConfigurators(new SearchComponentConfigurator<>(
                                "es.input.key",
                                () -> getter.get().key().id(),
                                id -> setter.accept(new InputBinding(
                                        new KeySpec(kind, id), getter.get().mapping())),
                                keySearch(kind),
                                true)
                        // binding a mouse axis takes the camera from the game; without a script turning it, the
                        // camera stops moving, so the tip says so where the choice is made
                        .setTips("es.input.key.tip")));
        kinds.setTips("es.input.key_kind.tip");
        row.addConfigurators(kinds);

        // the same asset-reference row as every other asset reference (selector dialog, preview, drag from the
        // Resources panel), not a string list of action ids
        Configurator action = InspectorFields.assetRef(
                "es.input.action",
                ESAssetKinds.INPUT_ACTION,
                () -> getter.get().actionId(),
                picked -> setter.accept(new InputBinding(getter.get().key(), remap(getter, picked))));
        action.setTips("es.input.action.tip");
        row.addConfigurators(action);

        // and the mapping's own @Configurable fields — its two chains, each a polymorphic list
        ConfiguratorParser.createConfigurators(row, getter.get().mapping());
        return row;
    }

    /** "Space → Jump": the key as the player knows it and the action by the name its row shows; a dash for either unset. */
    static Component title(InputBinding binding) {
        String key = KeyCatalogue.shortName(binding.key());
        String action = binding.actionId().isEmpty()
                ? ""
                : InspectorFields.assetName(ESAssetKinds.INPUT_ACTION, binding.actionId());
        if (key.isEmpty() && action.isEmpty()) {
            return Component.translatable("es.input.binding");
        }
        return Component.translatable(
                "es.input.binding.title", key.isEmpty() ? "—" : key, action.isEmpty() ? "—" : action);
    }

    /**
     * Repoints a key at another action, keeping the chains: they belong to the binding, and dropping a negate because
     * the action changed is an edit nobody asked for.
     */
    private static InputMappingDef remap(Supplier<InputBinding> getter, String action) {
        InputMappingDef replacement = new InputMappingDef(action);
        replacement.triggers().addAll(getter.get().mapping().triggers());
        replacement.modifiers().addAll(getter.get().mapping().modifiers());
        return replacement;
    }

    /**
     * Search rather than a dropdown: {@code raw} offers several hundred keys and {@code vanilla} every
     * {@code KeyMapping} of every installed mod.
     *
     * <p>Matched on the label as well as the id: an author types "walk" for {@code key.forward}, whose label is "Walk
     * Forwards".
     */
    private static SearchComponentConfigurator.ISearchConfigurator<String> keySearch(KeyKind kind) {
        Function<String, String> label = KeyCatalogue.labeller(kind);
        return new SearchComponentConfigurator.ISearchConfigurator<>() {
            @Override
            public String defaultValue() {
                return "";
            }

            @Override
            public String resultText(String value) {
                return value.isEmpty() ? "" : label.apply(value);
            }

            @Override
            public Component mapping(String value) {
                return Component.literal(resultText(value));
            }

            @Override
            public void search(String word, IResultHandler<String> handler) {
                String needle = word.toLowerCase(Locale.ROOT);
                for (String candidate : KeyCatalogue.candidates(kind)) {
                    if (needle.isEmpty()
                            || candidate.toLowerCase(Locale.ROOT).contains(needle)
                            || label.apply(candidate).toLowerCase(Locale.ROOT).contains(needle)) {
                        handler.acceptResult(candidate);
                    }
                }
            }
        };
    }

    /**
     * The binding with its key source switched, and no key of the new kind yet: one left over from the other kind
     * resolves to nothing, and a real key filled in for the author would be bound while the row is half made — masking
     * it in every lower-priority context, and looking deliberate ({@link InputContextDef}'s new row is keyless for the
     * same reason).
     */
    static InputBinding withKind(InputBinding binding, KeyKind kind) {
        return new InputBinding(new KeySpec(kind, ""), binding.mapping());
    }
}
