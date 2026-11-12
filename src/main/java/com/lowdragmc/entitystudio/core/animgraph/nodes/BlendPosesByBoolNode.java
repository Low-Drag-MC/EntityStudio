package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.BlendListSettings;

/**
 * Unreal's Blend Poses by Bool ({@code FAnimNode_BlendListByBool}): a blend list of two, the true pose first —
 * Unreal's own "intentionally flipped" order ({@code AnimNode_BlendListByBool.cpp:12-13}), which is also the order of
 * its blend times, True Blend Time then False Blend Time.
 *
 * <p>The one thing of its own is <b>a second blend profile for false</b> ({@code bUseSeperateBlendProfileForFalse},
 * {@code AnimNode_BlendListByBool.cpp:31-39}): the fade into false can be per bone differently from the fade into
 * true. Everything else is {@link BlendListNode}'s.
 */
public final class BlendPosesByBoolNode extends BlendListNode {
    private final ValuePin active;

    /**
     * @param trueBlendTime       how long fading into the true pose takes
     * @param falseBlendTime      how long fading into the false pose takes
     * @param profileIndex        the binding's blend profile slot the fade into true uses, or −1
     * @param falseProfileIndex   the one the fade into false uses: {@code profileIndex} again unless the node asks for
     *                            a separate profile for false
     */
    public BlendPosesByBoolNode(
            AnimNode truePose,
            AnimNode falsePose,
            ValuePin active,
            ValuePin trueBlendTime,
            ValuePin falseBlendTime,
            BlendListSettings settings,
            int profileIndex,
            int falseProfileIndex,
            int stateSlot) {
        super(
                new AnimNode[] {truePose, falsePose},
                new ValuePin[] {trueBlendTime, falseBlendTime},
                settings,
                new int[] {profileIndex, falseProfileIndex},
                stateSlot);
        this.active = active;
    }

    @Override
    protected int activeChildIndex(AnimGraphInstance instance) {
        return active.eval(instance) > 0.5f ? 0 : 1;
    }
}
