package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;

/**
 * A node that answers inertialization requests — Unreal's {@code IInertializationRequester}, implemented by both
 * {@link InertializationNode} and {@link DeadBlendingNode}. Who reaches which node is worked out when the graph is built
 * ({@link BlendRequestRouting}), not found on a message stack while it updates.
 */
public interface InertializationRequester {

    /**
     * Queues a request on this node's state in {@code instance}; it is acted on when the node next evaluates. A
     * negative duration is ignored, as Unreal ignores it.
     */
    void requestInertialization(AnimGraphInstance instance, InertializationRequest request);
}
