package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;

/**
 * <b>What a transition is, as a node sees it in Enter / Exit</b> — Unreal's {@code FStateTreeTransitionResult}
 * ({@code StateTreeExecutionTypes.h:1305-1379}).
 */
public final class StateTreeTransitionResult {

    public int sourceFrameId;
    public int sourceStateId;
    /** Where it goes; a completion handle when it ends the tree. */
    public int targetState = StateTreeStateHandle.INVALID;
    /** The state of the node being called; invalid for global nodes. */
    public int currentState = StateTreeStateHandle.INVALID;
    /** The tree's last tick status when the transition was asked for. */
    public StateTreeRunStatus currentRunStatus = StateTreeRunStatus.UNSET;

    public StateChangeType changeType = StateChangeType.CHANGED;
    public TransitionPriority priority = TransitionPriority.NONE;

    public StateTreeTransitionResult copy() {
        StateTreeTransitionResult copy = new StateTreeTransitionResult();
        copy.sourceFrameId = sourceFrameId;
        copy.sourceStateId = sourceStateId;
        copy.targetState = targetState;
        copy.currentState = currentState;
        copy.currentRunStatus = currentRunStatus;
        copy.changeType = changeType;
        copy.priority = priority;
        return copy;
    }
}
