package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Locale;

/**
 * Fires on N taps in a row — Unreal's {@code UInputTriggerRepeatedTap}. Set {@link #taps} to 2 and
 * this is a double tap: dash, dodge-roll, sprint-toggle.
 *
 * <p><b>Needs an absolute clock, not an accumulated duration</b>, because the gap it measures is the
 * time when <i>nothing</i> is held — there is no "held" to accumulate. {@link TriggerContext#now()}
 * supplies it, rather than a system clock, so a test can drive the gap without sleeping.
 *
 * <p>Stays {@code Ongoing} between taps: without that, the first tap would report
 * {@code Started → Canceled} and a consumer watching for a cancel would see one every time somebody
 * merely started a double tap.
 */
public final class RepeatedTapTrigger extends TimedTrigger {

    public static final String ID = "es:repeated_tap";

    @Configurable(name = "es.input.taps", tips = "es.input.taps.tip")
    @ConfigNumber(range = {1, 8})
    public int taps = 2;

    /** How long after a tap the next one still counts as part of the same sequence. */
    @Configurable(name = "es.input.repeat_seconds", tips = "es.input.repeat_seconds.tip")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float repeatSeconds = 0.5f;

    /** Each individual tap still has to be a tap rather than a hold. */
    @Configurable(name = "es.input.tap_release_seconds", tips = "es.input.repeat_release_seconds.tip")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float releaseSeconds = 0.2f;

    private int tapsSoFar;
    private float expiresAt;
    private boolean awaiting;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        float before = heldSeconds;
        TriggerState base = super.update(context, value, deltaSeconds);

        if (awaiting && context.now() > expiresAt) {
            // the window closed with nothing in it
            tapsSoFar = 0;
            awaiting = false;
        }

        boolean released = base == TriggerState.NONE && (isActuated(lastValue) || context.releases() > 0);
        if (released && before < releaseSeconds) {
            tapsSoFar++;
            expiresAt = context.now() + repeatSeconds;
            if (tapsSoFar >= taps) {
                tapsSoFar = 0;
                awaiting = false;
                return TriggerState.TRIGGERED;
            }
            awaiting = true;
            return TriggerState.ONGOING;
        }
        if (heldSeconds >= releaseSeconds) {
            // held too long to be a tap: the sequence is over
            tapsSoFar = 0;
            awaiting = false;
            return TriggerState.NONE;
        }
        return awaiting ? TriggerState.ONGOING : base;
    }

    @Override
    public void reset() {
        super.reset();
        tapsSoFar = 0;
        expiresAt = 0f;
        awaiting = false;
    }

    /**
     * How many taps of the sequence are in — Unreal's {@code UInputTriggerRepeatedTap::GetDebugState}
     * ({@code InputTriggers.cpp:331}), which says it always, idle or not; its held time, which the timed base
     * would say, it leaves out as Unreal's does.
     */
    @Override
    public String debugState() {
        return String.format(Locale.ROOT, "Repeated Taps:%d/%d", tapsSoFar, taps);
    }

    @Override
    public InputTrigger copy() {
        RepeatedTapTrigger copy = new RepeatedTapTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.taps = taps;
        copy.repeatSeconds = repeatSeconds;
        copy.releaseSeconds = releaseSeconds;
        return copy;
    }
}
