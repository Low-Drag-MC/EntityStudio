package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FFootPlacementPlantSettings} ({@code AnimNode_FootPlacement.h:453-517}): when a
 * foot counts as planted, what a plant holds, and how far it may drift before it lets go.
 *
 * <p>⚠️ Every length is in <b>model units</b> — a block, on an imported rig — where Unreal's are
 * centimetres; the defaults are Unreal's divided by a hundred (35 cm → 0.35). Speeds likewise, per
 * second.
 */
public final class FootPlacementPlantSettings {

    /** Unreal's {@code SpeedThreshold}: below this foot speed the foot may plant. */
    @Configurable(name = "es.foot_placement.speed_threshold", tips = "es.foot_placement.speed_threshold.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.05)
    public float speedThreshold = 0.6f;

    /** Unreal's {@code DistanceToGround}: how close to the animation's ground the foot has to be to plant. */
    @Configurable(name = "es.foot_placement.distance_to_ground", tips = "es.foot_placement.distance_to_ground.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float distanceToGround = 0.1f;

    /** Unreal's {@code LockType}. */
    @Configurable(name = "es.foot_placement.lock_type", tips = "es.foot_placement.lock_type.tips")
    public FootPlacementLockType lockType = FootPlacementLockType.PivotAroundBall;

    /** Unreal's {@code UnplantRadius}: how far the planted foot may be pulled from where the animation has it before it unplants. */
    @Configurable(name = "es.foot_placement.unplant_radius", tips = "es.foot_placement.unplant_radius.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.01)
    public float unplantRadius = 0.35f;

    /** Unreal's {@code ReplantRadiusRatio}: the fraction of the unplant radius within which an unplanted foot replants. 1 slides instead. */
    @Configurable(name = "es.foot_placement.replant_radius_ratio", tips = "es.foot_placement.replant_radius_ratio.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float replantRadiusRatio = 0.35f;

    /** Unreal's {@code UnplantAngle}: degrees of twist the planted foot may be off the animation before it unplants. */
    @Configurable(name = "es.foot_placement.unplant_angle", tips = "es.foot_placement.unplant_angle.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float unplantAngle = 45f;

    /** Unreal's {@code ReplantAngleRatio}: the fraction of the unplant angle within which it replants. 1 slides instead. */
    @Configurable(name = "es.foot_placement.replant_angle_ratio", tips = "es.foot_placement.replant_angle_ratio.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float replantAngleRatio = 0.5f;

    /** Unreal's {@code MaxExtensionRatio}: how much of the leg's remaining reach a plant may use up. */
    @Configurable(name = "es.foot_placement.max_extension_ratio", tips = "es.foot_placement.max_extension_ratio.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float maxExtensionRatio = 0.5f;

    /** Unreal's {@code MinExtensionRatio}: the leg may never be compressed shorter than this fraction of its length. */
    @Configurable(name = "es.foot_placement.min_extension_ratio", tips = "es.foot_placement.min_extension_ratio.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float minExtensionRatio = 0.2f;

    /** Unreal's {@code SeparatingDistance}: keep each foot this far from the midpoint plane between the feet. 0 is off. */
    @Configurable(name = "es.foot_placement.separating_distance", tips = "es.foot_placement.separating_distance.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float separatingDistance = 0f;

    /** Unreal's {@code UnalignmentSpeedThreshold}: above this foot speed the foot stops following the ground at all. */
    @Configurable(
            name = "es.foot_placement.unalignment_speed_threshold",
            tips = "es.foot_placement.unalignment_speed_threshold.tips")
    @ConfigNumber(
            range = {0, 50},
            wheel = 0.1)
    public float unalignmentSpeedThreshold = 2f;

    /** Unreal's {@code AnkleTwistReduction}: how much of the twist the ground alignment puts into the ankle is taken back out. */
    @Configurable(
            name = "es.foot_placement.ankle_twist_reduction",
            tips = "es.foot_placement.ankle_twist_reduction.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float ankleTwistReduction = 0.75f;

    /** Unreal's {@code bReconstructWorldPlantFromVelocity}: rebuild last frame's plant from the character's velocity rather than keep it in the world. */
    @Configurable(
            name = "es.foot_placement.reconstruct_world_plant_from_velocity",
            tips = "es.foot_placement.reconstruct_world_plant_from_velocity.tips")
    public boolean reconstructWorldPlantFromVelocity = false;

    /** Unreal's {@code bAdjustHeelBeforePlanting}: lift the heel against over-extension before the foot has ever reached its plant. */
    @Configurable(
            name = "es.foot_placement.adjust_heel_before_planting",
            tips = "es.foot_placement.adjust_heel_before_planting.tips")
    public boolean adjustHeelBeforePlanting = false;
}
