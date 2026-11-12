package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * What a Two Bone IK node is told besides its bones and its two pins — Unreal's
 * {@code FAnimNode_TwoBoneIK} ({@code AnimNode_TwoBoneIK.h}), under Unreal's names, with the
 * 5.8 stretch limits ({@code StartStretchRatio} / {@code MaxStretchScale}; the old
 * {@code StretchLimits} vector is deprecated there and absent here).
 *
 * <p>The bones are on the node body: the IK bone (Unreal's), and — ours — the optional lower bone
 * for a rig whose IK bone is a marker rather than a joint of the leg (doc 36 §4). The effector and
 * joint-target <i>bones</i> are here, because they are only read for the two bone spaces.
 */
public final class TwoBoneIKSettings {

    // ---- Effector ----

    /** Unreal's {@code EffectorLocationSpace}: the frame the effector pin is in. */
    @Configurable(name = "es.two_bone_ik.effector_location_space", tips = "es.two_bone_ik.effector_location_space.tips")
    public BoneControlSpace effectorLocationSpace = BoneControlSpace.ComponentSpace;

    /** Unreal's {@code EffectorTarget}: the bone the effector is relative to, for the two bone spaces. */
    @Configurable(name = "es.two_bone_ik.effector_target", tips = "es.two_bone_ik.effector_target.tips")
    public BoneName effectorTarget = BoneName.EMPTY;

    /** Unreal's {@code bTakeRotationFromEffectorSpace}: the end bone takes the effector's rotation (bone spaces only). */
    @Configurable(
            name = "es.two_bone_ik.take_rotation_from_effector_space",
            tips = "es.two_bone_ik.take_rotation_from_effector_space.tips")
    public boolean takeRotationFromEffectorSpace = false;

    /** Unreal's {@code bMaintainEffectorRelRot}: the end bone keeps its local rotation under the moved lower bone. */
    @Configurable(
            name = "es.two_bone_ik.maintain_effector_rel_rot",
            tips = "es.two_bone_ik.maintain_effector_rel_rot.tips")
    public boolean maintainEffectorRelRot = false;

    // ---- Joint Target ----

    /** Unreal's {@code JointTargetLocationSpace}. */
    @Configurable(
            name = "es.two_bone_ik.joint_target_location_space",
            tips = "es.two_bone_ik.joint_target_location_space.tips")
    public BoneControlSpace jointTargetLocationSpace = BoneControlSpace.ComponentSpace;

    /** Unreal's {@code JointTarget}: the bone the joint target is relative to, for the two bone spaces. */
    @Configurable(name = "es.two_bone_ik.joint_target", tips = "es.two_bone_ik.joint_target.tips")
    public BoneName jointTarget = BoneName.EMPTY;

    // ---- IK ----

    /** Unreal's {@code bAllowStretching}. */
    @Configurable(name = "es.two_bone_ik.allow_stretching", tips = "es.two_bone_ik.allow_stretching.tips")
    public boolean allowStretching = false;

    /** Unreal's {@code StartStretchRatio}: the reach, as a fraction of the limb, past which it stretches. */
    @Configurable(name = "es.two_bone_ik.start_stretch_ratio", tips = "es.two_bone_ik.start_stretch_ratio.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    public float startStretchRatio = 1f;

    /** Unreal's {@code MaxStretchScale}: how long the limb may become, as a factor. */
    @Configurable(name = "es.two_bone_ik.max_stretch_scale", tips = "es.two_bone_ik.max_stretch_scale.tips")
    @ConfigNumber(
            range = {1, 3},
            wheel = 0.05)
    public float maxStretchScale = 1.2f;

    /** Unreal's {@code bAllowTwist}: off, the twist about {@link #twistAxis} is taken from the animation instead. */
    @Configurable(name = "es.two_bone_ik.allow_twist", tips = "es.two_bone_ik.allow_twist.tips")
    public boolean allowTwist = true;

    /**
     * Unreal's {@code TwistAxis}: the bone's own axis the twist is measured about, in bone space.
     * ⚠️ Unreal's default is +X because its bones run along X; a glTF rig's run along +Y.
     */
    @Configurable(name = "es.two_bone_ik.twist_axis", tips = "es.two_bone_ik.twist_axis.tips")
    public Vector3f twistAxis = new Vector3f(0f, 1f, 0f);
}
