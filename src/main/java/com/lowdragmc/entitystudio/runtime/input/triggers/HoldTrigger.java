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
 * <p>The demo's "hold C to go prone" is this. Note what it gives away for free: the action is
 * {@code Ongoing} for the whole approach, so the prefab can play a crouching transition before the
 * mode changes, and it is {@code Canceled} if the key is released early — which is a different event
 * from {@code Completed}, so "you let go too soon" and "you stood back up" are distinguishable.
 */
public final class HoldTrigger extends TimedTrigger {

    public static final String ID = "es:hold";

    @Configurable(name = "es.input.hold_seconds", tips = "es.input.hold_seconds.tip")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float holdSeconds = 1f;

    /**
     * Fire once on reaching the threshold, or keep firing while it stays held.
     *
     * <p>Off by default, matching Unreal. "Hold to go prone" wants it off — the mode wants to be
     * told every tick that prone is still wanted, because the request is a level and the server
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
     * ⚠️ <b>One deliberate deviation from Unreal, in the last condition.</b>
     *
     * <p>{@code UInputTriggerHold} sets {@code bTriggered = HeldDuration >= HoldTimeThreshold} and
     * nothing else. That is correct for every threshold above zero, because the duration is reset
     * the moment the value stops being actuated — but at a threshold of <b>zero</b> the comparison
     * is true for ever, so the action fires permanently after the first press and never stops. Zero
     * is a number an author can type. Requiring the base state to be alive costs a branch and makes
     * "hold for 0 seconds" mean the obvious thing.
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

    /** How far to the threshold — Unreal's {@code UInputTriggerHold::GetDebugState} ({@code InputTriggers.h:340}). */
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
