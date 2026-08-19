package com.lowdragmc.entitystudio.runtime.animation;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a running graph may ask about the <b>movement</b> of the thing it animates.
 *
 * <p>An extension of {@link AnimHost} rather than a replacement, because the base has to remain
 * implementable by something with no movement at all — the blueprint editor's preview animates a
 * model with no entity anywhere, and that case is the reason {@code AnimHost} is an interface in the
 * first place. A graph asks {@code instanceof} and takes the zero when the answer is no.
 *
 * <p>This is the boundary Unreal draws between {@code UCharacterMovementComponent} and the anim
 * instance, and it points one way: movement decides, animation reads. Nothing here can move
 * anything.
 */
public interface MovementHost extends AnimHost {

    /** Blocks per second, world space, first-hand from the mover. */
    Vector3f movementVelocity(Vector3f dest);

    float movementHorizontalSpeed();

    /** Ceiling for the current mode — what a normalised play rate divides by. */
    float movementMaxSpeed();

    /** Registry id of the mode simulating this mover, {@code "es:walking"} and friends. */
    String movementModeId();

    boolean movementGrounded();

    boolean movementFalling();

    /** In a fluid under its own power — see {@code MovementView.isSwimming}. */
    boolean movementSwimming();

    Vector3f movementGroundNormal(Vector3f dest);

    /** Where the controller is looking, which is not necessarily where the body faces. */
    float controlYaw();

    /**
     * The host as a movement host, or null when it is not one.
     *
     * <p>A helper rather than a cast at each call site, because every Event Graph node has to
     * tolerate the null and doing it in one place is how that stays true.
     */
    @Nullable
    static MovementHost of(@Nullable AnimHost host) {
        return host instanceof MovementHost movement ? movement : null;
    }
}
