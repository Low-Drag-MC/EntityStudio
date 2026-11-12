package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps.PasteRefusal;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>The editor's node edits</b> ({@link StateTreeEditorOps}, the nodes section) — Unreal's node details, node picker,
 * copy and paste ({@code ue-editor.md} §4.2–§4.3, §7, §9) and the chips in a state's row (§3.3).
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

    /** Another condition — what a Check is replaced with. */
    public static class Gate extends StateTreeConditionBase {}

    public static class Score extends StateTreeConsiderationBase {}

    public static class Eval extends StateTreeEvaluatorBase {}

    /** A task the picker leaves out — Unreal's {@code meta=(Hidden)}. */
    public static class HiddenTask extends StateTreeTaskBase {}

    /** A task {@link Picky} does not allow. */
    public static class ForbiddenTask extends StateTreeTaskBase {}

    /** A condition {@link Picky} does not allow. */
    public static class ForbiddenCheck extends StateTreeConditionBase {}

    /** A schema that allows every node but {@link ForbiddenTask} and {@link ForbiddenCheck}. */
    public static class Picky extends StateTreeSchema {
        @Override
        public boolean isNodeAllowed(Class<? extends StateTreeNodeBase> nodeClass) {
            return nodeClass != ForbiddenTask.class && nodeClass != ForbiddenCheck.class;
        }
    }

    /** A task whose picker entries it gives itself, each a node of it set its own way — as a node written as a graph lists each graph. */
    public static class Listed extends StateTreeTaskBase {
        public String which = "";
    }

    private static StateTreeNodeTypes.Type probe;
    private static StateTreeNodeTypes.Type check;
    private static StateTreeNodeTypes.Type gate;
    private static StateTreeNodeTypes.Type score;
    private static StateTreeNodeTypes.Type eval;
    private static StateTreeNodeTypes.Type hidden;
    private static StateTreeNodeTypes.Type forbidden;
    private static StateTreeNodeTypes.Type listed;

    @BeforeAll
    static void register() {
        probe = StateTreeNodeTypes.register("estest:node_ops_probe", Probe.class, Probe::new, "Test|Probes");
        check = StateTreeNodeTypes.register("estest:node_ops_check", Check.class, Check::new);
        gate = StateTreeNodeTypes.register("estest:node_ops_gate", Gate.class, Gate::new);
        score = StateTreeNodeTypes.register("estest:node_ops_score", Score.class, Score::new);
        eval = StateTreeNodeTypes.register("estest:node_ops_eval", Eval.class, Eval::new);
        hidden = StateTreeNodeTypes.register("estest:node_ops_hidden", HiddenTask.class, HiddenTask::new, "", true);
        forbidden = StateTreeNodeTypes.register("estest:node_ops_forbidden", ForbiddenTask.class, ForbiddenTask::new);
        // hidden itself, as the types of nodes written as graphs are: only its entries are listed
        listed = StateTreeNodeTypes.register("estest:node_ops_listed", Listed.class, Listed::new, "", true);
        StateTreeNodeTypes.registerEntries(
                listed.id(), type -> List.of(listedEntry(type, "First"), listedEntry(type, "Second")));
    }

    private static StateTreeNodeTypes.Entry listedEntry(StateTreeNodeTypes.Type type, String which) {
        return new StateTreeNodeTypes.Entry(
                type.id() + "@" + which,
                type,
                StateTreeText.literal(which),
                List.of("Listed"),
                () -> {
                    Listed node = new Listed();
                    node.which = which;
                    return node;
                },
                node -> node instanceof Listed made && which.equals(made.which));
    }

    /** The types of {@code entries}. */
    private static List<StateTreeNodeTypes.Type> types(List<StateTreeNodeTypes.Entry> entries) {
        return entries.stream().map(StateTreeNodeTypes.Entry::type).toList();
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
    void thePickerOffersTheListsKindThatIsNotHiddenAndThatTheSchemaAllows() {
        List<StateTreeNodeTypes.Type> tasks =
                types(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.TASK));
        assertTrue(tasks.contains(probe));
        assertFalse(tasks.contains(hidden), "hidden: a file can name it, the picker does not offer it");
        assertFalse(tasks.contains(forbidden), "not allowed by the schema");
        assertFalse(tasks.contains(check) || tasks.contains(score) || tasks.contains(eval), "another kind");
        assertTrue(
                types(StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.TASK))
                        .contains(forbidden),
                "no schema: every type of the kind");
        assertFalse(types(StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.TASK))
                .contains(hidden));
        assertTrue(types(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.CONDITION))
                .contains(check));
        assertTrue(types(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.CONSIDERATION))
                .contains(score));
        assertTrue(types(StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.EVALUATOR))
                .contains(eval));
        for (StateTreeNodeTypes.Type type :
                types(StateTreeEditorOps.pickable(null, StateTreeNodeTypes.Kind.CONDITION))) {
            assertEquals(StateTreeNodeTypes.Kind.CONDITION, type.kind());
        }
    }

    /**
     * A type that gives entries is listed as them, not as itself — each its own name and category, making its own node, and
     * knowing its nodes for Replace With; and not at all where the schema does not allow the type.
     */
    @Test
    void aTypeThatGivesEntriesIsListedAsThem() {
        List<StateTreeNodeTypes.Entry> tasks = StateTreeEditorOps.pickable(new Picky(), StateTreeNodeTypes.Kind.TASK);
        List<StateTreeNodeTypes.Entry> given =
                tasks.stream().filter(entry -> entry.type() == listed).toList();
        assertEquals(
                List.of("estest:node_ops_listed@First", "estest:node_ops_listed@Second"),
                given.stream().map(StateTreeNodeTypes.Entry::id).toList(),
                "its entries, though the type is hidden");
        assertEquals("Second", given.get(1).name().literal());
        assertEquals(List.of("Listed"), given.get(1).categoryPath());
        StateTreeEditorData data = tree();
        StateTreeEditorNode<?> node = StateTreeEditorOps.addNode(state(data, "A").tasks, given.get(1));
        assertInstanceOf(Listed.class, node.getNode());
        assertEquals("Second", ((Listed) node.getNode()).which, "the entry's own node");
        assertTrue(given.get(1).isOf(node.getNode()) && !given.get(0).isOf(node.getNode()), "and only its own");
        assertFalse(StateTreeNodeTypes.Entry.of(probe).isOf(node.getNode()), "a type's own entry knows only its class");
        StateTreeSchema noListed = new StateTreeSchema() {
            @Override
            public boolean isNodeAllowed(Class<? extends StateTreeNodeBase> nodeClass) {
                return nodeClass != Listed.class;
            }
        };
        assertFalse(
                types(StateTreeEditorOps.pickable(noListed, StateTreeNodeTypes.Kind.TASK))
                        .contains(listed),
                "the schema decides for the type's entries");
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
        StateTreeEditorNode<?> first = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> second = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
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
        StateTreeEditorNode<?> before =
                StateTreeEditorOps.addNode(a.enterConditions, StateTreeNodeTypes.Entry.of(check));
        StateTreeEditorNode<?> old = StateTreeEditorOps.addNode(a.enterConditions, StateTreeNodeTypes.Entry.of(check));
        StateTreeEditorNode<?> after =
                StateTreeEditorOps.addNode(a.enterConditions, StateTreeNodeTypes.Entry.of(check));
        old.expressionIndent = 2;
        old.expressionOperand = ExpressionOperand.OR;
        old.<Check.Data>getInstanceData().threshold = 5;
        old.getNode().name = "Mine";
        before.<Check.Data>getInstanceData().threshold = 6;
        StateTreeEditorNode<?> replaced =
                StateTreeEditorOps.replaceNode(a.enterConditions, 1, StateTreeNodeTypes.Entry.of(gate));
        assertEquals(List.of(before, replaced, after), a.enterConditions);
        assertInstanceOf(Gate.class, replaced.getNode(), "the new type");
        assertNotEquals(old.id, replaced.id, "a new id: what was bound into the old one is not carried over");
        assertEquals(2, replaced.expressionIndent);
        assertEquals(ExpressionOperand.OR, replaced.expressionOperand);
        assertEquals("", replaced.getNode().name);
        StateTreeEditorNode<?> same =
                StateTreeEditorOps.replaceNode(a.enterConditions, 0, StateTreeNodeTypes.Entry.of(check));
        assertNotEquals(before.id, same.id, "the same type: still a new node");
        assertEquals(0, same.<Check.Data>getInstanceData().threshold, "its data the type's defaults");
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
            out.append(i == 0 ? "" : " ")
                    .append("(".repeat(parens[0]))
                    .append((char) ('A' + i))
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
        StateTreeEditorNode<?> copied = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> left = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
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
        StateTreeEditorNode<?> source = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> reader = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorTransition transition =
                a.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, b);
        StateTreeEditorNode<?> guard = transition.addCondition(new Check());
        data.addPropertyBinding(data.rootParametersId, "Value", reader.id, "value");
        data.addPropertyBinding(source.id, "value", reader.id, "other");
        data.addPropertyBinding(transition.eventId(), "tag", guard.id, "threshold");
        // into the node itself (its own struct, not its data) — a separate id the copy must map too
        data.addPropertyBinding(source.nodeId(), "value", reader.nodeId(), "name");
        data.addPropertyBinding(data.rootParametersId, "Value", guard.nodeId(), "name");
        List<StateTreeEditorPropertyBinding> bindings =
                new ArrayList<>(StateTreeEditorOps.bindingsIntoNodes(data, List.of(source, reader)));
        bindings.addAll(StateTreeEditorOps.bindingsIntoTransitions(data, List.of(transition)));

        List<StateTreeEditorNode<?>> nodes =
                List.of(StateTreeEditorOps.copyNode(source), StateTreeEditorOps.copyNode(reader));
        StateTreeEditorTransition transitionCopy = new StateTreeEditorTransition();
        transitionCopy.id = transition.id;
        transitionCopy.trigger = transition.trigger;
        transitionCopy.state = transition.state;
        transitionCopy.conditions.add(StateTreeEditorOps.copyNode(guard));
        List<StateTreeEditorPropertyBinding> moved =
                StateTreeEditorOps.reidentifyNodes(nodes, List.of(transitionCopy), bindings);

        UUID sourceCopy = nodes.get(0).id;
        UUID readerCopy = nodes.get(1).id;
        UUID guardCopy = transitionCopy.conditions.getFirst().id;
        assertFalse(Set.of(source.id, reader.id, guard.id, transition.id).contains(sourceCopy));
        assertNotEquals(reader.id, readerCopy);
        assertNotEquals(guard.id, guardCopy);
        assertNotEquals(transition.id, transitionCopy.id);
        assertEquals(b.id, transitionCopy.state.id, "the state it goes to is left as it was");
        assertEquals(5, moved.size());
        assertTrue(
                moved.contains(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(data.rootParametersId, "Value"),
                        PropertyBindingPath.parse(readerCopy, "value"),
                        false)),
                "a source outside the copies is left as it was: " + moved);
        assertTrue(
                moved.contains(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(sourceCopy, "value"),
                        PropertyBindingPath.parse(readerCopy, "other"),
                        false)),
                "a source among the copies moves with them");
        assertTrue(
                moved.contains(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(transitionCopy.eventId(), "tag"),
                        PropertyBindingPath.parse(guardCopy, "threshold"),
                        false)),
                "the transition's event moves with the transition");
        assertTrue(
                moved.contains(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(nodes.get(0).nodeId(), "value"),
                        PropertyBindingPath.parse(nodes.get(1).nodeId(), "name"),
                        false)),
                "a node's own struct moves with it, as a source and as a target");
        assertTrue(
                moved.contains(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(data.rootParametersId, "Value"),
                        PropertyBindingPath.parse(
                                transitionCopy.conditions.getFirst().nodeId(), "name"),
                        false)),
                "a transition condition's own struct too");
    }

    // ---- paste ----

    private static void assertRefused(
            PasteRefusal.Reason reason, @Nullable StateTreeNodeBase node, @Nullable PasteRefusal refusal) {
        assertRefused(reason, node, refusal, "refused: " + reason);
    }

    private static void assertRefused(
            PasteRefusal.Reason reason,
            @Nullable StateTreeNodeBase node,
            @Nullable PasteRefusal refusal,
            String message) {
        assertNotNull(refusal, message);
        assertEquals(reason, refusal.reason(), message);
        assertSame(node, refusal.node(), message);
    }

    private static StateTreeEditorTransition transitionWith(StateTreeEditorNode<?>... conditions) {
        StateTreeEditorTransition transition = new StateTreeEditorTransition();
        transition.conditions.addAll(List.of(conditions));
        return transition;
    }

    @Test
    void aPasteOnANodeTakesWholeNodesOfItsKindTheSchemaAllowsAndNoTransitions() {
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> condition = new StateTreeEditorNode<>(new Check());
        StateTreeEditorNode<?> banned = new StateTreeEditorNode<>(new ForbiddenTask());
        StateTreeEditorNode<?> unknown = new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:task", null));
        StateTreeNodeTypes.Kind tasks = StateTreeNodeTypes.Kind.TASK;
        assertNull(
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(), List.of()),
                "an empty clipboard: nothing against it, and nothing pasted");
        assertNull(StateTreeEditorOps.canPasteNodes(new Picky(), tasks, List.of(task), List.of()));
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                condition.getNode(),
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(task, condition), List.of()));
        assertRefused(
                PasteRefusal.Reason.NOT_ALLOWED_BY_SCHEMA,
                banned.getNode(),
                StateTreeEditorOps.canPasteNodes(new Picky(), tasks, List.of(task, banned), List.of()));
        assertNull(
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(task, banned), List.of()),
                "no schema: any of the kind");
        assertRefused(
                PasteRefusal.Reason.INVALID_DATA,
                unknown.getNode(),
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(unknown), List.of()));
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                null,
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(task), List.of(new StateTreeEditorTransition())));
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                null,
                StateTreeEditorOps.canPasteNodes(null, tasks, List.of(), List.of(new StateTreeEditorTransition())),
                "transitions alone into a node list: the wrong kind, not nothing");
        assertRefused(
                PasteRefusal.Reason.INVALID_DATA,
                unknown.getNode(),
                StateTreeEditorOps.canPasteNodes(
                        null, tasks, List.of(unknown), List.of(new StateTreeEditorTransition())),
                "Unreal checks the nodes before the transitions");
    }

    @Test
    void aPasteOnATransitionTakesNoNodesAndTransitionsWhoseConditionsAreConditions() {
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> condition = new StateTreeEditorNode<>(new Check());
        StateTreeEditorNode<?> banned = new StateTreeEditorNode<>(new ForbiddenCheck());
        assertNull(StateTreeEditorOps.canPasteTransitions(new Picky(), List.of(), List.of()));
        assertNull(StateTreeEditorOps.canPasteTransitions(new Picky(), List.of(), List.of(transitionWith(condition))));
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                condition.getNode(),
                StateTreeEditorOps.canPasteTransitions(null, List.of(condition), List.of(transitionWith())),
                "a node is not a transition, whatever it is");
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                task.getNode(),
                StateTreeEditorOps.canPasteTransitions(null, List.of(), List.of(transitionWith(condition, task))));
        assertRefused(
                PasteRefusal.Reason.NOT_ALLOWED_BY_SCHEMA,
                banned.getNode(),
                StateTreeEditorOps.canPasteTransitions(new Picky(), List.of(), List.of(transitionWith(banned))));
    }

    @Test
    void nodesAndTransitionsPastedIntoStatesTakeAnyKindTheSchemaAllows() {
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorNode<?> condition = new StateTreeEditorNode<>(new Check());
        StateTreeEditorNode<?> evaluator = new StateTreeEditorNode<>(new Eval());
        StateTreeEditorNode<?> banned = new StateTreeEditorNode<>(new ForbiddenTask());
        StateTreeEditorNode<?> unknown = new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:task", null));
        assertNull(
                StateTreeEditorOps.canPasteIntoStates(
                        new Picky(), List.of(task, condition, evaluator), List.of(transitionWith(condition))),
                "every kind: each goes where its kind goes, an evaluator nowhere");
        assertRefused(
                PasteRefusal.Reason.NOT_ALLOWED_BY_SCHEMA,
                banned.getNode(),
                StateTreeEditorOps.canPasteIntoStates(new Picky(), List.of(task, banned), List.of()));
        assertRefused(
                PasteRefusal.Reason.INVALID_DATA,
                unknown.getNode(),
                StateTreeEditorOps.canPasteIntoStates(null, List.of(unknown), List.of()));
        assertRefused(
                PasteRefusal.Reason.WRONG_KIND,
                task.getNode(),
                StateTreeEditorOps.canPasteIntoStates(null, List.of(), List.of(transitionWith(task))));
    }

    @Test
    void aPasteOnANodePutsTheFirstCopyInItsPlaceAndTheRestAfterIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorNode<?> one = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> two = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> three = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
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
        StateTreeEditorNode<?> first = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> original = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        original.<Probe.Data>getInstanceData().other = 3;
        data.addPropertyBinding(data.rootParametersId, "Value", original.id, "value");
        StateTreeEditorNode<?> copy = StateTreeEditorOps.duplicateNode(data, a.tasks, 1);
        assertEquals(List.of(first, copy, original), a.tasks, "at the original's place, so above it");
        assertNotEquals(original.id, copy.id);
        assertEquals(3, copy.<Probe.Data>getInstanceData().other);
        assertEquals(2, data.bindings.size(), "the original keeps its binding, the copy gets its own");
        assertTrue(data.bindings.contains(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(copy.id, "value"),
                false)));
    }

    // ---- other states ----

    @Test
    void aNodeGoesIntoTheListOfAStateForItsKind() {
        StateTreeEditorState state = new StateTreeEditorState("S");
        assertSame(state.tasks, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.TASK));
        assertSame(state.enterConditions, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.CONDITION));
        assertSame(state.considerations, StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.CONSIDERATION));
        assertNull(
                StateTreeEditorOps.stateListFor(state, StateTreeNodeTypes.Kind.EVALUATOR), "a state has no evaluators");
    }

    @Test
    void aNodeMovedOntoAnotherStateIsTheSameNodeAtTheEndOfItsList() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> moving = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> staying = StateTreeEditorOps.addNode(a.tasks, StateTreeNodeTypes.Entry.of(probe));
        StateTreeEditorNode<?> there = StateTreeEditorOps.addNode(b.tasks, StateTreeNodeTypes.Entry.of(probe));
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
    void aConditionMovedOntoAnotherStateGoesToItsEnterConditionsAndLeavesItsOwn() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> moving = a.addEnterCondition(new Check());
        StateTreeEditorNode<?> staying = a.addEnterCondition(new Check());
        moving.expressionIndent = 1;
        moving.expressionOperand = ExpressionOperand.OR;
        StateTreeEditorNode<?> there = b.addTask(new Probe());
        assertTrue(StateTreeEditorOps.moveNode(data, moving, b));
        assertEquals(List.of(staying), a.enterConditions, "gone from where it was");
        assertEquals(List.of(moving), b.enterConditions);
        assertEquals(List.of(there), b.tasks, "not among the tasks");
        assertEquals(1, moving.expressionIndent, "its place in the expression kept, as Unreal moves the node whole");
        assertEquals(ExpressionOperand.OR, moving.expressionOperand);
    }

    @Test
    void aNodeOfATypeThisBuildDoesNotHaveIsNeitherMovedNorPasted() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = state(data, "A");
        StateTreeEditorState b = state(data, "B");
        StateTreeEditorNode<?> unknown = new StateTreeEditorNode<>(new StateTreeUnknownNode("othermod:task", null));
        a.tasks.add(unknown);
        assertFalse(StateTreeEditorOps.moveNode(data, unknown, b), "no kind, no list to go in");
        assertEquals(List.of(unknown), a.tasks);
        StateTreeEditorNode<?> task = new StateTreeEditorNode<>(new Probe());
        StateTreeEditorOps.pasteNodesAndTransitions(
                data,
                List.of(b),
                () -> new StateTreeEditorOps.CopiedNodes(
                        List.of(StateTreeEditorOps.copyNode(unknown), StateTreeEditorOps.copyNode(task)),
                        List.of(),
                        List.of()));
        assertEquals(1, b.tasks.size(), "the unknown one left out, the rest pasted");
        assertInstanceOf(Probe.class, b.tasks.getFirst().getNode());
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
        StateTreeEditorTransition transition =
                new StateTreeEditorTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        transition.addCondition(new Check());
        List<StateTreeEditorPropertyBinding> bindings = List.of(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(task.id, "value"),
                false));
        StateTreeEditorOps.pasteNodesAndTransitions(
                data,
                List.of(a, b),
                () -> new StateTreeEditorOps.CopiedNodes(
                        List.of(
                                StateTreeEditorOps.copyNode(task), StateTreeEditorOps.copyNode(condition),
                                StateTreeEditorOps.copyNode(consideration), StateTreeEditorOps.copyNode(evaluator)),
                        List.of(copyOf(transition)),
                        bindings));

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
        assertNotEquals(
                a.transitions.getFirst().conditions.getFirst().id,
                b.transitions.getFirst().conditions.getFirst().id);
        assertTrue(data.evaluators.isEmpty(), "evaluators are left out");
        assertEquals(2, data.bindings.size(), "each copy its own binding: " + data.bindings);
        Set<UUID> targets = new HashSet<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            targets.add(binding.targetPath().structId());
        }
        assertEquals(Set.of(a.tasks.getFirst().id, b.tasks.getFirst().id), targets);
    }

    @Test
    void aPasteOnATransitionPutsTheFirstCopyInItsPlaceAndTheRestAfterIt() {
        List<StateTreeEditorTransition> list = new ArrayList<>();
        StateTreeEditorTransition one = new StateTreeEditorTransition();
        StateTreeEditorTransition two = new StateTreeEditorTransition();
        StateTreeEditorTransition three = new StateTreeEditorTransition();
        list.addAll(List.of(one, two, three));
        StateTreeEditorTransition x = new StateTreeEditorTransition();
        StateTreeEditorTransition y = new StateTreeEditorTransition();
        StateTreeEditorOps.pasteTransitions(list, 1, List.of(x, y));
        assertEquals(List.of(one, x, y, three), list);
    }

    // ---- a chip's item, where a transition's chip goes ----

    @Test
    void aChipsItemIsLookedForWhereUnrealsHandleLooksAndInItsOrder() {
        StateTreeEditorState state = new StateTreeEditorState("S");
        StateTreeEditorNode<?> condition = state.addEnterCondition(new Check());
        StateTreeEditorNode<?> task = state.addTask(new Probe());
        StateTreeEditorNode<?> consideration = state.addConsideration(new Score());
        StateTreeEditorNode<?> single = new StateTreeEditorNode<>(new Probe());
        state.singleTask = single;
        StateTreeEditorTransition transition =
                state.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        StateTreeEditorNode<?> guard = transition.addCondition(new Check());

        StateTreeEditorOps.ItemHandle at = StateTreeEditorOps.findItem(state, condition.id);
        assertSame(state.enterConditions, at.nodes());
        assertSame(condition, at.node());
        assertFalse(at.isTransition());
        assertSame(state.tasks, StateTreeEditorOps.findItem(state, task.id).nodes());
        assertSame(
                state.considerations,
                StateTreeEditorOps.findItem(state, consideration.id).nodes());
        StateTreeEditorOps.ItemHandle singleAt = StateTreeEditorOps.findItem(state, single.id);
        assertNull(singleAt.nodes(), "the single task is in no list");
        assertSame(single, singleAt.node());
        StateTreeEditorOps.ItemHandle transitionAt = StateTreeEditorOps.findItem(state, transition.id);
        assertTrue(transitionAt.isTransition());
        assertSame(transition, transitionAt.transition());
        assertNull(transitionAt.node());
        assertNull(StateTreeEditorOps.findItem(state, guard.id), "a transition's conditions are not looked in");
        assertNull(StateTreeEditorOps.findItem(state, UUID.randomUUID()));

        // the same id twice — a file edited by hand — is found where Unreal looks first
        StateTreeEditorNode<?> twin = new StateTreeEditorNode<>(task.id, new Probe());
        state.enterConditions.add(twin);
        assertSame(twin, StateTreeEditorOps.findItem(state, task.id).node(), "enter conditions before tasks");
    }

    @Test
    void aTransitionsChipGoesWhereUnrealsGetTransitionToStateSays() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState a1 = a.addChildState("A1");
        StateTreeEditorState a2 = a.addChildState("A2");
        StateTreeEditorState a3 = a.addChildState("A3");
        StateTreeEditorState b = root.addChildState("B");
        StateTreeEditorState c = root.addChildState("C");
        a2.enabled = false;
        b.selectionBehavior = StateTreeTypes.SelectionBehavior.NONE;
        assertSame(b, target(data, a1, TransitionType.GOTO_STATE, b));
        assertNull(
                target(data, a1, TransitionType.GOTO_STATE, new StateTreeEditorState("Gone")), "a state that is gone");
        assertSame(a, target(data, a1, TransitionType.PARENT, null));
        assertSame(a3, target(data, a1, TransitionType.NEXT_STATE, null), "the next selectable sibling: A2 is off");
        assertSame(a3, target(data, a1, TransitionType.NEXT_SELECTABLE_STATE, null));
        assertSame(c, target(data, a1, TransitionType.NEXT_PARENT, null), "the parent's: B selects nothing");
        assertSame(c, target(data, a1, TransitionType.NEXT_SELECTABLE_PARENT, null));
        assertNull(target(data, a3, TransitionType.NEXT_STATE, null), "the last has no next");
        assertNull(target(data, root, TransitionType.PARENT, null), "a top state has no parent");
        assertNull(target(data, root, TransitionType.NEXT_PARENT, null));
        for (TransitionType nowhere : List.of(TransitionType.NONE, TransitionType.SUCCEEDED, TransitionType.FAILED)) {
            assertNull(target(data, a1, nowhere, b), nowhere.name());
        }
    }

    @Nullable
    private static StateTreeEditorState target(
            StateTreeEditorData data,
            StateTreeEditorState owner,
            TransitionType type,
            @Nullable StateTreeEditorState to) {
        StateTreeEditorTransition transition = new StateTreeEditorTransition();
        transition.state = to == null ? new StateTreeStateLink(type) : StateTreeStateLink.to(to);
        transition.state.linkType = type;
        return StateTreeEditorOps.navigationTarget(data, owner, transition);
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
