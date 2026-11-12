package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Locale;

/**
 * Fires on the Nth <b>press</b> in a row, the moment it goes down — Minecraft's double tap
 * ({@code LocalPlayer.aiStep}: {@code jumpTriggerTime} for flight on space, {@code sprintTriggerTime}
 * for sprinting on W), which counts presses and does not care how long any of them is held.
 *
 * <p>⚠️ <b>Ours; Unreal has no trigger that does this.</b> Its {@link RepeatedTapTrigger} counts
 * <i>taps</i>: a press let go within its release time, fired on the last release. That is a
 * different gesture — a double tap whose second press is held, which is how a Minecraft player flies
 * up, never releases in time and never fires. Its Combo trigger could chain two presses, but Unreal
 * 5.8 deprecates it.
 *
 * <p>Stays {@code Ongoing} between presses, for the reason {@link RepeatedTapTrigger} gives.
 */
public final class RepeatedPressTrigger extends InputTrigger {

    public static final String ID = "es:repeated_press";

    @Configurable(name = "es.input.presses", tips = "es.input.presses.tip")
    @ConfigNumber(range = {1, 8})
    public int presses = 2;

    /**
     * How long after a press the next one still counts as part of the same sequence. Vanilla's is
     * {@code jumpTriggerTime = 7}, counted down on the tick it is set: six ticks.
     */
    @Configurable(name = "es.input.press_window_seconds", tips = "es.input.press_window_seconds.tip")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float repeatSeconds = 0.3f;

    private int pressesSoFar;
    private float expiresAt;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        if (pressesSoFar > 0 && context.now() > expiresAt) {
            pressesSoFar = 0; // the window closed with nothing in it
        }
        // the level's edge, or the ones the key callback counted inside the evaluation — the same
        // press seen twice when both saw it, so the larger rather than the sum
        int edges = Math.max(context.presses(), isActuated(value) && !isActuated(lastValue) ? 1 : 0);
        for (int i = 0; i < edges; i++) {
            pressesSoFar++;
            expiresAt = context.now() + repeatSeconds;
            if (pressesSoFar >= presses) {
                pressesSoFar = 0;
                return TriggerState.TRIGGERED;
            }
        }
        return pressesSoFar > 0 ? TriggerState.ONGOING : TriggerState.NONE;
    }

    @Override
    public void reset() {
        super.reset();
        pressesSoFar = 0;
        expiresAt = 0f;
    }

    /** How many presses of the sequence are in — ours, said the way {@link RepeatedTapTrigger#debugState} says taps. */
    @Override
    public String debugState() {
        return String.format(Locale.ROOT, "Repeated Presses:%d/%d", pressesSoFar, presses);
    }

    @Override
    public InputTrigger copy() {
        RepeatedPressTrigger copy = new RepeatedPressTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.presses = presses;
        copy.repeatSeconds = repeatSeconds;
        return copy;
    }
}
