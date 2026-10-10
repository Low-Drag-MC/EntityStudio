package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTickMarks.StateMark;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTickMarks.TaskMark;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueTNT;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>The editor's tick marks</b> ({@link StateTreeEditorTickMarks}) — Unreal's state-row flag ({@code SStateTreeViewRow.cpp:1166-1276})
 * and task-header mark ({@code StateTreeEditorNodeDetails.cpp:752-837}): the first reason a compiled state ticks, in Unreal's
 * order; a task's from its compiled copy, else as edited.
 */
class StateTreeEditorTickMarksTest extends StateTreeTestBase {

    /** Root → A with {@code task}; A. */
    private static StateTreeEditorState a(StateTreeEditorData data, StateTreeTaskBase task) {
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.addTask(task);
        return a;
    }

    private static StateTreeTaskBase onlyOnEvents() {
        StandNoTick task = new StandNoTick("Task");
        task.shouldCallTickOnlyOnEvents = true;
        return task;
    }

    @Test
    void aStatesMarkIsTheFirstReasonItTicksInUnrealsOrder() {
        StateTreeEditorData rate = newEditorData();
        StateTreeEditorState withRate = a(rate, new Stand("Task"));
        withRate.hasCustomTickRate = true;
        withRate.customTickRate = 0.5f;
        assertEquals(StateMark.CUSTOM_TICK_RATE, StateTreeEditorTickMarks.stateMark(compile(rate), withRate.id),
                "a custom tick rate before a ticking task");
        ((StateTreeTestSupport.TestSchema) rate.schema).scheduledTickAllowed = false;
        assertEquals(StateMark.TICKING_TASK, StateTreeEditorTickMarks.stateMark(compile(rate), withRate.id),
                "a custom tick rate counts only where the schema allows scheduled ticks");

        StateTreeEditorData events = newEditorData();
        StateTreeEditorState onEvents = a(events, onlyOnEvents());
        assertEquals(StateMark.TASK_TICKING_ON_EVENTS, StateTreeEditorTickMarks.stateMark(compile(events), onEvents.id));
        assertEquals(true, StateMark.TASK_TICKING_ON_EVENTS.onEvent, "the tick-on-event icon");

        // reachable only with a transition task left out of scheduling and a transition to open the gate (doc 52 §3.9)
        StateTreeEditorData transitionTask = newEditorData();
        PrintValueTNT unscheduled = new PrintValueTNT("Task");
        unscheduled.consideredForScheduling = false;
        StateTreeEditorState withTransitionTask = a(transitionTask, unscheduled);
        withTransitionTask.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, withTransitionTask);
        assertEquals(StateMark.TRANSITION_TASK, StateTreeEditorTickMarks.stateMark(compile(transitionTask),
                withTransitionTask.id), "before the ticking transition that opened the gate");

        StateTreeEditorData ticking = newEditorData();
        StateTreeEditorState onTick = a(ticking, new StandNoTick("Task"));
        onTick.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, onTick);
        assertEquals(StateMark.TICKING_TRANSITION, StateTreeEditorTickMarks.stateMark(compile(ticking), onTick.id));

        StateTreeEditorData event = newEditorData();
        StateTreeEditorState onEvent = a(event, new StandNoTick("Task"));
        onEvent.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, onEvent);
        assertEquals(StateMark.EVENT_TRANSITION, StateTreeEditorTickMarks.stateMark(compile(event), onEvent.id));
    }

    @Test
    void aStateThatDoesNotTickOrWasNotCompiledHasNoMark() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState quiet = a(data, new StandNoTick("Task"));
        Stand off = new Stand("Off");
        off.taskEnabled = false;
        StateTreeEditorState switchedOff = data.subTrees.getFirst().addChildState("B");
        switchedOff.addTask(off);
        StateTree tree = compile(data);
        assertEquals(StateMark.NONE, StateTreeEditorTickMarks.stateMark(tree, quiet.id));
        assertEquals(StateMark.NONE, StateTreeEditorTickMarks.stateMark(tree, switchedOff.id),
                "a switched-off task does not tick (the flags count enabled tasks)");
        StateTreeEditorState added = data.subTrees.getFirst().addChildState("C");
        added.addTask(new Stand("New"));
        assertEquals(StateMark.NONE, StateTreeEditorTickMarks.stateMark(tree, added.id), "not compiled yet: the last compile's");
        assertEquals(StateMark.NONE, StateTreeEditorTickMarks.stateMark(null, quiet.id), "no compile");
    }

    @Test
    void aTasksMarkComesFromItsCompiledCopyElseFromItsOwnSettings() {
        StateTreeEditorData data = newEditorData();
        Stand ticking = new Stand("Task");
        StateTreeEditorState a = a(data, ticking);
        StateTreeEditorNode<?> node = a.tasks.getFirst();
        StateTree tree = compile(data);
        StandNoTick edited = new StandNoTick("Task");
        StateTreeEditorNode<StandNoTick> asEdited = new StateTreeEditorNode<>(node.id, edited);
        assertEquals(TaskMark.TICKS, StateTreeEditorTickMarks.taskMark(tree, asEdited),
                "its compiled copy's settings, until the next compile");
        assertEquals(TaskMark.NONE, StateTreeEditorTickMarks.taskMark(null, asEdited), "with no compile, its own");
        StateTreeEditorNode<?> fresh = new StateTreeEditorNode<>(UUID.randomUUID(), onlyOnEvents());
        assertEquals(TaskMark.TICKS_ON_EVENTS, StateTreeEditorTickMarks.taskMark(tree, fresh), "a new task shows its own at once");
        PrintValueTNT transitions = new PrintValueTNT("T");
        assertEquals(TaskMark.TICKS, StateTreeEditorTickMarks.taskMark(null, new StateTreeEditorNode<>(transitions)),
                "one that affects transitions ticks");
        transitions.consideredForScheduling = false;
        assertEquals(TaskMark.NONE, StateTreeEditorTickMarks.taskMark(null, new StateTreeEditorNode<>(transitions)),
                "one left out of scheduling has none");
        Stand off = new Stand("Off");
        off.taskEnabled = false;
        assertEquals(TaskMark.NONE, StateTreeEditorTickMarks.taskMark(null, new StateTreeEditorNode<>(off)),
                "a switched-off one has none (Unreal's still shows it)");
        StateTreeEditorNode<?> condition = a.addEnterCondition(new StateTreeTestFixtures.TestCond());
        assertEquals(TaskMark.NONE, StateTreeEditorTickMarks.taskMark(tree, condition), "only a task has one");
    }
}
