package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * <b>What an author tunes about an Anim Dynamics node</b> — Unreal's {@code FAnimNode_AnimDynamics}
 * properties, <b>under Unreal's names</b>, so that a tutorial written for Unreal reads straight
 * across. What is per body — the box, the joint offset, the constraint setup, the collision radius —
 * lives on {@link AnimPhysBodyDefinition}, one per bone of the chain, as it does there.
 *
 * <h2>What maps to what</h2>
 *
 * <table>
 *   <tr><th>Unreal</th><th>Here</th></tr>
 *   <tr><td>{@code bChain}</td><td>{@link #chain}</td></tr>
 *   <tr><td>{@code SimulationSpace} / {@code RelativeSpaceBone}</td><td>the same</td></tr>
 *   <tr><td>{@code bDoUpdate} / {@code bDoEval}</td><td>the same</td></tr>
 *   <tr><td>{@code GravityScale}, {@code bUseGravityOverride} / {@code GravityOverride} /
 *       {@code bGravityOverrideInSimSpace}</td><td>the same</td></tr>
 *   <tr><td>{@code bAngularSpring} + {@code AngularSpringConstant}, {@code bLinearSpring} +
 *       {@code LinearSpringConstant}</td><td>the constants, zero meaning off</td></tr>
 *   <tr><td>{@code LinearDampingOverride} / {@code AngularDampingOverride}</td><td>{@link #linearDamping}
 *       / {@link #angularDamping}, always applied</td></tr>
 *   <tr><td>{@code ExternalForce}</td><td>the same</td></tr>
 *   <tr><td>{@code ComponentLinearAccScale} / {@code ComponentLinearVelScale} /
 *       {@code ComponentAppliedLinearAccClamp}</td><td>the same, scalars rather than per axis</td></tr>
 *   <tr><td>{@code SimSpaceSettings}: {@code SimSpaceAngularAlpha}, {@code ExternalAngularVelocity},
 *       {@code MaxAngularVelocity}, {@code MaxAngularAcceleration}</td><td>the same</td></tr>
 *   <tr><td>{@code bOverrideAngularBias} + {@code AngularBiasOverride}</td><td>{@link #angularBiasOverride},
 *       starting at the constant it would override</td></tr>
 *   <tr><td>{@code NumSolverIterationsPreUpdate} / {@code PostUpdate}</td><td>the same</td></tr>
 *   <tr><td>{@code MaxSubstepDeltaTime} (1/60)</td><td>{@link #substepHz}</td></tr>
 *   <tr><td>{@code PhysicsBodyDefinitions}, {@code SphericalLimits}, {@code PlanarLimits}</td><td>lists
 *       on the node — {@link AnimPhysBodyDefinition}, {@link AnimPhysSphericalLimit},
 *       {@link AnimPhysPlanarLimit}</td></tr>
 *   <tr><td>—</td><td>{@link #resetDistance}: ours, a teleport catch-all Unreal does not need</td></tr>
 *   <tr><td>{@code bEnableWind} / {@code WindScale}</td><td>not implemented: Unreal reads the level's
 *       wind sources, and there is no such thing here; a steady wind is {@link #externalForce}</td></tr>
 *   <tr><td>{@code WorldSpaceMinimumScale}, {@code RetargetingSettings}</td><td>not applicable</td></tr>
 * </table>
 *
 * <h2>⚠️ Unreal's numbers do not transfer</h2>
 *
 * <p>Unreal works in centimetres. Its default gravity is 980, its default body is 10 units across,
 * its {@code MaxLinearVelocity} is in the thousands. Every length here is in <b>blocks</b>, so a
 * value copied out of an Unreal tutorial will be a hundred times too big.
 */
public final class AnimDynamicsSettings {

    // ---- setup ----

    /**
     * Whether the bones from Bound Bone down to Chain End are simulated as a chain, or only the
     * Bound Bone as a single body — Unreal's {@code bChain}. A pouch, a bell, an earring is one body.
     */
    @Configurable(name = "es.anim_dynamics.chain", tips = "es.anim_dynamics.chain.tips")
    public boolean chain = true;

    /** The space the chain is simulated in — see {@link AnimPhysSimSpaceType}. */
    @Configurable(name = "es.anim_dynamics.simulation_space", tips = "es.anim_dynamics.simulation_space.tips")
    public AnimPhysSimSpaceType simulationSpace = AnimPhysSimSpaceType.Component;

    /** The bone whose space is simulated in, when the space is {@code BoneRelative}. */
    @Configurable(name = "es.anim_dynamics.relative_space_bone", tips = "es.anim_dynamics.relative_space_bone.tips")
    public BoneName relativeSpaceBone = BoneName.EMPTY;

    /** Whether the simulation is stepped at all — Unreal's {@code bDoUpdate}. Off freezes the chain where it is. */
    @Configurable(name = "es.anim_dynamics.do_update", tips = "es.anim_dynamics.do_update.tips")
    public boolean doUpdate = true;

    /** Whether the node writes anything — Unreal's {@code bDoEval}. Off passes the animation through untouched. */
    @Configurable(name = "es.anim_dynamics.do_eval", tips = "es.anim_dynamics.do_eval.tips")
    public boolean doEval = true;

    // ---- physics parameters ----

    /** How much of gravity the chain feels. Zero for a cape in space. */
    @Configurable(name = "es.anim_dynamics.gravity_scale", tips = "es.anim_dynamics.gravity_scale.tips")
    @ConfigNumber(
            range = {-4, 4},
            wheel = 0.1)
    public float gravityScale = 1f;

    /** Use {@link #gravityOverride} in place of the world's gravity — Unreal's {@code bUseGravityOverride}. */
    @Configurable(name = "es.anim_dynamics.use_gravity_override", tips = "es.anim_dynamics.use_gravity_override.tips")
    public boolean useGravityOverride = false;

    /** The gravity to use instead, blocks per second squared, still scaled by {@link #gravityScale}. */
    @Configurable(name = "es.anim_dynamics.gravity_override", tips = "es.anim_dynamics.gravity_override.tips")
    public Vector3f gravityOverride = new Vector3f();

    /** Whether the override is given in the simulation's space rather than the world's — Unreal's {@code bGravityOverrideInSimSpace}. */
    @Configurable(
            name = "es.anim_dynamics.gravity_override_in_sim_space",
            tips = "es.anim_dynamics.gravity_override_in_sim_space.tips")
    public boolean gravityOverrideInSimSpace = false;

    /**
     * <b>How hard each bone is pulled back to where the animation has it</b>, per radian of error.
     *
     * <p>Unreal's {@code AngularSpringConstant} with {@code bAngularSpring} on
     * ({@code FAnimPhysSpring::ApplyAngular}: a torque along the axis from the body's own forward to
     * the target, proportional to the angle between them). Zero is off, which is Unreal's default and
     * means <b>gravity always wins</b>: the chain sags until the limit stops it and stays there, which
     * reads as a broken tail rather than a swinging one.
     *
     * <p>⚠️ A momentum per radian per second, so it is not a fraction and has no natural maximum:
     * turn it up until the chain follows the animation as closely as the look wants, then take it
     * back until it swings again.
     *
     * <p>⚠️⚠️⚠️ <b>Its usable ceiling depends on how long the bones are, and past that the chain comes
     * apart rather than merely stiffening.</b> This is an explicit force integrated per substep and a
     * body's inertia goes with the <b>square</b> of its bone, so the same number that is gentle on a
     * tail is violent on a hem: the joint constraint cannot take the velocity back within its
     * iterations and the links separate. Measured on a three-link chain at Minecraft's gravity
     * ({@code AnimDynamicsChainTest.aSimulatedChainKeepsItsBoneLengthsAtGarmentScale}), as a multiple
     * of the bone length it should be: a 0.16-block bone at the default 60 Hz is 1.02× at 30, 1.54× at
     * 45 and <b>8.8×</b> at 60; a 0.10-block bone is 14.5× at 30.
     *
     * <p>⭐ <b>The cure is a shorter step, not a softer spring</b>: the same chains at
     * {@link #substepHz} = 120 are within 1% of their own length all the way to 60. Turning this up
     * past about 30 buys very little hold either way, so a garment wants 120 Hz and a moderate
     * constant rather than the other way round.
     */
    @Configurable(
            name = "es.anim_dynamics.angular_spring_constant",
            tips = "es.anim_dynamics.angular_spring_constant.tips")
    @ConfigNumber(
            range = {0, 500},
            wheel = 1)
    public float angularSpringConstant = 0f;

    /**
     * How hard each body is pulled back to <b>where</b> the animation has it — Unreal's
     * {@code LinearSpringConstant} with {@code bLinearSpring} on. Zero is off. What a joint that is
     * allowed to slide ({@code Linear … Limit Type = Free}) needs to come back from sliding.
     */
    @Configurable(
            name = "es.anim_dynamics.linear_spring_constant",
            tips = "es.anim_dynamics.linear_spring_constant.tips")
    @ConfigNumber(
            range = {0, 500},
            wheel = 1)
    public float linearSpringConstant = 0f;

    /**
     * Fraction of travel lost per second. Unreal's {@code AnimPhysicsConstants::LinearDamping}, 0.7.
     *
     * <p>Higher settles sooner and swings less. At 1 the chain is critically damped and follows the
     * animation almost exactly, which is the setting to reach for when a braid looks "floaty".
     */
    @Configurable(name = "es.anim_dynamics.linear_damping", tips = "es.anim_dynamics.linear_damping.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float linearDamping = 0.7f;

    /** The same for spin. Unreal's {@code AngularDamping}, also 0.7. */
    @Configurable(name = "es.anim_dynamics.angular_damping", tips = "es.anim_dynamics.angular_damping.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float angularDamping = 0.7f;

    /**
     * A constant push on every link, in <b>world</b> space, blocks per second squared — Unreal's
     * {@code ExternalForce}: turned into the simulation's space each frame and added to each body's
     * momentum ({@code LinearMomentum += ExternalForce * DeltaTime}, every body's mass being 1).
     */
    @Configurable(name = "es.anim_dynamics.external_force", tips = "es.anim_dynamics.external_force.tips")
    public Vector3f externalForce = new Vector3f();

    /**
     * How much the body's own acceleration throws the chain — Unreal's
     * {@code ComponentLinearAccScale} (a scalar here, one number for all three axes).
     *
     * <p>Start running and the tail is left behind, stop and it swings forward. ⚠️ Unreal ships this
     * at zero; it is on here because on a walk cycle that already animates the tail, this is most
     * of what the simulation visibly adds.
     */
    @Configurable(
            name = "es.anim_dynamics.component_linear_acc_scale",
            tips = "es.anim_dynamics.component_linear_acc_scale.tips")
    @ConfigNumber(
            range = {0, 4},
            wheel = 0.1)
    public float componentLinearAccScale = 1f;

    /**
     * How much the body's own <b>speed</b> pushes the chain back — Unreal's
     * {@code ComponentLinearVelScale}. At a steady run the acceleration is nothing, so this is the
     * only thing that makes a cape stream out behind a runner. Zero, as in Unreal.
     */
    @Configurable(
            name = "es.anim_dynamics.component_linear_vel_scale",
            tips = "es.anim_dynamics.component_linear_vel_scale.tips")
    @ConfigNumber(
            range = {0, 4},
            wheel = 0.1)
    public float componentLinearVelScale = 0f;

    /**
     * A ceiling on everything the two scales above inject, in blocks per second squared — Unreal's
     * {@code ComponentAppliedLinearAccClamp}.
     *
     * <p>⚠️ Not optional. A teleport is one frame with an enormous velocity in it, and without a
     * clamp the chain leaves the model entirely and takes several seconds to come back.
     */
    @Configurable(
            name = "es.anim_dynamics.component_applied_linear_acc_clamp",
            tips = "es.anim_dynamics.component_applied_linear_acc_clamp.tips")
    @ConfigNumber(
            range = {1, 2000},
            wheel = 10)
    public float componentAppliedLinearAccClamp = 200f;

    /**
     * <b>How much turning on the spot throws the chain out</b> — Unreal's
     * {@code SimSpaceSettings.SimSpaceAngularAlpha}.
     *
     * <p><b>Zero, which is Unreal's default too.</b> The simulation runs in its own space, so a body
     * that spins where it stands has not moved at all as far as the solver can see: the chain turns
     * with the body as if it were part of it. It shipped here <i>on</i> for a while, "so that turning
     * round swings the tail" — and what it did instead was fling it. A Minecraft body's yaw is not a
     * smooth quantity: a mouse flick turns the body tens of degrees in one tick, a turn rate of ten
     * to fifteen radians a second, and the centrifugal term goes with the SQUARE of that.
     */
    @Configurable(
            name = "es.anim_dynamics.sim_space_angular_alpha",
            tips = "es.anim_dynamics.sim_space_angular_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float simSpaceAngularAlpha = 0f;

    /** A constant spin of the simulation's space, radians per second in world space — Unreal's {@code ExternalAngularVelocity}. */
    @Configurable(
            name = "es.anim_dynamics.external_angular_velocity",
            tips = "es.anim_dynamics.external_angular_velocity.tips")
    public Vector3f externalAngularVelocity = new Vector3f();

    /**
     * A ceiling on the injected turn rate, radians per second — Unreal's {@code MaxAngularVelocity}.
     * ⚠️ Unreal's default is ten thousand, which is no ceiling; forty here, because a Minecraft
     * mouse flick is a real thirty radians a second and the centrifugal term squares it.
     */
    @Configurable(name = "es.anim_dynamics.max_angular_velocity", tips = "es.anim_dynamics.max_angular_velocity.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 1)
    public float maxAngularVelocity = 40f;

    /** And on its derivative, radians per second squared — Unreal's {@code MaxAngularAcceleration}. */
    @Configurable(
            name = "es.anim_dynamics.max_angular_acceleration",
            tips = "es.anim_dynamics.max_angular_acceleration.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 10)
    public float maxAngularAcceleration = 400f;

    /**
     * How hard a limit pulls a body back once it is past it — Unreal's {@code AngularBiasOverride},
     * starting at the constant it overrides ({@code AnimPhysicsConstants::JointBiasFactor}, 0.3).
     */
    @Configurable(name = "es.anim_dynamics.angular_bias_override", tips = "es.anim_dynamics.angular_bias_override.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float angularBiasOverride = AnimPhys.JOINT_BIAS;

    /**
     * ⚠️ How far the chain may be from where the animation put it before it is simply snapped back,
     * in blocks. Ours — Unreal's {@code SpringBone.ErrorResetThresh} plays the same part on its
     * other node.
     *
     * <p>The catch-all for everything that is not a simulation problem: a teleport, a dimension
     * change, a mount, the first frame after the model was swapped.
     */
    @Configurable(name = "es.anim_dynamics.reset_distance", tips = "es.anim_dynamics.reset_distance.tips")
    @ConfigNumber(
            range = {0.5, 64},
            wheel = 0.5)
    public float resetDistance = 4f;

    /** Solver iterations before the integration step. Unreal's node default is 4. */
    @Configurable(
            name = "es.anim_dynamics.num_solver_iterations_pre_update",
            tips = "es.anim_dynamics.num_solver_iterations_pre_update.tips")
    @ConfigNumber(
            range = {1, 16},
            wheel = 1)
    public int numSolverIterationsPreUpdate = 4;

    /** And after. Unreal's node default is 1 — see {@code removeBias} for what this pass is for. */
    @Configurable(
            name = "es.anim_dynamics.num_solver_iterations_post_update",
            tips = "es.anim_dynamics.num_solver_iterations_post_update.tips")
    @ConfigNumber(
            range = {0, 8},
            wheel = 1)
    public int numSolverIterationsPostUpdate = 1;

    /**
     * The fixed rate the solver steps at, whatever the frame rate.
     *
     * <p>⚠️ A variable step makes a chain behave differently on a faster machine, which is the one
     * thing secondary motion must not do — it is judged entirely by eye. Unreal's default is the same
     * 60, with the same debt accounting (see {@code AnimDynamicsChain}).
     *
     * <p>⭐ <b>Short bones want a shorter step.</b> 60 is a rate for limbs; cloth authored as bones is
     * a sixth of a block a link, and at that size the angular spring goes unstable well inside its own
     * range — see {@link #angularSpringConstant} for the measurements. Doubling this to 120 costs one
     * more solver pass and moves that cliff out past anything an author would type.
     */
    @Configurable(name = "es.anim_dynamics.substep_hz", tips = "es.anim_dynamics.substep_hz.tips")
    @ConfigNumber(
            range = {15, 240},
            wheel = 5)
    public int substepHz = 60;

    /**
     * Fills {@code into} with these settings, with every <b>length</b> multiplied by
     * {@code modelUnitsPerBlock}.
     *
     * <p>These are authored in blocks, because that is what an author can picture. The solver works
     * in the rig's <b>model space</b>, and glTF carries no unit convention — the import fits a model
     * to blocks, so the factor is 1 there, but a rig scaled by hand is not, and every length and
     * acceleration crossing into the simulation goes through the factor. Angles, damping, fractions
     * and iteration counts are dimensionless and copied as they are.
     *
     * <p>⚠️ {@link #angularSpringConstant} is an angular momentum and carries a length
     * <i>squared</i> — every body's mass is 1 and its inertia is derived from its box, so a rig at
     * twice the size needs four times the constant for the same hang. {@link #linearSpringConstant}
     * is length-free: its impulse already scales with the distance it acts over.
     *
     * <p>⚠️ {@link #externalForce} and {@link #gravityOverride} are <b>not</b> converted here, and
     * the copy keeps them as authored: they are world-space vectors, so they have to be turned into
     * the simulation's axes as well as its units, which is {@code AnimDynamicsSim.measure}'s job —
     * it is the only place that knows the space's own transform. Scaling them here as well was dead
     * code that would have been wrong the day something read it.
     */
    public void copyScaledInto(AnimDynamicsSettings into, float modelUnitsPerBlock) {
        copyInto(into);
        into.resetDistance = resetDistance * modelUnitsPerBlock;
        into.componentAppliedLinearAccClamp = componentAppliedLinearAccClamp * modelUnitsPerBlock;
        into.angularSpringConstant = angularSpringConstant * modelUnitsPerBlock * modelUnitsPerBlock;
    }

    public void copyInto(AnimDynamicsSettings copy) {
        copy.chain = chain;
        copy.simulationSpace = simulationSpace;
        copy.relativeSpaceBone = relativeSpaceBone;
        copy.doUpdate = doUpdate;
        copy.doEval = doEval;
        copy.gravityScale = gravityScale;
        copy.useGravityOverride = useGravityOverride;
        copy.gravityOverride.set(gravityOverride);
        copy.gravityOverrideInSimSpace = gravityOverrideInSimSpace;
        copy.angularSpringConstant = angularSpringConstant;
        copy.linearSpringConstant = linearSpringConstant;
        copy.linearDamping = linearDamping;
        copy.angularDamping = angularDamping;
        copy.externalForce.set(externalForce);
        copy.componentLinearAccScale = componentLinearAccScale;
        copy.componentLinearVelScale = componentLinearVelScale;
        copy.componentAppliedLinearAccClamp = componentAppliedLinearAccClamp;
        copy.simSpaceAngularAlpha = simSpaceAngularAlpha;
        copy.externalAngularVelocity.set(externalAngularVelocity);
        copy.maxAngularVelocity = maxAngularVelocity;
        copy.maxAngularAcceleration = maxAngularAcceleration;
        copy.angularBiasOverride = angularBiasOverride;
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
