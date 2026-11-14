package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.linkAsset;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext.StartParameters;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.BoolCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.CondPrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestAssets;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code StateTreeLinkedStateTest.cpp}, ported ({@code 52-research/ue-linked-states.md} §10): Linked Asset
 * states — another asset run in a frame of its own. Only the default value of a CVar is ported (doc 52 §3.1): the
 * {@code TickGlobalNodesFollowingTreeHierarchy = false} and {@code GlobalTasksCompleteOwningFrame = false} rounds of LK-04 /
 * LK-05 / LK-10 are not. Each asset is a {@link TestAssets} entry, a new compile replacing it under its reference — not in
 * place, as Unreal's compile is.
 */
class StateTreeLinkedAssetTest extends StateTreeTestBase {

    private static final StateTreeRunStatus RUNNING = StateTreeRunStatus.RUNNING;

    private static StateTreeEditorTransition delayed(StateTreeEditorTransition transition) {
        transition.delayTransition = true;
        transition.delayDuration = 1.0f;
        return transition;
    }

    /**
     * LK-01 {@code System.StateTree.LinkedAsset.FailEnter}: the asset's global task, started while its root is being
     * selected, feeds the root's enter condition; the condition fails, the global task is stopped, and the next state is
     * selected in the same Start.
     */
    @Test
    void lk01_failEnter() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Root2");
        root2.addTask(new Stand("Task2"));
        StateTreeEditorNode<Stand> globalTask2 = data2.addGlobalTask(new Stand("GlobalTask2"));
        globalTask2.<Stand.Data>getInstanceData().value = 123;
        // always failing enter condition
        StateTreeEditorNode<CompareInt> intCond2 = root2.addEnterCondition(new CompareInt());
        data2.addPropertyBinding(globalTask2, "value", intCond2, "left");
        intCond2.<CompareInt.Data>getInstanceData().right = 0;
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root1");
        linkAsset(data, root.addChildState("A1"), "tree2");
        root.addChildState("B1").addTask(new Stand("Task1"));
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("GlobalTask2", "EnterState"), "StateTree should enter GlobalTask2");
        assertLog(exec, exec.expect("GlobalTask2", "ExitState"), "StateTree should exit GlobalTask2");
        assertNoLog(exec, exec.expect("Task2", "EnterState"), "StateTree should not enter Task2");
        assertLog(exec, exec.expect("Task1", "EnterState"), "StateTree should enter Task1");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — LK-01 with the condition passing (L.8): the asset's global task, started while its root is
     * being selected, is what the root's enter condition reads — the root entered, the global task kept.
     */
    @Test
    void theAssetsGlobalTaskStartedForTheSelectionIsWhatItsRootsEnterConditionReads() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Root2");
        root2.addTask(new Stand("Task2"));
        StateTreeEditorNode<Stand> globalTask2 = data2.addGlobalTask(new Stand("GlobalTask2"));
        globalTask2.<Stand.Data>getInstanceData().value = 123;
        StateTreeEditorNode<CompareInt> intCond2 = root2.addEnterCondition(new CompareInt());
        data2.addPropertyBinding(globalTask2, "value", intCond2, "left");
        intCond2.<CompareInt.Data>getInstanceData().right = 123;
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root1");
        linkAsset(data, root.addChildState("A1"), "tree2");
        root.addChildState("B1").addTask(new Stand("Task1"));
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root1", "A1", "Root2");
        assertLog(
                exec,
                exec.expect("GlobalTask2", "EnterState").then("Task2", "EnterState"),
                "the global task started for the selection, then the root it let in");
        assertNoLog(exec, exec.expect("GlobalTask2", "ExitState"), "the global task kept");
        assertNoLog(exec, exec.expect("Task1", "EnterState"), "B1 not entered");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SelectStateInternal_LinkedAsset}: a linked asset whose global task does not stay
     * running as it starts for the selection is not entered — what started is stopped with that status, and the next
     * state is taken.
     */
    @Test
    void aLinkedAssetWhoseGlobalTaskDoesNotStartIsNotEntered() {
        for (StateTreeRunStatus status :
                new StateTreeRunStatus[] {StateTreeRunStatus.FAILED, StateTreeRunStatus.SUCCEEDED}) {
            TestAssets assets = new TestAssets();
            StateTreeEditorData data2 = newEditorData();
            data2.addSubTree("Root2").addTask(new Stand("Task2"));
            Stand globalTask2 = new Stand("GlobalTask2");
            globalTask2.enterStateResult = status;
            data2.addGlobalTask(globalTask2);
            assets.compile("tree2", data2);

            StateTreeEditorData data = assets.adopt("tree1", newEditorData());
            StateTreeEditorState root = data.addSubTree("Root1");
            linkAsset(data, root.addChildState("A1"), "tree2");
            root.addChildState("B1").addTask(new Stand("Task1"));
            StateTree tree = assets.compile("tree1", data);

            StateTreeInstanceData instanceData = new StateTreeInstanceData();
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(RUNNING, exec.start());
            String exit = status == StateTreeRunStatus.FAILED ? "ExitFailed" : "ExitSucceeded";
            assertLog(
                    exec,
                    exec.expect("GlobalTask2", "EnterState").then("GlobalTask2", exit),
                    "the global task stopped with what it started with: " + exit);
            assertNoLog(exec, exec.expect("Task2", "EnterState"), "the asset's root not entered (" + status + ")");
            assertActive(exec, "Root1", "B1");
            assertEquals(1, instanceData.executionState().activeFrames().size(), "no frame of the asset left");
            exec.stop();
        }
    }

    /**
     * LK-02 {@code System.StateTree.LinkedAsset.EnterAndExit}: the asset's frame entered and left across frames;
     * its global tasks completing complete the Linked Asset state (L.14); the asset compiled again with other numbers is
     * picked up by the tree linking it, which is not compiled again (L.29).
     */
    @Test
    void lk02_enterAndExit() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Root2");
        Stand task2 = new Stand("Task2");
        task2.ticksToCompletion = 1;
        root2.addTask(task2);
        Stand globalTask2 = new Stand("GlobalTask2");
        globalTask2.ticksToCompletion = 2;
        data2.addGlobalTask(globalTask2);
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root1");
        StateTreeEditorState a1 = root.addChildState("A1");
        a1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        linkAsset(data, a1, "tree2");
        Stand task1 = new Stand("Task1");
        task1.ticksToCompletion = 1;
        root.addChildState("B1").addTask(task1);
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("GlobalTask2", "EnterState=Changed"), "StateTree should enter GlobalTask2");
        assertNoLog(exec, exec.expect("GlobalTask2", "ExitState=Changed"), "StateTree should not exit GlobalTask2");
        assertNoLog(exec, exec.expect("GlobalTask2", "ExitState=Sustained"), "StateTree should not exit GlobalTask2");
        assertLog(exec, exec.expect("Task2", "EnterState=Changed"), "StateTree should enter Task2");
        assertNoLog(exec, exec.expect("Task2", "ExitState=Changed"), "StateTree should not exit Task2");
        assertNoLog(exec, exec.expect("Task2", "ExitState=Sustained"), "StateTree should not exit Task2");
        assertNoLog(exec, exec.expect("Task1", "EnterState"), "StateTree should not enter Task1");
        exec.logClear();

        // Task2 completes
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(
                exec,
                exec.expect("GlobalTask2", "Tick")
                        .then("Task2", "Tick")
                        .then("Task2", "StateCompleted")
                        .then("Task2", "ExitState=Changed")
                        .then("GlobalTask2", "ExitState=Changed")
                        .then("Task1", "EnterState=Changed"),
                "StateTree should exit the root state but not the global");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "StateTree should not tick Tasks1");
        assertNoLog(exec, exec.expect("Task1", "ExitState"), "StateTree should not exit Task1");
        exec.logClear();
        exec.stop();

        // the order changed, the global completes before Task2: Task2 does not tick
        task2.ticksToCompletion = 1;
        globalTask2.ticksToCompletion = 1;
        assets.compile("tree2", data2);
        assertEquals(RUNNING, exec.start());
        exec.logClear();
        // GlobalTask2 completes: Task2 neither ticks nor completes
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(
                exec,
                exec.expect("GlobalTask2", "Tick")
                        .then("Task2", "ExitState=Changed")
                        .then("GlobalTask2", "ExitState=Changed")
                        .then("Task1", "EnterState"),
                "StateTree should exit the root state and the global");
        assertNoLog(exec, exec.expect("Task2", "Tick"), "StateTree should not tick Tasks2");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "StateTree should not tick Tasks1");
        assertNoLog(exec, exec.expect("Task1", "ExitState"), "StateTree should not exit Task1");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-03 {@code System.StateTree.LinkedAsset.EnterAndExit2}: the root selected again — its task completed —
     * keeps the Linked Asset state and its frame: the frame's globals exit and enter Sustained between the parent frame's
     * states and its own; the asset's global task completing instead changes the frame, its globals entered anew.
     */
    @Test
    void lk03_enterAndExit2() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Root2");
        Stand task2 = new Stand("Task2");
        task2.ticksToCompletion = 1;
        root2.addTask(task2);
        Stand globalTask2 = new Stand("GlobalTask2");
        globalTask2.ticksToCompletion = 2;
        data2.addGlobalTask(globalTask2);
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root1");
        Stand task0 = new Stand("Task0");
        task0.ticksToCompletion = 999999;
        root.addTask(task0);
        linkAsset(data, root.addChildState("A1"), "tree2");
        Stand task1 = new Stand("Task1");
        task1.ticksToCompletion = 1;
        root.addChildState("B1").addTask(task1);
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("GlobalTask2", "EnterState=Changed"), "StateTree should enter GlobalTask2");
        assertNoLog(exec, exec.expect("GlobalTask2", "ExitState=Changed"), "StateTree should not exit GlobalTask2");
        assertNoLog(exec, exec.expect("GlobalTask2", "ExitState=Sustained"), "StateTree should not exit GlobalTask2");
        assertLog(exec, exec.expect("Task2", "EnterState=Changed"), "StateTree should enter Task2");
        assertNoLog(exec, exec.expect("Task2", "ExitState=Changed"), "StateTree should not exit Task2");
        assertNoLog(exec, exec.expect("Task2", "ExitState=Sustained"), "StateTree should not exit Task2");
        assertNoLog(exec, exec.expect("Task1", "EnterState"), "StateTree should not enter Task1");
        exec.logClear();

        // Task2 completes; the linked state does not; the global is sustained
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(
                exec,
                exec.expect("Task0", "Tick")
                        .then("GlobalTask2", "Tick")
                        .then("Task2", "Tick")
                        .then("Task2", "StateCompleted")
                        .then("Task0", "StateCompleted")
                        .then("Task2", "ExitState=Changed")
                        .then("GlobalTask2", "ExitState=Sustained")
                        .then("Task0", "ExitState=Sustained")
                        .then("Task0", "EnterState=Sustained")
                        .then("GlobalTask2", "EnterState=Sustained")
                        .then("Task2", "EnterState=Changed"),
                "StateTree should exit the root state but not the global");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "StateTree should not tick Task1");
        assertNoLog(exec, exec.expect("Task1", "ExitState"), "StateTree should not exit Task1");
        exec.logClear();
        exec.stop();

        // the order changed, the global completes before Task2: Task2 does not tick
        task2.ticksToCompletion = 1;
        globalTask2.ticksToCompletion = 1;
        assets.compile("tree2", data2);
        assertEquals(RUNNING, exec.start());
        exec.logClear();
        // GlobalTask2 completes; Task2 neither ticks nor completes
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(
                exec,
                exec.expect("GlobalTask2", "Tick")
                        .then("Task2", "ExitState=Changed")
                        .then("GlobalTask2", "ExitState=Changed")
                        .then("Task0", "ExitState=Sustained")
                        .then("Task0", "EnterState=Sustained")
                        .then("Task2", "EnterState"),
                "StateTree should exit the root state and the global");
        assertLog(exec, exec.expect("GlobalTask2", "EnterState=Changed"), "StateTree should enter a new global task2");
        assertNoLog(exec, exec.expect("Task2", "Tick"), "StateTree should not tick Tasks2");
        assertNoLog(exec, exec.expect("Task1", "Tick"), "StateTree should not tick Tasks1");
        assertNoLog(exec, exec.expect("Task1", "EnterState"), "StateTree should not exit Task1");
        assertNoLog(exec, exec.expect("Task1", "ExitState"), "StateTree should not exit Task1");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-04 {@code System.StateTree.LinkedAsset.MultipleSameTree} (the default-CVar round): one asset linked by
     * three states, each giving its root parameter a value of its own — what the asset's nodes read as their global
     * parameter; moving from one to the next makes the asset's frame anew.
     */
    @Test
    void lk04_multipleSameTree() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("Value", int.class).set("Value", -111);
        UUID valueId = data2.rootParameters.entry("Value").id();
        StateTreeEditorNode<PrintValue> globalTask2 = data2.addGlobalTask(new PrintValue("Tree2GlobalTaskA"));
        globalTask2.<PrintValueData>getInstanceData().value = -1;
        data2.addPropertyBinding(data2.rootParametersId, "Value", globalTask2.id, "value");
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        StateTreeEditorNode<PrintValue> rootTask2 = root2.addTask(new PrintValue("Tree2StateRootTaskA"));
        rootTask2.<PrintValueData>getInstanceData().value = -2;
        data2.addPropertyBinding(data2.rootParametersId, "Value", rootTask2.id, "value");
        StateTreeEditorState stateA2 = root2.addChildState("Tree2StateA");
        delayed(stateA2.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED));
        StateTreeEditorNode<PrintValue> taskA2 = stateA2.addTask(new PrintValue("Tree2StateATaskA"));
        taskA2.<PrintValueData>getInstanceData().value = -2;
        data2.addPropertyBinding(data2.rootParametersId, "Value", taskA2.id, "value");
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        data.addGlobalTask(new PrintValue("Tree1GlobalTaskA")).<PrintValueData>getInstanceData().value = 99;
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.addTask(new PrintValue("Tree1StateRootTaskA")).<PrintValueData>getInstanceData().value = 88;
        StateTreeEditorState stateA = root.addChildState("Tree1StateA");
        stateA.addTask(new PrintValue("Tree1StateATaskA")).<PrintValueData>getInstanceData().value = 1;
        delayed(stateA.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE));
        StateTreeEditorState stateB = root.addChildState("Tree1StateB");
        stateB.addTask(new PrintValue("Tree1StateBTaskA")).<PrintValueData>getInstanceData().value = 2;
        delayed(stateB.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE));
        int[] values = {111, 222, 333};
        String[] names = {"Tree1StateLinkedTreeA", "Tree1StateLinkedTreeB", "Tree1StateLinkedTreeC"};
        for (int i = 0; i < 3; i++) {
            StateTreeEditorState linked = root.addChildState(names[i]);
            linkAsset(data, linked, "tree2");
            linked.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
            StateTreeEditorOps.setParametersPropertyOverridden(data, linked, valueId, true);
            linked.parameters.set("Value", values[i]);
        }
        StateTreeEditorState stateC = root.addChildState("Tree1StateC");
        stateC.addTask(new PrintValue("Tree1StateCTaskA")).<PrintValueData>getInstanceData().value = 3;
        delayed(stateC.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root));
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "EnterState99")
                        .then("Tree1StateRootTaskA", "EnterState88")
                        .then("Tree1StateATaskA", "EnterState1"),
                "Start should enter in order");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.5f)); // over tick, should trigger
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree1StateATaskA", "Tick1"),
                "1st Tick should tick the tasks");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateB");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree1StateATaskA", "Tick1")
                        .then("Tree1StateATaskA", "ExitState1")
                        .then("Tree1StateBTaskA", "EnterState2"),
                "2nd Tick");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateB");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree1StateBTaskA", "Tick2"),
                "3rd Tick");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateLinkedTreeA", "Tree2StateRoot", "Tree2StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree1StateBTaskA", "Tick2")
                        .then("Tree1StateBTaskA", "ExitState2")
                        .then("Tree2StateRootTaskA", "EnterState111")
                        .then("Tree2StateATaskA", "EnterState111"),
                "4th Tick");
        assertLog(exec, exec.expect("Tree2GlobalTaskA", "EnterState111"), "4th Tick should enter Tree2GlobalTaskA");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(0.001f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateLinkedTreeA", "Tree2StateRoot", "Tree2StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree2GlobalTaskA", "Tick111")
                        .then("Tree2StateRootTaskA", "Tick111")
                        .then("Tree2StateATaskA", "Tick111"),
                "5th Tick");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateLinkedTreeB", "Tree2StateRoot", "Tree2StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick99")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree2GlobalTaskA", "Tick111")
                        .then("Tree2StateRootTaskA", "Tick111")
                        .then("Tree2StateATaskA", "Tick111")
                        .then("Tree2StateATaskA", "ExitState111")
                        .then("Tree2StateRootTaskA", "ExitState111")
                        .then("Tree2GlobalTaskA", "ExitState111")
                        .then("Tree2StateRootTaskA", "EnterState222")
                        .then("Tree2StateATaskA", "EnterState222"),
                "6th Tick");
        assertLog(exec, exec.expect("Tree2GlobalTaskA", "EnterState222"), "6th Tick should enter Tree2GlobalTaskA");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-05 {@code System.StateTree.LinkedAsset.EmptyStateWithTickTransition} (the default-CVar round): the
     * asset's global task enters while its states are being selected — before the old state exits (L.8); a state of its
     * that fails its condition is never entered; its Succeeded completes the Linked Asset state.
     */
    @Test
    void lk05_emptyStateWithTickTransition() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addGlobalTask(new PrintValue("Tree2GlobalTaskA")).<PrintValueData>getInstanceData().value = 21;
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        root2.addTask(new PrintValue("Tree2StateRootTaskA")).<PrintValueData>getInstanceData().value = 22;
        StateTreeEditorState fail2 = root2.addChildState("Tree2StateFail");
        fail2.addEnterCondition(new BoolCond("Bool")).<BoolCond.Data>getInstanceData().success = false;
        fail2.addTask(new PrintValue("Tree2StateFailTaskA")).<PrintValueData>getInstanceData().value = 23;
        StateTreeEditorState b2 = root2.addChildState("Tree2StateB");
        b2.addEnterCondition(new BoolCond("Bool")).<BoolCond.Data>getInstanceData().success = true;
        delayed(b2.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED));
        assets.compile("tree2", data2);

        StateTreeEditorData data = assets.adopt("tree1", newEditorData());
        data.addGlobalTask(new PrintValue("Tree1GlobalTaskA")).<PrintValueData>getInstanceData().value = 11;
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.addTask(new PrintValue("Tree1StateRootTaskA")).<PrintValueData>getInstanceData().value = 12;
        StateTreeEditorState stateA = root.addChildState("Tree1StateA");
        stateA.addTask(new PrintValue("Tree1StateATaskA")).<PrintValueData>getInstanceData().value = 13;
        delayed(stateA.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE));
        StateTreeEditorState linked = root.addChildState("Tree1StateLinkedTree");
        linkAsset(data, linked, "tree2");
        linked.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorState stateB = root.addChildState("Tree1StateB");
        stateB.addTask(new PrintValue("Tree1StateBTaskA")).<PrintValueData>getInstanceData().value = 14;
        delayed(stateB.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root));
        StateTree tree = assets.compile("tree1", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "EnterState11")
                        .then("Tree1StateRootTaskA", "EnterState12")
                        .then("Tree1StateATaskA", "EnterState13"),
                "Start enters in the correct order");
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.5f)); // over tick, should trigger
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick11")
                        .then("Tree1StateRootTaskA", "Tick12")
                        .then("Tree1StateATaskA", "Tick13"),
                "1st Tick");
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick11")
                        .then("Tree1StateRootTaskA", "Tick12")
                        .then("Tree1StateATaskA", "Tick13")
                        .then("Tree2GlobalTaskA", "EnterState21")
                        .then("Bool", "TestCondition=0")
                        .then("Bool", "TestCondition=1")
                        .then("Tree1StateATaskA", "ExitState13")
                        .then("Tree2StateRootTaskA", "EnterState22"),
                "2nd Tick");
        assertNoLog(exec, exec.expect("Tree2StateFailTaskA"), "2nd Tick should not enter the fail state.");
        assertActive(exec, "Tree1StateRoot", "Tree1StateLinkedTree", "Tree2StateRoot", "Tree2StateB");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateLinkedTree", "Tree2StateRoot", "Tree2StateB");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick11")
                        .then("Tree1StateRootTaskA", "Tick12")
                        .then("Tree2GlobalTaskA", "Tick21")
                        .then("Tree2StateRootTaskA", "Tick22"),
                "3rd Tick");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.0f));
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick11")
                        .then("Tree1StateRootTaskA", "Tick12")
                        .then("Tree2GlobalTaskA", "Tick21")
                        .then("Tree2StateRootTaskA", "Tick22")
                        .then("Tree2StateRootTaskA", "ExitState22")
                        .then("Tree2GlobalTaskA", "ExitState21")
                        .then("Tree1StateBTaskA", "EnterState14"),
                "4th Tick");
        assertActive(exec, "Tree1StateRoot", "Tree1StateB");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(0.001f));
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick11")
                        .then("Tree1StateRootTaskA", "Tick12")
                        .then("Tree1StateBTaskA", "Tick14"),
                "5th Tick");
        assertActive(exec, "Tree1StateRoot", "Tree1StateB");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-06 {@code System.StateTree.LinkedAsset.RecursiveLinkedAsset}: an asset linking itself does not
     * compile; two assets linking each other do — Tree1 is not compiled again after Tree2 links back (L.29) — and entering
     * the loop is refused at run time with one error, the next state taken (L.3).
     */
    @Test
    void lk06_recursiveLinkedAsset() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data1 = newEditorData();
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        assets.compile("tree1", data1);
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        assets.compile("tree2", data2);

        root1.addTask(new PrintValue("Tree1StateRootTaskA")).<PrintValueData>getInstanceData().value = 101;
        StateTreeEditorState c1 = root1.addChildState("Tree1StateLinkedTree1");
        c1.tag = StateTreeTestSupport.TAG1;
        linkAsset(data1, c1, "tree2");
        c1.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorState stateA1 = root1.addChildState("Tree1StateA");
        stateA1.addTask(new PrintValue("Tree1StateA")).<PrintValueData>getInstanceData().value = 102;
        delayed(stateA1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root1));
        StateTree tree1 = assets.compile("tree1", data1);

        root2.addTask(new PrintValue("Tree2StateRootTaskA")).<PrintValueData>getInstanceData().value = 201;
        StateTreeEditorState c2 = root2.addChildState("Tree2StateLinkedTree1");
        c2.tag = StateTreeTestSupport.TAG2;
        linkAsset(data2, c2, "tree2");
        c2.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorState stateA2 = root2.addChildState("Tree2StateA");
        stateA2.addTask(new PrintValue("Tree2StateA")).<PrintValueData>getInstanceData().value = 202;
        delayed(stateA2.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root2));
        // linking itself
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertEquals(
                null,
                StateTreeTestSupport.tryCompile(assets.adopt("tree2", data2), log),
                "StateTree should not compiled");
        assertTrue(
                log.toString()
                        .contains("It is not allowed to link to the same tree, as it might create infinite loop."),
                log::toString);
        // the loop through the other asset
        StateTreeEditorOps.setLinkedStateAsset(data2, c2, "tree1");
        assets.compile("tree2", data2);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        expectError("Trying to recursively enter subtree", 1);
        assertEquals(RUNNING, exec.start());
        assertLog(
                exec,
                exec.expect("Tree1StateRootTaskA", "EnterState101")
                        .then("Tree2StateRootTaskA", "EnterState201")
                        .then("Tree2StateA", "EnterState202"),
                "Start should enter, the loop refused");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-07 {@code System.StateTree.LinkedAsset.TransitionSameTick}: the asset's Succeeded, in the tick it
     * ticks, completes the Linked Asset state, whose own transition is taken in the same tick.
     */
    @Test
    void lk07_transitionSameTick() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        root2.addChildState("Tree2State1").addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        assets.compile("tree1", data1);
        root1.addTask(new PrintValue("Tree1StateRootTask1")).<PrintValueData>getInstanceData().value = 100;
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        StateTreeEditorNode<PrintValue> state1Task = state1.addTask(new PrintValue("Tree1State1Task1"));
        state1Task.<PrintValueData>getInstanceData().value = 101;
        state1Task.<PrintValueData>getInstanceData().tickRunStatus = StateTreeRunStatus.SUCCEEDED;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        StateTreeEditorState linkState2 = root1.addChildState("Tree1State2LinkedTree2");
        linkAsset(data1, linkState2, "tree2");
        linkState2.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorState state3 = root1.addChildState("Tree1State3");
        state3.addTask(new PrintValue("Tree1State3Task1")).<PrintValueData>getInstanceData().value = 103;
        delayed(state3.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, root1));
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Tree1StateRoot", "Tree1State1");
        assertLog(
                exec,
                exec.expect("Tree1StateRootTask1", "EnterState100").then("Tree1State1Task1", "EnterState101"),
                "Start should enter Tree1State1");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.01f));
        assertActive(exec, "Tree1StateRoot", "Tree1State2LinkedTree2", "Tree2StateRoot", "Tree2State1");
        assertLog(
                exec,
                exec.expect("Tree1StateRootTask1", "Tick100")
                        .then("Tree1State1Task1", "Tick101")
                        .then("Tree1State1Task1", "ExitState101"),
                "Tree1State1 left");
        exec.logClear();

        // Tree2State1 → Succeeded goes on to Tree1State3
        assertEquals(RUNNING, exec.tick(1.01f));
        assertActive(exec, "Tree1StateRoot", "Tree1State3");
        assertLog(
                exec,
                exec.expect("Tree1StateRootTask1", "Tick100").then("Tree1State3Task1", "EnterState103"),
                "Start should enter Tree1State3");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.01f));
        assertActive(exec, "Tree1StateRoot", "Tree1State3");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(1.01f));
        assertActive(exec, "Tree1StateRoot", "Tree1State1");
        assertLog(
                exec,
                exec.expect("Tree1StateRootTask1", "Tick100")
                        .then("Tree1State3Task1", "ExitState103")
                        .then("Tree1State1Task1", "EnterState101"),
                "back to Tree1State1");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-08 {@code System.StateTree.LinkedAsset.GlobalParameter}: a Linked Asset state's parameters are its
     * asset's global parameters, a Linked state's its subtree's; copied every tick where they are bound to, a run's global
     * parameters set while it runs reach both the same tick. Unreal's {@code FStateTreeReference} is a bag of the tree's
     * parameters here.
     */
    @Test
    void lk08_globalParameter() {
        TestAssets assets = new TestAssets();
        // Tree 2 — note the double before the int
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("Tree2GlobalDouble", double.class).set("Tree2GlobalDouble", -99.0);
        data2.rootParameters.add("Tree2GlobalInt", int.class).set("Tree2GlobalInt", -99);
        UUID tree2GlobalInt = data2.rootParameters.entry("Tree2GlobalInt").id();
        StateTreeEditorNode<PrintValue> tree2Global1 = data2.addGlobalTask(new PrintValue("Tree2GlobalTask1"));
        tree2Global1.<PrintValueData>getInstanceData().value = -1;
        data2.addPropertyBinding(data2.rootParametersId, "Tree2GlobalInt", tree2Global1.id, "value");
        StateTreeEditorNode<PrintValue> tree2Global2 = data2.addGlobalTask(new PrintValue("Tree2GlobalTask2"));
        tree2Global2.<PrintValueData>getInstanceData().value = -2;
        data2.addPropertyBinding(tree2Global1.id, "value", tree2Global2.id, "value");
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        root2.parameters.add("Tree2StateRootParametersInt", int.class).set("Tree2StateRootParametersInt", -99);
        root2.parameters
                .add("Tree2StateRootParametersDouble", double.class)
                .set("Tree2StateRootParametersDouble", -99.0);
        root2.copyParameterBindingsOnTick = true;
        data2.addPropertyBinding(
                data2.rootParametersId, "Tree2GlobalInt", root2.parametersId, "Tree2StateRootParametersInt");
        printValue(root2, "Tree2StateRootTask1", -1, data2, data2.rootParametersId, "Tree2GlobalInt");
        printValue(root2, "Tree2StateRootTask2", -2, data2, root2.parametersId, "Tree2StateRootParametersInt");
        printValue(root2, "Tree2StateRootTask3", -3, data2, tree2Global1.id, "value");
        StateTreeEditorState state21 = root2.addChildState("Tree2State1");
        state21.parameters.add("Tree2State1ParametersDouble", double.class).set("Tree2State1ParametersDouble", -99.0);
        state21.parameters.add("Tree2State1ParametersInt", int.class).set("Tree2State1ParametersInt", -99);
        state21.copyParameterBindingsOnTick = true;
        data2.addPropertyBinding(
                root2.parametersId, "Tree2StateRootParametersInt", state21.parametersId, "Tree2State1ParametersInt");
        printValue(state21, "Tree2State1Task1", -1, data2, data2.rootParametersId, "Tree2GlobalInt");
        printValue(state21, "Tree2State1Task2", -2, data2, root2.parametersId, "Tree2StateRootParametersInt");
        printValue(state21, "Tree2State1Task3", -3, data2, tree2Global1.id, "value");
        printValue(state21, "Tree2State1Task4", -4, data2, state21.parametersId, "Tree2State1ParametersInt");
        state21.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        assets.compile("tree2", data2);

        // Tree 1
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        data1.rootParameters.add("Tree1GlobalInt", int.class).set("Tree1GlobalInt", -99);
        data1.rootParameters.add("Tree1GlobalDouble", double.class).set("Tree1GlobalDouble", -99.0);
        StateTreeEditorNode<PrintValue> tree1Global1 = data1.addGlobalTask(new PrintValue("Tree1GlobalTask1"));
        tree1Global1.<PrintValueData>getInstanceData().value = -1;
        data1.addPropertyBinding(data1.rootParametersId, "Tree1GlobalInt", tree1Global1.id, "value");
        StateTreeEditorNode<PrintValue> tree1Global2 = data1.addGlobalTask(new PrintValue("Tree1GlobalTask2"));
        tree1Global2.<PrintValueData>getInstanceData().value = -2;
        data1.addPropertyBinding(tree1Global1.id, "value", tree1Global2.id, "value");
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        root1.parameters
                .add("Tree1StateRootParametersDouble", double.class)
                .set("Tree1StateRootParametersDouble", -99.0);
        root1.parameters.add("Tree1StateRootParametersInt", int.class).set("Tree1StateRootParametersInt", -99);
        root1.copyParameterBindingsOnTick = true;
        data1.addPropertyBinding(
                data1.rootParametersId, "Tree1GlobalInt", root1.parametersId, "Tree1StateRootParametersInt");
        printValue(root1, "Tree1StateRootTask1", -1, data1, data1.rootParametersId, "Tree1GlobalInt");
        printValue(root1, "Tree1StateRootTask2", -2, data1, root1.parametersId, "Tree1StateRootParametersInt");
        printValue(root1, "Tree1StateRootTask3", -3, data1, tree1Global1.id, "value");
        StateTreeEditorState state11 = root1.addChildState("Tree1State1");
        linkAsset(data1, state11, "tree2");
        state11.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorOps.setParametersPropertyOverridden(data1, state11, tree2GlobalInt, true);
        state11.copyParameterBindingsOnTick = true;
        assertTrue(StateTreeEditorOps.defaultParameters(data1, state11) != null, "Parameter is invalid");
        data1.addPropertyBinding(tree1Global1.id, "value", state11.parametersId, "Tree2GlobalInt");

        StateTreeEditorState sub1 = data1.addSubTree("Tree1StateSub1", StateType.SUBTREE);
        sub1.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        sub1.parameters
                .add("Tree1StateSub1ParametersDouble", double.class)
                .set("Tree1StateSub1ParametersDouble", -99.0);
        sub1.parameters.add("Tree1StateSub1ParametersInt", int.class).set("Tree1StateSub1ParametersInt", -99);
        UUID sub1Int = sub1.parameters.entry("Tree1StateSub1ParametersInt").id();
        printValue(sub1, "Tree1StateSub1Task1", -1, data1, sub1.parametersId, "Tree1StateSub1ParametersInt");
        StateTreeEditorState state13 = sub1.addChildState("Tree1State3");
        state13.parameters.add("Tree1State3ParametersDouble1", double.class).set("Tree1State3ParametersDouble1", -99.0);
        state13.parameters.add("Tree1State3ParametersDouble2", double.class).set("Tree1State3ParametersDouble2", -99.0);
        state13.parameters.add("Tree1State3ParametersInt", int.class).set("Tree1State3ParametersInt", -99);
        state13.copyParameterBindingsOnTick = true;
        data1.addPropertyBinding(
                sub1.parametersId, "Tree1StateSub1ParametersInt", state13.parametersId, "Tree1State3ParametersInt");
        StateTreeEditorNode<PrintValue> state13Task1 =
                printValue(state13, "Tree1State3Task1", -1, data1, data1.rootParametersId, "Tree1GlobalInt");
        printValue(state13, "Tree1State3Task2", -2, data1, sub1.parametersId, "Tree1StateSub1ParametersInt");
        printValue(state13, "Tree1State3Task3", -3, data1, tree1Global1.id, "value");
        printValue(state13, "Tree1State3Task4", -4, data1, state13Task1.id, "value");
        state13.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        StateTreeEditorState state12 = root1.addChildState("Tree1State2");
        state12.type = StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data1, state12, StateTreeStateLink.to(sub1));
        state12.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        StateTreeEditorOps.setParametersPropertyOverridden(data1, state12, sub1Int, true);
        state12.copyParameterBindingsOnTick = true;
        assertTrue(StateTreeEditorOps.defaultParameters(data1, state12) != null, "Parameter is invalid");
        data1.addPropertyBinding(tree1Global1.id, "value", state12.parametersId, "Tree1StateSub1ParametersInt");
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        assertTrue(new TestContext(tree1, instanceData).isValid());
        TestContext exec = new TestContext(tree1, instanceData);
        StateTreePropertyBag five = tree1.defaultParameters.copy();
        five.set("Tree1GlobalInt", 5);
        assertEquals(RUNNING, exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withGlobalParameters(five)));
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree2StateRoot", "Tree2State1");
        for (String task : new String[] {
            "Tree1GlobalTask1",
            "Tree1GlobalTask2",
            "Tree1StateRootTask1",
            "Tree1StateRootTask2",
            "Tree1StateRootTask3",
            "Tree2GlobalTask1",
            "Tree2GlobalTask2",
            "Tree2StateRootTask1",
            "Tree2StateRootTask2",
            "Tree2StateRootTask3",
            "Tree2State1Task1",
            "Tree2State1Task2",
            "Tree2State1Task3",
            "Tree2State1Task4"
        }) {
            assertLog(exec, exec.expect(task, "EnterState5"), "Start should enter " + task);
        }
        exec.logClear();

        exec = new TestContext(tree1, instanceData);
        StateTreePropertyBag six = tree1.defaultParameters.copy();
        six.set("Tree1GlobalInt", 6);
        instanceData.setGlobalParameters(six);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1State2", "Tree1StateSub1", "Tree1State3");
        for (String task : new String[] {
            "Tree1GlobalTask1",
            "Tree1GlobalTask2",
            "Tree1StateRootTask1",
            "Tree1StateRootTask2",
            "Tree1StateRootTask3",
            "Tree2GlobalTask1",
            "Tree2GlobalTask2",
            "Tree2StateRootTask1",
            "Tree2StateRootTask2",
            "Tree2StateRootTask3",
            "Tree2State1Task1",
            "Tree2State1Task2",
            "Tree2State1Task3",
            "Tree2State1Task4"
        }) {
            assertLog(exec, exec.expect(task, "Tick6"), "Tick should tick " + task);
        }
        for (String task : new String[] {
            "Tree1StateSub1Task1", "Tree1State3Task1", "Tree1State3Task2", "Tree1State3Task3", "Tree1State3Task4"
        }) {
            assertLog(exec, exec.expect(task, "EnterState6"), "Tick should enter " + task);
        }
        new TestContext(tree1, instanceData).stop();
    }

    /** A Print Value task on {@code state} named {@code name}, its value {@code value} unless bound from the source given. */
    private static StateTreeEditorNode<PrintValue> printValue(
            StateTreeEditorState state,
            String name,
            int value,
            StateTreeEditorData data,
            UUID sourceId,
            String sourcePath) {
        StateTreeEditorNode<PrintValue> task = state.addTask(new PrintValue(name));
        task.<PrintValueData>getInstanceData().value = value;
        data.addPropertyBinding(sourceId, sourcePath, task.id, "value");
        return task;
    }

    /**
     * LK-09 {@code System.StateTree.LinkedAsset.AccessGlobalInstanceData}: a weak context made in a linked
     * asset's global task while that asset is being selected reaches the task's data from a task of the frame above
     * entering before the asset's frame is — through the selection it was made in.
     */
    @Test
    void lk09_accessGlobalInstanceData() {
        TestAssets assets = new TestAssets();
        Runnable[] state1OnEnter = {null};
        boolean[] delegateCalled = {false};
        StateTreeEditorData data2 = newEditorData();
        data2.addGlobalTask(new PrintValue("Tree2GlobalTask1")).<PrintValueData>getInstanceData().value = 77;
        StateTreeEditorNode<PrintValue> global2 = data2.addGlobalTask(new PrintValue("Tree2GlobalTask2"));
        global2.<PrintValueData>getInstanceData().value = 88;
        global2.getNode().customEnterStateFunc = (context, node) -> {
            assertEquals(
                    88,
                    context.getInstanceData(node, PrintValueData.class).value,
                    "Tree2GlobalTask2 instance data is not 88");
            StateTreeWeakExecutionContext weak = context.makeWeakExecutionContext();
            state1OnEnter[0] = () -> {
                StateTreeStrongExecutionContext strong = weak.makeStrongReadOnlyExecutionContext();
                PrintValueData data = strong.getInstanceData(PrintValueData.class);
                assertTrue(data != null, "Tree2GlobalTask2 instance data is nullptr");
                assertEquals(88, data.value, "Tree2GlobalTask2 instance data is not 88");
                delegateCalled[0] = true;
            };
        };
        data2.addSubTree("Tree2StateRoot")
                .addTask(new PrintValue("Tree2StateRootTask1"))
                .<PrintValueData>getInstanceData()
                .value = 99;
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        data1.addGlobalTask(new PrintValue("Tree1GlobalTask1")).<PrintValueData>getInstanceData().value = 11;
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        root1.addTask(new PrintValue("Tree1StateRootTask1")).<PrintValueData>getInstanceData().value = 22;
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        StateTreeEditorNode<PrintValue> state1Task = state1.addTask(new PrintValue("Tree1State1Task1"));
        state1Task.<PrintValueData>getInstanceData().value = 33;
        state1Task.getNode().customEnterStateFunc = (context, node) -> {
            assertEquals(
                    33,
                    context.getInstanceData(node, PrintValueData.class).value,
                    "Tree1State1Task1 instance data is not 33");
            if (state1OnEnter[0] != null) {
                state1OnEnter[0].run();
            }
        };
        linkAsset(data1, state1.addChildState("Tree1State2"), "tree2");
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree1, instanceData);
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree1State2", "Tree2StateRoot");
        assertLog(exec, exec.expect("Tree1GlobalTask1", "EnterState11"), "Start should enter Tree1GlobalTask1");
        assertLog(exec, exec.expect("Tree1StateRootTask1", "EnterState22"), "Start should enter Tree1StateRootTask1");
        assertLog(exec, exec.expect("Tree1State1Task1", "EnterState33"), "Start should enter Tree1State1Task1");
        assertLog(exec, exec.expect("Tree2GlobalTask1", "EnterState77"), "Start should enter Tree2GlobalTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask2", "EnterState88"), "Start should enter Tree2GlobalTask2");
        assertLog(exec, exec.expect("Tree2StateRootTask1", "EnterState99"), "Start should enter Tree2StateRootTask1");
        assertTrue(delegateCalled[0], "Start should enter bDelegateCalled");
        exec.logClear();
        new TestContext(tree1, instanceData).stop();
    }

    /**
     * LK-10 {@code System.StateTree.LinkedAsset.FinishGlobalTasks} (the default-CVar round): the asset's global
     * tasks completing — Any — complete the Linked Asset state, its own states not ticked that tick (L.14); the tree's own
     * global tasks completing end the tree.
     */
    @Test
    void lk10_finishGlobalTasks() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.globalTasksCompletion = StateTreeTypes.TasksCompletion.ANY;
        data2.addGlobalTask(new PrintValue("Tree2GlobalTask1")).<PrintValueData>getInstanceData().value = 1;
        for (int i = 2; i <= 6; i++) {
            Stand stand = new Stand("Tree2GlobalTask" + i);
            stand.ticksToCompletion = 99;
            data2.addGlobalTask(stand);
        }
        Stand global7 = new Stand("Tree2GlobalTask7");
        global7.ticksToCompletion = 2;
        global7.tickCompletionResult = StateTreeRunStatus.SUCCEEDED;
        data2.addGlobalTask(global7);
        data2.addSubTree("Tree2StateRoot")
                .addTask(new PrintValue("Tree2StateRootTask1"))
                .<PrintValueData>getInstanceData()
                .value = 1;
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        data1.addGlobalTask(new PrintValue("Tree1GlobalTask1")).<PrintValueData>getInstanceData().value = 1;
        Stand tree1Global2 = new Stand("Tree1GlobalTask2");
        tree1Global2.ticksToCompletion = 4;
        tree1Global2.tickCompletionResult = StateTreeRunStatus.SUCCEEDED;
        data1.addGlobalTask(tree1Global2);
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        root1.addTask(new PrintValue("Tree1StateRootTask1")).<PrintValueData>getInstanceData().value = 1;
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        linkAsset(data1, state1, "tree2");
        state1.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        StateTreeEditorState state2 = root1.addChildState("Tree1State2");
        state2.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        Stand state2Task = new Stand("Tree1State2Task1");
        state2Task.ticksToCompletion = 10;
        state2Task.tickCompletionResult = StateTreeRunStatus.SUCCEEDED;
        state2.addTask(state2Task);
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        assertTrue(new TestContext(tree1, instanceData).isValid());
        TestContext exec = new TestContext(tree1, instanceData);
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree2StateRoot");
        assertLog(exec, exec.expect("Tree1GlobalTask1", "EnterState1"), "Start should enter Tree1GlobalTask1");
        assertLog(exec, exec.expect("Tree1GlobalTask2", "EnterState"), "Start should enter Tree1GlobalTask2");
        assertLog(exec, exec.expect("Tree1StateRootTask1", "EnterState1"), "Start should enter Tree1StateRootTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask1", "EnterState1"), "Start should enter Tree2GlobalTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask7", "EnterState"), "Start should enter Tree2GlobalTask7");
        assertLog(exec, exec.expect("Tree2StateRootTask1", "EnterState1"), "Start should enter Tree2StateRootTask1");

        exec = new TestContext(tree1, instanceData);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree2StateRoot");
        assertLog(exec, exec.expect("Tree1GlobalTask1", "Tick1"), "Tick should tick Tree1GlobalTask1");
        assertLog(exec, exec.expect("Tree1GlobalTask2", "Tick"), "Tick should tick Tree1GlobalTask2");
        assertLog(exec, exec.expect("Tree1StateRootTask1", "Tick1"), "Tick should tick Tree1StateRootTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask1", "Tick1"), "Tick should tick Tree2GlobalTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask7", "Tick"), "Tick should tick Tree2GlobalTask7");
        assertLog(exec, exec.expect("Tree2StateRootTask1", "Tick1"), "Tick should tick Tree2StateRootTask1");

        exec = new TestContext(tree1, instanceData);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1State2");
        assertLog(exec, exec.expect("Tree1GlobalTask1", "Tick1"), "Tick should tick Tree1GlobalTask1");
        assertLog(exec, exec.expect("Tree1GlobalTask2", "Tick"), "Tick should tick Tree1GlobalTask2");
        assertLog(exec, exec.expect("Tree1StateRootTask1", "Tick1"), "Tick should tick Tree1StateRootTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask1", "Tick1"), "Tick should tick Tree2GlobalTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask7", "Tick"), "Tick should tick Tree2GlobalTask7");
        assertNoLog(exec, exec.expect("Tree2StateRootTask1", "Tick1"), "Tick not should tick Tree2StateRootTask1");
        assertLog(exec, exec.expect("Tree2StateRootTask1", "ExitState1"), "Tick should ExitState Tree2StateRootTask1");
        assertLog(exec, exec.expect("Tree2GlobalTask7", "ExitState"), "Tick should ExitState Tree2GlobalTask7");
        assertLog(exec, exec.expect("Tree2GlobalTask1", "ExitState1"), "Tick should ExitState Tree2GlobalTask1");
        assertLog(exec, exec.expect("Tree1State2Task1", "EnterState"), "Start should enter Tree2State2Task1");

        assertEquals(RUNNING, new TestContext(tree1, instanceData).tick(1.0f));
        assertEquals(
                StateTreeRunStatus.SUCCEEDED,
                new TestContext(tree1, instanceData).tick(1.0f),
                "the tree's own global tasks completed");
        new TestContext(tree1, instanceData).stop();
    }

    /**
     * Not one of Unreal's tests — L.14 ({@code TriggerTransitions}): a linked asset's global task failing completes the
     * Linked Asset state with Failed, and the completion transitions are looked for from there — the asset's own states'
     * not looked at.
     */
    @Test
    void aLinkedAssetsGlobalTaskFailingFailsTheLinkedAssetState() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        Stand global2 = new Stand("Tree2Global");
        global2.tickCompletionResult = StateTreeRunStatus.FAILED;
        data2.addGlobalTask(global2);
        StateTreeEditorState root2 = data2.addSubTree("Tree2Root");
        StateTreeEditorState child2 = root2.addChildState("Tree2Child");
        root2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, child2);
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeEditorState succeeded = root.addChildState("Succeeded");
        StateTreeEditorState failed = root.addChildState("Failed");
        linked.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, succeeded);
        linked.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, failed);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Tree2Root", "Tree2Child");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(exec, exec.expect("Tree2Global", "Tick"), "the asset's global task ticked, and failed");
        assertActive(exec, "Root", "Failed");
        exec.stop();
    }

    /**
     * LK-13 {@code System.StateTree.LinkedAsset.AutoCompleted}: an asset whose root is itself a Linked Asset
     * state; the completion goes up through two frames, and going back to the same Linked Asset state enters both frames
     * again, in the same tick.
     */
    @Test
    void lk13_autoCompleted() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data3 = newEditorData();
        StateTreeEditorState state3 = data3.addSubTree("Tree3State1");
        Stand task3 = new Stand("Tree3State1Task1");
        task3.ticksToCompletion = 1;
        state3.addTask(task3);
        state3.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        assets.compile("tree3", data3);

        StateTreeEditorData data2 = assets.adopt("tree2", newEditorData());
        linkAsset(data2, data2.addSubTree("Tree2State1", StateType.LINKED_ASSET), "tree3");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        StateTreeEditorState state1 = root1.addChildState("Tree1State1");
        linkAsset(data1, state1, "tree2");
        StateTreeEditorState state2 = root1.addChildState("Tree1State2");
        Stand state2Task = new Stand("Tree1State2Task1");
        state2Task.enterStateResult = StateTreeRunStatus.SUCCEEDED;
        state2.addTask(state2Task);
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state1);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("Tree3State1Task1", "EnterState"), "StateTree should enter Tree3State1Task1");
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree2State1", "Tree3State1");
        exec.logClear();

        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(exec, exec.expect("Tree3State1Task1", "ExitState"), "Tree3State1Task1 left");
        assertLog(exec, exec.expect("Tree1State2Task1", "EnterState"), "Tree1State2Task1 entered");
        assertLog(exec, exec.expect("Tree1State2Task1", "ExitState"), "Tree1State2Task1 left");
        assertLog(exec, exec.expect("Tree3State1Task1", "EnterState"), "Tree3State1Task1 entered again");
        assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree2State1", "Tree3State1");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-14 {@code System.StateTree.LinkedAsset.EventTransitionInParentTree}: an event sent before the tick is
     * still there after the asset's Succeeded runs the transitions again from the frame above, and wins there.
     */
    @Test
    void lk14_eventTransitionInParentTree() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData laData = newEditorData();
        laData.addSubTree("LARoot").addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED).priority =
                StateTreeTypes.TransitionPriority.CRITICAL;
        assets.compile("la_tree", laData);

        StateTreeEditorData data = assets.adopt("main_tree", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        linkAsset(data, state1, "la_tree");
        state1.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG1, TransitionType.GOTO_STATE, state2);
        StateTree tree = assets.compile("main_tree", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "State1", "LARoot");
        exec.logClear();
        exec.sendEvent(StateTreeTestSupport.TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.logClear();
        exec.stop();
    }

    /**
     * LK-16 {@code System.StateTree.LinkedAsset.DeepSubtreeChain}: eleven frames, no cap on them; ten linked
     * assets complete one after another inside one transition pass.
     */
    @Test
    void lk16_deepSubtreeChain() {
        TestAssets assets = new TestAssets();
        String next = null;
        for (int i = 10; i >= 1; i--) {
            StateTreeEditorData laData = assets.adopt("la" + i, newEditorData());
            StateTreeEditorState laRoot = laData.addSubTree("LA" + i + "Root");
            if (next != null) {
                linkAsset(laData, laRoot, next);
            }
            boolean onTick = i % 2 == 0;
            laRoot.addTransition(
                    onTick ? TransitionTrigger.ON_TICK : TransitionTrigger.ON_STATE_COMPLETED,
                    TransitionType.SUCCEEDED);
            assets.compile("la" + i, laData);
            next = "la" + i;
        }
        StateTreeEditorData data = assets.adopt("main_tree", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        linkAsset(data, state1, "la1");
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        StateTree tree = assets.compile("main_tree", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(
                exec,
                "Root",
                "State1",
                "LA1Root",
                "LA2Root",
                "LA3Root",
                "LA4Root",
                "LA5Root",
                "LA6Root",
                "LA7Root",
                "LA8Root",
                "LA9Root",
                "LA10Root");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.28: an asset saved again with other root parameters, the tree linking it not compiled
     * again: its Linked Asset state is not entered — one error, the next state taken — until the tree follows the new
     * parameters and is compiled again (Unreal: a dev assert as it lays the data out, and a Link that fails).
     */
    @Test
    void anAssetSavedWithOtherParametersIsNotEnteredUntilTheTreeFollowsThem() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("P", int.class);
        data2.addSubTree("Tree2Root").addTask(new Stand("Tree2Task"));
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        root.addChildState("Fallback").addTask(new Stand("FallbackTask"));
        StateTree tree1 = assets.compile("tree1", data1);

        data2.rootParameters.add("Q", int.class);
        assets.compile("tree2", data2);
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        expectError("does not match the linked asset parameters", 1);
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Fallback");
        exec.stop();

        StateTreeEditorOps.updateParametersFromLinkedSubtree(data1, linked);
        tree1 = assets.compile("tree1", data1);
        exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Tree2Root");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SelectStateInternal_LinkedAsset}: the tree linking an asset not compiled again,
     * the asset saved again with no states is not entered, with Unreal's error; an asset that is gone, silently (L.23) —
     * the next state taken either way.
     */
    @Test
    void aLinkedAssetThatHasNoStatesOrIsGoneIsNotEntered() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root");
        assets.compile("tree2", data2);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        linkAsset(data1, root.addChildState("Linked"), "tree2");
        root.addChildState("Fallback").addTask(new Stand("FallbackTask"));
        StateTree tree1 = assets.compile("tree1", data1);

        assets.compile("tree2", newEditorData());
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        expectError("The linked State Tree is invalid.", 1);
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Fallback");
        exec.stop();

        assets.remove("tree2");
        exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Fallback");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code FStateTreeCompiler::CreateStateTransitions}: a Linked Asset state may not link an
     * asset of another schema class, nor its own tree.
     */
    @Test
    void aLinkedAssetOfAnotherSchemaOrTheTreeItselfDoesNotCompile() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = new StateTreeEditorData();
        data2.schema = new StateTreeTestSupport.TestSchema2();
        data2.addSubTree("Tree2Root");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState linked = data1.addSubTree("Root").addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertEquals(null, StateTreeTestSupport.tryCompile(data1, log));
        assertTrue(
                log.toString()
                        .contains("Linked State Tree asset 'tree2' must have same schema class as this asset. "
                                + "Linked asset has 'TestSchema2', expected 'TestSchema'."),
                log::toString);

        StateTreeEditorOps.setLinkedStateAsset(data1, linked, "tree1");
        log = new StateTreeCompilerLog();
        assertEquals(null, StateTreeTestSupport.tryCompile(data1, log));
        assertTrue(
                log.toString()
                        .contains("It is not allowed to link to the same tree, as it might create infinite loop."),
                log::toString);
    }

    /** A task that says which tree's external data it was handed as it enters and ticks — its text item, then the log. */
    private static final class ReadsExternalText extends StateTreeTaskBase {
        StateTreeLinker.Handle<StringBuilder> textHandle;
        StateTreeLinker.Handle<StateTreeTestFixtures.TestLog> logHandle;

        ReadsExternalText() {}

        ReadsExternalText(String name) {
            this.name = name;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            textHandle = linker.linkExternalData(StringBuilder.class);
            logHandle = linker.linkExternalData(StateTreeTestFixtures.TestLog.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            context.getExternalData(logHandle).log(name, "Text=" + context.getExternalData(textHandle));
            return RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            context.getExternalData(logHandle).log(name, "TickText=" + context.getExternalData(textHandle));
            return RUNNING;
        }
    }

    /** A context that hands each tree a text item of the tree's name, and the log. */
    private static TestContext textContext(StateTree tree, StateTreeInstanceData instanceData) {
        TestContext exec = new TestContext(tree, instanceData);
        exec.setExternalDataCollector((context, stateTree, descs, out) -> {
            for (int i = 0; i < descs.size(); i++) {
                out[i] = descs.get(i).type() == StateTreeTestFixtures.TestLog.class
                        ? exec.testLog
                        : new StringBuilder(stateTree.name());
            }
            return true;
        });
        return exec;
    }

    /**
     * Not one of Unreal's tests — {@code CollectActiveExternalData}, {@code CollectExternalData} and
     * {@code SelectStateInternal_LinkedAsset}: a linked asset's nodes are handed their asset's external data, collected for
     * it — not the tree above's, which lays its items out otherwise — as it is entered, and on every tick after, each made
     * with a context of its own as the component makes them.
     */
    @Test
    void aLinkedAssetsNodesAreHandedItsOwnExternalData() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root").addTask(new ReadsExternalText("Tree2Task"));
        assets.compile("tree2", data2);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        root.addTask(new PrintValue("Tree1Task"));
        linkAsset(data1, root.addChildState("Linked"), "tree2");
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = textContext(tree1, instanceData);
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Tree2Root");
        assertLog(exec, exec.expect("Tree2Task", "Text=tree2"), "the asset's own text item");
        exec = textContext(tree1, instanceData);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(exec, exec.expect("Tree2Task", "TickText=tree2"), "and as it ticks");
        textContext(tree1, instanceData).stop();
    }

    /**
     * Not one of Unreal's tests — {@code CollectExternalData}: a linked asset missing a required external item is not
     * entered — no error, the next state taken — and the context that found it missing does not ask for it again.
     */
    @Test
    void aLinkedAssetMissingARequiredExternalItemIsNotEnteredNorAskedForAgain() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root").addTask(new ReadsExternalText("Tree2Task"));
        assets.compile("tree2", data2);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeEditorState other = root.addChildState("Other");
        other.addTask(new StateTreeTestFixtures.StandNoTick("OtherTask"));
        other.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked);
        StateTree tree1 = assets.compile("tree1", data1);

        int[] asked = {0};
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        exec.setExternalDataCollector((context, tree, descs, out) -> {
            if (tree.name().equals("tree2")) {
                asked[0]++;
            }
            for (int i = 0; i < descs.size(); i++) {
                if (descs.get(i).type() == StateTreeTestFixtures.TestLog.class) {
                    out[i] = exec.testLog;
                }
            }
            return true;
        });
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Other");
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Other");
        assertEquals(1, asked[0], "asked once over two tries: what is missing is kept");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code CollectExternalData}: a collector that cannot hand a linked asset its external
     * data fails that try only — Unreal returns before keeping it — so the same context asks again, and enters the asset
     * once it can.
     */
    @Test
    void aLinkedAssetsExternalDataIsAskedForAgainAfterTheCollectorFailed() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root").addTask(new ReadsExternalText("Tree2Task"));
        assets.compile("tree2", data2);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeEditorState other = root.addChildState("Other");
        other.addTask(new StateTreeTestFixtures.StandNoTick("OtherTask"));
        other.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked);
        StateTree tree1 = assets.compile("tree1", data1);

        boolean[] ready = {false};
        int[] asked = {0};
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        exec.setExternalDataCollector((context, tree, descs, out) -> {
            if (tree.name().equals("tree2")) {
                asked[0]++;
                if (!ready[0]) {
                    return false;
                }
            }
            for (int i = 0; i < descs.size(); i++) {
                out[i] = descs.get(i).type() == StateTreeTestFixtures.TestLog.class
                        ? exec.testLog
                        : new StringBuilder(tree.name());
            }
            return true;
        });
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Other");
        ready[0] = true;
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        assertLog(exec, exec.expect("Tree2Task", "Text=tree2"), "entered with its data");
        assertEquals(2, asked[0], "asked again after the collector failed");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.13 ({@code SelectStateInternal_LinkedAsset}): inside a linked asset its own selection
     * rules apply, "a transition outside the frame should not impact the current frame": a Force Changed transition to a
     * state below a kept Linked Asset state (L.1 — the selection ends in the asset) keeps the asset's root, Sustained. The
     * transition is on the root: one on the Linked Asset state itself has it in the source's path, which Unreal keeps
     * state by state without looking at its type ({@code SelectStateFromSourceInternal}) — the state below it is entered
     * then, the asset left.
     */
    @Test
    void aTransitionsRulesDoNotReachIntoALinkedAsset() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root").addTask(new StateTreeTestFixtures.StandNoTick("Tree2Task"));
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        // compiled with Unreal's warning ("Linked State cannot have child states…"), and a transition target
        StateTreeEditorState under = linked.addChildState("Under");
        root.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG1, TransitionType.GOTO_STATE, under)
                        .reactivateTargetState =
                StateTreeTypes.ReactivateRule.FORCE_CHANGED;
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Tree2Root");
        exec.logClear();
        exec.sendEvent(StateTreeTestSupport.TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        assertLog(
                exec,
                exec.expect("Tree2Task", "ExitState=Sustained").then("Tree2Task", "EnterState=Sustained"),
                "the asset's root kept, by the asset's rules");
        assertNoLog(exec, exec.expect("Tree2Task", "EnterState=Changed"), "the transition's Force Changed stops at it");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.7 ({@code UpdateInstanceData}): a Linked Asset state made again while it runs (its
     * asset completed it, its transition back to itself) has its selection's copy land in the instance it replaces; the
     * new instance starts from the asset's default parameters — not its own, whose override is lost.
     */
    @Test
    void aLinkedAssetStateMadeAgainWhileItRunsTakesTheAssetsDefaults() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("P", int.class).set("P", 10);
        UUID p = data2.rootParameters.entry("P").id();
        StateTreeEditorState root2 = data2.addSubTree("Tree2Root");
        StateTreeEditorNode<PrintValue> task2 = root2.addTask(new PrintValue("Tree2Task"));
        data2.addPropertyBinding(data2.rootParametersId, "P", task2.id, "value");
        Stand done = new Stand("Done");
        done.ticksToCompletion = 1;
        root2.addTask(done);
        root2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState linked = data1.addSubTree("Root").addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeEditorOps.setParametersPropertyOverridden(data1, linked, p, true);
        linked.parameters.set("P", 30);
        linked.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, linked);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("Tree2Task", "EnterState30"), "entered new: its own parameters");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        assertLog(
                exec,
                exec.expect("Tree2Task", "ExitState30").then("Tree2Task", "EnterState10"),
                "made again while it ran: the asset's defaults");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code EnterState} for a Linked Asset state (the Linked state's is in
     * {@code StateTreeBindingTest}): made again as a new instance, its selection-time copy lands in the instance it
     * replaces and the new one starts from the asset's defaults (L.7) — the asset reads what the state is bound to only
     * because entering copies the bindings again.
     */
    @Test
    void aLinkedAssetStateMadeAgainCopiesItsParameterBindingsAsItIsEntered() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("P", int.class).set("P", 10);
        StateTreeEditorNode<PrintValue> task2 = data2.addSubTree("Tree2Root").addTask(new PrintValue("Tree2Task"));
        data2.addPropertyBinding(data2.rootParametersId, "P", task2.id, "value");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        ((StateTreeTestSupport.TestSchema) data1.schema).rules =
                StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
        data1.rootParameters.add("Seven", int.class).set("Seven", 7);
        StateTreeEditorState linked = data1.addSubTree("Root").addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        data1.addPropertyBinding(data1.rootParametersId, "Seven", linked.parametersId, "P");
        linked.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("Tree2Task", "EnterState7"), "a new Linked Asset state: its selection's copy");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        assertLog(
                exec,
                exec.expect("Tree2Task", "ExitState7").then("Tree2Task", "EnterState7"),
                "made again: entering copied the bindings again, over the asset's 10");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code CopyAllBindingsOnActiveInstances} for a Linked Asset state (the Linked state's is
     * in {@code StateTreeBindingTest}): its parameter bindings are copied again before anything exits, so the asset's
     * tasks leave with what it reads now.
     */
    @Test
    void aLinkedAssetStatesParameterBindingsAreCopiedAgainBeforeItsAssetExits() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("P", int.class);
        StateTreeEditorNode<PrintValue> task2 = data2.addSubTree("Tree2Root").addTask(new PrintValue("Tree2Task"));
        data2.addPropertyBinding(data2.rootParametersId, "P", task2.id, "value");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        Stand counter = new Stand("Counter");
        counter.ticksToCompletion = 100;
        StateTreeEditorNode<Stand> counterNode = root.addTask(counter);
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        data1.addPropertyBinding(counterNode.id, "currentTick", linked.parametersId, "P");
        StateTreeEditorState other = root.addChildState("Other");
        linked.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, other);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("Tree2Task", "EnterState0"), "selected with the counter at 0");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Other");
        assertLog(exec, exec.expect("Tree2Task", "ExitState1"), "leaving: copied again, the counter at 1");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code FStateTreeInstanceStorage::AddExecutionRuntimeData}: a linked asset's execution
     * runtime data is one block per asset for the run, kept from one frame of it to the next until Reset — not one per
     * frame, nor the tree above's.
     */
    @Test
    void aLinkedAssetsExecutionRuntimeDataIsOneBlockForTheRun() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorNode<PrintValue> task2 = data2.addSubTree("Tree2Root").addTask(new PrintValue("Tree2Task"));
        task2.getNode().customEnterStateFunc = (context, node) ->
                ((StateTreeTestFixtures.PrintValueRuntimeData) context.getExecutionRuntimeData(node)).value++;
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState first = root.addChildState("First");
        StateTreeEditorState second = root.addChildState("Second");
        linkAsset(data1, first, "tree2");
        linkAsset(data1, second, "tree2");
        first.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE);
        second.addTransition(TransitionTrigger.ON_TICK, TransitionType.NEXT_STATE);
        root.addChildState("Last").addTask(new PrintValue("Tree1Task"));
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("Tree2Task", "EnterStateExec=0"), "the asset's block, new");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Second", "Tree2Root");
        assertLog(exec, exec.expect("Tree2Task", "EnterStateExec=1"), "another frame of it: the same block");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Last");
        assertLog(exec, exec.expect("Tree1Task", "EnterStateExec=0"), "the tree's own node: the tree's own block");
        exec.stop();
    }

    // ---- what a linked asset's frame holds is let go (doc 52 §4.6, §4.19.2 — not Unreal's, whose objects are
    // collected)

    /**
     * Tree2: a global task keeping a mark with its data, and one that says when it exits; its root, a task standing — the
     * root refusing to be entered unless {@code rootEnters}.
     */
    private static TestAssets markedAsset(boolean rootEnters) {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data2 = newEditorData();
        data2.addGlobalTask(new StateTreeOtherRootTest.Marked("Tree2Marked"));
        data2.addGlobalTask(new StateTreeTestFixtures.StandNoTick("Tree2Stand"));
        StateTreeEditorState root2 = data2.addSubTree("Tree2Root");
        root2.addTask(new StateTreeTestFixtures.StandNoTick("Tree2Task"));
        if (!rootEnters) {
            root2.addEnterCondition(new BoolCond("Never")).<BoolCond.Data>getInstanceData().success = false;
        }
        assets.compile("tree2", data2);
        StateTreeOtherRootTest.Marked.DROPPED.clear();
        StateTreeOtherRootTest.Marked.made = 0;
        return assets;
    }

    /** Tree1: Idle, its event transition to Pick, under which the asset that cannot be entered, then — when given — Other. */
    private static StateTree pickTree(TestAssets assets, boolean withOther) {
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState idle = root.addChildState("Idle");
        idle.addTask(new StateTreeTestFixtures.StandNoTick("IdleTask"));
        StateTreeEditorState pick = root.addChildState("Pick");
        linkAsset(data1, pick.addChildState("Linked"), "tree2");
        if (withOther) {
            pick.addChildState("Other").addTask(new StateTreeTestFixtures.StandNoTick("OtherTask"));
        }
        idle.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG1, TransitionType.GOTO_STATE, pick);
        return assets.compile("tree1", data1);
    }

    @Test
    void aTransitionEnteredLetsGoOfTheGlobalsDataOfALinkedAssetItsSelectionCouldNotEnter() {
        StateTree tree1 = pickTree(markedAsset(false), true);
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Pick", "Other");
        assertLog(
                exec,
                exec.expect("Tree2Stand", "EnterState=Changed").then("Tree2Stand", "ExitStopped"),
                "started for the selection, stopped as its root could not be entered");
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "their data let go with the selection");
        exec.stop();
    }

    @Test
    void aTransitionThatCannotSelectLetsGoOfTheGlobalsDataOfTheLinkedAssetItTried() {
        StateTree tree1 = pickTree(markedAsset(false), false);
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Idle");
        assertLog(
                exec,
                exec.expect("Tree2Stand", "EnterState=Changed").then("Tree2Stand", "ExitStopped"),
                "started for the selection, stopped as its root could not be entered");
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "their data let go with the selection");
        exec.stop();
    }

    @Test
    void aLinkedAssetsGlobalsDataIsLetGoOnceAsATransitionLeavesItsFrame() {
        TestAssets assets = markedAsset(true);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        StateTreeEditorState other = root.addChildState("Other");
        other.addTask(new StateTreeTestFixtures.StandNoTick("OtherTask"));
        linked.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG1, TransitionType.GOTO_STATE, other);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertEquals(List.of(), StateTreeOtherRootTest.Marked.DROPPED);
        exec.sendEvent(StateTreeTestSupport.TAG1);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Other");
        assertLog(exec, exec.expect("Tree2Stand", "ExitState=Changed"), "the asset's globals stopped");
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "and their data let go");
        exec.stop();
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "once");
    }

    @Test
    void aSelectionTakenOverHasTheLinkedAssetsGlobalsItStartedStoppedAndLetGo() {
        TestAssets assets = markedAsset(true);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorState state3 = root.addChildState("State3");
        state3.addTask(new StateTreeTestFixtures.StandNoTick("State3Task"));
        linkAsset(data1, linked, "tree2");
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked).priority =
                StateTreeTypes.TransitionPriority.LOW;
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, state3).priority =
                StateTreeTypes.TransitionPriority.HIGH;
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State3");
        assertLog(
                exec,
                exec.expect("Tree2Stand", "EnterState=Changed").then("Tree2Stand", "ExitStopped"),
                "started for the selection, stopped as another took its place");
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "their data let go");
        exec.stop();
    }

    @Test
    void aSelectionTakenOverByATransitionToNoStateLeavesItsLinkedAssetsGlobalsAsUnrealDoesButLetsTheirDataGo() {
        TestAssets assets = markedAsset(true);
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        state1.addTask(new StateTreeTestFixtures.StandNoTick("State1Task"));
        StateTreeEditorState linked = root.addChildState("Linked");
        linkAsset(data1, linked, "tree2");
        state1.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked).priority =
                StateTreeTypes.TransitionPriority.LOW;
        // a transition to no state only blocks — and takes the place of the lower one (RequestTransitionInternal, L.9)
        root.addTransition(TransitionTrigger.ON_TICK, TransitionType.NONE).priority =
                StateTreeTypes.TransitionPriority.HIGH;
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start());
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State1");
        assertLog(exec, exec.expect("Tree2Stand", "EnterState=Changed"), "started for the selection");
        assertNoLog(exec, exec.expect("Tree2Stand", "ExitState"), "never stopped, as Unreal's (L.9)");
        assertEquals(List.of("1"), StateTreeOtherRootTest.Marked.DROPPED, "but their data let go");
        exec.stop();
    }

    /**
     * LK-17 {@code System.StateTree.LinkedAsset.ReselectOnCompletion}: a Linked Asset state going back to
     * itself as its asset completes is made again, its asset's frame with it, every time.
     */
    @Test
    void lk17_reselectOnCompletion() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData laData = newEditorData();
        laData.addSubTree("LARoot").addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        assets.compile("la_tree", laData);

        StateTreeEditorData data = assets.adopt("main_tree", newEditorData());
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState linked = root.addChildState("LinkedState");
        linkAsset(data, linked, "la_tree");
        linked.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, linked);
        StateTree tree = assets.compile("main_tree", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(RUNNING, exec.start());
        assertActive(exec, "Root", "LinkedState", "LARoot");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f), "Tick 1 should complete with Running");
        assertActive(exec, "Root", "LinkedState", "LARoot");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f), "Tick 2 should complete with Running");
        assertActive(exec, "Root", "LinkedState", "LARoot");
        exec.logClear();
        exec.stop();
    }

    // ---- overrides by tag (doc 52 §4.19.4)

    /** Unreal's {@code Overrides.AddOverride(Tag, Reference)}, the reference made of {@code tree}. */
    private static StateTreeReferenceOverrides overrides(GameplayTag tag, StateTree tree) {
        StateTreeReferenceOverrides overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(tag, StateTreeReference.of(tree));
        return overrides;
    }

    /**
     * LK-11 {@code System.StateTree.LinkedAsset.Override}: a tagged Linked Asset state runs the override for its tag only
     * as it is made — one that runs keeps its asset; its parameters bound to, or bound from into its enter condition, keep
     * it from being overridden ({@code FStateTreeCompiler::CreateStateRecursive}). Not ported yet: Unreal's last step binds
     * into a property reference on the second condition's node — it comes with property references (BD-08).
     */
    @Test
    void lk11_override() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data3 = newEditorData();
        data3.rootParameters.add("B", int.class);
        printValue(data3.addSubTree("Tree3Root"), "Tree3RootTask1", -3, data3, data3.rootParametersId, "B");
        StateTree tree3 = assets.compile("tree3", data3);

        StateTreeEditorData data2 = newEditorData();
        data2.rootParameters.add("A", int.class);
        StateTreeEditorState root2 = data2.addSubTree("Tree2Root");
        StateTreeEditorState state21 = root2.addChildState("Tree2State1");
        state21.addTask(new Stand("Tree2State1Task1"));
        printValue(state21, "Tree2State1Task2", 0, data2, data2.rootParametersId, "A");
        state21.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        printValue(root2.addChildState("Tree2State2"), "Tree2State2Task1", 0, data2, data2.rootParametersId, "A");
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        data1.rootParameters.add("Int1Param", int.class);
        StateTreeEditorState state1 = data1.addSubTree("Tree1Root1").addChildState("Tree1State1");
        state1.tag = StateTreeTestSupport.TAG1;
        linkAsset(data1, state1, "tree2");
        StateTreeEditorNode<CondPrintValue> condition1 =
                state1.addEnterCondition(new CondPrintValue("Tree1State2Condition1"));
        PropertyBindingPath condition1Path = PropertyBindingPath.parse(condition1.id, "value");
        // Unreal's has property references, which a binding into (its last step) comes with
        state1.addEnterCondition(new BoolCond("Tree1State2Condition2"));
        PropertyBindingPath parameterPath = PropertyBindingPath.parse(state1.parametersId, "A");
        data1.addPropertyBinding(PropertyBindingPath.parse(data1.rootParametersId, "Int1Param"), parameterPath);
        StateTree tree1 = assets.compile("tree1", data1);

        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid(), "StateTree should init");
        StateTreePropertyBag globalParameters = tree1.defaultParameters.copy();
        globalParameters.set("Int1Param", 11);
        assertEquals(RUNNING, exec.start(StartParameters.DEFAULT.withGlobalParameters(globalParameters)));
        assertLog(exec, exec.expect("Tree2State1Task1", "EnterState"), "StateTree should tick Tree2State1Task1");
        assertLog(exec, exec.expect("Tree2State1Task2", "EnterState11"), "StateTree should tick Tree2State1Task2");
        exec.logClear();
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, tree3));
        // Tree2State1Task1 completes, on to Tree2State2; Tree1State1 does not complete
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(exec, exec.expect("Tree2State2Task1", "EnterState11"), "StateTree should tick Tree2State2Task1");
        exec.logClear();
        exec.stop();
        exec.logClear();
        // the override still set, the state's parameters bound to: not overridden
        globalParameters.set("Int1Param", 33);
        assertEquals(RUNNING, exec.start(StartParameters.DEFAULT.withGlobalParameters(globalParameters)));
        assertLog(exec, exec.expect("Tree2State1Task2", "EnterState33"), "StateTree should tick Tree2State1Task2");
        exec.logClear();
        exec.stop();

        // its parameter bound from into its enter condition: not overridden
        data1.removePropertyBinding(parameterPath);
        data1.addPropertyBinding(parameterPath, condition1Path);
        recompileAndStartTree(assets, data1, tree3, false);
        // nothing bound to or from its parameters: overridden
        data1.removePropertyBinding(condition1Path);
        recompileAndStartTree(assets, data1, tree3, true);
    }

    /** LK-11's {@code RecompileAndStartTree}: Tree1 compiled again and started with the override — in Tree3, or still Tree2. */
    private static void recompileAndStartTree(
            TestAssets assets, StateTreeEditorData data1, StateTree tree3, boolean overridden) {
        StateTree tree1 = assets.compile("tree1", data1);
        TestContext exec = new TestContext(tree1, new StateTreeInstanceData());
        assertTrue(exec.isValid(), "StateTree should init");
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, tree3));
        assertEquals(RUNNING, exec.start(), "Start should complete with Running");
        if (overridden) {
            assertActive(exec, "Tree1Root1", "Tree1State1", "Tree3Root");
        } else {
            assertActive(exec, "Tree1Root1", "Tree1State1", "Tree2Root", "Tree2State1");
        }
        exec.stop();
        exec.logClear();
    }

    /**
     * LK-12 {@code System.StateTree.LinkedAsset.ReenterWithDifferentAsset}: a Linked Asset state with no asset of its own
     * runs the override for its tag; the override changed as it runs, its transition back to itself runs the new tree only
     * when the state is made again (Reselected State Creates New States) — kept, it keeps the tree it runs (L.10). The two
     * trees' parameters are not the same.
     */
    @Test
    void lk12_reenterWithDifferentAsset() {
        for (int index = 0; index < 4; index++) {
            int rules = StateTreeTypes.SelectionRules.NONE;
            if (index % 2 == 1) {
                rules |= StateTreeTypes.SelectionRules.COMPLETED_TRANSITION_STATES_CREATE_NEW_STATES
                        | StateTreeTypes.SelectionRules.COMPLETED_STATE_BEFORE_TRANSITION_SOURCE_FAILS_TRANSITION;
            }
            if (index >= 2) {
                rules |= StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
            }
            TestAssets assets = new TestAssets();
            StateTreeEditorData dataA = newEditorData();
            ((StateTreeTestSupport.TestSchema) dataA.schema).rules = rules;
            dataA.rootParameters.add("A", boolean.class);
            dataA.addSubTree("RootA").addTask(new Stand("TaskA"));
            StateTree treeA = assets.compile("tree_a", dataA);
            StateTreeEditorData dataB = newEditorData();
            ((StateTreeTestSupport.TestSchema) dataB.schema).rules = rules;
            dataB.rootParameters.add("B", int.class);
            dataB.addSubTree("RootB").addTask(new Stand("TaskB"));
            StateTree treeB = assets.compile("tree_b", dataB);
            StateTreeEditorData data = assets.adopt("tree", newEditorData());
            ((StateTreeTestSupport.TestSchema) data.schema).rules = rules;
            StateTreeEditorState stateMain = data.addSubTree("Root").addChildState("StateMain");
            stateMain.type = StateType.LINKED_ASSET;
            stateMain.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, stateMain);
            stateMain.tag = StateTreeTestSupport.TAG1;
            StateTree tree = assets.compile("tree", data);

            TestContext exec = new TestContext(tree, new StateTreeInstanceData());
            exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeA));
            assertTrue(exec.isValid(), "StateTree should init");
            assertEquals(RUNNING, exec.start(), "Start should complete with Running");
            assertLog(exec, exec.expect("TaskA", "EnterState"), "StateTree should enter TaskA (rules " + rules + ")");
            exec.logClear();
            exec.tick(0.1f);
            assertLog(exec, exec.expect("TaskA", "EnterState"), "StateTree should enter TaskA (rules " + rules + ")");
            exec.logClear();
            exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeB));
            exec.tick(0.1f);
            if ((rules & StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES) != 0) {
                assertLog(
                        exec, exec.expect("TaskB", "EnterState"), "StateTree should enter TaskB (rules " + rules + ")");
            } else {
                assertLog(
                        exec, exec.expect("TaskA", "EnterState"), "StateTree should enter TaskA (rules " + rules + ")");
            }
            exec.stop();
        }
    }

    /** Editor data of the test schema under {@code rules}, with one subtree, {@code root}. */
    private static StateTreeEditorData ruledData(int rules, String root) {
        StateTreeEditorData data = newEditorData();
        ((StateTreeTestSupport.TestSchema) data.schema).rules = rules;
        data.addSubTree(root);
        return data;
    }

    /**
     * Not one of Unreal's tests — L.7 with an override ({@code SelectStateInternal}, {@code UpdateInstanceData}): a Linked
     * Asset state that runs, made again, runs the new override's tree from the parameters it gets as it is entered — the
     * tree's defaults when the instance it replaces has parameters (an override's values lost, as Unreal's), the
     * override's values when that has none, an empty bag being no struct to Unreal; made new after a Stop and Start, the
     * override's values — the overrides stay with the context.
     */
    @Test
    void aLinkedAssetStateMadeAgainWhileItRunsTakesTheOverridesValuesOnlyWhereItHadNone() {
        int rules = StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
        TestAssets assets = new TestAssets();
        StateTreeEditorData noParameters = ruledData(rules, "RootA0");
        noParameters.subTrees.get(0).addTask(new Stand("TaskA0"));
        StateTree treeA0 = assets.compile("tree_a0", noParameters);
        StateTreeEditorData withParameters = ruledData(rules, "RootA1");
        withParameters.rootParameters.add("A", boolean.class);
        withParameters.subTrees.get(0).addTask(new Stand("TaskA1"));
        StateTree treeA1 = assets.compile("tree_a1", withParameters);
        StateTreeEditorData dataB = ruledData(rules, "RootB");
        dataB.rootParameters.add("B", int.class);
        printValue(dataB.subTrees.get(0), "TaskB", -1, dataB, dataB.rootParametersId, "B");
        StateTree treeB = assets.compile("tree_b", dataB);
        StateTreeReference referenceB = StateTreeReference.of(treeB);
        referenceB.setPropertyOverridden(treeB.defaultParameters.entry("B").id(), true);
        referenceB.getParameters().set("B", 5);
        StateTreeReferenceOverrides overridesB = new StateTreeReferenceOverrides();
        overridesB.addOverride(StateTreeTestSupport.TAG1, referenceB);

        StateTreeEditorData data = assets.adopt("tree", ruledData(rules, "Root"));
        StateTreeEditorState stateMain = data.subTrees.get(0).addChildState("StateMain");
        stateMain.type = StateType.LINKED_ASSET;
        stateMain.tag = StateTreeTestSupport.TAG1;
        stateMain.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, stateMain);
        StateTree tree = assets.compile("tree", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeA0));
        assertEquals(RUNNING, exec.start());
        exec.setLinkedStateTreeOverrides(overridesB);
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateMain", "RootB");
        assertLog(
                exec,
                exec.expect("TaskB", "EnterState5"),
                "the instance it replaced had no parameters: the override's");
        exec.stop();

        exec = new TestContext(tree, new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeA1));
        assertEquals(RUNNING, exec.start());
        exec.setLinkedStateTreeOverrides(overridesB);
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateMain", "RootB");
        assertLog(
                exec,
                exec.expect("TaskB", "EnterState0"),
                "the instance it replaced had parameters: the tree's defaults");
        assertNoLog(exec, exec.expect("TaskB", "EnterState5"), "the override's values lost");
        exec.stop();
        exec.logClear();
        assertEquals(RUNNING, exec.start());
        assertLog(exec, exec.expect("TaskB", "EnterState5"), "made new after Stop and Start: the overrides still set");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.7 ({@code IsHandleSourceValid} in {@code StateTreeInstanceData.cpp}): a Linked Asset
     * state made again while it runs, now to run a tree of other parameters, still holds the instance it replaces as the
     * new tree's evaluators and global tasks start for the selection — not that tree's parameters: read as none, so
     * neither the old tree's value of a parameter of the same name nor a value of another type is copied, where Unreal
     * asserts (the struct-type check in {@code FPropertyBindingBindingCollection::CopyProperty}); entered, its new
     * instance is the tree's.
     */
    @Test
    void aTreeRunByALinkedAssetStateMadeAgainReadsNoneOfTheParametersItReplaces() {
        int rules = StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
        TestAssets assets = new TestAssets();
        // the names of tree B's, not its parameters: one of its type, one of another
        StateTreeEditorData dataA = ruledData(rules, "RootA");
        dataA.rootParameters.add("P", int.class).set("P", 7);
        dataA.rootParameters.add("Q", String.class).set("Q", "x");
        dataA.subTrees.get(0).addTask(new StateTreeTestFixtures.StandNoTick("TaskA"));
        StateTree treeA = assets.compile("tree_a", dataA);
        StateTreeEditorData dataB = ruledData(rules, "RootB");
        dataB.rootParameters.add("P", int.class).set("P", 3);
        dataB.rootParameters.add("Q", int.class).set("Q", 4);
        StateTreeEditorNode<StateTreeTestFixtures.EvalA> evalB =
                dataB.addEvaluator(new StateTreeTestFixtures.EvalA("EvalB"));
        dataB.addPropertyBinding(dataB.rootParametersId, "Q", evalB.id, "floatA");
        StateTreeEditorNode<PrintValue> globalB = dataB.addGlobalTask(new PrintValue("GlobalB"));
        globalB.<PrintValueData>getInstanceData().value = -1;
        dataB.addPropertyBinding(dataB.rootParametersId, "P", globalB.id, "value");
        dataB.subTrees.get(0).addTask(new StateTreeTestFixtures.StandNoTick("TaskB"));
        StateTree treeB = assets.compile("tree_b", dataB);

        StateTreeEditorData data = assets.adopt("tree", ruledData(rules, "Root"));
        StateTreeEditorState stateMain = data.subTrees.get(0).addChildState("StateMain");
        stateMain.type = StateType.LINKED_ASSET;
        stateMain.tag = StateTreeTestSupport.TAG1;
        stateMain.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, stateMain);
        StateTree tree = assets.compile("tree", data);

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeA));
        assertEquals(RUNNING, exec.start());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, treeB));
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "StateMain", "RootB");
        assertLog(exec, exec.expect("GlobalB", "EnterState-1"), "started on the old instance: nothing copied");
        exec.logClear();
        assertEquals(RUNNING, exec.tick(0.1f));
        assertLog(exec, exec.expect("GlobalB", "Tick3"), "entered: the tree's parameters");
        exec.stop();
    }

    /**
     * Tree3: a root parameter B its root's task says as it enters; tree1: Idle, its event transition to a tagged Linked Asset
     * state linking tree2, and Fallback.
     */
    private static TestAssets overriddenAssets() {
        TestAssets assets = new TestAssets();
        StateTreeEditorData data3 = newEditorData();
        data3.rootParameters.add("B", int.class);
        printValue(data3.addSubTree("Tree3Root"), "Tree3Task", -3, data3, data3.rootParametersId, "B");
        assets.compile("tree3", data3);
        StateTreeEditorData data2 = newEditorData();
        data2.addSubTree("Tree2Root").addTask(new StateTreeTestFixtures.StandNoTick("Tree2Task"));
        assets.compile("tree2", data2);

        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root = data1.addSubTree("Root");
        StateTreeEditorState idle = root.addChildState("Idle");
        idle.addTask(new StateTreeTestFixtures.StandNoTick("IdleTask"));
        StateTreeEditorState linked = root.addChildState("Linked");
        linked.tag = StateTreeTestSupport.TAG1;
        linkAsset(data1, linked, "tree2");
        root.addChildState("Fallback").addTask(new StateTreeTestFixtures.StandNoTick("FallbackTask"));
        idle.addTransition(TransitionTrigger.ON_EVENT, StateTreeTestSupport.TAG2, TransitionType.GOTO_STATE, linked);
        assets.compile("tree1", data1);
        return assets;
    }

    /**
     * Not one of Unreal's tests — {@code SelectStateInternal}: an override's parameters, as its reference holds them, are
     * what its tree is run with — the values set there, the others the tree's; the context keeps a copy of the table it
     * was given, as Unreal's takes it by value.
     */
    @Test
    void anOverridesParametersAreWhatItsTreeIsRunWith() {
        TestAssets assets = overriddenAssets();
        StateTree tree3 = assets.get("tree3");
        StateTreeReference reference = StateTreeReference.of(tree3);
        reference.setPropertyOverridden(tree3.defaultParameters.entry("B").id(), true);
        reference.getParameters().set("B", 5);
        StateTreeReferenceOverrides overrides = new StateTreeReferenceOverrides();
        overrides.addOverride(StateTreeTestSupport.TAG1, reference);

        TestContext exec = new TestContext(assets.get("tree1"), new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides);
        overrides.reset();
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree3Root");
        assertLog(exec, exec.expect("Tree3Task", "EnterState5"), "the override's value of B");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — L.16 ({@code GetLinkedStateTreeOverrideForTag}): an override is found by the state's tag
     * or a tag above it — Unreal's {@code MatchesTag}, though its item calls the tag exact; not by a tag below it.
     */
    @Test
    void anOverrideIsFoundByTheStatesTagOrOneAboveIt() {
        TestAssets assets = overriddenAssets();
        GameplayTag above = GameplayTag.of("Test.StateTree");
        TestContext exec = new TestContext(assets.get("tree1"), new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(above, assets.get("tree3")));
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree3Root");
        exec.stop();

        exec = new TestContext(assets.get("tree1"), new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(GameplayTag.of("Test.StateTree.Tag.Below"), assets.get("tree3")));
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SelectStateInternal} with {@code SelectStateInternal_LinkedAsset}: an override
     * naming no tree leaves its state with nothing to run — not entered, silently: the transition to it is not taken.
     */
    @Test
    void anOverrideOfNoTreeLeavesItsStateWithNothingToRun() {
        TestAssets assets = overriddenAssets();
        TestContext exec = new TestContext(assets.get("tree1"), new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, null));
        assertEquals(RUNNING, exec.start());
        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Idle");
        exec.stop();
    }

    /** A schema whose trees need a context item — one this tree's schema does not hand them. */
    private static final class ContextSchema extends StateTreeSchema {
        @Override
        public List<ContextDataDesc> contextData() {
            return List.of(new ContextDataDesc("Actor", Object.class));
        }
    }

    /**
     * Not one of Unreal's tests — {@code SetLinkedStateTreeOverrides}: an override whose tree cannot run here turns the
     * whole table down with its error and takes the one set before off — the extension told, as it is when the overrides
     * change; a table turned down when there were none changes nothing.
     */
    @Test
    void anOverrideThatCannotRunHereTurnsTheTableDownAndTakesTheOldOneOff() {
        TestAssets assets = overriddenAssets();
        StateTree empty = assets.compile("empty", newEditorData());
        StateTreeEditorData needsContext = new StateTreeEditorData();
        needsContext.schema = new ContextSchema();
        needsContext.addSubTree("ContextRoot");
        StateTree contextTree = assets.compile("context", needsContext);

        List<StateTreeReferenceOverrides> told = new ArrayList<>();
        StateTreeExecutionExtension extension = new StateTreeExecutionExtension() {
            @Override
            public void scheduleNextTick(StateTreeScheduledTick.Reason reason) {}

            @Override
            public void onLinkedStateTreeOverridesSet(StateTreeReferenceOverrides overrides) {
                told.add(overrides);
            }
        };
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(assets.get("tree1"), instanceData);
        assertEquals(RUNNING, exec.start(StartParameters.DEFAULT.withExtension(extension)));
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, assets.get("tree3")));
        assertEquals(1, told.size(), "told of the overrides set");
        expectError("trying to set override 'empty' but the tree is not initialized properly.", 1);
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, empty));
        assertEquals(2, told.size(), "told they were taken off");
        assertEquals(List.of(), told.get(1).getOverrideItems());
        expectError("trying to set override 'context' but the tree context data is not compatible.", 1);
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, contextTree));
        assertEquals(2, told.size(), "none set, none taken off: nothing told");

        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code SetLinkedStateTreeOverrides}: no table takes the overrides off, and the extension
     * is not told — Unreal tells it only when the table set has overrides in it.
     */
    @Test
    void noTableTakesTheOverridesOffWithoutTellingTheExtension() {
        TestAssets assets = overriddenAssets();
        int[] told = {0};
        StateTreeExecutionExtension extension = new StateTreeExecutionExtension() {
            @Override
            public void scheduleNextTick(StateTreeScheduledTick.Reason reason) {}

            @Override
            public void onLinkedStateTreeOverridesSet(StateTreeReferenceOverrides overrides) {
                told[0]++;
            }
        };
        TestContext exec = new TestContext(assets.get("tree1"), new StateTreeInstanceData());
        assertEquals(RUNNING, exec.start(StartParameters.DEFAULT.withExtension(extension)));
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, assets.get("tree3")));
        exec.setLinkedStateTreeOverrides(null);
        assertEquals(1, told[0], "told of the table set, not of none");
        exec.sendEvent(StateTreeTestSupport.TAG2);
        assertEquals(RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Tree2Root");
        exec.stop();
    }

    /** A schema whose trees need one context item, of the class it is made with. */
    private static final class TypedContextSchema extends StateTreeSchema {
        private final Class<?> type;

        TypedContextSchema(Class<?> type) {
            this.type = type;
        }

        @Override
        public List<ContextDataDesc> contextData() {
            return List.of(new ContextDataDesc("Actor", type));
        }
    }

    /** A tree whose schema needs one context item of {@code contextType}, with a root and nothing else. */
    private static StateTree typedTree(TestAssets assets, String ref, Class<?> contextType) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new TypedContextSchema(contextType);
        data.addSubTree(ref + "Root");
        return assets.compile(ref, data);
    }

    /**
     * Not one of Unreal's tests — L.17 ({@code SetLinkedStateTreeOverrides}): an override's tree must take the context
     * this tree hands it — each of its items a class this tree's item is, or under — the other way round from the check as
     * the state is selected ({@code SelectStateInternal_LinkedAsset}).
     */
    @Test
    void anOverridesTreeMustTakeTheContextThisTreeHandsIt() {
        TestAssets assets = new TestAssets();
        StateTree handsString = typedTree(assets, "hands_string", String.class);
        StateTree handsObject = typedTree(assets, "hands_object", Object.class);

        TestContext exec = new TestContext(handsString, new StateTreeInstanceData());
        expectError("trying to set override 'hands_object' but the tree context data is not compatible.", 1);
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, handsObject));
        assertTrue(
                exec.getLinkedStateTreeOverrideForTag(StateTreeTestSupport.TAG1) == null, "an Object is not a String");

        exec = new TestContext(handsObject, new StateTreeInstanceData());
        exec.setLinkedStateTreeOverrides(overrides(StateTreeTestSupport.TAG1, handsString));
        assertTrue(
                exec.getLinkedStateTreeOverrideForTag(StateTreeTestSupport.TAG1) != null,
                "a String is an Object: taken");
    }
}
