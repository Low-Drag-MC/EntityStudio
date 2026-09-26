package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>How a body is holding itself</b> — the part of a movement state that decides its shape.
 *
 * <p>A mover decides this, nothing else does (doc 28 §4). The vanilla player decides it from the
 * shift key, the sprint flag and the fall-flying flag, each read in a different place; for a body an
 * EntityStudio mover drives, all of that is replaced by the mover's answer here, and a mover that
 * never writes anything but {@link #STANDING} is a body that has no crouch — a dragon, a lift, a
 * flying sword — without saying so anywhere.
 *
 * <p>Mover 2.0 keeps the same thing as an optional {@code FStanceModifier} pushed onto the
 * character-level mover; the base {@code UMoverComponent} has no stance at all. This is a plain
 * enum rather than a modifier because the value is already derived from replicated state
 * ({@code CharacterMoveBlock.crouching}, whether the mode carries {@code mover.is_swimming} or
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
