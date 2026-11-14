package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.FinishTaskType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code StateTreeTestAsyncExecution.cpp}, ported ({@code ue-test-suite.md} §3.11): weak handles made in a node,
 * used between ticks — AE-21 with the property functions ({@code StateTreePropertyFunctionTest}). Not ported yet: AE-08
 * needs delegates — it comes with them. Tests and checks that are ours, not Unreal's, say so.
 */
class StateTreeAsyncExecutionTest extends StateTreeTestBase {

    /** Where a node's {@code capture→W} lambda puts its weak context. */
    private static final class Captured {
        StateTreeWeakExecutionContext weak = StateTreeWeakExecutionContext.EMPTY;
    }

    private static StateTreeEditorNode<PrintValue> capturingTask(
            StateTreeEditorState state, String name, Captured captured) {
        StateTreeEditorNode<PrintValue> task = state.addTask(new PrintValue(name));
        task.getNode().customEnterStateFunc = (context, node) -> captured.weak = context.makeWeakExecutionContext();
        return task;
    }

    /** Root → State1 ⟨PrintValue Task1, capture→W⟩ · OnStateCompleted → Succeeded. */
    private static StateTreeEditorData simpleTree(Captured captured, int value) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        capturingTask(state1, "Task1", captured).<PrintValueData>getInstanceData().value = value;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        return data;
    }

    /** AE-01 {@code System.StateTree.AsyncExecution.StrongContextFromWeakValid}. */
    @Test
    void ae01_strongContextFromWeakValid() {
        Captured captured = new Captured();
        TestContext exec = new TestContext(compile(simpleTree(captured, 99)), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid(), "Strong context created from valid weak context should be valid");
        PrintValueData data = strong.getInstanceData(PrintValueData.class);
        assertNotNull(data, "Instance data should be accessible through strong context");
        assertEquals(99, data.value);
        exec.stop();
    }

    /** AE-02 {@code System.StateTree.AsyncExecution.StrongContextInvalidAfterStateExit}. */
    @Test
    void ae02_strongContextInvalidAfterStateExit() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        capturingTask(state1, "Task1", captured).<PrintValueData>getInstanceData().tickRunStatus =
                StateTreeRunStatus.SUCCEEDED;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        StateTreeEditorState state2 = root.addChildState("State2");
        state2.addTask(new Stand("Task2")).getNode().ticksToCompletion = 100;
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertTrue(captured.weak.makeStrongExecutionContext().isValid(), "valid while State1 is active");
        exec.tick(0.1f);
        assertActive(exec, "Root", "State2");
        assertFalse(
                captured.weak.makeStrongExecutionContext().isValid(),
                "the frame is still active, State1's activation is not");
        exec.stop();
    }

    /** AE-03 {@code System.StateTree.AsyncExecution.ReadOnlyStrongContext}. */
    @Test
    void ae03_readOnlyStrongContext() {
        Captured captured = new Captured();
        TestContext exec = new TestContext(compile(simpleTree(captured, 99)), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        StateTreeStrongExecutionContext readOnly = captured.weak.makeStrongReadOnlyExecutionContext();
        assertTrue(readOnly.isValid());
        PrintValueData data = readOnly.getInstanceData(PrintValueData.class);
        assertNotNull(data);
        assertEquals(99, data.value);
        // Unreal's read-only context has no write calls at all; ours refuses them
        assertThrows(IllegalStateException.class, () -> readOnly.sendEvent(TAG1, null, ""));
        assertThrows(IllegalStateException.class, () -> readOnly.finishTask(FinishTaskType.SUCCEEDED));
        assertThrows(IllegalStateException.class, readOnly::copyInputBindings);
        exec.stop();
    }

    /** AE-04 {@code System.StateTree.AsyncExecution.WriteInstanceData}. */
    @Test
    void ae04_writeInstanceData() {
        Captured captured = new Captured();
        int[] observed = {-1};
        StateTreeEditorData data = simpleTree(captured, 99);
        StateTreeEditorNode<?> task1 =
                data.subTrees.get(0).children.get(0).tasks.get(0);
        ((PrintValue) task1.getNode()).customTickFunc =
                (context, task) -> observed[0] = context.getInstanceData(task, PrintValueData.class).value;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        {
            StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
            assertTrue(strong.isValid());
            PrintValueData instance = strong.getInstanceData(PrintValueData.class);
            assertNotNull(instance);
            assertEquals(99, instance.value);
            instance.value = 888;
        }
        exec.tick(0.1f);
        assertEquals(888, observed[0], "Task should see the value written via strong context");
        exec.stop();
    }

    /** AE-05 {@code System.StateTree.AsyncExecution.SendEventViaWeakContext}. */
    @Test
    void ae05_sendEventViaWeakContext() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        capturingTask(state1, "Task1", captured);
        state1.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, state2);
        state2.addTask(new Stand("Task2")).getNode().ticksToCompletion = 100;
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "State1");
        assertTrue(captured.weak.sendEvent(TAG1), "SendEvent via weak context should succeed");
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.stop();
    }

    /** AE-06 {@code System.StateTree.AsyncExecution.FinishTaskViaWeakContext}. */
    @Test
    void ae06_finishTaskViaWeakContext() {
        Captured captured = new Captured();
        StateTreeEditorData data = simpleTree(captured, 0);
        StateTreeEditorNode<?> task1 =
                data.subTrees.get(0).children.get(0).tasks.get(0);
        task1.<PrintValueData>getInstanceData().tickRunStatus = StateTreeRunStatus.RUNNING;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertTrue(captured.weak.finishTask(FinishTaskType.SUCCEEDED), "FinishTask via weak context should succeed");
        assertEquals(StateTreeRunStatus.SUCCEEDED, exec.tick(0.1f), "the finish outranks the task's own Running tick");
        exec.stop();
    }

    /**
     * Ours, next to AE-06: a status set from outside only goes up ({@code SetTaskStatusWithPriority}, in the strong
     * context's {@code FinishTask}) — a Succeeded after a Failed leaves it Failed.
     */
    @Test
    void aFinishFromOutsideIsNotTakenBack() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        capturingTask(state1, "Task1", captured).<PrintValueData>getInstanceData().tickRunStatus =
                StateTreeRunStatus.RUNNING;
        state1.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        state1.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertTrue(captured.weak.finishTask(FinishTaskType.FAILED));
        assertTrue(captured.weak.finishTask(FinishTaskType.SUCCEEDED), "accepted, but it does not lower the status");
        assertEquals(StateTreeRunStatus.FAILED, exec.tick(0.1f));
        exec.stop();
    }

    /**
     * Ours: what a weak handle does between ticks wakes a sleeping tree — Unreal's {@code ScheduleNextTick} behind the
     * strong context's calls ({@code SendEvent}, {@code RequestTransition}, {@code FinishTask},
     * {@code UpdateScheduledTickRequest}).
     */
    @Test
    void weakHandleCallsWakeTheTree() {
        Captured captured = new Captured();
        List<StateTreeScheduledTick.Reason> told = new ArrayList<>();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        capturingTask(state1, "Task1", captured).getNode().shouldCallTick = false;
        state2.addTask(new Stand("Task2")).getNode().ticksToCompletion = 100;
        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withExtension(told::add));
        assertEquals(StateTreeScheduledTick.sleep(), exec.getNextScheduledTick(), "asleep");
        assertEquals(List.of(), told);

        assertTrue(captured.weak.sendEvent(TAG1));
        assertEquals(List.of(StateTreeScheduledTick.Reason.EVENT), told);
        told.clear();
        assertTrue(captured.weak.requestTransition(tree.stateHandleOf(state2.id)));
        assertEquals(List.of(StateTreeScheduledTick.Reason.TRANSITION_REQUEST), told);
        told.clear();
        int handle = exec.addScheduledTickRequest(
                StateTreeScheduledTick.customTickRate(1.0f, StateTreeScheduledTick.Reason.NONE));
        told.clear();
        assertTrue(captured.weak.updateScheduledTickRequest(
                handle, StateTreeScheduledTick.customTickRate(0.5f, StateTreeScheduledTick.Reason.NONE)));
        assertEquals(List.of(StateTreeScheduledTick.Reason.SCHEDULED_TICK_REQUEST), told);
        told.clear();
        assertTrue(captured.weak.finishTask(FinishTaskType.SUCCEEDED));
        assertEquals(List.of(StateTreeScheduledTick.Reason.COMPLETED_STATE), told, "it completed the state");
        exec.stop();
    }

    /**
     * Ours (Unreal pins it only in WC-02, a linked-asset test): a handle is valid only up to the frame's last entered node —
     * stopping, a global task that already exited is no longer reachable from the one exiting after it
     * (the strong context's {@code GetActivePathInfo}; the index lowered after each exit, in
     * {@code StopGlobalsForFrameInternal}).
     */
    @Test
    void aHandleToANodeThatAlreadyExitedIsInvalid() {
        StateTreeWeakExecutionContext[] weak = {StateTreeWeakExecutionContext.EMPTY, StateTreeWeakExecutionContext.EMPTY
        };
        List<String> seen = new ArrayList<>();
        StateTreeEditorData data = newEditorData();
        PrintValue g1 = data.addGlobalTask(new PrintValue("G1")).getNode();
        PrintValue g2 = data.addGlobalTask(new PrintValue("G2")).getNode();
        g1.customEnterStateFunc = (context, node) -> weak[0] = context.makeWeakExecutionContext();
        g2.customEnterStateFunc = (context, node) -> weak[1] = context.makeWeakExecutionContext();
        g1.customExitStateFunc = (context, node) -> seen.add(
                "G1 exiting: G1 " + weak[0].makeStrongExecutionContext().isValid() + ", G2 "
                        + weak[1].makeStrongExecutionContext().isValid());
        g2.customExitStateFunc = (context, node) -> seen.add(
                "G2 exiting: G1 " + weak[0].makeStrongExecutionContext().isValid() + ", G2 "
                        + weak[1].makeStrongExecutionContext().isValid());
        data.addSubTree("Root").addTask(new StandNoTick("RootTask"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertTrue(weak[0].makeStrongExecutionContext().isValid());
        assertTrue(weak[1].makeStrongExecutionContext().isValid());
        exec.stop();
        assertEquals(List.of("G2 exiting: G1 true, G2 true", "G1 exiting: G1 true, G2 false"), seen);
    }

    /** AE-07 {@code System.StateTree.AsyncExecution.FinishTaskFailed}. */
    @Test
    void ae07_finishTaskFailed() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        capturingTask(state1, "Task1", captured).<PrintValueData>getInstanceData().tickRunStatus =
                StateTreeRunStatus.RUNNING;
        state1.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        state1.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertTrue(captured.weak.finishTask(FinishTaskType.FAILED));
        assertEquals(StateTreeRunStatus.FAILED, exec.tick(0.1f), "OnStateFailed → Failed");
        exec.stop();
    }

    /** AE-09 {@code System.StateTree.AsyncExecution.StrongContextAccessors}. */
    @Test
    void ae09_strongContextAccessors() {
        Captured captured = new Captured();
        StateTree tree = compile(simpleTree(captured, 0));
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree, instanceData);
        assertTrue(exec.isValid());
        exec.start();
        {
            StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
            assertTrue(strong.isValid());
            assertSame(tree, strong.getOwner(), "the owner is the asset, as Unreal's test context");
            assertSame(tree, strong.getStateTree());
            assertSame(instanceData, strong.getStorage());
        }
        assertNotNull(captured.weak.getOwner());
        assertNotNull(captured.weak.getStateTree());
        exec.stop();
    }

    /** AE-10 {@code System.StateTree.AsyncExecution.DefaultWeakContextIsInvalid}. */
    @Test
    void ae10_defaultWeakContextIsInvalid() {
        assertFalse(
                StateTreeWeakExecutionContext.EMPTY.makeStrongExecutionContext().isValid());
        assertFalse(StateTreeWeakExecutionContext.EMPTY
                .makeStrongReadOnlyExecutionContext()
                .isValid());
        // ours: and every call through it does nothing
        assertFalse(StateTreeWeakExecutionContext.EMPTY.sendEvent(TAG1));
        assertFalse(StateTreeWeakExecutionContext.EMPTY.finishTask(FinishTaskType.SUCCEEDED));
        assertFalse(StateTreeWeakExecutionContext.EMPTY.requestTransition(1));
    }

    /** AE-11 {@code System.StateTree.AsyncExecution.StrongContextInvalidAfterStop}. */
    @Test
    void ae11_strongContextInvalidAfterStop() {
        Captured captured = new Captured();
        TestContext exec = new TestContext(compile(simpleTree(captured, 0)), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertTrue(captured.weak.makeStrongExecutionContext().isValid());
        exec.stop();
        assertFalse(
                captured.weak.makeStrongExecutionContext().isValid(),
                "owner, tree and storage alive — the frame is gone");
    }

    /**
     * AE-12 {@code System.StateTree.AsyncExecution.StrongContextInvalidAfterGC}, as Java collects: Unreal collects with its
     * context alive; ours drops the context first, since a Java context holds the tree. The weak handle must not keep the
     * tree (also the owner) or the instance data, and once they are collected it is no longer valid.
     */
    @Test
    void ae12_strongContextInvalidAfterGc() throws InterruptedException {
        Captured captured = new Captured();
        WeakReference<StateTree> treeWeak = startAndDrop(captured);
        for (int i = 0; i < 100 && treeWeak.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(treeWeak.get(), "StateTree asset is GCed.");
        assertFalse(captured.weak.makeStrongExecutionContext().isValid(), "Strong context should be invalid after GC");
        assertNull(captured.weak.getStateTree());
    }

    private static WeakReference<StateTree> startAndDrop(Captured captured) {
        StateTree tree = compile(simpleTree(captured, 0));
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        assertTrue(captured.weak.makeStrongExecutionContext().isValid(), "valid while the tree is running");
        return new WeakReference<>(tree);
    }

    /** AE-13 {@code System.StateTree.AsyncExecution.GlobalTaskWeakContextSurvivesTransitions}. */
    @Test
    void ae13_globalTaskWeakContextSurvivesTransitions() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<PrintValue> global = data.addGlobalTask(new PrintValue("GlobalTask"));
        global.getNode().customEnterStateFunc = (context, node) -> captured.weak = context.makeWeakExecutionContext();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        state1.addTask(new Stand("Task1")).getNode().ticksToCompletion = 1;
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.NEXT_STATE);
        StateTreeEditorState state2 = root.addChildState("State2");
        state2.addTask(new Stand("Task2")).getNode().ticksToCompletion = 100;
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertTrue(captured.weak.makeStrongExecutionContext().isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        assertTrue(
                captured.weak.makeStrongExecutionContext().isValid(),
                "a global task's handle has no state, so it lives as long as its frame");
        exec.stop();
    }

    /** AE-14 {@code System.StateTree.AsyncExecution.RequestTransitionViaWeakContext}. */
    @Test
    void ae14_requestTransitionViaWeakContext() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        capturingTask(state1, "Task1", captured);
        StateTreeEditorState state2 = root.addChildState("State2");
        state2.addTask(new Stand("Task2")).getNode().ticksToCompletion = 100;
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        StateTree tree = compile(data);
        int state2Handle = tree.stateHandleOf(state2.id);
        assertTrue(StateTreeStateHandle.isValid(state2Handle), "State2 handle should be valid");
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "State1");
        assertTrue(captured.weak.requestTransition(state2Handle), "RequestTransition via weak context should succeed");
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "State2");
        exec.stop();
    }

    /** AE-15 {@code System.StateTree.AsyncExecution.ActivePathInfo}. */
    @Test
    void ae15_activePathInfo() {
        Captured captured = new Captured();
        StateTree tree = compile(simpleTree(captured, 0));
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        {
            StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
            assertTrue(strong.isValid());
            StateTreeStrongExecutionContext.ActivePathInfo info = strong.getActivePathInfo();
            assertTrue(info.isValid());
            assertNotNull(info.frame());
            assertTrue(info.nodeIndex() >= 0, "NodeIndex should be valid");
            // ours: and it names Task1's state and node
            assertEquals("State1", tree.state(info.stateHandle()).name);
            assertEquals("Task1", tree.node(info.nodeIndex()).name);
        }
        exec.stop();
    }

    /** AE-16 {@code System.StateTree.AsyncExecution.CopyInputBindings.Success}. */
    @Test
    void ae16_copyInputBindingsSuccess() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("IntParam", int.class);
        data.rootParameters.set("IntParam", 65);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorNode<PrintValue> task1 = capturingTask(state1, "Task1", captured);
        data.addPropertyBinding(data.rootParametersId, "IntParam", task1.id, "value");
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        exec.start();
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid());
        PrintValueData before = strong.getInstanceData(PrintValueData.class);
        assertNotNull(before);
        assertEquals(65, before.value, "Value should reflect bound value");

        StateTreePropertyBag parameters = instanceData.globalParameters();
        assertNotNull(parameters);
        parameters.set("IntParam", 99);
        assertTrue(strong.copyInputBindings(), "CopyInputBindings should succeed");
        PrintValueData after = strong.getInstanceData(PrintValueData.class);
        assertNotNull(after);
        assertEquals(99, after.value, "Value should reflect bound value");
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — AE-16 from inside a linked subtree: a strong context finds the subtree's parameters where
     * the frame says, the Linked state's, so copying a task's input bindings reads them there.
     */
    @Test
    void aStrongContextCopiesInputsFromTheParametersOfTheSubtreeItIsIn() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("IntParam", int.class);
        data.rootParameters.set("IntParam", 65);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateTreeTypes.StateType.SUBTREE);
        subtree.parameters.add("P", int.class);
        StateTreeEditorState state1 = subtree.addChildState("State1");
        StateTreeEditorNode<PrintValue> task1 = capturingTask(state1, "Task1", captured);
        data.addPropertyBinding(subtree.parametersId, "P", task1.id, "value");
        StateTreeEditorState linked = root.addChildState("Linked");
        linked.type = StateTreeTypes.StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data, linked, StateTreeStateLink.to(subtree));
        data.addPropertyBinding(data.rootParametersId, "IntParam", linked.parametersId, "P");

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "Linked", "Subtree", "State1");
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid());
        PrintValueData instance = strong.getInstanceData(PrintValueData.class);
        assertNotNull(instance);
        assertEquals(65, instance.value, "bound through the Linked state's parameters");
        instance.value = 0;
        assertTrue(strong.copyInputBindings(), "the subtree's parameters found");
        assertEquals(65, instance.value, "copied again from them");
        exec.stop();
    }

    /** AE-17 {@code System.StateTree.AsyncExecution.CopyInputBindings.NoBatch}. */
    @Test
    void ae17_copyInputBindingsNoBatch() {
        Captured captured = new Captured();
        TestContext exec = new TestContext(compile(simpleTree(captured, 0)), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid());
        assertTrue(strong.copyInputBindings(), "no bindings is nothing to fail");
        exec.stop();
    }

    /** AE-18 {@code System.StateTree.AsyncExecution.CopyInputBindings.InvalidContext}. */
    @Test
    void ae18_copyInputBindingsInvalidContext() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("IntParam", int.class);
        data.rootParameters.set("IntParam", 42);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorState state2 = root.addChildState("State2");
        StateTreeEditorNode<PrintValue> task1 = capturingTask(state1, "Task1", captured);
        task1.<PrintValueData>getInstanceData().tickRunStatus = StateTreeRunStatus.SUCCEEDED;
        data.addPropertyBinding(data.rootParametersId, "IntParam", task1.id, "value");
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, state2);
        state2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "State1");
        exec.tick(0.1f);
        assertActive(exec, "Root", "State2");
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertFalse(strong.isValid(), "Strong context should be invalid after state exit");
        assertFalse(strong.copyInputBindings(), "CopyInputBindings should return false on invalid context");
        exec.stop();
    }

    /** AE-19 {@code System.StateTree.AsyncExecution.CopyOutputBindings.Success}. */
    @Test
    void ae19_copyOutputBindingsSuccess() {
        Captured captured = new Captured();
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("IntParam", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState state1 = root.addChildState("State1");
        StateTreeEditorNode<PrintValue> task1 = capturingTask(state1, "Task1", captured);
        data.addPropertyBinding(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "IntParam"),
                PropertyBindingPath.parse(task1.id, "outputValue"),
                true));
        state1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        assertTrue(exec.isValid());
        exec.start();
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid());
        PrintValueData instance = strong.getInstanceData(PrintValueData.class);
        assertNotNull(instance);
        instance.outputValue = 77;
        assertTrue(strong.copyOutputBindings(), "CopyOutputBindings should succeed");
        assertNotNull(instanceData.globalParameters());
        assertEquals(77, instanceData.globalParameters().get("IntParam"), "the output reached the parameter");
        exec.stop();
    }

    /** AE-20 {@code System.StateTree.AsyncExecution.CopyOutputBindings.NoBatch}. */
    @Test
    void ae20_copyOutputBindingsNoBatch() {
        Captured captured = new Captured();
        TestContext exec = new TestContext(compile(simpleTree(captured, 0)), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        exec.start();
        StateTreeStrongExecutionContext strong = captured.weak.makeStrongExecutionContext();
        assertTrue(strong.isValid());
        assertTrue(strong.copyOutputBindings());
        exec.stop();
    }
}
