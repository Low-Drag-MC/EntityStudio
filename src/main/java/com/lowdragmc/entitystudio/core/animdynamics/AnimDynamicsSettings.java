package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * <b>What an author tunes about an Anim Dynamics chain</b> — the subset of Unreal's
 * {@code FAnimNode_AnimDynamics} properties a braid, a tail or a cape actually needs, <b>under
 * Unreal's names</b>, so that a tutorial written for Unreal reads straight across.
 *
 * <h2>What is here, what is not</h2>
 *
 * <table>
 *   <tr><th>Unreal</th><th>Here</th></tr>
 *   <tr><td>{@code ConstraintSetup.ConeAngle}</td><td>{@link #coneAngle} — one for the whole
 *       chain, where Unreal's is per body ({@code PhysicsBodyDefinitions[i].ConstraintSetup})</td></tr>
 *   <tr><td>{@code bAngularSpring} + {@code AngularSpringConstant}</td><td>{@link #angularSpringConstant},
 *       zero meaning off</td></tr>
 *   <tr><td>{@code LinearDampingOverride} / {@code AngularDampingOverride}</td><td>{@link #linearDamping}
 *       / {@link #angularDamping}, always applied</td></tr>
 *   <tr><td>{@code GravityScale}</td><td>{@link #gravityScale}</td></tr>
 *   <tr><td>{@code ExternalForce}</td><td>{@link #externalForce}</td></tr>
 *   <tr><td>{@code SphereCollisionRadius}</td><td>{@link #sphereCollisionRadius} — one for the chain,
 *       and it also sizes the box the inertia comes from</td></tr>
 *   <tr><td>{@code ComponentLinearAccScale}</td><td>{@link #componentLinearAccScale} — a scalar, not
 *       a vector per axis</td></tr>
 *   <tr><td>{@code ComponentAppliedLinearAccClamp}</td><td>{@link #componentAppliedLinearAccClamp}</td></tr>
 *   <tr><td>{@code SimSpaceSettings.SimSpaceAngularAlpha}</td><td>{@link #simSpaceAngularAlpha}</td></tr>
 *   <tr><td>{@code NumSolverIterationsPreUpdate} / {@code PostUpdate}</td><td>the same</td></tr>
 *   <tr><td>{@code MaxSubstepDeltaTime} (1/60)</td><td>{@link #substepHz}</td></tr>
 *   <tr><td>{@code SphericalLimits} / {@code PlanarLimits}</td><td>on the node, as lists — see
 *       {@link AnimPhysSphericalLimit} and {@link AnimPhysPlanarLimit}</td></tr>
 *   <tr><td>—</td><td>{@link #resetDistance}: ours, a teleport catch-all Unreal does not need</td></tr>
 *   <tr><td>{@code PhysicsBodyDefinitions} (box extents, joint offsets, per-body constraints),
 *       {@code SimulationSpace}, {@code RelativeSpaceBone}, {@code GravityOverride}, wind,
 *       {@code ComponentLinearVelScale}, planar/angular linear-limit types</td><td>not implemented —
 *       the box is fitted to the bone, the space is always the component's</td></tr>
 * </table>
 *
 * <h2>⚠️ Unreal's numbers do not transfer</h2>
 *
 * <p>Unreal works in centimetres. Its default gravity is 980, its default body is 10 units across,
 * its {@code MaxLinearVelocity} is in the thousands. Every length here is in <b>blocks</b>, so a
 * value copied out of an Unreal tutorial will be a hundred times too big.
 */
public final class AnimDynamicsSettings {

    /**
     * How far each link may bend away from where the animation has it, in degrees.
     *
     * <p>Unreal's {@code ConeAngle}, and the note on its constraint is worth keeping: <i>"a hinge is
     * a cone with 0 limitangle"</i> — at zero the chain is held rigidly in line with the animation
     * and only the bias lets it move at all.
     */
    @Configurable(name = "es.anim_dynamics.cone_angle", tips = "es.anim_dynamics.cone_angle.tips")
    @ConfigNumber(range = {0, 180}, wheel = 1)
    public float coneAngle = 30f;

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
    @Configurable(name = "es.anim_dynamics.angular_spring_constant", tips = "es.anim_dynamics.angular_spring_constant.tips")
    @ConfigNumber(range = {0, 500}, wheel = 1)
    public float angularSpringConstant = 0f;

    /**
     * Fraction of travel lost per second. Unreal's {@code AnimPhysicsConstants::LinearDamping}, 0.7.
     *
     * <p>Higher settles sooner and swings less. At 1 the chain is critically damped and follows the
     * animation almost exactly, which is the setting to reach for when a braid looks "floaty".
     */
    @Configurable(name = "es.anim_dynamics.linear_damping", tips = "es.anim_dynamics.linear_damping.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float linearDamping = 0.7f;

    /** The same for spin. Unreal's {@code AngularDamping}, also 0.7. */
    @Configurable(name = "es.anim_dynamics.angular_damping", tips = "es.anim_dynamics.angular_damping.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float angularDamping = 0.7f;

    /** How much of the world's gravity the chain feels. Zero for a cape in space. */
    @Configurable(name = "es.anim_dynamics.gravity_scale", tips = "es.anim_dynamics.gravity_scale.tips")
    @ConfigNumber(range = {-4, 4}, wheel = 0.1)
    public float gravityScale = 1f;

    /**
     * A constant push on every link, in <b>world</b> space, blocks per second squared — Unreal's
     * {@code ExternalForce}: turned into the simulation's space each frame and added to each body's
     * momentum ({@code LinearMomentum += ExternalForce * DeltaTime}, every body's mass being 1).
     *
     * <p>A steady wind, a current, a fan. Zero by default.
     */
    @Configurable(name = "es.anim_dynamics.external_force", tips = "es.anim_dynamics.external_force.tips")
    public Vector3f externalForce = new Vector3f();

    /**
     * Half the width of a link, in blocks — the body's thickness across the bone.
     *
     * <p>Two things at once, as in Unreal: it is the box the inertia is derived from, so a thicker
     * link resists twisting more, <b>and</b> it is the radius kept clear of a sphere limit, so a
     * thicker braid stands further off the head. Unreal's {@code SphereCollisionRadius}, one per body
     * there; one for the chain here.
     */
    @Configurable(name = "es.anim_dynamics.sphere_collision_radius", tips = "es.anim_dynamics.sphere_collision_radius.tips")
    @ConfigNumber(range = {0.01, 2}, wheel = 0.01)
    public float sphereCollisionRadius = 0.06f;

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
    @Configurable(name = "es.anim_dynamics.sim_space_angular_alpha", tips = "es.anim_dynamics.sim_space_angular_alpha.tips")
    @ConfigNumber(range = {0, 1}, wheel = 0.05)
    public float simSpaceAngularAlpha = 0f;

    /**
     * How much the body's own acceleration throws the chain — Unreal's
     * {@code ComponentLinearAccScale} (a scalar here, one number for all three axes).
     *
     * <p>The pseudo-force of an accelerating frame: start running and the tail is left behind, stop
     * and it swings forward. ⚠️ Unreal ships this at zero; it is on here because on a walk cycle
     * that already animates the tail, this is most of what the simulation visibly adds.
     */
    @Configurable(name = "es.anim_dynamics.component_linear_acc_scale", tips = "es.anim_dynamics.component_linear_acc_scale.tips")
    @ConfigNumber(range = {0, 4}, wheel = 0.1)
    public float componentLinearAccScale = 1f;

    /**
     * A ceiling on everything {@link #componentLinearAccScale} injects, in blocks per second
     * squared — Unreal's {@code ComponentAppliedLinearAccClamp}.
     *
     * <p>⚠️ Not optional. A teleport is one frame with an enormous velocity in it, and without a
     * clamp the chain leaves the model entirely and takes several seconds to come back.
     */
    @Configurable(name = "es.anim_dynamics.component_applied_linear_acc_clamp", tips = "es.anim_dynamics.component_applied_linear_acc_clamp.tips")
    @ConfigNumber(range = {1, 2000}, wheel = 10)
    public float componentAppliedLinearAccClamp = 200f;

    /**
     * ⚠️ How far the chain may be from where the animation put it before it is simply snapped back,
     * in blocks. Ours — Unreal's {@code SpringBone.ErrorResetThresh} plays the same part on its
     * other node.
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
    @Configurable(name = "es.anim_dynamics.num_solver_iterations_pre_update", tips = "es.anim_dynamics.num_solver_iterations_pre_update.tips")
    @ConfigNumber(range = {1, 16}, wheel = 1)
    public int numSolverIterationsPreUpdate = 4;

    /** And after. Unreal's node default is 1 — see {@code removeBias} for what this pass is for. */
    @Configurable(name = "es.anim_dynamics.num_solver_iterations_post_update", tips = "es.anim_dynamics.num_solver_iterations_post_update.tips")
    @ConfigNumber(range = {0, 8}, wheel = 1)
    public int numSolverIterationsPostUpdate = 1;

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
     * hundred units tall where a Mixamo rig is about one. So on the fox a radius of 0.06 "blocks"
     * used raw is a hair, and a reset distance of 4 is a twentieth of the animal, which makes the
     * chain decide it has been teleported on every single frame.
     *
     * <p>The angles, the damping and the iteration counts are dimensionless and copied as they are.
     *
     * <p>⚠️ {@link #angularSpringConstant} is neither. It is an angular momentum, so it carries a
     * length <i>squared</i> — every body's mass is 1 and its inertia is derived from its box, so a
     * rig at twice the size needs four times the constant for the same hang. Unreal scales its
     * spring constants the same way ({@code AngularSpringConstant * Pose.Scale³}, cubed because its
     * masses scale with volume too).
     */
    public void copyScaledInto(AnimDynamicsSettings into, float modelUnitsPerBlock) {
        copyInto(into);
        into.sphereCollisionRadius = sphereCollisionRadius * modelUnitsPerBlock;
        into.resetDistance = resetDistance * modelUnitsPerBlock;
        into.componentAppliedLinearAccClamp = componentAppliedLinearAccClamp * modelUnitsPerBlock;
        into.externalForce.mul(modelUnitsPerBlock);
        into.angularSpringConstant = angularSpringConstant * modelUnitsPerBlock * modelUnitsPerBlock;
    }

    public void copyInto(AnimDynamicsSettings copy) {
        copy.coneAngle = coneAngle;
        copy.angularSpringConstant = angularSpringConstant;
        copy.linearDamping = linearDamping;
        copy.angularDamping = angularDamping;
        copy.gravityScale = gravityScale;
        copy.externalForce.set(externalForce);
        copy.sphereCollisionRadius = sphereCollisionRadius;
        copy.simSpaceAngularAlpha = simSpaceAngularAlpha;
        copy.componentLinearAccScale = componentLinearAccScale;
        copy.componentAppliedLinearAccClamp = componentAppliedLinearAccClamp;
        copy.resetDistance = resetDistance;
        copy.numSolverIterationsPreUpdate = numSolverIterationsPreUpdate;
        copy.numSolverIterationsPostUpdate = numSolverIterationsPostUpdate;
        copy.substepHz = substepHz;
    }

    public AnimDynamicsSettings copy() {
        AnimDynamicsSettings copy = new AnimDynamicsSettings();
        copyInto(copy);
        return copy;
    }
}
