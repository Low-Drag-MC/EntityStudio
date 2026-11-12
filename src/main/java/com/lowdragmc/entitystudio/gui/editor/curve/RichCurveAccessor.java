package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.CurvePresets;
import com.lowdragmc.entitystudio.core.curve.ReadAsLinearWhenEmpty;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.gui.editor.configurator.AlphaBlendOptionAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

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
    public Configurator create(
            String name,
            Supplier<RichCurve> supplier,
            Consumer<RichCurve> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        if (field != null
                && owner != null
                && field.equals(AlphaBlendOptionAccessor.curveUnderOption(owner.getClass()))) {
            // drawn under its blend option's Custom (AlphaBlendOptionAccessor), not as a row of its own that, under any
            // other shape, would edit something nothing reads
            var none = new Configurator("");
            none.setDisplay(false);
            return none;
        }
        if (field != null && field.isAnnotationPresent(ReadAsLinearWhenEmpty.class)) {
            // edited as a copy, so that the Linear shown for an empty curve is not written into it before anybody edits
            // it
            HeldCurve held = HeldCurve.ofCopy(supplier, consumer).showEmptyAs(CurvePresets::linear);
            return new CurveFieldConfigurator(name, held::get, held::set);
        }
        return new CurveFieldConfigurator(name, supplier, consumer);
    }
}
