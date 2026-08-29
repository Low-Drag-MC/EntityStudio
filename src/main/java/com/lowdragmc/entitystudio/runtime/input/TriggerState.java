package com.lowdragmc.entitystudio.runtime.input;

/**
 * How far along a trigger is this tick — Unreal's {@code ETriggerState}
 * ({@code InputTriggers.h:18}).
 *
 * <p>Three values and no more, which is the whole reason triggers compose: every trigger, however
 * complicated, reduces to one of these, and {@link TriggerGroup} combines them by a fixed rule
 * rather than by knowing what any of them are.
 *
 * <p><b>Ordered</b>, and the order is used: a group takes the minimum of two states in one place
 * ({@code FMath::Min(TriggerState, PrevState)} in {@code UEnhancedPlayerInput}), which only means
 * anything if "less far along" is a thing you can say.
 */
public enum TriggerState {

    /** Nothing is happening, or what was happening has stopped. */
    NONE,

    /**
     * Being watched, not yet met — a hold that has not reached its threshold.
     *
     * <p>This is the state that makes a UI able to draw a charge bar without the action having
     * fired, and it is why a hold is one action rather than two.
     */
    ONGOING,

    /** The condition is met. */
    TRIGGERED
}
