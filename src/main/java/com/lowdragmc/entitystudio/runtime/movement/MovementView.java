package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.Stance;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What everyone else may ask a mover about itself: read only, and deliberately raw. The boundary Unreal draws between
 * the movement component and the anim instance; an animation graph asking "how fast am I going" comes here, as an
 * AnimBP reads {@code CharacterMovement->Velocity}.
 *
 * <p>Raw on purpose: no {@code Direction} or {@code SpeedForward}, which are pure functions of velocity and facing an
 * author computes in the graph. Pre-deriving them decides for everybody which questions may be asked.
 *
 * <p>Only what every mover has. Floors, falling and swimming are in {@link CharacterMovementView}, as Unreal declares
 * {@code IsFalling}/{@code IsSwimming} a layer down on {@code INavMovementInterface}; {@code maxSpeed} stays, as in
 * {@code UMovementComponent}: every mover has a ceiling, even zero.
 */
public interface MovementView {

    /**
     * Whether this mover has a body at all, to move or to watch. False in the editor: a prefab in the viewport has no
     * entity behind it, so every number below is its constructed value.
     *
     * <p>Those values are not neutral: a fresh mover's mode is its table's starting one ({@code es:falling}, as the
     * first real tick is expected to find the floor) and its legged state reports "not grounded", so a graph that does
     * not ask this first sees a character in mid-air for ever. The read side is {@code Get Owning Movement} answering
     * nothing, which a Not Null on it turns into a graph that stops writing its variables.
     */
    boolean hasBody();

    /**
     * How the body is holding itself, which decides the vanilla pose it is drawn in (doc 28 §4). Not the box it wears:
     * that is the row of its body shape for a tag its mover holds (doc 62 §10).
     *
     * <p>On the base view, not {@link CharacterMovementView}: everything with a body has an answer, for most a
     * constant. A mover that never writes anything but {@code STANDING} has no crouch without having to say so, which
     * keeps the vocabulary additive rather than a list of vanilla behaviours to opt out of.
     */
    default Stance stance() {
        return Stance.STANDING;
    }

    /** Blocks per second, world space. */
    Vector3f velocity(Vector3f dest);

    /**
     * What is being asked of this mover, world space, length 0…1 — Unreal's
     * {@code UPawnMovementComponent::GetLastInputVector()}, clamped as the engine clamps it before it becomes
     * acceleration ({@code ScaleInputAcceleration}: {@code GetClampedToMaxSize(1.f)}).
     *
     * <p>The request, not the result: non-zero on the frame a key goes down, before any velocity, and zero while a body
     * coasts to a stop. That is what an animation graph wants for idle versus moving; waiting on velocity starts a
     * whole acceleration ramp late and walks on the spot through the braking ramp.
     *
     * <p>The consumed input, the one the simulation ran (on a client the tick's own request, on an authority whatever
     * arrived), so a graph sees what the solver saw, not something a frame ahead of the body.
     */
    Vector3f requestedMove(Vector3f dest);

    /**
     * Which way the body is trying to go, world space, length 0…1 — Unreal Mover's {@code GetMovementIntent()}: the
     * intent the movement mode settled on this tick, kept in the replicated state.
     *
     * <p>Beside {@link #requestedMove}, as Unreal keeps both: that is the input, only on the copy simulating the body;
     * this is the mode's decision about it, on every client.
     */
    Vector3f movementIntent(Vector3f dest);

    float horizontalSpeed();

    float verticalSpeed();

    /** Registry id of the mode simulating this mover — {@code "es:walking"}. */
    String modeId();

    /**
     * Whether the body holds {@code tag} — Unreal's {@code UMoverComponent::HasGameplayTag}: from its
     * mode, its running layered moves and modifiers, its stance, or added from outside.
     * {@code exact} wants that very tag rather than it or a child of it.
     */
    boolean hasGameplayTag(GameplayTag tag, boolean exact);

    /** Ceiling for the current mode, so a normalised play rate has something to divide by. */
    float maxSpeed();

    /**
     * Which way the body faces, in degrees. Here because the mover decides it ({@code MoveState.yaw}), and the aim
     * offset is this minus {@link #controlYaw()}, both read from one place.
     *
     * <p>Not {@code entity.getYRot()}, which is where the entity looks. On a living entity the body angle is
     * {@code yBodyRot}, which a mover writes this into every tick.
     */
    float yaw();

    /** Body pitch, degrees, positive nose-down. Level for anything that walks. */
    float pitch();

    /**
     * Body roll, degrees, positive banking right-side-down. Nothing on an {@code Entity} can hold it, so this is the
     * only place a banked body exists; a renderer gets it through {@link #renderOrientation}, anything else through
     * {@code IESEntity.esOrientation}.
     */
    float roll();

    /** The three angles as one rotation — see {@code core/movement/Orientation} for the convention. */
    Quaternionf orientation(Quaternionf dest);

    /**
     * The orientation part way between last tick's and this one's, for drawing: vanilla's
     * {@code Mth.rotLerp(partialTicks, yBodyRotO, yBodyRot)} for three angles. Here rather than in each renderer
     * because two of the three have no {@code …O} field on the entity, and interpolating the wrong pair snaps the body
     * every tick.
     */
    Quaternionf renderOrientation(float partialTicks, Quaternionf dest);

    /**
     * {@link #renderOrientation} without the body's frame: the three angles alone, measured against the body's up
     * (doc 43), for a renderer that has already turned into {@link #renderGravityFrame}.
     */
    Quaternionf renderLocalOrientation(float partialTicks, Quaternionf dest);

    /**
     * The frame the body is drawn in: the rotation taking the world's up onto the body's, eased across a change of up
     * ({@code DrawnFrame}). The identity for a body standing the world's way up.
     */
    Quaternionf renderGravityFrame(float partialTicks, Quaternionf dest);

    /** Whether {@link #renderGravityFrame} is the identity at this moment. */
    boolean isDrawnUpright(float partialTicks);

    /** Which way is up for this body — Unreal's {@code GetUpDirection}. Never zero. */
    Vector3f upDirection(Vector3f dest);

    /** What this body falls under, blocks per second squared — Unreal's {@code GetGravityAcceleration}. */
    Vector3f gravityAcceleration(Vector3f dest);

    /** The interpolated body yaw on its own, for callers that only turn about one axis. */
    float renderYaw(float partialTicks);

    /**
     * Where whatever is steering this is looking, not where the body faces; the difference is the aim offset. On the
     * view so a graph can read it without naming the concrete mover. When nothing steers, this is the body's own
     * facing, so the offset is zero.
     */
    float controlYaw();

    float controlPitch();

    /**
     * How many times this mover has been corrected by a rollback, for readers holding this view (a graph, an effect).
     * Only increases; the value means nothing, a change means "what you derived from this is stale".
     */
    int rollbackEpoch();
}
