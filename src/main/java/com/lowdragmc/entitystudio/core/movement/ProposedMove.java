package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * A mode's answer to "given this intent, where do you want to go" — before anything touches the
 * world.
 *
 * <p>Splitting the tick into <i>decide</i> and <i>execute</i> is what lets a mode be tested without
 * a world, and what lets a layered effect (a montage's root motion, a knockback, a dash) override
 * or add to the decision without knowing which mode made it.
 */
public final class ProposedMove {

    /** Velocity the mode wants after this tick, blocks/s. */
    public final Vector3f velocity = new Vector3f();

    /** Displacement to attempt this tick, blocks. Usually velocity × dt, but not always. */
    public final Vector3f delta = new Vector3f();

    /**
     * <b>Which way the body is TRYING to go</b>, per axis in world space, length 1 meaning full
     * speed — Unreal's {@code FProposedMove::DirectionIntent}.
     *
     * <h2>⭐ Why this is not just a normalised velocity</h2>
     *
     * <p>They come apart exactly where it matters. A body walking into a wall has a velocity of
     * <b>zero</b> and an intent pointing at the wall; a body being carried by a conveyor has a
     * velocity and no intent at all. Everything that wants to know what the <i>character</i> is
     * doing — which locomotion animation to blend, which way to warp the feet, whether to play a
     * push-against-wall pose — wants this and not the velocity.
     *
     * <p>⚠️⚠️ It is carried into {@link MoveState}, which means it <b>replicates</b>. That is the
     * whole reason it belongs here rather than being read off {@code MoveInput}: input is not sent
     * to watchers, so a remote copy computing its warping from input would be computing it from
     * nothing. Unreal keeps {@code MoveDirectionIntent} in its sync state for the same reason.
     */
    public final Vector3f directionIntent = new Vector3f();

    /**
     * Whether {@link #directionIntent} means anything — Unreal's {@code bHasDirIntent}.
     *
     * <p>⚠️ A flag rather than "is it zero", because <b>zero is a real answer</b>: a body that is
     * being steered and told to stand still has an intent of zero, and a body that nothing is
     * steering has no intent. An animation graph should play an idle for the first and leave the
     * blend where it was for the second.
     */
    public boolean hasDirectionIntent;

    /**
     * Whether this proposal has an opinion about <b>turning</b>.
     *
     * <h2>⚠️⚠️⚠️ Why this exists, and what it cost not to have it</h2>
     *
     * <p>Zero is a legitimate angular velocity — "hold still" — so "is it zero" cannot be asked
     * instead. Without the flag, an overriding layer with no opinion about turning set the
     * combination's turn to zero, and the mode's own turn was lost.
     *
     * <p>That was reported from a world: hold a direction, roll, and the body snaps back when the
     * roll ends. A roll is a {@code MontageRootMotionMove} — an override that deliberately
     * produces no angular velocity — so the body stopped turning toward the held direction for the
     * whole roll and the facing had to catch up all at once when it finished.
     *
     * <p>⭐ Unreal has no such flag because it does not need one: its root motion move
     * <b>extracts</b> an angular velocity from the animation, so its overrides always have one to
     * give. Copying its mixing rule without copying that is what produced the bug — half of a pair
     * is worse than neither half.
     */
    public boolean hasAngularVelocity;

    /**
     * <b>Whether that turn came out of an animation</b> — set by {@code MontageRootMotionMove} and
     * by nothing else.
     *
     * <p>The one thing {@code CharacterMovementSettings.allowTurnDuringRootMotion} needs to know. Unreal asks the
     * same question as {@code HasAnimRootMotion()} and gates the identical decision on it
     * ({@code CharacterMovementComponent.cpp:3044}): a clip's own rotation is a different kind of
     * claim on the body's facing from a knockback's, because the author animated it, and only that
     * kind is what the opt-in is about. A graph-authored move that proposes a turn keeps overriding
     * whatever the flag says.
     */
    public boolean angularIsRootMotion;

    /**
     * And, for such a turn, whether the play it came out of let the mode go on turning the body —
     * the play's own answer, which {@code MOVER_SETTING} leaves to
     * {@code CharacterMovementSettings.allowTurnDuringRootMotion}. Read only when
     * {@link #angularIsRootMotion}.
     */
    public com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn rootMotionTurn =
            com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn.MOVER_SETTING;

    /**
     * How fast the body should be turning, degrees per second. Unreal's
     * {@code FProposedMove::AngularVelocityDegrees}.
     *
     * <p>A rate rather than a target angle, and that is what makes it composable: two things that
     * both want to turn a body can be added, and a slice of a tick costs a proportional part of the
     * turn without anybody having to know how long the slice was. It is also why the solver can
     * hand a mode a pre-filled default and let the mode overwrite it — which is exactly the layering
     * Mover has, where {@code ComputeControlledGroundMove} fills one in and a mode's
     * {@code TurnGenerator} replaces it.
     */
    public float angularYaw;

    /** The same for pitch — a body that tips its nose. See {@link MoveState#pitch}. */
    public float angularPitch;

    /**
     * The same for roll — a body that banks. See {@link MoveState#roll}.
     *
     * <p>No shipped mode proposes one — no vanilla movement rolls, and the glide does not bank — so
     * only a turn generator or a movement graph writes it. It is here because a mover's orientation
     * would otherwise be two thirds of an orientation.
     */
    public float angularRoll;

    /**
     * A mode to switch to, or null to carry on — and it means one of two things depending on who
     * proposed it.
     *
     * <ul>
     *   <li><b>From a mode</b>: switch at the end of this slice, handing {@link #remainingDt} to the
     *       new mode — Unreal's {@code MovementEndState.NextModeName}. Declared by the mode itself
     *       rather than decided centrally: walking is what knows it has walked off a ledge.</li>
     *   <li><b>From a layered move</b>: Unreal's {@code PreferredMode} — the body is put in it
     *       <i>before</i> the mode is asked, and only on the move's first slice. See
     *       {@code MoveSolver.step}.</li>
     * </ul>
     */
    public String requestedMode;

    /** Seconds left of this tick when {@link #requestedMode} is set — the new mode finishes it. */
    public float remainingDt;

    /**
     * How this proposal is to be mixed — Unreal's {@code FProposedMove::MixMode}, additive by default
     * as there.
     *
     * <p>Meaningful for a layered move's proposal and for their combination; a mode's own proposal
     * is the thing being mixed into, and ignores it. A layered move's starts out as the move's own
     * {@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMove#mixMode} and the move may
     * change it for one tick, as Unreal's {@code GenerateMove} may. The combination's starts additive
     * and becomes the winning override's — see {@link MovementMixer#mixLayeredMove}.
     */
    public com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode mixMode =
            com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.ADDITIVE_VELOCITY;

    /**
     * Turns the proposal's three directions — {@link #velocity}, {@link #delta} and
     * {@link #directionIntent} — into the frame of a body whose up is {@code up} ({@code toLocal}),
     * or back out into the world. See {@code MoveSolver} for why a mode proposes in that frame
     * (doc 43). With the world's up there is nothing to turn.
     */
    public void intoFrame(org.joml.Vector3fc up, boolean toLocal) {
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
        mixMode = com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.ADDITIVE_VELOCITY;
        velocity.zero();
        delta.zero();
        directionIntent.zero();
        hasDirectionIntent = false;
        hasAngularVelocity = false;
        angularIsRootMotion = false;
        rootMotionTurn = com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn.MOVER_SETTING;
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
