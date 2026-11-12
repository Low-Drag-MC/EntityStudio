package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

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
     * <b>The editable row: which kind of key, which key, which action, and this binding's own two
     * chains.</b> This is the only place in the project where a key is chosen.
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
        // "raw key" has to replace the candidate list too: a value left over from the other kind
        // resolves to nothing and reports no error anywhere.
        row.addConfigurators(new ConfiguratorSelectorConfigurator<>(
                "es.input.key_kind",
                () -> getter.get().key().kind(),
                kind -> setter.accept(
                        new InputBinding(firstOf(kind), getter.get().mapping())),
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
                        // ⚠️ The mouse axes are the one choice in this row with a consequence
                        // beyond themselves: binding one takes the camera away from the game, and
                        // an author who does that without also turning it gets a camera that does
                        // not move. That is worth a sentence where the choice is made.
                        .setTips("es.input.key.tip"))));

        // ⚠️ The same asset-reference row every other reference in the project uses — selector
        // dialog, preview, drag a tile from the Resources panel onto it. It was a plain string
        // selector filled from a global list of every action id in existence, which is the shape
        // the rest of this refactor exists to remove: a reference to an asset is a reference to an
        // asset, whether it is held by a component, a node option or a row in a list.
        row.addConfigurators(InspectorFields.assetRef(
                "es.input.action",
                ESAssetKinds.INPUT_ACTION,
                () -> getter.get().actionId(),
                action -> setter.accept(new InputBinding(getter.get().key(), remap(getter, action)))));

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

    /**
     * <b>Typing to find a key, rather than scrolling a list of four hundred.</b>
     *
     * <p>⚠️ <b>A dropdown is unusable at this size and that is not a matter of taste.</b>
     * {@code raw} offers every key {@code InputConstants} can name — several hundred — and
     * {@code vanilla} offers every {@code KeyMapping} every installed mod registered. Picking "the
     * one for C" out of that by scrolling is the difference between a field an author uses and one
     * they give up on.
     *
     * <p>⚠️ <b>Matched on the label as well as the id.</b> An author looking for the jump key types
     * "jump", and the mapping's id happens to contain it — but they may equally type "walk" for
     * {@code key.forward}, whose id says "forward" and whose label says "Walk Forwards". Searching
     * only the id would answer nothing for a perfectly reasonable word, and the id is the half the
     * author never sees.
     */
    private static SearchComponentConfigurator.ISearchConfigurator<String> keySearch(KeyKind kind) {
        Function<String, String> label = KeyCatalogue.labeller();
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
     * The first key of a kind, which is what switching kinds lands on.
     *
     * <p>Empty when the machine offers none — a server, or a client whose catalogue is not installed
     * yet. Empty is a spec that samples as silence, which is the honest reading of "this kind has no
     * keys here".
     */
    private static KeySpec firstOf(KeyKind kind) {
        List<String> candidates = KeyCatalogue.candidates(kind);
        return new KeySpec(kind, candidates.isEmpty() ? "" : candidates.get(0));
    }
}
