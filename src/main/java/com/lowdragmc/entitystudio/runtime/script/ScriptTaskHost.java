package com.lowdragmc.entitystudio.runtime.script;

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
}
