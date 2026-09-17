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
    BoneSpace;

    /**
     * Whether a value read in this space needs a bone to be read <b>relative to</b>.
     *
     * <p>Component and world space are the rig's and the level's own frames and need nothing; the
     * two bone spaces are meaningless without the bone. Every node with a bone-relative pin asks
     * this — twice, once in core to decide whether to evaluate and once in the editor to decide
     * whether to list the bone as a reference — so it lives with the enum rather than as six
     * copies of the same two-term disjunction.
     */
    public boolean needsBone() {
        return this == ParentBoneSpace || this == BoneSpace;
    }

    /** The same question asked of a persisted name, which is how the editor holds it. */
    public static boolean needsBone(String name) {
        for (BoneControlSpace space : values()) {
            if (space.name().equals(name)) {
                return space.needsBone();
            }
        }
        return false;
    }
}
