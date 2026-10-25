package com.lowdragmc.entitystudio.core.statetree;

/**
 * What a traced event says happened — Unreal's {@code EStateTreeTraceEventType} ({@code StateTreeTraceTypes.h:32-57}); its display
 * names are the debugger's lang keys ({@code es.state_tree.debugger.event.*}). Two of them are both "Completed" in Unreal
 * ({@link #ON_STATE_COMPLETED}, {@link #ON_TASK_COMPLETED}); {@link #ON_TICKING} is never traced, as Unreal's is not (its call is
 * commented out, EC:4991).
 */
public enum StateTreeTraceEventType {
    UNSET,
    ON_ENTERING,
    ON_ENTERED,
    ON_EXITING,
    ON_EXITED,
    PUSH,
    POP,
    ON_STATE_SELECTED,
    ON_STATE_COMPLETED,
    ON_TICKING,
    ON_TASK_COMPLETED,
    ON_TICKED,
    PASSED,
    FAILED,
    FORCED_SUCCESS,
    FORCED_FAILURE,
    INTERNAL_FORCED_FAILURE,
    ON_REQUESTING,
    ON_EVALUATING,
    ON_TRANSITION,
    ON_TREE_STARTED,
    ON_TREE_STOPPED
}
