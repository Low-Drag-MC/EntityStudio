package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * One leg of a Foot Placement node — Unreal's {@code FFootPlacemenLegDefinition}
 * ({@code AnimNode_FootPlacement.h:415-451}) plus the one field of ours every leg row carries.
 *
 * <p>Two feet per leg: the <b>FK foot</b> is read — where the animation put the foot, and the leg
 * above it is measured from there — and the <b>IK foot</b> is written, which is what a Leg IK
 * downstream bends the leg onto. The ball is a third bone the plant pivots about and the heel lift
 * is measured with; ⚠️ Unreal refuses to run without one, this node runs without: a rig with no
 * ball bone (hf_man) plants about the ankle and never lifts a heel, which is what its feet can do.
 *
 * <p>⚠️ The FK foot may be a <b>marker</b> rather than a joint (hf_man's {@code Leg_ik_L}): name
 * the shin as {@link #lowerBone} and the foot is the shin's tail, as Leg IK reads it
 * ({@link LimbChain}). The IK foot on such a rig is that same marker — read for the FK, written for
 * the IK, and the Leg IK after this node reads what was written.
 *
 * <p>One row of the node's legs list, persisted through {@link SettingsRowCodec}.
 */
public final class FootPlacementLegDefinition {

    /** Unreal's {@code FKFootBone}: the foot as the animation has it — the ankle joint, or the marker at the shin's tail. */
    @Configurable(name = "es.foot_placement.fk_foot_bone", tips = "es.foot_placement.fk_foot_bone.tips")
    public BoneName fkFootBone = BoneName.EMPTY;

    /** Unreal's {@code IKFootBone}: the bone this node writes, and the goal a Leg IK reads. */
    @Configurable(name = "es.foot_placement.ik_foot_bone", tips = "es.foot_placement.ik_foot_bone.tips")
    public BoneName ikFootBone = BoneName.EMPTY;

    /** Unreal's {@code BallBone}: the ball of the foot, a child of the FK foot. Optional here. */
    @Configurable(name = "es.foot_placement.ball_bone", tips = "es.foot_placement.ball_bone.tips")
    public BoneName ballBone = BoneName.EMPTY;

    /** Ours: the bone the FK foot is the tail of, when the FK foot is a marker rather than a joint. */
    @Configurable(name = "es.foot_placement.lower_bone", tips = "es.foot_placement.lower_bone.tips")
    public BoneName lowerBone = BoneName.EMPTY;

    /** Unreal's {@code NumBonesInLimb}: bones above the foot that make the leg — 2 for a knee and a hip. */
    @Configurable(name = "es.foot_placement.num_bones_in_limb", tips = "es.foot_placement.num_bones_in_limb.tips")
    @ConfigNumber(
            range = {1, 8},
            wheel = 1)
    public int numBonesInLimb = 2;

    /** Unreal's {@code SpeedCurveName}: the foot's speed, from the animation, in Manual speed mode. */
    @Configurable(name = "es.foot_placement.speed_curve_name", tips = "es.foot_placement.speed_curve_name.tips")
    public String speedCurveName = "";

    /** Unreal's {@code DisableLockCurveName}: a curve that, at 1, keeps this foot from locking. */
    @Configurable(
            name = "es.foot_placement.disable_lock_curve_name",
            tips = "es.foot_placement.disable_lock_curve_name.tips")
    public String disableLockCurveName = "";

    /** Unreal's {@code DisableLegCurveName}: a curve that, at 1, leaves this leg as the animation has it. */
    @Configurable(
            name = "es.foot_placement.disable_leg_curve_name",
            tips = "es.foot_placement.disable_leg_curve_name.tips")
    public String disableLegCurveName = "";

    public static FootPlacementLegDefinition parse(String text) {
        return SettingsRowCodec.parse(text, new FootPlacementLegDefinition());
    }

    public static String write(FootPlacementLegDefinition leg) {
        return SettingsRowCodec.write(leg);
    }

    public FootPlacementLegDefinition copy() {
        return parse(write(this));
    }
}
