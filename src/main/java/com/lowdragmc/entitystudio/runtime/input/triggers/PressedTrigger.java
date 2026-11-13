package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * Fires once, when the value becomes actuated — Unreal's {@code UInputTriggerPressed}.
 *
 * <p>The edge is not only the level change: a key that goes down and up between two evaluations has the same level
 * at both ends, as if untouched. So the condition is "actuated now and not before, or {@link TriggerContext#presses()}
 * counted one".
 */
public final class PressedTrigger extends InputTrigger {

    public static final String ID = "es:pressed";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        boolean edge = (isActuated(value) && !isActuated(lastValue)) || context.presses() > 0;
        return edge ? TriggerState.TRIGGERED : TriggerState.NONE;
    }

    /**
     * That the key is still down, so a press that will not fire again until it comes up says why — Unreal's
     * {@code UInputTriggerPressed::GetDebugState}.
     */
    @Override
    public String debugState() {
        return isActuated(lastValue) ? "Pressed:Held" : "";
    }

    @Override
    public InputTrigger copy() {
        PressedTrigger copy = new PressedTrigger();
        copy.actuationThreshold = actuationThreshold;
        return copy;
    }
}
