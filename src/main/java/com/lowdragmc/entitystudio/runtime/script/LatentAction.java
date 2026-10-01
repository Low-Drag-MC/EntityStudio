package com.lowdragmc.entitystudio.runtime.script;

/**
 * <b>What a latent function is waiting on</b> — Unreal's {@code FPendingLatentAction}: kept by the run's host under the
 * node that started it ({@link LatentInfo#start}), finished by itself ({@link LatentInfo#finish}), which continues the
 * node from its {@code Completed} pin, or let go with the graph.
 */
public interface LatentAction {

    /**
     * The graph is going, or another action took this node's place: whatever this waits on is taken back, and it never
     * finishes — Unreal's {@code NotifyObjectDestroyed} / {@code NotifyActionAborted}.
     */
    void cancel();
}
