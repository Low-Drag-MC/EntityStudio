package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/** <b>Unreal's {@code StateTreeWeakContextTest.cpp}, ported</b> ({@code ue-test-suite.md} §3.12). */
class StateTreeWeakContextTest extends StateTreeTestBase {

    /**
     * WC-02's {@code FTestContext} (WCT:255-387): a weak context per node, made as the node enters — the eighteen read in a
     * row, a value or −1 where the strong context made from it finds nothing.
     */
    private static final class InstanceDataContexts {
        final StateTreeWeakExecutionContext[] contexts = new StateTreeWeakExecutionContext[18];
        boolean secondTree2Trigger;

        InstanceDataContexts() {
            Arrays.fill(contexts, StateTreeWeakExecutionContext.EMPTY);
        }

        /** Which are evaluators — read as Eval Custom's IntA — and which tasks — Print Value's Value. */
        private static final Set<Integer> EVALUATORS = Set.of(0, 1, 6, 7, 12, 13);

        int[] readAll() {
            int[] values = new int[contexts.length];
            for (int i = 0; i < contexts.length; i++) {
                StateTreeStrongExecutionContext strong = contexts[i].makeStrongReadOnlyExecutionContext();
                if (EVALUATORS.contains(i)) {
                    StateTreeTestFixtures.EvalAData data =
                            strong.getInstanceData(StateTreeTestFixtures.EvalAData.class);
                    values[i] = data != null ? data.intA : -1;
                } else {
                    StateTreeTestFixtures.PrintValueData data =
                            strong.getInstanceData(StateTreeTestFixtures.PrintValueData.class);
                    values[i] = data != null ? data.value : -1;
                }
            }
            return values;
        }

        String readAllToString() {
            StringBuilder out = new StringBuilder("{");
            int[] values = readAll();
            for (int i = 0; i < values.length; i++) {
                out.append(i == 0 ? "" : ", ").append(values[i]);
            }
            return out.append('}').toString();
        }

        /** Unreal's {@code ExepectData}: every value, −1 but where {@code valid} lists it. */
        static String expect(int[] all, int... valid) {
            Set<Integer> set = new HashSet<>();
            for (int index : valid) {
                set.add(index);
            }
            StringBuilder out = new StringBuilder("AccessData:{");
            for (int i = 0; i < all.length; i++) {
                out.append(i == 0 ? "" : ", ").append(set.contains(i) ? all[i] : -1);
            }
            return out.append('}').toString();
        }

        void log(
                StateTreeExecutionContext context,
                StateTreeLinker.Handle<StateTreeTestFixtures.TestLog> logHandle,
                String name) {
            context.getExternalData(logHandle).log(name, "AccessData:" + readAllToString());
        }

        /** Unreal's {@code UE_STATETREE_TEST_CUSTOMENTERSTATEFUNC_2}: the first or the second Tree2's slot. */
        void enter(
                StateTreeExecutionContext context,
                StateTreeLinker.Handle<StateTreeTestFixtures.TestLog> logHandle,
                String name,
                int first,
                int second) {
            contexts[secondTree2Trigger ? second : first] = context.makeWeakExecutionContext();
            log(context, logHandle, name);
        }
    }

