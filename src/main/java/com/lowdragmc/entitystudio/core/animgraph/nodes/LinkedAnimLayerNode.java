package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * Calls an animation layer — Unreal's {@code Linked Anim Layer} node (design doc 06 §5.15). Two implementations,
 * chosen per instance at runtime:
 *
 * <ul>
 *   <li>Self (the default): {@link #selfRoot}, this blueprint's own body for the layer, compiled inline at this call
 *       site with its own state slots, so calling one layer from two places gives two independent playbacks.
 *   <li>Linked: another blueprint's instance, installed with {@link AnimGraphInstance#linkLayers} — Unreal's
 *       {@code Link Anim Class Layers}.
 * </ul>
 *
 * <p>The swap is state, not structure: the compiled tree, the binding and the slot arrays are fixed at construction,
 * so linking writes one reference into this node's slot and the node consults it every update. The base graph's state
 * machines, playheads and sync phases never learn about it, which is how a weapon layer switches without restarting
 * the walk cycle.
 *
 * <p>Both paths publish the caller's input poses the same way ({@link LayerInputPoseNode}), so a Self implementation
 * behaves identically once moved into its own blueprint; a preview that differed would be worse than none.
 */
public final class LinkedAnimLayerNode extends AnimNode {

    private final String layerName;
    private final String[] inputNames;
    private final AnimNode[] inputs;
    private final AnimNode selfRoot;

    public LinkedAnimLayerNode(
            String layerName, String[] inputNames, AnimNode[] inputs, AnimNode selfRoot, int stateSlot) {
        super(stateSlot);
        this.layerName = layerName;
        this.inputNames = inputNames.clone();
        this.inputs = inputs.clone();
        this.selfRoot = selfRoot;
    }

    public String layerName() {
        return layerName;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new Link(inputs.length);
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        for (AnimNode input : inputs) {
            visitor.accept(input);
        }
        if (selfRoot != null) {
            visitor.accept(selfRoot);
        }
    }

    /**
     * Points this call site at another blueprint's instance, or back at Self with {@code null}.
     *
     * @return false, changing nothing, when the implementation does not match this call site's name and input pose
     * names: a mismatched link would produce a plausible-looking wrong pose rather than an error
     */
    public boolean link(AnimGraphInstance instance, @Nullable AnimGraphInstance impl) {
        Link link = state(instance);
        if (link == null) {
            return false;
        }
        if (impl == null) {
            link.impl = null;
            return true;
        }
        if (!impl.implementsLayer(layerName, inputNames)) {
            return false;
        }
        link.impl = impl;
        return true;
    }

    /** The instance currently implementing this call site, or {@code null} for Self. */
    @Nullable
    public AnimGraphInstance linkedImplementation(AnimGraphInstance instance) {
        Link link = state(instance);
        return link == null ? null : link.impl;
    }

    /**
     * Starts the linked body over with the call site — a state coming back into a list that resets what comes in, a
     * state machine entering the state — as the Self body is: that one is reached through {@link #visitChildren}, the
     * linked one only from here. Without it a weapon's landing or jump played once and then sat on its last frame.
     *
     * @implNote Unreal's {@code FAnimNode_LinkedAnimGraph::Initialize_AnyThread}, which initialises the linked root.
     */
    @Override
    protected void reset(AnimGraphInstance instance) {
        Link link = state(instance);
        AnimGraphInstance impl = link == null ? null : link.impl;
        AnimNode root = impl == null || link.busy ? null : impl.layerRoot(layerName);
        if (root == null) {
            return;
        }
        link.busy = true;
        try {
            root.initializeSubtree(impl);
        } finally {
            link.busy = false;
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        Link link = state(instance);
        if (link == null || link.busy) {
            return; // a layer that (transitively) calls itself: cut here, see evaluate
        }
        for (AnimNode input : inputs) {
            input.update(instance, weight, dt);
        }
        AnimGraphInstance impl = link.impl;
        link.busy = true;
        try {
            if (impl == null) {
                selfRoot.update(instance, weight, dt);
            } else {
                impl.updateLayerRoot(layerName, weight, dt);
            }
        } finally {
            link.busy = false;
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        Link link = state(instance);
        AnimGraphInstance impl = link == null ? null : link.impl;
        AnimGraphInstance target = impl == null ? instance : impl;
        AnimNode root = impl == null ? selfRoot : impl.layerRoot(layerName);
        // busy = this node is already on the evaluation stack, i.e. the layers form a cycle. One flag per node per
        // instance is exact: any cycle has to pass through some node twice.
        if (link == null || link.busy || root == null) {
            instance.binding().skeleton().copyBindPoseTo(out);
            return;
        }
        link.busy = true;
        PosePool pool = instance.pool();
        LocalPose[] slots = link.slots;
        int borrowed = 0;
        try {
            for (int i = 0; i < inputs.length; i++) {
                LocalPose pose = pool.borrow();
                slots[i] = pose;
                borrowed++;
                inputs[i].evaluate(instance, pose);
            }
            int previous = target.beginLayerInputs(inputs.length);
            try {
                for (int i = 0; i < inputs.length; i++) {
                    target.setLayerInput(i, slots[i]);
                }
                root.evaluate(target, out);
            } finally {
                target.endLayerInputs(previous);
            }
        } finally {
            for (int i = borrowed - 1; i >= 0; i--) {
                pool.release(slots[i]);
                slots[i] = null;
            }
            link.busy = false;
        }
    }

    @Nullable
    private Link state(AnimGraphInstance instance) {
        return stateSlot < 0 || !(instance.nodeState(stateSlot) instanceof Link link) ? null : link;
    }

    /**
     * Per-instance link state. {@code slots} is scratch for the borrowed input poses, allocated once with the instance
     * so a call site costs no allocation per frame.
     */
    static final class Link {
        @Nullable
        AnimGraphInstance impl;

        boolean busy;
        final LocalPose[] slots;

        Link(int inputs) {
            this.slots = new LocalPose[inputs];
        }
    }
}
