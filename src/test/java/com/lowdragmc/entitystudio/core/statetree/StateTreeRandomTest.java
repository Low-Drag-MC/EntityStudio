package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareBool;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Everything that draws a random number</b> — ours, written against Unreal's {@code FRandomStream} ({@code RandomStream.h}),
 * {@code SelectStateInternal_TrySelectChildrenAtRandom} / {@code …AtRandomWeightedByUtility} (EC:7954-7998, 8076-8148),
 * {@code FStateTreeRandomTimeDuration::GetRandomDuration} ({@code StateTreeTypes.h:574-579}) and
 * {@code FStateTreeRandomCondition} ({@code StateTreeCommonConditions.cpp:435-445}). No Unreal test seeds a tree or draws
 * ({@code ue-test-suite.md} §4.4); a seeded tree here must draw what Unreal's would.
 */
class StateTreeRandomTest extends StateTreeTestBase {

    /** Unreal's {@code FRandomStream} again, in unsigned 32-bit arithmetic on longs — not the code under test. */
    private static final class ReferenceStream {
        private long seed;

        ReferenceStream(int seed) {
            this.seed = seed & 0xFFFFFFFFL;
        }

        float frac() {
            seed = (seed * 196314165L + 907633515L) & 0xFFFFFFFFL;
            return Float.intBitsToFloat((int) (0x3F800000L | (seed >>> 9))) - 1.0f;
        }

        int randRange(int min, int max) {
            int range = max - min + 1;
            return min + (range > 0 ? (int) (frac() * (float) range) : 0);
        }
    }

    private static final int[] SEEDS = {0, 1, -1, 42, 12345, Integer.MIN_VALUE, Integer.MAX_VALUE};

    @Test
    void theStreamDrawsWhatUnrealsDraws() {
        StateTreeRandomStream first = new StateTreeRandomStream(0);
        assertEquals(1772721 / 8388608.0f, first.fRand(), "seed 0: 907633515 >>> 9 = 1772721 over 2^23");
        for (int seed : SEEDS) {
            StateTreeRandomStream stream = new StateTreeRandomStream(seed);
            ReferenceStream reference = new ReferenceStream(seed);
            for (int i = 0; i < 1000; i++) {
                assertEquals(reference.frac(), stream.fRand(), "seed " + seed + " draw " + i);
                assertEquals(reference.randRange(-3, 7), stream.randRange(-3, 7), "seed " + seed + " range " + i);
            }
        }
        StateTreeRandomStream empty = new StateTreeRandomStream(5);
        assertEquals(0, empty.randHelper(0), "RandHelper(0) draws nothing");
        assertEquals(new StateTreeRandomStream(5).fRand(), empty.fRand(), "and the stream did not move");
    }

    // ---- random children ----

