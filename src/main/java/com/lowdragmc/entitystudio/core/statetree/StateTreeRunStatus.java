package com.lowdragmc.entitystudio.core.statetree;

import java.util.Locale;

/**
 * <b>How a tree, a state or a task is doing</b> — Unreal's {@code EStateTreeRunStatus}
 * ({@code StateTreeExecutionTypes.h:53-69}). The order is Unreal's: a task status is the first four, stored in two bits
 * ({@link StateTreeTasksStatus}); {@link #priority} ranks Failed over Succeeded over Stopped over Running over Unset.
 */
public enum StateTreeRunStatus {
    RUNNING,
    STOPPED,
    SUCCEEDED,
    FAILED,
    UNSET;

    private static final StateTreeRunStatus[] VALUES = values();

    /** Unreal's {@code GetPriorityRunStatus} ({@code StateTreeExecutionContext.cpp:332-343}); a tie gives {@code b}. */
    public static StateTreeRunStatus priority(StateTreeRunStatus a, StateTreeRunStatus b) {
        return rank(a) > rank(b) ? a : b;
    }

    private static int rank(StateTreeRunStatus status) {
        return switch (status) {
            case UNSET -> 0;
            case RUNNING -> 1;
            case STOPPED -> 2;
            case SUCCEEDED -> 3;
            case FAILED -> 4;
        };
    }

    /** As a task status, two bits: Unset counts as Running ({@code StateTreeExecutionContext.cpp:359-368}). */
    public int toTaskStatus() {
        return this == UNSET ? 0 : ordinal();
    }

    /** A task status back as a run status ({@code StateTreeExecutionContext.cpp:370-379}). */
    public static StateTreeRunStatus fromTaskStatus(int taskStatus) {
        return VALUES[taskStatus & 3];
    }

    /** Whether it is over — Succeeded, Failed or Stopped. */
    public boolean isCompleted() {
        return this == SUCCEEDED || this == FAILED || this == STOPPED;
    }

    /** Unreal's display name — Running, Stopped, Succeeded, Failed, Unset. */
    public String displayName() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
    }
}
