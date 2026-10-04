package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;

import java.util.Locale;

/**
 * Base for triggers that care how long something has been held — Unreal's
 * {@code UInputTriggerTimedBase}.
 *
 * <p>Goes {@code Ongoing} on actuation and counts; never fires by itself. Subclasses decide what the
 * duration means.
 *
 * <p><b>Held duration, not a tick count.</b> Seconds are what an author types and what stays right
 * if the tick rate ever changes; a count of ticks is neither.
 */
public abstract class TimedTrigger extends InputTrigger {

    /** How long the value has been continuously actuated, in seconds. Reset the moment it is not. */
    protected float heldSeconds;

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        if (isActuated(value)) {
            heldSeconds += deltaSeconds;
            return TriggerState.ONGOING;
        }
        heldSeconds = 0f;
        return TriggerState.NONE;
    }

    @Override
    public void reset() {
        super.reset();
        heldSeconds = 0f;
    }

    /**
     * How long it has been held, while it is — Unreal's {@code UInputTriggerTimedBase::GetDebugState}
     * ({@code InputTriggers.h:247}), which a tap and a hold-and-release say too, having nothing of their own.
     */
    @Override
    public String debugState() {
        return heldSeconds != 0f ? String.format(Locale.ROOT, "Held:%.2f", heldSeconds) : "";
    }
}
