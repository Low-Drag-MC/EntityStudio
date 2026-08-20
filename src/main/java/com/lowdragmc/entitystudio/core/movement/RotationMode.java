package com.lowdragmc.entitystudio.core.movement;

/**
 * What a body tries to face while it moves.
 *
 * <p>Unreal's pair of booleans on {@code UCharacterMovementComponent} —
 * {@code bOrientRotationToMovement} and {@code bUseControllerDesiredRotation} — as one choice,
 * because they are one choice: they are mutually exclusive in practice and the combination of both
 * set is a configuration Epic's own comments warn against.
 *
 * <p>Where this lives is the decision worth recording. Mover puts the target orientation in the
 * <i>input</i> ({@code FCharacterDefaultInputs::OrientationIntent}), so whatever produces input
 * decides what to face; it is here instead because in this project the thing that produces input is
 * a network packet and a command, and neither is somewhere an author can reach. A prefab is the
 * authorable surface, so the policy belongs on the settings a prefab carries. The consequence is the
 * same either way: it is computed from the input and the state, so both ends of a prediction reach
 * the same answer from the same recorded move.
 */
public enum RotationMode {

    /** Never turned by movement. Something else owns the facing — a command, an AI, a mount. */
    NONE,

    /**
     * Face the direction being asked for. Unreal's {@code bOrientRotationToMovement}.
     *
     * <p>The <i>intent</i>, not the velocity, which is the same choice Unreal makes (it orients to
     * {@code Acceleration}). Velocity lags intent by the whole acceleration curve, so orienting to it
     * makes a character start walking sideways and swing round afterwards; orienting to intent turns
     * as the key goes down. With no intent the facing is left alone rather than snapped anywhere.
     */
    TO_MOVEMENT,

    /**
     * Face where the controller is looking. Unreal's {@code bUseControllerDesiredRotation}.
     *
     * <p>What a strafing shooter or a locked-on melee character wants: the body keeps facing the
     * camera and the legs blend sideways, which is what an aim offset and a strafe blend space are
     * for.
     */
    TO_CONTROL
}
