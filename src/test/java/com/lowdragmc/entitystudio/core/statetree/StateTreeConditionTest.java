package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareBool;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>The common conditions, run in a tree</b> — ours, against Unreal's {@code StateTreeCommonConditions.cpp} and
 * {@code CompareNumbers} ({@code StateTreeConditionHelpers.h}): every operator, inverted or not, each Left bound to a
 * root parameter. Unreal's tests never use LessOrEqual or NotEqual and never run the float comparison.
 */
class StateTreeConditionTest extends StateTreeTestBase {

    /** Root (param Left) → A ⟨enter: the condition⟩, B. Whether A was selected, i.e. the condition held. */
    private static boolean holds(Class<?> leftType, Object left, StateTreeConditionBase condition, Object right) {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Left", leftType);
        data.rootParameters.set("Left", left);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new StandNoTick("TaskA"));
        StateTreeEditorNode<StateTreeConditionBase> node = a.addEnterCondition(condition);
        Object instance = node.getInstanceData();
        try {
            instance.getClass().getField("right").set(instance, right);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Left"), PropertyBindingPath.parse(node.id, "left"));
        root.addChildState("B").addTask(new StandNoTick("TaskB"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        List<String> active = exec.getActiveStateNames();
        exec.stop();
        return active.get(active.size() - 1).equals("A");
    }

    private static String table(boolean floats, ComparisonOperator operator, boolean invert) {
        StringBuilder out = new StringBuilder();
        for (int left = 1; left <= 3; left++) {
            boolean held = floats
                    ? holds(double.class, left + 0.0, new CompareFloat(operator, invert), 2.0)
                    : holds(int.class, left, new CompareInt(operator, invert), 2);
            out.append(held ? 'T' : 'F');
        }
        return out.toString();
    }

    @Test
    void everyOperatorComparesLeftWithRight() {
        // left 1, 2, 3 against right 2
        String[][] expected = {
            {"LESS", "TFF"},
            {"LESS_OR_EQUAL", "TTF"},
            {"EQUAL", "FTF"},
            {"NOT_EQUAL", "TFT"},
            {"GREATER_OR_EQUAL", "FTT"},
            {"GREATER", "FFT"}
        };
        for (String[] row : expected) {
            ComparisonOperator operator = ComparisonOperator.valueOf(row[0]);
            assertEquals(row[1], table(false, operator, false), "int " + operator);
            assertEquals(row[1], table(true, operator, false), "float " + operator);
            String inverted = row[1].replace('T', 'x').replace('F', 'T').replace('x', 'F');
            assertEquals(inverted, table(false, operator, true), "int " + operator + " inverted");
            assertEquals(inverted, table(true, operator, true), "float " + operator + " inverted");
        }
    }

    @Test
    void theFloatComparisonComparesFractions() {
        assertEquals(true, holds(double.class, 1.5, new CompareFloat(ComparisonOperator.LESS, false), 1.75));
        assertEquals(false, holds(double.class, 1.75, new CompareFloat(ComparisonOperator.LESS, false), 1.5));
    }

    @Test
    void theBoolComparisonIsEqualityInverted() {
        assertEquals(true, holds(boolean.class, true, new CompareBool(), true));
        assertEquals(false, holds(boolean.class, true, new CompareBool(), false));
        assertEquals(false, holds(boolean.class, true, new CompareBool(true), true));
        assertEquals(true, holds(boolean.class, false, new CompareBool(true), true));
    }
}
