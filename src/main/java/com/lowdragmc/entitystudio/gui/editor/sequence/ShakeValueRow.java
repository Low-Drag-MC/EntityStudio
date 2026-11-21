package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.camera.ShakeFunctions;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceRowType.Field;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.Constant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunctionConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.RandomConstant;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.configurator.NumberFunctionConfigurator;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.Curve;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.CurveConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.curve.RandomCurve;
import java.lang.annotation.Annotation;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The Details row of a shake value ({@link ShakeValue}): Photon's own number-function row, with its dropdown between a
 * constant, a random range, a curve over the section and a random pair of curves.
 *
 * <p>Photon's controls change the function they show in place, and report on every mouse move of a drag. So the
 * function shown is the row's own, and each report is written to the sequence at once, as a step of History that is
 * one with the row's step before it: a dragged curve is one step, and nothing waits unwritten for an undo or a save to
 * overtake.
 */
final class ShakeValueRow {

    private ShakeValueRow() {}

    /** As far as a number, or a curve's box, may be taken either way. */
    private static final float LIMIT = 10000f;

    @SuppressWarnings("unchecked")
    private static final Class<? extends NumberFunction>[] KINDS =
            new Class[] {Constant.class, RandomConstant.class, Curve.class, RandomCurve.class};

    /**
     * Photon reads what a number function may be from the annotation on the field that holds it. These rows have no
     * field, so the annotation is made here.
     */
    private record Range(float min, float max, float wheelDur, double defaultValue, CurveConfig curveConfig)
            implements NumberFunctionConfig {

        @Override
        public Class<? extends NumberFunction>[] types() {
            return KINDS.clone();
        }

        @Override
        public ConfigNumber.Type numberType() {
            return ConfigNumber.Type.FLOAT;
        }

        @Override
        public Class<? extends Annotation> annotationType() {
            return NumberFunctionConfig.class;
        }
    }

    /** The box a curve is first drawn in; its axis names are saved with the curve, so they are not translated. */
    private record Plot(float[] bound, String xAxis, String yAxis) implements CurveConfig {

        @Override
        public Class<? extends Annotation> annotationType() {
            return CurveConfig.class;
        }
    }

    /**
     * @param merged runs a change as one edit, one step of History with the step before it from the same source
     *               ({@code SequenceFields.add})
     */
    static Configurator of(
            Field field, Map<String, Object> values, SequenceDocument document, BiConsumer<Object, Runnable> merged) {
        String key = field.key();
        ShakeValue initial = (ShakeValue) field.initial();
        // what the sequence had when the function shown was made of it, or was last written from it
        ShakeValue[] had = {read(values, key, initial)};
        NumberFunction[] shown = {ShakeFunctions.functionOf(had[0])};
        // this row's steps of History are one step while nothing else is done between them
        Object source = new Object();
        return new NumberFunctionConfigurator(
                field.label(),
                () -> {
                    ShakeValue now = read(values, key, initial);
                    if (!now.equals(had[0])) {
                        // not what was written from here: changed from elsewhere (a paste), or a change the
                        // sequence refused (it cannot be written). Shown anew, as the sequence has it
                        had[0] = now;
                        shown[0] = ShakeFunctions.functionOf(now);
                    }
                    return shown[0];
                },
                function -> {
                    shown[0] = function;
                    ShakeValue value = ShakeFunctions.of(function);
                    if (value.equals(had[0])) {
                        return;
                    }
                    had[0] = value;
                    merged.accept(source, () -> {
                        values.put(key, value);
                        document.touch();
                    });
                },
                true,
                new Range(
                        -LIMIT,
                        LIMIT,
                        (field.max() - field.min()) / 20f,
                        initial.constant(),
                        new Plot(new float[] {field.min(), field.max()}, "duration", key)));
    }

    private static ShakeValue read(Map<String, Object> values, String key, ShakeValue initial) {
        Object value = values.get(key);
        if (value instanceof ShakeValue shake) {
            return shake;
        }
        return value instanceof Number number ? ShakeValue.of(number.floatValue()) : initial;
    }
}
