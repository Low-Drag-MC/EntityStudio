package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.runtime.curve.RuntimeFloatCurve;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes a {@link RuntimeFloatCurve} field render as Unreal's curve Details row ({@link RuntimeFloatCurveConfigurator}) — what
 * Unreal registers {@code FCurveStructCustomization} for ({@code DetailCustomizations.cpp:334}).
 */
@LDLRegisterClient(name = "es_runtime_float_curve", registry = "ldlib2:configurator_accessor")
public class RuntimeFloatCurveAccessor extends TypesAccessor<RuntimeFloatCurve> {

    public RuntimeFloatCurveAccessor() {
        super(RuntimeFloatCurve.class);
    }

    @Override
    public RuntimeFloatCurve defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new RuntimeFloatCurve();
    }

    @Override
    public Configurator create(String name, Supplier<RuntimeFloatCurve> supplier, Consumer<RuntimeFloatCurve> consumer,
                               boolean forceUpdate, @Nullable Field field, @Nullable Object owner) {
        return new RuntimeFloatCurveConfigurator(name, supplier, consumer);
    }
}
