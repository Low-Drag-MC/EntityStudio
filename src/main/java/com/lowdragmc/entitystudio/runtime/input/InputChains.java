package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One row of a trigger or modifier list: which kind it is, and that kind's own fields.
 *
 * <p>An action's two chains and every binding's two are polymorphic over a registry, so the row asks "which kind"
 * first. {@link ConfiguratorSelectorConfigurator} is LDLib2's selector that rebuilds the rows beneath it when the
 * selection changes.
 *
 * <p>The fields come from {@link ConfiguratorParser}, so a trigger is editable through the same {@code @Configurable}
 * fields that give it serialisation. A third-party trigger needs no code here, which is why the chain is a registry
 * rather than an enum.
 *
 * <p>The entry points are called from {@code @ConfigList} methods, which LDLib2 finds reflectively on the class that
 * declares the field. That is why {@link InputActionDef} and {@link InputMappingDef} each carry four one-line methods.
 */
final class InputChains {

    private InputChains() {}

    static Configurator triggerRow(Supplier<InputTrigger> getter, Consumer<InputTrigger> setter) {
        return row(
                getter,
                setter,
                InputTriggers.ids(),
                InputTriggers.FRESH,
                InputTriggers::create,
                InputTrigger::id,
                InputTriggers::labelKey);
    }

    /** What the {@code +} on a trigger list adds — {@link InputTriggers#FRESH}. */
    @Nullable
    static InputTrigger freshTrigger() {
        return fresh(InputTriggers.FRESH, InputTriggers.ids(), InputTriggers::create);
    }

    static Configurator modifierRow(Supplier<InputModifier> getter, Consumer<InputModifier> setter) {
        return row(
                getter,
                setter,
                InputModifiers.ids(),
                InputModifiers.FRESH,
                InputModifiers::create,
                InputModifier::id,
                InputModifiers::labelKey);
    }

    /** What the {@code +} on a modifier list adds — {@link InputModifiers#FRESH}. */
    @Nullable
    static InputModifier freshModifier() {
        return fresh(InputModifiers.FRESH, InputModifiers.ids(), InputModifiers::create);
    }

    /**
     * @param registered what the kind menu offers, by registry id
     * @param fresh      what a row with nothing in it shows, as {@link #fresh} adds
     * @param factory    turns a chosen id into a fresh instance
     * @param idOf       an instance's registry id, so the menu can show which one this is
     * @param labelKey   the lang key a kind is named by in the menu
     */
    private static <T> Configurator row(
            Supplier<T> getter,
            Consumer<T> setter,
            Set<String> registered,
            String fresh,
            Function<String, T> factory,
            Function<T, String> idOf,
            Function<String, String> labelKey) {
        List<String> ids = byName(registered, id -> label(id, labelKey));
        String fallback = ids.contains(fresh) ? fresh : ids.isEmpty() ? "" : ids.get(0);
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
                        id -> label(id, labelKey),
                        (chosen, rows) -> {
                            T current = getter.get();
                            if (current != null) {
                                ConfiguratorParser.createConfigurators(rows, current);
                            }
                        })
                .setTips("es.input.kind.tip");
    }

    /** {@code fresh}, or the first kind by id when nothing claims that one, or nothing if none is registered. */
    @Nullable
    private static <T> T fresh(String fresh, Set<String> registered, Function<String, T> factory) {
        if (registered.contains(fresh)) {
            return factory.apply(fresh);
        }
        List<String> ids = sorted(registered);
        return ids.isEmpty() ? null : factory.apply(ids.get(0));
    }

    /** A kind's name in the menu, or its id for a kind nobody named. */
    private static String label(String id, Function<String, String> labelKey) {
        String key = labelKey.apply(id);
        return LocalizationUtils.exist(key) ? Component.translatable(key).getString() : id;
    }

    /** Ordered, so a menu does not reshuffle between sessions. */
    private static List<String> sorted(Set<String> ids) {
        return ids.stream().sorted().toList();
    }

    /**
     * The kind menu's order: by the name it shows, so another mod's kinds sit among ours rather than in a block of their
     * namespace; by id between two of one name.
     */
    static List<String> byName(Set<String> ids, Function<String, String> name) {
        return ids.stream()
                .sorted(Comparator.comparing(name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Comparator.naturalOrder()))
                .toList();
    }
}
