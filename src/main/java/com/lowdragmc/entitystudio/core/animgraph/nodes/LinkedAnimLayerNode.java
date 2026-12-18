package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PosePool;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Arrays;
import java.util.List;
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

    /** Where this call site's blend requests go; set once when the graph is built ({@link BlendRequestRouting}). */
    private InertializationRequester[] requestTargets = new InertializationRequester[0];

    void setRequestTargets(InertializationRequester[] targets) {
        this.requestTargets = targets.clone();
    }

    /** The nodes this call site's blend requests reach in its own graph; empty when they go to the caller. */
    public List<InertializationRequester> requestTargets() {
        return List.of(requestTargets);
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new Link(this, inputs);
    }

    /**
     * Records the blends a switch of implementation asks for, handed on at this call site's next update — Unreal's
     * {@code FAnimNode_LinkedAnimGraph::RequestBlend} ({@code AnimNode_LinkedAnimGraph.cpp:487–516}). A later switch
     * before that update replaces both, as there.
     *
     * @param out the old implementation's blend-out, or null when it set none
     * @param in  the new implementation's blend-in, or null when it set none
     */
    public void requestBlend(
            AnimGraphInstance instance, @Nullable InertializationRequest out, @Nullable InertializationRequest in) {
        Link link = state(instance);
        if (link != null) {
            link.pendingOut = out;
            link.pendingIn = in;
        }
    }

    /** Whether a switch's blend is still waiting for this call site to update. */
    public boolean hasPendingBlend(AnimGraphInstance instance) {
        Link link = state(instance);
        return link != null && (link.pendingOut != null || link.pendingIn != null);
    }

    /**
     * Hands the pending requests on — Unreal's consumption at the end of {@code Update_AnyThread}
     * ({@code AnimNode_LinkedAnimGraph.cpp:116–160}). With no node to answer them the switch stays a hard cut and the
     * author is told once per blueprint and layer, under Unreal's own condition: not when either side asked for 0.
     */
    private void deliverPending(AnimGraphInstance instance, Link link) {
        InertializationRequest out = link.pendingOut;
        InertializationRequest in = link.pendingIn;
        if (out == null && in == null) {
            return;
        }
        link.pendingOut = null;
        link.pendingIn = null;
        boolean reached = false;
        if (out != null) {
            reached = deliver(this, instance, out);
        }
        if (in != null) {
            reached |= deliver(this, instance, in);
        }
        if (!reached && (out == null || out.duration() != 0f) && (in == null || in.duration() != 0f)) {
            Object who = instance.linkKey();
            WarnOnce.warn(
                    unansweredKey(who, layerName),
                    "animation blueprint '{}': layer '{}' asks for a blend when its implementation changes, but no"
                            + " Inertialization or Dead Blending node is downstream of the call site, so it cuts. Add"
                            + " one after it, before the Output Pose",
                    who == null ? "?" : who,
                    layerName);
        }
    }

    /** The {@link WarnOnce} key of "nothing answered this layer's blend", per blueprint and layer. */
    public static String unansweredKey(@Nullable Object blueprint, String layerName) {
        return "layer-blend-unanswered:" + blueprint + ":" + layerName;
    }

    /**
     * To this call site's own nodes, or, with none, to whichever call site is running the graph this one is in: a call
     * site inside a layer body has nothing below it in its own graph, and the caller's node is the one that sees the
     * pose.
     */
    private static boolean deliver(
            LinkedAnimLayerNode site, AnimGraphInstance instance, InertializationRequest request) {
        Call outer = instance.layerCall();
        while (true) {
            if (site.requestTargets.length > 0) {
                for (InertializationRequester target : site.requestTargets) {
                    target.requestInertialization(instance, request);
                }
                return true;
            }
            if (outer == null || outer.caller == null) {
                return false;
            }
            // up one call: the calls nest as a stack (callerCall), so this ends at the outermost one
            site = outer.owner;
            instance = outer.caller;
            outer = outer.callerCall;
        }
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
        // after the body, as Unreal does; the call is closed, so a forward reads this graph's own caller
        deliverPending(instance, link);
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
        /** A switch's blends, waiting for this call site's next update — see {@link #requestBlend}. */
        @Nullable
        InertializationRequest pendingOut;

        @Nullable
        InertializationRequest pendingIn;

        Link(LinkedAnimLayerNode owner, AnimNode[] inputs) {
            this.call = new Call(owner, inputs);
        }
    }

    /**
     * One call in progress, as the layer's {@link LayerInputPoseNode}s see it. An input is advanced when the layer's
     * update reaches it, with the weight it reaches it at, and evaluated only if it was — Unreal's
     * {@code FAnimNode_LinkedInputPose}, which updates and evaluates its {@code InputPose} through the caller's proxy.
     * A layer that ignores an input, or blends it out, neither advances nor evaluates what feeds it.
     */
    public static final class Call {
        /** The call site making this call: where a blend request from inside the body goes on to. */
        private final LinkedAnimLayerNode owner;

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

        Call(LinkedAnimLayerNode owner, AnimNode[] inputs) {
            this.owner = owner;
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
