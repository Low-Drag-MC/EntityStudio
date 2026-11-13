package com.lowdragmc.entitystudio.core.movement;

/**
 * How a body is holding itself: the part of a movement state that decides its shape. A mover decides this and
 * nothing else does (doc 28 §4). The vanilla player decides it from the shift key, the sprint flag and the
 * fall-flying flag, each read in a different place; for a body an EntityStudio mover drives, the mover's answer here
 * replaces all of that, and a mover that only ever writes {@link #STANDING} is a body with no crouch (a dragon, a
 * lift, a flying sword) without saying so anywhere.
 *
 * <p>Mover 2.0 keeps this as an optional {@code FStanceModifier} pushed onto the character-level mover; the base
 * {@code UMoverComponent} has no stance. A plain enum rather than a modifier because the value is already derived from
 * replicated state ({@code CharacterMoveBlock.crouching}, whether the mode carries {@code mover.is_swimming} or
 * {@code mover.is_gliding}), so there is nothing extra to replicate or roll back.
 */
public enum Stance {
    STANDING,
    CROUCHING,
    /** Flat on the ground — vanilla has no input for it and draws it as the swimming pose. */
    PRONE,
    SWIMMING,
    /** On a wing — vanilla's fall-flying pose. */
    GLIDING
}