    /**
     * WC-02 {@code System.StateTree.WeakContext.InstanceData} (WCT:224-778): weak contexts of every node of a tree and of the
     * asset its Linked Asset states link — two of them, one after the other: made in the asset's evaluators and global tasks
     * while it is being selected, they reach their data before its frame runs; each one's data goes the moment its node has
     * exited, not before; those of an asset's frame that was left read nothing afterwards.
     */
    @Test
    void wc02_instanceData() {
        InstanceDataContexts test = new InstanceDataContexts();
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();

        // Tree 2
        StateTreeEditorData data2 = newEditorData();
        StateTreeTestFixtures.EvalCustom tree2Eval1 = data2.addEvaluator(
                        new StateTreeTestFixtures.EvalCustom("Tree2GlobalEval1"))
                .getNode();
        data2.evaluators.getLast().<StateTreeTestFixtures.EvalAData>getInstanceData().intA = 201;
        tree2Eval1.customEnterStateFunc = (context, node) -> test.enter(context, node.logHandle, node.name, 6, 12);
        tree2Eval1.customTickFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        tree2Eval1.customExitStateFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        StateTreeTestFixtures.EvalCustom tree2Eval2 = data2.addEvaluator(
                        new StateTreeTestFixtures.EvalCustom("Tree2GlobalEval2"))
                .getNode();
        data2.evaluators.getLast().<StateTreeTestFixtures.EvalAData>getInstanceData().intA = 202;
        tree2Eval2.customEnterStateFunc = (context, node) -> test.enter(context, node.logHandle, node.name, 7, 13);
        tree2Eval2.customTickFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        tree2Eval2.customExitStateFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        printTask(data2.addGlobalTask(new PrintValue("Tree2GlobalTask1")), 203, test, 8, 14);
        printTask(data2.addGlobalTask(new PrintValue("Tree2GlobalTask2")), 204, test, 9, 15);
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        root2.addTask(new PrintValue("Tree2RootTask1")).<StateTreeTestFixtures.PrintValueData>getInstanceData().value =
                211;
        root2.addTask(new PrintValue("Tree2RootTask2")).<StateTreeTestFixtures.PrintValueData>getInstanceData().value =
                212;
        StateTreeEditorState state21 = root2.addChildState("Tree2State1");
        StateTreeEditorNode<PrintValue> state21Task1 = state21.addTask(new PrintValue("Tree2State1Task1"));
        printTask(state21Task1, 221, test, 10, 16);
        BiConsumer<StateTreeExecutionContext, PrintValue> enter21 = state21Task1.getNode().customEnterStateFunc;
        state21Task1.getNode().customEnterStateFunc = (context, node) -> {
            enter21.accept(context, node);
            if (!test.secondTree2Trigger) {
                context.getInstanceData(node, StateTreeTestFixtures.PrintValueData.class).enterStateRunStatus =
                        StateTreeRunStatus.FAILED;
                test.secondTree2Trigger = true;
            }
        };
        printTask(state21.addTask(new PrintValue("Tree2State1Task2")), 222, test, 11, 17);
        assets.compile("tree2", data2);

        // Tree 1
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeTestFixtures.EvalCustom tree1Eval1 = data1.addEvaluator(
                        new StateTreeTestFixtures.EvalCustom("Tree1GlobalEval1"))
                .getNode();
        data1.evaluators.getLast().<StateTreeTestFixtures.EvalAData>getInstanceData().intA = 101;
        tree1Eval1.customEnterStateFunc = (context, node) -> test.enter(context, node.logHandle, node.name, 0, 0);
        tree1Eval1.customTickFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        tree1Eval1.customExitStateFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        StateTreeTestFixtures.EvalCustom tree1Eval2 = data1.addEvaluator(
                        new StateTreeTestFixtures.EvalCustom("Tree1GlobalEval2"))
                .getNode();
        data1.evaluators.getLast().<StateTreeTestFixtures.EvalAData>getInstanceData().intA = 102;
        tree1Eval2.customEnterStateFunc = (context, node) -> test.enter(context, node.logHandle, node.name, 1, 1);
        tree1Eval2.customTickFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        tree1Eval2.customExitStateFunc = (context, node) -> test.log(context, node.logHandle, node.name);
        printTask(data1.addGlobalTask(new PrintValue("Tree1GlobalTask1")), 103, test, 2, 2);
        printTask(data1.addGlobalTask(new PrintValue("Tree1GlobalTask2")), 104, test, 3, 3);
        StateTreeEditorState root1 = data1.addSubTree("Tree1StateRoot");
        root1.addTask(new PrintValue("Tree1RootTask1")).<StateTreeTestFixtures.PrintValueData>getInstanceData().value =
                111;
        root1.addTask(new PrintValue("Tree1RootTask2")).<StateTreeTestFixtures.PrintValueData>getInstanceData().value =
                112;
        StateTreeEditorState state11 = root1.addChildState("Tree1State1");
        state11.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;
        printTask(state11.addTask(new PrintValue("Tree1State1Task1")), 121, test, 4, 4);
        printTask(state11.addTask(new PrintValue("Tree1State1Task2")), 122, test, 5, 5);
        StateTreeEditorState state12 = state11.addChildState("Tree1State2");
        StateTreeEditorState state13 = state12.addChildState("Tree1State3");
        state13.type = StateTreeTypes.StateType.LINKED_ASSET;
        StateTreeEditorOps.setLinkedStateAsset(data1, state13, "tree2");
        state13.addTransition(
                StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED, StateTreeTypes.TransitionType.NEXT_STATE);
        StateTreeEditorState state14 = state12.addChildState("Tree1State4");
        state14.type = StateTreeTypes.StateType.LINKED_ASSET;
        StateTreeEditorOps.setLinkedStateAsset(data1, state14, "tree2");
        state12.addChildState("Tree1State5");
        // Unreal's test puts the "State5" task on State4 (WCT:647-650): a task on a Linked Asset state (L.2)
        state14.addTask(new PrintValue("Tree1State5Task1"))
                .<StateTreeTestFixtures.PrintValueData>getInstanceData()
                .value = 155;
        StateTree tree1 = assets.compile("tree1", data1);

        int[] all = {101, 102, 103, 104, 121, 122, 201, 202, 203, 204, 221, 222, 201, 202, 203, 204, 221, 222};
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        assertTrue(new TestContext(tree1, instanceData).isValid());
        TestContext exec = new TestContext(tree1, instanceData);
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(
                exec, "Tree1StateRoot", "Tree1State1", "Tree1State2", "Tree1State3", "Tree2StateRoot", "Tree2State1");
        assertLog(
                exec,
                exec.expect("Tree1GlobalEval1", InstanceDataContexts.expect(all, 0))
                        .then("Tree1GlobalEval2", InstanceDataContexts.expect(all, 0, 1))
                        .then("Tree1GlobalTask1", InstanceDataContexts.expect(all, 0, 1, 2))
                        .then("Tree1GlobalTask2", InstanceDataContexts.expect(all, 0, 1, 2, 3))
                        .then("Tree1State1Task1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 6, 7, 8, 9))
                        .then("Tree1State1Task2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9)),
                "Tree1's nodes, the asset's globals reached from its frame not yet running");
        assertLog(
                exec,
                exec.expect("Tree2GlobalEval1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 6))
                        .then("Tree2GlobalEval2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 6, 7))
                        .then("Tree2GlobalTask1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 6, 7, 8))
                        .then("Tree2GlobalTask2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 6, 7, 8, 9))
                        .then("Tree2State1Task1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)),
                "Tree2's nodes as selection started them, then its states");
        assertNoLog(
                exec,
                exec.expect("Tree2State1Task2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)),
                "Tree2State1Task2 is not entered: Task1 failed");
        assertEquals(
                List.of(101, 102, 103, 104, 121, 122, 201, 202, 203, 204, 221, -1, -1, -1, -1, -1, -1, -1),
                Arrays.stream(test.readAll()).boxed().toList(),
                "After enter");

        exec = new TestContext(tree1, instanceData);
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(
                exec, "Tree1StateRoot", "Tree1State1", "Tree1State2", "Tree1State4", "Tree2StateRoot", "Tree2State1");
        StateTreeTestSupport.TestContext.LogOrder order = exec.expect("Tree2GlobalTask2", "Tick204")
                .then("Tree2GlobalTask2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10));
        assertLog(exec, order, "Tick");
        // the second Tree2 entered
        order = order.then("Tree2GlobalEval1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12))
                .then("Tree2GlobalEval2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13))
                .then(
                        "Tree2GlobalTask1",
                        InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13, 14))
                .then(
                        "Tree2GlobalTask2",
                        InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13, 14, 15));
        assertLog(exec, order, "Tick Enter new tree");
        // the first Tree2 left: each node's data gone right after its own exit
        order = order.then("Tree2State1Task1", "ExitState221")
                .then(
                        "Tree2State1Task1",
                        InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 13, 14, 15))
                .then("Tree2RootTask1", "ExitState211")
                .then(
                        "Tree2GlobalTask2",
                        InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 12, 13, 14, 15))
                .then("Tree2GlobalTask1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 8, 12, 13, 14, 15))
                .then("Tree2GlobalEval2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 7, 12, 13, 14, 15))
                .then("Tree2GlobalEval1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 6, 12, 13, 14, 15));
        assertLog(exec, order, "Exit first tree2");
        // the second Tree2's states entered
        order = order.then("Tree2RootTask1", "EnterState211")
                .then("Tree2State1Task1", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 12, 13, 14, 15, 16))
                .then("Tree2State1Task2", InstanceDataContexts.expect(all, 0, 1, 2, 3, 4, 5, 12, 13, 14, 15, 16, 17));
        assertLog(exec, order, "Enter second tree2");
        assertEquals(
                List.of(101, 102, 103, 104, 121, 122, -1, -1, -1, -1, -1, -1, 201, 202, 203, 204, 221, 222),
                Arrays.stream(test.readAll()).boxed().toList(),
                "After the tick");
        new TestContext(tree1, instanceData).stop();
    }

    /** A Print Value task of {@code value} whose enter keeps a weak context in slot {@code first}, or {@code second}. */
    private static void printTask(
            StateTreeEditorNode<PrintValue> task, int value, InstanceDataContexts test, int first, int second) {
        task.<StateTreeTestFixtures.PrintValueData>getInstanceData().value = value;
        PrintValue node = task.getNode();
        node.customEnterStateFunc = (context, n) -> test.enter(context, n.logHandle, n.name, first, second);
        node.customTickFunc = (context, n) -> test.log(context, n.logHandle, n.name);
        node.customExitStateFunc = (context, n) -> test.log(context, n.logHandle, n.name);
    }

    /** Unreal's {@code FWeakContext} (:25-34). */
    private static final class WeakContexts {
        StateTreeWeakExecutionContext globalTask = StateTreeWeakExecutionContext.EMPTY;
        StateTreeWeakExecutionContext rootTask = StateTreeWeakExecutionContext.EMPTY;
        StateTreeWeakExecutionContext state1Task = StateTreeWeakExecutionContext.EMPTY;
        StateTreeWeakExecutionContext state2Task = StateTreeWeakExecutionContext.EMPTY;
        boolean globalFinishTaskSuccessOnTick;
        boolean state1FinishTaskFailOnTick;
    }

    /** WC-01 {@code System.StateTree.WeakContext.FinishTask}. */
    @Test
    void wc01_finishTask() {
        WeakContexts weak = new WeakContexts();
        StateTreeEditorData data = newEditorData();
        PrintValue global =
                data.addGlobalTask(new PrintValue("Tree1GlobalTask")).getNode();
        global.customEnterStateFunc = (context, task) -> weak.globalTask = context.makeWeakExecutionContext();
        global.customTickFunc = (context, task) -> {
            if (weak.globalFinishTaskSuccessOnTick) {
                weak.globalTask.finishTask(FinishTaskType.SUCCEEDED);
            }
        };
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        root.addTask(new PrintValue("Tree1RootTask")).getNode().customEnterStateFunc =
                (context, task) -> weak.rootTask = context.makeWeakExecutionContext();
        StateTreeEditorState state1 = root.addChildState("Tree1State1");
        PrintValue state1Task =
                state1.addTask(new PrintValue("Tree1State1Task")).getNode();
        state1Task.customEnterStateFunc = (context, task) -> weak.state1Task = context.makeWeakExecutionContext();
        state1Task.customTickFunc = (context, task) -> {
            if (weak.state1FinishTaskFailOnTick) {
                weak.state1Task.finishTask(FinishTaskType.FAILED);
            }
        };
        StateTreeEditorState state2 = state1.addChildState("Tree1State2");
        state2.addTask(new PrintValue("Tree1State2Task")).getNode().customEnterStateFunc =
                (context, task) -> weak.state2Task = context.makeWeakExecutionContext();

        StateTree tree = compile(data);
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        // every step a new context on the same instance data, as Unreal's: each starts with an empty log
        assertTrue(new TestContext(tree, instanceData).isValid(), "StateTree should init");
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.RUNNING, exec.start());
            assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree1State2");
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask", "EnterState0")
                            .then("Tree1RootTask", "EnterState0")
                            .then("Tree1State1Task", "EnterState0")
                            .then("Tree1State2Task", "EnterState0"),
                    "Start should EnterState");
        }
        // everything ticks, no transitions
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree1State2");
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask", "Tick0")
                            .then("Tree1RootTask", "Tick0")
                            .then("Tree1State1Task", "Tick0")
                            .then("Tree1State2Task", "Tick0"),
                    "Tick should Tick");
        }
        // the global task finishes inside its own tick
        {
            weak.globalFinishTaskSuccessOnTick = true;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.SUCCEEDED, exec.tick(0.1f), "Tick should complete with Succeeded");
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask", "Tick0")
                            .then("Tree1State2Task", "ExitState0")
                            .then("Tree1State1Task", "ExitState0")
                            .then("Tree1RootTask", "ExitState0"),
                    "Tick should Tick");
            weak.globalFinishTaskSuccessOnTick = false;
        }
        StateTreeWeakExecutionContext firstRunState1 = weak.state1Task;
        new TestContext(tree, instanceData).start();
        // ours: a handle from the run before is not this run's, though the same state is active again
        assertTrue(!firstRunState1.makeStrongExecutionContext().isValid(), "a handle from the previous run");
        assertTrue(weak.state1Task.makeStrongExecutionContext().isValid(), "the one captured again");
        // the global task finished outside the tick
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertTrue(weak.globalTask.finishTask(FinishTaskType.FAILED));
            assertEquals(StateTreeRunStatus.FAILED, exec.tick(0.1f), "Tick should complete with Failed");
            assertNoLog(exec, exec.expect("Tree1GlobalTask", "Tick0"), "Tick should not Tick");
            assertNoLog(exec, exec.expect("Tree1RootTask", "Tick0"), "Tick should not Tick");
            assertLog(
                    exec,
                    exec.expect("Tree1State2Task", "ExitState0")
                            .then("Tree1State1Task", "ExitState0")
                            .then("Tree1RootTask", "ExitState0"),
                    "Tick should Tick");
        }
        new TestContext(tree, instanceData).start();
        // a state task finishes inside its tick
        {
            StateTreeWeakExecutionContext beforeReselect = weak.state1Task;
            weak.state1FinishTaskFailOnTick = true;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f), "Tick should complete with Running");
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask", "Tick0")
                            .then("Tree1RootTask", "Tick0")
                            .then("Tree1State1Task", "Tick0")
                            .then("Tree1State2Task", "ExitState0")
                            .then("Tree1State1Task", "ExitState0")
                            .then("Tree1RootTask", "ExitState0"),
                    "Tick should Tick");
            // sic: Unreal resets the global flag here, so the state flag stays set for the next step
            weak.globalFinishTaskSuccessOnTick = false;
            // ours: State1 exited and was entered again — the old activation's handle is gone
            assertTrue(!beforeReselect.makeStrongExecutionContext().isValid(), "the activation before the reselect");
        }
        // a state task finished outside the tick (its handle re-made when State1 was entered again)
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertTrue(weak.state1Task.finishTask(FinishTaskType.SUCCEEDED));
            assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f), "Tick should complete with Running");
            assertLog(
                    exec,
                    exec.expect("Tree1GlobalTask", "Tick0")
                            .then("Tree1RootTask", "Tick0")
                            .then("Tree1State2Task", "Tick0")
                            .then("Tree1State2Task", "ExitState0")
                            .then("Tree1State1Task", "ExitState0")
                            .then("Tree1RootTask", "ExitState0"),
                    "Tick should Tick");
        }
        new TestContext(tree, instanceData).stop();
    }
}
