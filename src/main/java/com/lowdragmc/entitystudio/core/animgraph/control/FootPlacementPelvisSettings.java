package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FFootPlacementPelvisSettings} ({@code AnimNode_FootPlacement.h:362-412}): how the
 * pelvis follows the feet down, and how it rides out the body's own vertical moves. Lengths in
 * model units.
 */
public final class FootPlacementPelvisSettings {

    /** Unreal's {@code MaxOffset}: the most the pelvis may move from the animation. At the limit the feet may not reach. */
    @Configurable(name = "es.foot_placement.max_offset", tips = "es.foot_placement.max_offset.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.01)
    public float maxOffset = 0.5f;

    /** Unreal's {@code LinearStiffness}: how fast the pelvis springs to its offset. */
    @Configurable(
            name = "es.foot_placement.pelvis_linear_stiffness",
            tips = "es.foot_placement.pelvis_linear_stiffness.tips")
    @ConfigNumber(
            range = {0, 5000},
            wheel = 10)
    public float linearStiffness = 350f;

    /** Unreal's {@code LinearDamping}. */
    @Configurable(
            name = "es.foot_placement.pelvis_linear_damping",
            tips = "es.foot_placement.pelvis_linear_damping.tips")
    @ConfigNumber(
            range = {0, 5},
            wheel = 0.05)
    public float linearDamping = 1f;

    /** Unreal's {@code HorizontalRebalancingWeight}: how much the pelvis shifts sideways over the feet's offsets. 0 is off. */
    @Configurable(
            name = "es.foot_placement.horizontal_rebalancing_weight",
            tips = "es.foot_placement.horizontal_rebalancing_weight.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float horizontalRebalancingWeight = 0.3f;

    /** Unreal's {@code MaxOffsetHorizontal}: the most horizontal foot offset the pelvis drop accounts for. */
    @Configurable(
            name = "es.foot_placement.max_offset_horizontal",
            tips = "es.foot_placement.max_offset_horizontal.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.01)
    public float maxOffsetHorizontal = 0.1f;

    /** Unreal's {@code HeelLiftRatio}: 1 lifts the heel before dropping the pelvis, 0 drops the pelvis first. */
    @Configurable(name = "es.foot_placement.heel_lift_ratio", tips = "es.foot_placement.heel_lift_ratio.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float heelLiftRatio = 0.5f;

    /**
     * Unreal's {@code PelvisHeightMode}. ⚠️ <b>Read by nothing</b>, here or in Unreal: 5.8 declares
     * the enum and the field ({@code AnimNode_FootPlacement.h:335, :397}) and never looks at either
     * — {@code SolvePelvis} takes every leg whatever it says. Carried so a blueprint written here
     * still means the same thing there, and so the setting does not quietly reappear the day Unreal
     * starts reading it. Same treatment as {@code separationStiffness} in the interpolation
     * settings, and for the same reason.
     */
    @Configurable(name = "es.foot_placement.pelvis_height_mode", tips = "es.foot_placement.pelvis_height_mode.tips")
    public PelvisHeightMode pelvisHeightMode = PelvisHeightMode.AllLegs;

    /**
     * Unreal's {@code ActorMovementCompensationMode}. ⚠️ Unreal defaults to {@code SuddenMotionOnly}:
     * through a step the pelvis holds in the world and springs up after the capsule, which reads as
     * a smooth climb over a 40 cm step. A Minecraft step is a whole block, more than a leg folds:
     * held in the world through it, the pelvis is a block under the body until the spring catches
     * up, the legs fold into the block and the hyper-compression clip pushes the feet into it —
     * a body sunk to the hips on every step, measured on the staircase scenario at a whole block
     * of offset. Vanilla bodies pop up a step and no one minds, so the default here follows the
     * body (doc 36 §4); the other two modes stay for a mover that smooths its own steps.
     */
    @Configurable(
            name = "es.foot_placement.actor_movement_compensation_mode",
            tips = "es.foot_placement.actor_movement_compensation_mode.tips")
    public ActorMovementCompensationMode actorMovementCompensationMode = ActorMovementCompensationMode.ComponentSpace;

    /** Unreal's {@code bEnableInterpolation}: spring the pelvis to its offset rather than snap. */
    @Configurable(
            name = "es.foot_placement.pelvis_enable_interpolation",
            tips = "es.foot_placement.pelvis_enable_interpolation.tips")
    public boolean enableInterpolation = true;

    /** Unreal's {@code bDisablePelvisOffsetInAir}: no compensation while the character is not on the ground. */
    @Configurable(
            name = "es.foot_placement.disable_pelvis_offset_in_air",
            tips = "es.foot_placement.disable_pelvis_offset_in_air.tips")
    public boolean disablePelvisOffsetInAir = true;

    /** Unreal's {@code DisablePelvisCurveName}: a curve that, at 1, leaves the pelvis where the animation has it. */
    @Configurable(
            name = "es.foot_placement.disable_pelvis_curve_name",
            tips = "es.foot_placement.disable_pelvis_curve_name.tips")
    public String disablePelvisCurveName = "";
}
