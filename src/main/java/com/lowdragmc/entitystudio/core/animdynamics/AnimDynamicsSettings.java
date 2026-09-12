package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>What an author tunes about a physics-bone chain</b> — the subset of Unreal's
 * {@code AnimNode_AnimDynamics} settings that a braid, a tail or a cape actually needs.
 *
 * <h2>⚠️ Unreal's numbers do not transfer</h2>
 *
 * <p>Unreal works in centimetres. Its default gravity is 980, its default body is 10 units across,
 * its {@code MaxLinearVelocity} is in the thousands. Every default here is in <b>blocks</b>, so a
 * value copied out of an Unreal tutorial will be a hundred times too big.
 */
public final class AnimDynamicsSettings {

    /**
     * How far each link may bend away from the one above it, in degrees.
     *
     * <p>Unreal's {@code ConeAngle}, and the note on its constraint is worth keeping: <i>"a hinge is
     * a cone with 0 limitangle"</i> — at zero the chain is held rigidly in line with the animation
     * and only the bias lets it move at all.
     */
    @Configurable(name = "es.anim_dynamics.cone_angle", tips = "es.anim_dynamics.cone_angle.tips")
    @ConfigNumber(range = {0, 180}, wheel = 1)
    public float coneAngle = 30f;

    /**
     * Fraction of travel lost per second. Unreal's {@code AnimPhysicsConstants::LinearDamping}, 0.7.
     *
     * <p>Higher settles sooner and swings less. At 1 the chain is critically damped and follows the
     * animation almost exactly, which is the setting to reach for when a braid looks "floaty".
     */
    @Configurable(name = "es.anim_dynamics.linear_damping", tips = "es.anim_dynamics.linear_damping.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float linearDamping = 0.7f;

    /**
     * <b>How hard each bone is pulled back to where the animation has it</b>, per radian of error.
     *
     * <p>Unreal's {@code AngularSpringConstant} with {@code bAngularSpring} on
     * ({@code FAnimPhysSpring::ApplyAngular}: a torque along the axis from the body's own forward to
     * the target, proportional to the angle between them). Zero is off, which is Unreal's default and
     * means <b>gravity always wins</b>: the chain sags until the cone stops it and stays there, which
     * reads as a broken tail rather than a swinging one. The cone is a wall; this is what holds a
     * tail up between the walls and lets it swing about the pose instead of hanging off it.
     *
     * <p>⚠️ A momentum per radian per second, so it is not a fraction and has no natural maximum:
     * turn it up until the chain follows the animation as closely as the look wants, then take it
     * back until it swings again. Everything on a fitted rig is in blocks, so the same number means
     * the same thing on any model.
     */
    @Configurable(name = "es.anim_dynamics.stiffness", tips = "es.anim_dynamics.stiffness.tips")
    @ConfigNumber(range = {0, 200}, wheel = 1)
    public float stiffness = 0f;

    /** The same for spin. Unreal's {@code AngularDamping}, also 0.7. */
    @Configurable(name = "es.anim_dynamics.angular_damping", tips = "es.anim_dynamics.angular_damping.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float angularDamping = 0.7f;

    /** How much of the world's gravity the chain feels. Zero for a cape in space. */
    @Configurable(name = "es.anim_dynamics.gravity_scale", tips = "es.anim_dynamics.gravity_scale.tips")
    @ConfigNumber(range = {-4, 4}, wheel = 0.1)
    public float gravityScale = 1f;

    /**
     * Half the width of a link, in blocks — the body's thickness across the bone.
     *
     * <p>Two things at once, as in Unreal: it is the box the inertia is derived from, so a thicker
     * link resists twisting more, <b>and</b> it is the radius kept clear of a sphere limit, so a
     * thicker braid stands further off the head.
     */
    @Configurable(name = "es.anim_dynamics.thickness", tips = "es.anim_dynamics.thickness.tips")
    @ConfigNumber(range = {0.01, 2}, wheel = 0.01)
    public float thickness = 0.06f;

    /**
     * <b>How much turning on the spot throws the chain out</b> — Unreal's
     * {@code SimSpaceSettings.SimSpaceAngularAlpha}.
     *
     * <p><b>Zero, which is Unreal's default too.</b> The simulation runs in the rig's own space, so a
     * character that spins where it stands has not moved at all as far as the solver can see: the
     * chain turns with the body as if it were part of it, and does not stir. That is what most
     * games ship, and it is what this shipped with <i>on</i> for a while, "so that turning round
     * swings the tail" — and what it did instead was fling it. A Minecraft body's yaw is not a
     * smooth quantity: a mouse flick turns the body tens of degrees in one tick, which is a turn
     * rate of ten to fifteen radians a second, and the centrifugal term goes with the SQUARE of
     * that — three g on a half-block tail, every time the player looks round. Turn it up on a rig
     * whose turning is gentle, or when the whip is the point.
     */
    @Configurable(name = "es.anim_dynamics.turn_response", tips = "es.anim_dynamics.turn_response.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float turnResponse = 0f;

    /**
     * How much the body's own acceleration throws the chain — Unreal's
     * {@code ComponentLinearAccScale}.
     *
     * <p>The pseudo-force of an accelerating frame: start running and the tail is left behind, stop
     * and it swings forward.
     */
    @Configurable(name = "es.anim_dynamics.travel_response", tips = "es.anim_dynamics.travel_response.tips")
    @ConfigNumber(range = {0, 4}, wheel = 0.1)
    public float travelResponse = 1f;

    /**
     * A ceiling on everything {@link #turnResponse} and {@link #travelResponse} inject, in blocks per
     * second squared — Unreal's {@code ComponentAppliedLinearAccClamp}.
     *
     * <p>⚠️ Not optional. A teleport is one frame with an enormous velocity in it, and without a
     * clamp the chain leaves the model entirely and takes several seconds to come back.
     */
    @Configurable(name = "es.anim_dynamics.max_acceleration", tips = "es.anim_dynamics.max_acceleration.tips")
    @ConfigNumber(range = {1, 2000}, wheel = 10)
    public float maxAcceleration = 200f;

    /**
     * ⚠️ How far the chain may be from where the animation put it before it is simply snapped back,
     * in blocks. Unreal's {@code SpringBone.ErrorResetThresh} plays the same part.
     *
     * <p>The catch-all for everything that is not a simulation problem: a teleport, a dimension
     * change, a mount, the first frame after the model was swapped. Without it the recovery is
     * whatever the solver can manage, which is a chain stretched across the map for a second or two.
     */
    @Configurable(name = "es.anim_dynamics.reset_distance", tips = "es.anim_dynamics.reset_distance.tips")
    @ConfigNumber(range = {0.5, 64}, wheel = 0.5)
    public float resetDistance = 4f;

    /**
     * Solver iterations before the integration step. Unreal's node default is 4.
     *
     * <p>More is stiffer and more expensive; the chain link constraints are what needs them.
     */
    @Configurable(name = "es.anim_dynamics.pre_iterations", tips = "es.anim_dynamics.pre_iterations.tips")
    @ConfigNumber(range = {1, 16}, wheel = 1)
    public int preIterations = 4;

    /** And after. Unreal's node default is 1 — see {@code removeBias} for what this pass is for. */
    @Configurable(name = "es.anim_dynamics.post_iterations", tips = "es.anim_dynamics.post_iterations.tips")
    @ConfigNumber(range = {0, 8}, wheel = 1)
    public int postIterations = 1;

    /**
     * The fixed rate the solver steps at, whatever the frame rate.
     *
     * <p>⚠️ A variable step makes a chain behave differently on a faster machine, which is the one
     * thing secondary motion must not do — it is judged entirely by eye. Unreal's default is the same
     * 60, with the same debt accounting (see {@code AnimDynamicsChain}).
     */
    @Configurable(name = "es.anim_dynamics.substep_hz", tips = "es.anim_dynamics.substep_hz.tips")
    @ConfigNumber(range = {15, 240}, wheel = 5)
    public int substepHz = 60;

    /**
     * Fills {@code into} with these settings, with every <b>length</b> multiplied by
     * {@code modelUnitsPerBlock}.
     *
     * <h2>⚠️ Why lengths need converting at all</h2>
     *
     * <p>These are authored in blocks, because that is what an author can picture. The solver works in
     * the rig's <b>model space</b>, and glTF carries no unit convention — the Khronos fox is about a
     * hundred units tall where a Mixamo rig is about one. So on the fox a thickness of 0.06 "blocks"
     * used raw is a hair, and a reset distance of 4 is a twentieth of the animal, which makes the
     * chain decide it has been teleported on every single frame.
     *
     * <p>The angles, the damping and the iteration counts are dimensionless and copied as they are.
     *
     * <p>⚠️ {@link #stiffness} is neither. It is an angular momentum, so it carries a length
     * <i>squared</i> — every body's mass is 1 and its inertia is derived from its box, so a rig at
     * twice the size needs four times the constant for the same hang. Unreal scales its spring
     * constants the same way ({@code AngularSpringConstant * Pose.Scale³}, cubed because its masses
     * scale with volume too).
     */
    public void copyScaledInto(AnimDynamicsSettings into, float modelUnitsPerBlock) {
        copyInto(into);
        into.thickness = thickness * modelUnitsPerBlock;
        into.resetDistance = resetDistance * modelUnitsPerBlock;
        into.maxAcceleration = maxAcceleration * modelUnitsPerBlock;
        into.stiffness = stiffness * modelUnitsPerBlock * modelUnitsPerBlock;
    }

    public void copyInto(AnimDynamicsSettings copy) {
        copy.coneAngle = coneAngle;
        copy.stiffness = stiffness;
        copy.linearDamping = linearDamping;
        copy.angularDamping = angularDamping;
        copy.gravityScale = gravityScale;
        copy.thickness = thickness;
        copy.turnResponse = turnResponse;
        copy.travelResponse = travelResponse;
        copy.maxAcceleration = maxAcceleration;
        copy.resetDistance = resetDistance;
        copy.preIterations = preIterations;
        copy.postIterations = postIterations;
        copy.substepHz = substepHz;
    }

    public AnimDynamicsSettings copy() {
        AnimDynamicsSettings copy = new AnimDynamicsSettings();
        copyInto(copy);
        return copy;
    }
}
