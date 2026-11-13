package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A mode's answer to "given this intent, where do you want to go", before anything touches the world. Splitting the
 * tick into decide and execute lets a mode be tested without a world, and lets a layered effect (a montage's root
 * motion, a knockback, a dash) override or add to the decision without knowing which mode made it.
 */
public final class ProposedMove {

    /** Velocity the mode wants after this tick, blocks/s. */
    public final Vector3f velocity = new Vector3f();

    /** Displacement to attempt this tick, blocks. Usually velocity × dt, but not always. */
    public final Vector3f delta = new Vector3f();

    /**
     * Which way the body is trying to go, per axis in world space, length 1 meaning full speed — Unreal's
     * {@code FProposedMove::DirectionIntent}.
     *
     * <p>Not a normalised velocity: they come apart where it matters. A body walking into a wall has a velocity of zero
     * and an intent pointing at the wall; a body carried by a conveyor has a velocity and no intent. Whatever wants to
     * know what the character is doing (which locomotion to blend, which way to warp the feet, whether to play a
     * push-against-wall pose) wants this, not the velocity.
     *
     * <p>Carried into {@link MoveState}, so it replicates — the reason it is here rather than read off
     * {@code MoveInput}: input is not sent to watchers, and a remote copy computing its warping from input would
     * compute it from nothing. Unreal keeps {@code MoveDirectionIntent} in its sync state for the same reason.
     */
    public final Vector3f directionIntent = new Vector3f();

    /**
     * Whether {@link #directionIntent} means anything — Unreal's {@code bHasDirIntent}. A flag rather than "is it
     * zero", because zero is a real answer: a body steered and told to stand still has an intent of zero, a body
     * nothing steers has none. An animation graph should play an idle for the first and leave the blend alone for the
     * second.
     */
    public boolean hasDirectionIntent;

    /**
     * Whether this proposal has an opinion about turning. Zero is a legitimate angular velocity ("hold still"), so "is
     * it zero" cannot be asked instead: without the flag, an overriding layer with no opinion about turning set the
     * combination's turn to zero and the mode's own turn was lost.
     *
     * <p>Reported from a world: hold a direction, roll, and the body stopped turning toward it for the whole roll and
     * snapped round when it ended — the roll's {@code MontageRootMotionMove} then proposed no angular velocity (it now
     * proposes the clip's turn). Unreal needs no flag because its root motion move extracts an angular velocity from
     * the animation, so its overrides always have one to give; copying its mixing rule without that produced the bug.
     */
    public boolean hasAngularVelocity;

    /**
     * Whether that turn came out of an animation; set by {@code MontageRootMotionMove} and nothing else. What
     * {@code CharacterMovementSettings.allowTurnDuringRootMotion} needs to know, as Unreal gates the same decision on
     * {@code HasAnimRootMotion()}: a clip's own rotation is a different claim on the body's facing from a knockback's,
     * because the author animated it, and only that kind is what the opt-in is about. A graph-authored move that
     * proposes a turn keeps overriding whatever the setting says.
     */
    public boolean angularIsRootMotion;

    /**
     * For such a turn, whether the play it came out of let the mode go on turning the body: the play's own answer,
     * which {@code MOVER_SETTING} leaves to {@code CharacterMovementSettings.allowTurnDuringRootMotion}. Read only when
     * {@link #angularIsRootMotion}.
     */
    public RootMotionTurn rootMotionTurn = RootMotionTurn.MOVER_SETTING;

    /**
     * How fast the body should be turning, degrees per second — Unreal's {@code FProposedMove::AngularVelocityDegrees}.
     * A rate rather than a target angle, which makes it composable: two things that want to turn a body can be added,
     * and a slice of a tick costs a proportional part of the turn without anybody knowing how long the slice was. It
     * is also why the solver can hand a mode a pre-filled default to overwrite, Mover's layering, where
     * {@code ComputeControlledGroundMove} fills one in and a mode's {@code TurnGenerator} replaces it.
     */
    public float angularYaw;

    /** The same for pitch — a body that tips its nose. See {@link MoveState#pitch}. */
    public float angularPitch;

    /**
     * The same for roll, a body that banks; see {@link MoveState#roll}. No shipped mode proposes one (no vanilla
     * movement rolls, and the glide does not bank), so only a turn generator or a movement graph writes it. Here
     * because a mover's orientation would otherwise be two thirds of one.
     */
    public float angularRoll;

    /**
     * A mode to switch to, or null to carry on. It means one of two things depending on who proposed it:
     *
     * <ul>
     *   <li>from a mode: switch at the end of this slice, handing {@link #remainingDt} to the new mode — Unreal's
     *       {@code MovementEndState.NextModeName}. Declared by the mode rather than decided centrally: walking is what
     *       knows it has walked off a ledge.</li>
     *   <li>from a layered move: Unreal's {@code PreferredMode}, the body put in it before the mode is asked, and only
     *       on the move's first slice. See {@code MoveSolver.step}.</li>
     * </ul>
     */
    public String requestedMode;

    /** Seconds left of this tick when {@link #requestedMode} is set — the new mode finishes it. */
    public float remainingDt;

    /**
     * How this proposal is to be mixed — Unreal's {@code FProposedMove::MixMode}, additive by default as there.
     * Meaningful for a layered move's proposal and their combination; a mode's own proposal is what is mixed into, and
     * ignores it. A layered move's starts as the move's own
     * {@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMove#mixMode}, which the move may change for one
     * tick as Unreal's {@code GenerateMove} may. The combination's starts additive and becomes the winning override's
     * — see {@link MovementMixer#mixLayeredMove}.
     */
    public MoveMixMode mixMode = MoveMixMode.ADDITIVE_VELOCITY;

    /**
     * Turns the proposal's three directions ({@link #velocity}, {@link #delta}, {@link #directionIntent}) into the
     * frame of a body whose up is {@code up} ({@code toLocal}), or back out into the world. See {@code MoveSolver} for
     * why a mode proposes in that frame (doc 43). With the world's up there is nothing to turn.
     */
    public void intoFrame(Vector3fc up, boolean toLocal) {
        if (MovementUtils.isWorldUp(up)) {
            return;
        }
        if (toLocal) {
            MovementUtils.worldToLocal(up, velocity);
            MovementUtils.worldToLocal(up, delta);
            MovementUtils.worldToLocal(up, directionIntent);
        } else {
            MovementUtils.localToWorld(up, velocity);
            MovementUtils.localToWorld(up, delta);
            MovementUtils.localToWorld(up, directionIntent);
        }
    }

    public void reset() {
        mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        velocity.zero();
        delta.zero();
        directionIntent.zero();
        hasDirectionIntent = false;
        hasAngularVelocity = false;
        angularIsRootMotion = false;
        rootMotionTurn = RootMotionTurn.MOVER_SETTING;
        angularYaw = 0f;
        angularPitch = 0f;
        angularRoll = 0f;
        requestedMode = null;
        remainingDt = 0f;
    }

    public void requestMode(String modeId, float remaining) {
        requestedMode = modeId;
        remainingDt = remaining;
    }
}
