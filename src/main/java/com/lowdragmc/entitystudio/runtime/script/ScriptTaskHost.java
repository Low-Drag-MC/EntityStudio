package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;

import java.util.UUID;

/**
 * <b>A run that can hold tasks</b> — Unreal's {@code IGameplayTaskOwnerInterface}: what a latent node registers the
 * task it started with, under the node, so the run gives it back when it ends. An ability's activation is one.
 */
public interface ScriptTaskHost {

    /**
     * Starts {@code task} under {@code node} and activates it; a task the node started before and is still waiting on
     * is cancelled first.
     *
     * @return false when the host no longer runs anything — the task was cancelled instead
     */
    boolean beginTask(UUID node, ScriptTask task);

    /** Ends the task {@code node} started, if it is still running. */
    void endTask(UUID node);

    /** A task ending itself — Unreal's {@code EndTask}: the node that started it may start another. */
    void endTask(ScriptTask task);

    /** Whether {@code node} is waiting on a task right now. */
    boolean hasTask(UUID node);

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
