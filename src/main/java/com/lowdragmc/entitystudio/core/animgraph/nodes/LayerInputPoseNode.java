package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

/**
 * The entry of an animation layer body: the pose its caller passed in (design doc 06 §5.15).
 *
 * <p>{@link AnimNode#evaluate} has no incoming-pose parameter (the pose flow is pulled, not pushed), so the call arrives
 * on the instance instead: {@link LinkedAnimLayerNode} opens a {@link LinkedAnimLayerNode.Call} around the layer. This
 * node's update advances the caller's subtree for its input, in the caller's graph, and only the inputs an update
 * reached are evaluated: an input the layer does not reach costs nothing, as in Unreal.
 *
 * <p>Deliberately not modelled on Save/Use Cached Pose. A cache memoises one pose per index per frame, right for one
 * producer and many readers but wrong here: a layer called from two places has two different inputs, and a memo would
 * hand the second call site the first one's pose.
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
        LinkedAnimLayerNode.Call call = instance.layerCall();
        if (call != null) {
            call.updateInput(index, weight, dt);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        LinkedAnimLayerNode.Call call = instance.layerCall();
        if (call == null || !call.evaluateInput(index, out)) {
            // evaluated outside any layer call (a dormant layer root, or a cycle that was cut)
            instance.binding().skeleton().copyBindPoseTo(out);
        }
    }
}
