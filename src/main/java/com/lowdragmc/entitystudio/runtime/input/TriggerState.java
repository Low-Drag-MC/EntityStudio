package com.lowdragmc.entitystudio.runtime.input;

/**
 * How far along a trigger is this tick — Unreal's {@code ETriggerState}.
 *
 * <p>Three values is why triggers compose: every trigger reduces to one of these, and {@link TriggerGroup} combines
 * them by a fixed rule without knowing what any of them are.
 *
 * <p>The declaration order is used: a group takes the minimum of two states (Unreal's
 * {@code FMath::Min(TriggerState, PrevState)} in {@code UEnhancedPlayerInput}).
 */
public enum TriggerState {

    /** Nothing is happening, or what was happening has stopped. */
    NONE,

    /**
     * Being watched, not yet met — a hold that has not reached its threshold. Lets a UI draw a charge bar before the
     * action fires, and is why a hold is one action rather than two.
     */
    ONGOING,

    /** The condition is met. */
    TRIGGERED
}
