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
     * <p>Nothing in this repository proposes one: no vanilla movement rolls, and the mode that
     * would (a glide) is not written yet. It is here because the alternative is worse than an unused
     * field — a mover's orientation would be two thirds of an orientation, and the day something
     * banks, the thing that has to change is not this line but {@link MoveState}, which is what a
     * correction is made of and what every watcher decodes.
     */
    public float angularRoll;

    /**
     * A mode to switch to instead of executing this move, or null to carry on.
     *
     * <p>Declared by the mode itself rather than decided centrally: walking is what knows it has
     * walked off a ledge, and a base class that owned the transition table would have to be edited
     * every time somebody added a mode.
     */
    public String requestedMode;

    /** Seconds left of this tick when {@link #requestedMode} is set — the new mode finishes it. */
    public float remainingDt;

    public void reset() {
        velocity.zero();
        delta.zero();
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
