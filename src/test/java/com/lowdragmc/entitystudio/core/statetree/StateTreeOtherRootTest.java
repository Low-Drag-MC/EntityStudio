package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>A transition to another root of the tree</b> — one that does not take: the other root not selectable, the frame for
 * it is dropped, and the tree's global task stays entered as it was — not entered again when the root is next selected,
 * and left at Stop. ⚠️ Not Unreal's (doc 52 §3.11): Unreal's dropped frame keeps the running frame's "entered" mark, so its
 * global tasks are entered a second time by the next transition to the root, and never left. And one that does: the
 * globals' data the old root ran on is dropped, what a node kept with it told so.
 */
class StateTreeOtherRootTest extends StateTreeTestBase {

    /**
     * A global task whose data is a bag — as a graph node's is — and keeps a mark with it, numbered as made: one as the
     * task is entered, one at a Tick on data that has none. A mark says when the tree dropped its data.
     */
    static final class Marked extends StateTreeTaskBase {
        static final List<String> DROPPED = new ArrayList<>();
        static int made;
        private final StateTreePropertyBag layout = new StateTreePropertyBag();

        Marked() {}

        Marked(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return StateTreePropertyBag.class;
        }

        @Override
        public StateTreePropertyBag getInstanceDataBag() {
            return layout;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            mark(context);
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            mark(context);
            return StateTreeRunStatus.RUNNING;
        }

        private void mark(StateTreeExecutionContext context) {
            StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
            if (data.attachment() == null) {
                String mark = String.valueOf(++made);
                data.setAttachment(() -> DROPPED.add(mark));
            }
        }
    }

    @Test
    void aTransitionToAnotherRootDropsTheGlobalsDataItReplaces() {
        Marked.DROPPED.clear();
        Marked.made = 0;
        StateTreeEditorData data = newEditorData();
        data.addGlobalTask(new Marked("Global"));
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.addTask(new StandNoTick("ATask"));
        StateTreeEditorState other = data.addSubTree("Other");
        other.addTask(new StandNoTick("OtherTask"));
        a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, other);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Other");
        assertEquals(List.of("1"), Marked.DROPPED, "the data Root ran on, dropped as Other is entered");
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertEquals(StateTreeRunStatus.STOPPED, exec.stop());
        assertEquals(2, Marked.made, "Other's data marked at its first Tick");
        assertEquals(
                List.of("1", "2"),
                Marked.DROPPED,
                "and Other's dropped as the tree stops — Unreal's instance data " + "reset, its objects collected");
    }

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
        assertLog(
                exec, exec.expect("ATask", "ExitState").then("ATask", "EnterState"), "A selected again from the root");
        assertNoLog(exec, exec.expect("Global", "EnterState"), "the global task not entered a second time");
        assertNoLog(exec, exec.expect("OtherTask", "EnterState"), "Other never entered");
        exec.logClear();
        assertEquals(StateTreeRunStatus.STOPPED, exec.stop());
        assertLog(exec, exec.expect("Global", "ExitState"), "and the global task left as the tree stops");
    }
}
