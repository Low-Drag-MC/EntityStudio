package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.Test;

/**
 * <b>Unreal's {@code StateTreeTaskStateTest.cpp}, ported</b> (TS-01..TS-17, {@code ue-test-suite.md} §3.3): how a state's
 * tasks complete it — All / Any, tasks that do not count, disabled tasks, failures, the empty state, and a state whose
 * bits do not fit in the word its parent ends in.
 */
class StateTreeTaskStateTest extends StateTreeTestBase {

    private static final StateTreeRunStatus R = StateTreeRunStatus.RUNNING;

    /** TS-01 {@code System.StateTree.TasksCompletion.AllAny}. */
    @Test
    void ts01_tasksCompletionAllAny() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.tasksCompletion = TasksCompletion.ALL;
        StateTreeEditorState stateA = root.addChildState("Tree1StateA");
        stateA.tasksCompletion = TasksCompletion.ALL;
        for (int i = 0; i < 32; i++) {
            Stand task = root.addTask(new Stand("Tree1StateRootTask_" + i)).getNode();
            task.ticksToCompletion = i + 1;
            if (i == 10) {
                task.consideredForCompletion = false;
                task.tickCompletionResult = StateTreeRunStatus.FAILED;
            }
        }
        for (int i = 0; i < 32; i++) {
            Stand task = stateA.addTask(new Stand("Tree1StateATask_" + i)).getNode();
            task.ticksToCompletion = i + 1;
            if (i == 22) {
                task.consideredForCompletion = false;
                task.enterStateResult = StateTreeRunStatus.FAILED;
            }
        }
        {
            StateTree tree = compile(data);
            TestContext exec = new TestContext(tree, new StateTreeInstanceData());
            assertTrue(exec.isValid());
            assertEquals(R, exec.start());
            exec.logClear();
            for (int t = 0; t < 32; t++) {
                assertEquals(R, exec.tick(0.1f), "tick " + t);
                assertActive(exec, "Tree1StateRoot", "Tree1StateA");
                for (int i = 0; i < 32; i++) {
                    boolean rootTicked =
                            exec.expect("Tree1StateRootTask_" + i, "Tick").found();
                    assertEquals(i >= t, rootTicked, "tick " + t + " root task " + i);
                    boolean aTicked =
                            exec.expect("Tree1StateATask_" + i, "Tick").found();
                    assertEquals(i >= t && i != 22, aTicked, "tick " + t + " A task " + i);
                }
                assertEquals(
                        t == 31,
                        exec.expect("Tree1StateRootTask_0", "StateCompleted").found(),
                        "tick " + t);
                exec.logClear();
            }
            assertEquals(R, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot", "Tree1StateA");
            assertLog(exec, exec.expect("Tree1StateRootTask_0", "Tick"), "Reset should allow new tick");
            exec.stop();
        }
        root.tasksCompletion = TasksCompletion.ANY;
        {
            StateTree tree = compile(data);
            TestContext exec = new TestContext(tree, new StateTreeInstanceData());
            assertTrue(exec.isValid());
            assertEquals(R, exec.start());
            exec.logClear();
            assertEquals(R, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot", "Tree1StateA");
            for (int i = 0; i < 32; i++) {
                assertLog(exec, exec.expect("Tree1StateRootTask_" + i, "Tick"), "root task " + i + " ticks");
            }
            // Unreal's message says "should not complete", the value asserted is true
            assertLog(exec, exec.expect("Tree1StateRootTask_0", "StateCompleted"), "Any completes on the first");
            exec.logClear();
            assertEquals(R, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot", "Tree1StateA");
            assertLog(exec, exec.expect("Tree1StateRootTask_0", "Tick"), "reselected root ticks again");
            exec.stop();
        }
    }

    /** TS-02 {@code System.StateTree.TasksCompletion.Failure}. */
    @Test
    void ts02_tasksCompletionFailure() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.tasksCompletion = TasksCompletion.ALL;
        int bad = 2;
        for (int i = 0; i < 32; i++) {
            Stand task = root.addTask(new Stand("Tree1StateRootTask_" + i)).getNode();
            task.ticksToCompletion = i + 1;
            if (i == bad) {
                task.tickCompletionResult = StateTreeRunStatus.FAILED;
            }
        }
        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        exec.logClear();
        for (int t = 0; t <= bad; t++) {
            assertEquals(R, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot");
            for (int i = 0; i < 32; i++) {
                boolean ticked = exec.expect("Tree1StateRootTask_" + i, "Tick").found();
                boolean expected = !(i < t || (t == bad && i > bad));
                assertEquals(expected, ticked, "tick " + t + " task " + i);
            }
            assertEquals(
                    t == bad,
                    exec.expect("Tree1StateRootTask_0", "StateCompleted").found(),
                    "tick " + t);
            exec.logClear();
        }
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Tree1StateRoot");
        assertLog(exec, exec.expect("Tree1StateRootTask_0", "Tick"), "reselected");
        exec.stop();
    }

    /** TS-03 {@code System.StateTree.TasksCompletion.StartGlobalTaskFailure}. */
    @Test
    void ts03_startGlobalTaskFailure() {
        StateTreeEditorData data = newEditorData();
        Stand g1 = data.addGlobalTask(new Stand("Tree1GlobalTask1")).getNode();
        Stand g2 = data.addGlobalTask(new Stand("Tree1GlobalTask2")).getNode();
        Stand g3 = data.addGlobalTask(new Stand("Tree1GlobalTask3")).getNode();
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.addTask(new Stand("Tree1StateRootTask1"));

        g1.enterStateResult = StateTreeRunStatus.FAILED;
        g2.enterStateResult = StateTreeRunStatus.SUCCEEDED;
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            assertEquals(StateTreeRunStatus.FAILED, exec.start());
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask1", "EnterState")
                            .then("Tree1GlobalTask1", "ExitFailed")
                            .then("Tree1GlobalTask1", "ExitState"),
                    "phase 1 order");
            assertNoLog(exec, exec.expect("Tree1GlobalTask2", "EnterState"), "phase 1 GT2 enter");
            assertNoLog(exec, exec.expect("Tree1GlobalTask3", "EnterState"), "phase 1 GT3 enter");
            assertNoLog(exec, exec.expect("Tree1GlobalTask2", "ExitState"), "phase 1 GT2 exit");
            assertNoLog(exec, exec.expect("Tree1GlobalTask3", "ExitState"), "phase 1 GT3 exit");
            exec.logClear();
            exec.stop();
        }
        g1.enterStateResult = StateTreeRunStatus.SUCCEEDED;
        g2.enterStateResult = StateTreeRunStatus.FAILED;
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertEquals(StateTreeRunStatus.FAILED, exec.start());
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask1", "EnterState")
                            .then("Tree1GlobalTask2", "EnterState")
                            .then("Tree1GlobalTask2", "ExitFailed")
                            .then("Tree1GlobalTask2", "ExitState")
                            .then("Tree1GlobalTask1", "ExitState"),
                    "phase 2 order");
            assertNoLog(exec, exec.expect("Tree1GlobalTask3", "EnterState"), "phase 2 GT3 enter");
            assertNoLog(exec, exec.expect("Tree1GlobalTask3", "ExitState"), "phase 2 GT3 exit");
            exec.logClear();
            exec.stop();
        }
        g2.enterStateResult = StateTreeRunStatus.SUCCEEDED;
        g3.enterStateResult = StateTreeRunStatus.FAILED;
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertEquals(StateTreeRunStatus.FAILED, exec.start());
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask1", "EnterState")
                            .then("Tree1GlobalTask2", "EnterState")
                            .then("Tree1GlobalTask3", "EnterState")
                            .then("Tree1GlobalTask3", "ExitFailed")
                            .then("Tree1GlobalTask3", "ExitState")
                            .then("Tree1GlobalTask2", "ExitState")
                            .then("Tree1GlobalTask1", "ExitState"),
                    "phase 3 order");
            exec.logClear();
            exec.stop();
        }
        g3.enterStateResult = StateTreeRunStatus.SUCCEEDED;
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertEquals(StateTreeRunStatus.SUCCEEDED, exec.start());
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask1", "EnterState")
                            .then("Tree1GlobalTask2", "EnterState")
                            .then("Tree1GlobalTask3", "EnterState")
                            .then("Tree1GlobalTask3", "ExitSucceeded")
                            .then("Tree1GlobalTask2", "ExitSucceeded")
                            .then("Tree1GlobalTask1", "ExitSucceeded"),
                    "phase 4");
            exec.logClear();
            exec.stop();
        }
    }

    /** TS-04 {@code System.StateTree.TasksCompletion.Status}: the two-bits-a-task container itself. */
    @Test
    void ts04_tasksCompletionStatus() {
        StateTreeTasksStatus status = new StateTreeTasksStatus(1);
        int numberOfTasks = 4;
        StateTreeTasksStatus.View ts = status.status(
                new StateTreeTasksStatus.Mask(((1 << numberOfTasks) - 1) << 3, 0, 3, TasksCompletion.ALL));
        int running = 0;
        int stopped = 1;
        int succeeded = 2;
        int failed = 3;

        Runnable testEmpty = () -> {
            assertFalse(ts.isCompleted());
            assertFalse(ts.hasAnyFailed());
            assertFalse(ts.hasAnyCompleted());
            assertFalse(ts.hasAllCompleted());
            assertEquals(running, ts.completionStatus());
            for (int i = 0; i < numberOfTasks; i++) {
                assertFalse(ts.hasFailed(i));
                assertTrue(ts.isRunning(i));
                assertEquals(running, ts.taskStatus(i));
            }
        };
        IntConsumer test1Expected = expected -> {
            assertFalse(ts.isCompleted());
            assertFalse(ts.hasAnyFailed());
            assertTrue(ts.hasAnyCompleted());
            assertFalse(ts.hasAllCompleted());
            assertEquals(running, ts.completionStatus());
            for (int i = 0; i < numberOfTasks; i++) {
                assertFalse(ts.hasFailed(i));
                if (i == 1) {
                    assertFalse(ts.isRunning(i));
                    assertEquals(expected, ts.taskStatus(i));
                } else {
                    assertTrue(ts.isRunning(i));
                    assertEquals(running, ts.taskStatus(i));
                }
            }
        };

        testEmpty.run();
        ts.setStatus(1, running);
        testEmpty.run();
        ts.setStatus(1, stopped);
        test1Expected.accept(stopped);
        assertEquals(stopped, ts.setStatusWithPriority(1, running));
        test1Expected.accept(stopped);
        assertEquals(succeeded, ts.setStatusWithPriority(1, succeeded));
        test1Expected.accept(succeeded);
        assertEquals(succeeded, ts.setStatusWithPriority(1, stopped));
        test1Expected.accept(succeeded);
        assertEquals(succeeded, ts.setStatusWithPriority(1, stopped));
        test1Expected.accept(succeeded);
        assertEquals(failed, ts.setStatusWithPriority(1, failed));
        assertTrue(ts.isCompleted());
        assertTrue(ts.hasAnyFailed());
        assertTrue(ts.hasAnyCompleted());
        assertTrue(ts.hasAllCompleted());
        assertEquals(failed, ts.completionStatus());
        for (int i = 0; i < numberOfTasks; i++) {
            assertEquals(i == 1, ts.hasFailed(i));
            assertEquals(i != 1, ts.isRunning(i));
            assertEquals(i == 1 ? failed : running, ts.taskStatus(i));
        }
        ts.setCompletionStatus(stopped);
        assertTrue(ts.isCompleted());
        assertFalse(ts.hasAnyFailed());
        assertTrue(ts.hasAnyCompleted());
        assertTrue(ts.hasAllCompleted());
        assertEquals(stopped, ts.completionStatus());
        for (int i = 0; i < numberOfTasks; i++) {
            assertFalse(ts.hasFailed(i));
            assertFalse(ts.isRunning(i));
            assertEquals(stopped, ts.taskStatus(i));
        }
        ts.setCompletionStatus(running);
        assertEquals(running, ts.completionStatus());
        ts.setCompletionStatus(succeeded);
        assertEquals(succeeded, ts.completionStatus());
        ts.setCompletionStatus(failed);
        assertEquals(failed, ts.completionStatus());
    }

    /** Base of TS-05..TS-10: a state whose only tasks do not count never completes by itself. */
    private void childStateNotBlockedByNonCompletionTask(TasksCompletion completion, int n, boolean singleTask) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        StateTreeEditorState stateB1 = stateB.addChildState("B1");
        StateTreeEditorState stateB2 = stateB1.addChildState("B2");
        stateA.addTask(new Stand("TaskA")).getNode().ticksToCompletion = 1;
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        stateB.tasksCompletion = completion;
        if (singleTask) {
            Stand task = new Stand("TaskB_0");
            task.ticksToCompletion = 1;
            task.consideredForCompletion = false;
            stateB.singleTask = new StateTreeEditorNode<>(task);
        } else {
            for (int i = 0; i < n; i++) {
                Stand task = stateB.addTask(new Stand("TaskB_" + i)).getNode();
                task.ticksToCompletion = 1;
                task.consideredForCompletion = false;
            }
        }
        stateB2.addTask(new Stand("TaskB2")).getNode().ticksToCompletion = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertActive(exec, "Root", "A");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B", "B1", "B2");
        assertNoLog(exec, exec.expect("TaskB2", "Tick"), "entered by a transition, not ticked in that tick");
        // ours: B's own task — added or the single task — was entered (a compiler dropping it would pass Unreal's
        // checks)
        assertLog(exec, exec.expect("TaskB_0", "EnterState"), "B's task entered");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B", "B1", "B2");
        assertLog(exec, exec.expect("TaskB2", "Tick"), "B2 ticks");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskB2", "StateCompleted"), "B2 completes");
        exec.logClear();
        exec.stop();
    }

    /** TS-05. */
    @Test
    void ts05_childStateNotBlocked_1Task_AddTask_All() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ALL, 1, false);
    }

    /** TS-06. */
    @Test
    void ts06_childStateNotBlocked_1Task_AddTask_Any() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ANY, 1, false);
    }

    /** TS-07. */
    @Test
    void ts07_childStateNotBlocked_1Task_SingleTask_All() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ALL, 1, true);
    }

    /** TS-08. */
    @Test
    void ts08_childStateNotBlocked_1Task_SingleTask_Any() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ANY, 1, true);
    }

    /** TS-09. */
    @Test
    void ts09_childStateNotBlocked_MultiTask_All() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ALL, 2, false);
    }

    /** TS-10. */
    @Test
    void ts10_childStateNotBlocked_MultiTask_Any() {
        childStateNotBlockedByNonCompletionTask(TasksCompletion.ANY, 2, false);
    }

    /** TS-11 {@code System.StateTree.TasksCompletion.NonCompletionTaskReEntryResetsStatus}. */
    @Test
    void ts11_nonCompletionTaskReEntryResetsStatus() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        StateTreeEditorState stateB1 = stateB.addChildState("B1");
        StateTreeEditorState stateB2 = stateB1.addChildState("B2");
        stateB.tasksCompletion = TasksCompletion.ALL;
        Stand taskB = stateB.addTask(new Stand("TaskB")).getNode();
        taskB.ticksToCompletion = 1;
        taskB.consideredForCompletion = false;
        stateB.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        stateB2.addTask(new Stand("TaskB2")).getNode().ticksToCompletion = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertActive(exec, "Root", "B", "B1", "B2");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B", "B1", "B2");
        assertLog(exec, exec.expect("TaskB2", "Tick"), "B2 ticks");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertLog(exec, exec.expect("TaskB2", "StateCompleted"), "B2 completes");
        assertActive(exec, "Root", "B", "B1", "B2");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B", "B1", "B2");
        assertLog(exec, exec.expect("TaskB2", "Tick"), "B2 ticks again");
        // ours: Unreal's checks would also hold if B completed again at once; the reset status bits mean it does not
        assertNoLog(exec, exec.expect("TaskB2", "StateCompleted"), "B2 restarted from its first tick");
        assertNoLog(exec, exec.expect("TaskB2", "ExitState"), "B did not complete again");
        exec.logClear();
        exec.stop();
    }

    /** TS-12 {@code System.StateTree.TasksCompletion.MixedEligibleTasks.All}. */
    @Test
    void ts12_mixedEligibleTasksAll() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.tasksCompletion = TasksCompletion.ALL;
        Stand ineligible = stateB.addTask(new Stand("TaskB_Ineligible")).getNode();
        ineligible.ticksToCompletion = 1;
        ineligible.consideredForCompletion = false;
        stateB.addTask(new Stand("TaskB_Eligible")).getNode().ticksToCompletion = 3;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B");
        assertNoLog(exec, exec.expect("TaskB_Eligible", "StateCompleted"), "the ineligible task does not complete B");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskB_Eligible", "StateCompleted"), "the eligible one does");
        exec.logClear();
        exec.stop();
    }

    /** TS-13 {@code System.StateTree.TasksCompletion.IneligibleTaskEnterStateFail}. */
    @Test
    void ts13_ineligibleTaskEnterStateFail() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.tasksCompletion = TasksCompletion.ALL;
        Stand ineligible = stateB.addTask(new Stand("TaskB_Ineligible")).getNode();
        ineligible.enterStateResult = StateTreeRunStatus.FAILED;
        ineligible.consideredForCompletion = false;
        stateB.addTask(new Stand("TaskB_Eligible")).getNode().ticksToCompletion = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertActive(exec, "Root", "B");
        assertLog(exec, exec.expect("TaskB_Ineligible", "EnterState"), "ineligible entered");
        assertLog(exec, exec.expect("TaskB_Eligible", "EnterState"), "eligible entered");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B");
        assertNoLog(exec, exec.expect("TaskB_Ineligible", "Tick"), "failed task not ticked");
        assertLog(exec, exec.expect("TaskB_Eligible", "Tick"), "eligible ticks");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskB_Eligible", "StateCompleted"), "eligible completes B");
        exec.logClear();
        exec.stop();
    }

    /** TS-14 {@code System.StateTree.TasksCompletion.Any.FailPriorityOverSucceeded}. */
    @Test
    void ts14_anyFailPriorityOverSucceeded() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.tasksCompletion = TasksCompletion.ANY;
        Stand succeed = stateB.addTask(new Stand("TaskB_Succeed")).getNode();
        succeed.ticksToCompletion = 2;
        succeed.tickCompletionResult = StateTreeRunStatus.SUCCEEDED;
        Stand failing = stateB.addTask(new Stand("TaskB_Fail")).getNode();
        failing.ticksToCompletion = 2;
        failing.tickCompletionResult = StateTreeRunStatus.FAILED;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertActive(exec, "Root", "B");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskB_Succeed", "Tick"), "succeed ticks");
        assertLog(exec, exec.expect("TaskB_Fail", "Tick"), "fail ticks");
        assertLog(exec, exec.expect("TaskB_Succeed", "StateCompleted"), "succeed completed");
        assertLog(exec, exec.expect("TaskB_Fail", "StateCompleted"), "fail completed");
        assertLog(exec, exec.expect("TaskB_Succeed", "ExitFailed"), "the state failed");
        exec.logClear();
        exec.stop();
    }

    /** TS-15 {@code System.StateTree.TasksCompletion.DisabledTaskInMiddle}. */
    @Test
    void ts15_disabledTaskInMiddle() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.tasksCompletion = TasksCompletion.ALL;
        stateB.addTask(new Stand("TaskB_0")).getNode().ticksToCompletion = 2;
        stateB.addTask(new Stand("TaskB_1")).getNode().taskEnabled = false;
        stateB.addTask(new Stand("TaskB_2")).getNode().ticksToCompletion = 3;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertLog(exec, exec.expect("TaskB_0", "EnterState"), "0 entered");
        assertNoLog(exec, exec.expect("TaskB_1", "EnterState"), "disabled not entered");
        assertLog(exec, exec.expect("TaskB_2", "EnterState"), "2 entered");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertLog(exec, exec.expect("TaskB_0", "Tick"), "0 ticks");
        assertNoLog(exec, exec.expect("TaskB_1", "Tick"), "disabled not ticked");
        assertLog(exec, exec.expect("TaskB_2", "Tick"), "2 ticks");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertNoLog(exec, exec.expect("TaskB_1", "Tick"), "disabled not ticked");
        assertActive(exec, "Root", "B");
        exec.logClear();
        exec.tick(0.1f);
        assertNoLog(exec, exec.expect("TaskB_1", "Tick"), "disabled not ticked");
        assertLog(exec, exec.expect("TaskB_2", "StateCompleted"), "B completes");
        exec.logClear();
        exec.stop();
    }

    /** TS-16 {@code System.StateTree.TasksCompletion.EmptyState}. */
    @Test
    void ts16_emptyState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertActive(exec, "Root", "B");
        exec.logClear();
        assertEquals(StateTreeRunStatus.SUCCEEDED, exec.tick(0.1f));
        exec.logClear();
        exec.stop();
    }

    /** TS-17 {@code System.StateTree.TasksCompletion.MaskBufferBoundary}. */
    @Test
    void ts17_maskBufferBoundary() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState parent = root.addChildState("Parent");
        parent.tasksCompletion = TasksCompletion.ALL;
        for (int i = 0; i < 29; i++) {
            parent.addTask(new Stand("TaskParent_" + i)).getNode().ticksToCompletion = 3;
        }
        StateTreeEditorState child = parent.addChildState("Child");
        child.tasksCompletion = TasksCompletion.ALL;
        child.addTask(new Stand("TaskChild_0")).getNode().ticksToCompletion = 2;
        child.addTask(new Stand("TaskChild_1")).getNode().ticksToCompletion = 2;

        StateTree tree = compile(data);
        // the layout the test is about: Child crosses into the second word
        StateTreeCompactState childState = tree.state(StateTreeTestSupport.stateNamed(tree, "Child"));
        assertEquals(1, childState.completionMask.bufferIndex());
        assertEquals(0, childState.completionMask.bitIndex());
        assertEquals(2, tree.frameNumMasks[0]);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(R, exec.start());
        assertActive(exec, "Root", "Parent", "Child");
        exec.logClear();
        assertEquals(R, exec.tick(0.1f));
        assertLog(exec, exec.expect("TaskChild_0", "Tick"), "child 0 ticks");
        assertLog(exec, exec.expect("TaskChild_1", "Tick"), "child 1 ticks");
        assertActive(exec, "Root", "Parent", "Child");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskChild_0", "StateCompleted"), "child 0 completed");
        assertLog(exec, exec.expect("TaskChild_1", "StateCompleted"), "child 1 completed");
        exec.logClear();
        exec.stop();
    }
}
