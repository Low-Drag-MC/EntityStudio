package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes an {@link AlphaBlendOption} field render as {@link BlendCurveConfigurator#optionSelector} — every shape drawn,
 * and the owner's own {@link BlendCurve} field under {@code Custom} only — wherever LDLib2 draws a class from its
 * {@code @Configurable} fields: a notify (a Motion Warping window's Added Translation Easing), a component. The
 * transition's row, from one {@code @Configurable} line, as {@link BlendCurveAccessor} gives the curve.
 *
 * <p>Above LDLib2's enum accessor ({@code priority}), which would otherwise take the field as any enum: a list of
 * names with no shapes, and the curve beside it always editable whatever was picked — Unreal hides it
 * ({@code EditCondition="AddTranslationEasingFunc==EAlphaBlendOption::Custom", EditConditionHides},
 * {@code RootMotionModifier.h:384-386}).
 */
@LDLRegisterClient(name = "es_alpha_blend_option", registry = "ldlib2:configurator_accessor", priority = 1)
public class AlphaBlendOptionAccessor extends TypesAccessor<AlphaBlendOption> {

    public AlphaBlendOptionAccessor() {
        super(AlphaBlendOption.class);
    }

    @Override
    public AlphaBlendOption defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return AlphaBlendOption.DEFAULT;
    }

    @Override
    public Configurator create(String name, Supplier<AlphaBlendOption> supplier, Consumer<AlphaBlendOption> consumer,
                               boolean forceUpdate, @Nullable Field field, @Nullable Object owner) {
        Field curve = owner == null ? null : curveUnderOption(owner.getClass());
        Supplier<BlendCurve> drawn = curve == null ? () -> null : () -> read(curve, owner);
        return BlendCurveConfigurator.optionSelector(name,
                () -> supplier.get() == null ? AlphaBlendOption.DEFAULT : supplier.get(), consumer,
                AlphaBlendOption.DEFAULT, forceUpdate, EnumAccessor::getEnumDisplayKey, drawn,
                curve == null ? null : () -> {
                    Configurable configurable = curve.getAnnotation(Configurable.class);
                    var row = new BlendCurveConfigurator(configurable.name(),
                            () -> read(curve, owner), value -> write(curve, owner, value)).withInterpolation();
                    row.setTips(configurable.tips());
                    return row;
                });
    }

    /**
     * The {@code @Configurable} {@link BlendCurve} a class's blend option draws under {@code Custom} — its first, the
     * class's or an ancestor's — or null when the class has no blend option to draw it under.
     */
    @Nullable
    static Field curveUnderOption(Class<?> owner) {
        Field curve = null;
        boolean option = false;
        for (Class<?> type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !field.isAnnotationPresent(Configurable.class)) {
                    continue;
                }
                if (field.getType() == AlphaBlendOption.class) {
                    option = true;
                } else if (curve == null && field.getType() == BlendCurve.class) {
                    curve = field;
                }
            }
        }
        return option ? curve : null;
    }

    private static BlendCurve read(Field curve, Object owner) {
        try {
            curve.setAccessible(true);
            BlendCurve value = (BlendCurve) curve.get(owner);
            return value == null ? BlendCurve.LINEAR : value;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** As LDLib2's own parser writes a field it draws: straight into it. */
    private static void write(Field curve, Object owner, BlendCurve value) {
        try {
            curve.setAccessible(true);
            curve.set(owner, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
