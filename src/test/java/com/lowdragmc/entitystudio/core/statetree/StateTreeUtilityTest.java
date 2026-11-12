package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareBool;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>Selecting by score</b> — ours, written against Unreal's {@code SelectStateInternal_TrySelectChildrenWithHighestUtility}
 * (EC:8000-8074) and {@code EvaluateUtilityWithValidation} (EC:5278-5370): no Unreal test asserts a utility outcome
 * ({@code ue-test-suite.md} §4.3-4.4).
 */
class StateTreeUtilityTest extends StateTreeTestBase {

    /** One consideration of a state: its constant score, how it joins the one before, and its indent. */
    private record Score(float value, ExpressionOperand operand, int indent) {
        static Score of(float value) {
            return new Score(value, ExpressionOperand.AND, 0);
        }
    }

    private static StateTreeEditorState child(StateTreeEditorState parent, String name, float weight, Score... scores) {
        StateTreeEditorState state = parent.addChildState(name);
        state.addTask(new StandNoTick("Task" + name));
        state.weight = weight;
        for (Score score : scores) {
            StateTreeEditorNode<Constant> node = state.addConsideration(new Constant());
            node.<Constant.Data>getInstanceData().constant = score.value();
            node.expressionOperand = score.operand();
            node.expressionIndent = score.indent();
        }
        return state;
    }

    private static String selected(StateTreeEditorData data) {
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        List<String> active = exec.getActiveStateNames();
        return active.get(active.size() - 1);
    }

    private static StateTreeEditorState highestUtilityRoot(StateTreeEditorData data) {
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        return root;
    }

    @Test
    void theHighestScoreIsSelected() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 1.0f, Score.of(0.2f));
        child(root, "B", 1.0f, Score.of(0.9f));
        child(root, "C", 1.0f, Score.of(0.5f));
        assertEquals("B", selected(data));
    }

    @Test
    void theWeightMultipliesTheScore() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 2.0f, Score.of(0.5f));
        child(root, "B", 1.0f, Score.of(0.9f));
        assertEquals("A", selected(data), "0.5 × 2 beats 0.9");
    }

    @Test
    void aTieGoesToTheFirst() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 1.0f, Score.of(0.5f));
        child(root, "B", 1.0f, Score.of(0.5f));
        assertEquals("A", selected(data));
    }

    @Test
    void aScoreIsClampedToZeroToOne() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 1.0f, Score.of(1.0f));
        child(root, "B", 1.0f, Score.of(5.0f));
        assertEquals("A", selected(data), "5 is 1, a tie, so the first");
    }

    @Test
    void withoutConsiderationsAStateScoresZeroAndCanStillBeSelected() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 1.0f);
        child(root, "B", 1.0f);
        assertEquals("A", selected(data));
        StateTreeEditorData data2 = newEditorData();
        StateTreeEditorState root2 = highestUtilityRoot(data2);
        child(root2, "A", 1.0f);
        child(root2, "B", 1.0f, Score.of(0.1f));
        assertEquals("B", selected(data2));
    }

    @Test
    void whenTheBestCannotBeEnteredTheNextBestIs() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "A", 1.0f, Score.of(0.2f));
        StateTreeEditorState b = child(root, "B", 1.0f, Score.of(0.9f));
        child(root, "C", 1.0f, Score.of(0.5f));
        b.addEnterCondition(new CompareBool()).getNode().evaluationMode = ConditionEvaluationMode.FORCED_FALSE;
        StateTreeEditorNode<StateTreeTestFixtures.EvalA> eval = data.addEvaluator(new StateTreeTestFixtures.EvalA());
        data.addPropertyBinding(eval, "boolA", b.enterConditions.get(0), "left");
        assertEquals("C", selected(data));
    }

    /** Whether X, after a first sibling scoring {@code threshold}, is selected — so whether X's score is above it. */
    private static boolean scoresAbove(float threshold, Score... scores) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = highestUtilityRoot(data);
        child(root, "Y", 1.0f, Score.of(threshold));
        child(root, "X", 1.0f, scores);
        return selected(data).equals("X");
    }

    private static void assertScore(float expected, Score... scores) {
        assertTrue(scoresAbove(expected - 0.01f, scores), "score above " + (expected - 0.01f));
        assertFalse(scoresAbove(expected + 0.01f, scores), "score below " + (expected + 0.01f));
    }

    @Test
    void operandsAreMinMaxAndProduct() {
        assertScore(0.3f, Score.of(0.3f), new Score(0.8f, ExpressionOperand.AND, 0));
        assertScore(0.8f, Score.of(0.3f), new Score(0.8f, ExpressionOperand.OR, 0));
        assertScore(0.24f, Score.of(0.3f), new Score(0.8f, ExpressionOperand.MULTIPLY, 0));
    }

    @Test
    void anIndentGroupsAsParentheses() {
        // A OR B AND C, left to right: (0.9 OR 0.1) AND 0.2 = 0.2
        assertScore(
                0.2f,
                Score.of(0.9f),
                new Score(0.1f, ExpressionOperand.OR, 0),
                new Score(0.2f, ExpressionOperand.AND, 0));
        // A OR (B AND C): 0.9 OR (0.1 AND 0.2) = 0.9
        assertScore(
                0.9f,
                Score.of(0.9f),
                new Score(0.1f, ExpressionOperand.OR, 0),
                new Score(0.2f, ExpressionOperand.AND, 1));
    }
}
