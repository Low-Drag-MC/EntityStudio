package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * Fires every evaluation the value is actuated — Unreal's {@code UInputTriggerDown}.
 *
 * <p>What "walk forward" wants, and how an action with no triggers behaves anyway. Worth declaring when the threshold
 * matters: a stick that should only count past 30% is this with {@code actuationThreshold = 0.3}.
 */
public final class DownTrigger extends InputTrigger {

    public static final String ID = "es:down";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        return isActuated(value) ? TriggerState.TRIGGERED : TriggerState.NONE;
    }

    @Override
    public InputTrigger copy() {
        DownTrigger copy = new DownTrigger();
        copy.actuationThreshold = actuationThreshold;
        return copy;
    }
}