    /** Root (random) → A, B, C; {@code failing} children have an enter condition forced false. */
    private static StateTree randomChildren(String... failing) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM;
        for (String name : new String[] {"A", "B", "C"}) {
            StateTreeEditorState child = root.addChildState(name);
            child.addTask(new StandNoTick("Task" + name));
            if (List.of(failing).contains(name)) {
                child.addEnterCondition(new CompareBool()).getNode().evaluationMode =
                        ConditionEvaluationMode.FORCED_FALSE;
            }
        }
        return compileBlocked(data);
    }

    /** Binds every forced-false condition's Input to an evaluator so the tree compiles (as TR-21 does). */
    private static StateTree compileBlocked(StateTreeEditorData data) {
        StateTreeEditorNode<StateTreeTestFixtures.EvalA> eval =
                data.addEvaluator(new StateTreeTestFixtures.EvalA("Eval"));
        data.forEachState(state -> {
            for (StateTreeEditorNode<?> condition : state.enterConditions) {
                if (condition.getNode() instanceof CompareBool) {
                    data.addPropertyBinding(eval, "boolA", condition, "left");
                }
            }
        });
        return compile(data);
    }

    private static String startSeeded(StateTree tree, int seed) {
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start(StateTreeExecutionContext.StartParameters.seeded(seed)));
        List<String> active = exec.getActiveStateNames();
        return active.get(active.size() - 1);
    }

    @Test
    void randomChildrenAreDrawnFromTheTreesStream() {
        StateTree tree = randomChildren();
        String[] names = {"A", "B", "C"};
        boolean[] seen = new boolean[3];
        for (int seed = 0; seed < 60; seed++) {
            int expected = new ReferenceStream(seed).randRange(0, 2);
            seen[expected] = true;
            assertEquals(names[expected], startSeeded(tree, seed), "seed " + seed);
        }
        assertTrue(seen[0] && seen[1] && seen[2], "every child came up");
    }

    @Test
    void aRandomChildThatFailsIsSwappedOutAndAnotherDrawn() {
        StateTree tree = randomChildren("A");
        for (int seed = 0; seed < 60; seed++) {
            ReferenceStream reference = new ReferenceStream(seed);
            List<String> children = new ArrayList<>(List.of("A", "B", "C"));
            String expected = null;
            while (expected == null) {
                int index = reference.randRange(0, children.size() - 1);
                if (!children.get(index).equals("A")) {
                    expected = children.get(index);
                } else {
                    int last = children.size() - 1;
                    children.set(index, children.get(last));
                    children.remove(last);
                }
            }
            assertEquals(expected, startSeeded(tree, seed), "seed " + seed);
        }
    }

    @Test
    void noRandomChildSelectableFailsTheSelection() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM;
        for (String name : new String[] {"A", "B"}) {
            StateTreeEditorState child = root.addChildState(name);
            child.addEnterCondition(new CompareBool()).getNode().evaluationMode = ConditionEvaluationMode.FORCED_FALSE;
        }
        TestContext exec = new TestContext(compileBlocked(data), new StateTreeInstanceData());
        expectError("Failed to select initial state", 1);
        assertEquals(StateTreeRunStatus.FAILED, exec.start(StateTreeExecutionContext.StartParameters.seeded(3)));
    }

    // ---- weighted by utility ----

    @Test
    void randomWeightedByUtilityDrawsInProportion() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY;
        String[] names = {"A", "Zero", "B", "C"};
        float[] weights = {1.0f, 0.0f, 2.0f, 3.0f};
        for (int i = 0; i < names.length; i++) {
            StateTreeEditorState child = root.addChildState(names[i]);
            child.addTask(new StandNoTick("Task" + names[i]));
            child.addConsideration(new Constant()).<Constant.Data>getInstanceData().constant = 1.0f;
            child.weight = weights[i];
        }
        StateTree tree = compile(data);
        for (int seed = 0; seed < 60; seed++) {
            // Unreal's loop: the children scoring above zero, a draw over their total, the first whose running sum
            // reaches it
            float pick = new ReferenceStream(seed).frac() * 6.0f;
            String expected = pick <= 1.0f ? "A" : pick <= 3.0f ? "B" : "C";
            assertEquals(expected, startSeeded(tree, seed), "seed " + seed);
        }
    }

    // ---- delays ----

    @Test
    void aDelaysVarianceIsDrawnFromTheTreesStream() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new StandNoTick("TaskA"));
        b.addTask(new StandNoTick("TaskB"));
        StateTreeEditorTransition t = a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, b);
        t.delayTransition = true;
        t.delayDuration = 1.0f;
        t.delayRandomVariance = 0.5f;
        StateTree tree = compile(data);
        boolean varied = false;
        for (int seed = 0; seed < 30; seed++) {
            StateTreeInstanceData instanceData = new StateTreeInstanceData();
            TestContext exec = new TestContext(tree, instanceData);
            exec.start(StateTreeExecutionContext.StartParameters.seeded(seed));
            exec.sendEvent(TAG1);
            exec.tick(0.1f);
            // RandRange(max(0, 100 - 50), 100 + 50) / 100, the stream's first draw (in-order selection drew nothing)
            float expected = new ReferenceStream(seed).randRange(50, 150) / 100.0f;
            assertEquals(1, instanceData.executionState().delayedTransitions.size());
            assertEquals(
                    expected, instanceData.executionState().delayedTransitions.get(0).timeLeft, "seed " + seed);
            varied |= expected != 1.0f;
        }
        assertTrue(varied);
    }

    @Test
    void aDelayWithoutVarianceStillDrawsOnce() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new StandNoTick("TaskA"));
        StateTreeEditorState b = root.addChildState("B");
        b.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM;
        for (String name : new String[] {"B1", "B2", "B3"}) {
            b.addChildState(name).addTask(new StandNoTick("Task" + name));
        }
        StateTreeEditorTransition t = a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, b);
        t.delayTransition = true;
        t.delayDuration = 0.2f;
        StateTree tree = compile(data);
        for (int seed = 0; seed < 30; seed++) {
            TestContext exec = new TestContext(tree, new StateTreeInstanceData());
            exec.start(StateTreeExecutionContext.StartParameters.seeded(seed));
            exec.sendEvent(TAG1);
            exec.tick(0.1f);
            exec.tick(0.3f);
            ReferenceStream reference = new ReferenceStream(seed);
            reference.randRange(20, 20);
            String expected = new String[] {"B1", "B2", "B3"}[reference.randRange(0, 2)];
            List<String> active = exec.getActiveStateNames();
            assertEquals(expected, active.get(active.size() - 1), "the delay's draw comes first, seed " + seed);
        }
    }

    // ---- the random condition ----

    @Test
    void theRandomConditionComparesAgainstItsThreshold() {
        // FMath::FRand is in [0, 1], both ends included: nothing is below 0, everything is below a hair over 1
        for (float threshold : new float[] {0.0f, Math.nextUp(1.0f)}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            a.addTask(new StandNoTick("TaskA"));
            a.addEnterCondition(new StateTreeCommonConditions.Random())
                    .<StateTreeCommonConditions.Random.Data>getInstanceData()
                    .threshold = threshold;
            root.addChildState("B").addTask(new StandNoTick("TaskB"));
            StateTree tree = compile(data);
            for (int i = 0; i < 50; i++) {
                assertEquals(threshold == 0.0f ? "B" : "A", startSeeded(tree, i), "threshold " + threshold);
            }
        }
        float max = 0.0f;
        for (int i = 0; i < 200_000; i++) {
            max = Math.max(max, StateTreeCommonConditions.Random.fRand());
        }
        assertTrue(max <= 1.0f && max > 0.99f, "the roll stays within [0, 1]: " + max);
        // and in between, both happen (Unreal draws from the global generator, not the tree's stream)
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new Stand("TaskA"));
        a.addEnterCondition(new StateTreeCommonConditions.Random());
        root.addChildState("B").addTask(new StandNoTick("TaskB"));
        StateTree tree = compile(data);
        boolean sawA = false;
        boolean sawB = false;
        for (int i = 0; i < 200 && !(sawA && sawB); i++) {
            String state = startSeeded(tree, 7);
            sawA |= state.equals("A");
            sawB |= state.equals("B");
        }
        assertTrue(sawA && sawB, "the same seed still gives both — the condition does not use the tree's stream");
    }
}
