package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

/**
 * Synthetic stateless node substituted by the compiler for unconnected pose inputs:
 * outputs the skeleton's bind pose (Unreal reference-pose semantics).
 */
public final class BindPoseNode extends AnimNode {

    public BindPoseNode() {
        super(-1);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        instance.binding().skeleton().copyBindPoseTo(out);
    }
}
