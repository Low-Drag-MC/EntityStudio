package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Fires when the value is pressed and released again inside {@link #releaseSeconds} — Unreal's
 * {@code UInputTriggerTap}.
 *
 * <p>The other half of a hold: "tap to interact, hold to open the wheel" is two actions on one key,
 * this trigger and a {@link HoldTrigger}, and neither needs to know about the other.
 *
 * <p>Once the window passes, the trigger goes quiet until the value is released — so holding a key
 * down for a minute does not fire a tap on the way back up.
 */
public final class TapTrigger extends TimedTrigger {

    public static final String ID = "es:tap";

    @Configurable(name = "es.input.tap_release_seconds", tips = "es.input.tap_release_seconds.tip")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float releaseSeconds = 0.2f;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        float before = heldSeconds;
        TriggerState base = super.update(context, value, deltaSeconds);

        // released, and it was not held long — including a press and a release inside one tick,
        // which has no level change to see at all
        boolean released = base == TriggerState.NONE && (isActuated(lastValue) || context.releases() > 0);
        if (released && before < releaseSeconds) {
            return TriggerState.TRIGGERED;
        }
        if (heldSeconds >= releaseSeconds) {
            // past the window: stay silent until it is let go, or a long hold would fire on release
            return TriggerState.NONE;
        }
        return base;
    }

    @Override
    public InputTrigger copy() {
        TapTrigger copy = new TapTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.releaseSeconds = releaseSeconds;
        return copy;
    }
}
