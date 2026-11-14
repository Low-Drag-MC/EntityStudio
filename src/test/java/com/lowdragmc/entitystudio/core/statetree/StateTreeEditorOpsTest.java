package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps.Drop;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The editor's state edits — Unreal's {@code UStateTreeViewModel} rules for where a state goes
 * ({@code StateTreeViewModel.cpp}), the order a selection is copied, moved and duplicated in, what a copy's ids become, what
 * changing a state's type or a transition's trigger does, where a new transition goes, how a leaf's implicit completion is
 * shown — and the order the structs a binding may read come in ({@code GetAccessibleStructsInExecutionPath}). Research
 * {@code ue-editor.md} §3.2, §3.5–§3.7, §4.1, §5.5, §6.5.
 */
class StateTreeEditorOpsTest {

    /** A task with int properties — something a binding can target. */
    public static class Sink extends StateTreeTaskBase {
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

    /** A task that says where its state goes — a link a copy has to carry along. */
    public static class Jumper extends StateTreeTaskBase {
        public StateTreeStateLink to = new StateTreeStateLink();
    }

    /** A struct holding a link — what Unreal's copy finds wherever it sits in a node's data. */
    @StateTreeStruct
    public static class Hop {
        public StateTreeStateLink to = new StateTreeStateLink();
    }

    /** A task keeping links deep in its data — in a list, an array, a map — and in its run-time data. */
    public static class Hopper extends StateTreeTaskBase {
        public static class Data {
            public List<Hop> hops = new ArrayList<>(List.of(new Hop()));
            public Hop[] spare = {new Hop()};
            public Map<String, Hop> named = new HashMap<>(Map.of("one", new Hop()));
        }

        public static class Runtime {
            public Hop last = new Hop();
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public Class<?> getExecutionRuntimeDataType() {
            return Runtime.class;
        }
    }

    private static List<String> names(List<StateTreeEditorState> states) {
        return states.stream().map(s -> s.name).toList();
    }

    /** Root → A (A1, A2), B; a second top state Other. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addChildState("A1");
        a.addChildState("A2");
        root.addChildState("B");
        data.addSubTree("Other");
        return data;
    }

    /** A Linked Asset state's asset, by its reference. */
    private static final String ANY_TREE = "test:any_tree";

    private static StateTreeEditorState find(StateTreeEditorData data, String name) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data.forEachState(s -> {
            if (s.name.equals(name)) {
                found[0] = s;
            }
        });
        return found[0];
    }

    // ---- adding ----

    @Test
    void addStateGoesUnderATopStateAfterAnotherAndUnderTheFirstTopStateWithNothingSelected() {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = find(data, "Root");
        root.expanded = false;
        StateTreeEditorState underRoot = StateTreeEditorOps.addState(data, root);
        assertSame(root, underRoot.parent());
        assertSame(underRoot, root.children.getLast(), "a top state selected: its last child");
        assertTrue(root.expanded, "and the top state opened");
        assertEquals("", underRoot.name, "a new state has no name — Unreal's None, opened for renaming");

        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState afterA = StateTreeEditorOps.addState(data, a);
        assertEquals(1, root.children.indexOf(afterA), "another state selected: a sibling right after it");
        assertSame(root, afterA.parent());

        StateTreeEditorState none = StateTreeEditorOps.addState(data, null);
        assertSame(root, none.parent(), "nothing selected: under the first top state");
        assertSame(none, root.children.getLast());

        StateTreeEditorData empty = new StateTreeEditorData();
        StateTreeEditorState first = StateTreeEditorOps.addState(empty, null);
        assertEquals(List.of(first), empty.subTrees, "an empty tree: its first top state");
    }

    @Test
    void aSiblingOfATopStateIsANewSubtreeAndAChildGoesLast() {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = find(data, "Root");
        StateTreeEditorState sibling = StateTreeEditorOps.addSiblingState(data, root);
        assertNull(sibling.parent());
        assertEquals(1, data.subTrees.indexOf(sibling), "right after Root, before Other");
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState afterA = StateTreeEditorOps.addSiblingState(data, a);
        assertSame(root, afterA.parent(), "a sibling has the state's parent");
        StateTreeEditorState child = StateTreeEditorOps.addChildState(a);
        assertEquals(List.of("A1", "A2", ""), names(a.children));
        assertSame(a, child.parent());
    }

