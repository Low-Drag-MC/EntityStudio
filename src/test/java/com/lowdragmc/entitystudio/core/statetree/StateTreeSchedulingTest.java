package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeScheduledTick.Reason;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>When a tree asks to be ticked</b> — ours, written against Unreal's {@code GetNextScheduledTick} (EC:409-570),
 * {@code CacheScheduledTickRequest} ({@code StateTreeExecutionTypes.cpp:135-175}) and {@code ScheduleNextTick}
 * (EC:945-954); no Unreal test asserts more than one case of it ({@code ue-test-suite.md} §4.4).
 */
class StateTreeSchedulingTest extends StateTreeTestBase {

    private static StateTreeScheduledTick every(Reason reason) {
        return StateTreeScheduledTick.everyFrames(reason);
    }

    private static StateTreeScheduledTick next(Reason reason) {
        return StateTreeScheduledTick.nextFrame(reason);
    }

    private static StateTreeScheduledTick rate(float rate, Reason reason) {
        return StateTreeScheduledTick.customTickRate(rate, reason);
    }

    /** Root → A ⟨task⟩, nothing else. */
    private static TestContext started(StateTreeTaskBase task) {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addChildState("A").addTask(task);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        return exec;
    }

    @Test
    void notRunningSleeps() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addChildState("A").addTask(new Stand("Task"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick(), "before Start");
        exec.start();
        assertEquals(every(Reason.TASK_TICKING), exec.getNextScheduledTick());
        exec.stop();
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick(), "after Stop");
    }

    @Test
    void aTickingTaskTicksEveryFrame() {
        assertEquals(every(Reason.TASK_TICKING), started(new Stand("Task")).getNextScheduledTick());
    }

    @Test
    void nothingToDoSleepsUntilAnEvent() {
        TestContext exec = started(new StandNoTick("Task"));
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
        exec.sendEvent(TAG1);
        assertEquals(next(Reason.EVENT), exec.getNextScheduledTick(), "an owned queue with an event: once, next frame");
        exec.tick(0.1f);
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick(), "the event was cleared by the tick");
    }

    @Test
    void anEventTransitionTicksOnlyWhileThereAreEvents() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new StandNoTick("TaskA"));
        a.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG2, TransitionType.GOTO_STATE, b);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
        exec.sendEvent(TAG1);
        assertEquals(
                every(Reason.TRANSITION_TICKING),
                exec.getNextScheduledTick(),
                "any event makes an event transition tick — Unreal does not look at the tag here");
    }

    @Test
    void anOnTickTransitionTicksEveryFrame() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new StandNoTick("TaskA"));
        StateTreeEditorTransition t = a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root);
        t.addCondition(new StateTreeTestFixtures.TestCond(false));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertEquals(every(Reason.TRANSITION_TICKING), exec.getNextScheduledTick());
    }

    @Test
    void aTaskTickingOnlyOnEventsTicksOnlyWithEvents() {
        PrintValue onEvents = new PrintValue("Task");
        onEvents.shouldCallTick = false;
        onEvents.shouldCallTickOnlyOnEvents = true;
        TestContext exec = started(onEvents);
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
        exec.tick(0.1f);
        assertNoLog(exec, exec.expect("Task", "Tick0"), "no events, no tick");
        exec.sendEvent(TAG1);
        assertEquals(every(Reason.TASK_TICKING), exec.getNextScheduledTick());
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task", "Tick0"), "ticked while there was an event");
    }

    @Test
    void aTaskNotConsideredForSchedulingTicksButDoesNotAskTo() {
        Stand stand = new Stand("Task");
        stand.consideredForScheduling = false;
        TestContext exec = started(stand);
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task", "Tick"), "it still ticks when the tree is ticked");
    }

    @Test
    void aStateCustomTickRateOverridesEveryFrameTicking() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTask(new Stand("RootTask"));
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new Stand("TaskA"));
        a.hasCustomTickRate = true;
        a.customTickRate = 0.5f;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertEquals(
                rate(0.5f, Reason.STATE_CUSTOM_TICK_RATE),
                exec.getNextScheduledTick(),
                "one custom rate on the path decides, though both states have ticking tasks");
    }

    @Test
    void theFastestCustomTickRateOnThePathWins() {
        for (float[] rates : new float[][] {{0.5f, 0.25f}, {0.25f, 0.5f}}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            root.hasCustomTickRate = true;
            root.customTickRate = rates[0];
            StateTreeEditorState a = root.addChildState("A");
            a.hasCustomTickRate = true;
            a.customTickRate = rates[1];
            a.addTask(new StandNoTick("TaskA"));
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            assertEquals(
                    rate(0.25f, Reason.STATE_CUSTOM_TICK_RATE),
                    exec.getNextScheduledTick(),
                    "the faster, whether above or below");
        }
    }

    @Test
    void aZeroCustomTickRateTicksEveryFrame() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.hasCustomTickRate = true;
        root.customTickRate = 0.5f;
        StateTreeEditorState a = root.addChildState("A");
        a.hasCustomTickRate = true;
        a.customTickRate = 0.0f;
        a.addTask(new StandNoTick("TaskA"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertEquals(every(Reason.STATE_CUSTOM_TICK_RATE), exec.getNextScheduledTick());
    }

    @Test
    void aNegativeCustomTickRateCompilesToZeroWithAWarning() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.hasCustomTickRate = true;
        a.customTickRate = -1.0f;
        a.addTask(new StandNoTick("TaskA"));
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = StateTreeTestSupport.tryCompile(data, log);
        assertTrue(tree != null, "a warning, not an error");
        assertTrue(
                log.toString().contains("The custom tick rate has to be greater than or equal to 0."), log.toString());
        assertEquals(0.0f, tree.state(tree.stateHandleOf(a.id)).customTickRate);
    }

    @Test
    void aSchemaThatForbidsSleepingTicksEveryFrame() {
        StateTreeEditorData data = newEditorData();
        ((StateTreeTestSupport.TestSchema) data.schema).scheduledTickAllowed = false;
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.hasCustomTickRate = true;
        a.customTickRate = 0.5f;
        a.addTask(new StandNoTick("TaskA"));
        StateTree tree = compile(data);
        assertTrue(!tree.state(tree.stateHandleOf(a.id)).hasCustomTickRate, "the rate is dropped when compiled");
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.start();
        assertEquals(every(Reason.FORCED), exec.getNextScheduledTick());
    }

    @Test
    void scheduledTickRequests() {
        TestContext exec = started(new StandNoTick("Task"));
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());

        int first = exec.addScheduledTickRequest(rate(1.0f, Reason.NONE));
        assertEquals(rate(1.0f, Reason.NONE), exec.getNextScheduledTick(), "one request is used as it is");
        int second = exec.addScheduledTickRequest(rate(0.5f, Reason.NONE));
        assertEquals(rate(0.5f, Reason.SCHEDULED_TICK_REQUEST), exec.getNextScheduledTick(), "the fastest of several");
        exec.updateScheduledTickRequest(first, next(Reason.NONE));
        assertEquals(next(Reason.NONE), exec.getNextScheduledTick(), "next frame before any rate");
        exec.updateScheduledTickRequest(second, every(Reason.NONE));
        assertEquals(every(Reason.NONE), exec.getNextScheduledTick(), "every frame before next frame");
        exec.removeScheduledTickRequest(second);
        exec.removeScheduledTickRequest(first);
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
    }

    @Test
    void aRequestTiedWithAStateRateGivesItsReason() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.hasCustomTickRate = true;
        a.customTickRate = 0.5f;
        a.addTask(new StandNoTick("TaskA"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.addScheduledTickRequest(rate(0.5f, Reason.SCHEDULED_TICK_REQUEST));
        assertEquals(
                rate(0.5f, Reason.SCHEDULED_TICK_REQUEST),
                exec.getNextScheduledTick(),
                "FMath::Min of equal rates keeps the second");
        exec.addScheduledTickRequest(rate(0.75f, Reason.NONE));
        assertEquals(rate(0.5f, Reason.SCHEDULED_TICK_REQUEST), exec.getNextScheduledTick());
    }

    @Test
    void aDelayedTransitionWakesTheTreeWhenItIsDue() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new StandNoTick("TaskA"));
        b.addTask(new StandNoTick("TaskB"));
        StateTreeEditorTransition t = a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, b);
        t.delayTransition = true;
        t.delayDuration = 2.0f;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        assertEquals(rate(2.0f, Reason.DELAYED_TRANSITION), exec.getNextScheduledTick());
        exec.tick(0.5f);
        assertEquals(rate(1.5f, Reason.DELAYED_TRANSITION), exec.getNextScheduledTick(), "what is left of it");
    }

    @Test
    void aPendingRequestOrCompletionTicksNextFrame() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        StateTreeWeakExecutionContext[] weak = {StateTreeWeakExecutionContext.EMPTY};
        PrintValue task = a.addTask(new PrintValue("TaskA")).getNode();
        task.shouldCallTick = false;
        task.customEnterStateFunc = (context, node) -> weak[0] = context.makeWeakExecutionContext();
        b.addTask(new StandNoTick("TaskB"));
        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.start();
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());
        assertTrue(weak[0].requestTransition(tree.stateHandleOf(b.id)));
        assertEquals(next(Reason.TRANSITION_REQUEST), exec.getNextScheduledTick());
        exec.tick(0.1f);
        assertEquals(List.of("Root", "B"), exec.getActiveStateNames());
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick());

        exec.stop();
        exec.start();
        assertTrue(weak[0].finishTask(FinishTaskType.SUCCEEDED));
        assertEquals(next(Reason.COMPLETED_STATE), exec.getNextScheduledTick());
    }

    @Test
    void theExtensionIsToldOnlyOutsideTheTreesOwnCalls() {
        List<Reason> told = new ArrayList<>();
        StateTreeEditorData data = newEditorData();
        PrintValue task = data.addSubTree("Root")
                .addChildState("A")
                .addTask(new PrintValue("Task"))
                .getNode();
        task.customEnterStateFunc = (context, node) -> context.sendEvent(TAG1);
        task.customTickFunc = (context, node) -> context.sendEvent(TAG1);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withExtension(told::add));
        assertEquals(List.of(), told, "an event sent during Start does not schedule");
        exec.tick(0.1f);
        assertEquals(List.of(), told, "nor during Tick");
        exec.sendEvent(TAG1);
        assertEquals(List.of(Reason.EVENT), told, "an event from outside wakes the tree");
        int handle = exec.addScheduledTickRequest(rate(1.0f, Reason.NONE));
        assertEquals(Reason.SCHEDULED_TICK_REQUEST, told.get(told.size() - 1));
        told.clear();
        exec.updateScheduledTickRequest(handle, rate(1.0f, Reason.NONE));
        assertEquals(List.of(), told, "an update that changes nothing says nothing");
        exec.removeScheduledTickRequest(handle);
        assertEquals(List.of(Reason.SCHEDULED_TICK_REQUEST), told);
    }
}
