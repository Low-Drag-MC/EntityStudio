package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A row for typing a value of a rig type: what a variable starts at, what a control's value is. The row the editor
 * has for the type's class when it has one (a number box, a tick, three boxes for a vector, a list for an enum),
 * and otherwise the type's own text, which is how the value is written in a graph and in a file.
 */
public final class RigValueRows {

    private RigValueRows() {}

    /**
     * @param getter the value now, or null for the type's own default
     * @return the row, or null for a type whose values cannot be typed at all (an array, a pose)
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Configurator row(String name, RigType<?> type, Supplier<Object> getter, Consumer<Object> setter) {
        if (!type.hasText()) {
            return null;
        }
        Supplier<Object> value = () -> {
            Object now = getter.get();
            return now != null ? now : type.parse(type.format(type.defaultValue()));
        };
        if (type.isEnum()) {
            List<Enum> constants =
                    Arrays.stream(type.constants()).map(Enum.class::cast).toList();
            return EnumAccessor.<Enum>create(
                    name, constants, () -> (Enum) value.get(), setter::accept, constants.getFirst(), true);
        }
        if (type == RigType.TRANSFORM) {
            // where, turned how, how big: not ten numbers in a row
            return RigTransformRows.folded(name, () -> (Trs) value.get(), setter::accept);
        }
        if (type == RigType.COLOR) {
            return new ColorConfigurator(
                    name,
                    () -> ((RigColor) value.get()).argb(),
                    argb -> setter.accept(new RigColor().setArgb(argb)),
                    ((RigColor) type.defaultValue()).argb(),
                    true);
        }
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(type.valueClass());
        if (accessor != IConfiguratorAccessor.DEFAULT) {
            return accessor.create(name, value, setter, true, null, null);
        }
        return new StringConfigurator(
                name,
                () -> type.format(value.get()),
                text -> {
                    try {
                        setter.accept(type.parse(text));
                    } catch (IllegalArgumentException e) {
                        // half typed: kept as it was until the text is a value again
                    }
                },
                type.format(type.defaultValue()),
                true);
    }
}
