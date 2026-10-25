package com.lowdragmc.entitystudio.core.statetree;

/**
 * What a traced event says happened — Unreal's {@code EStateTreeTraceEventType} ({@code StateTreeTraceTypes.h:32-57}), its
 * values and display names. Two of them are both "Completed" in Unreal ({@link #ON_STATE_COMPLETED}, {@link #ON_TASK_COMPLETED});
 * {@link #ON_TICKING} is never traced, as Unreal's is not (its call is commented out, EC:4991).
 */
public enum StateTreeTraceEventType {
    UNSET("Unset"),
    ON_ENTERING("Entering"),
    ON_ENTERED("Entered"),
    ON_EXITING("Exiting"),
    ON_EXITED("Exited"),
    PUSH("Push"),
    POP("Pop"),
    ON_STATE_SELECTED("Selected"),
    ON_STATE_COMPLETED("Completed"),
    ON_TICKING("Tick"),
    ON_TASK_COMPLETED("Completed"),
    ON_TICKED("Ticked"),
    PASSED("Passed"),
    FAILED("Failed"),
    FORCED_SUCCESS("Forced Success"),
    FORCED_FAILURE("Forced Failure"),
    INTERNAL_FORCED_FAILURE("Internal Forced Failure"),
    ON_REQUESTING("Requesting"),
    ON_EVALUATING("Evaluating"),
    ON_TRANSITION("Applying Transition"),
    ON_TREE_STARTED("Tree Started"),
    ON_TREE_STOPPED("Tree Stopped");

    /** Unreal's display name. */
    public final String displayName;

    StateTreeTraceEventType(String displayName) {
        this.displayName = displayName;
    }
}
