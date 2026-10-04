package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * Fires once, on the tick the value becomes actuated — Unreal's {@code UInputTriggerPressed}.
 *
 * <p>⚠️ <b>The edge is not only the level change.</b> This runtime samples once per simulation tick,
 * so a key that goes down and up inside 50 ms has the same level at both ends of the tick as one
 * nobody touched — and 50 ms is well within a human tap. So the condition is "actuated now and not
 * before, <b>or</b> {@link TriggerContext#presses()} counted one". Unreal has no equivalent because
 * it evaluates per frame; we do not, because the request this feeds is per tick.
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
     * That the key is still down — so a press that will not fire again until it comes up says why. Unreal's
     * {@code UInputTriggerPressed::GetDebugState} ({@code InputTriggers.h:289}).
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
