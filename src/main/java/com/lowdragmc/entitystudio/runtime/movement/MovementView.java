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
 *
 * <p><b>Only what every mover has.</b> Floors, falling and swimming used to be here and are not any
 * more: they are the vocabulary of a thing with legs, and a lift or a flying sword answering "no" to
 * all of them is a lie shaped like a fact. They live in {@link CharacterMovementView}, which is the
 * layering Unreal draws — {@code UMovementComponent} carries {@code Velocity} and
 * {@code GetMaxSpeed()}, and {@code IsFalling}/{@code IsSwimming} are declared a layer down on
 * {@code INavMovementInterface}. {@code maxSpeed} stayed for the same reason it stayed in Unreal:
 * every mover has a ceiling, even if it is zero.
 */
public interface MovementView {

    /** Blocks per second, world space. */
    Vector3f velocity(Vector3f dest);

    float horizontalSpeed();

    float verticalSpeed();

    /** Registry id of the mode simulating this mover — {@code "es:walking"}. */
    String modeId();

    /** Ceiling for the current mode, so a normalised play rate has something to divide by. */
    float maxSpeed();

    /**
     * Which way the body faces, in degrees.
     *
     * <p>Here rather than only on the entity because it is the mover that decides it now
     * ({@code MoveState.yaw}), and because the aim offset is the difference between this and
     * {@link #controlYaw()} — a reader that had to fetch one from the view and the other from the
     * entity would be one refactor away from comparing two different ticks.
     */
    float yaw();

    float pitch();

    /**
     * Where whatever is steering this is looking — <b>not</b> where the body faces.
     *
     * <p>The difference between the two is the aim offset, and it is the reason both exist. Here
     * rather than on the component because it is a question, not a control: a reader had to
     * downcast to the concrete mover to ask it, which meant an animation graph could only read it
     * off a mover it could name. When nothing is steering, this is the body's own facing, so the
     * offset comes out at zero.
     */
    float controlYaw();

    float controlPitch();

    /**
     * How many times this mover has been corrected by a rollback.
     *
     * <p>Here rather than on the mover because the people who care are exactly the ones holding a
     * read-only view: an animator, a graph, an effect. It only ever increases; the value itself
     * means nothing, a change in it means "what you derived from this is stale".
     */
    int rollbackEpoch();
}
