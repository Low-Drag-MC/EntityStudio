package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;
import java.util.Arrays;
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
 * <p>Both paths hand the layer the caller's inputs the same way ({@link Call}, read by {@link LayerInputPoseNode}), so a
 * Self implementation behaves identically once moved into its own blueprint; a preview that differed would be worse
 * than none.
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
        return new Link(inputs);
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
        AnimGraphInstance impl = link.impl;
        AnimGraphInstance target = impl == null ? instance : impl;
        Call call = link.call;
        link.busy = true;
        call.open(instance, true);
        Call previous = target.swapLayerCall(call);
        try {
            if (impl == null) {
                selfRoot.update(instance, weight, dt);
            } else if (!impl.updateLayerRoot(layerName, weight, dt) && impl.layerRoot(layerName) != null) {
                // another call site ran the shared root this frame, so this one's inputs were never reached through
                // it: advance them as that root would have, rather than leave them standing
                for (int i = 0; i < inputs.length; i++) {
                    call.updateInput(i, weight, dt);
                }
            }
        } finally {
            target.swapLayerCall(previous);
            call.close();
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
        Call call = link.call;
        link.busy = true;
        call.open(instance, false);
        PosePool pool = instance.pool();
        try {
            // what the update reached, before the root rather than when the root asks: a layer called again in its
            // own input, linked to the same implementation, would otherwise evaluate that one root inside itself, and
            // its state machines keep this evaluation's poses in their state
            for (int i = 0; i < inputs.length; i++) {
                if (call.reached[i]) {
                    LocalPose pose = pool.borrow();
                    call.poses[i] = pose;
                    inputs[i].evaluate(instance, pose);
                }
            }
            Call previous = target.swapLayerCall(call);
            try {
                root.evaluate(target, out);
            } finally {
                target.swapLayerCall(previous);
            }
        } finally {
            for (int i = inputs.length - 1; i >= 0; i--) {
                if (call.poses[i] != null) {
                    pool.release(call.poses[i]);
                    call.poses[i] = null;
                }
            }
            call.close();
            link.busy = false;
        }
    }

    @Nullable
    private Link state(AnimGraphInstance instance) {
        return stateSlot < 0 || !(instance.nodeState(stateSlot) instanceof Link link) ? null : link;
    }

    /** Per-instance link state, with the call allocated once alongside so a call site costs nothing per frame. */
    static final class Link {
        @Nullable
        AnimGraphInstance impl;

        boolean busy;
        final Call call;

        Link(AnimNode[] inputs) {
            this.call = new Call(inputs);
        }
    }

    /**
     * One call in progress, as the layer's {@link LayerInputPoseNode}s see it. An input is advanced when the layer's
     * update reaches it, with the weight it reaches it at, and evaluated only if it was — Unreal's
     * {@code FAnimNode_LinkedInputPose}, which updates and evaluates its {@code InputPose} through the caller's proxy.
     * A layer that ignores an input, or blends it out, neither advances nor evaluates what feeds it.
     */
    public static final class Call {
        private final AnimNode[] inputs;
        /** Inputs the last update reached: advanced once however many Input Pose nodes read them, and evaluated. */
        final boolean[] reached;
        /** Their poses for the evaluation in progress, borrowed from the caller's pool. */
        final LocalPose[] poses;

        @Nullable
        private AnimGraphInstance caller;
        /** The call the caller's own Input Pose nodes read, put back while its subtree runs (the Self path nests). */
        @Nullable
        private Call callerCall;

        Call(AnimNode[] inputs) {
            this.inputs = inputs;
            this.reached = new boolean[inputs.length];
            this.poses = new LocalPose[inputs.length];
        }

        void open(AnimGraphInstance caller, boolean update) {
            this.caller = caller;
            this.callerCall = caller.layerCall();
            if (update) {
                Arrays.fill(reached, false);
            }
        }

        void close() {
            caller = null;
            callerCall = null;
        }

        /** Advances the caller's subtree for input {@code index} with the weight the layer reached it at, once. */
        public void updateInput(int index, float weight, float dt) {
            AnimGraphInstance at = caller;
            if (at == null || index < 0 || index >= inputs.length || reached[index]) {
                return;
            }
            reached[index] = true;
            Call inner = at.swapLayerCall(callerCall);
            try {
                inputs[index].update(at, weight, dt);
            } finally {
                at.swapLayerCall(inner);
            }
        }

        /**
         * The input's pose: evaluated before the root when the update reached it, here otherwise (an evaluation with no
         * update before it, or a link changed in between).
         *
         * @return false, writing nothing, when there is no such input
         */
        public boolean evaluateInput(int index, LocalPose out) {
            AnimGraphInstance at = caller;
            if (at == null || index < 0 || index >= inputs.length) {
                return false;
            }
            if (poses[index] != null) {
                out.copyFrom(poses[index]);
                return true;
            }
            Call inner = at.swapLayerCall(callerCall);
            try {
                inputs[index].evaluate(at, out);
            } finally {
                at.swapLayerCall(inner);
            }
            return true;
        }
    }
}
