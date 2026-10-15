package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A task: what a state does while it is active</b> — Unreal's {@code FStateTreeTaskBase}
 * ({@code StateTreeTaskBase.h:20-153}), flags and defaults kept.
 *
 * <p>Lifecycle: {@link #enterState} when the state is entered (or re-selected, if {@link #shouldStateChangeOnReselect}),
 * {@link #tick} while it runs, {@link #exitState} when it leaves, {@link #stateCompleted} when the active states complete,
 * {@link #triggerTransitions} each transition pass if {@link #shouldAffectTransitions}. Returning Succeeded or Failed from
 * {@code enterState} or {@code tick} — or calling {@link StateTreeExecutionContext#finishTask} — completes the task, and by
 * the state's All / Any rule maybe the state.
 */
public abstract class StateTreeTaskBase extends StateTreeNodeBase {

    /** Enter / Exit again when the state is re-selected and stays active ({@code StateTreeTaskBase.h:106-113}). */
    public boolean shouldStateChangeOnReselect = true;
    public boolean shouldCallTick = true;
    /** Tick only while events are queued. */
    public boolean shouldCallTickOnlyOnEvents = false;
    public boolean shouldCopyBoundPropertiesOnTick = true;
    public boolean shouldCopyBoundPropertiesOnExitState = true;
    /** {@link #triggerTransitions} is called each transition pass. */
    public boolean shouldAffectTransitions = false;
    /** Whether its ticking asks the tree to tick every frame. */
    public boolean consideredForScheduling = true;
    public boolean taskEnabled = true;
    /**
     * Whether its completion counts for its state's All / Any (editor-only in Unreal) — read through
     * {@link #isTaskConsideredForCompletion}, which a node may answer otherwise.
     */
    public boolean consideredForCompletion = true;
    /**
     * Whether the editor lets an author change {@link #consideredForCompletion} — Unreal's
     * {@code bCanEditConsideredForCompletion}; a task that sets it off keeps its own value, whatever a file says.
     */
    public boolean canEditConsideredForCompletion = true;
    /** Bound to a task completion delegate listener. ⏳ Delegates are not ported: nothing sets or reads it. */
    public boolean hasTaskCompletionDelegateDispatcher = false;
    /** Where its {@link #triggerTransitions} sorts among the transition handlers. */
    public TransitionPriority transitionHandlingPriority = TransitionPriority.NORMAL;

    /**
     * Whether it counts towards its state's completion — Unreal's {@code IsTaskConsideredForCompletion}
     * ({@code StateTreeEditorNodeUtils.cpp:64-79}), what the compiler builds a state's completion from:
     * {@link #consideredForCompletion}, unless the task says otherwise — a node written as a graph, whose graph may decide
     * it (as Unreal's reads a Blueprint node's instance object).
     */
    public boolean isTaskConsideredForCompletion() {
        return consideredForCompletion;
    }

    /** Whether an author may change that — Unreal's {@code CanEditTaskConsideredForCompletion} ({@code :96-110}). */
    public boolean canEditTaskConsideredForCompletion() {
        return canEditConsideredForCompletion;
    }

    /**
     * What {@link #consideredForCompletion} is on a task of its kind no author changed — Unreal's archetype's value, its
     * class default object's: what a file keeps the switch only where it differs from, and what a task read without it
     * has. A new task's of its type here; a node written as a graph answers its graph's.
     */
    public boolean defaultConsideredForCompletion() {
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(getClass());
        return type == null || !(type.create() instanceof StateTreeTaskBase fresh) || fresh.consideredForCompletion;
    }

    /**
     * The switch as a file gives it — {@code saved}, or null where the file leaves it out — as Unreal reads an object against
     * its archetype: what is left out, and what an author may not change, is {@link #defaultConsideredForCompletion}.
     */
    public void readConsideredForCompletion(@Nullable Boolean saved) {
        consideredForCompletion = saved != null && canEditTaskConsideredForCompletion() ? saved
                : defaultConsideredForCompletion();
    }

    public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
        return StateTreeRunStatus.RUNNING;
    }

    public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
    }

    public void stateCompleted(StateTreeExecutionContext context, StateTreeRunStatus completionStatus,
                               StateTreeActiveStates completedActiveStates) {
    }

    public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
        return StateTreeRunStatus.RUNNING;
    }

    public void triggerTransitions(StateTreeExecutionContext context) {
    }

    /** Unreal's task base icon {@code Node.Task} ({@code StateTreeTaskBase.h:93-100}). */
    @Override
    public String getIconName() {
        return ICON_TASK;
    }

    @Override
    public int getIconColor() {
        return GREY;
    }
}
