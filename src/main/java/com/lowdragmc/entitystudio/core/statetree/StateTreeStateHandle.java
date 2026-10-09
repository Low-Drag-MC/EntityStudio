package com.lowdragmc.entitystudio.core.statetree;

/**
 * <b>A state of a compiled tree, by index</b> — Unreal's {@code FStateTreeStateHandle} ({@code StateTreeTypes.h:275-330}),
 * kept as a plain {@code int}: the index into {@link StateTree#states}, {@link #ROOT} being the main tree's root, or one of
 * the special values. As Unreal's, the three completion handles are <i>valid</i> handles; "a state" is
 * {@code isValid && !isCompletion}.
 */
public final class StateTreeStateHandle {

    /** Unreal's {@code Invalid} (0xFFFF). */
    public static final int INVALID = -1;
    /** Unreal's {@code Succeeded} (0xFFFE): a transition here ends the tree, or its frame, as Succeeded. */
    public static final int SUCCEEDED = -2;
    /** Unreal's {@code Failed} (0xFFFD). */
    public static final int FAILED = -3;
    /** Unreal's {@code Stopped} (0xFFFC). */
    public static final int STOPPED = -4;
    /** The main tree's root. */
    public static final int ROOT = 0;

    private StateTreeStateHandle() {
    }

    public static boolean isValid(int handle) {
        return handle != INVALID;
    }

    public static boolean isCompletion(int handle) {
        return handle == SUCCEEDED || handle == FAILED || handle == STOPPED;
    }

    /** Unreal's {@code ToCompletionStatus}. */
    public static StateTreeRunStatus toCompletionStatus(int handle) {
        return switch (handle) {
            case SUCCEEDED -> StateTreeRunStatus.SUCCEEDED;
            case FAILED -> StateTreeRunStatus.FAILED;
            case STOPPED -> StateTreeRunStatus.STOPPED;
            default -> StateTreeRunStatus.UNSET;
        };
    }

    /** Unreal's {@code FromCompletionStatus}. */
    public static int fromCompletionStatus(StateTreeRunStatus status) {
        return switch (status) {
            case SUCCEEDED -> SUCCEEDED;
            case FAILED -> FAILED;
            case STOPPED -> STOPPED;
            default -> INVALID;
        };
    }

    public static String describe(int handle) {
        return switch (handle) {
            case INVALID -> "Invalid";
            case SUCCEEDED -> "Succeeded";
            case FAILED -> "Failed";
            case STOPPED -> "Stopped";
            default -> Integer.toString(handle);
        };
    }
}
