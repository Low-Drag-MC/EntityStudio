package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Locale;

/**
 * Fires once the value has been held for {@link #holdSeconds} — Unreal's {@code UInputTriggerHold}.
 *
 * <p>"Hold C to go prone". The action is {@code Ongoing} for the whole approach, so a transition can play before the
 * mode changes, and {@code Canceled} if released early — a different event from {@code Completed}, so "let go too
 * soon" and "stood back up" are distinguishable.
 */
public final class HoldTrigger extends TimedTrigger {

    public static final String ID = "es:hold";

    @Configurable(name = "es.input.hold_seconds", tips = "es.input.hold_seconds.tip")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float holdSeconds = 1f;

    /**
     * Fire once on reaching the threshold, or keep firing while held. Off by default, as in Unreal: "hold to go
     * prone" wants to restate every tick that prone is still wanted, because the request is a level and the server
     * reproduces it from the level.
     */
    @Configurable(name = "es.input.one_shot", tips = "es.input.one_shot.tip")
    public boolean oneShot = false;

    private boolean fired;

    @Override
    public String id() {
        return ID;
    }

    /**
     * Deviates from Unreal in requiring the base state to be alive. Unreal's
     * {@code bTriggered = HeldDuration >= HoldTimeThreshold} is right for any threshold above zero, since the duration
     * resets on release, but at zero it stays true and the action fires for ever after the first press.
     */
    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        TriggerState base = super.update(context, value, deltaSeconds);
        boolean first = !fired;
        fired = heldSeconds >= holdSeconds && base != TriggerState.NONE;
        if (fired) {
            return (first || !oneShot) ? TriggerState.TRIGGERED : TriggerState.NONE;
        }
        return base;
    }

    @Override
    public void reset() {
        super.reset();
        fired = false;
    }

    /** How far to the threshold — Unreal's {@code UInputTriggerHold::GetDebugState}. */
    @Override
    public String debugState() {
        return heldSeconds != 0f ? String.format(Locale.ROOT, "Hold:%.2f/%.2f", heldSeconds, holdSeconds) : "";
    }

    @Override
    public InputTrigger copy() {
        HoldTrigger copy = new HoldTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.holdSeconds = holdSeconds;
        copy.oneShot = oneShot;
        return copy;
    }
}
