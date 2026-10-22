package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;

/**
 * <b>A float curve asset</b> — Unreal's {@code UCurveFloat} ({@code CurveFloat.h:29-55}): one {@link RichCurve}, kept in the
 * curve library to be copied into a curve field (doc 53 — nothing names it at run time). A new one is Unreal's bare new
 * object: no keys, no default value, constant at both ends ({@code EditorFactories.cpp:7176-7196}).
 *
 * <p>⚠️ The library's object is shared by everything reading it: change a copy.
 */
public final class CurveFloat {

    /** Unreal's {@code FloatCurve}. */
    public final RichCurve floatCurve = new RichCurve();
    /**
     * Unreal's {@code bIsEventCurve}: kept, but nothing reads it — in Unreal only the Blueprint Timeline editor does
     * ({@code STimelineEditor.cpp:754, 1385, 1882}).
     */
    public boolean isEventCurve;

    public CurveFloat() {
    }

    /** Another asset with copies of the keys. */
    public CurveFloat copy() {
        CurveFloat copy = new CurveFloat();
        copy.floatCurve.set(floatCurve);
        copy.isEventCurve = isEventCurve;
        return copy;
    }

    /** Unreal's {@code GetFloatValue} ({@code CurveFloat.cpp:45-48}): the curve at {@code time}, 0 when it has nothing. */
    public float getFloatValue(float time) {
        return floatCurve.eval(time);
    }

    /** Unreal's {@code UCurveBase::GetTimeRange}: its one curve's. */
    public RichCurve.Range timeRange() {
        return floatCurve.timeRange();
    }

    /** Unreal's {@code UCurveBase::GetValueRange}: its one curve's. */
    public RichCurve.Range valueRange() {
        return floatCurve.valueRange();
    }
}
