package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEnumValueScorePairs;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An Enum Input's scores</b> — Unreal's {@code FStateTreeEnumValueScorePairsDetails} and its array builder
 * ({@code StateTreeEnumValueScorePairsDetails.cpp}, {@code StateTreeEnumValueScorePairArrayBuilder.cpp}): no header of its own,
 * just the list "EnumValueScorePairs" — add and remove — each row the value picked among its enum's constants ("None", inert,
 * with no enum) and its score, 0 to 1. A new row is the enum's first constant, scored 0.
 */
@LDLRegisterClient(name = "es_enum_value_score_pairs", registry = "ldlib2:configurator_accessor")
public class EnumValueScorePairsAccessor extends TypesAccessor<StateTreeEnumValueScorePairs> {

    public EnumValueScorePairsAccessor() {
        super(StateTreeEnumValueScorePairs.class);
    }

    @Override
    public StateTreeEnumValueScorePairs defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new StateTreeEnumValueScorePairs();
    }

    @Override
    public Configurator create(
            String name,
            Supplier<StateTreeEnumValueScorePairs> supplier,
            Consumer<StateTreeEnumValueScorePairs> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        Supplier<StateTreeEnumValueScorePairs> pairs = () -> {
            StateTreeEnumValueScorePairs value = supplier.get();
            return value == null ? new StateTreeEnumValueScorePairs() : value;
        };
        var rows = new ArrayConfiguratorGroup<StateTreeEnumValueScorePairs.Pair>(
                name, false, () -> pairs.get().data, (getter, setter) -> row(pairs, getter, setter), true);
        rows.setAddDefault(() -> pairs.get().newPair());
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        // ⚠️ the rows are rebuilt from the list every frame: what they change has to be written back to it
        rows.setOnUpdate(list -> {
            StateTreeEnumValueScorePairs value = pairs.get();
            value.data.clear();
            value.data.addAll(list);
            consumer.accept(value);
        });
        rows.addButton.setId("es_enum_score_add");
        rows.removeButton.setId("es_enum_score_remove");
        return rows;
    }

    /** One pair: the value — its enum's constants to pick from, "None" with no enum — and its score. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Configurator row(
            Supplier<StateTreeEnumValueScorePairs> pairs,
            Supplier<StateTreeEnumValueScorePairs.Pair> getter,
            Consumer<StateTreeEnumValueScorePairs.Pair> setter) {
        Configurator row = new Configurator("");
        UIElement line = new UIElement();
        line.layout(layout -> layout.flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER)
                .gapAll(2)
                .widthPercent(100));
        Class<? extends Enum<?>> type = pairs.get().enumType();
        Enum<?>[] constants = type == null ? null : type.getEnumConstants();
        if (constants == null || constants.length == 0) {
            Label none = new Label();
            none.setText(Component.translatable("es.state_tree.desc.none"));
            none.layout(layout -> layout.flex(1));
            line.addChild(none);
        } else {
            SelectorConfigurator<Enum> value = new SelectorConfigurator<>(
                    "",
                    () -> getter.get().enumValue.value == null ? constants[0] : getter.get().enumValue.value,
                    picked -> {
                        StateTreeEnumValueScorePairs.Pair pair = getter.get();
                        pair.enumValue.set(picked);
                        setter.accept(pair);
                    },
                    constants[0],
                    true,
                    (List) List.of(constants),
                    constant -> EnumAccessor.getEnumDisplayKey(constant));
            value.setId("es_enum_score_value");
            value.layout(layout -> layout.flex(1));
            line.addChild(value);
        }
        NumberConfigurator score = new NumberConfigurator(
                "",
                () -> getter.get().score,
                number -> {
                    StateTreeEnumValueScorePairs.Pair pair = getter.get();
                    pair.score = Math.max(0.0f, Math.min(1.0f, number.floatValue()));
                    setter.accept(pair);
                },
                0.0f,
                true);
        score.setRange(0.0f, 1.0f);
        score.setId("es_enum_score_score");
        score.layout(layout -> layout.width(50));
        line.addChild(score);
        row.addChild(line);
        return row;
    }
}
