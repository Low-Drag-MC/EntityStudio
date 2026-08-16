package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;

import java.util.function.Consumer;

/**
 * Calls an animation layer — Unreal's {@code Linked Anim Layer} node (design doc 06 §5.15).
 *
 * <p>Two implementations, chosen per instance at runtime:
 * <ul>
 *   <li><b>Self</b> (the default): {@link #selfRoot} is this blueprint's own body for the layer,
 *       compiled inline at this call site. It has its own state slots, so calling one layer from
 *       two places gives two independent playbacks — a function, not a shared singleton.</li>
 *   <li><b>Linked</b>: another blueprint's instance, installed with
 *       {@link AnimGraphInstance#linkLayers}. Unreal's {@code Link Anim Class Layers}.</li>
 * </ul>
 *
 * <p><b>The swap is state, not structure.</b> Nothing in a running graph is mutable — the
 * compiled tree, the binding and the instance's slot arrays are all fixed at construction — so
 * "switch the weapon layer without restarting the walk cycle" can only work by having this node
 * consult per-instance state on every update. Which it does: linking writes one reference into
 * one slot, and the base graph's state machines, playheads and sync phases never learn about it.
 *
 * <p>Both paths publish the caller's input poses the same way (see {@link LayerInputPoseNode}),
 * so an author's Self implementation behaves identically once it moves into its own blueprint —
 * a preview that lied about that would be worse than no preview.
 */
public final class LinkedAnimLayerNode extends AnimNode {

    private final String layerName;
    private final String[] inputNames;
    private final AnimNode[] inputs;
    private final AnimNode selfRoot;

    public LinkedAnimLayerNode(String layerName, String[] inputNames, AnimNode[] inputs,
                               AnimNode selfRoot, int stateSlot) {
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
     * @return false when the implementation does not match this call site's signature (name and
     *         input pose names), in which case nothing changes — a mismatched link would produce
     *         a plausible-looking wrong pose rather than an error.
     */
    public boolean link(AnimGraphInstance instance, @org.jetbrains.annotations.Nullable AnimGraphInstance impl) {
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
    @org.jetbrains.annotations.Nullable
    public AnimGraphInstance linkedImplementation(AnimGraphInstance instance) {
        Link link = state(instance);
        return link == null ? null : link.impl;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        Link link = state(instance);
        if (link == null || link.busy) {
            return;   // a layer that (transitively) calls itself: cut here, see evaluate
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
        // busy = this node is already on the evaluation stack, i.e. the layers form a cycle. One
        // flag per node per instance is exact: any cycle has to pass through some node twice.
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

    @org.jetbrains.annotations.Nullable
    private Link state(AnimGraphInstance instance) {
        return stateSlot < 0 || !(instance.nodeState(stateSlot) instanceof Link link) ? null : link;
    }

    /**
     * Per-instance link state. {@code slots} is scratch for the borrowed input poses — allocated
     * once with the instance so a call site costs no allocation per frame.
     */
    static final class Link {
        @org.jetbrains.annotations.Nullable
        AnimGraphInstance impl;
        boolean busy;
        final LocalPose[] slots;

        Link(int inputs) {
            this.slots = new LocalPose[inputs];
        }
    }
}
