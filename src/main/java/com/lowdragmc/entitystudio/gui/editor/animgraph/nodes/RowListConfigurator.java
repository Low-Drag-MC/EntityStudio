package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator;
import com.lowdragmc.entitystudio.gui.editor.configurator.EnumLabels;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A list of settings rows</b> — Unreal's {@code TArray<FSomeStruct>} property, as the Inspector
 * shows it: rows you add, remove and re-order, each drawn from its table's {@code @Configurable}
 * fields, every edit writing the row and then the whole list back into the option it came from.
 *
 * <p>The generic form of {@link LimitListConfigurator} (hand-built rows) and
 * {@link BodyListConfigurator} (reflective rows, fixed size). A row's fields are drawn the way
 * {@link SettingsRows} draws a node's: a bone gets the field a bone can be dragged onto, an enum a
 * dropdown of translated names, everything else the accessor registered for its type — and every
 * one carries its own tooltip.
 *
 * @param <T> the row's table
 */
public final class RowListConfigurator<T> extends ArrayConfiguratorGroup<T> {

    /**
     * @param title    the category's label key, which the host overwrites — see {@link SettingsRows}
     * @param source   the rows as the option holds them; read every tick, and the same objects
     *                 until the option changes underneath them
     * @param sink     writes the rows back into the option
     * @param fresh    a new row for the add button
     * @param rowTitle what a row is called: a key, and the fallback when {@code rowName} is blank
     * @param rowName  what to title a row by, when it has a name of its own (a bone)
     * @param rig      the previewed rig, for the bone fields' red state
     * @param buttonId the add/remove buttons' element ids, for the UI tests
     */
    public RowListConfigurator(
            String title,
            Supplier<List<T>> source,
            Consumer<List<T>> sink,
            Supplier<T> fresh,
            Class<T> table,
            String rowTitle,
            Function<T, String> rowName,
            Supplier<Skeleton> rig,
            String buttonId) {
        super(title, false, source, (get, set) -> row(get, set, table, rowTitle, rowName, rig), true);
        setAddDefault(fresh::get);
        setCanAdd(true);
        setCanRemove(row -> true);
        setCanReorder(true);
        setOnUpdate(sink);
        addButton.setId(buttonId + "_add");
        removeButton.setId(buttonId + "_remove");
    }

    private static <T> Configurator row(
            Supplier<T> get,
            Consumer<T> set,
            Class<T> table,
            String rowTitle,
            Function<T, String> rowName,
            Supplier<Skeleton> rig) {
        String name = rowName.apply(get.get());
        ConfiguratorGroup row = new ConfiguratorGroup(name.isEmpty() ? rowTitle : name, false);
        row.setTips(rowTitle + ".tips");
        for (Field field : SettingsRows.tableFields(table)) {
            row.addConfigurator(field(get, set, field, rig));
        }
        return row;
    }

    /**
     * One field of the row, wired to write the field <b>and then the row</b>, so the option the
     * compiler reads is never behind the screen.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> Configurator field(Supplier<T> get, Consumer<T> set, Field field, Supplier<Skeleton> rig) {
        Configurable configurable = SettingsRows.configurableOf(field);
        Class<?> type = field.getType();
        Supplier getter = () -> SettingsRows.defaultOf(field, get.get());
        Consumer setter = value -> {
            try {
                field.set(get.get(), value);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            set.accept(get.get());
        };
        Configurator editor;
        if (type == BoneName.class) {
            editor = new BoneNameConfigurator(
                            configurable.name(),
                            () -> getter.get() instanceof BoneName bone ? bone.name() : "",
                            typed -> setter.accept(BoneName.of(typed)),
                            configurable.forceUpdate())
                    .checkAgainst(rig);
        } else if (type.isEnum()) {
            List<String> names = Arrays.stream(type.getEnumConstants())
                    .map(constant -> ((Enum<?>) constant).name())
                    .toList();
            editor = new SelectorConfigurator<>(
                    configurable.name(),
                    () -> ((Enum<?>) getter.get()).name(),
                    chosen -> setter.accept(Enum.valueOf((Class<Enum>) type, chosen)),
                    names.getFirst(),
                    configurable.forceUpdate(),
                    names,
                    choice -> EnumLabels.key(configurable.name(), Enum.valueOf((Class<Enum>) type, choice)));
        } else {
            IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
            editor = accessor.create(
                    configurable.name(),
                    getter,
                    value -> setter.accept(SettingsRows.coerce(field, value)),
                    configurable.forceUpdate(),
                    field,
                    get.get());
        }
        return editor.setTips(configurable.tips());
    }

    /** Whether a rig is known — the bone fields draw plain when it is not. */
    @Nullable
    static Skeleton rigOrNull(Supplier<Skeleton> rig) {
        return rig == null ? null : rig.get();
    }
}
