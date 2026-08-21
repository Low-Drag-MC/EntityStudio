package com.lowdragmc.entitystudio.runtime.movement;

import org.joml.Vector3f;

/**
 * What a mover with <b>legs</b> may additionally be asked — floors, falling, swimming.
 *
 * <p>Split out of {@link MovementView} because that interface is what <i>every</i> mover answers,
 * and these are not questions every mover has an opinion about. A lift, a flying sword and a dragon
 * that only ever glides are all movers; asking one of them whether it is swimming is asking about a
 * concept it does not have, and having it answer "no" is a lie that reads like a fact.
 *
 * <p><b>This is the layering Unreal draws and we had not.</b> {@code UMovementComponent} carries
 * {@code Velocity} and {@code GetMaxSpeed()} and nothing else; {@code IsFalling}, {@code IsSwimming},
 * {@code IsFlying}, {@code IsCrouching} and {@code IsMovingOnGround} are declared on
 * {@code INavMovementInterface} and only {@code UCharacterMovementComponent} answers them for real.
 * Ours put all of it on the universal interface, which meant the vocabulary of "a thing with legs"
 * was the vocabulary of everything.
 *
 * <p>A reader that wants these asks {@code instanceof} and takes the default when the answer is no —
 * the same shape the graph already uses for "there is no mover at all". Nothing is forced to
 * implement them, and nothing has to pretend.
 */
public interface CharacterMovementView extends MovementView {

    /** Standing on something walkable. */
    boolean isGrounded();

    boolean isFalling();

    /**
     * In a fluid and moving under its own power.
     *
     * <p>Its own question rather than {@code modeId().equals("es:swimming")}, for the reason the
     * mode interface gives: a dragon that replaces the id with its own river-swim, or a mod that
     * ships a second aquatic mode, still answers yes here and would answer no to the string. Asking
     * what a mode <i>is</i> keeps working when someone changes what it is <i>called</i>.
     */
    boolean isSwimming();

    /** The surface under it, or straight up when there is nothing to stand on. */
    Vector3f groundNormal(Vector3f dest);
}
