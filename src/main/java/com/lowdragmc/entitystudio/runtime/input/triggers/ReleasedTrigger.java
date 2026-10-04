package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

/**
 * Ongoing while held, fires once on release — Unreal's {@code UInputTriggerReleased}.
 *
 * <p>The {@code Ongoing} half is not decoration: it is what makes the action report
 * {@link com.lowdragmc.entitystudio.runtime.input.TriggerEvent#STARTED} when the key goes down, so a UI
 * can show "release to throw" for the whole time it is held.
 */
public final class ReleasedTrigger extends InputTrigger {

    public static final String ID = "es:released";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        if (isActuated(value)) {
            return TriggerState.ONGOING;
        }
        // …or it was held a moment ago, including a press and a release inside one tick
        if (isActuated(lastValue) || context.releases() > 0) {
            return TriggerState.TRIGGERED;
        }
        return TriggerState.NONE;
    }

    /** That it is held, waiting to be let go — Unreal's {@code UInputTriggerReleased::GetDebugState} ({@code InputTriggers.h:308}). */
    @Override
    public String debugState() {
        return isActuated(lastValue) ? "Released:Held" : "";
    }

    @Override
    public InputTrigger copy() {
        ReleasedTrigger copy = new ReleasedTrigger();
        copy.actuationThreshold = actuationThreshold;
        return copy;
    }
}
