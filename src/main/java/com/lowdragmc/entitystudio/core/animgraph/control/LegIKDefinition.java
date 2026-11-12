package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * One leg of a Leg IK node — Unreal's {@code FAnimLegIKDefinition}
 * ({@code AnimNode_LegIK.h:102-153}), under Unreal's names, plus one of ours.
 *
 * <p>The goal is a <b>bone in the pose</b> ({@link #ikFootBone}): the node reads where that bone is
 * and bends the leg to put the foot there. Nothing here traces the ground — whatever put the IK
 * bone where it is (the animation, a Modify Bone, a Foot Placement upstream) did that, which is the
 * split doc 36 §3.1 describes.
 *
 * <p>The chain is the FK foot and {@link #numBonesInLimb} of its parents. ⚠️ A rig whose leg ends
 * at the knee joint — hf_man's {@code Thigh_L → Leg_L}, whose "foot" is a marker bone
 * ({@code Leg_ik_L}) sitting where the shin's tail is — names the marker as {@link #fkFootBone}
 * <b>and</b> the shin as {@link #lowerBone}; the foot is then the shin's tail, where the marker sat
 * in the bind pose, and the chain is the shin and its parents. See {@link LimbChain}.
 *
 * <p>One row of the node's legs list, persisted through {@link SettingsRowCodec}.
 */
public final class LegIKDefinition {

    /** Unreal's {@code IKFootBone}: the goal — the bone the foot is put on. */
    @Configurable(name = "es.leg_ik.ik_foot_bone", tips = "es.leg_ik.ik_foot_bone.tips")
    public BoneName ikFootBone = BoneName.EMPTY;

    /** Unreal's {@code FKFootBone}: the foot of the leg that is bent, or the marker at its tail. */
    @Configurable(name = "es.leg_ik.fk_foot_bone", tips = "es.leg_ik.fk_foot_bone.tips")
    public BoneName fkFootBone = BoneName.EMPTY;

    /** Ours: the bone the FK foot is the tail of, when the FK foot is a marker rather than a joint of the leg. */
    @Configurable(name = "es.leg_ik.lower_bone", tips = "es.leg_ik.lower_bone.tips")
    public BoneName lowerBone = BoneName.EMPTY;

    /** Unreal's {@code NumBonesInLimb}: bones above the foot — 2 for a hip and a knee. */
    @Configurable(name = "es.leg_ik.num_bones_in_limb", tips = "es.leg_ik.num_bones_in_limb.tips")
    @ConfigNumber(
            range = {1, 8},
            wheel = 1)
    public int numBonesInLimb = 2;

    /** Unreal's {@code MinRotationAngle}: degrees the knee may never close past, with the limit on. */
    @Configurable(name = "es.leg_ik.min_rotation_angle", tips = "es.leg_ik.min_rotation_angle.tips")
    @ConfigNumber(
            range = {0, 90},
            wheel = 1)
    public float minRotationAngle = 15f;

    /** Unreal's {@code FootBoneForwardAxis}: which of the foot's axes points forward, for the knee twist. */
    @Configurable(name = "es.leg_ik.foot_bone_forward_axis", tips = "es.leg_ik.foot_bone_forward_axis.tips")
    public BoneAxis footBoneForwardAxis = BoneAxis.Y;

    /** Unreal's {@code HingeRotationAxis}: the hip's axis the knee hinges about — the plane normal of hip, knee and foot. */
    @Configurable(name = "es.leg_ik.hinge_rotation_axis", tips = "es.leg_ik.hinge_rotation_axis.tips")
    public BoneAxis hingeRotationAxis = BoneAxis.None;

    /** Unreal's {@code bEnableRotationLimit}. */
    @Configurable(name = "es.leg_ik.enable_rotation_limit", tips = "es.leg_ik.enable_rotation_limit.tips")
    public boolean enableRotationLimit = false;

    /** Unreal's {@code bEnableKneeTwistCorrection}. */
    @Configurable(name = "es.leg_ik.enable_knee_twist_correction", tips = "es.leg_ik.enable_knee_twist_correction.tips")
    public boolean enableKneeTwistCorrection = true;

    /** Unreal's {@code TwistOffsetCurveName}: a curve, in degrees, that turns the knee out without moving hip or foot. */
    @Configurable(name = "es.leg_ik.twist_offset_curve_name", tips = "es.leg_ik.twist_offset_curve_name.tips")
    public String twistOffsetCurveName = "";

    public static LegIKDefinition parse(String text) {
        return SettingsRowCodec.parse(text, new LegIKDefinition());
    }

    public static String write(LegIKDefinition leg) {
        return SettingsRowCodec.write(leg);
    }

    public LegIKDefinition copy() {
        return parse(write(this));
    }
}
