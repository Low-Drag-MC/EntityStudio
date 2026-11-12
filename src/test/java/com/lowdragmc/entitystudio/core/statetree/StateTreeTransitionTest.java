package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG2;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.linkAsset;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareBool;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.BoolCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.EvalA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.EvalAData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStructA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoReselect;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TaskB;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionRules;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.junit.jupiter.api.Test;

/**
 * <b>Unreal's {@code StateTreeTransitionTest.cpp}, ported</b> ({@code ue-test-suite.md} §3.2). ⏳ TR-15 needs transition
 * recording and {@code ForceTransition} — it comes with that feature.
 */
class StateTreeTransitionTest extends StateTreeTestBase {

    private static final StateTreeRunStatus RUNNING = StateTreeRunStatus.RUNNING;
    private static final StateTreeRunStatus SUCCEEDED = StateTreeRunStatus.SUCCEEDED;
    private static final StateTreeRunStatus FAILED = StateTreeRunStatus.FAILED;
    private static final StateTreeRunStatus STOPPED = StateTreeRunStatus.STOPPED;

    /** TR-01 {@code System.StateTree.Transition.Priority}: the first completed state, root first, wins. */
    @Test
    void tr01_priority() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state1A = state1.addChildState("State1A");
        StateTreeEditorState state1B = state1.addChildState("State1B");
        StateTreeEditorState state1C = state1.addChildState("State1C");
        state1.addTask(new Stand("Task1")).getNode().ticksToCompletion = 2;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        state1A.addTask(new Stand("Task1A")).getNode().ticksToCompletion = 1;
        state1A.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        state1B.addTask(new Stand("Task1B")).getNode().ticksToCompletion = 2;
        state1B.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        state1C.addTask(new Stand("Task1C")).getNode().ticksToCompletion = 2;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task1", "EnterState"), "1 enters");
        assertLog(exec, exec.expect("Task1A", "EnterState"), "1A enters");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task1A", "StateCompleted"), "1A completes");
        assertLog(exec, exec.expect("Task1B", "EnterState"), "1B enters");
        exec.logClear();
        StateTreeRunStatus status = exec.tick(0.1f);
        assertLog(exec, exec.expect("Task1", "StateCompleted"), "1 completes");
        assertEquals(SUCCEEDED, status, "Tree execution should stop on success");
        exec.logClear();
        exec.stop();
    }

    /** TR-02 {@code System.StateTree.Transition.PriorityEnterState}. */
    @Test
    void tr02_priorityEnterState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state0 = root.addChildState("State0");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state1A = state1.addChildState("State1A");
        StateTreeEditorState state2 = root.addChildState("State2");
        StateTreeEditorState state3 = root.addChildState("State3");
        state0.addTask(new Stand("Task0"));
        state0.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state1);
        state1.addTask(new Stand("Task1")).getNode().enterStateResult = FAILED;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        state1A.addTask(new Stand("Task1A"));
        state1A.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state3);
        state2.addTask(new Stand("Task2"));
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        state3.addTask(new Stand("Task3"));
        state3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "StateCompleted"), "0 completes");
        assertLog(exec, exec.expect("Task2", "EnterState"), "State1 fails, its own transition goes to State2");
        assertNoLog(exec, exec.expect("Task3", "EnterState"), "not State1A's transition");
        exec.logClear();
        exec.stop();
    }

    /** TR-03 {@code System.StateTree.Transition.NextSelectableState}. */
    @Test
    void tr03_nextSelectableState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<EvalA> evalA = data.addEvaluator(new EvalA());
        evalA.<EvalAData>getInstanceData().boolA = true;
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state0 = root.addChildState("State0");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        StateTreeEditorState state3 = root.addChildState("State3");
        state0.addTask(new Stand("Task0"));
        state0.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_SELECTABLE_STATE);
        state1.addTask(new Stand("Task1"));
        StateTreeEditorNode<CompareBool> cond1 = state1.addEnterCondition(new CompareBool());
        cond1.<CompareBool.Data>getInstanceData().right = false;
        data.addPropertyBinding(evalA, "boolA", cond1, "left");
        state2.addTask(new Stand("Task2"));
        StateTreeEditorNode<CompareBool> cond2 = state2.addEnterCondition(new CompareBool());
        cond2.<CompareBool.Data>getInstanceData().right = false;
        data.addPropertyBinding(evalA, "boolA", cond2, "left");
        state3.addTask(new Stand("Task3"));
        StateTreeEditorNode<CompareBool> cond3 = state3.addEnterCondition(new CompareBool());
        cond3.<CompareBool.Data>getInstanceData().right = true;
        data.addPropertyBinding(evalA, "boolA", cond3, "left");
        state3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertActive(exec, "Root", "State0");
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.tick(0.1f);
        assertActive(exec, "Root", "State3");
        assertLog(exec, exec.expect("Task0", "StateCompleted"), "0 completes");
        assertNoLog(exec, exec.expect("Task1", "EnterState"), "1 rejected");
        assertNoLog(exec, exec.expect("Task2", "EnterState"), "2 rejected");
        assertLog(exec, exec.expect("Task3", "EnterState"), "3 entered");
        exec.logClear();
        assertEquals(SUCCEEDED, exec.tick(0.1f), "Tick should succeed");
        assertEquals(0, exec.getActiveStateNames().size());
        assertLog(exec, exec.expect("Task3", "StateCompleted"), "3 completes");
        exec.logClear();
        exec.stop();
    }

    /** TR-04 {@code System.StateTree.Transition.NextWithParentData}. */
    @Test
    void tr04_nextWithParentData() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<TaskB> rootTask = root.addTask(new TaskB("RootTask"));
        rootTask.<TaskB.Data>getInstanceData().boolB = true;
        StateTreeEditorState state0 = root.addChildState("State0");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state1A = state1.addChildState("State1A");
        state0.addTask(new Stand("Task0"));
        state0.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        state1A.addTask(new Stand("Task1A"));
        StateTreeEditorNode<CompareBool> cond = state1A.addEnterCondition(new CompareBool());
        cond.<CompareBool.Data>getInstanceData().right = true;
        data.addPropertyBinding(rootTask, "boolB", cond, "left");

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "StateCompleted"), "0 completes");
        assertLog(exec, exec.expect("Task1A", "EnterState"), "parent data readable while selecting");
        exec.logClear();
        exec.stop();
    }

    /** TR-05 {@code System.StateTree.Transition.GlobalDataView}. */
    @Test
    void tr05_globalDataView() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<EvalA> eval = data.addEvaluator(new EvalA("Eval"));
        eval.<EvalAData>getInstanceData().intA = 42;
        StateTreeEditorNode<PrintValue> global = data.addGlobalTask(new PrintValue("Global"));
        global.<PrintValueData>getInstanceData().value = 123;
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        stateA.addTask(new Stand("Task0"));
        stateA.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, stateB);
        StateTreeEditorNode<PrintValue> task1 = stateB.addTask(new PrintValue("Task1"));
        StateTreeEditorNode<PrintValue> task2 = stateB.addTask(new PrintValue("Task2"));
        data.addPropertyBinding(eval, "intA", task1, "value");
        data.addPropertyBinding(global, "value", task2, "value");

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task1", "EnterState42"), "evaluator value");
        assertLog(exec, exec.expect("Task2", "EnterState123"), "global task value");
        exec.logClear();
        exec.stop();
    }

    /** TR-06 {@code System.StateTree.Transition.Delay}. */
    @Test
    void tr06_delay() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        stateA.addTask(new Stand("Task0")).getNode().ticksToCompletion = 100;
        StateTreeEditorTransition transition =
                stateA.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, stateB);
        transition.delayTransition = true;
        transition.delayDuration = 0.15f;
        transition.delayRandomVariance = 0.0f;
        stateB.addTask(new Stand("Task1")).getNode().ticksToCompletion = 100;

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "Tick"), "0 ticks");
        exec.logClear();
        assertTrue(instanceData.executionState().activeFrames().size() > 0);
        assertEquals(1, instanceData.executionState().numDelayedTransitions());
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "Tick"), "0 ticks");
        exec.logClear();
        assertEquals(1, instanceData.executionState().numDelayedTransitions());
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "ExitState"), "delay elapsed");
        assertLog(exec, exec.expect("Task1", "EnterState"), "B entered");
        exec.logClear();
        exec.stop();
    }

    /** TR-07 {@code System.StateTree.Transition.ReactivateTargetState}. */
    @Test
    void tr07_reactivateTargetState() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 1);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state0 = root.addChildState("State0");
        state0.addTask(new StandNoReselect("Task0")).getNode().ticksToCompletion = 100;
        StateTreeEditorTransition t1 = state0.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root);
        StateTreeEditorNode<CompareInt> cond = t1.addCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        cond.<CompareInt.Data>getInstanceData().right = 0;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"), PropertyBindingPath.parse(cond.id, "left"));
        t1.reactivateTargetState = ReactivateRule.FORCE_CHANGED;
        state0.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root);

        StateTree tree = compile(data);
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree, instanceData);
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "enters");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "CurrentTick=1"), "tick 1");
        assertNoLog(exec, exec.expect("Task0", "EnterState"), "sustained, no enter");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "CurrentTick=2"), "tick 2");
        assertNoLog(exec, exec.expect("Task0", "EnterState"), "sustained, no enter");
        exec.logClear();
        instanceData.globalParameters().set("Int", 0);
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "CurrentTick=3"), "tick 3");
        assertLog(exec, exec.expect("Task0", "EnterState"), "force changed");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "CurrentTick=1"), "restarted");
        assertLog(exec, exec.expect("Task0", "EnterState"), "force changed again");
        exec.logClear();
        instanceData.globalParameters().set("Int", 1);
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "CurrentTick=1"), "restarted");
        assertNoLog(exec, exec.expect("Task0", "EnterState"), "sustained again");
        exec.logClear();
        exec.stop();
    }

    /** TR-08 {@code System.StateTree.Transition.DelayZero}. */
    @Test
    void tr08_delayZero() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        stateA.addTask(new Stand("Task0")).getNode().ticksToCompletion = 100;
        StateTreeEditorTransition transition =
                stateA.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, stateB);
        transition.delayTransition = true;
        transition.delayDuration = 0.0f;
        transition.delayRandomVariance = 0.0f;
        stateB.addTask(new Stand("Task1")).getNode().ticksToCompletion = 100;

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task0", "EnterState"), "0 enters");
        exec.logClear();
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        assertLog(exec, exec.expect("Task0", "ExitState"), "fires at once");
        assertLog(exec, exec.expect("Task1", "EnterState"), "B entered");
        exec.logClear();
        exec.stop();
    }

    /** TR-09 {@code System.StateTree.Transition.PassingTransitionEventToStateSelection}. */
    @Test
    void tr09_passingTransitionEventToStateSelection() {
        assertNotNull(PropertyBindingPath.parse(null, "payload.a"), "Parsing path should succeeed");

        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        stateA.hasRequiredEventToEnter = true;
        stateA.requiredEventToEnter.payloadStruct = PropertyStructA.class;
        stateA.addTask(new Stand("TaskA"));
        StateTreeEditorNode<CompareInt> condA =
                stateA.addEnterCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        condA.<CompareInt.Data>getInstanceData().right = 0;
        data.addPropertyBinding(stateA.eventId(), "payload.a", condA.id, "left");

        StateTreeEditorState stateB = root.addChildState("B");
        stateB.hasRequiredEventToEnter = true;
        stateB.requiredEventToEnter.payloadStruct = PropertyStructA.class;
        StateTreeEditorNode<PrintValue> taskB = stateB.addTask(new PrintValue("TaskB"));
        taskB.<PrintValueData>getInstanceData().value = -1;
        data.addPropertyBinding(stateB.eventId(), "payload.a", taskB.id, "value");
        StateTreeEditorNode<CompareInt> condB =
                stateB.addEnterCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        condB.<CompareInt.Data>getInstanceData().right = 1;
        data.addPropertyBinding(stateB.eventId(), "payload.a", condB.id, "left");

        StateTreeEditorState initial = root.addChildState("Initial");
        initial.addTask(new Stand("TaskInitial"));
        StateTreeEditorTransition transA =
                initial.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, stateA);
        transA.requiredEvent.payloadStruct = PropertyStructA.class;
        StateTreeEditorNode<CompareInt> transCondA =
                transA.addCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        transCondA.<CompareInt.Data>getInstanceData().right = 1;
        data.addPropertyBinding(transA.eventId(), "payload.a", transCondA.id, "left");
        StateTreeEditorTransition transB =
                initial.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, stateB);
        transB.requiredEvent.payloadStruct = PropertyStructA.class;
        StateTreeEditorNode<CompareInt> transCondB =
                transB.addCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        transCondB.<CompareInt.Data>getInstanceData().right = 1;
        data.addPropertyBinding(transB.eventId(), "payload.a", transCondB.id, "left");

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("TaskInitial", "EnterState"), "initial");
        exec.logClear();
        exec.sendEvent(TAG1, new PropertyStructA(0), "");
        exec.sendEvent(TAG1, new PropertyStructA(1), "");
        exec.tick(0.1f);
        assertNoLog(exec, exec.expect("TaskA", "EnterState"), "A excluded");
        assertLog(exec, exec.expect("TaskB", "EnterState1"), "B selected with the event's 1");
        exec.logClear();
        exec.stop();
    }

    /** TR-10 {@code System.StateTree.Transition.FollowTransitions}. */
    @Test
    void tr10_followTransitions() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 1);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState trans = root.addChildState("Trans");
        trans.selectionBehavior = SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        StateTreeEditorState stateA = root.addChildState("A");
        StateTreeEditorState stateB = root.addChildState("B");
        StateTreeEditorState stateC = root.addChildState("C");
        stateA.addTask(new Stand("TaskA"));
        stateB.addTask(new Stand("TaskB"));
        stateC.addTask(new Stand("TaskC"));
        followTransition(data, trans, stateA, 0, TransitionPriority.NORMAL);
        followTransition(data, trans, stateB, 1, TransitionPriority.NORMAL);
        followTransition(data, trans, stateC, 1, TransitionPriority.HIGH);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertNoLog(exec, exec.expect("TaskA", "EnterState"), "A rejected by its condition");
        assertNoLog(exec, exec.expect("TaskB", "EnterState"), "B overridden");
        assertLog(exec, exec.expect("TaskC", "EnterState"), "C by the higher priority");
        exec.logClear();
        exec.stop();
    }

    private static void followTransition(
            StateTreeEditorData data,
            StateTreeEditorState from,
            StateTreeEditorState to,
            int right,
            TransitionPriority priority) {
        StateTreeEditorTransition t = from.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, to);
        t.priority = priority;
        StateTreeEditorNode<CompareInt> cond = t.addCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        cond.<CompareInt.Data>getInstanceData().right = right;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"), PropertyBindingPath.parse(cond.id, "left"));
    }

    /** TR-11 {@code System.StateTree.Transition.InfiniteLoop}. */
    @Test
    void tr11_infiniteLoop() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 1);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("A");
        stateA.selectionBehavior = SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        stateA.addTask(new Stand("TaskA"));
        StateTreeEditorState stateB = stateA.addChildState("B");
        stateB.selectionBehavior = SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        stateB.addTask(new Stand("TaskB"));
        followTransition(data, stateA, stateB, 1, TransitionPriority.NORMAL);
        followTransition(data, stateB, stateA, 1, TransitionPriority.NORMAL);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        // checked once the test is over, Stop included (StateTreeTestBase)
        expectWarning("Loop detected when trying to select state", 1);
        expectError("Failed to select initial state", 1);
        assertEquals(FAILED, exec.start(), "Start should fail");
        exec.logClear();
        exec.stop();
    }

    /** TR-12 {@code System.StateTree.Transition.RegularTransitions}. */
    @Test
    void tr12_regularTransitions() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", -111);
        StateTreeEditorNode<PrintValue> globalTask = data.addGlobalTask(new PrintValue("GlobalTask"));
        globalTask.<PrintValueData>getInstanceData().value = -1;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(globalTask.id, "value"));
        StateTreeEditorState rootA = data.addSubTree("RootA");
        StateTreeEditorNode<PrintValue> taskA = rootA.addTask(new PrintValue("TaskA"));
        taskA.<PrintValueData>getInstanceData().value = -1;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(taskA.id, "value"));
        StateTreeEditorState stateB = rootA.addChildState("StateB");
        stateB.addTask(new PrintValue("TaskB")).<PrintValueData>getInstanceData().value = 1;
        delayed(stateB.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE));
        StateTreeEditorState stateC = rootA.addChildState("StateC");
        stateC.addTask(new PrintValue("TaskC")).<PrintValueData>getInstanceData().value = 2;
        delayed(stateC.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE));
        StateTreeEditorState stateD = rootA.addChildState("StateD");
        stateD.addTask(new PrintValue("TaskD")).<PrintValueData>getInstanceData().value = 3;
        delayed(stateD.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, rootA));

        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        StateTreePropertyBag parameters = tree.defaultParameters().copy();
        parameters.set("Value", 111);
        assertEquals(
                RUNNING,
                exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withGlobalParameters(parameters)));
        assertLog(exec, exec.expect("GlobalTask", "EnterState111"), "global from the start parameters");
        assertLog(exec, exec.expect("TaskA", "EnterState111"), "A");
        assertLog(exec, exec.expect("TaskB", "EnterState1"), "B");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.5f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskB", "Tick1"), "B ticks");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskB", "Tick1"), "B ticks");
        assertLog(exec, exec.expect("TaskB", "ExitState1"), "B to C");
        assertLog(exec, exec.expect("TaskC", "EnterState2"), "C");
        assertNoLog(exec, exec.expect("TaskA", "ExitState111"), "A stays");
        assertNoLog(exec, exec.expect("GlobalTask", "ExitState111"), "global stays");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskC", "Tick2"), "C ticks");
        // Unreal's check here is on TaskD (it can never fail, ue-test-suite.md §5.4); the intent is on TaskC
        assertNoLog(exec, exec.expect("TaskD", "ExitState2"), "as Unreal's");
        assertNoLog(exec, exec.expect("TaskC", "ExitState2"), "C does not leave yet");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskC", "Tick2"), "C ticks");
        assertLog(exec, exec.expect("TaskC", "ExitState2"), "C to D");
        assertLog(exec, exec.expect("TaskD", "EnterState3"), "D");
        assertNoLog(exec, exec.expect("TaskA", "ExitState111"), "A stays");
        assertNoLog(exec, exec.expect("GlobalTask", "ExitState111"), "global stays");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(0.001f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskD", "Tick3"), "D ticks");
        assertNoLog(exec, exec.expect("TaskD", "ExitState3"), "D stays");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskD", "Tick3"), "D ticks");
        assertLog(exec, exec.expect("TaskD", "ExitState3"), "D to root");
        assertNoLog(exec, exec.expect("GlobalTask", "ExitState111"), "global stays");
        assertNoLog(exec, exec.expect("GlobalTask", "EnterState111"), "global stays");
        assertLog(exec, exec.expect("TaskA", "ExitState=Sustained"), "A sustained");
        assertLog(exec, exec.expect("TaskA", "EnterState=Sustained"), "A sustained");
        assertLog(exec, exec.expect("TaskB", "EnterState1"), "B again");
        assertLog(exec, exec.expect("TaskB", "EnterState=Changed"), "B new");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(exec, exec.expect("GlobalTask", "Tick111"), "global ticks");
        assertLog(exec, exec.expect("TaskA", "Tick111"), "A ticks");
        assertLog(exec, exec.expect("TaskB", "Tick1"), "B ticks");
        exec.logClear();

        exec.stop();
        assertLog(exec, exec.expect("TaskB", "ExitState1"), "B exits");
        assertLog(exec, exec.expect("TaskA", "ExitState111"), "A exits");
        assertLog(exec, exec.expect("GlobalTask", "ExitState111"), "global exits");
        exec.logClear();
    }

    private static void delayed(StateTreeEditorTransition transition) {
        transition.delayTransition = true;
        transition.delayDuration = 1.0f;
        transition.delayRandomVariance = 0.0f;
    }

    // =====================================================================================================================
    // TR-13 — RequestTransition under the four rule sets
    // =====================================================================================================================

    private enum Mode {
        NONE,
        D_TO_E,
        B_TO_I,
        B_TO_C,
        C_TO_B,
        B_TO_X,
        B_TO_B,
        B_TO_P
    }

    /** What the lambdas of TR-13 read, by reference as Unreal's capture does. */
    private static final class RequestControl {
        Mode mode = Mode.NONE;
        int b;
        int c;
        int e;
        int i;
        int x;
        int p;
        boolean finishB;
        boolean finishC;
        boolean finishD;
    }

    private static final String EC = "EnterState=Changed";
    private static final String ES = "EnterState=Sustained";
    private static final String XC = "ExitState=Changed";
    private static final String XS = "ExitState=Sustained";

    /** TR-13 {@code System.StateTree.Transition.RequestTransition}. */
    @Test
    void tr13_requestTransition() {
        RequestControl control = new RequestControl();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState stateA = data.addSubTree("StateA");
        stateA.addTask(new PrintValue("StateATask"));
        StateTreeEditorState stateB = stateA.addChildState("StateB");
        PrintValue taskB = stateB.addTask(new PrintValue("StateBTask")).getNode();
        StateTreeEditorState stateC = stateB.addChildState("StateC");
        PrintValue taskC = stateC.addTask(new PrintValue("StateCTask")).getNode();
        StateTreeEditorState stateD = stateC.addChildState("StateD");
        PrintValue taskD = stateD.addTask(new PrintValue("StateDTask")).getNode();
        stateD.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        StateTreeEditorState stateE = stateD.addChildState("StateE");
        stateE.addTask(new PrintValue("StateETask"));
        StateTreeEditorState stateF = stateE.addChildState("StateF");
        stateF.addTask(new PrintValue("StateFTask"));
        StateTreeEditorState stateI = stateB.addChildState("StateI");
        stateI.addTask(new PrintValue("StateITask"));
        StateTreeEditorState stateJ = stateI.addChildState("StateJ");
        stateJ.addTask(new PrintValue("StateJTask"));
        StateTreeEditorState stateX = stateA.addChildState("StateX");
        stateX.addTask(new PrintValue("StateXTask"));
        StateTreeEditorState stateY = stateX.addChildState("StateY");
        stateY.addTask(new PrintValue("StateYTask"));
        StateTreeEditorState stateO = data.addSubTree("StateO");
        stateO.addTask(new PrintValue("StateOTask"));
        StateTreeEditorState stateP = stateO.addChildState("StateP");
        stateP.addTask(new PrintValue("StatePTask"));

        taskB.customTickFunc = (context, task) -> {
            switch (control.mode) {
                case B_TO_I -> context.requestTransition(control.i);
                case B_TO_C -> context.requestTransition(control.c);
                case B_TO_X -> context.requestTransition(control.x);
                case B_TO_B -> context.requestTransition(control.b);
                case B_TO_P -> context.requestTransition(control.p);
                default -> {}
            }
            if (control.finishB) {
                context.finishTask(task, FinishTaskType.SUCCEEDED);
            }
        };
        taskC.customTickFunc = (context, task) -> {
            if (control.mode == Mode.C_TO_B) {
                context.requestTransition(control.b);
            }
            if (control.finishC) {
                context.finishTask(task, FinishTaskType.SUCCEEDED);
            }
        };
        taskD.customTickFunc = (context, task) -> {
            if (control.mode == Mode.D_TO_E) {
                context.requestTransition(control.e);
            }
            if (control.finishD) {
                context.finishTask(task, FinishTaskType.SUCCEEDED);
            }
        };

        StateTree first = compile(data);
        control.b = first.stateHandleOf(stateB.id);
        control.c = first.stateHandleOf(stateC.id);
        control.e = first.stateHandleOf(stateE.id);
        control.i = first.stateHandleOf(stateI.id);
        control.x = first.stateHandleOf(stateX.id);
        control.p = first.stateHandleOf(stateP.id);

        for (int index = 0; index < 4; index++) {
            int rules = SelectionRules.NONE;
            if (index % 2 == 1) {
                rules |= SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES
                        | SelectionRules.COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION;
            }
            if (index >= 2) {
                rules |= SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
            }
            ((TestSchema) data.schema).rules = rules;
            StateTree tree = compile(data);
            assertEquals(control.b, tree.stateHandleOf(stateB.id), "recompiling keeps the handles");
            runRequestTransitionScenarios(tree, rules, control, "rules " + index);
        }
    }

    private static boolean has(int rules, int flag) {
        return (rules & flag) == flag;
    }

    private static void runRequestTransitionScenarios(StateTree tree, int rules, RequestControl control, String what) {
        boolean cns = has(rules, SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES);
        boolean cbf = has(rules, SelectionRules.COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION);
        boolean rsn = has(rules, SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES);
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        String[] abcd = {"StateA", "StateB", "StateC", "StateD"};

        // S0 Start
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.start(), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    exec.expect("StateATask", EC)
                            .then("StateBTask", EC)
                            .then("StateCTask", EC)
                            .then("StateDTask", EC),
                    what + " S0 enter");
            for (String task : new String[] {"StateATask", "StateBTask", "StateCTask", "StateDTask"}) {
                assertNoLog(exec, exec.expect(task, "Tick0"), what + " S0 no tick " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S0 no exit " + task);
            }
        }
        // S1 1st tick
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(exec, ticked(exec), what + " S1 ticks");
            for (String task : new String[] {"StateATask", "StateBTask", "StateCTask", "StateDTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S1 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S1 no exit " + task);
            }
        }
        // S2 select a new child
        {
            control.mode = Mode.D_TO_E;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, "StateA", "StateB", "StateC", "StateD", "StateE", "StateF");
            assertLog(exec, ticked(exec).then("StateETask", EC).then("StateFTask", EC), what + " S2");
            for (String task : new String[] {"StateATask", "StateBTask", "StateCTask", "StateDTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S2 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S2 no exit " + task);
            }
            control.mode = Mode.NONE;
        }
        // S3 select a new child but D completed
        {
            control.mode = Mode.D_TO_E;
            control.finishD = true;
            reset(tree, instanceData, what);
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, "StateA", "StateB", "StateC", "StateD", "StateE", "StateF");
            TestContext.LogOrder order = ticked(exec);
            if (cns) {
                order = order.then("StateDTask", XC).then("StateDTask", EC);
            }
            assertLog(exec, order.then("StateETask", EC).then("StateFTask", EC), what + " S3");
            for (String task : new String[] {"StateATask", "StateBTask", "StateCTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S3 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S3 no exit " + task);
            }
            control.mode = Mode.NONE;
            control.finishD = false;
        }
        // S4 select a new child but B is completed (before the source / target)
        {
            control.mode = Mode.D_TO_E;
            control.finishB = true;
            reset(tree, instanceData, what);
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            if (cbf) {
                assertActive(exec, abcd);
                String enter = rsn ? EC : ES;
                String exit = rsn ? XC : XS;
                TestContext.LogOrder order = ticked(exec)
                        .then("StateDTask", XC)
                        .then("StateCTask", XC)
                        .then("StateBTask", XC)
                        .then("StateATask", exit)
                        .then("StateATask", enter)
                        .then("StateBTask", EC)
                        .then("StateCTask", EC)
                        .then("StateDTask", EC);
                assertLog(exec, order, what + " S4 the request fails, the root is reselected");
                assertNoLog(exec, order.then("StateBTask", "EnterState0"), what + " S4 only one transition");
                assertNoLog(exec, exec.expect("StateETask", "EnterState0"), what + " S4 no E");
                assertNoLog(exec, exec.expect("StateFTask", "EnterState0"), what + " S4 no F");
                assertNoLog(exec, exec.expect("StateETask", "ExitState0"), what + " S4 no E");
                assertNoLog(exec, exec.expect("StateFTask", "ExitState0"), what + " S4 no F");
            } else {
                assertActive(exec, "StateA", "StateB", "StateC", "StateD", "StateE", "StateF");
                assertLog(exec, ticked(exec).then("StateETask", EC).then("StateFTask", EC), what + " S4");
                for (String task : new String[] {"StateATask", "StateBTask", "StateCTask"}) {
                    assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S4 no enter " + task);
                    assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S4 no exit " + task);
                }
            }
            control.mode = Mode.NONE;
            control.finishB = false;
        }
        // S5 select a sibling
        {
            control.mode = Mode.B_TO_I;
            reset(tree, instanceData, what);
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, "StateA", "StateB", "StateI", "StateJ");
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", XC)
                            .then("StateCTask", XC)
                            .then("StateITask", EC)
                            .then("StateJTask", EC),
                    what + " S5");
            for (String task : new String[] {"StateATask", "StateBTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S5 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S5 no exit " + task);
            }
            control.mode = Mode.NONE;
        }
        // S6 no state completed, reselect child
        {
            control.mode = Mode.B_TO_C;
            reset(tree, instanceData, what);
            String enter = rsn ? EC : ES;
            String exit = rsn ? XC : XS;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", exit)
                            .then("StateCTask", exit)
                            .then("StateCTask", enter)
                            .then("StateDTask", enter),
                    what + " S6");
            for (String task : new String[] {"StateATask", "StateBTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S6 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S6 no exit " + task);
            }
            control.mode = Mode.NONE;
        }
        // S7 state completed, reselect child
        {
            control.mode = Mode.B_TO_C;
            control.finishC = true;
            reset(tree, instanceData, what);
            String enter = cns || rsn ? EC : ES;
            String exit = cns || rsn ? XC : XS;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", exit)
                            .then("StateCTask", exit)
                            .then("StateCTask", enter)
                            .then("StateDTask", enter),
                    what + " S7");
            for (String task : new String[] {"StateATask", "StateBTask"}) {
                assertNoLog(exec, exec.expect(task, "EnterState0"), what + " S7 no enter " + task);
                assertNoLog(exec, exec.expect(task, "ExitState0"), what + " S7 no exit " + task);
            }
            control.mode = Mode.NONE;
            control.finishC = false;
        }
        // S8 no state completed, reselect parent
        {
            control.mode = Mode.C_TO_B;
            reset(tree, instanceData, what);
            String enter = rsn ? EC : ES;
            String exit = rsn ? XC : XS;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", exit)
                            .then("StateCTask", exit)
                            .then("StateBTask", exit)
                            .then("StateBTask", enter)
                            .then("StateCTask", enter)
                            .then("StateDTask", enter),
                    what + " S8");
            assertNoLog(exec, exec.expect("StateATask", "EnterState0"), what + " S8 no A enter");
            assertNoLog(exec, exec.expect("StateATask", "ExitState0"), what + " S8 no A exit");
            control.mode = Mode.NONE;
        }
        // S9 state completed, reselect parent
        {
            control.mode = Mode.C_TO_B;
            control.finishC = true;
            reset(tree, instanceData, what);
            String enter = cns || rsn ? EC : ES;
            String exit = cns || rsn ? XC : XS;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", exit)
                            .then("StateCTask", exit)
                            .then("StateBTask", rsn ? XC : XS)
                            .then("StateBTask", rsn ? EC : ES)
                            .then("StateCTask", enter)
                            .then("StateDTask", enter),
                    what + " S9");
            assertNoLog(exec, exec.expect("StateATask", "EnterState0"), what + " S9 no A enter");
            assertNoLog(exec, exec.expect("StateATask", "ExitState0"), what + " S9 no A exit");
            control.mode = Mode.NONE;
            control.finishC = false;
        }
        // S10 a sibling of B
        {
            control.mode = Mode.B_TO_X;
            reset(tree, instanceData, what);
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, "StateA", "StateX", "StateY");
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", XC)
                            .then("StateCTask", XC)
                            .then("StateBTask", XC)
                            .then("StateXTask", EC)
                            .then("StateYTask", EC),
                    what + " S10");
            assertNoLog(exec, exec.expect("StateATask", "EnterState0"), what + " S10 no A enter");
            assertNoLog(exec, exec.expect("StateATask", "ExitState0"), what + " S10 no A exit");
            control.mode = Mode.NONE;
        }
        // S11 reselection of the same state
        {
            control.mode = Mode.B_TO_B;
            reset(tree, instanceData, what);
            String enter = rsn ? EC : ES;
            String exit = rsn ? XC : XS;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, abcd);
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", exit)
                            .then("StateCTask", exit)
                            .then("StateBTask", exit)
                            .then("StateBTask", enter)
                            .then("StateCTask", enter)
                            .then("StateDTask", enter),
                    what + " S11");
            assertNoLog(exec, exec.expect("StateATask", "EnterState0"), what + " S11 no A enter");
            assertNoLog(exec, exec.expect("StateATask", "ExitState0"), what + " S11 no A exit");
            control.mode = Mode.NONE;
        }
        // S12 another root
        {
            control.mode = Mode.B_TO_P;
            reset(tree, instanceData, what);
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.tick(0.1f), what);
            assertActive(exec, "StateO", "StateP");
            assertLog(
                    exec,
                    ticked(exec)
                            .then("StateDTask", XC)
                            .then("StateCTask", XC)
                            .then("StateBTask", XC)
                            .then("StateATask", XC)
                            .then("StateOTask", EC)
                            .then("StatePTask", EC),
                    what + " S12");
            control.mode = Mode.NONE;
        }
        assertEquals(STOPPED, new TestContext(tree, instanceData).stop(), what + " should stop");
    }

    private static TestContext.LogOrder ticked(TestContext exec) {
        return exec.expect("StateATask", "Tick0")
                .then("StateBTask", "Tick0")
                .then("StateCTask", "Tick0")
                .then("StateDTask", "Tick0");
    }

    private static void reset(StateTree tree, StateTreeInstanceData instanceData, String what) {
        assertEquals(STOPPED, new TestContext(tree, instanceData).stop(), what + " should stop");
        TestContext exec = new TestContext(tree, instanceData);
        assertEquals(RUNNING, exec.start(), what + " should start");
        assertActive(exec, "StateA", "StateB", "StateC", "StateD");
    }

    /** TR-14 {@code System.StateTree.Transition.ToNone}: a None transition blocks the parent's. */
    @Test
    void tr14_toNone() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        root.addChildState("State2");
        root.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, state1);
        state1.addTask(new StandNoTick("Task1"));
        state1.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.NONE, null);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertLog(exec, exec.expect("Task1", "EnterState"), "enters");
        exec.logClear();
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        assertActive(exec, "Root", "State1");
        assertNoLog(exec, exec.expect("Task1", "ExitState"), "the None transition blocks Root's");
        exec.logClear();
        exec.stop();
    }

    /** TR-16 {@code System.StateTree.Transition.CapturePayloadForSustainedState}. */
    @Test
    void tr16_capturePayloadForSustainedState() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState stateA = root.addChildState("StateA");
        stateA.addTask(new PrintValue("TaskA")).<PrintValueData>getInstanceData().value = 1;
        StateTreeEditorState stateB = root.addChildState("StateB");
        stateB.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;
        requireEvent(stateB);
        StateTreeEditorNode<PrintValue> taskB = stateB.addTask(new PrintValue("TaskB"));
        taskB.<PrintValueData>getInstanceData().value = 2;
        data.addPropertyBinding(stateB.eventId(), "payload.a", taskB.id, "value");

        StateTreeEditorState stateB1 = stateB.addChildState("StateB1");
        requireEvent(stateB1);
        StateTreeEditorNode<CompareInt> condB1 =
                stateB1.addEnterCondition(new CompareInt(ComparisonOperator.LESS, false));
        condB1.<CompareInt.Data>getInstanceData().right = 10;
        data.addPropertyBinding(stateB1.eventId(), "payload.a", condB1.id, "left");
        StateTreeEditorNode<PrintValue> taskB1 = stateB1.addTask(new PrintValue("TaskB1"));
        taskB1.<PrintValueData>getInstanceData().value = 21;
        data.addPropertyBinding(stateB.eventId(), "payload.a", taskB1.id, "value");

        StateTreeEditorState stateB2 = stateB.addChildState("StateB2");
        requireEvent(stateB2);
        StateTreeEditorNode<CompareInt> condB2 =
                stateB2.addEnterCondition(new CompareInt(ComparisonOperator.GREATER_OR_EQUAL, false));
        condB2.<CompareInt.Data>getInstanceData().right = 10;
        data.addPropertyBinding(stateB2.eventId(), "payload.a", condB2.id, "left");
        StateTreeEditorNode<PrintValue> taskB2 = stateB2.addTask(new PrintValue("TaskB2"));
        taskB2.<PrintValueData>getInstanceData().value = 22;
        data.addPropertyBinding(stateB.eventId(), "payload.a", taskB2.id, "value");

        for (StateTreeEditorState from : new StateTreeEditorState[] {stateA, stateB1, stateB2}) {
            StateTreeEditorTransition t =
                    from.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, stateB);
            t.requiredEvent.tag = TAG1;
            t.requiredEvent.payloadStruct = PropertyStructA.class;
        }

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "StateA");
        assertLog(exec, exec.expect("TaskA", "EnterState1"), "A");
        exec.logClear();

        exec.sendEvent(TAG1, new PropertyStructA(-99), "");
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateB", "StateB1");
        assertLog(exec, exec.expect("TaskA", "ExitState1"), "A exits");
        assertLog(exec, exec.expect("TaskB", "EnterState-99"), "B reads its event");
        assertLog(exec, exec.expect("TaskB1", "EnterState-99"), "B1 reads B's event");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateB", "StateB1");
        assertLog(exec, exec.expect("TaskB", "Tick-99"), "the captured event stays");
        assertLog(exec, exec.expect("TaskB1", "Tick-99"), "the captured event stays");
        exec.logClear();

        exec.sendEvent(TAG1, new PropertyStructA(15), "");
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateB", "StateB2");
        assertLog(exec, exec.expect("TaskB1", "ExitState-99"), "B1 exits with the old event");
        assertLog(exec, exec.expect("TaskB2", "EnterState15"), "B2 with the new");
        exec.logClear();

        exec.sendEvent(TAG1, new PropertyStructA(5), "");
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateB", "StateB1");
        assertLog(exec, exec.expect("TaskB2", "ExitState15"), "B2 exits");
        assertLog(exec, exec.expect("TaskB", "EnterState5"), "B's event replaced");
        assertLog(exec, exec.expect("TaskB1", "EnterState5"), "B1 reads it");
        exec.logClear();

        exec.sendEvent(TAG1, new PropertyStructA(8), "");
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateB", "StateB1");
        assertLog(exec, exec.expect("TaskB", "EnterState8"), "B again");
        assertLog(exec, exec.expect("TaskB1", "EnterState8"), "B1 again");
        exec.logClear();
        exec.stop();
    }

    private static void requireEvent(StateTreeEditorState state) {
        state.hasRequiredEventToEnter = true;
        state.requiredEventToEnter.tag = TAG1;
        state.requiredEventToEnter.payloadStruct = PropertyStructA.class;
    }

    /** TR-20 {@code System.StateTree.Transition.BetweenDifferentRoot.GlobalTasksShouldStay}. */
    @Test
    void tr20_betweenDifferentRootGlobalTasksStay() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root1 = data.addSubTree("Tree1Root1");
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        StateTreeEditorState root2 = data.addSubTree("Tree1Root2");
        StateTreeEditorState state2 = root2.addChildState("Tree1State2");
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root2);
        data.addGlobalTask(new StandNoTick("Tree1GlobalTask1"));
        data.addGlobalTask(new StandNoTick("Tree1GlobalTask2"));
        root1.addTask(new StandNoTick("Tree1Root1Task1"));
        state1.addTask(new StandNoTick("Tree1State1Task1"));
        root2.addTask(new StandNoTick("Tree1Root2Task1"));
        state2.addTask(new StandNoTick("Tree1State2Task1"));

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertActive(exec, "Tree1Root1", "Tree1State1");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTask1", EC)
                        .then("Tree1GlobalTask2", EC)
                        .then("Tree1Root1Task1", EC)
                        .then("Tree1State1Task1", EC),
                "globals first, then the path");
        exec.logClear();

        exec.tick(0.1f);
        assertActive(exec, "Tree1Root2", "Tree1State2");
        assertLog(
                exec,
                exec.expect("Tree1State1Task1", XC)
                        .then("Tree1Root1Task1", XC)
                        .then("Tree1Root2Task1", EC)
                        .then("Tree1State2Task1", EC),
                "the old root's path out, the new one's in");
        assertNoLog(exec, exec.expect("Tree1GlobalTask1", "ExitState"), "global 1 stays");
        assertNoLog(exec, exec.expect("Tree1GlobalTask2", "ExitState"), "global 2 stays");
        exec.logClear();

        exec.stop();
        assertLog(
                exec, exec.expect("Tree1GlobalTask2", XC).then("Tree1GlobalTask1", XC), "globals stop last, reversed");
    }

    // =====================================================================================================================
    // TR-21 — transition kinds
    // =====================================================================================================================

    /** {@code MakeBasicTree} of TR-21. */
    private static final class BasicTree {
        final StateTreeEditorData data = newEditorData();
        final StateTreeEditorNode<EvalA> evaluator1;
        final StateTreeEditorState root;
        final StateTreeEditorState state1;
        final StateTreeEditorState state1C1;
        final StateTreeEditorState state1C2;
        final StateTreeEditorState state1C3;
        final StateTreeEditorState state2;
        final StateTreeEditorState state3;

        BasicTree() {
            evaluator1 = data.addEvaluator(new EvalA("Evaluator1"));
            evaluator1.<EvalAData>getInstanceData().boolA = true;
            root = data.addSubTree("Root");
            state1 = root.addChildState("State1");
            state1C1 = child(state1, "State1C1", 1);
            state1C2 = child(state1, "State1C2", 2);
            state1C3 = child(state1, "State1C3", 3);
            state2 = root.addChildState("State2");
            state2.addTask(new PrintValue("State2Task1")).<PrintValueData>getInstanceData().value = 4;
            state3 = root.addChildState("State3");
            state3.addTask(new PrintValue("State3Task1")).<PrintValueData>getInstanceData().value = 5;
        }

        private static StateTreeEditorState child(StateTreeEditorState parent, String name, int value) {
            StateTreeEditorState state = parent.addChildState(name);
            state.addTask(new PrintValue(name + "Task1")).<PrintValueData>getInstanceData().value = value;
            state.addTask(new Stand(name + "Task2")).getNode().ticksToCompletion = 1;
            return state;
        }

        /** An enter condition that is always false (forced), its Input bound to the evaluator so it compiles. */
        void blockWithForcedFalse(StateTreeEditorState state) {
            StateTreeEditorNode<CompareBool> cond = state.addEnterCondition(new CompareBool());
            cond.getNode().evaluationMode = ConditionEvaluationMode.FORCED_FALSE;
            data.addPropertyBinding(evaluator1, "boolA", cond, "left");
        }

        TestContext started() {
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            assertTrue(exec.isValid());
            exec.start();
            assertLog(exec, exec.expect("State1C1Task2", "EnterState"), "start");
            exec.logClear();
            return exec;
        }
    }

    /** TR-21 {@code System.StateTree.Transition.Types}. */
    @Test
    void tr21_transitionTypes() {
        // A: a completion transition to None does not compile
        {
            BasicTree t = new BasicTree();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NONE);
            assertNull(tryCompile(t.data, new StateTreeCompilerLog()), "StateTree should not compiled");
        }
        // B: NextState and NextParent
        {
            BasicTree t = new BasicTree();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
            t.state1C2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
            t.state1C3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
            assertNull(tryCompile(t.data, new StateTreeCompilerLog()), "no next state after State1C3");
            t.state1C3.transitions.clear();
            t.state1C3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_PARENT);
            TestContext exec = t.started();
            exec.tick(0.1f);
            assertLog(exec, exec.expect("State1C1Task2", "StateCompleted"), "C1 completed");
            assertActive(exec, "Root", "State1", "State1C2");
            exec.logClear();
            exec.tick(0.1f);
            assertLog(exec, exec.expect("State1C2Task2", "StateCompleted"), "C2 completed");
            assertActive(exec, "Root", "State1", "State1C3");
            exec.logClear();
            exec.tick(0.1f);
            assertLog(exec, exec.expect("State1C3Task2", "StateCompleted"), "C3 completed");
            assertActive(exec, "Root", "State2");
            exec.logClear();
            exec.stop();
        }
        // C: NextState blocked, then NextSelectableState
        {
            BasicTree t = new BasicTree();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
            t.blockWithForcedFalse(t.state1C2);
            TestContext exec = t.started();
            exec.tick(1.1f);
            assertLog(exec, exec.expect("State1C1Task2", "StateCompleted"), "C1 completed");
            assertLog(exec, exec.expect("State1C1Task2", "ExitState"), "C1 exits");
            assertLog(exec, exec.expect("State1C1Task2", "EnterState"), "C1 again through the root");
            assertNoLog(exec, exec.expect("State1C2Task2", "EnterState"), "C2 blocked");
            assertActive(exec, "Root", "State1", "State1C1");
            exec.logClear();
            exec.stop();

            t.state1C1.transitions.clear();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_SELECTABLE_STATE);
            exec = t.started();
            exec.tick(1.1f);
            assertLog(exec, exec.expect("State1C1Task2", "StateCompleted"), "C1 completed");
            assertLog(exec, exec.expect("State1C1Task2", "ExitState"), "C1 exits");
            assertNoLog(exec, exec.expect("State1C2Task2", "EnterState"), "C2 blocked");
            assertLog(exec, exec.expect("State1C3Task2", "EnterState"), "C3 by the fallback");
            assertActive(exec, "Root", "State1", "State1C3");
            exec.logClear();
            exec.stop();
        }
        // D: NextParent blocked, then NextSelectableParent
        {
            BasicTree t = new BasicTree();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_PARENT);
            t.blockWithForcedFalse(t.state2);
            TestContext exec = t.started();
            exec.tick(1.1f);
            assertLog(exec, exec.expect("State1C1Task2", "StateCompleted"), "C1 completed");
            assertLog(exec, exec.expect("State1C1Task2", "ExitState"), "C1 exits");
            assertLog(exec, exec.expect("State1C1Task2", "EnterState"), "C1 again through the root");
            assertNoLog(exec, exec.expect("State2Task1", "EnterState4"), "State2 blocked");
            assertActive(exec, "Root", "State1", "State1C1");
            exec.logClear();
            exec.stop();

            t.state1C1.transitions.clear();
            t.state1C1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_SELECTABLE_PARENT);
            exec = t.started();
            exec.tick(1.1f);
            assertLog(exec, exec.expect("State1C1Task2", "StateCompleted"), "C1 completed");
            assertLog(exec, exec.expect("State1C1Task2", "ExitState"), "C1 exits");
            assertNoLog(exec, exec.expect("State1C2Task2", "EnterState"), "not C2");
            assertNoLog(exec, exec.expect("State2Task1", "EnterState4"), "State2 blocked");
            assertLog(exec, exec.expect("State3Task1", "EnterState5"), "State3 by the fallback");
            assertActive(exec, "Root", "State3");
            exec.logClear();
            exec.stop();
        }
        // E: NextParent from a state whose parent has no next sibling
        {
            BasicTree t = new BasicTree();
            t.state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_PARENT);
            assertNull(tryCompile(t.data, new StateTreeCompilerLog()), "Root has no next state");
        }
    }

    /** TR-22 {@code System.StateTree.Transition.RequiredEvent}. */
    @Test
    void tr22_requiredEvent() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a1 = root.addChildState("A1");
        StateTreeEditorState a2 = root.addChildState("A2");
        StateTreeEditorState a3 = root.addChildState("A3");
        a3.hasRequiredEventToEnter = true;
        a3.requiredEventToEnter.tag = TAG1;
        StateTreeEditorState a4 = root.addChildState("A4");
        a4.hasRequiredEventToEnter = true;
        a4.requiredEventToEnter.tag = TAG2;
        a1.addTask(new Stand("TaskA1")).getNode().ticksToCompletion = 100;
        a1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, a3);
        a2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, a4);
        a3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, a2);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        StateTreeEventQueue queue = instanceData.eventQueue();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "A1");
        assertTrue(queue.events().isEmpty());
        exec.logClear();
        exec.sendEvent(TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "A3");
        assertTrue(queue.events().isEmpty());
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "A2");
        assertTrue(queue.events().isEmpty());
        exec.logClear();
        exec.sendEvent(TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "A4");
        assertTrue(queue.events().isEmpty());
        exec.logClear();
        exec.stop();
    }

    // ---- Linked Asset states (doc 52 §4.19.2) ----

    /**
     * TR-17 {@code System.StateTree.Transition.LinkedAssetFromCompletedParent} (TT:2168-2401): the three selection rules
     * with a Linked Asset state that has a task of its own (L.2) below a state that completes; the completion seen across
     * the frames, the top-most completed state's transition taken, Sustained or Changed by the rules.
     */
    @Test
    void tr17_linkedAssetFromCompletedParent() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState tree2Root = data2.addSubTree("Tree2_Root1");
        StateTreeEditorState tree2State1 = tree2Root.addChildState("Tree2_State1");
        tree2State1.addTask(new PrintValue("Tree2_State1_TaskPrint")).<PrintValueData>getInstanceData().value = 21;
        tree2State1.addTask(new Stand("Tree2_State1_TaskStand")).getNode().ticksToCompletion = 2;
        tree2State1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, tree2Root);
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root1 = data1.addSubTree("Tree1_Root1");
        StateTreeEditorState state1 = root1.addChildState("Tree1_State1");
        StateTreeEditorState state2 = state1.addChildState("Tree1_State2");
        root1.addChildState("Tree1_State3");
        state1.addTask(new PrintValue("Tree1_State1_TaskPrint")).<PrintValueData>getInstanceData().value = 11;
        StateTreeEditorNode<Stand> standTask = state1.addTask(new Stand("Tree1_State1_TaskStand"));
        standTask.getNode().ticksToCompletion = 1;
        standTask.<Stand.Data>getInstanceData().value = 11;
        state1.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        linkAsset(data1, state2, "tree2");
        state2.addTask(new PrintValue("Tree1_State2_TaskPrint")).<PrintValueData>getInstanceData().value = 12;

        for (int index = 0; index < 4; index++) {
            int rules = SelectionRules.NONE;
            if (index % 2 == 1) {
                rules |= SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES
                        | SelectionRules.COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION;
            }
            if (index >= 2) {
                rules |= SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
            }
            ((TestSchema) data1.schema).rules = rules;
            StateTree tree1 = assets.compile("tree1", data1);
            StateTreeInstanceData instanceData = new StateTreeInstanceData();

            TestContext exec = new TestContext(tree1, instanceData);
            assertTrue(exec.isValid());
            exec.start();
            assertActive(exec, "Tree1_Root1", "Tree1_State1");
            assertEquals(1, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
            assertLog(
                    exec,
                    exec.expect("Tree1_State1_TaskPrint", "EnterState11")
                            .then("Tree1_State1_TaskPrint", "EnterState=Changed")
                            .then("Tree1_State1_TaskStand", "EnterState")
                            .then("Tree1_State1_TaskStand", "EnterState=Changed"),
                    "Start enters in the correct order");
            exec.logClear();

            exec = new TestContext(tree1, instanceData);
            exec.tick(0.0f);
            assertActive(exec, "Tree1_Root1", "Tree1_State1", "Tree1_State2", "Tree2_Root1", "Tree2_State1");
            assertEquals(2, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
            assertLog(
                    exec,
                    exec.expect("Tree1_State1_TaskPrint", "Tick11")
                            .then("Tree1_State1_TaskStand", "Tick")
                            .then("Tree1_State1_TaskStand", "StateCompleted")
                            .then("Tree1_State2_TaskPrint", "EnterState12")
                            .then("Tree1_State2_TaskPrint", "EnterState=Changed")
                            .then("Tree2_State1_TaskPrint", "EnterState21")
                            .then("Tree2_State1_TaskStand", "EnterState")
                            .then("Tree2_State1_TaskStand", "EnterState=Changed"),
                    "the linked asset entered under the completed State1");
            exec.logClear();

            exec = new TestContext(tree1, instanceData);
            exec.tick(0.0f);
            assertActive(exec, "Tree1_Root1", "Tree1_State1", "Tree1_State2", "Tree2_Root1", "Tree2_State1");
            assertEquals(2, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
            boolean completedCreatesNew = (rules & SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES) != 0;
            boolean reselectedCreatesNew = (rules & SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES) != 0;
            String enter = completedCreatesNew || reselectedCreatesNew ? "EnterState=Changed" : "EnterState=Sustained";
            String exit = completedCreatesNew || reselectedCreatesNew ? "ExitState=Changed" : "ExitState=Sustained";
            TestContext.LogOrder order = exec.expect("Tree1_State1_TaskPrint", "Tick11");
            assertLog(exec, order, "Tree1_State1_TaskPrint ticked");
            if (completedCreatesNew) {
                order = order.then("Tree1_State1_TaskStand", "Tick");
                assertLog(exec, order, "Tree1_State1_TaskStand ticked");
            }
            order = order.then("Tree1_State2_TaskPrint", "Tick12")
                    .then("Tree2_State1_TaskPrint", "Tick21")
                    .then("Tree2_State1_TaskStand", "Tick")
                    .then("Tree2_State1_TaskStand", "StateCompleted")
                    .then("Tree1_State1_TaskStand", "StateCompleted")
                    .then("Tree2_State1_TaskStand", exit);
            assertLog(exec, order, "the completions, then State1 of Tree2 left (rules " + rules + ")");
            assertLog(exec, exec.expect("Tree2_State1_TaskPrint", "ExitState21"), "Exited State1 in Tree2");
            assertLog(exec, exec.expect("Tree2_State1_TaskPrint", exit), "Exited State1 in Tree2");
            assertLog(exec, exec.expect("Tree1_State2_TaskPrint", "ExitState12"), "Exited State2 in Tree1");
            order = exec.expect("Tree1_State2_TaskPrint", exit);
            assertLog(exec, order, "Exited State2 in Tree1");
            if (completedCreatesNew) {
                assertLog(exec, order.then("Tree1_State1_TaskStand", exit), "Exited State1 in Tree1");
                assertLog(exec, exec.expect("Tree1_State1_TaskPrint", "ExitState11"), "Exited State1 in Tree1");
                assertLog(exec, exec.expect("Tree1_State1_TaskPrint", exit), "Exited State1 in Tree1");
                assertLog(
                        exec,
                        exec.expect("Tree1_State1_TaskPrint", "EnterState11").then("Tree1_State1_TaskStand", enter),
                        "Entered State1 in Tree1");
            }
            assertLog(
                    exec,
                    exec.expect("Tree1_State2_TaskPrint", "EnterState12").then("Tree1_State2_TaskPrint", enter),
                    "Entered State2 in Tree1");
            assertLog(
                    exec,
                    exec.expect("Tree2_State1_TaskPrint", "EnterState21").then("Tree2_State1_TaskStand", enter),
                    "Entered State1 in Tree2");
            exec.logClear();
            new TestContext(tree1, instanceData).stop();
        }
    }

    /**
     * TR-18 {@code System.StateTree.Transition.LinkedAssetWith2Root} (TT:2403-2480): a transition inside a linked asset to
     * another of its roots makes a frame for it in place of the asset's — one frame for the asset still.
     */
    @Test
    void tr18_linkedAssetWith2Root() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root1 = data2.addSubTree("Root1");
        StateTreeEditorState state1 = root1.addChildState("State1");
        StateTreeEditorState root2 = data2.addSubTree("Root2");
        StateTreeEditorState state2 = root2.addChildState("State2");
        state1.addTask(new Stand("Tree2State1Task1")).getNode().ticksToCompletion = 1;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        state2.addTask(new Stand("Task1A")).getNode().ticksToCompletion = 1;
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        linkAsset(data1, data1.addSubTree("Root").addChildState("State1"), "tree2");
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree1, instanceData);
        assertTrue(exec.isValid());
        exec.start();
        assertActive(exec, "Root", "State1", "Root1", "State1");
        assertEquals(2, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
        exec.logClear();
        exec = new TestContext(tree1, instanceData);
        exec.tick(0.0f);
        assertActive(exec, "Root", "State1", "Root2", "State2");
        assertEquals(2, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
        exec.logClear();
        new TestContext(tree1, instanceData).stop();
    }

    /**
     * TR-19 {@code System.StateTree.Transition.MultipleTransition.TemporaryFrame.GlobalTask} (TT:2482-2584): a selection into
     * two nested linked assets, their global tasks started, is taken over by a higher priority transition — the global
     * tasks it started stop, the inner asset's first, each with Stopped.
     */
    @Test
    void tr19_multipleTransitionTemporaryFrameGlobalTask() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData data3 = newEditorData();
        data3.addGlobalTask(new StandNoTick("Tree3Stand"));
        data3.addSubTree("Tree3Root");
        assets.compile("tree3", data3);
        StateTreeEditorData data2 = assets.adopt("tree2", newEditorData());
        data2.addGlobalTask(new StandNoTick("Tree2Stand"));
        linkAsset(data2, data2.addSubTree("Tree2Root"), "tree3");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Tree1Root");
        StateTreeEditorState state1 = root.addChildState("Tree1State1");
        StateTreeEditorState state2 = root.addChildState("Tree1State2");
        StateTreeEditorState state3 = root.addChildState("Tree1State3");
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, state2).priority =
                TransitionPriority.LOW;
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, state3).priority =
                TransitionPriority.HIGH;
        linkAsset(data1, state2, "tree2");
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertActive(exec, "Tree1Root", "Tree1State1");
        exec.logClear();
        exec.tick(0.1f);
        TestContext.LogOrder order =
                exec.expect("Tree2Stand", "EnterState=Changed").then("Tree3Stand", "EnterState=Changed");
        assertLog(exec, order, "Enter Global tasks on temporary frames correctly");
        assertLog(
                exec,
                order.then("Tree3Stand", "ExitStopped")
                        .then("Tree3Stand", "ExitState=Changed")
                        .then("Tree2Stand", "ExitStopped")
                        .then("Tree2Stand", "ExitState=Changed"),
                "Exit Global tasks on temporary frames correctly");
        assertActive(exec, "Tree1Root", "Tree1State3");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — TR-19's tree with the higher priority transition's target refusing to be entered: that
     * selection fails, and the one it would have taken the place of — its linked assets' global tasks started — is entered,
     * nothing of it stopped (EC:5559-5594).
     */
    @Test
    void aHigherPriorityTransitionThatCannotSelectLeavesTheLinkedAssetsItWouldHaveReplacedRunning() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData data3 = newEditorData();
        data3.addGlobalTask(new StandNoTick("Tree3Stand"));
        data3.addSubTree("Tree3Root");
        assets.compile("tree3", data3);
        StateTreeEditorData data2 = assets.adopt("tree2", newEditorData());
        data2.addGlobalTask(new StandNoTick("Tree2Stand"));
        linkAsset(data2, data2.addSubTree("Tree2Root"), "tree3");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Tree1Root");
        StateTreeEditorState state1 = root.addChildState("Tree1State1");
        StateTreeEditorState state2 = root.addChildState("Tree1State2");
        StateTreeEditorState state3 = root.addChildState("Tree1State3");
        state3.addEnterCondition(new BoolCond("Never")).<BoolCond.Data>getInstanceData().success = false;
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, state2).priority =
                TransitionPriority.LOW;
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, state3).priority =
                TransitionPriority.HIGH;
        linkAsset(data1, state2, "tree2");
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree1, instanceData);
        exec.start();
        assertActive(exec, "Tree1Root", "Tree1State1");
        exec.logClear();
        exec.tick(0.1f);
        assertActive(exec, "Tree1Root", "Tree1State2", "Tree2Root", "Tree3Root");
        assertEquals(3, instanceData.executionState().activeFrames().size(), "Expected amount of frames.");
        assertLog(
                exec,
                exec.expect("Tree2Stand", "EnterState=Changed").then("Tree3Stand", "EnterState=Changed"),
                "Enter Global tasks on temporary frames correctly");
        assertNoLog(exec, exec.expect("Tree3Stand", "ExitState"), "the selection entered keeps what it started");
        assertNoLog(exec, exec.expect("Tree2Stand", "ExitState"), "the selection entered keeps what it started");
        exec.stop();
    }
}
