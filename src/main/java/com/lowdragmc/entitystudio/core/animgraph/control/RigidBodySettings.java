package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * What a Rigid Body node is told besides its physics asset — Unreal's {@code FAnimNode_RigidBody}
 * ({@code AnimNode_RigidBody.h}, defaults from its constructor, {@code AnimNode_RigidBody.cpp:183-252}), under Unreal's
 * names; its {@code FSimSpaceSettings} flattened in as {@code simSpace…} (doc 56 §18). Lengths are blocks, not Unreal's
 * centimetres: a default of Unreal's 10000 cm/s is 100 blocks/s here.
 *
 * <p>Not here: {@code OverlapChannel} (what a body meets is the physics asset's, each body's three switches),
 * {@code bUseExternalClothCollision} (no cloth), {@code bAllowPoseScalePropagation} (behind a console switch Unreal leaves
 * off), {@code BoundsVelocityMultiplier} / {@code MaxVelocityBoundsExpansion} (Chaos's bounds; Box3D sizes its own),
 * {@code bUseLocalLODThresholdOnly} (it opts out of a console switch there is none of).
 *
 * <p>Pins where Unreal has them; its {@code SimSpaceSettings} pins as one struct, the flattened fields here each.
 */
public final class RigidBodySettings {

    /** Unreal's {@code bDefaultToSkeletalMeshPhysicsAsset}: with no override, the physics asset of the pose source. */
    @Configurable(
            name = "es.rigid_body.default_to_pose_source_physics_asset",
            tips = "es.rigid_body.default_to_pose_source_physics_asset.tips")
    public boolean defaultToSkeletalMeshPhysicsAsset = true;

    /** Unreal's {@code bUseDefaultAsSimulated}: the asset's Default bodies simulate too; off, they follow the animation. */
    @Configurable(name = "es.rigid_body.use_default_as_simulated", tips = "es.rigid_body.use_default_as_simulated.tips")
    public boolean useDefaultAsSimulated = false;

    /** Unreal's {@code SimulationSpace}. */
    @Configurable(name = "es.rigid_body.simulation_space", tips = "es.rigid_body.simulation_space.tips")
    public RigidBodySimulationSpace simulationSpace = RigidBodySimulationSpace.ComponentSpace;

    /** Unreal's {@code BaseBoneRef}: the bone a Base Bone Space simulation moves with; empty, the root. */
    @Configurable(name = "es.rigid_body.base_bone", tips = "es.rigid_body.base_bone.tips")
    public BoneName baseBoneRef = BoneName.of("");

    /** Unreal's {@code bOverrideWorldGravity}. */
    @Configurable(
            name = "es.rigid_body.use_override_world_gravity",
            tips = "es.rigid_body.use_override_world_gravity.tips")
    public boolean useOverrideWorldGravity = false;

    /** Unreal's {@code OverrideWorldGravity}: blocks/s², in the world. */
    @Configurable(name = "es.rigid_body.override_world_gravity", tips = "es.rigid_body.override_world_gravity.tips")
    @ConfigNumber(
            range = {-1000, 1000},
            wheel = 1)
    @PinHiddenByDefault
    public Vector3f overrideWorldGravity = new Vector3f();

    /** Unreal's {@code ExternalForce}: a force on every simulated body, in the world (kg·blocks/s²). */
    @Configurable(name = "es.rigid_body.external_force", tips = "es.rigid_body.external_force.tips")
    @ConfigNumber(
            range = {-1000, 1000},
            wheel = 0.1)
    @PinShownByDefault
    public Vector3f externalForce = new Vector3f();

    /**
     * Unreal's {@code ComponentLinearAccScale}: of the character's acceleration, how much the bodies feel, per axis — the
     * older way to the simulation space settings' (do not use both).
     */
    @Configurable(
            name = "es.rigid_body.component_linear_acc_scale",
            tips = "es.rigid_body.component_linear_acc_scale.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @PinHiddenByDefault
    public Vector3f componentLinearAccScale = new Vector3f();

    /** Unreal's {@code ComponentLinearVelScale}: of the character's speed, how much drags the bodies, per axis. */
    @Configurable(
            name = "es.rigid_body.component_linear_vel_scale",
            tips = "es.rigid_body.component_linear_vel_scale.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @PinHiddenByDefault
    public Vector3f componentLinearVelScale = new Vector3f();

    /** Unreal's {@code ComponentAppliedLinearAccClamp}: what those two may add, per axis, blocks/s². */
    @Configurable(
            name = "es.rigid_body.component_applied_linear_acc_clamp",
            tips = "es.rigid_body.component_applied_linear_acc_clamp.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 1)
    public Vector3f componentAppliedLinearAccClamp = new Vector3f(100, 100, 100);

    // ---- Unreal's FSimSpaceSettings

    /** {@code WorldAlpha}: of the simulation space's moving, how much reaches the bodies; 0 switches it all off. */
    @Configurable(name = "es.rigid_body.sim_space.world_alpha", tips = "es.rigid_body.sim_space.world_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @PinHiddenByDefault
    public float simSpaceWorldAlpha = 0f;

    /** {@code VelocityScaleZ}: of the up and down moving (jumps, crouches), how much; Unreal's Z is our Y. */
    @Configurable(
            name = "es.rigid_body.sim_space.velocity_scale_y",
            tips = "es.rigid_body.sim_space.velocity_scale_y.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @PinHiddenByDefault
    public float simSpaceVelocityScaleZ = 1f;

    /** {@code DampingAlpha}: of the simulation space's speed, how much the bodies' damping drags against. */
    @Configurable(name = "es.rigid_body.sim_space.damping_alpha", tips = "es.rigid_body.sim_space.damping_alpha.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @PinHiddenByDefault
    public float simSpaceDampingAlpha = 1f;

    /** {@code MaxLinearVelocity}: blocks/s; the default is "no limit". */
    @Configurable(
            name = "es.rigid_body.sim_space.max_linear_velocity",
            tips = "es.rigid_body.sim_space.max_linear_velocity.tips")
    @ConfigNumber(
            range = {0, 1000},
            wheel = 1)
    @PinHiddenByDefault
    public float simSpaceMaxLinearVelocity = 100f;

    /** {@code MaxAngularVelocity}: radians/s. */
    @Configurable(
            name = "es.rigid_body.sim_space.max_angular_velocity",
            tips = "es.rigid_body.sim_space.max_angular_velocity.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 1)
    @PinHiddenByDefault
    public float simSpaceMaxAngularVelocity = 10000f;

    /** {@code MaxLinearAcceleration}: blocks/s². */
    @Configurable(
            name = "es.rigid_body.sim_space.max_linear_acceleration",
            tips = "es.rigid_body.sim_space.max_linear_acceleration.tips")
    @ConfigNumber(
            range = {0, 1000},
            wheel = 1)
    @PinHiddenByDefault
    public float simSpaceMaxLinearAcceleration = 100f;

    /** {@code MaxAngularAcceleration}: radians/s². */
    @Configurable(
            name = "es.rigid_body.sim_space.max_angular_acceleration",
            tips = "es.rigid_body.sim_space.max_angular_acceleration.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 1)
    @PinHiddenByDefault
    public float simSpaceMaxAngularAcceleration = 10000f;

    /** {@code ExternalLinearDragV}: drag on each body's whole speed, per axis of the simulation space, 1/s. */
    @Configurable(
            name = "es.rigid_body.sim_space.external_linear_drag",
            tips = "es.rigid_body.sim_space.external_linear_drag.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.05)
    @PinHiddenByDefault
    public Vector3f simSpaceExternalLinearDrag = new Vector3f();

    /** {@code ExternalLinearVelocity}: a speed the space acts as if it had, in the world — a wind; blocks/s. */
    @Configurable(
            name = "es.rigid_body.sim_space.external_linear_velocity",
            tips = "es.rigid_body.sim_space.external_linear_velocity.tips")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    @PinHiddenByDefault
    public Vector3f simSpaceExternalLinearVelocity = new Vector3f();

    /** {@code ExternalAngularVelocity}: a turning the space acts as if it had, in the world; radians/s. */
    @Configurable(
            name = "es.rigid_body.sim_space.external_angular_velocity",
            tips = "es.rigid_body.sim_space.external_angular_velocity.tips")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    @PinHiddenByDefault
    public Vector3f simSpaceExternalAngularVelocity = new Vector3f();

    // ---- the rest of Unreal's Settings

    /** {@code bEnableWorldGeometry}: the world near the character in the simulation — each body meets what its asset says. */
    @Configurable(name = "es.rigid_body.enable_world_geometry", tips = "es.rigid_body.enable_world_geometry.tips")
    public boolean enableWorldGeometry = false;

    /** {@code CachedBoundsScale}: how far past the bodies the world is taken in, so it is not gathered every frame. */
    @Configurable(name = "es.rigid_body.cached_bounds_scale", tips = "es.rigid_body.cached_bounds_scale.tips")
    @ConfigNumber(
            range = {1, 2},
            wheel = 0.05)
    public float cachedBoundsScale = 1.2f;

    /**
     * {@code bForceDisableCollisionBetweenConstraintBodies}: no two bodies joined meet — for this node; Unreal writes it into
     * the asset's table (and its tooltip says the opposite).
     */
    @Configurable(
            name = "es.rigid_body.force_disable_collision_between_constraint_bodies",
            tips = "es.rigid_body.force_disable_collision_between_constraint_bodies.tips")
    public boolean forceDisableCollisionBetweenConstraintBodies = false;

    /** {@code bTransferBoneVelocities}: starting, the bodies take the speed the animation had them moving at. */
    @Configurable(name = "es.rigid_body.transfer_bone_velocities", tips = "es.rigid_body.transfer_bone_velocities.tips")
    @PinHiddenByDefault
    public boolean transferBoneVelocities = false;

    /** {@code bFreezeIncomingPoseOnStart}: starting, the animation coming in is held — the bodies take over from it. */
    @Configurable(
            name = "es.rigid_body.freeze_incoming_pose_on_start",
            tips = "es.rigid_body.freeze_incoming_pose_on_start.tips")
    public boolean freezeIncomingPoseOnStart = false;

    /** {@code bClampLinearTranslationLimitToRefPose}: a body locked to its parent pulled back if it gets further than it should. */
    @Configurable(
            name = "es.rigid_body.clamp_linear_translation_limit_to_ref_pose",
            tips = "es.rigid_body.clamp_linear_translation_limit_to_ref_pose.tips")
    public boolean clampLinearTranslationLimitToRefPose = false;

    /** {@code WorldSpaceMinimumScale}: a character scaled smaller than this simulates nothing in World Space. */
    @Configurable(
            name = "es.rigid_body.world_space_minimum_scale",
            tips = "es.rigid_body.world_space_minimum_scale.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.01)
    public float worldSpaceMinimumScale = 0.01f;

    /** {@code EvaluationResetTime}: seconds without a frame after which the bodies start again from the animation. */
    @Configurable(name = "es.rigid_body.evaluation_reset_time", tips = "es.rigid_body.evaluation_reset_time.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.01)
    public float evaluationResetTime = 0.01f;

    /** {@code bAllowCCD}: a body set to Continuous Collision in the asset gets it here. */
    @Configurable(name = "es.rigid_body.allow_ccd", tips = "es.rigid_body.allow_ccd.tips")
    public boolean allowCCD = false;

    /** {@code SimulationTiming}. */
    @Configurable(name = "es.rigid_body.simulation_timing", tips = "es.rigid_body.simulation_timing.tips")
    public RigidBodySimulationTiming simulationTiming = RigidBodySimulationTiming.Default;
}
