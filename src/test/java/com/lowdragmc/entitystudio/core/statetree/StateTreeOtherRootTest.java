package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>A transition to another root of the tree that does not take</b> — the other root not selectable: the frame for it is
 * dropped, and the tree's global task stays entered as it was — not entered again when the root is next selected, and left
 * at Stop. ⚠️ Not Unreal's (doc 52 §3.11): Unreal's dropped frame keeps the running frame's "entered" mark, so its global
 * tasks are entered a second time by the next transition to the root, and never left.
 */
class StateTreeOtherRootTest extends StateTreeTestBase {

    @Test
    void aFailedTransitionToAnotherRootLeavesTheGlobalTaskEnteredOnce() {
        StateTreeEditorData data = newEditorData();
        data.addGlobalTask(new StandNoTick("Global"));
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new Stand("ATask")).getNode().ticksToCompletion = 2;
        StateTreeEditorState other = data.addSubTree("Other");
        other.addTask(new StandNoTick("OtherTask"));
        other.addEnterCondition(new TestCond(false));
        a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, other);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertLog(exec, exec.expect("Global", "EnterState"), "the global task entered as the tree starts");
        exec.logClear();
        // Other cannot be selected: A stays
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "A");
        // A completes; no transition takes it: the root is selected again
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "A");
        assertLog(exec, exec.expect("ATask", "ExitState").then("ATask", "EnterState"), "A selected again from the root");
        assertNoLog(exec, exec.expect("Global", "EnterState"), "the global task not entered a second time");
        assertNoLog(exec, exec.expect("OtherTask", "EnterState"), "Other never entered");
        exec.logClear();
        assertEquals(StateTreeRunStatus.STOPPED, exec.stop());
        assertLog(exec, exec.expect("Global", "ExitState"), "and the global task left as the tree stops");
    }
}
