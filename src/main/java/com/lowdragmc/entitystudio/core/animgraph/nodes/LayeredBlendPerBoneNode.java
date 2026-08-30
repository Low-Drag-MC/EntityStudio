package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * Per-bone layered blend (Unreal Layered Blend Per Bone): each layer overrides the base pose
 * on the joints selected by its branch filter, scaled by the layer's weight pin. Branch
 * filters are resolved to per-joint weight tables at bind time.
 */
public final class LayeredBlendPerBoneNode extends AnimNode {
    private final AnimNode base;
    private final AnimNode[] layers;
    private final ValuePin[] weights;
    private final int[] maskIndices;

    public LayeredBlendPerBoneNode(AnimNode base, AnimNode[] layers, ValuePin[] weights, int[] maskIndices,
                                   int stateSlot) {
        super(stateSlot);
        if (layers.length != weights.length || layers.length != maskIndices.length) {
            throw new IllegalArgumentException("layers/weights/maskIndices must have equal length");
        }
        this.base = base;
        this.layers = layers;
        this.weights = weights;
        this.maskIndices = maskIndices;
    }

    static final class State {
        float[] layerWeights;
        float[] scaled; // per-joint scratch: mask × layer weight
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        s.layerWeights = new float[layers.length];
        s.scaled = new float[binding.skeleton().jointCount()];
        return s;
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        java.util.Arrays.fill(state(instance).layerWeights, 0f);
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(base);
        for (AnimNode layer : layers) {
            visitor.accept(layer);
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        base.update(instance, weight, dt);
        State s = state(instance);
        for (int i = 0; i < layers.length; i++) {
            float w = clamp01(weights[i].eval(instance));
            s.layerWeights[i] = w;
            if (relevant(weight * w)) {
                layers[i].update(instance, weight * w, dt);
            }
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        base.evaluate(instance, out);
        State s = state(instance);
        for (int i = 0; i < layers.length; i++) {
            float w = s.layerWeights[i];
            if (w < RELEVANCY_EPS) {
                continue;
            }
            float[] mask = instance.binding().profileWeights(maskIndices[i]);
            for (int j = 0; j < s.scaled.length; j++) {
                s.scaled[j] = mask[j] * w;
            }
            LocalPose tmp = instance.pool().borrow();
            layers[i].evaluate(instance, tmp);
            out.blendPerJoint(tmp, s.scaled);
            instance.pool().release(tmp);
        }
    }
}
