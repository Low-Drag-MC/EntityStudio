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
     * In a fluid and moving under its own power — holding {@code mover.is_swimming}, as Unreal's
     * {@code IsSwimming} asks.
     *
     * <p>Its own question rather than {@code modeId().equals("es:swimming")}: a dragon that replaces
     * the id with its own river-swim, or a mod that ships a second aquatic mode, still answers yes
     * here by carrying the tag, and would answer no to the string. Asking what a mode <i>is</i> keeps
     * working when someone changes what it is <i>called</i>.
     */
    boolean isSwimming();

    /**
     * Free flight with gravity switched off — a creative-mode player.
     *
     * <p>Distinct from {@link #isGliding()}, which is the elytra: one cannot fall and the other is
     * a controlled fall, and an animation graph wants a different pose for each. Unreal draws the
     * same line, with {@code IsFlying()} on the movement interface and gliding left to a mode.
     */
    boolean isFlying();

    /** Gliding on a wing — trading height for speed, and still subject to the ground. */
    boolean isGliding();

    /** Hauling itself up a ladder, a vine or a scaffold. */
    boolean isClimbing();

    /**
     * Crouching — the <b>stance</b>, not the key: holding {@code mover.stance.is_crouching}, which the
     * legs' stance gives the body.
     *
     * <p>Unreal splits the same pair: {@code bWantsToCrouch} is in the compressed input flags and
     * {@code bIsCrouched} is a replicated property on {@code ACharacter}. This is the second one, so
     * a client watching somebody else can answer it, and so a rollback restores it — unless the tag
     * comes from somewhere else too: added from outside, it is that copy's alone, and the stance the
     * body is drawn and boxed in stays the legs'.
     *
     * <p>⚠️ It stays true underwater, exactly as {@code isShiftKeyDown()} does in vanilla. Ranking
     * swimming above crouching is the consumer's job, which is what {@code Player.updatePlayerPose}
     * does too — a graph asks about the mode first and the stance second.
     */
    boolean isCrouching();

    /** Sprinting, and only while actually asking to move — a key held while standing is not one. */
    boolean isSprinting();

    /** The surface under it, or straight up when there is nothing to stand on. */
    Vector3f groundNormal(Vector3f dest);
}
