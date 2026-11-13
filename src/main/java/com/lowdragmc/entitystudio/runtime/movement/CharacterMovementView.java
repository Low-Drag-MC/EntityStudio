package com.lowdragmc.entitystudio.runtime.movement;

import org.joml.Vector3f;

/**
 * What a mover with legs may additionally be asked: floors, falling, swimming.
 *
 * <p>Split out of {@link MovementView}, which every mover answers: a lift or a flying sword has no concept of
 * swimming, and having it answer "no" is a lie that reads like a fact. Unreal draws the same line —
 * {@code UMovementComponent} carries only {@code Velocity} and {@code GetMaxSpeed()}; {@code IsFalling},
 * {@code IsSwimming}, {@code IsFlying}, {@code IsCrouching} and {@code IsMovingOnGround} are on
 * {@code INavMovementInterface} and only {@code UCharacterMovementComponent} answers them for real.
 *
 * <p>A reader that wants these asks {@code instanceof} and takes the default when the answer is no, the same shape as
 * "there is no mover at all".
 */
public interface CharacterMovementView extends MovementView {

    /** Standing on something walkable. */
    boolean isGrounded();

    boolean isFalling();

    /**
     * In a fluid and moving under its own power — holding {@code mover.is_swimming}, as Unreal's
     * {@code IsSwimming} asks.
     *
     * <p>A tag rather than {@code modeId().equals("es:swimming")}: a replacement swim mode or a mod's second aquatic
     * mode answers yes by carrying the tag, and would answer no to the string.
     */
    boolean isSwimming();

    /**
     * Free flight with gravity switched off — a creative-mode player.
     *
     * <p>Distinct from {@link #isGliding()} (the elytra, a controlled fall): an animation graph wants a different pose
     * for each. Unreal has {@code IsFlying()} on the movement interface and leaves gliding to a mode.
     */
    boolean isFlying();

    /** Gliding on a wing — trading height for speed, and still subject to the ground. */
    boolean isGliding();

    /** Hauling itself up a ladder, a vine or a scaffold. */
    boolean isClimbing();

    /**
     * Crouching — the stance, not the key: holding {@code mover.stance.is_crouching}, which the legs' stance gives
     * the body.
     *
     * <p>Unreal splits the same pair: {@code bWantsToCrouch} in the input flags, {@code bIsCrouched} replicated on
     * {@code ACharacter}. This is the second, so a client watching somebody else can answer it and a rollback restores
     * it. A tag added from outside is that copy's alone; the stance the body is drawn and boxed in stays the legs'.
     *
     * <p>Stays true underwater, as {@code isShiftKeyDown()} does in vanilla. Ranking swimming above crouching is the
     * consumer's job (as in {@code Player.updatePlayerPose}): ask the mode first, the stance second.
     */
    boolean isCrouching();

    /** Sprinting, and only while actually asking to move — a key held while standing is not one. */
    boolean isSprinting();

    /** The surface under it, or straight up when there is nothing to stand on. */
    Vector3f groundNormal(Vector3f dest);
}
