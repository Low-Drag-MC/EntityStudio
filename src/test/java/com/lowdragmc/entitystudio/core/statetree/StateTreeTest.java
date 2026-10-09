package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Unreal's {@code StateTreeTest.cpp}, ported</b> ({@code ue-test-suite.md} §3.1). ⏳ ST-07..ST-10, ST-33 and ST-34 need Linked
 * / Linked Asset / Subtree frames — the second cut (doc 52 §2.2 point 7) ports them with that runtime.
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
        StateTreeEditorNode<CompareInt> intCond = stateA.addEnterCondition(new CompareInt(ComparisonOperator.LESS, false));
        intCond.<CompareInt.Data>getInstanceData().right = 2;
        data.addPropertyBinding(evalA, "intA", intCond, "left");
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);

        StateTreeEditorNode<TaskB> taskB2 = stateB.addTask(new TaskB());
        data.addPropertyBinding(evalA, "boolA", taskB2, "boolB");
        StateTreeEditorTransition trans = stateB.addTransition(TransitionTrigger.NONE, TransitionType.GOTO_STATE, root);
        StateTreeEditorNode<CompareFloat> transFloatCond = trans.addCondition(new CompareFloat(ComparisonOperator.LESS,
                false));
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
        for (String task : new String[]{"TaskRoot", "Task1", "Task1A"}) {
            assertNoLog(exec, exec.expect(task, "EnterState"), task + " no enter");
            assertNoLog(exec, exec.expect(task, "ExitState"), task + " no exit");
        }
        assertEquals(RUNNING, status);
        exec.logClear();

        status = exec.tick(0.1f);
        assertNoLog(exec, exec.expect("TaskRoot", "EnterState"), "root untouched");
        assertLog(exec, exec.expect("Task1", "Tick").then("Task1", "ExitState").then("Task1", "EnterState"), "1 reselected");
        assertLog(exec, exec.expect("Task1A", "Tick").then("Task1A", "ExitState").then("Task1A", "EnterState"),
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
        assertLog(exec, exec.expect("Task2", "StateCompleted").then("Task1", "StateCompleted")
                .then("TaskRoot", "StateCompleted"), "completed in reverse");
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
            assertEquals(concurrent, runParallel(pool, tree, instances, exec -> exec.start() == RUNNING),
                    "running after Start");
            assertEquals(concurrent, TestCondData.GLOBAL_COUNTER.get(), "equal context count after Start");
            assertEquals(concurrent, runParallel(pool, tree, instances, exec -> exec.tick(0.1f) == RUNNING),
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
    private static int runParallel(ExecutorService pool, StateTree tree, List<StateTreeInstanceData> instances,
                                   ExecStep step) throws Exception {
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
        Stand taskA = stateA.addTask(noTick ? new StandNoTick("TaskA") : new Stand("TaskA")).getNode();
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
    private static void externalStop(StopTree16 t, StateTreeRunStatus expectedAfterTick,
                                     StateTreeRunStatus expectedAfterStop, String expectedExit) {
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
            assertLog(exec, exec.expect("StateATaskA", "Tick101").then("StateATaskA", "Exitstate102")
                    .then("StateATaskA", "EnterState101"), "finish, fail to enter B, reselect A");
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
            assertLog(exec, exec.expect("StateATaskA", "Tick101").then("StateATaskA", "Exitstate102")
                    .then("StateATaskA", "EnterState101"), "two finishes act as one");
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
            assertLog(exec, exec.expect("StateATaskA", "Tick101").then("StateATaskA", "ExitState102")
                    .then("StateATaskA", "EnterState101"), "finish in exit");
            assertNoLog(exec, exec.expect("StateATaskA", "ExitState103"), "no second exit");
            exec.logClear();
            exec.stop();
        }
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
            List<StateTreeExecutionState.ActiveStateRef> before = instanceData.executionState().activeStatePath();
            StateTreeRunStatus status = exec.tick(0.1f);
            assertActive(exec, "Tree1Root", "Tree1State1", "Tree1State2");
            assertEquals(RUNNING, status);
            assertLog(exec, exec.expect("Tree1State1Task1", "Tick101").then("Tree1State2Task1", "Tick201")
                    .then("Tree1State2Task1", "ExitState201").then("Tree1State2Task1", "ExitState=Changed")
                    .then("Tree1State1Task1", "ExitState101").then("Tree1State1Task1", "ExitState=Sustained")
                    .then("Tree1State1Task1", "EnterState101").then("Tree1State1Task1", "EnterState=Sustained")
                    .then("Tree1State2Task1", "EnterState201").then("Tree1State2Task1", "EnterState=Changed"),
                    "exit leaf to parent, enter parent to leaf");
            List<StateTreeExecutionState.ActiveStateRef> after = instanceData.executionState().activeStatePath();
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
}
