package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG2;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG3;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG4;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG5;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.EvalA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStructA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStructB;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StopTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TaskB;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestCondData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code StateTreeTest.cpp}, ported ({@code ue-test-suite.md} §3.1).
 */
class StateTreeTest extends StateTreeTestBase {

    private static final StateTreeRunStatus RUNNING = StateTreeRunStatus.RUNNING;
    private static final StateTreeRunStatus SUCCEEDED = StateTreeRunStatus.SUCCEEDED;
    private static final StateTreeRunStatus FAILED = StateTreeRunStatus.FAILED;
    private static final StateTreeRunStatus STOPPED = StateTreeRunStatus.STOPPED;

    /** ST-01 {@code System.StateTree.MakeAndBakeStateTree}: compiles, a None-trigger transition included. */
    @Test
    void st01_makeAndBakeStateTree() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        StateTreeEditorNode<EvalA> evalA = data.addEvaluator(new EvalA());

        StateTreeEditorNode<TaskB> taskB1 = stateA.addTask(new TaskB());
        data.addPropertyBinding(evalA, "intA", taskB1, "intB");
        StateTreeEditorNode<CompareInt> intCond =
                stateA.addEnterCondition(new CompareInt(ComparisonOperator.LESS, false));
        intCond.<CompareInt.Data>getInstanceData().right = 2;
        data.addPropertyBinding(evalA, "intA", intCond, "left");
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);

        StateTreeEditorNode<TaskB> taskB2 = stateB.addTask(new TaskB());
        data.addPropertyBinding(evalA, "boolA", taskB2, "boolB");
        StateTreeEditorTransition trans = stateB.addTransition(TransitionTrigger.NONE, TransitionType.GOTO_STATE, root);
        StateTreeEditorNode<CompareFloat> transFloatCond =
                trans.addCondition(new CompareFloat(ComparisonOperator.LESS, false));
        transFloatCond.<CompareFloat.Data>getInstanceData().right = 13.0;
        data.addPropertyBinding(evalA, "floatA", transFloatCond, "left");
        stateB.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        StateTree tree = compile(data);
        assertTrue(tree.isReadyToRun());
    }

    /** ST-02 {@code System.StateTree.Empty}. */
    @Test
    void st02_empty() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        exec.logClear();
        assertEquals(SUCCEEDED, exec.tick(0.1f));
        exec.logClear();
        exec.stop();
    }

    /** ST-03 {@code System.StateTree.Sequence}. */
    @Test
    void st03_sequence() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        state1.addTask(new Stand("Task1"));
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        state2.addTask(new Stand("Task2"));
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task1", "EnterState"), "Task1 enters");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "Start does not tick");
        exec.logClear();
        StateTreeRunStatus status = exec.tick(0.1f);
        assertLog(exec, exec.expect("Task1", "Tick").then("Task1", "ExitState"), "Task1 ticks then exits");
        assertLog(exec, exec.expect("Task2", "EnterState"), "Task2 enters");
        assertNoLog(exec, exec.expect("Task2", "Tick"), "Task2 not ticked on entry");
        assertEquals(RUNNING, status);
        exec.logClear();
        status = exec.tick(0.1f);
        assertLog(exec, exec.expect("Task2", "Tick").then("Task2", "ExitState"), "Task2 ticks then exits");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "Task1 gone");
        assertEquals(SUCCEEDED, status);
        exec.logClear();
        exec.tick(0.1f);
        assertNoLog(exec, exec.expect("Task1", "Tick"), "finished tree");
        assertNoLog(exec, exec.expect("Task2", "Tick"), "finished tree");
        exec.logClear();
        exec.stop();
    }

    /** ST-04 {@code System.StateTree.Select}. */
    @Test
    void st04_select() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state1A = state1.addChildState("State1A");
        root.addTask(new Stand("TaskRoot")).getNode().ticksToCompletion = 3;
        state1.addTask(new Stand("Task1")).getNode().ticksToCompletion = 3;
        state1A.addTask(new Stand("Task1A")).getNode().ticksToCompletion = 2;
        state1A.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state1);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertLog(exec, exec.expect("TaskRoot", "EnterState"), "root enters");
        assertLog(exec, exec.expect("Task1", "EnterState"), "1 enters");
        assertLog(exec, exec.expect("Task1A", "EnterState"), "1A enters");
        assertNoLog(exec, exec.expect("TaskRoot", "Tick"), "no tick");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "no tick");
        assertNoLog(exec, exec.expect("Task1A", "Tick"), "no tick");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskRoot", "Tick").then("Task1", "Tick").then("Task1A", "Tick"), "root to leaf");
        for (String task : new String[] {"TaskRoot", "Task1", "Task1A"}) {
            assertNoLog(exec, exec.expect(task, "EnterState"), task + " no enter");
            assertNoLog(exec, exec.expect(task, "ExitState"), task + " no exit");
        }
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertNoLog(exec, exec.expect("TaskRoot", "EnterState"), "root untouched");
        assertLog(
                exec,
                exec.expect("Task1", "Tick").then("Task1", "ExitState").then("Task1", "EnterState"),
                "1 reselected");
        assertLog(
                exec,
                exec.expect("Task1A", "Tick").then("Task1A", "ExitState").then("Task1A", "EnterState"),
                "1A reselected");
        assertEquals(RUNNING, status);
        exec.logClear();
        exec.stop();
    }

    /** ST-05 {@code System.StateTree.FailEnterState}. */
    @Test
    void st05_failEnterState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state1A = state1.addChildState("State1A");
        root.addTask(new Stand("TaskRoot"));
        state1.addTask(new Stand("Task1"));
        state1.addTask(new Stand("Task2")).getNode().enterStateResult = FAILED;
        state1.addTask(new Stand("Task3"));
        state1A.addTask(new Stand("Task1A"));
        state1A.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state1);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("TaskRoot", "EnterState"), "root enters");
        assertLog(exec, exec.expect("Task1", "EnterState"), "1 enters");
        assertLog(exec, exec.expect("Task2", "EnterState"), "2 enters");
        assertNoLog(exec, exec.expect("Task3", "EnterState"), "3 never enters");
        assertLog(
                exec,
                exec.expect("Task2", "StateCompleted")
                        .then("Task1", "StateCompleted")
                        .then("TaskRoot", "StateCompleted"),
                "completed in reverse");
        assertNoLog(exec, exec.expect("Task3", "StateCompleted"), "3 never entered");
        assertEquals(FAILED, exec.getLastTickStatus());
        exec.logClear();

        exec.tick(0.01f);
        assertLog(exec, exec.expect("TaskRoot", "Tick"), "root ticks");
        assertLog(exec, exec.expect("Task1", "Tick"), "1 ticks");
        assertNoLog(exec, exec.expect("Task2", "Tick"), "2 completed");
        assertNoLog(exec, exec.expect("Task3", "Tick"), "3 did not enter");
        assertNoLog(exec, exec.expect("Task3", "ExitState"), "3 did not enter");
        exec.logClear();

        StateTreeRunStatus status = exec.stop();
        assertNoLog(exec, exec.expect("Task1", "StateCompleted"), "no completion on stop");
        assertNoLog(exec, exec.expect("Task2", "StateCompleted"), "no completion on stop");
        assertNoLog(exec, exec.expect("Task3", "StateCompleted"), "no completion on stop");
        assertNoLog(exec, exec.expect("TaskRoot", "StateCompleted"), "no completion on stop");
        assertLog(exec, exec.expect("TaskRoot", "ExitState"), "root exits");
        assertLog(exec, exec.expect("Task1", "ExitState"), "1 exits");
        assertLog(exec, exec.expect("Task2", "ExitState"), "2 exits");
        assertNoLog(exec, exec.expect("Task3", "ExitState"), "3 never entered");
        assertEquals(STOPPED, status);
        exec.logClear();
    }

    /** ST-06 {@code System.StateTree.Restart}. */
    @Test
    void st06_restart() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        state1.addTask(new Stand("Task1")).getNode().ticksToCompletion = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertLog(exec, exec.expect("Task1", "EnterState"), "enters");
        assertEquals(RUNNING, exec.getLastTickStatus(), "StateTree exec status should be running");
        assertEquals(RUNNING, status);
        exec.logClear();
        status = exec.tick(0.1f);
        assertEquals(RUNNING, exec.getLastTickStatus(), "StateTree exec status should be running");
        assertEquals(RUNNING, status);
        exec.logClear();
        status = exec.start();
        assertLog(exec, exec.expect("Task1", "ExitState"), "restart exits");
        assertLog(exec, exec.expect("Task1", "EnterState"), "restart enters");
        assertEquals(RUNNING, exec.getLastTickStatus(), "StateTree exec status should be running");
        assertEquals(RUNNING, status);
        exec.logClear();
        exec.stop();
    }

    /**
     * ST-11 {@code System.StateTree.SharedInstanceData}: a hundred runs of one tree on worker threads; the enter condition is
     * evaluated once per Start and not again by a Tick that changes nothing.
     */
    @Test
    void st11_sharedInstanceData() throws Exception {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addTask(new Stand("Task")).getNode().ticksToCompletion = 2;
        root.addEnterCondition(new TestCond());
        StateTree tree = compile(data);

        TestCondData.GLOBAL_COUNTER.set(0);
        int concurrent = 100;
        List<StateTreeInstanceData> instances = new ArrayList<>();
        for (int i = 0; i < concurrent; i++) {
            instances.add(new StateTreeInstanceData());
        }
        boolean allValid = true;
        for (StateTreeInstanceData instance : instances) {
            allValid &= new TestContext(tree, instance).isValid();
        }
        assertTrue(allValid, "All StateTree contexts should init");
        assertEquals(0, TestCondData.GLOBAL_COUNTER.get(), "Init, nothing should access the shared data");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            assertEquals(
                    concurrent,
                    runParallel(pool, tree, instances, exec -> exec.start() == RUNNING),
                    "running after Start");
            assertEquals(concurrent, TestCondData.GLOBAL_COUNTER.get(), "equal context count after Start");
            assertEquals(
                    concurrent,
                    runParallel(pool, tree, instances, exec -> exec.tick(0.1f) == RUNNING),
                    "running after Tick");
            assertEquals(concurrent, TestCondData.GLOBAL_COUNTER.get(), "should not recreate the data");
            runParallel(pool, tree, instances, exec -> {
                exec.stop();
                return true;
            });
        } finally {
            pool.shutdown();
        }
    }

    private interface ExecStep {
        boolean run(TestContext exec);
    }

    /** Unreal's {@code ParallelForWithTaskContext}: a new context per run, on worker threads; how many said true. */
    private static int runParallel(
            ExecutorService pool, StateTree tree, List<StateTreeInstanceData> instances, ExecStep step)
            throws Exception {
        List<Future<Boolean>> results = new ArrayList<>();
        for (StateTreeInstanceData instance : instances) {
            results.add(pool.submit(() -> step.run(new TestContext(tree, instance))));
        }
        int count = 0;
        for (Future<Boolean> result : results) {
            count += result.get() ? 1 : 0;
        }
        return count;
    }

    /** ST-12 {@code System.StateTree.LastConditionWithIndent}. */
    @Test
    void st12_lastConditionWithIndent() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        state1.addTask(new Stand("Task1"));
        state1.addEnterCondition(new TestCond());
        state1.addEnterCondition(new TestCond()).expressionIndent = 1;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task1", "EnterState"), "enters");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "no tick on start");
        exec.logClear();
        StateTreeRunStatus status = exec.tick(0.1f);
        assertLog(exec, exec.expect("Task1", "Tick").then("Task1", "ExitState"), "ticks then exits");
        assertEquals(SUCCEEDED, status);
        exec.logClear();
        exec.tick(0.1f);
        assertNoLog(exec, exec.expect("Task1", "Tick"), "finished");
        exec.logClear();
        exec.stop();
    }

    /** ST-13 {@code System.StateTree.StateRequiringEvent}. */
    @Test
    void st13_stateRequiringEvent() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        stateA.hasRequiredEventToEnter = true;
        stateA.requiredEventToEnter.tag = TAG2;
        stateA.addTask(new Stand("TaskA"));
        StateTreeEditorState stateB = root.addChildState("B");
        stateB.hasRequiredEventToEnter = true;
        stateB.requiredEventToEnter.payloadStruct = PropertyStructB.class;
        stateB.addTask(new Stand("TaskB"));
        StateTreeEditorState stateC = root.addChildState("C");
        stateC.hasRequiredEventToEnter = true;
        stateC.requiredEventToEnter.tag = TAG1;
        stateC.requiredEventToEnter.payloadStruct = PropertyStructB.class;
        stateC.addTask(new Stand("TaskC"));
        StateTreeEditorState stateD = root.addChildState("D");
        stateD.hasRequiredEventToEnter = true;
        stateD.requiredEventToEnter.tag = TAG2;
        stateD.requiredEventToEnter.payloadStruct = PropertyStructA.class;
        stateD.addTask(new Stand("TaskD"));
        StateTreeEditorState stateE = root.addChildState("E");
        stateE.hasRequiredEventToEnter = true;
        stateE.requiredEventToEnter.tag = TAG1;
        stateE.requiredEventToEnter.payloadStruct = PropertyStructA.class;
        stateE.addTask(new Stand("TaskE"));
        StateTreeEditorState initial = root.addChildState("Initial");
        initial.addTask(new Stand("TaskInitial"));
        initial.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, root);

        StateTree tree = compile(data);
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertTrue(exec.isValid());
            exec.start();
            assertLog(exec, exec.expect("TaskInitial", "EnterState"), "initial");
            exec.logClear();
            exec.sendEvent(TAG1, new PropertyStructA(), "");
            exec.tick(0.1f);
            assertOnlyEEntered(exec);
            exec.logClear();
            exec.stop();
        }
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertTrue(exec.isValid());
            exec.start();
            assertLog(exec, exec.expect("TaskInitial", "EnterState"), "initial");
            exec.logClear();
            StateTreeWeakExecutionContext weak = exec.makeWeakExecutionContext();
            weak.sendEvent(TAG1, new PropertyStructA(), "");
            exec.tick(0.1f);
            assertOnlyEEntered(exec);
            exec.logClear();
            exec.stop();
        }
        {
            StateTreeWeakExecutionContext weak;
            {
                TestContext exec = new TestContext(tree, instanceData);
                assertTrue(exec.isValid());
                exec.start();
                assertLog(exec, exec.expect("TaskInitial", "EnterState"), "initial");
                exec.logClear();
                weak = exec.makeWeakExecutionContext();
            }
            weak.sendEvent(TAG1, new PropertyStructA(), "");
            TestContext exec = new TestContext(tree, instanceData);
            exec.tick(0.1f);
            assertOnlyEEntered(exec);
            exec.logClear();
            exec.stop();
        }
    }

    private static void assertOnlyEEntered(TestContext exec) {
        assertNoLog(exec, exec.expect("TaskA", "EnterState"), "A requires another tag");
        assertNoLog(exec, exec.expect("TaskB", "EnterState"), "B requires another payload");
        assertNoLog(exec, exec.expect("TaskC", "EnterState"), "C: same tag, other payload");
        assertNoLog(exec, exec.expect("TaskD", "EnterState"), "D: same payload, other tag");
        assertLog(exec, exec.expect("TaskE", "EnterState"), "E matches");
    }

    /** ST-14 / ST-15: a task succeeding in EnterState during Start; the transition is taken by the next Tick. */
    private void startFirstStateSucceededImmediately(boolean noTick) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        Stand taskA = stateA.addTask(noTick ? new StandNoTick("TaskA") : new Stand("TaskA"))
                .getNode();
        taskA.enterStateResult = SUCCEEDED;
        stateA.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, stateB);
        stateB.addTask(noTick ? new StandNoTick("TaskB") : new Stand("TaskB"));

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "A");
        assertLog(exec, exec.expect("TaskA", "EnterState"), "A enters");
        assertLog(exec, exec.expect("TaskA", "StateCompleted"), "A completed immediately");
        assertFalse(exec.getNextScheduledTick().shouldSleep(), "should not sleep");
        exec.logClear();
        exec.tick(0.1f);
        assertActive(exec, "Root", "B");
        assertLog(exec, exec.expect("TaskA", "ExitState"), "A exits");
        assertLog(exec, exec.expect("TaskB", "EnterState"), "B enters");
        exec.logClear();
        exec.stop();
    }

    /** ST-14 {@code System.StateTree.Start.FirstStateSucceededImmediately}. */
    @Test
    void st14_startFirstStateSucceededImmediately() {
        startFirstStateSucceededImmediately(false);
    }

    /** ST-15 {@code System.StateTree.Start.FirstStateSucceededImmediatelyWithScheduledTick}. */
    @Test
    void st15_startFirstStateSucceededImmediatelyWithScheduledTick() {
        startFirstStateSucceededImmediately(true);
    }

    /** The tree of ST-16..ST-25 ({@code FStateTreeTest_Stop}). */
    private static final class StopTree16 {
        StateTreeRunStatus normalTaskStatus = SUCCEEDED;
        StateTreeRunStatus normalTaskEnterStatus = RUNNING;
        int normalTaskTicks = 1;
        StateTreeRunStatus globalTaskStatus = SUCCEEDED;
        StateTreeRunStatus globalTaskEnterStatus = RUNNING;
        int globalTaskTicks = 1;

        StateTree build() {
            StateTreeEditorData data = newEditorData();
            Stand global = data.addGlobalTask(new Stand("GlobalTask")).getNode();
            global.ticksToCompletion = globalTaskTicks;
            global.tickCompletionResult = globalTaskStatus;
            global.enterStateResult = globalTaskEnterStatus;
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState stateA = root.addChildState("A");
            Stand taskA = stateA.addTask(new Stand("TaskA")).getNode();
            taskA.ticksToCompletion = normalTaskTicks;
            taskA.tickCompletionResult = normalTaskStatus;
            taskA.enterStateResult = normalTaskEnterStatus;
            stateA.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
            stateA.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
            return compile(data);
        }

        /** {@code FStateTreeTest_Stop::InstantTest}. */
        void run(StateTreeRunStatus expectedAfterTick, String expectedExit) {
            TestContext exec = new TestContext(build(), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            assertEquals(RUNNING, exec.start());
            assertLog(exec, exec.expect("GlobalTask", "EnterState"), "global enters");
            assertLog(exec, exec.expect("TaskA", "EnterState"), "A enters");
            exec.logClear();
            assertEquals(expectedAfterTick, exec.tick(0.1f));
            assertLog(exec, exec.expect("GlobalTask", expectedExit), "global " + expectedExit);
            assertLog(exec, exec.expect("TaskA", expectedExit), "A " + expectedExit);
            exec.logClear();
            exec.stop();
        }
    }

    /** ST-16 {@code System.StateTree.Stop.NormalSucceeded}. */
    @Test
    void st16_stopNormalSucceeded() {
        StopTree16 t = new StopTree16();
        t.normalTaskStatus = SUCCEEDED;
        t.normalTaskTicks = 1;
        t.globalTaskTicks = 2;
        t.run(SUCCEEDED, "ExitSucceeded");
    }

    /** ST-17 {@code System.StateTree.Stop.NormalFailed}. */
    @Test
    void st17_stopNormalFailed() {
        StopTree16 t = new StopTree16();
        t.normalTaskStatus = FAILED;
        t.normalTaskTicks = 1;
        t.globalTaskTicks = 2;
        t.run(FAILED, "ExitFailed");
    }

    /** ST-18 {@code System.StateTree.Stop.GlobalSucceeded}. */
    @Test
    void st18_stopGlobalSucceeded() {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 2;
        t.globalTaskStatus = SUCCEEDED;
        t.globalTaskTicks = 1;
        t.run(SUCCEEDED, "ExitSucceeded");
    }

    /** ST-19 {@code System.StateTree.Stop.GlobalFailed}. */
    @Test
    void st19_stopGlobalFailed() {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 2;
        t.globalTaskStatus = FAILED;
        t.globalTaskTicks = 1;
        t.run(FAILED, "ExitFailed");
    }

    /** ST-20 / ST-21 ({@code FStateTreeTest_StopEnterNormal}). */
    private static void stopEnterNormal(StateTreeRunStatus enterStatus, String expectedExit) {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 2;
        t.globalTaskTicks = 2;
        t.normalTaskEnterStatus = enterStatus;
        TestContext exec = new TestContext(t.build(), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertEquals(enterStatus, exec.getLastTickStatus());
        assertEquals(enterStatus, exec.tick(0.1f));
        assertLog(exec, exec.expect("GlobalTask", expectedExit), "global " + expectedExit);
        assertLog(exec, exec.expect("TaskA", "EnterState"), "A entered at Start");
        assertLog(exec, exec.expect("TaskA", expectedExit), "A " + expectedExit);
        exec.stop();
    }

    /** ST-20 {@code System.StateTree.Stop.NormalEnterSucceeded}. */
    @Test
    void st20_stopNormalEnterSucceeded() {
        stopEnterNormal(SUCCEEDED, "ExitSucceeded");
    }

    /** ST-21 {@code System.StateTree.Stop.NormalEnterFailed}. */
    @Test
    void st21_stopNormalEnterFailed() {
        stopEnterNormal(FAILED, "ExitFailed");
    }

    /** ST-22 / ST-23 ({@code FStateTreeTest_StopEnterGlobal}). */
    private static void stopEnterGlobal(StateTreeRunStatus enterStatus, String expectedExit) {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 2;
        t.globalTaskTicks = 2;
        t.globalTaskEnterStatus = enterStatus;
        TestContext exec = new TestContext(t.build(), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(enterStatus, exec.start());
        assertLog(exec, exec.expect("GlobalTask", expectedExit), "global " + expectedExit);
        assertNoLog(exec, exec.expect("TaskA", "EnterState"), "A never runs");
        assertNoLog(exec, exec.expect("TaskA", expectedExit), "A never runs");
        exec.logClear();
        exec.stop();
    }

    /** ST-22 {@code System.StateTree.Stop.GlobalEnterSucceeded}. */
    @Test
    void st22_stopGlobalEnterSucceeded() {
        stopEnterGlobal(SUCCEEDED, "ExitSucceeded");
    }

    /** ST-23 {@code System.StateTree.Stop.GlobalEnterFailed}. */
    @Test
    void st23_stopGlobalEnterFailed() {
        stopEnterGlobal(FAILED, "ExitFailed");
    }

    /** ST-24 / ST-25 ({@code FStateTreeTest_Stop_ExternalStop::InstantTest}). */
    private static void externalStop(
            StopTree16 t,
            StateTreeRunStatus expectedAfterTick,
            StateTreeRunStatus expectedAfterStop,
            String expectedExit) {
        TestContext exec = new TestContext(t.build(), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("GlobalTask", "EnterState"), "global enters");
        assertLog(exec, exec.expect("TaskA", "EnterState"), "A enters");
        exec.logClear();
        assertEquals(expectedAfterTick, exec.tick(0.1f));
        exec.logClear();
        assertEquals(expectedAfterStop, exec.stop(STOPPED));
        if (!expectedExit.isEmpty()) {
            assertLog(exec, exec.expect("GlobalTask", expectedExit), "global " + expectedExit);
            assertLog(exec, exec.expect("TaskA", expectedExit), "A " + expectedExit);
        }
    }

    /** ST-24 {@code System.StateTree.Stop.ExternalStop}. */
    @Test
    void st24_stopExternalStop() {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 2;
        t.globalTaskTicks = 2;
        externalStop(t, RUNNING, STOPPED, "ExitStopped");
    }

    /** ST-25 {@code System.StateTree.Stop.AlreadyStopped}. */
    @Test
    void st25_stopAlreadyStopped() {
        StopTree16 t = new StopTree16();
        t.normalTaskTicks = 1;
        t.normalTaskStatus = SUCCEEDED;
        t.globalTaskTicks = 2;
        externalStop(t, SUCCEEDED, SUCCEEDED, "");
    }

    /** The tree of ST-26..ST-31 ({@code FStateTreeTest_DeferredStop}). */
    private static TestContext deferredStopTree(UpdatePhase globalTaskPhase, UpdatePhase taskPhase) {
        StateTreeEditorData data = newEditorData();
        data.addGlobalTask(new StopTree("GlobalTask")).getNode().phase = globalTaskPhase;
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        stateA.addTask(new StopTree("Task")).getNode().phase = taskPhase;
        stateA.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        stateA.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        return exec;
    }

    /** ST-26 {@code System.StateTree.DeferredStop.EnterGlobalTask}. */
    @Test
    void st26_deferredStopEnterGlobalTask() {
        TestContext exec = deferredStopTree(UpdatePhase.ENTER_STATES, UpdatePhase.UNSET);
        assertEquals(STOPPED, exec.start());
        exec.stop();
    }

    /** ST-27 {@code System.StateTree.DeferredStop.TickGlobalTask}. */
    @Test
    void st27_deferredStopTickGlobalTask() {
        TestContext exec = deferredStopTree(UpdatePhase.TICK_STATE_TREE, UpdatePhase.UNSET);
        assertEquals(RUNNING, exec.start());
        assertEquals(STOPPED, exec.tick(0.1f));
        exec.stop();
    }

    /** ST-28 {@code System.StateTree.DeferredStop.ExitGlobalTask}. */
    @Test
    void st28_deferredStopExitGlobalTask() {
        TestContext exec = deferredStopTree(UpdatePhase.EXIT_STATES, UpdatePhase.UNSET);
        assertEquals(RUNNING, exec.start());
        assertEquals(RUNNING, exec.tick(0.1f));
        assertEquals(STOPPED, exec.stop());
    }

    /** ST-29 {@code System.StateTree.DeferredStop.EnterTask}. */
    @Test
    void st29_deferredStopEnterTask() {
        TestContext exec = deferredStopTree(UpdatePhase.UNSET, UpdatePhase.ENTER_STATES);
        assertEquals(STOPPED, exec.start());
        exec.stop();
    }

    /** ST-30 {@code System.StateTree.DeferredStop.TickTask}. */
    @Test
    void st30_deferredStopTickTask() {
        TestContext exec = deferredStopTree(UpdatePhase.UNSET, UpdatePhase.TICK_STATE_TREE);
        assertEquals(RUNNING, exec.start());
        assertEquals(STOPPED, exec.tick(0.1f));
        exec.stop();
    }

    /** ST-31 {@code System.StateTree.DeferredStop.ExitTask}. */
    @Test
    void st31_deferredStopExitTask() {
        TestContext exec = deferredStopTree(UpdatePhase.UNSET, UpdatePhase.EXIT_STATES);
        assertEquals(RUNNING, exec.start());
        assertEquals(RUNNING, exec.tick(0.1f));
        assertEquals(STOPPED, exec.stop());
    }

    /** ST-32 {@code System.StateTree.FinishTask}. */
    @Test
    void st32_finishTask() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState rootA = data.addSubTree("RootA");
        StateTreeEditorState stateA = rootA.addChildState("StateA");
        StateTreeEditorState stateB = rootA.addChildState("StateB");
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        stateB.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateA);
        stateB.addEnterCondition(new TestCond(false));
        StateTreeEditorNode<PrintValue> taskA = stateA.addTask(new PrintValue("StateATaskA"));
        taskA.<PrintValueData>getInstanceData().value = 101;
        taskA.getNode().customTickFunc = (context, task) -> {
            context.finishTask(task, FinishTaskType.SUCCEEDED);
            context.getInstanceData(task, PrintValueData.class).value++;
        };
        // one finish
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            StateTreeRunStatus status = exec.start();
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            exec.logClear();
            status = exec.tick(0.1f);
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            assertLog(
                    exec,
                    exec.expect("StateATaskA", "Tick101")
                            .then("StateATaskA", "Exitstate102")
                            .then("StateATaskA", "EnterState101"),
                    "finish, fail to enter B, reselect A");
            exec.logClear();
            exec.stop();
        }
        // two finish
        taskA.getNode().customTickFunc = (context, task) -> {
            context.finishTask(task, FinishTaskType.SUCCEEDED);
            context.finishTask(task, FinishTaskType.SUCCEEDED);
            context.getInstanceData(task, PrintValueData.class).value++;
        };
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            StateTreeRunStatus status = exec.start();
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            exec.logClear();
            status = exec.tick(0.1f);
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            assertLog(
                    exec,
                    exec.expect("StateATaskA", "Tick101")
                            .then("StateATaskA", "Exitstate102")
                            .then("StateATaskA", "EnterState101"),
                    "two finishes act as one");
            exec.logClear();
            exec.stop();
        }
        // finish in exit state
        taskA.getNode().customTickFunc = (context, task) -> {
            context.finishTask(task, FinishTaskType.SUCCEEDED);
            context.getInstanceData(task, PrintValueData.class).value++;
        };
        taskA.getNode().customExitStateFunc = (context, task) -> {
            context.finishTask(task, FinishTaskType.SUCCEEDED);
            context.getInstanceData(task, PrintValueData.class).value++;
        };
        {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            StateTreeRunStatus status = exec.start();
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            exec.logClear();
            status = exec.tick(0.1f);
            assertActive(exec, "RootA", "StateA");
            assertEquals(RUNNING, status);
            assertLog(
                    exec,
                    exec.expect("StateATaskA", "Tick101")
                            .then("StateATaskA", "ExitState102")
                            .then("StateATaskA", "EnterState101"),
                    "finish in exit");
            assertNoLog(exec, exec.expect("StateATaskA", "ExitState103"), "no second exit");
            exec.logClear();
            exec.stop();
        }
    }

    /**
     * ST-33 {@code System.StateTree.NestedOverride}: a tagged Linked Asset state runs the override for its tag
     * — an asset of other parameters too; one item of another schema class turns the whole table down, with one error, and
     * the state runs its own asset.
     */
    @Test
    void st33_nestedOverride() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("Int", int.class);
        data2.addSubTree("Root2").addTask(new Stand("TaskRoot2"));
        assets.compile("tree2", data2);
        StateTreeEditorData data3 = newEditorData();
        data3.rootParameters.add("Float", float.class); // different parameters
        StateTreeEditorState root3 = data3.addSubTree("Root3");
        root3.addTask(new Stand("TaskRoot3"));
        StateTree tree3 = assets.compile("tree3", data3);
        // the wrong asset: another schema class
        StateTreeEditorData data4 = new StateTreeEditorData();
        data4.schema = new StateTreeTestSupport.TestSchema2();
        data4.rootParameters.add("Float", float.class);
        data4.addSubTree("Root4");
        // as Unreal's: on Root3, compiled already — it changes nothing
        root3.addTask(new Stand("TaskRoot4"));
        StateTree tree4 = assets.compile("tree4", data4);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        data.rootParameters.add("Int", int.class);
        StateTreeEditorState stateA = data.addSubTree("Root1").addChildState("A1");
        stateA.type = StateType.LINKED_ASSET;
        stateA.tag = TAG1;
        StateTreeEditorOps.setLinkedStateAsset(data, stateA, "tree2");
        StateTree tree = assets.compile("tree1", data);

        // without overrides
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid(), "StateTree should init");
        assertEquals(RUNNING, exec.start(), "Start should complete with Running");
        assertLog(exec, exec.expect("TaskRoot2", "EnterState"), "StateTree should enter TaskRoot2");
        exec.stop();

        // with overrides
        StateTreeReferenceOverrides overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(TAG1, StateTreeReference.of(tree3));
        exec = new TestContext(tree, new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides);
        assertTrue(exec.isValid(), "StateTree should init");
        assertEquals(RUNNING, exec.start(), "Start should complete with Running");
        assertLog(exec, exec.expect("TaskRoot3", "EnterState"), "StateTree should enter TaskRoot3");
        assertNoLog(exec, exec.expect("TaskRoot2", "EnterState"), "StateTree should not enter TaskRoot2");
        exec.stop();

        // with wrong overrides
        overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(TAG1, StateTreeReference.of(tree3));
        overrides.addOverride(TAG2, StateTreeReference.of(tree4));
        exec = new TestContext(tree, new StateTreeInstanceData());
        expectError("their schemas don't match", 1);
        exec.setLinkedStateTreeOverrides(overrides);
        assertEquals(1, exec.captured.errors.size(), "the error met as the overrides are set");
        assertTrue(exec.isValid(), "StateTree should init");
        assertEquals(RUNNING, exec.start(), "Start should complete with Running");
        assertLog(exec, exec.expect("TaskRoot2", "EnterState"), "StateTree should enter TaskRoot2");
        assertNoLog(exec, exec.expect("TaskRoot3", "EnterState"), "StateTree should not enter TaskRoot3");
        exec.stop();
    }

    /** ST-35 {@code System.StateTree.Reentrant}: three contexts over one run. */
    @Test
    void st35_reentrant() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root1 = data.addSubTree("Tree1Root");
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        StateTreeEditorState state2 = state1.addChildState("Tree1State2");
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state1);
        StateTreeEditorNode<PrintValue> task1 = state1.addTask(new PrintValue("Tree1State1Task1"));
        task1.<PrintValueData>getInstanceData().value = 101;
        task1.<PrintValueData>getInstanceData().tickRunStatus = RUNNING;
        StateTreeEditorNode<PrintValue> task2 = state2.addTask(new PrintValue("Tree1State2Task1"));
        task2.<PrintValueData>getInstanceData().value = 201;
        task2.<PrintValueData>getInstanceData().tickRunStatus = SUCCEEDED;
        StateTree tree = compile(data);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertTrue(exec.isValid());
            StateTreeRunStatus status = exec.start();
            assertActive(exec, "Tree1Root", "Tree1State1", "Tree1State2");
            assertEquals(RUNNING, status);
        }
        {
            TestContext exec = new TestContext(tree, instanceData);
            List<StateTreeExecutionState.ActiveStateRef> before =
                    instanceData.executionState().activeStatePath();
            StateTreeRunStatus status = exec.tick(0.1f);
            assertActive(exec, "Tree1Root", "Tree1State1", "Tree1State2");
            assertEquals(RUNNING, status);
            assertLog(
                    exec,
                    exec.expect("Tree1State1Task1", "Tick101")
                            .then("Tree1State2Task1", "Tick201")
                            .then("Tree1State2Task1", "ExitState201")
                            .then("Tree1State2Task1", "ExitState=Changed")
                            .then("Tree1State1Task1", "ExitState101")
                            .then("Tree1State1Task1", "ExitState=Sustained")
                            .then("Tree1State1Task1", "EnterState101")
                            .then("Tree1State1Task1", "EnterState=Sustained")
                            .then("Tree1State2Task1", "EnterState201")
                            .then("Tree1State2Task1", "EnterState=Changed"),
                    "exit leaf to parent, enter parent to leaf");
            List<StateTreeExecutionState.ActiveStateRef> after =
                    instanceData.executionState().activeStatePath();
            assertEquals(before.size(), after.size());
            assertEquals(3, after.size());
            assertEquals(before.get(0), after.get(0));
            assertEquals(before.get(1), after.get(1));
            assertNotEquals(before.get(2), after.get(2));
        }
        new TestContext(tree, instanceData).stop();
    }

    /** ST-36 {@code System.StateTree.OverrideStartState}. */
    @Test
    void st36_overrideStartState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root1 = data.addSubTree("Root1");
        root1.addChildState("Child1");
        StateTreeEditorState child2 = root1.addChildState("Child2");
        child2.tag = TAG1;
        child2.addChildState("Child3").tag = TAG2;
        StateTreeEditorState subtree1 = root1.addChildState("Subtree1", StateType.SUBTREE);
        subtree1.tag = TAG3;
        StateTreeEditorState root2 = data.addSubTree("Root2");
        root2.tag = TAG4;
        root2.addChildState("Child4");
        StateTreeEditorState root4 = data.addSubTree("Root4");
        root4.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        StateTreeEditorState child6 = root4.addChildState("Child6");
        child6.tag = TAG5;
        child6.addConsideration(new Constant()).<Constant.Data>getInstanceData().constant = 0.5f;
        StateTreeEditorState child7 = root4.addChildState("Child7");
        child7.addConsideration(new Constant()).<Constant.Data>getInstanceData().constant = 1.0f;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root1", "Child1");
        exec.logClear();
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(TAG1, true)));
        assertActive(exec, "Root1", "Child2", "Child3");
        exec.logClear();
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(TAG2, true)));
        assertActive(exec, "Root1", "Child2", "Child3");
        exec.logClear();
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(TAG3, true)));
        assertActive(exec, "Subtree1");
        exec.logClear();
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(TAG4, true)));
        assertActive(exec, "Root2", "Child4");
        exec.logClear();
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(TAG5, true)));
        assertActive(exec, "Root4", "Child6");
        exec.logClear();
        exec.stop();
    }

    // ---- Linked → Subtree (doc 52 §4.19, 52-research/ue-linked-states.md) ----

    /** Unreal's {@code State.Type = Linked; State.SetLinkedState(Subtree.GetLinkToState())}. */
    private static void link(StateTreeEditorData data, StateTreeEditorState state, StateTreeEditorState subtree) {
        state.type = StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data, state, StateTreeStateLink.to(subtree));
    }

    /**
     * ST-07 {@code System.StateTree.SubTree.ActiveTasks}: a transition inside the subtree's frame; Succeeded from it completes
     * the Linked state, whose own completion transition runs in the same tick; then the whole tree succeeds.
     */
    @Test
    void st07_subTreeActiveTasks() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        StateTreeEditorState state3 = root.addChildState("State3", StateType.SUBTREE);
        StateTreeEditorState state3A = state3.addChildState("State3A");
        StateTreeEditorState state3B = state3.addChildState("State3B");
        link(data, state1, state3);
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        state2.addTask(new Stand("Task2"));
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        state3A.addTask(new Stand("Task3A"));
        state3A.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state3B);
        state3B.addTask(new Stand("Task3B"));
        state3B.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertActive(exec, "Root", "State1", "State3", "State3A");
        assertNoLog(exec, exec.expect("Task2", "EnterState"), "State2 not entered");
        assertLog(exec, exec.expect("Task3A", "EnterState"), "the subtree's first state entered");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "Root", "State1", "State3", "State3B");
        assertLog(exec, exec.expect("Task3B", "EnterState"), "a transition within the subtree");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "Root", "State2");
        assertLog(
                exec,
                exec.expect("Task2", "EnterState"),
                "the subtree completed State1: its own transition, this tick");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertEquals(SUCCEEDED, status, "the whole tree completes");
        exec.logClear();
        exec.stop();
    }

    /**
     * ST-08 {@code System.StateTree.SubTree.NoActiveTasks}: no task enabled anywhere completes the last frame's leaf; its
     * transition to another top state leaves the subtree's frame and the parent's; the root is selected again.
     */
    @Test
    void st08_subTreeNoActiveTasks() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState rootA = data.addSubTree("RootA");
        StateTreeEditorState stateA = rootA.addChildState("StateA");
        StateTreeEditorState stateB = rootA.addChildState("StateB");
        StateTreeEditorState rootB = data.addSubTree("RootB");
        StateTreeEditorState subTree = data.addSubTree("SubTree");
        subTree.type = StateType.SUBTREE;
        Stand disabled = new Stand("DisabledTask");
        disabled.taskEnabled = false;
        subTree.addTask(disabled);
        StateTreeEditorState stateC = subTree.addChildState("StateC");
        link(data, stateA, subTree);
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        rootB.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        subTree.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        stateC.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, rootB);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertActive(exec, "RootA", "StateA", "SubTree", "StateC");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "RootB");
        assertEquals(
                RUNNING, status, "from the subtree's frame: the parent frame and the disabled task are not looked at");
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "RootA", "StateB");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "RootA", "StateA", "SubTree", "StateC");
        assertEquals(RUNNING, status);
        exec.logClear();
        exec.stop();
    }

    /**
     * ST-09 {@code System.StateTree.SubTree.Condition}: an enter condition bound to a task of the subtree's root, not active
     * yet while selecting, is forced false with one warning; a completion with no transition in the subtree climbs into the
     * parent frame; the Linked state chosen again keeps the subtree's root and its task's data.
     */
    @Test
    void st09_subTreeCondition() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState subTree = root.addChildState("SubTree", StateType.SUBTREE);
        Stand subTaskNode = new Stand("SubTask");
        subTaskNode.ticksToCompletion = 100;
        StateTreeEditorNode<Stand> subTask = subTree.addTask(subTaskNode);
        StateTreeEditorState state1 = subTree.addChildState("State1");
        Stand task1 = new Stand("Task1");
        state1.addTask(task1);
        StateTreeEditorNode<CompareInt> intCond1 =
                state1.addEnterCondition(new CompareInt(ComparisonOperator.GREATER, false));
        intCond1.<CompareInt.Data>getInstanceData().right = 0;
        data.addPropertyBinding(subTask, "currentTick", intCond1, "left");
        StateTreeEditorState state2 = subTree.addChildState("State2");
        state2.addTask(new Stand("Task2"));
        link(data, linked, subTree);
        linked.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, linked);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        expectWarning("Evaluation forced to false", 1);
        StateTreeRunStatus status = exec.start();
        assertActive(exec, "Root", "Linked", "SubTree", "State2");
        assertLog(exec, exec.expect("SubTask", "EnterState"), "the subtree's root task entered");
        assertLog(exec, exec.expect("Task2", "EnterState"), "the condition kept State1 out: State2");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "Root", "Linked", "SubTree", "State1");
        assertLog(exec, exec.expect("Task1", "EnterState"), "SubTask active now, ticked once: State1");
        // not in Unreal's test: the Linked state kept keeps its subtree's frame, so the subtree's root is kept too
        assertLog(exec, exec.expect("SubTask", "EnterState=Sustained"), "the subtree's frame kept: its root sustained");
        assertEquals(RUNNING, status);
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-14 {@code System.StateTree.LinkedAsset.EventTransitionInParentTree} with a Linked state where Unreal's has a Linked
     * Asset one — the same pass: the subtree's Critical Succeeded beats the Linked state's event transition, completes it,
     * and the pass run again from its frame still sees the event — the events go at the end of the phase, not of the
     * subtree's pass — and only the frame above's transitions are looked at again.
     */
    @Test
    void lk14_eventTransitionInParentTreeLinked() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        StateTreeEditorState subtreeRoot = data.addSubTree("SubtreeRoot", StateType.SUBTREE);
        subtreeRoot.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED).priority =
                StateTreeTypes.TransitionPriority.CRITICAL;
        link(data, state1, subtreeRoot);
        state1.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, state2);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "State1", "SubtreeRoot");
        exec.logClear();
        exec.sendEvent(TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — the Linked half of LK-06: two subtrees linking each other compile (only a link to a
     * subtree it is inside is refused, {@code FStateTreeCompiler::CreateStateTransitions}); entering the second link would
     * enter a subtree the selection is in already, which is refused with one error each time, and the next state is tried.
     */
    @Test
    void linkedSubtreesThatLinkEachOtherAreRefusedAtRunTime() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState toA = root.addChildState("ToA");
        root.addChildState("Fallback").addTask(new StandNoTick("FallbackTask"));
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        StateTreeEditorState toB = subtreeA.addChildState("ToB");
        StateTreeEditorState subtreeB = data.addSubTree("SubtreeB", StateType.SUBTREE);
        StateTreeEditorState backToA = subtreeB.addChildState("BackToA");
        link(data, toA, subtreeA);
        link(data, toB, subtreeB);
        link(data, backToA, subtreeA);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        expectError("Trying to recursively enter subtree", 1);
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Fallback");
        assertLog(exec, exec.expect("FallbackTask", "EnterState"), "the next state, once the loop was refused");
        assertEquals(
                1,
                instanceData.executionState().activeFrames().size(),
                "the refused subtrees' frames left the selection: Fallback is in the root's");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.26 with a frame already running: the guard looks at every frame of the selection, the
     * ones kept from the active path too — from inside the subtree it links to, a link back to it is refused with one error
     * and the transition goes nowhere.
     */
    @Test
    void aLinkBackIntoASubtreeTheTreeIsRunningIsRefused() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState toA = root.addChildState("ToA");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        StateTreeEditorState toB = subtreeA.addChildState("ToB");
        StateTreeEditorState subtreeB = data.addSubTree("SubtreeB", StateType.SUBTREE);
        StateTreeEditorState idle = subtreeB.addChildState("Idle");
        idle.addTask(new StandNoTick("IdleTask"));
        StateTreeEditorState backToA = subtreeB.addChildState("BackToA");
        idle.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, backToA);
        link(data, toA, subtreeA);
        link(data, toB, subtreeB);
        link(data, backToA, subtreeA);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "ToA", "SubtreeA", "ToB", "SubtreeB", "Idle");
        exec.logClear();
        expectError("Trying to recursively enter subtree", 1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "ToA", "SubtreeA", "ToB", "SubtreeB", "Idle");
        assertNoLog(exec, exec.expect("IdleTask", "ExitState"), "the transition went nowhere");
        assertEquals(3, instanceData.executionState().activeFrames().size());
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code TriggerTransitions}: Succeeded or Failed from a subtree completes its Linked state
     * with that status — its On State Succeeded or On State Failed is taken — and what is left then is left with it as the
     * run's status (L.18), whatever the tick said: a leaf whose task succeeded but which fails its subtree leaves Failed.
     */
    @Test
    void aSubtreesSucceededOrFailedCompletesItsLinkedStateWithThatStatus() {
        subtreeCompletes(SUCCEEDED, TransitionType.SUCCEEDED, "Win", "ExitSucceeded");
        subtreeCompletes(FAILED, TransitionType.SUCCEEDED, "Lose", "ExitFailed");
        subtreeCompletes(SUCCEEDED, TransitionType.FAILED, "Lose", "ExitFailed");
    }

    /** Root → Linked (→ Subtree → Leaf) · Win · Lose, the leaf's task finishing {@code taskResult}. */
    private void subtreeCompletes(
            StateTreeRunStatus taskResult, TransitionType leafSucceeded, String taken, String leafExit) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState win = root.addChildState("Win");
        win.addTask(new StandNoTick("WinTask"));
        StateTreeEditorState lose = root.addChildState("Lose");
        lose.addTask(new StandNoTick("LoseTask"));
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        StateTreeEditorState leaf = subtree.addChildState("Leaf");
        Stand leafTask = new Stand("LeafTask");
        leafTask.tickCompletionResult = taskResult;
        leaf.addTask(leafTask);
        leaf.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, leafSucceeded);
        leaf.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
        link(data, linked, subtree);
        linked.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, win);
        linked.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, lose);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Subtree", "Leaf");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", taken);
        assertLog(exec, exec.expect("LeafTask", leafExit), "the leaf left with the subtree's status");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code TriggerTransitions} the other way round from LK-14: the events of a phase a
     * subtree's completion ran again from the frame above go at the end of it — one nothing used is not there for the next
     * tick.
     */
    @Test
    void theEventsOfAPhaseASubtreeCompletedInGoAtItsEnd() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        state2.addTask(new StandNoTick("Task2"));
        StateTreeEditorState subtreeRoot = data.addSubTree("SubtreeRoot", StateType.SUBTREE);
        subtreeRoot.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED).priority =
                StateTreeTypes.TransitionPriority.CRITICAL;
        link(data, state1, subtreeRoot);
        state1.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, state2);
        state2.addTransition(TransitionTrigger.ON_EVENT, TAG2, TransitionType.GOTO_STATE, state1);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(TAG1);
        exec.sendEvent(TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        assertNoLog(exec, exec.expect("Task2", "ExitState"), "Tag2 went with the phase it was sent in");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SelectStateInternal_Linked}: a linked subtree's frame is not a global frame — the
     * tree's global tasks are the frame above's and tick once a tick, however many subtrees run below it.
     */
    @Test
    void aLinkedSubtreesFrameTicksNoGlobalsOfItsOwn() {
        StateTreeEditorData data = newEditorData();
        Stand global = new Stand("GlobalTask");
        global.ticksToCompletion = 100;
        data.addGlobalTask(global);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        StateTreeEditorState subtreeB = data.addSubTree("SubtreeB", StateType.SUBTREE);
        subtreeB.addTask(new StandNoTick("LeafTask"));
        link(data, root.addChildState("ToA"), subtreeA);
        link(data, subtreeA.addChildState("ToB"), subtreeB);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "ToA", "SubtreeA", "ToB", "SubtreeB");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertEquals(
                1,
                exec.testLog.items.stream()
                        .filter(item -> item.name().equals("GlobalTask")
                                && item.message().equals("Tick"))
                        .count(),
                "ticked once, by the root's frame" + exec.logDump());
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SelectState} with frames of a linked subtree (L.20): a transition from inside the
     * subtree to the Linked state itself keeps it, its subtree's frame and what is below, all Sustained; one to a state of
     * the frame above leaves the subtree's frame.
     */
    @Test
    void aTransitionFromInsideASubtreeToAStateAboveIt() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState other = root.addChildState("Other");
        other.addTask(new StandNoTick("OtherTask"));
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        StateTreeEditorState leaf = subtree.addChildState("Leaf");
        leaf.addTask(new StandNoTick("LeafTask"));
        leaf.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, other);
        leaf.addTransition(TransitionTrigger.ON_EVENT, TAG2, TransitionType.GOTO_STATE, linked);
        link(data, linked, subtree);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Subtree", "Leaf");
        StateTreeExecutionFrame subtreeFrame =
                instanceData.executionState().activeFrames().get(1);
        exec.logClear();

        exec.sendEvent(TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Subtree", "Leaf");
        assertLog(
                exec,
                exec.expect("LeafTask", "ExitState=Sustained").then("LeafTask", "EnterState=Sustained"),
                "to the Linked state: everything below it kept");
        assertTrue(instanceData.executionState().activeFrames().get(1) == subtreeFrame, "its frame kept");
        exec.logClear();

        exec.sendEvent(TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Other");
        assertLog(
                exec,
                exec.expect("LeafTask", "ExitState=Changed").then("OtherTask", "EnterState=Changed"),
                "to a state of the frame above: the subtree left");
        assertEquals(1, instanceData.executionState().activeFrames().size());
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code UStateTree::PatchBindings}: a Linked state's parameters must be its subtree's, the
     * same struct — the same properties under the same ids; a tree whose subtree's parameters changed since does not link,
     * and so does not run, until its Linked states follow them again.
     */
    @Test
    void aLinkedStateWhoseParametersAreNotItsSubtreesDoesNotLink() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        subtree.parameters.add("P", int.class);
        link(data, linked, subtree);
        assertNotNull(compile(data));

        subtree.parameters.add("Q", int.class);
        assertDoesNotLink(data, "a property added to the subtree");
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertNotNull(compile(data), "followed again");

        subtree.parameters.remove("Q");
        subtree.parameters.add("Q", int.class);
        assertDoesNotLink(data, "the same name made again: another property, another id");
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertNotNull(compile(data), "followed again");
    }

    private static void assertDoesNotLink(StateTreeEditorData data, String why) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log), why);
        assertEquals(
                1,
                log.messages().stream()
                        .filter(message -> message.text()
                                .contains(
                                        "The parameters on state 'Linked' does not match the linked state parameters in "
                                                + "state 'Subtree'."))
                        .count(),
                () -> why + ": " + log);
    }

    /**
     * ST-10 {@code System.StateTree.SubTree.CascadedSucceeded}: two nested subtrees complete in one tick, each level's
     * completion transition matched against the frame below's result — Succeeded, then Failed, then Failed.
     */
    @Test
    void st10_subTreeCascadedSucceeded() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        Stand taskA = new Stand("TaskA");
        taskA.ticksToCompletion = 2;
        root.addTask(taskA);
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState subTreeState = root.addChildState("SubTreeState", StateType.SUBTREE);
        Stand taskB = new Stand("TaskB");
        taskB.ticksToCompletion = 2;
        subTreeState.addTask(taskB);
        StateTreeEditorState subLinkedState = subTreeState.addChildState("SubLinkedState");
        StateTreeEditorState subSubTreeState = root.addChildState("SubSubTreeState", StateType.SUBTREE);
        StateTreeEditorState subSubLeaf = subSubTreeState.addChildState("SubSubLeaf");
        Stand taskC = new Stand("TaskC");
        taskC.ticksToCompletion = 1;
        subSubLeaf.addTask(taskC);
        link(data, linked, subTreeState);
        linked.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
        link(data, subLinkedState, subSubTreeState);
        subLinkedState.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.FAILED);
        subSubLeaf.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertActive(exec, "Root", "Linked", "SubTreeState", "SubLinkedState", "SubSubTreeState", "SubSubLeaf");
        assertLog(
                exec,
                exec.expect("TaskA", "EnterState").then("TaskB", "EnterState").then("TaskC", "EnterState"),
                "each frame entered in turn");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertEquals(FAILED, status, "the cascade, in one tick: Succeeded → Failed → Failed");
        exec.logClear();
        exec.stop();
    }

    /**
     * ST-34 {@code System.StateTree.SubTreeTransition}: a Subtree state authored as a child is not one of its parent's
     * children — only the Linked state reaches it, in a frame of its own; the completion search climbs to PreLastStand.
     */
    @Test
    void st34_subTreeTransition() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState preLastStand = root.addChildState("PreLastStand");
        StateTreeEditorState businessAsUsual = preLastStand.addChildState("BusinessAsUsual");
        StateTreeEditorState lastStand = root.addChildState("LastStand");
        StateTreeEditorState reinforcements = lastStand.addChildState("Reinforcements");
        StateTreeEditorState timeoutChecker = lastStand.addChildState("TimeoutChecker", StateType.SUBTREE);
        timeoutChecker.addChildState("RemainingCount");
        link(data, reinforcements, timeoutChecker);
        preLastStand.addTask(new Stand("Task1")).<Stand.Data>getInstanceData().value = 1;
        preLastStand.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, reinforcements);
        businessAsUsual.addTask(new Stand("Task2")).<Stand.Data>getInstanceData().value = 2;
        lastStand.addTask(new Stand("Task3")).<Stand.Data>getInstanceData().value = 2;
        lastStand.addTask(new Stand("Task4")).<Stand.Data>getInstanceData().value = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreeRunStatus status = exec.start();
        assertActive(exec, "Root", "PreLastStand", "BusinessAsUsual");
        assertLog(exec, exec.expect("Task1", "EnterState"), "PreLastStand entered");
        assertLog(exec, exec.expect("Task2", "EnterState"), "BusinessAsUsual entered");
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertActive(exec, "Root", "LastStand", "Reinforcements", "TimeoutChecker", "RemainingCount");
        assertLog(exec, exec.expect("Task3", "EnterState"), "LastStand's tasks entered");
        assertLog(exec, exec.expect("Task4", "EnterState"), "LastStand's tasks entered");
        assertEquals(RUNNING, status);
        exec.logClear();
        exec.stop();
    }
}
