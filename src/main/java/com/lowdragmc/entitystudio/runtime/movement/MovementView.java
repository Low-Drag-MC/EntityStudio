package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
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

    /**
     * <b>Whether this mover has a body at all</b> — something it is moving, or watching.
     *
     * <p>False in the editor: a prefab opened in the viewport is a tree with no entity behind it, so
     * its mover never finds anything to move and every number below is the value it was constructed
     * with rather than a fact about anything.
     *
     * <p>⚠️ <b>Those constructed values are not neutral, which is why this question has to exist.</b>
     * A mover's mode starts at whatever its table says a fresh one starts in — {@code es:falling},
     * because the first real tick is expected to find the floor — and its legged state has never
     * been allocated, so it reports "not grounded" too. A graph that reads a mover without asking
     * this first is therefore told, quite consistently, that the character is in mid-air: the
     * character example opened in the editor and played sat in its airborne state for ever, and
     * nothing was wrong with the state machine, the blend spaces or the clips.
     *
     * <p>The read side of that is {@code Get Owning Movement} answering nothing, which a Not Null on it
     * turns into a graph that stops writing its variables when there is nothing behind them.
     */
    boolean hasBody();

    /**
     * <b>How the body is holding itself</b>, which decides the vanilla pose it is drawn in (doc 28 §4). Not the box it
     * wears: that is the row of its body shape for a tag its mover holds (doc 62 §10).
     *
     * <p>On the base view rather than on {@link CharacterMovementView} because everything that has a
     * body has an answer — it is just that for most of them the answer never changes. A mover that
     * never writes anything but {@code STANDING} is a body with no crouch, and it did not have to say
     * so: this is what makes the vocabulary additive rather than a list of vanilla behaviours to opt
     * out of.
     */
    default com.lowdragmc.entitystudio.core.movement.Stance stance() {
        return com.lowdragmc.entitystudio.core.movement.Stance.STANDING;
    }

    /** Blocks per second, world space. */
    Vector3f velocity(Vector3f dest);

    /**
     * <b>What is being asked of this mover</b>, world space, length 0…1 — Unreal's
     * {@code UPawnMovementComponent::GetLastInputVector()}, clamped the way the engine clamps it before
     * it becomes acceleration ({@code ScaleInputAcceleration}: {@code GetClampedToMaxSize(1.f)}).
     *
     * <p>The <i>request</i>, not the result: it is non-zero on the frame a key goes down, before the
     * body has any velocity at all, and it is zero while a body coasts to a stop with plenty of it.
     * That difference is what an animation graph wants for idle-versus-moving: a locomotion pose that
     * waits for velocity starts a whole acceleration ramp late, and one that waits for velocity to fall
     * keeps walking on the spot through the whole braking ramp. Unreal's own character movement is built
     * the same way round — the input vector exists before the acceleration it scales into, and the
     * acceleration before the velocity it produces.
     *
     * <p>⚠️ The <b>consumed</b> input, which is the one the simulation actually ran: on a client that is
     * the tick's own request, and on an authority it is whatever arrived. A graph reading it therefore
     * sees the same thing the solver saw, rather than something a frame ahead of the body.
     */
    Vector3f requestedMove(Vector3f dest);

    /**
     * <b>Which way the body is trying to go</b>, world space, length 0…1 — Unreal Mover's
     * {@code GetMovementIntent()}: the intent the movement mode settled on this tick, kept in the replicated state.
     *
     * <p>Beside {@link #requestedMove}, not instead of it, as Unreal keeps both. That one is the input and only the
     * copy simulating the body has it; this one is the mode's decision about that input, and every client has it.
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
     * Which way the body faces, in degrees.
     *
     * <p>Here rather than only on the entity because it is the mover that decides it now
     * ({@code MoveState.yaw}), and because the aim offset is the difference between this and
     * {@link #controlYaw()} — a reader that had to fetch one from the view and the other from the
     * entity would be one refactor away from comparing two different ticks.
     *
     * <p><b>Not {@code entity.getYRot()}.</b> That is where the entity is <i>looking</i>. On a
     * living entity the body angle is {@code yBodyRot}, and a mover writes this into it every tick —
     * so the two agree, and the one to ask is whichever you have to hand.
     */
    float yaw();

    /** Body pitch, degrees, positive nose-down. Level for anything that walks. */
    float pitch();

    /**
     * Body roll, degrees, positive banking right-side-down.
     *
     * <p><b>The axis Minecraft does not have.</b> Nothing on an {@code Entity} can hold it, so this
     * is the only place a banked body exists — {@link #renderOrientation} is how a renderer gets it
     * and {@code IESEntity.esOrientation} is how anything else does.
     */
    float roll();

    /** The three angles as one rotation — see {@code core/movement/Orientation} for the convention. */
    org.joml.Quaternionf orientation(org.joml.Quaternionf dest);

    /**
     * The orientation part way between last tick's and this one's, for drawing.
     *
     * <p>Vanilla's {@code Mth.rotLerp(partialTicks, yBodyRotO, yBodyRot)} generalised to three
     * angles. Here rather than left to each renderer because "which two values do I interpolate
     * between" is exactly the question a renderer gets wrong once and then draws a body that snaps
     * every tick — and because two of the three have no {@code …O} field on the entity to reach for.
     */
    org.joml.Quaternionf renderOrientation(float partialTicks, org.joml.Quaternionf dest);

    /**
     * {@link #renderOrientation} without the body's frame: the three angles alone, which are
     * measured against the body's up (doc 43). What a renderer that has already turned into
     * {@link #renderGravityFrame} draws with.
     */
    org.joml.Quaternionf renderLocalOrientation(float partialTicks, org.joml.Quaternionf dest);

    /**
     * <b>The frame the body is drawn in</b> — the rotation taking the world's up onto the body's,
     * eased across a change of up rather than cut to it (see {@code DrawnFrame}). The identity for a
     * body standing the world's way up, which is every body nothing has turned.
     */
    org.joml.Quaternionf renderGravityFrame(float partialTicks, org.joml.Quaternionf dest);

    /** Whether {@link #renderGravityFrame} is the identity — nothing to turn — at this moment. */
    boolean isDrawnUpright(float partialTicks);

    /** <b>Which way is up for this body</b> — Unreal's {@code GetUpDirection}. Never zero. */
    Vector3f upDirection(Vector3f dest);

    /**
     * <b>What this body falls under</b>, blocks per second squared — Unreal's
     * {@code GetGravityAcceleration}.
     */
    Vector3f gravityAcceleration(Vector3f dest);

    /** The interpolated body yaw on its own, for callers that only turn about one axis. */
    float renderYaw(float partialTicks);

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
