package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>Who wakes a sleeping tree</b> — Unreal's {@code FStateTreeExecutionExtension} ({@code StateTreeExecutionExtension.h}):
 * told when something (an event, a request, a finished task) wants the tree ticked, so its host turns ticking back on.
 */
public interface StateTreeExecutionExtension {

    void scheduleNextTick(StateTreeScheduledTick.Reason reason);

    /** Unreal's {@code OnLinkedStateTreeOverridesSet}: a context of the run was given other linked overrides. */
    default void onLinkedStateTreeOverridesSet(StateTreeReferenceOverrides overrides) {
    }
}
