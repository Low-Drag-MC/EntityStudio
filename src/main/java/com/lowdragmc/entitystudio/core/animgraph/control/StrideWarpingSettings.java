package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Unreal's {@code FAnimNode_StrideWarping} ({@code AnimNode_StrideWarping.h:36-145}) minus its
 * pins and its debug draw: how far each foot's stride is scaled, and what is scaled about what.
 *
 * <p><b>What the node is for.</b> A walk cycle is authored at one speed. Play it under a body that
 * moves at another and the planted foot slides — the animation's feet travel at the clip's speed
 * while the ground travels at the body's. The usual patch is to raise the play rate until the two
 * agree, which turns a walk into a scurry. Stride warping instead <b>scales the stride</b>: each IK
 * foot is pushed further from, or pulled closer to, a line under its own thigh, along the direction
 * of travel, by the ratio of the two speeds. The feet then cover the ground the body covers at the
 * cadence the animator authored.
 *
 * <p>⚠️ In Graph mode that ratio is <b>the body's speed over the animation's own root motion
 * speed</b>, so a clip with no root motion has nothing to divide by and the node holds at 1 (see
 * {@link #minRootMotionSpeedThreshold} and {@link #disableIfMissingRootMotion}). The hf_man and spider
 * walks are authored in place and carried by the mover, which is exactly that case (doc 36 §9.7), so
 * they use Manual mode, where the author drives {@code strideScale} from a curve or a variable. A walk
 * authored travelling, with its root motion enabled, works in Graph mode under any root motion mode —
 * the snow sword's (doc 36 §9.18) — and its stride direction is then the travel's, not the pin's.
 *
 * <p>Distances are in model units, Unreal's centimetres divided by a hundred.
 */
public final class StrideWarpingSettings {

    /** Unreal's {@code Mode}: {@code Graph} derives the scale from root motion, {@code Manual} takes the pin. */
    @Configurable(name = "es.stride_warping.mode", tips = "es.stride_warping.mode.tips")
    public WarpingEvaluationMode mode = WarpingEvaluationMode.Manual;

    /** Unreal's {@code PelvisBone}: the bone the legs hang from, pulled down so the warped feet stay reachable. */
    @Configurable(name = "es.stride_warping.pelvis_bone", tips = "es.stride_warping.pelvis_bone.tips")
    public BoneName pelvisBone = BoneName.EMPTY;

    /**
     * Unreal's {@code IKFootRootBone}: the bone the IK feet hang from, which gives the floor its
     * plane. ⚠️ Optional here, as it is for Foot Placement: a rig without one uses the rig's origin.
     */
    @Configurable(name = "es.stride_warping.ik_foot_root_bone", tips = "es.stride_warping.ik_foot_root_bone.tips")
    public BoneName ikFootRootBone = BoneName.EMPTY;

    /**
     * Unreal's {@code MinRootMotionSpeedThreshold}: under this much root motion speed the ratio is
     * meaningless (it divides by it), so the scale snaps back to 1.
     */
    @Configurable(
            name = "es.stride_warping.min_root_motion_speed",
            tips = "es.stride_warping.min_root_motion_speed.tips")
    @ConfigNumber(
            range = {0.0001, 10},
            wheel = 0.01)
    @PinHiddenByDefault
    public float minRootMotionSpeedThreshold = 0.1f;

    /** Unreal's {@code bDisableIfMissingRootMotion}: in Graph mode, do nothing at all rather than warp a clip that carries no root motion. */
    @Configurable(
            name = "es.stride_warping.disable_if_missing_root_motion",
            tips = "es.stride_warping.disable_if_missing_root_motion.tips")
    public boolean disableIfMissingRootMotion = true;

    /** Unreal's {@code bOrientStrideDirectionUsingFloorNormal}: lay the stride direction flat on the floor before scaling along it. */
    @Configurable(
            name = "es.stride_warping.orient_using_floor_normal",
            tips = "es.stride_warping.orient_using_floor_normal.tips")
    public boolean orientStrideDirectionUsingFloorNormal = true;

    /** Unreal's {@code bCompensateIKUsingFKThighRotation}: turn each thigh to follow its warped foot, so the leg keeps its shape. */
    @Configurable(
            name = "es.stride_warping.compensate_using_thigh",
            tips = "es.stride_warping.compensate_using_thigh.tips")
    public boolean compensateIkUsingFkThighRotation = true;

    /** Unreal's {@code bClampIKUsingFKLimits}: and do not let the warped foot reach further from the thigh than the animation's did. */
    @Configurable(
            name = "es.stride_warping.clamp_using_fk_limits",
            tips = "es.stride_warping.clamp_using_fk_limits.tips")
    public boolean clampIkUsingFkLimits = true;

    /** Unreal's {@code FloorNormalDirection}. */
    @Configurable(name = "es.stride_warping.floor_normal", tips = "es.stride_warping.floor_normal.tips")
    public WarpingVector floorNormalDirection = new WarpingVector(WarpingVectorMode.WorldSpace, 0f, 1f, 0f);

    /** Unreal's {@code GravityDirection}. */
    @Configurable(name = "es.stride_warping.gravity", tips = "es.stride_warping.gravity.tips")
    public WarpingVector gravityDirection = new WarpingVector(WarpingVectorMode.WorldSpace, 0f, -1f, 0f);

    /** Unreal's {@code StrideScaleModifier}: the clamp and the interpolation applied to whatever scale came out. */
    @Configurable(
            name = "es.stride_warping.stride_scale_modifier",
            tips = "es.stride_warping.stride_scale_modifier.tips")
    public InputScaleBiasClamp strideScaleModifier = new InputScaleBiasClamp();

    /** Unreal's {@code PelvisIKFootSolver}. */
    @Configurable(name = "es.stride_warping.pelvis_solver", tips = "es.stride_warping.pelvis_solver.tips")
    public PelvisPullDownSettings pelvisSolver = new PelvisPullDownSettings();
}
