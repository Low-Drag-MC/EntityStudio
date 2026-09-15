package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * The frame a bone controller reads or writes a transform in — Unreal's {@code EBoneControlSpace}
 * ({@code Animation/AnimTypes.h}), under Unreal's names minus the {@code BCS_} prefix.
 *
 * <p>The conversions between them are {@link BoneSpaces}; every node that takes a space goes
 * through those two methods rather than carrying its own copy of the four cases.
 */
public enum BoneControlSpace {
    /** The level's frame: component space through the rig's world matrix. */
    WorldSpace,
    /** The rig's own frame — what {@link com.lowdragmc.entitystudio.core.skeleton.ModelPose} holds. */
    ComponentSpace,
    /** Relative to the bone's parent: the bone's own local transform. */
    ParentBoneSpace,
    /** Relative to the bone itself: identity for the bone, an offset for anything set in it. */
    BoneSpace
}
