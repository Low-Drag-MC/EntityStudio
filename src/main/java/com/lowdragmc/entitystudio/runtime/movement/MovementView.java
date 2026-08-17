package com.lowdragmc.entitystudio.runtime.movement;

import org.joml.Vector3f;

/**
 * What everyone else may ask a mover about itself — <b>read only, and deliberately raw</b>.
 *
 * <p>This is the boundary Unreal draws between the movement component and the anim instance: the
 * controller supplies intent, the movement component simulates, and the presentation layer reads
 * the result. An animation blueprint asking "how fast am I going" goes through here, the same way
 * a UE AnimBP reads {@code CharacterMovement->Velocity}.
 *
 * <p>Raw on purpose. There is no {@code Direction} or {@code SpeedForward} here, because those are
 * pure functions of a velocity and a facing that the author can compute in the graph — and this
 * project already deleted one set of pre-derived values for exactly that reason: computing them for
 * everybody decides on everybody's behalf which questions may be asked.
 */
public interface MovementView {

    /** Blocks per second, world space. */
    Vector3f velocity(Vector3f dest);

    float horizontalSpeed();

    float verticalSpeed();

    /** Registry id of the mode simulating this mover — {@code "es:walking"}. */
    String modeId();

    boolean isGrounded();

    boolean isFalling();

    /** Ceiling for the current mode, so a normalised play rate has something to divide by. */
    float maxSpeed();

    Vector3f groundNormal(Vector3f dest);
}
