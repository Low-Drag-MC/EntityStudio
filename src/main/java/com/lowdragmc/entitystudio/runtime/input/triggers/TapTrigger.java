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
 * <p>"Tap to interact, hold to open the wheel" is two actions on one key, this and a {@link HoldTrigger}, neither
 * knowing about the other.
 *
 * <p>Once the window passes it goes quiet until release, so a long hold does not fire a tap on the way up.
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

        // released after a short hold — including a press and a release between two evaluations, which shows no
        // level change at all
        boolean released = base == TriggerState.NONE && (isActuated(lastValue) || context.releases() > 0);
        if (released && before < releaseSeconds) {
            return TriggerState.TRIGGERED;
        }
        if (heldSeconds >= releaseSeconds) {
            // past the window: silent until let go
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