    // ---- the selection, deleting ----

    @Test
    void theTopMostOfASelectionAreTheOnesNoneOfWhoseAncestorsAreSelectedInTheSelectionsOrder() {
        StateTreeEditorData data = tree();
        List<StateTreeEditorState> top = StateTreeEditorOps.topMost(
                List.of(find(data, "B"), find(data, "A1"), find(data, "A"), find(data, "Other"), find(data, "B")));
        assertEquals(
                List.of("B", "A", "Other"),
                names(top),
                "A1 is under A; in the order they were selected — Unreal's — and once each");
    }

    @Test
    void deletingTouchesNothingThatPointedAtTheStatesAndValidationDropsOnlyBindingsIntoThem() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        StateTreeEditorTransition toA =
                b.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, a);
        StateTreeEditorNode<Sink> inA = find(data, "A1").addTask(new Sink());
        StateTreeEditorNode<Sink> inB = b.addTask(new Sink());
        data.rootParameters.add("Value", int.class);
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(inA.id, "value"));
        data.addPropertyBinding(PropertyBindingPath.parse(inA.id, "value"), PropertyBindingPath.parse(inB.id, "value"));
        UUID aId = a.id;

        StateTreeEditorOps.deleteStates(data, List.of(find(data, "A2"), a));
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("B"), names(find(data, "Root").children));
        assertEquals(aId, toA.state.id, "the transition to A keeps its id — shown as a state that cannot be found");
        assertEquals("A", toA.state.name);
        assertEquals(1, data.bindings.size(), "the binding into A1's task is gone");
        assertEquals(
                inB.id,
                data.bindings.getFirst().targetPath().structId(),
                "the one from it stays, for the author to see it is broken");
    }

    // ---- moving ----

    @Test
    void movedStatesGoIntoAsTheFirstChildrenInTheOrderTheyWereSelected() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorState a2 = find(data, "A2");
        StateTreeEditorState b = find(data, "B");
        b.addChildState("B0");
        b.expanded = false;
        UUID a1Id = a1.id;
        assertTrue(StateTreeEditorOps.moveStates(data, List.of(a2, a1), b, Drop.INTO));
        assertEquals(
                List.of("A2", "A1", "B0"),
                names(b.children),
                "onto B: before its children, in the selection's order (StateTreeViewModel.cpp:2499-2523)");
        assertSame(b, a1.parent());
        assertSame(b, a2.parent());
        assertEquals(a1Id, a1.id, "ids stay");
        assertTrue(b.expanded, "and B opened to show them");
        assertTrue(find(data, "A").children.isEmpty(), "A left with nothing");
    }

    @Test
    void movedStatesGoRightBeforeOrAfterTheTargetAndBesideATopStateBecomeTopStates() {
        StateTreeEditorData data = tree();
        StateTreeEditorState root = find(data, "Root");
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        StateTreeEditorState c = root.addChildState("C");
        StateTreeEditorState a1 = find(data, "A1");
        assertTrue(StateTreeEditorOps.moveStates(data, List.of(a1), b, Drop.BEFORE));
        assertEquals(List.of("A", "A1", "B", "C"), names(root.children), "before B, which is not the first");
        assertTrue(StateTreeEditorOps.moveStates(data, List.of(c, a1), a, Drop.AFTER));
        assertEquals(List.of("A", "C", "A1", "B"), names(root.children), "after A, in the selection's order");
        assertTrue(StateTreeEditorOps.moveStates(data, List.of(b, c), root, Drop.BEFORE));
        assertEquals(List.of("B", "C", "Root", "Other"), names(data.subTrees), "before a top state: top states");
        assertNull(b.parent());
        assertNull(c.parent());
        assertTrue(StateTreeEditorOps.moveStates(data, List.of(c), find(data, "Other"), Drop.AFTER));
        assertEquals(List.of("B", "Root", "Other", "C"), names(data.subTrees));
    }

    @Test
    void statesAreNotMovedOntoThemselvesOrUnderThemselves() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        assertFalse(StateTreeEditorOps.moveStates(data, List.of(a), find(data, "A1"), Drop.INTO));
        assertFalse(StateTreeEditorOps.moveStates(data, List.of(a), a, Drop.AFTER));
        assertEquals(List.of("A", "B"), names(find(data, "Root").children), "nothing moved");
        assertEquals(List.of("A1", "A2"), names(a.children));
    }

    // ---- a state's type, a transition's trigger, a new transition ----

    @Test
    void aStatesTypeClearsWhatThatTypeDoesNotUse() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        a.addTask(new Sink());
        a.singleTask = new StateTreeEditorNode<>(new Sink());
        a.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM;
        a.type = StateType.SUBTREE;
        StateTreeEditorOps.setType(data, a, StateType.STATE);
        assertEquals(1, a.tasks.size(), "a plain state keeps its tasks");
        assertEquals(SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM, a.selectionBehavior);

        StateTreeEditorOps.setType(data, a, StateType.GROUP);
        assertTrue(a.tasks.isEmpty(), "a group has no tasks");
        assertTrue(a.singleTask != null, "its single task left as Unreal leaves it (StateTreeState.cpp:202-206)");
        assertEquals(SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM, a.selectionBehavior, "and how it selects");

        a.addTask(new Sink());
        a.linkedSubtree = StateTreeStateLink.to(b);
        a.linkedAsset = ANY_TREE;
        StateTreeEditorOps.setType(data, a, StateType.LINKED);
        assertTrue(a.tasks.isEmpty(), "a linked state has no tasks");
        assertEquals(SelectionBehavior.TRY_ENTER_STATE, a.selectionBehavior, "and is entered itself");
        assertEquals(b.id, a.linkedSubtree.id, "it keeps its subtree");
        assertNull(a.linkedAsset, "and no asset");

        a.linkedAsset = ANY_TREE;
        StateTreeEditorOps.setType(data, a, StateType.LINKED_ASSET);
        assertEquals(TransitionType.NONE, a.linkedSubtree.linkType, "a linked asset state no subtree");
        assertTrue(a.linkedAsset != null, "but its asset");

        StateTreeEditorOps.setType(data, a, StateType.STATE);
        assertNull(a.linkedAsset, "a plain state neither");
    }

    /**
     * Unreal's {@code UStateTreeState::PreEditChange} and {@code PostEditChangeChainProperty}: a state made Linked takes
     * its subtree's parameters — layout, ids and values; made something else, a Linked state's go, overrides and all; a
     * type it already has changes nothing; a plain state's own parameters stay through a change that does not link.
     */
    @Test
    void aStatesParametersFollowWhatItLinksAndGoAsItStopsLinking() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        b.type = StateType.SUBTREE;
        b.parameters.add("P", int.class).set("P", 3);
        UUID p = b.parameters.entry("P").id();
        a.linkedSubtree = StateTreeStateLink.to(b);
        StateTreeEditorOps.setType(data, a, StateType.LINKED);
        assertTrue(a.parameters.sameStruct(b.parameters), "the subtree's layout, ids too");
        assertEquals(3, a.parameters.get("P"));
        StateTreeEditorOps.setParametersPropertyOverridden(data, a, p, true);
        a.parameters.set("P", 7);
        StateTreeEditorOps.setType(data, a, StateType.LINKED);
        assertEquals(7, a.parameters.get("P"), "the type it has: nothing changes");

        StateTreeEditorOps.setType(data, a, StateType.STATE);
        assertEquals(0, a.parameters.size(), "a linked state's parameters go with the link");
        assertTrue(a.parameterOverrides.isEmpty(), "its overrides too");
        a.parameters.add("Own", int.class);
        StateTreeEditorOps.setType(data, a, StateType.GROUP);
        assertTrue(a.parameters.has("Own"), "a plain state's own parameters stay");
    }

    @Test
    void aCompletionTriggerHasNoDelay() {
        StateTreeEditorTransition transition = new StateTreeEditorTransition();
        for (int completion : new int[] {
            TransitionTrigger.ON_STATE_COMPLETED,
            TransitionTrigger.ON_STATE_SUCCEEDED,
            TransitionTrigger.ON_STATE_FAILED
        }) {
            transition.delayTransition = true;
            StateTreeEditorOps.setTrigger(transition, completion);
            assertEquals(completion, transition.trigger);
            assertFalse(
                    transition.delayTransition, "trigger " + completion + ": no delay (StateTreeState.cpp:275-279)");
        }
        for (int other : new int[] {TransitionTrigger.ON_TICK, TransitionTrigger.ON_EVENT}) {
            transition.delayTransition = true;
            StateTreeEditorOps.setTrigger(transition, other);
            assertTrue(transition.delayTransition, "trigger " + other + ": its delay kept");
        }
    }

    @Test
    void aNewTransitionGoesWhenTheStateCompletesToTheTopStateItHangsFrom() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState sub = root.addChildState("Sub");
        sub.type = StateType.SUBTREE;
        StateTreeEditorState leaf = sub.addChildState("Leaf");
        StateTreeEditorTransition existing = leaf.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        StateTreeEditorTransition added = StateTreeEditorOps.addTransition(leaf);
        assertSame(added, leaf.transitions.getLast(), "added last");
        assertEquals(TransitionTrigger.ON_STATE_COMPLETED, added.trigger);
        assertEquals(TransitionType.GOTO_STATE, added.state.linkType);
        assertEquals(
                root.id,
                added.state.id,
                "to the top state — Unreal's GetRootState walks past the Subtree state (StateTreeState.cpp:556-564)");
        assertEquals("Root", added.state.name);
        assertNotEquals(existing.id, added.id);
        assertEquals(root.id, StateTreeEditorOps.addTransition(root).state.id, "a top state's goes to itself");
    }

    @Test
    void aLeafLeavesACompletionToItsParentWhenItsAncestorsTogetherHandleIt() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState x = root.addChildState("X");
        StateTreeEditorState leaf = root.addChildState("Leaf");
        root.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, x);
        leaf.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, x);
        assertTrue(
                StateTreeEditorOps.parentHandles(leaf, TransitionTrigger.ON_STATE_SUCCEEDED),
                "Root's completion covers success (SStateTreeViewRow.cpp:1809-1820)");

        StateTreeEditorState mid = x.addChildState("Mid");
        StateTreeEditorState deep = mid.addChildState("Deep");
        StateTreeEditorData split = new StateTreeEditorData();
        StateTreeEditorState top = split.addSubTree("Top");
        StateTreeEditorState middle = top.addChildState("Middle");
        StateTreeEditorState bottom = middle.addChildState("Bottom");
        top.addTransition(TransitionTrigger.ON_STATE_SUCCEEDED, TransitionType.SUCCEEDED);
        StateTreeEditorTransition failed =
                middle.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.FAILED);
        failed.transitionEnabled = false;
        assertTrue(
                StateTreeEditorOps.parentHandles(bottom, TransitionTrigger.ON_STATE_COMPLETED),
                "success on one ancestor and failure on another — switched off, still counted — make completion");
        assertFalse(
                StateTreeEditorOps.parentHandles(middle, TransitionTrigger.ON_STATE_COMPLETED),
                "the top alone handles only success");
        assertTrue(StateTreeEditorOps.parentHandles(middle, TransitionTrigger.ON_STATE_SUCCEEDED));
        assertFalse(
                StateTreeEditorOps.parentHandles(top, TransitionTrigger.ON_STATE_SUCCEEDED),
                "a top state has no ancestors; its own transitions are not its parent's");
        assertTrue(StateTreeEditorOps.parentHandles(deep, TransitionTrigger.ON_STATE_FAILED), "Root's, two levels up");
    }

    // ---- copies ----

    @Test
    void aCopyGetsNewIdsForEverythingInIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorNode<Sink> task = a1.addTask(new Sink());
        StateTreeEditorTransition transition =
                a1.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.NONE, TransitionType.SUCCEEDED, null);
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> condition =
                transition.addCondition(new StateTreeCommonConditions.CompareInt());
        UUID[] before = {
            a.id,
            a1.id,
            a1.eventId(),
            a1.parametersId,
            task.id,
            task.nodeId(),
            transition.id,
            transition.eventId(),
            condition.id
        };
        StateTreeEditorOps.reidentify(List.of(a), List.of());
        UUID[] after = {
            a.id,
            a1.id,
            a1.eventId(),
            a1.parametersId,
            task.id,
            task.nodeId(),
            transition.id,
            transition.eventId(),
            condition.id
        };
        for (int i = 0; i < before.length; i++) {
            assertNotEquals(before[i], after[i], "id " + i + " is new");
        }
    }

    @Test
    void linksAmongTheCopiesFollowThemWhereverTheyAre() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorState a2 = find(data, "A2");
        StateTreeEditorState b = find(data, "B");
        StateTreeEditorTransition inside =
                a1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, a2);
        StateTreeEditorTransition outside =
                a2.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        a2.type = StateType.LINKED;
        a2.linkedSubtree = StateTreeStateLink.to(a1);
        StateTreeEditorNode<Jumper> jumper = a2.addTask(new Jumper());
        jumper.getNode().to = StateTreeStateLink.to(a1);
        StateTreeEditorNode<Hopper> hopper = a1.addTask(new Hopper());
        Hopper.Data hops = hopper.getInstanceData();
        hops.hops.getFirst().to = StateTreeStateLink.to(a2);
        hops.spare[0].to = StateTreeStateLink.to(a2);
        hops.named.get("one").to = StateTreeStateLink.to(a2);
        Hopper.Runtime runtime = (Hopper.Runtime) hopper.executionRuntimeData();
        runtime.last.to = StateTreeStateLink.to(b);
        StateTreeEditorNode<Hopper> toOutside = a2.addTask(new Hopper());
        toOutside.<Hopper.Data>getInstanceData().hops.getFirst().to = StateTreeStateLink.to(b);

        StateTreeEditorOps.reidentify(List.of(a), List.of());
        assertEquals(a2.id, inside.state.id, "a transition inside the copy follows it");
        assertEquals(b.id, outside.state.id, "one to a state outside is left");
        assertEquals(a1.id, a2.linkedSubtree.id, "a linked subtree inside follows it");
        assertEquals(a1.id, jumper.getNode().to.id, "a link a node holds follows it");
        assertEquals(
                a2.id,
                hops.hops.getFirst().to.id,
                "so does one in a list in its data (StateTreeViewModel.cpp:126-158)");
        assertEquals(a2.id, hops.spare[0].to.id, "in an array");
        assertEquals(a2.id, hops.named.get("one").to.id, "in a map");
        assertEquals(b.id, runtime.last.to.id, "one in its run-time data to a state outside: left");
        assertEquals(
                b.id, toOutside.<Hopper.Data>getInstanceData().hops.getFirst().to.id, "and one deep to outside: left");
    }

    @Test
    void aLinkInARunTimeDataFollowsTheCopyToo() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorState a2 = find(data, "A2");
        StateTreeEditorNode<Hopper> hopper = a1.addTask(new Hopper());
        Hopper.Runtime runtime = (Hopper.Runtime) hopper.executionRuntimeData();
        runtime.last.to = StateTreeStateLink.to(a2);
        StateTreeEditorOps.reidentify(List.of(find(data, "A")), List.of());
        assertEquals(a2.id, runtime.last.to.id);
    }

    @Test
    void twoCopiedTopStatesKeepTheirLinksToEachOther() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState b = find(data, "B");
        StateTreeEditorTransition aToB =
                a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        StateTreeEditorTransition bToA1 =
                b.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, find(data, "A1"));
        StateTreeEditorOps.reidentify(List.of(b, a), List.of());
        assertEquals(b.id, aToB.state.id, "the link from one copy to the other follows it");
        assertEquals(find(data, "A1").id, bToA1.state.id);
    }

    @Test
    void aCopyTakesTheBindingsIntoItAndMovesTheirEndsThatAreInIt() {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorState a2 = find(data, "A2");
        StateTreeEditorState b = find(data, "B");
        a1.hasRequiredEventToEnter = true;
        a1.parameters.add("Local", int.class);
        StateTreeEditorTransition onEvent =
                a1.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.NONE, TransitionType.SUCCEEDED, null);
        StateTreeEditorNode<Sink> source = a1.addTask(new Sink());
        StateTreeEditorNode<Sink> target = a2.addTask(new Sink());
        StateTreeEditorNode<Sink> inB = b.addTask(new Sink());
        StateTreeEditorPropertyBinding fromTask = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(source.id, "value"), PropertyBindingPath.parse(target.id, "value"), false);
        StateTreeEditorPropertyBinding fromOutside = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(source.id, "value"),
                false);
        StateTreeEditorPropertyBinding fromEnterEvent = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(a1.eventId(), "tag"), PropertyBindingPath.parse(target.id, "other"), false);
        StateTreeEditorPropertyBinding fromTransitionEvent = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(onEvent.eventId(), "tag"),
                PropertyBindingPath.parse(source.id, "other"),
                false);
        StateTreeEditorPropertyBinding intoParameters = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(a1.parametersId, "Local"),
                false);
        StateTreeEditorPropertyBinding intoNodeStruct = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(source.id, "value"),
                PropertyBindingPath.parse(target.nodeId(), "name"),
                false);
        StateTreeEditorPropertyBinding intoB = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(source.id, "value"), PropertyBindingPath.parse(inB.id, "value"), false);
        for (StateTreeEditorPropertyBinding binding : List.of(
                fromTask, fromOutside, fromEnterEvent, fromTransitionEvent, intoParameters, intoNodeStruct, intoB)) {
            data.addPropertyBinding(binding);
        }

        List<StateTreeEditorPropertyBinding> carried = StateTreeEditorOps.bindingsInto(data, List.of(a));
        assertEquals(
                List.of(fromTask, fromOutside, fromEnterEvent, fromTransitionEvent, intoParameters, intoNodeStruct),
                carried,
                "every binding whose target is under A; not the one into B's task, whose source is");

        UUID oldSource = source.id;
        List<StateTreeEditorPropertyBinding> moved = StateTreeEditorOps.reidentify(List.of(a), data.bindings);
        assertEquals(6, moved.size(), "the binding into B is not handed back — its target is not in the copy");
        assertEquals(
                new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(source.id, "value"),
                        PropertyBindingPath.parse(target.id, "value"),
                        false),
                moved.get(0),
                "both ends in the copy: both moved");
        assertEquals(
                new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(data.rootParametersId, "Value"),
                        PropertyBindingPath.parse(source.id, "value"),
                        false),
                moved.get(1),
                "a source outside: as it was");
        assertEquals(a1.eventId(), moved.get(2).sourcePath().structId(), "the enter event: moved");
        assertEquals(onEvent.eventId(), moved.get(3).sourcePath().structId(), "the transition's event: moved");
        assertEquals(a1.parametersId, moved.get(4).targetPath().structId(), "the state's parameters: moved");
        assertEquals(target.nodeId(), moved.get(5).targetPath().structId(), "the node's own struct: moved");
        assertNotEquals(oldSource, source.id);
    }

    @Test
    void copiedTransitionsGetNewIdsAndTakeTheBindingsIntoTheirConditions() {
        StateTreeEditorData data = tree();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorTransition copied =
                a.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.NONE, TransitionType.SUCCEEDED, null);
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> guard =
                copied.addCondition(new StateTreeCommonConditions.CompareInt());
        StateTreeEditorTransition other = a.addTransition(TransitionTrigger.ON_TICK, TransitionType.FAILED);
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> otherGuard =
                other.addCondition(new StateTreeCommonConditions.CompareInt());
        StateTreeEditorPropertyBinding fromEvent = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(copied.eventId(), "tag"), PropertyBindingPath.parse(guard.id, "left"), false);
        StateTreeEditorPropertyBinding fromParameter = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(guard.id, "right"),
                false);
        StateTreeEditorPropertyBinding intoOther = new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(otherGuard.id, "left"),
                false);
        data.addPropertyBinding(fromEvent);
        data.addPropertyBinding(fromParameter);
        data.addPropertyBinding(intoOther);

        List<StateTreeEditorPropertyBinding> carried =
                StateTreeEditorOps.bindingsIntoTransitions(data, List.of(copied));
        assertEquals(List.of(fromEvent, fromParameter), carried, "into its conditions; not into another transition's");

        UUID[] before = {copied.id, copied.eventId(), guard.id, guard.nodeId()};
        List<StateTreeEditorPropertyBinding> moved =
                StateTreeEditorOps.reidentifyNodes(List.of(), List.of(copied), data.bindings);
        UUID[] after = {copied.id, copied.eventId(), guard.id, guard.nodeId()};
        for (int i = 0; i < before.length; i++) {
            assertNotEquals(before[i], after[i], "id " + i + " is new");
        }
        assertEquals(2, moved.size(), "the binding into the other transition is not handed back");
        assertEquals(
                new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(copied.eventId(), "tag"),
                        PropertyBindingPath.parse(guard.id, "left"),
                        false),
                moved.get(0),
                "the event and the condition moved");
        assertEquals(
                new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.parse(data.rootParametersId, "Value"),
                        PropertyBindingPath.parse(guard.id, "right"),
                        false),
                moved.get(1),
                "a source outside: as it was");
    }

    @Test
    void pastedStatesGoAfterTheAnchorOrUnderIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState x = new StateTreeEditorState("X");
        StateTreeEditorState y = new StateTreeEditorState("Y");
        StateTreeEditorOps.insertAfter(data, a, List.of(x, y));
        assertEquals(List.of("A", "X", "Y", "B"), names(find(data, "Root").children));
        assertSame(a.parent(), x.parent());
        assertSame(a.parent(), y.parent());
        StateTreeEditorState z = new StateTreeEditorState("Z");
        a.expanded = false;
        StateTreeEditorOps.insertAsChildren(a, List.of(z));
        assertEquals(List.of("A1", "A2", "Z"), names(a.children));
        assertSame(a, z.parent());
        assertTrue(a.expanded);
        StateTreeEditorState top = new StateTreeEditorState("Top");
        StateTreeEditorOps.insertAfter(data, find(data, "Root"), List.of(top));
        assertEquals(List.of("Root", "Top", "Other"), names(data.subTrees), "after a top state: a top state");
        assertNull(top.parent());
    }

    // ---- what a binding may read ----

    @Test
    void aTargetReadsTheGlobalStructsThenEachStateDownItsPathBeforeIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorNode<Sink> evaluatorLike = data.addGlobalTask(new Sink());
        StateTreeEditorState a = find(data, "A");
        StateTreeEditorState a1 = find(data, "A1");
        StateTreeEditorNode<Sink> inA = a.addTask(new Sink());
        StateTreeEditorNode<Sink> before = a1.addTask(new Sink());
        StateTreeEditorNode<Sink> target = a1.addTask(new Sink());
        a1.addTask(new Sink());
        find(data, "B").addTask(new Sink());
        List<StateTreeEditorStructs.Struct> accessible = StateTreeEditorStructs.accessible(data, target.id);
        List<Source> kinds =
                accessible.stream().map(StateTreeEditorStructs.Struct::kind).toList();
        assertEquals(
                List.of(
                        Source.GLOBAL_PARAMETER,
                        Source.CONTEXT,
                        Source.GLOBAL_TASK,
                        Source.GLOBAL_TASK,
                        Source.STATE_PARAMETER,
                        Source.STATE_PARAMETER,
                        Source.TASK,
                        Source.TASK,
                        Source.STATE_PARAMETER,
                        Source.TASK,
                        Source.TASK),
                kinds);
        assertEquals(evaluatorLike.id, accessible.get(2).id());
        assertEquals(inA.id, accessible.get(6).id(), "A's task, on the way down");
        assertEquals(
                before.id, accessible.get(9).id(), "the task before the target in its own state, and nothing after");
        assertTrue(accessible.stream().noneMatch(s -> s.id().equals(target.id)));
    }
}
