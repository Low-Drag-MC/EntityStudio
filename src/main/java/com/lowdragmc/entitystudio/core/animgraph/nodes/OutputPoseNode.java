package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * The fixed root of every ANIMGRAPH graph (also the pose exit of a state's graph — one fixed
 * node plays both roles, design doc 06 §5.1). Pass-through; an unconnected result outputs
 * the bind pose.
 */
public final class OutputPoseNode extends AnimNode {
    private final AnimNode input; // nullable

    public OutputPoseNode(AnimNode input, int stateSlot) {
        super(stateSlot);
        this.input = input;
    }

    public AnimNode input() {
        return input;
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        if (input != null) {
            visitor.accept(input);
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        if (input != null) {
            input.update(instance, weight, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        if (input == null) {
            instance.binding().skeleton().copyBindPoseTo(out);
        } else {
            input.evaluate(instance, out);
        }
    }
}
