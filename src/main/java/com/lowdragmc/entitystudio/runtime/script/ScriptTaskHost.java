package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;

/**
 * <b>A run that can hold tasks</b> — Unreal's {@code IGameplayTaskOwnerInterface}: what a latent node hands the task it
 * started, so the run gives it back when it ends. An ability's activation is one.
 *
 * <p>The run holds tasks, not nodes: a node reached again starts another task beside the one still waiting, as each
 * execution of Unreal's async node calls its factory anew ({@code K2Node_BaseAsyncTask.cpp}) — the first ends when it
 * ends itself or the run does.
 */
public interface ScriptTaskHost {

    /**
     * Holds {@code task} and activates it — Unreal's {@code ReadyForActivation}.
     *
     * @return false when the host no longer runs anything — the task was cancelled instead
     */
    boolean beginTask(ScriptTask task);

    /** A task ending itself — Unreal's {@code EndTask}: let go of and cancelled, if it is still held. */
    void endTask(ScriptTask task);

    /** Whether {@code task} is still held — started and not yet ended. */
    boolean hasTask(ScriptTask task);

    /**
     * Whether {@code task} is being let go of right now — its {@link ScriptTask#cancel} running, as Unreal's
     * {@code OnDestroy}: what it says then is still its own and still heard (Start Ability State says how its state
     * ended), where what reaches it after is not. None by default.
     */
    default boolean isLettingGo(ScriptTask task) {
        return false;
    }

    /**
     * Runs the chain from {@code node} for a delegate its task broadcast, <b>before returning</b> — Unreal's VM runs
     * the event bound to a task's delegate inside the broadcast, so the chain is done by the time the task goes on:
     * one the task fires from inside its activation runs before {@code Then}, and a guard the task holds around its
     * broadcast (a wait that must not hear what its own chain applies) holds around the chain as well.
     *
     * <p>Refused, as Unreal's {@code ShouldBroadcastAbilityTaskDelegates}, once the host no longer runs anything.
     *
     * @param extra what the node reads the delegate's pin and payload from
     */
    void fireTask(NodeModel node, Object extra);
}
