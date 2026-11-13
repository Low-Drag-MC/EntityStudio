package com.lowdragmc.entitystudio.core.movement;

/**
 * How {@link MoveInput#intent} is to be read — Unreal's {@code EMoveInputType}, two of its four. {@code Invalid} is an
 * unset value, which a Java enum field with a default does not have. {@code None} ("no move input of any type") is
 * what Unreal's modes see with no character inputs at all, and they answer it with a velocity of zero
 * ({@code UMovementUtils::ComputeVelocity}, the else branch): a mover with no inputs stops dead. Here a request with
 * no character block leaves a zero directional intent, which brakes, on purpose: a knockback or a montage's travel on
 * a body nobody steers would otherwise be erased on the next tick.
 */
public enum MoveInputType {

    /**
     * "Move this way, this hard": each push a direction with a magnitude up to one, summed and
     * clamped to the unit ball — half a stick is half speed. Unreal's {@code DirectionalIntent}.
     */
    DIRECTIONAL_INTENT,

    /**
     * "Move at this velocity", in blocks per second, capped by the mode's own maximum. Unreal's
     * {@code Velocity}: what a path follower or a script that already knows where it is going
     * produces, rather than a stick. Whether the mode accelerates to it or simply takes it is
     * {@code CharacterMovementSettings.useAccelerationForVelocityMove}.
     */
    VELOCITY;

    private static final MoveInputType[] VALUES = values();

    /** The type for a wire ordinal — {@link #DIRECTIONAL_INTENT} for anything out of range. */
    public static MoveInputType byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : DIRECTIONAL_INTENT;
    }
}
