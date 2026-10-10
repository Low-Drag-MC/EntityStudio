package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * <b>Why a state or a task ticks, as the editor marks it</b> — Unreal's flag on a state's row
 * ({@code SStateTreeViewRow::MakeFlagsWidget}, {@code SStateTreeViewRow.cpp:1166-1276}) and its mark on a task's header in Details
 * ({@code StateTreeEditorNodeDetails.cpp:752-837}). A state's is read from the last compile — what runs — so it is behind an edit
 * until the next compile, as Unreal's; a task's from the compiled task with its id, else from the task as edited.
 */
public final class StateTreeEditorTickMarks {

    private StateTreeEditorTickMarks() {
    }

    /** A state's mark: the first of these that holds, in Unreal's order; {@code onEvent} = Unreal's tick-on-event icon. */
    public enum StateMark {
        NONE(false),
        CUSTOM_TICK_RATE(false),
        TICKING_TASK(false),
        TASK_TICKING_ON_EVENTS(true),
        TRANSITION_TASK(false),
        TICKING_TRANSITION(false),
        EVENT_TRANSITION(true);

        public final boolean onEvent;

        StateMark(boolean onEvent) {
            this.onEvent = onEvent;
        }
    }

    /** A task's mark: it ticks, it ticks only when there is an event, or nothing. */
    public enum TaskMark {
        NONE,
        TICKS,
        TICKS_ON_EVENTS
    }

    /**
     * The state's mark in {@code compiled} — none for a state that did not compile (new since), or for one that only ticks
     * for delegates (Unreal: "not considered ticking", {@code :1261-1266}).
     */
    public static StateMark stateMark(@Nullable StateTree compiled, UUID stateId) {
        if (compiled == null) {
            return StateMark.NONE;
        }
        int handle = compiled.stateHandleOf(stateId);
        if (!StateTreeStateHandle.isValid(handle)) {
            return StateMark.NONE;
        }
        StateTreeCompactState state = compiled.state(handle);
        // the gate: DoesRequestTickTasks(true) || ShouldTickTransitions(true, true) (StateTreeTypes.cpp:791-806)
        if (!(state.hasCustomTickRate || state.cachedRequestTick || state.cachedRequestTickOnlyOnEvents
                || state.hasTickTriggerTransitions || state.hasEventTriggerTransitions
                || state.hasDelegateTriggerTransitions)) {
            return StateMark.NONE;
        }
        if (state.hasCustomTickRate) {
            return StateMark.CUSTOM_TICK_RATE;
        }
        if (state.cachedRequestTick) {
            return StateMark.TICKING_TASK;
        }
        if (state.cachedRequestTickOnlyOnEvents) {
            return StateMark.TASK_TICKING_ON_EVENTS;
        }
        if (state.hasTransitionTasks) {
            return StateMark.TRANSITION_TASK;
        }
        if (state.hasTickTriggerTransitions) {
            return StateMark.TICKING_TRANSITION;
        }
        if (state.hasEventTriggerTransitions) {
            return StateMark.EVENT_TRANSITION;
        }
        return StateMark.NONE;
    }

    /**
     * A task's mark: the compiled task with its id when there is one, else the task as edited — so a new task shows its own
     * at once — and only one considered for scheduling. A switched-off task shows none (Unreal's header ignores
     * {@code bTaskEnabled} — doc 52 §3.9).
     */
    public static TaskMark taskMark(@Nullable StateTree compiled, StateTreeEditorNode<?> node) {
        if (!(node.getNode() instanceof StateTreeTaskBase edited) || !edited.taskEnabled) {
            return TaskMark.NONE;
        }
        StateTreeTaskBase task = edited;
        if (compiled != null) {
            int index = compiled.nodeIndexOf(node.id);
            if (index >= 0 && compiled.node(index) instanceof StateTreeTaskBase compiledTask) {
                task = compiledTask;
            }
        }
        if (!task.consideredForScheduling) {
            return TaskMark.NONE;
        }
        if (task.shouldCallTick || task.shouldAffectTransitions) {
            return TaskMark.TICKS;
        }
        return task.shouldCallTickOnlyOnEvents ? TaskMark.TICKS_ON_EVENTS : TaskMark.NONE;
    }
}
