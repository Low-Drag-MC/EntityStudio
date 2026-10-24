package com.lowdragmc.entitystudio.core.effects;

import org.jetbrains.annotations.Nullable;

/**
 * What a periodic effect's clock does when it stops being inhibited — Unreal's
 * {@code EGameplayEffectPeriodInhibitionRemovedPolicy} ({@code GameplayEffect.h:735-746}), {@code NeverReset} by
 * default ({@code GameplayEffect.cpp:188}). While inhibited the clock runs on and its ticks do nothing, as Unreal's
 * period timer does ({@code GameplayEffect.cpp:4765}).
 */
public enum PeriodInhibitionPolicy {
    /** The ticks carry on as if it had never been inhibited. */
    NEVER_RESET,
    /** The next tick is a whole period after it wakes. */
    RESET_PERIOD,
    /**
     * It ticks on the next game tick after it wakes — Unreal's {@code SetTimerForNextTick} ({@code GameplayEffect.cpp:4649-4652})
     * — and the next is a whole period after it woke.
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
