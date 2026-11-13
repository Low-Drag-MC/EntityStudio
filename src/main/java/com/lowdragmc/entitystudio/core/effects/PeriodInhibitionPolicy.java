package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * What a periodic effect's clock does when it stops being inhibited — Unreal's
 * {@code EGameplayEffectPeriodInhibitionRemovedPolicy}, {@code NeverReset} by default. While inhibited the clock runs
 * on and its ticks do nothing, as Unreal's period timer does ({@code InternalExecutePeriodicGameplayEffect}).
 */
public enum PeriodInhibitionPolicy {
    /** The ticks carry on as if it had never been inhibited. */
    NEVER_RESET,
    /** The next tick is a whole period after it wakes. */
    RESET_PERIOD,
    /**
     * It ticks on the next game tick after it wakes — Unreal's {@code SetTimerForNextTick} — and the next is a whole
     * period after it woke.
     */
    EXECUTE_AND_RESET_PERIOD;

    public static PeriodInhibitionPolicy byName(@Nullable String name) {
        if (name != null) {
            for (PeriodInhibitionPolicy value : values()) {
                if (value.name().equalsIgnoreCase(name)) {
                    return value;
                }
            }
        }
        return NEVER_RESET;
    }
}
