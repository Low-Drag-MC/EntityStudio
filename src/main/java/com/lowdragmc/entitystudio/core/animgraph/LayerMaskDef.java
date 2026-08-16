package com.lowdragmc.entitystudio.core.animgraph;

/**
 * A compiled branch filter of a Layered Blend Per Bone layer (Unreal semantics: bone name +
 * blend depth). Skeleton-agnostic — {@link AnimGraphBinding} resolves it to a per-joint
 * weight table. Entries apply in order; later entries override earlier ones on overlap.
 * v1a depths: {@code 0} = bone and its whole subtree included (weight 1), {@code -1} = bone
 * and subtree excluded; graded {@code depth > 0} is v1b.
 */
public record LayerMaskDef(String[] bones, int[] depths) {

    public LayerMaskDef {
        if (bones.length != depths.length) {
            throw new IllegalArgumentException("bones and depths must have equal length");
        }
        bones = bones.clone();
        depths = depths.clone();
    }
}
