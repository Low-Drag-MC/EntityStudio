package com.lowdragmc.entitystudio.runtime.input.triggers;

import com.lowdragmc.entitystudio.runtime.input.InputTrigger;
import com.lowdragmc.entitystudio.runtime.input.InputValue;
import com.lowdragmc.entitystudio.runtime.input.TriggerContext;
import com.lowdragmc.entitystudio.runtime.input.TriggerState;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Locale;

/**
 * Fires every {@link #intervalSeconds} while held — Unreal's {@code UInputTriggerPulse}. Key repeat,
 * an auto-firing weapon, a menu that scrolls while you lean on the stick.
 */
public final class PulseTrigger extends TimedTrigger {

    public static final String ID = "es:pulse";

    /** Fire immediately on the first tick, or wait out one interval first. */
    @Configurable(name = "es.input.trigger_on_start", tips = "es.input.trigger_on_start.tip")
    public boolean triggerOnStart = true;

    @Configurable(name = "es.input.interval_seconds", tips = "es.input.interval_seconds.tip")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float intervalSeconds = 1f;

    /** How many times it may fire per hold. Zero is unlimited. */
    @Configurable(name = "es.input.trigger_limit", tips = "es.input.trigger_limit.tip")
    @ConfigNumber(range = {0, 100})
    public int limit = 0;

    private int fired;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public TriggerState update(TriggerContext context, InputValue value, float deltaSeconds) {
        TriggerState base = super.update(context, value, deltaSeconds);
        if (base == TriggerState.NONE) {
            fired = 0;
            return base;
        }
        if (limit > 0 && fired >= limit) {
            return TriggerState.NONE;
        }
        // How many intervals have elapsed; the first one is free when triggerOnStart.
        // ⚠️ Strictly greater, matching Unreal: with >= and an interval that is an exact multiple of
        // the tick length, whether a pulse lands on a given tick depends on float accumulation error
        // rather than on the numbers — so the same configuration would fire at different times on
        // different machines, which for an input this feeds is a desync.
        float due = triggerOnStart ? fired * intervalSeconds : (fired + 1) * intervalSeconds;
        if (heldSeconds > due) {
            fired++;
            return TriggerState.TRIGGERED;
        }
        return TriggerState.ONGOING;
    }

    @Override
    public void reset() {
        super.reset();
        fired = 0;
    }

    /**
     * How many pulses of how many, and the interval — Unreal's {@code UInputTriggerPulse::GetDebugState}
     * ({@code InputTriggers.h:483}), its numbers as it writes them: the first after "Interval" is the held time
     * over (pulses so far + 1) intervals. ⚠️ A zero interval writes zero there, where Unreal divides by it.
     */
    @Override
    public String debugState() {
        if (heldSeconds == 0f) {
            return "";
        }
        float due = intervalSeconds * (fired + 1);
        return String.format(
                Locale.ROOT,
                "Triggers:%d/%d, Interval:%.2f/%.2f",
                fired,
                limit,
                due > 0f ? heldSeconds / due : 0f,
                intervalSeconds);
    }

    @Override
    public InputTrigger copy() {
        PulseTrigger copy = new PulseTrigger();
        copy.actuationThreshold = actuationThreshold;
        copy.triggerOnStart = triggerOnStart;
        copy.intervalSeconds = intervalSeconds;
        copy.limit = limit;
        return copy;
    }
}
