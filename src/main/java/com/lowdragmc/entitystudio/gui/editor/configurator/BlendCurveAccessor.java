package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes a {@link BlendCurve} field render as the {@link BlendCurveConfigurator plot with handles}
 * — the companion of {@link GameplayTagAccessor}, so a notify that carries a drawn easing (a
 * Motion Warping window's added translation) gets the same editor a transition's blend mode has,
 * from one {@code @Configurable} line.
 */
@LDLRegisterClient(name = "es_blend_curve", registry = "ldlib2:configurator_accessor")
public class BlendCurveAccessor extends TypesAccessor<BlendCurve> {

    public BlendCurveAccessor() {
        super(BlendCurve.class);
    }

    @Override
    public BlendCurve defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return BlendCurve.LINEAR;
    }

    @Override
    public Configurator create(String name, Supplier<BlendCurve> supplier, Consumer<BlendCurve> consumer,
                               boolean forceUpdate, @Nullable Field field, @Nullable Object owner) {
        // a curve drawn under a Custom blend wherever a settings table carries one: its interpolation is the author's
        return new BlendCurveConfigurator(name,
                () -> supplier.get() == null ? BlendCurve.LINEAR : supplier.get(),
                consumer).withInterpolation();
    }
}
