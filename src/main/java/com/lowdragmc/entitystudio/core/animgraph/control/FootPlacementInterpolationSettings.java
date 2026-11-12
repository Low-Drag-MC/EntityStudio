package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FFootPlacementInterpolationSettings} ({@code AnimNode_FootPlacement.h:231-274}):
 * the springs. A stiffness is the spring constant over a unit mass — its square root is the angular
 * frequency — and a damping of 1 is critical; neither depends on the length unit.
 *
 * <p>⚠️ {@code separationStiffness} / {@code separationDamping} are declared and shown, as Unreal
 * declares and shows them, and read by nothing: Unreal's separation spring runs on the
 * <i>floor</i> stiffness and damping ({@code AnimNode_FootPlacement.cpp:1823-1827}), and so does
 * this one. Copied as found, and noted rather than fixed, so the two behave the same.
 */
public final class FootPlacementInterpolationSettings {

    /** Unreal's {@code UnplantLinearStiffness}: how fast a lifted foot's offset from the animation springs away. */
    @Configurable(
            name = "es.foot_placement.unplant_linear_stiffness",
            tips = "es.foot_placement.unplant_linear_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float unplantLinearStiffness = 250f;

    /** Unreal's {@code UnplantLinearDamping}. */
    @Configurable(
            name = "es.foot_placement.unplant_linear_damping",
            tips = "es.foot_placement.unplant_linear_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float unplantLinearDamping = 1f;

    /** Unreal's {@code UnplantAngularStiffness}: the same for the rotation offset. */
    @Configurable(
            name = "es.foot_placement.unplant_angular_stiffness",
            tips = "es.foot_placement.unplant_angular_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float unplantAngularStiffness = 450f;

    /** Unreal's {@code UnplantAngularDamping}. */
    @Configurable(
            name = "es.foot_placement.unplant_angular_damping",
            tips = "es.foot_placement.unplant_angular_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float unplantAngularDamping = 1f;

    /** Unreal's {@code SeparationStiffness} — declared, shown, and read by nothing (see the class note). */
    @Configurable(name = "es.foot_placement.separation_stiffness", tips = "es.foot_placement.separation_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float separationStiffness = 1000f;

    /** Unreal's {@code SeparationDamping} — likewise. */
    @Configurable(name = "es.foot_placement.separation_damping", tips = "es.foot_placement.separation_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float separationDamping = 1f;

    /** Unreal's {@code FloorLinearStiffness}: how fast the plant plane's height follows the ground. */
    @Configurable(
            name = "es.foot_placement.floor_linear_stiffness",
            tips = "es.foot_placement.floor_linear_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float floorLinearStiffness = 1000f;

    /** Unreal's {@code FloorLinearDamping}. */
    @Configurable(name = "es.foot_placement.floor_linear_damping", tips = "es.foot_placement.floor_linear_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float floorLinearDamping = 1f;

    /** Unreal's {@code FloorAngularStiffness}: how fast the plant plane's normal follows the ground's. */
    @Configurable(
            name = "es.foot_placement.floor_angular_stiffness",
            tips = "es.foot_placement.floor_angular_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float floorAngularStiffness = 450f;

    /** Unreal's {@code FloorAngularDamping}. */
    @Configurable(
            name = "es.foot_placement.floor_angular_damping",
            tips = "es.foot_placement.floor_angular_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float floorAngularDamping = 1f;

    /** Unreal's {@code bEnableFloorInterpolation}: off, the plant plane is the ground under the foot this very frame. */
    @Configurable(
            name = "es.foot_placement.enable_floor_interpolation",
            tips = "es.foot_placement.enable_floor_interpolation.tips")
    public boolean enableFloorInterpolation = true;

    /** Unreal's {@code bSmoothRootBone}: move the root bone by the pelvis's smoothed offset too. */
    @Configurable(name = "es.foot_placement.smooth_root_bone", tips = "es.foot_placement.smooth_root_bone.tips")
    public boolean smoothRootBone = false;

    /** Unreal's {@code bEnableSeparationInterpolation}: spring the separation push rather than apply it at once. */
    @Configurable(
            name = "es.foot_placement.enable_separation_interpolation",
            tips = "es.foot_placement.enable_separation_interpolation.tips")
    public boolean enableSeparationInterpolation = true;
}
