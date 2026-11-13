package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * The frame a bone controller reads or writes a transform in — Unreal's {@code EBoneControlSpace},
 * under Unreal's names minus the {@code BCS_} prefix.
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
     * Whether a value read in this space needs a bone to be read relative to: the two bone spaces
     * are meaningless without one. Asked by every node with a bone-relative pin, in core (whether to
     * evaluate) and in the editor (whether to list the bone as a reference), so it lives here once.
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
