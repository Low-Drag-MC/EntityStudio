package com.lowdragmc.entitystudio.runtime.input.modifiers;

import com.lowdragmc.entitystudio.runtime.input.InputModifier;
import com.lowdragmc.entitystudio.runtime.input.InputValue;

/**
 * Multiplies by the time since the previous evaluation — Unreal's {@code UInputModifierScaleByDeltaTime}.
 *
 * <p>For an action whose value is a rate: "turn at 90°/s" becomes "turn this many degrees now". Evaluation runs per
 * rendered frame, so without it such an action scales with the frame rate. Rarely right for a movement action, since
 * the solver already integrates; often right for a camera or menu-scroll action.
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
