package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * What Modify Bone does to one channel — Unreal's {@code EBoneModificationMode}
 * ({@code AnimNode_ModifyBone.h:14-25}), minus the {@code BMM_} prefix.
 */
public enum BoneModificationMode {
    /** Leave the channel as the animation has it. Unreal's default for all three. */
    Ignore,
    /** Set the channel to the pin's value. */
    Replace,
    /** Add the pin's value: translation is added, rotation is left-multiplied, scale is multiplied. */
    Additive
}
