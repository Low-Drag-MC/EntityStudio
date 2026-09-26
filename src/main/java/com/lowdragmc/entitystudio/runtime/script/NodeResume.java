package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;

/**
 * <b>A run's extra that brings the graph back to one node</b> — a wait that ended, a task that answered, a
 * montage calling back, a bound event firing: the host runs the node again with this as the extra, and the node
 * sees it is being resumed rather than asked to start (see {@link LatentHost}).
 *
 * <p>⚠️ <b>Taken once.</b> The run goes on from the node, and a wire that leads back into the same node — Unreal's
 * {@code Delay} loop, a montage played again when it completes, a binding made again from what a firing found —
 * reaches it with this still in the context. Taken a second time it fires the same pin again, at once, for ever.
 */
public abstract class NodeResume {

    private final NodeModel node;
    private boolean taken;

    protected NodeResume(NodeModel node) {
        this.node = node;
    }

    public NodeModel node() {
        return node;
    }

    /** Whether this is {@code node}'s resume to take — true once, for that node only. */
    public boolean take(NodeModel node) {
        if (taken || this.node != node) {
            return false;
        }
        taken = true;
        return true;
    }
}
