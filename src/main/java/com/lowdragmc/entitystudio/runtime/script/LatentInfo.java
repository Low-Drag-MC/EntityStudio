package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which node a latent function was called from, on which run</b> — Unreal's {@code FLatentActionInfo}, handed to a
 * {@code @ScriptCallable} that takes one, which is what makes it latent: its node has one way on, {@code Completed},
 * taken when the action the function started finishes. Its pin is never drawn; the call fills it in.
 *
 * <p>The function decides what a second call while one is pending means, as Unreal's do with
 * {@code FindExistingAction} ({@code KismetSystemLibrary.cpp:2626-2680}): {@code Delay} lets the one it has run on,
 * {@code Retriggerable Delay} starts it over. One action per node and run.
 *
 * @param node the node to continue
 * @param host what keeps the action and the clock — the script component's, or the ability's run
 */
public record LatentInfo(NodeModel node, LatentHost host) {

    /** The action this node is waiting on, when it is one of {@code type}; null when it waits on none. */
    @Nullable
    public <A extends LatentAction> A existing(Class<A> type) {
        LatentAction pending = host.latentAction(node.getUid());
        return type.isInstance(pending) ? type.cast(pending) : null;
    }

    /**
     * Makes {@code action} what this node waits on — Unreal's {@code AddNewAction}; one it waited on before is let go.
     * ⚠️ So may this one be, at once ({@link LatentAction#cancel}): a host past its sweep — an ability that has ended, a
     * graph being retired — keeps nothing more. Arm what it waits on first, so the cancel finds it.
     */
    public void start(LatentAction action) {
        LatentAction pending = host.latentAction(node.getUid());
        if (pending != null && pending != action) {
            pending.cancel();
        }
        host.putLatentAction(node.getUid(), action);
    }

    /**
     * {@code action} is done: the node goes on from {@code Completed} — unless something has taken its place. It stays
     * the node's until the node has gone on, as Unreal's stays in its manager until the manager runs the response: a run
     * under way queues the resume, and the node reached again before it finds the wait still there rather than starting
     * another — which would come back a second time.
     */
    public void finish(LatentAction action) {
        if (host.latentAction(node.getUid()) == action) {
            host.resume(node, new Resume(node, host, action));
        }
    }

    /** The tree's clock — null while the host is on no tree. */
    @Nullable
    public ESTimers timers() {
        return host.timers();
    }

    /** What a timer an action sets is set under: what goes away with the host. */
    public Object timerOwner() {
        return host.timerOwner();
    }

    /** The run's extra when a finished action comes back into its node. Taken once ({@link NodeResume}). */
    public static final class Resume extends NodeResume {
        private final LatentHost host;
        private final LatentAction action;

        Resume(NodeModel node, LatentHost host, LatentAction action) {
            super(node);
            this.host = host;
            this.action = action;
        }

        /**
         * Whether the node goes on: its action is let go — but only if it is still the one that finished, not one that
         * took its place, or was let go with the graph, while this was queued.
         */
        public boolean completes() {
            if (host.latentAction(node().getUid()) != action) {
                return false;
            }
            host.putLatentAction(node().getUid(), null);
            return true;
        }
    }
}
