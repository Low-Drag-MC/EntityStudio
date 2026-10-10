package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps.PasteRefusal;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The editor's node edits</b> ({@link StateTreeEditorOps}, the nodes section) — Unreal's node details and node picker
 * ({@code ue-editor.md} §4.2–§4.3, §7, §9): which kind of node a list holds and which types the picker offers for it, the
 * picker's search, adding and replacing (a new id, the place in the expression kept), the brackets an expression reads with,
 * indent and rename, copy and paste (the first copy over the node, the rest after it; refused for the wrong kind or a type
 * the schema does not allow), duplicate (above, with new ids and the bindings into it), what a copy's ids become, a node
 * moved onto another state, and nodes and transitions pasted into states.
 */
class StateTreeNodeOpsTest {

    /** A task with int properties — something a binding can target. */
    public static class Probe extends StateTreeTaskBase {
        public static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int value;
            public int other;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    public static class Check extends StateTreeConditionBase {
        public static class Data {
            public int threshold;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    public static class Score extends StateTreeConsiderationBase {
    }

    public static class Eval extends StateTreeEvaluatorBase {
    }

    /** A task the picker leaves out — Unreal's {@code meta=(Hidden)}. */
    public static class HiddenTask extends StateTreeTaskBase {
    }

    /** A task {@link Picky} does not allow. */
    public static class ForbiddenTask extends StateTreeTaskBase {
    }

    /** A schema that allows every node but {@link ForbiddenTask}. */
    public static class Picky extends StateTreeSchema {
        @Override
        public boolean isNodeAllowed(Class<? extends StateTreeNodeBase> nodeClass) {
            return nodeClass != ForbiddenTask.class;
        }
    }

    private static StateTreeNodeTypes.Type probe;
    private static StateTreeNodeTypes.Type check;
    private static StateTreeNodeTypes.Type score;
    private static StateTreeNodeTypes.Type eval;
    private static StateTreeNodeTypes.Type hidden;
    private static StateTreeNodeTypes.Type forbidden;

    @BeforeAll
    static void register() {
        probe = StateTreeNodeTypes.register("estest:node_ops_probe", Probe.class, Probe::new, "Test|Probes");
        check = StateTreeNodeTypes.register("estest:node_ops_check", Check.class, Check::new);
        score = StateTreeNodeTypes.register("estest:node_ops_score", Score.class, Score::new);
        eval = StateTreeNodeTypes.register("estest:node_ops_eval", Eval.class, Eval::new);
        hidden = StateTreeNodeTypes.register("estest:node_ops_hidden", HiddenTask.class, HiddenTask::new, "", true);
        forbidden = StateTreeNodeTypes.register("estest:node_ops_forbidden", ForbiddenTask.class, ForbiddenTask::new);
    }

    /** Root → A, B; a parameter Value. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        root.addChildState("A");
        root.addChildState("B");
        return data;
    }

    private static StateTreeEditorState state(StateTreeEditorData data, String name) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data.forEachState(s -> {
            if (s.name.equals(name)) {
                found[0] = s;
            }
        });
        return found[0];
    }

    // ---- which kind, which types ----

    @Test
    void aListHoldsTheKindOfNodeItIsFor() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorTransition transition = a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        assertEquals(StateTreeNodeTypes.Kind.EVALUATOR, StateTreeEditorOps.kindOf(data, data.evaluators));
        assertEquals(StateTreeNodeTypes.Kind.TASK, StateTreeEditorOps.kindOf(data, data.globalTasks));
        assertEquals(StateTreeNodeTypes.Kind.TASK, StateTreeEditorOps.kindOf(data, a.tasks));
        assertEquals(StateTreeNodeTypes.Kind.CONSIDERATION, StateTreeEditorOps.kindOf(data, a.considerations));
        assertEquals(StateTreeNodeTypes.Kind.CONDITION, StateTreeEditorOps.kindOf(data, a.enterConditions));
        assertEquals(StateTreeNodeTypes.Kind.CONDITION, StateTreeEditorOps.kindOf(data, transition.conditions));
    }

    @Test
    void thePickerOffersTheListsKindThatIsNotHiddenAndThatTheSchemaAllows() {
        List<StateTreeNodeTypes.Type> tasks = StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.TASK);
        assertTrue(tasks.contains(probe));
        assertFalse(tasks.contains(hidden), "hidden: a file can name it, the picker does not offer it");
        assertFalse(tasks.contains(forbidden), "not allowed by the schema");
        assertFalse(tasks.contains(check) || tasks.contains(score) || tasks.contains(eval), "another kind");
        assertTrue(StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.TASK).contains(forbidden),
                "no schema: every type of the kind");
        assertFalse(StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.TASK).contains(hidden));
        assertTrue(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.CONDITION).contains(check));
        assertTrue(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.CONSIDERATION).contains(score));
        assertTrue(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.EVALUATOR).contains(eval));
        for (StateTreeNodeTypes.Type type : StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.CONDITION)) {
            assertEquals(StateTreeNodeTypes.Kind.CONDITION, type.kind());
        }
    }

    @Test
    void aTypesCategoryIsItsLevelsTopFirst() {
        assertEquals(List.of("Test", "Probes"), probe.categoryPath());
        assertEquals(List.of(), check.categoryPath(), "no category: the top");
        assertEquals("es.state_tree.node.estest.node_ops_probe.tips", probe.tipsKey());
        assertTrue(hidden.hidden());
        assertFalse(probe.hidden());
    }

    @Test
    void theSearchWantsEveryWordInTheNameInAnyOrderAndAnyCase() {
        assertTrue(StateTreeEditorOps.searchMatches("", "Move To"), "no words: everything");
        assertTrue(StateTreeEditorOps.searchMatches("   ", "Move To"));
        assertTrue(StateTreeEditorOps.searchMatches("move", "Move To"));
        assertTrue(StateTreeEditorOps.searchMatches("to MOVE", "Move To"), "any order, any case");
        assertTrue(StateTreeEditorOps.searchMatches("  ove   o ", "Move To"), "parts of words, the spaces between any");
        assertFalse(StateTreeEditorOps.searchMatches("move tag", "Move To"), "every word must be in it");
        assertFalse(StateTreeEditorOps.searchMatches("moveto", "Move To"));
    }

    // ---- adding, replacing ----

    @Test
    void anAddedNodeGoesAtTheEndWithItsOwnIdAndData() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> first = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> second = StateTreeEditorOps.addNode(a.tasks, probe);
        assertEquals(List.of(first, second), a.tasks);
        assertNotEquals(first.id, second.id);
        assertInstanceOf(Probe.class, second.getNode());
        assertInstanceOf(Probe.Data.class, second.instanceData());
        assertNotSame(first.instanceData(), second.instanceData());
    }

    @Test
    void aReplacedNodeIsANewOneOfTheNewTypeKeepingOnlyItsPlaceInTheExpression() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> before = StateTreeEditorOps.addNode(a.enterConditions, check);
        StateTreeEditorNode<?> old = StateTreeEditorOps.addNode(a.enterConditions, check);
        StateTreeEditorNode<?> after = StateTreeEditorOps.addNode(a.enterConditions, check);
        old.expressionIndent = 2;
        old.expressionOperand = ExpressionOperand.OR;
        old.<Check.Data>getInstanceData().threshold = 5;
        old.getNode().name = "Mine";
        StateTreeEditorNode<?> replaced = StateTreeEditorOps.replaceNode(a.enterConditions, 1, check);
        assertEquals(List.of(before, replaced, after), a.enterConditions);
        assertNotEquals(old.id, replaced.id, "a new id: what was bound into the old one is not carried over");
        assertEquals(2, replaced.expressionIndent);
        assertEquals(ExpressionOperand.OR, replaced.expressionOperand);
        assertEquals(0, replaced.<Check.Data>getInstanceData().threshold, "its data the type's defaults");
        assertEquals("", replaced.getNode().name);
    }

    // ---- the expression ----

    private static List<StateTreeEditorNode<?>> conditions(int... indents) {
        List<StateTreeEditorNode<?>> list = new ArrayList<>();
        for (int indent : indents) {
            StateTreeEditorNode<?> node = new StateTreeEditorNode<>(new Check());
            node.expressionIndent = indent;
            list.add(node);
        }
        return list;
    }

    private static String brackets(List<StateTreeEditorNode<?>> list) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            int[] parens = StateTreeEditorOps.parentheses(list, i);
            out.append(i == 0 ? "" : " ").append("(".repeat(parens[0])).append((char) ('A' + i))
                    .append(")".repeat(parens[1]));
        }
        return out.toString();
    }

    @Test
    void anExpressionReadsWithUnrealsBrackets() {
        assertEquals("A", brackets(conditions(0)), "one: none");
        assertEquals("(A B)", brackets(conditions(0, 0)), "two at the top: IF (A AND B), as Unreal draws it");
        assertEquals("(A B C)", brackets(conditions(0, 0, 0)));
        assertEquals("((A B) C)", brackets(conditions(0, 1, 0)));
        assertEquals("(A (B C))", brackets(conditions(0, 0, 1)));
        assertEquals("((A (B C)))", brackets(conditions(0, 1, 2)));
        assertEquals("(A B)", brackets(conditions(3, 0)), "the first item's own indent is not drawn");
        assertEquals("", brackets(conditions()));
    }

    @Test
    void anIndentStaysBetweenNoneAndOneUnderTheMost() {
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(new Check());
        StateTreeEditorOps.setIndent(node, 2);
        assertEquals(2, node.expressionIndent);
        StateTreeEditorOps.setIndent(node, StateTreeCompiler.MAX_EXPRESSION_INDENT + 5);
        assertEquals(StateTreeCompiler.MAX_EXPRESSION_INDENT - 1, node.expressionIndent);
        StateTreeEditorOps.setIndent(node, -1);
        assertEquals(0, node.expressionIndent);
    }

    @Test
    void aNodeIsRenamedTrimmedAndNeverToNothing() {
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(new Probe());
        assertTrue(StateTreeEditorOps.renameNode(node, "  Walk  "));
        assertEquals("Walk", node.getNode().name);
        assertFalse(StateTreeEditorOps.renameNode(node, "   "));
        assertFalse(StateTreeEditorOps.renameNode(node, null));
        assertEquals("Walk", node.getNode().name, "a refused name leaves the old one");
    }

    // ---- copies ----

    @Test
    void aCopyHasTheSameIdAndItsOwnDataAndPlace() {
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(new Check());
        node.<Check.Data>getInstanceData().threshold = 4;
        node.expressionIndent = 1;
        node.expressionOperand = ExpressionOperand.OR;
        node.getNode().name = "Guard";
        StateTreeEditorNode<?> copy = StateTreeEditorOps.copyNode(node);
        assertEquals(node.id, copy.id);
        assertNotSame(node.getNode(), copy.getNode());
        assertNotSame(node.instanceData(), copy.instanceData());
        assertEquals(4, copy.<Check.Data>getInstanceData().threshold);
        assertEquals("Guard", copy.getNode().name);
        assertEquals(1, copy.expressionIndent);
        assertEquals(ExpressionOperand.OR, copy.expressionOperand);
        copy.<Check.Data>getInstanceData().threshold = 9;
        assertEquals(4, node.<Check.Data>getInstanceData().threshold, "changing the copy leaves the original");
    }

    @Test
    void aCopyOfNodesTakesTheBindingsIntoThemAndNoOthers() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> copied = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> left = StateTreeEditorOps.addNode(a.tasks, probe);
        data.addPropertyBinding(data.rootParametersId, "Value", copied.id, "value");
        data.addPropertyBinding(data.rootParametersId, "Value", copied.nodeId(), "name");
        data.addPropertyBinding(data.rootParametersId, "Value", left.id, "value");
        data.addPropertyBinding(copied.id, "value", left.id, "other");
        List<StateTreeEditorPropertyBinding> taken = StateTreeEditorOps.bindingsIntoNodes(data, List.of(copied));
        assertEquals(2, taken.size(), "into its data and into its own struct: " + taken);
        for (StateTreeEditorPropertyBinding binding : taken) {
            assertTrue(binding.targetPath().structId().equals(copied.id)
                    || binding.targetPath().structId().equals(copied.nodeId()));
        }
    }

    @Test
    void reidentifiedCopiesGetNewIdsAndTheBindingsIntoThemMoveWithThem() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> source = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> reader = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorTransition transition = a.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, b);
        StateTreeEditorNode<?> guard = transition.addCondition(new Check());
        data.addPropertyBinding(data.rootParametersId, "Value", reader.id, "value");
        data.addPropertyBinding(source.id, "value", reader.id, "other");
        data.addPropertyBinding(transition.eventId(), "tag", guard.id, "threshold");
        List<StateTreeEditorPropertyBinding> bindings = new ArrayList<>(StateTreeEditorOps.bindingsIntoNodes(data,
                List.of(source, reader)));
        bindings.addAll(StateTreeEditorOps.bindingsIntoTransitions(data, List.of(transition)));

        List<StateTreeEditorNode<?>> nodes = List.of(StateTreeEditorOps.copyNode(source),
                StateTreeEditorOps.copyNode(reader));
        StateTreeEditorTransition transitionCopy = new StateTreeEditorTransition();
        transitionCopy.id = transition.id;
        transitionCopy.trigger = transition.trigger;
        transitionCopy.state = transition.state;
        transitionCopy.conditions.add(StateTreeEditorOps.copyNode(guard));
        List<StateTreeEditorPropertyBinding> moved = StateTreeEditorOps.reidentifyNodes(nodes, List.of(transitionCopy),
                bindings);

        UUID sourceCopy = nodes.get(0).id;
        UUID readerCopy = nodes.get(1).id;
        UUID guardCopy = transitionCopy.conditions.getFirst().id;
        assertFalse(Set.of(source.id, reader.id, guard.id, transition.id).contains(sourceCopy));
        assertNotEquals(reader.id, readerCopy);
        assertNotEquals(guard.id, guardCopy);
        assertNotEquals(transition.id, transitionCopy.id);
        assertEquals(b.id, transitionCopy.state.id, "the state it goes to is left as it was");
        assertEquals(3, moved.size());
        assertTrue(moved.contains(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(readerCopy, "value"),
                false)), "a source outside the copies is left as it was: " + moved);
        assertTrue(moved.contains(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(sourceCopy, "value"), PropertyBindingPath.parse(readerCopy, "other"), false)),
                "a source among the copies moves with them");
        assertTrue(moved.contains(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(transitionCopy.eventId(), "tag"), PropertyBindingPath.parse(guardCopy, "threshold"),
                false)), "the transition's event moves with the transition");
    }

    // ---- paste ----

    @Test
    void aPasteIsRefusedForNothingTheWrongKindOrATypeTheSchemaDoesNotAllow() {
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> condition = new StateTreeEditorNode<>(new Check());
        StateTreeEditorNode<?> banned = new StateTreeEditorNode<>(new ForbiddenTask());
        StateTreeEditorNode<?> unknown = new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:task", null));
        assertEquals(PasteRefusal.NOTHING_TO_PASTE, StateTreeEditorOps.canPasteNodes(null, StateTreeNodeTypes.Kind.TASK,
                List.of()));
        assertEquals(PasteRefusal.WRONG_KIND, StateTreeEditorOps.canPasteNodes(null, StateTreeNodeTypes.Kind.TASK,
                List.of(task, condition)), "every copy must be of the list's kind");
        assertEquals(PasteRefusal.NOT_ALLOWED_BY_SCHEMA, StateTreeEditorOps.canPasteNodes(new Picky(),
                StateTreeNodeTypes.Kind.TASK, List.of(task, banned)));
        assertNull(StateTreeEditorOps.canPasteNodes(null, StateTreeNodeTypes.Kind.TASK, List.of(task, banned)),
                "no schema: any of the kind");
        assertNull(StateTreeEditorOps.canPasteNodes(new Picky(), StateTreeNodeTypes.Kind.CONDITION, List.of(condition)));
        assertNull(StateTreeEditorOps.canPasteNodes(new Picky(), StateTreeNodeTypes.Kind.CONDITION, List.of(unknown)),
                "a node of a type this build does not have goes anywhere, as it was read");
    }

    @Test
    void aPasteOnANodePutsTheFirstCopyInItsPlaceAndTheRestAfterIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> one = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> two = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> three = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> x = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> y = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorOps.pasteNodes(a.tasks, 1, List.of(x, y));
        assertEquals(List.of(one, x, y, three), a.tasks, "the node pasted on is overwritten");
        assertFalse(a.tasks.contains(two));
        StateTreeEditorOps.pasteNodes(a.tasks, 3, List.of(two));
        assertEquals(List.of(one, x, y, two), a.tasks);
    }

    @Test
    void aDuplicateGoesAboveItsOriginalWithANewIdAndTheBindingsIntoItCopied() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> first = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> original = StateTreeEditorOps.addNode(a.tasks, probe);
        original.<Probe.Data>getInstanceData().other = 3;
        data.addPropertyBinding(data.rootParametersId, "Value", original.id, "value");
        StateTreeEditorNode<?> copy = StateTreeEditorOps.duplicateNode(data, a.tasks, 1);
        assertEquals(List.of(first, copy, original), a.tasks, "at the original's place, so above it");
        assertNotEquals(original.id, copy.id);
        assertEquals(3, copy.<Probe.Data>getInstanceData().other);
        assertEquals(2, data.bindings.size(), "the original keeps its binding, the copy gets its own");
        assertTrue(data.bindings.contains(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(copy.id, "value"),
                false)));
    }

    // ---- other states ----

    @Test
    void aNodeGoesIntoTheListOfAStateForItsKind() {
        StateTreeEditorState state = new StateTreeEditorState("S");
        assertSame(state.tasks, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.TASK));
        assertSame(state.enterConditions, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.CONDITION));
        assertSame(state.considerations, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.CONSIDERATION));
        assertNull(StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.EVALUATOR), "a state has no evaluators");
    }

    @Test
    void aNodeMovedOntoAnotherStateIsTheSameNodeAtTheEndOfItsList() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> moving = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> staying = StateTreeEditorOps.addNode(a.tasks, probe);
        StateTreeEditorNode<?> there = StateTreeEditorOps.addNode(b.tasks, probe);
        data.addPropertyBinding(data.rootParametersId, "Value", moving.id, "value");
        UUID id = moving.id;
        assertFalse(StateTreeEditorOps.moveNode(data, moving, a), "onto its own state: nothing");
        assertTrue(StateTreeEditorOps.moveNode(data, moving, b));
        assertEquals(List.of(staying), a.tasks);
        assertEquals(List.of(there, moving), b.tasks);
        assertEquals(id, moving.id, "the same node, its id and the bindings into it kept");
        assertEquals(1, data.bindings.size());
        assertSame(b, StateTreeEditorOps.stateOf(data, moving));
        StateTreeEditorNode<?> evaluator = data.addEvaluator(new Eval());
        assertFalse(StateTreeEditorOps.moveNode(data, evaluator, b), "not in a state");
        assertNull(StateTreeEditorOps.stateOf(data, evaluator));
    }

    @Test
    void nodesAndTransitionsPastedIntoStatesAreEachStatesOwnCopies() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> condition = new StateTreeEditorNode<>(new Check());
        StateTreeEditorNode<?> consideration = new StateTreeEditorNode<>(new Score());
        StateTreeEditorNode<?> evaluator = new StateTreeEditorNode<>(new Eval());
        StateTreeEditorTransition transition = new StateTreeEditorTransition(TransitionTrigger.ON_STATE_COMPLETED,
                TransitionType.GOTO_STATE, b);
        transition.addCondition(new Check());
        List<StateTreeEditorPropertyBinding> bindings = List.of(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(task.id, "value"),
                false));
        StateTreeEditorOps.pasteNodesAndTransitions(data, List.of(a, b), () -> new StateTreeEditorOps.CopiedNodes(
                List.of(StateTreeEditorOps.copyNode(task), StateTreeEditorOps.copyNode(condition),
                        StateTreeEditorOps.copyNode(consideration), StateTreeEditorOps.copyNode(evaluator)),
                List.of(copyOf(transition)), bindings));

        for (StateTreeEditorState state : List.of(a, b)) {
            assertEquals(1, state.tasks.size(), state.name);
            assertEquals(1, state.enterConditions.size(), "a condition goes in as an enter condition");
            assertEquals(1, state.considerations.size());
            assertEquals(1, state.transitions.size());
            assertEquals(b.id, state.transitions.getFirst().state.id);
            assertEquals(1, state.transitions.getFirst().conditions.size());
        }
        assertNotEquals(a.tasks.getFirst().id, b.tasks.getFirst().id, "each state its own copies");
        assertFalse(Set.of(task.id, condition.id, consideration.id).contains(a.tasks.getFirst().id));
        assertNotEquals(a.transitions.getFirst().id, b.transitions.getFirst().id);
        assertNotEquals(a.transitions.getFirst().conditions.getFirst().id,
                b.transitions.getFirst().conditions.getFirst().id);
        assertTrue(data.evaluators.isEmpty(), "evaluators are left out");
        assertEquals(2, data.bindings.size(), "each copy its own binding: " + data.bindings);
        Set<UUID> targets = new HashSet<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            targets.add(binding.targetPath().structId());
        }
        assertEquals(Set.of(a.tasks.getFirst().id, b.tasks.getFirst().id), targets);
    }

    private static StateTreeEditorTransition copyOf(StateTreeEditorTransition transition) {
        StateTreeEditorTransition copy = new StateTreeEditorTransition();
        copy.id = transition.id;
        copy.trigger = transition.trigger;
        copy.state = new StateTreeStateLink();
        copy.state.linkType = transition.state.linkType;
        copy.state.id = transition.state.id;
        copy.state.name = transition.state.name;
        for (StateTreeEditorNode<?> condition : transition.conditions) {
            copy.conditions.add(StateTreeEditorOps.copyNode(condition));
        }
        return copy;
    }
}
