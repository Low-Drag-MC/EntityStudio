package com.lowdragmc.entitystudio.core.effects;

/**
 * <b>What happens when an effect lands on somebody who already has it</b> — Unreal's four stacking
 * enums ({@code GameplayEffectTypes.h:177}, {@code GameplayEffect.h:698-733}), together because they
 * are one decision with four parts and an author reads them as one paragraph.
 *
 * <p>⚠️ The default — {@link Type#NONE} — is that there is no such thing as "already has it": every
 * application is its own instance, with its own duration, and five poisons are five poisons. That is
 * right far more often than it sounds, and it is Unreal's default too.
 */
public final class Stacking {

    private Stacking() {
    }

    /** Whether applications combine at all, and what counts as "the same" — {@code EGameplayEffectStackingType}. */
    public enum Type {
        /** No stacking. Each application is a separate instance. */
        NONE,
        /** Stacks only when the <b>same applier</b> reapplies it: two archers poison independently. */
        AGGREGATE_BY_SOURCE,
        /** Stacks per target, whoever applied it: a bleed is a bleed however many blades caused it. */
        AGGREGATE_BY_TARGET;

        public static Type byName(String name) {
            return named(values(), name, NONE);
        }
    }

    /** What a new stack does to the remaining time — {@code EGameplayEffectStackingDurationPolicy}. */
    public enum DurationPolicy {
        /** The clock restarts. The ordinary "reapplying a buff refreshes it". */
        REFRESH_ON_SUCCESSFUL_APPLICATION,
        /** ⚠️ The clock is never touched: the effect ends when the FIRST application would have. */
        NEVER_REFRESH,
        /** The new application's duration is <b>added</b> to what is left. */
        EXTEND_DURATION;

        public static DurationPolicy byName(String name) {
            return named(values(), name, REFRESH_ON_SUCCESSFUL_APPLICATION);
        }
    }

    /** What a new stack does to a periodic effect's tick — {@code EGameplayEffectStackingPeriodPolicy}. */
    public enum PeriodPolicy {
        /**
         * The period starts over: progress towards the next tick is <b>discarded</b>, and an effect that executes on
         * application executes again on the next tick, as the period's first (Unreal's {@code SetTimerForNextTick},
         * {@code GameplayEffect.cpp:4494-4507}). ⚠️ Without that, reapplied fast enough it never ticks.
         * <b>Unreal's default</b> ({@code :193}).
         */
        RESET_ON_SUCCESSFUL_APPLICATION,
        /** The tick keeps its own rhythm whatever arrives. */
        NEVER_RESET;

        public static PeriodPolicy byName(String name) {
            return named(values(), name, RESET_ON_SUCCESSFUL_APPLICATION);
        }
    }

    /** What happens when a stacked effect's time runs out — {@code EGameplayEffectStackingExpirationPolicy}. */
    public enum ExpirationPolicy {
        /** All of it goes at once. */
        CLEAR_ENTIRE_STACK,
        /** One stack falls off and the clock restarts — the "stacks decay one at a time" shape. */
        REMOVE_SINGLE_STACK_AND_REFRESH_DURATION,
        /** ⚠️ The clock restarts and nothing is removed: effectively infinite until something else ends it. */
        REFRESH_DURATION;

        public static ExpirationPolicy byName(String name) {
            return named(values(), name, CLEAR_ENTIRE_STACK);
        }
    }

    private static <E extends Enum<E>> E named(E[] values, String name, E fallback) {
        if (name != null) {
            for (E value : values) {
                if (value.name().equalsIgnoreCase(name)) {
                    return value;
                }
            }
        }
        return fallback;
    }
}
