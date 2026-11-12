package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStatistics.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStatistics.Line;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.EvalA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestCond;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>The Statistics tab</b> ({@link StateTreeEditorStatistics}) — Unreal's {@code CalculateEstimatedMemoryUsage} lines
 * ({@code StateTree.cpp:1357-1572}) as counts: a state its tasks once, one for its parameters and its heaviest child's; a
 * linked subtree hidden under its top state for State Tree Max only.
 */
class StateTreeEditorStatisticsTest extends StateTreeTestBase {

    private static void tasks(StateTreeEditorState state, int count) {
        for (int i = 0; i < count; i++) {
            state.addTask(new Stand("T" + i));
        }
    }

    private static void link(StateTreeEditorState state, StateTreeEditorState subtree) {
        state.type = StateType.LINKED;
        state.linkedSubtree.id = subtree.id;
        state.linkedSubtree.name = subtree.name;
    }

    private static Line state(String name, int nodes) {
        return new Line(Kind.STATE, name, nodes);
    }

    @Test
    void theLinesCountWhatOneRunHoldsAtMostTasksOnceEveryStatesParametersAndTheHeaviestChild() {
        StateTreeEditorData data = newEditorData();
        data.addEvaluator(new EvalA());
        data.addGlobalTask(new Stand("Global"));
        StateTreeEditorState root = data.addSubTree("Root");
        tasks(root, 2);
        root.parameters.add("Speed", float.class);
        StateTreeEditorState a = root.addChildState("A");
        tasks(a, 1);
        a.addEnterCondition(new TestCond());
        StateTreeEditorState a1 = a.addChildState("A1");
        tasks(a1, 3);
        StateTreeEditorState b = root.addChildState("B");
        tasks(b, 6);
        b.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, a)
                .conditions
                .add(new StateTreeEditorNode<>(new TestCond()));
        StateTreeEditorState second = data.addSubTree("Second");
        tasks(second, 1);

        List<Line> lines = StateTreeEditorStatistics.lines(compile(data));
        // Root: 2 tasks + its parameters + its heaviest child B (6 + 1; A is 1 + 1 + A1's 3 + 1 = 6); every state has
        // parameters, empty or not; conditions are not shared data (Unreal 5.8's are evaluation-scope)
        assertEquals(
                List.of(
                        new Line(Kind.TREE_MAX, "", 1 + 1 + 1 + 10),
                        new Line(Kind.EVALUATORS, "", 1),
                        new Line(Kind.GLOBAL_TASKS, "", 1),
                        new Line(Kind.SHARED_DATA, "", 0),
                        state("Root", 10),
                        state("Second", 2)),
                lines);
    }

    @Test
    void aLinkedSubtreeGetsItsLineWhenTheWalkFirstLinksToItAndCountsUnderItsTopStateOnlyInTheMax() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        tasks(root, 1);
        StateTreeEditorState linking = root.addChildState("Link");
        tasks(root.addChildState("Heavy"), 4);
        StateTreeEditorState sub = data.addSubTree("Sub", StateType.SUBTREE);
        tasks(sub, 2);
        tasks(sub.addChildState("SubChild"), 3);
        StateTreeEditorState other = data.addSubTree("Other");
        tasks(other, 1);
        StateTreeEditorState linkingNested = other.addChildState("Link2");
        StateTreeEditorState third = data.addSubTree("Third");
        StateTreeEditorState nested = third.addChildState("Nested", StateType.SUBTREE);
        tasks(nested, 2);
        link(linking, sub);
        link(linkingNested, nested);

        List<Line> lines = StateTreeEditorStatistics.lines(compile(data));
        // Root: 1 + 1 + Heavy (4 + 1) = 7, Sub hidden under it (2 + 1 + 3 + 1 = 7) ⇒ the max 1 + 14; Sub's line comes
        // when
        // Link is walked, Nested's when Link2 is — before Third; a subtree compiles as a top state wherever it sits
        // (StateTreeCompiler.cpp:829-846), so Nested is not in Third's line (0 + 1)
        assertEquals(
                List.of(
                        new Line(Kind.TREE_MAX, "", 1 + 7 + 7),
                        new Line(Kind.EVALUATORS, "", 0),
                        new Line(Kind.GLOBAL_TASKS, "", 0),
                        new Line(Kind.SHARED_DATA, "", 0),
                        state("Root", 7),
                        state("Sub", 7),
                        state("Other", 3),
                        state("Nested", 3),
                        state("Third", 1)),
                lines);
    }

    @Test
    void aTopStateTakesItsHeaviestLinkWithWhatThatSubtreeLinksToInTurn() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState toA = root.addChildState("ToA");
        StateTreeEditorState toB = root.addChildState("ToB");
        StateTreeEditorState subA = data.addSubTree("SubA", StateType.SUBTREE);
        tasks(subA, 2);
        StateTreeEditorState toC = subA.addChildState("ToC");
        StateTreeEditorState subB = data.addSubTree("SubB", StateType.SUBTREE);
        tasks(subB, 4);
        StateTreeEditorState subC = data.addSubTree("SubC", StateType.SUBTREE);
        tasks(subC, 5);
        link(toA, subA);
        link(toB, subB);
        link(toC, subC);

        List<Line> lines = StateTreeEditorStatistics.lines(compile(data));
        // the last link first (StateTree.cpp:1471-1482): SubA takes SubC (6); Root takes the heavier of SubB (5) and
        // SubA
        // with what it links to (4 + 6) — not their sum — so the max is 1 + Root's 2 + 10
        assertEquals(
                List.of(
                        new Line(Kind.TREE_MAX, "", 1 + 2 + 10),
                        new Line(Kind.EVALUATORS, "", 0),
                        new Line(Kind.GLOBAL_TASKS, "", 0),
                        new Line(Kind.SHARED_DATA, "", 0),
                        state("Root", 2),
                        state("SubA", 4),
                        state("SubB", 5),
                        state("SubC", 6)),
                lines);
    }

    /** A task whose link can be made to fail: a tree that compiled, then cannot run (Unreal: not Executable). */
    private static final class Unlinkable extends StateTreeTaskBase {
        boolean fail;

        @Override
        public boolean link(StateTreeLinker linker) {
            return !fail && super.link(linker);
        }
    }

    @Test
    void nothingBeforeATreeCompilesOrForOneThatCannotRun() {
        assertTrue(StateTreeEditorStatistics.lines(null).isEmpty());
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<Unlinkable> task = data.addSubTree("Root").addTask(new Unlinkable());
        StateTree tree = compile(data);
        assertTrue(!StateTreeEditorStatistics.lines(tree).isEmpty(), "compiled and ready: lines");
        ((Unlinkable) tree.node(tree.nodeIndexOf(task.id))).fail = true;
        tree.link(new StateTreeLog() {
            @Override
            public void warning(String message) {}

            @Override
            public void error(String message) {}
        });
        assertTrue(!tree.isReadyToRun());
        assertTrue(StateTreeEditorStatistics.lines(tree).isEmpty(), "not ready to run: nothing");
    }
}
