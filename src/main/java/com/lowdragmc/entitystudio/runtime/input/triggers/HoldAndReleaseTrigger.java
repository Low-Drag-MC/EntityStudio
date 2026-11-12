package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Fires when the value is released after being held at least {@link #holdSeconds} — Unreal's
 * {@code UInputTriggerHoldAndRelease}.
 *
 * <p>A charged shot. Note the ordering below, which Unreal comments on and is easy to get wrong:
 * the duration for <b>this</b> tick is computed before the base class resets it, or a release that
 * lands exactly on the threshold tick would compare against a duration of zero and never fire.
 */
public final class HoldAndReleaseTrigger extends TimedTrigger {

    public static final String ID = "es:hold_and_release";

    @Configurable(name = "es.input.hold_seconds", tips = "es.input.hold_and_release_seconds.tip")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float holdSeconds = 0.5f;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        float thisTick = isActuated(value) ? heldSeconds + deltaSeconds : heldSeconds;
        TriggerState base = super.update(context, value, deltaSeconds);
        if (base == TriggerState.NONE && thisTick >= holdSeconds && thisTick > 0f) {
            return TriggerState.TRIGGERED;
        }
        return base;
    }

    @Override
    public InputTrigger copy() {
        HoldAndReleaseTrigger copy = new HoldAndReleaseTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.holdSeconds = holdSeconds;
        return copy;
    }
}
