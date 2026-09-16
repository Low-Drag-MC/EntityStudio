package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * One foot of a Stride Warping node — Unreal's {@code FStrideWarpingFootDefinition}
 * ({@code AnimNode_StrideWarping.h:17-33}).
 *
 * <p>Three bones, and each is read for a different reason: the <b>FK foot</b> says where the
 * animation put this foot and how long the leg was, the <b>IK foot</b> is the bone the node moves
 * (and a Leg IK downstream bends the leg onto), and the <b>thigh</b> is where the leg hangs from —
 * the stride is scaled about a point under it, not about the body's centre, so each leg scales
 * about its own hip.
 *
 * <p>⚠️ On a rig whose leg ends at the shin with a marker beside it (hf_man), name that marker as
 * both the FK and the IK foot, exactly as a Foot Placement leg does.
 *
 * <p>One row of the node's feet list, persisted through {@link SettingsRowCodec}.
 */
public final class StrideWarpingFootDefinition {

    /** Unreal's {@code IKFootBone}: the bone this node writes. */
    @Configurable(name = "es.stride_warping.ik_foot_bone", tips = "es.stride_warping.ik_foot_bone.tips")
    public BoneName ikFootBone = BoneName.EMPTY;

    /** Unreal's {@code FKFootBone}: the foot as the animation has it, and the leg length to keep. */
    @Configurable(name = "es.stride_warping.fk_foot_bone", tips = "es.stride_warping.fk_foot_bone.tips")
    public BoneName fkFootBone = BoneName.EMPTY;

    /** Unreal's {@code ThighBone}: the top of this leg, where the scaling of its stride is centred. */
    @Configurable(name = "es.stride_warping.thigh_bone", tips = "es.stride_warping.thigh_bone.tips")
    public BoneName thighBone = BoneName.EMPTY;

    public static StrideWarpingFootDefinition parse(String text) {
        return SettingsRowCodec.parse(text, new StrideWarpingFootDefinition());
    }

    public static String write(StrideWarpingFootDefinition foot) {
        return SettingsRowCodec.write(foot);
    }

    public StrideWarpingFootDefinition copy() {
        return parse(write(this));
    }
}
