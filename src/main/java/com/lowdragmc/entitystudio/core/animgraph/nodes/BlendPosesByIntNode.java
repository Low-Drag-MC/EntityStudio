package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.BlendListSettings;

/**
 * Unreal's Blend Poses by Int ({@code FAnimNode_BlendListByInt}): a blend list picked by an index, clamped into range
 * ({@code AnimNode_BlendListByInt.cpp:12-14}). Everything else is {@link BlendListNode}'s.
 */
public final class BlendPosesByIntNode extends BlendListNode {
    private final ValuePin index;

    /**
     * @param blendTimes   one per pose: how long fading into it takes
     * @param profileIndex the binding's blend profile slot, or −1
     */
    public BlendPosesByIntNode(
            AnimNode[] poses,
            ValuePin index,
            ValuePin[] blendTimes,
            BlendListSettings settings,
            int profileIndex,
            int stateSlot) {
        super(poses, blendTimes, settings, sameProfile(poses.length, profileIndex), stateSlot);
        this.index = index;
    }

    @Override
    protected int activeChildIndex(AnimGraphInstance instance) {
        int picked = (int) index.eval(instance);
        return Math.max(0, Math.min(poses.length - 1, picked));
    }
}
