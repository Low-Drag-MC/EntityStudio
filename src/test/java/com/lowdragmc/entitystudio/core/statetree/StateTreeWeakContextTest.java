package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Unreal's {@code StateTreeWeakContextTest.cpp}, ported</b> ({@code ue-test-suite.md} §3.12). ⏳ WC-02 needs linked assets —
 * it comes with them.
 */
class StateTreeWeakContextTest extends StateTreeTestBase {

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
        PrintValue global = data.addGlobalTask(new PrintValue("Tree1GlobalTask")).getNode();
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
        PrintValue state1Task = state1.addTask(new PrintValue("Tree1State1Task")).getNode();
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
            assertLog(exec, exec.expect("Tree1GlobalTask", "EnterState0").then("Tree1RootTask", "EnterState0")
                    .then("Tree1State1Task", "EnterState0").then("Tree1State2Task", "EnterState0"),
                    "Start should EnterState");
        }
        // everything ticks, no transitions
        {
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
            assertActive(exec, "Tree1StateRoot", "Tree1State1", "Tree1State2");
            assertLog(exec, exec.expect("Tree1GlobalTask", "Tick0").then("Tree1RootTask", "Tick0")
                    .then("Tree1State1Task", "Tick0").then("Tree1State2Task", "Tick0"), "Tick should Tick");
        }
        // the global task finishes inside its own tick
        {
            weak.globalFinishTaskSuccessOnTick = true;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.SUCCEEDED, exec.tick(0.1f), "Tick should complete with Succeeded");
            assertLog(exec, exec.expect("Tree1GlobalTask", "Tick0").then("Tree1State2Task", "ExitState0")
                    .then("Tree1State1Task", "ExitState0").then("Tree1RootTask", "ExitState0"), "Tick should Tick");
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
            assertLog(exec, exec.expect("Tree1State2Task", "ExitState0").then("Tree1State1Task", "ExitState0")
                    .then("Tree1RootTask", "ExitState0"), "Tick should Tick");
        }
        new TestContext(tree, instanceData).start();
        // a state task finishes inside its tick
        {
            StateTreeWeakExecutionContext beforeReselect = weak.state1Task;
            weak.state1FinishTaskFailOnTick = true;
            TestContext exec = new TestContext(tree, instanceData);
            assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f), "Tick should complete with Running");
            assertLog(exec, exec.expect("Tree1GlobalTask", "Tick0").then("Tree1RootTask", "Tick0")
                    .then("Tree1State1Task", "Tick0").then("Tree1State2Task", "ExitState0")
                    .then("Tree1State1Task", "ExitState0").then("Tree1RootTask", "ExitState0"), "Tick should Tick");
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
            assertLog(exec, exec.expect("Tree1GlobalTask", "Tick0").then("Tree1RootTask", "Tick0")
                    .then("Tree1State2Task", "Tick0").then("Tree1State2Task", "ExitState0")
                    .then("Tree1State1Task", "ExitState0").then("Tree1RootTask", "ExitState0"), "Tick should Tick");
        }
        new TestContext(tree, instanceData).stop();
    }
}
