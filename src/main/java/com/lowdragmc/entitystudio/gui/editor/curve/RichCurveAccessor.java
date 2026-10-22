package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Makes every {@link RichCurve} field render as the one curve row ({@link CurveFieldConfigurator}, doc 53) — what Unreal
 * registers {@code FCurveStructCustomization} for ({@code DetailCustomizations.cpp:334}).
 */
@LDLRegisterClient(name = "es_rich_curve", registry = "ldlib2:configurator_accessor")
public class RichCurveAccessor extends TypesAccessor<RichCurve> {

    public RichCurveAccessor() {
        super(RichCurve.class);
    }

    @Override
    public RichCurve defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new RichCurve();
    }

    @Override
    public Configurator create(String name, Supplier<RichCurve> supplier, Consumer<RichCurve> consumer, boolean forceUpdate,
                               @Nullable Field field, @Nullable Object owner) {
        return new CurveFieldConfigurator(name, supplier, consumer);
    }
}
