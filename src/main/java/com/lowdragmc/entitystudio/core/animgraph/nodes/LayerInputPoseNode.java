package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

/**
 * The entry of an animation layer body: the pose its caller passed in (design doc 06 §5.15).
 *
 * <p>{@link AnimNode#evaluate} has no incoming-pose parameter — the pose flow is pulled, not
 * pushed — so a layer's input cannot arrive as an argument. It arrives on the instance instead:
 * {@link LinkedAnimLayerNode} evaluates the caller's subtrees into pool poses and publishes them
 * for the duration of the layer's evaluation.
 *
 * <p><b>Deliberately not modelled on Save/Use Cached Pose.</b> A cache memoises one pose per
 * index per frame, which is right for "one producer, many readers" and wrong here: a layer called
 * from two places has two different inputs, and a memo would hand the second call site the first
 * one's pose. The publication is a stack instead, pushed and popped around each call.
 *
 * <p>The time side needs nothing: the caller updates its input subtrees itself, with the same
 * weight it hands the layer, so this node has no work to do in {@code update} and no state.
 */
public final class LayerInputPoseNode extends AnimNode {

    private final int index;

    public LayerInputPoseNode(int index) {
        super(-1);
        this.index = index;
    }

    public int index() {
        return index;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        // the caller already advanced the subtree feeding this input
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        LocalPose input = instance.layerInput(index);
        if (input == null) {
            // evaluated outside any layer call (a dormant layer root, or a cycle that was cut)
            instance.binding().skeleton().copyBindPoseTo(out);
        } else {
            out.copyFrom(input);
        }
    }
}
