package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionState.ActiveStateRef;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestAssets;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** <b>Unreal's {@code StateTreeStatePathTest.cpp}, ported</b> ({@code 52-research/ue-linked-states.md} §10). */
class StateTreeStatePathTest extends StateTreeTestBase {

    private static final StateTreeRunStatus RUNNING = StateTreeRunStatus.RUNNING;

    private static StateTreeEditorState linked(
            StateTreeEditorData data, StateTreeEditorState parent, String name, StateTreeEditorState subtree) {
        StateTreeEditorState state = parent.addChildState(name);
        state.type = StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data, state, StateTreeStateLink.to(subtree));
        return state;
    }

    private static StateTreeEditorState linkedAsset(
            StateTreeEditorData data, StateTreeEditorState parent, String name, String asset) {
        StateTreeEditorState state = parent.addChildState(name);
        state.type = StateType.LINKED_ASSET;
        StateTreeEditorOps.setLinkedStateAsset(data, state, asset);
        return state;
    }

    private static void delayed(StateTreeEditorState state, TransitionType type, StateTreeEditorState target) {
        StateTreeEditorTransition transition = state.addTransition(TransitionTrigger.ON_TICK, type, target);
        transition.delayTransition = true;
        transition.delayDuration = 0.999f;
    }

    /** The active frames' ids, root frame first. */
    private static List<Integer> frameIds(StateTreeInstanceData instanceData) {
        List<Integer> ids = new ArrayList<>();
        for (StateTreeExecutionFrame frame : instanceData.executionState().activeFrames()) {
            ids.add(frame.frameId());
        }
        return ids;
    }

    /** Unreal's {@code TestFrameId}: the first {@code kept} frames are the ones before, every later one a new frame. */
    private static boolean sameFrames(List<Integer> before, StateTreeInstanceData instanceData, int kept) {
        List<Integer> now = frameIds(instanceData);
        int index = 0;
        for (; index < before.size() && index < kept; index++) {
            if (!before.get(index).equals(now.get(index))) {
                return false;
            }
        }
        for (; index < now.size() && index < before.size(); index++) {
            if (before.get(index).equals(now.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasStateId(List<ActiveStateRef> path, int stateId) {
        return path.stream().anyMatch(state -> state.stateId() == stateId);
    }

    /**
     * SP-01 {@code System.StateTree.StatePath.LinkStates} (SPT:18-445): frames and states take their ids from one counter in
     * the order a selection makes them — a frame, its states, the next frame, its states; which frames are made anew as the
     * tree moves between Linked and Linked Asset states and their subtrees.
     */
    @Test
    void sp01_linkStates() {
        TestAssets assets = new TestAssets();
        // Tree 3: its subtree's only state can never be entered
        StateTreeEditorData data3 = assets.adopt("tree3", newEditorData());
        StateTreeEditorState root3 = data3.addSubTree("Tree3StateRoot");
        StateTreeEditorState sub31 = data3.addSubTree("Tree3Sub1", StateType.SUBTREE);
        linked(data3, root3, "Tree3RootStateSub1A", sub31)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        StateTreeEditorState sub31State1 = sub31.addChildState("Tree3Sub1State1");
        delayed(sub31State1, TransitionType.SUCCEEDED, null);
        sub31State1.addEnterCondition(new StateTreeCommonConditions.Random()).getNode().evaluationMode =
                ConditionEvaluationMode.FORCED_FALSE;
        assets.compile("tree3", data3);

        // Tree 2
        StateTreeEditorData data2 = assets.adopt("tree2", newEditorData());
        StateTreeEditorState root2 = data2.addSubTree("Tree2StateRoot");
        StateTreeEditorState sub21 = data2.addSubTree("Tree2Sub1", StateType.SUBTREE);
        linked(data2, root2, "Tree2RootStateSub1A", sub21)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linked(data2, root2, "Tree2RootStateSub1B", sub21)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        delayed(root2.addChildState("Tree2RootState1"), TransitionType.SUCCEEDED, null);
        sub21.addChildState("Tree2Sub1State1")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        delayed(sub21.addChildState("Tree2Sub1State2"), TransitionType.SUCCEEDED, null);
        assets.compile("tree2", data2);

        // Tree 1
        StateTreeEditorData data1 = assets.adopt("tree1", newEditorData());
        StateTreeEditorState root1 = data1.addSubTree("Tree1Root");
        StateTreeEditorState sub11 = data1.addSubTree("Tree1Sub1", StateType.SUBTREE);
        StateTreeEditorState sub12 = data1.addSubTree("Tree1Sub2", StateType.SUBTREE);
        StateTreeEditorState rootState1 = root1.addChildState("Tree1RootState1");
        StateTreeEditorState rootSub2A = linked(data1, root1, "Tree1RootStateSub2A", sub12);
        linked(data1, rootState1, "Tree1State1StateSub1A", sub11)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linked(data1, rootState1, "Tree1State1StateSub1B", sub11)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.GOTO_STATE, rootSub2A);
        rootSub2A.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linked(data1, root1, "Tree1RootStateSub2B", sub12)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linkedAsset(data1, root1, "Tree1RootStateLinkTree2A", "tree2")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linkedAsset(data1, root1, "Tree1RootStateLinkTree3", "tree3")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linkedAsset(data1, root1, "Tree1RootStateLinkTree2B", "tree2")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        delayed(root1.addChildState("Tree1RootState1"), TransitionType.GOTO_STATE, root1);
        linkedAsset(data1, sub11, "Tree1Sub1StateLinkTree2A", "tree2")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linkedAsset(data1, sub11, "Tree1Sub1StateLinkTree2B", "tree2")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linked(data1, sub11, "Tree1Sub1StateSub2A", sub12)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        linked(data1, sub11, "Tree1Sub1StateSub2B", sub12)
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        delayed(sub11.addChildState("TreeASub1State1"), TransitionType.SUCCEEDED, null);
        sub12.addChildState("Tree1Sub2State1")
                .addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.NEXT_STATE);
        delayed(sub12.addChildState("Tree1Sub2State2"), TransitionType.SUCCEEDED, null);
        StateTree tree1 = assets.compile("tree1", data1);

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree1, instanceData);
        assertTrue(exec.isValid());
        assertTrue(instanceData.executionState().activeStatePath().isEmpty(), "ExecPath should be empty.");

        int counter = 0;
        assertEquals(RUNNING, exec.start());
        assertActive(
                exec,
                "Tree1Root",
                "Tree1RootState1",
                "Tree1State1StateSub1A",
                "Tree1Sub1",
                "Tree1Sub1StateLinkTree2A",
                "Tree2StateRoot",
                "Tree2RootStateSub1A",
                "Tree2Sub1",
                "Tree2Sub1State1");
        List<ActiveStateRef> path = instanceData.executionState().activeStatePath();
        assertEquals(9, path.size(), "Has the correct number of path elements");
        List<StateTreeExecutionFrame> frames = instanceData.executionState().activeFrames();
        assertEquals(4, frames.size(), "Has the correct number of active states");
        int firstFrame = frames.get(0).frameId();
        assertEquals(++counter, firstFrame, "Frame for Tree1Root is active");
        assertTrue(hasStateId(path, ++counter), "State Tree1Root is active");
        assertTrue(path.contains(new ActiveStateRef(firstFrame, counter, 0)), "State Tree1Root is active");
        assertTrue(hasStateId(path, ++counter), "State Tree1RootState1 is active");
        assertTrue(path.contains(new ActiveStateRef(firstFrame, counter, 1)), "State Tree1RootState1 is active");
        assertTrue(hasStateId(path, ++counter), "State Tree1State1StateSub1A is active");
        assertTrue(path.contains(new ActiveStateRef(firstFrame, 4, 2)), "State Tree1State1StateSub1A is active");
        assertEquals(++counter, frames.get(1).frameId(), "Frame for Tree1Sub1 is active");
        assertTrue(hasStateId(path, ++counter), "State Tree1Sub1 is active");
        assertTrue(hasStateId(path, ++counter), "State Tree1Sub1StateLinkTree2A is active");
        assertEquals(++counter, frames.get(2).frameId(), "Frame for Tree2StateRoot is active");
        assertTrue(hasStateId(path, ++counter), "State Tree2StateRoot is active");
        assertTrue(hasStateId(path, ++counter), "State Tree2RootStateSub1A is active");
        assertEquals(++counter, frames.get(3).frameId(), "Frame for Tree2Sub1 is active");
        assertTrue(hasStateId(path, ++counter), "State Tree2Sub1 is active");
        assertTrue(hasStateId(path, ++counter), "State Tree2Sub1State1 is active");
        assertFalse(hasStateId(path, counter + 1), "No accidental increment");
        exec.logClear();

        List<Integer> before = frameIds(instanceData);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(
                exec,
                "Tree1Root",
                "Tree1RootState1",
                "Tree1State1StateSub1A",
                "Tree1Sub1",
                "Tree1Sub1StateLinkTree2A",
                "Tree2StateRoot",
                "Tree2RootStateSub1A",
                "Tree2Sub1",
                "Tree2Sub1State2");
        path = instanceData.executionState().activeStatePath();
        assertEquals(9, path.size(), "Has the correct number of path elements");
        assertEquals(4, instanceData.executionState().activeFrames().size(), "Has the correct number of active states");
        assertTrue(hasStateId(path, ++counter), "State Tree2Sub1State2 is active");
        assertFalse(hasStateId(path, counter + 1), "No accidental increment");
        assertTrue(sameFrames(before, instanceData, 4), "All frames are the same");
        exec.logClear();

        String[][] steps = {
            {"Tree2RootStateSub1B", "Tree2Sub1", "Tree2Sub1State1"},
            {"Tree2RootStateSub1B", "Tree2Sub1", "Tree2Sub1State2"},
            {"Tree2RootState1"},
        };
        int[] kept = {3, 4, 3};
        int[] frameCounts = {4, 4, 3};
        for (int i = 0; i < steps.length; i++) {
            before = frameIds(instanceData);
            assertEquals(RUNNING, exec.tick(1.0f));
            List<String> expected = new ArrayList<>(List.of(
                    "Tree1Root",
                    "Tree1RootState1",
                    "Tree1State1StateSub1A",
                    "Tree1Sub1",
                    "Tree1Sub1StateLinkTree2A",
                    "Tree2StateRoot"));
            expected.addAll(List.of(steps[i]));
            assertActive(exec, expected.toArray(String[]::new));
            assertEquals(
                    expected.size(),
                    instanceData.executionState().activeStatePath().size(),
                    "Has the correct number of path elements");
            assertEquals(
                    frameCounts[i],
                    instanceData.executionState().activeFrames().size(),
                    "Has the correct number of active states");
            assertTrue(sameFrames(before, instanceData, kept[i]), "frames kept, step " + i);
            exec.logClear();
        }

        String[][] secondLink = {
            {"Tree2RootStateSub1A", "Tree2Sub1", "Tree2Sub1State1"},
            {"Tree2RootStateSub1A", "Tree2Sub1", "Tree2Sub1State2"},
            {"Tree2RootStateSub1B", "Tree2Sub1", "Tree2Sub1State1"},
            {"Tree2RootStateSub1B", "Tree2Sub1", "Tree2Sub1State2"},
            {"Tree2RootState1"},
        };
        int[] secondKept = {2, 4, 3, 4, 3};
        int[] secondFrames = {4, 4, 4, 4, 3};
        for (int i = 0; i < secondLink.length; i++) {
            before = frameIds(instanceData);
            assertEquals(RUNNING, exec.tick(1.0f));
            List<String> expected = new ArrayList<>(List.of(
                    "Tree1Root",
                    "Tree1RootState1",
                    "Tree1State1StateSub1A",
                    "Tree1Sub1",
                    "Tree1Sub1StateLinkTree2B",
                    "Tree2StateRoot"));
            expected.addAll(List.of(secondLink[i]));
            assertActive(exec, expected.toArray(String[]::new));
            assertEquals(
                    secondFrames[i],
                    instanceData.executionState().activeFrames().size(),
                    "Has the correct number of active states");
            assertTrue(sameFrames(before, instanceData, secondKept[i]), "frames kept, second link step " + i);
            exec.logClear();
        }

        before = frameIds(instanceData);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(
                exec,
                "Tree1Root",
                "Tree1RootState1",
                "Tree1State1StateSub1A",
                "Tree1Sub1",
                "Tree1Sub1StateSub2A",
                "Tree1Sub2",
                "Tree1Sub2State1");
        assertEquals(3, instanceData.executionState().activeFrames().size(), "Has the correct number of active states");
        assertTrue(sameFrames(before, instanceData, 2), "All frames are the same");
        exec.logClear();

        before = frameIds(instanceData);
        assertEquals(RUNNING, exec.tick(1.0f));
        assertActive(
                exec,
                "Tree1Root",
                "Tree1RootState1",
                "Tree1State1StateSub1A",
                "Tree1Sub1",
                "Tree1Sub1StateSub2A",
                "Tree1Sub2",
                "Tree1Sub2State2");
        assertEquals(3, instanceData.executionState().activeFrames().size(), "Has the correct number of active states");
        assertTrue(sameFrames(before, instanceData, 3), "All frames are the same");
        exec.logClear();
        exec.stop();
    }
}
