package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A parameter's value as a Details row</b> — the editor LDLib2 has for its type, told the type (an enum's choices come from
 * its class), shared by the State Tree editor's parameters and the component's overrides. A list is edited in a copy and
 * handed back whole, a number handed back as the parameter's own number class; a type nothing edits (an entity: no file can
 * point at one) shows its name.
 */
public final class StateTreeParameterRows {

    private StateTreeParameterRows() {}

    /**
     * The row for a value of {@code type}: {@code get} reads it, {@code set} is handed each change — a copy, in the parameter's
     * own classes.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Configurator valueRow(
            String name, StateTreePropertyType type, Supplier<Object> get, Consumer<Object> set) {
        IConfiguratorAccessor<?> accessor = ConfiguratorAccessors.findByType(javaType(type));
        if (accessor == IConfiguratorAccessor.DEFAULT) {
            Configurator row = new Configurator(name);
            Label typeName = new Label();
            Class<?> value = type.isContainer() && type.elementType() != null ? type.elementType() : type.type();
            typeName.setText(Component.literal(value.getSimpleName()));
            typeName.textStyle(style -> style.adaptiveWidth(true)
                    .textColor(ColorPattern.LIGHT_GRAY.color)
                    .textAlignVertical(Vertical.CENTER));
            row.addInlineChild(typeName);
            return row;
        }
        Object fallback = type.defaultValue();
        // ⚠️ an unset value is shown as the editor's own default, never handed to it: LDLib2's editors read their value
        // as
        // they are built (a position's x, a stack's item) and a parameter can be unset — a type with no "none" of its
        // own,
        // a value saved before its type had a default, a mod's type — which crashed the game as the row was made
        Object unset = fallback != null
                ? fallback
                : ((IConfiguratorAccessor<Object>) accessor).defaultValue(null, rawClass(type));
        Supplier<Object> copy = () -> {
            Object read = get.get();
            Object value = read != null ? read : unset;
            // a row that edits its value in place (a list, a vector) edits a copy: what is held changes when it is
            // handed back
            return value instanceof List<?> || value != null && StateTreeStructs.isStruct(value.getClass())
                    ? StateTreeStructs.copyValue(value)
                    : value;
        };
        Configurator row = ((IConfiguratorAccessor<Object>) accessor)
                .create(name, rawClass(type), copy, value -> set.accept(coerce(type, value)), true, null, null);
        if (row instanceof ArrayConfiguratorGroup array && type.elementType() != null) {
            // what "+" adds: the element type's own default — LDLib2's would be an int 0 for any number
            Class<?> element = StateTreeStructs.box(type.elementType());
            array.setAddDefault(() -> StateTreeStructs.defaultValue(element));
        } else if (row instanceof ValueConfigurator value && fallback != null) {
            value.setDefaultValue(fallback);
        }
        return row;
    }

    /**
     * Unreal's override switch before a property whose value is followed ({@code PropertyBagDetails.cpp:1566-1587}), put
     * first on {@code row}'s line: {@code overridden} reads it, {@code change} is handed each flip, {@code tooltip} says
     * what it overrides. Its click is its own — on a list's header it must not also fold the list.
     */
    public static BooleanConfigurator addOverrideSwitch(
            Configurator row, String id, Component tooltip, Supplier<Boolean> overridden, Consumer<Boolean> change) {
        BooleanConfigurator overrideSwitch = new BooleanConfigurator("", overridden, change, false, true);
        overrideSwitch.setId(id);
        overrideSwitch.toggle.style(style -> style.tooltips(tooltip));
        overrideSwitch.toggle.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        overrideSwitch.toggle.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        overrideSwitch.toggle.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        row.lineContainer.addChildAt(overrideSwitch, 0);
        return overrideSwitch;
    }

    /**
     * Unreal's reset arrow on an overridden property ({@code PropertyBagDetails.cpp:1588-1606}), put last on {@code row}'s
     * line, before its tip: shown while {@code differs} — overridden, and not at the asset's value — and {@code reset} puts
     * the asset's value back, the override staying on. Its click is its own, as the switch's, and so is its change: a row of
     * its own, as the switch is, so the editor takes it as a step of its own rather than merging it into the row's edits
     * (Unreal's "Reset {0} to default value" transaction).
     */
    public static Configurator addResetArrow(
            Configurator row, String id, Component tooltip, Supplier<Boolean> differs, Runnable reset) {
        Configurator holder = new Configurator();
        holder.setId(id);
        holder.layout(l -> l.width(12));
        Button arrow = new Button();
        arrow.setText("↺");
        arrow.layout(l -> {
            l.width(12);
            l.height(12);
        });
        arrow.style(style -> style.tooltips(tooltip));
        arrow.setOnClick(e -> {
            holder.write(reset);
            holder.notifyChanges();
        });
        arrow.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        arrow.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        arrow.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        holder.inlineContainer.addChild(arrow);
        // ⚠️ the row's tick, not its own: a hidden element is not ticked, so it would never come back
        row.addEventListener(UIEvents.TICK, e -> holder.setDisplay(Boolean.TRUE.equals(differs.get())));
        holder.setDisplay(Boolean.TRUE.equals(differs.get()));
        int at = row.lineContainer.getChildren().indexOf(row.tip);
        row.lineContainer.addChildAt(
                holder, at < 0 ? row.lineContainer.getChildren().size() : at);
        return holder;
    }

    /** Whether LDLib2 has an editor for a value of {@code type}. */
    public static boolean hasEditor(StateTreePropertyType type) {
        return ConfiguratorAccessors.findByType(javaType(type)) != IConfiguratorAccessor.DEFAULT;
    }

    /** The Java type of a property, its list's element named (LDLib2 finds a list's editor by its element type). */
    private static Type javaType(StateTreePropertyType type) {
        if ((type.container() == StateTreePropertyType.Container.LIST
                        || type.container() == StateTreePropertyType.Container.FIXED_LIST)
                && type.elementType() != null) {
            return new ListOf(StateTreeStructs.box(type.elementType()));
        }
        return type.type();
    }

    private static Class<?> rawClass(StateTreePropertyType type) {
        return type.container() == StateTreePropertyType.Container.LIST
                        || type.container() == StateTreePropertyType.Container.FIXED_LIST
                ? List.class
                : type.type();
    }

    /** {@code List<element>}: what a list property is to LDLib2. */
    private record ListOf(Type element) implements ParameterizedType {
        @Override
        public Type[] getActualTypeArguments() {
            return new Type[] {element};
        }

        @Override
        public Type getRawType() {
            return List.class;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }
    }

    /** A number an editor handed over as another number class, as the property's — a list's element by element. */
    @Nullable
    static Object coerce(StateTreePropertyType type, @Nullable Object value) {
        if (value instanceof Number && !type.isContainer()) {
            return StateTreeEditorOps.migrateValue(value, StateTreePropertyType.of(value.getClass()), type);
        }
        if (value instanceof List<?> list && type.isContainer() && type.elementType() != null) {
            StateTreePropertyType element = StateTreePropertyType.of(type.elementType());
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(
                        item instanceof Number
                                ? StateTreeEditorOps.migrateValue(
                                        item, StateTreePropertyType.of(item.getClass()), element)
                                : item);
            }
            return out;
        }
        return value;
    }
}
