package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;

/**
 * Multiplies by the tick length — Unreal's {@code UInputModifierScaleByDeltaTime}.
 *
 * <p>For an action whose value is a <b>rate</b>: "turn at 90°/s" becomes "turn this many degrees
 * this tick". Rarely what a movement action wants, because the solver already integrates; commonly
 * what a camera or a menu-scroll action wants.
 *
 * <p>⚠️ At a fixed 20 Hz this is a constant multiply, which makes it feel pointless — until the
 * evaluation runs at any other rate, at which point an action without it doubles when the rate does.
 * Costing nothing and being right is better than being removed and re-derived.
 */
public final class ScaleByDeltaTimeModifier extends InputModifier {

    public static final String ID = "es:scale_by_delta_time";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public InputValue modify(InputValue value, float deltaSeconds) {
        return value.times(deltaSeconds);
    }

    @Override
    public InputModifier copy() {
        return new ScaleByDeltaTimeModifier();
    }
}
