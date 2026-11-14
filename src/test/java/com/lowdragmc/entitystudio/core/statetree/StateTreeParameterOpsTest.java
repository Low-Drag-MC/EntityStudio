package com.lowdragmc.entitystudio.core.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps.NameRefusal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The editor's parameter edits ({@link StateTreeEditorOps}, the parameters section, and {@link StateTreePropertyBag}) —
 * Unreal's property bag details ({@code ue-editor.md} §2.4–§2.5): a new property's name and type, what a name may be and how it
 * is cleaned, a rename that keeps the property's id and takes the bindings with it, a new type that keeps what value it can,
 * moving, and the ids a copy keeps; a Linked or Linked Asset state's parameters following what it links, as the tree is
 * edited; and the theme's colours.
 */
class StateTreeParameterOpsTest {

    private static List<String> names(StateTreePropertyBag bag) {
        return bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList();
    }

    // ---- adding ----

    @Test
    void aNewPropertyIsABoolCalledNewPropertyThenNumbered() {
        StateTreePropertyBag bag = new StateTreePropertyBag();
        assertEquals("NewProperty", StateTreeEditorOps.addParameter(bag));
        assertEquals("NewProperty_1", StateTreeEditorOps.addParameter(bag));
        assertEquals("NewProperty_2", StateTreeEditorOps.addParameter(bag));
        assertEquals(List.of("NewProperty", "NewProperty_1", "NewProperty_2"), names(bag));
        assertEquals(StateTreePropertyType.of(boolean.class), bag.typeOf("NewProperty"));
        assertEquals(false, bag.get("NewProperty"));
        assertNotEquals(
                bag.entry("NewProperty").id(), bag.entry("NewProperty_1").id(), "each its own id");
    }

    @Test
    void aNewPropertysNameIsComparedAsUnrealsNamesAreWithoutCase() {
        StateTreePropertyBag bag = new StateTreePropertyBag();
        bag.add("newproperty", int.class);
        assertEquals("NewProperty_1", StateTreeEditorOps.addParameter(bag));
    }

    @Test
    void anAddGivesUpAfterNewProperty98AsUnrealsDoes() {
        StateTreePropertyBag bag = new StateTreePropertyBag();
        bag.add("NewProperty", int.class);
        for (int i = 1; i <= 98; i++) {
            bag.add("NewProperty_" + i, int.class);
        }
        assertNull(
                StateTreeEditorOps.addParameter(bag), "_99 is never tried: Unreal stops when its number reaches 100");
        assertEquals(99, bag.size());
        bag.remove("NewProperty_98");
        assertEquals("NewProperty_98", StateTreeEditorOps.addParameter(bag));
    }

    // ---- names ----

    @Test
    void aNameIsRefusedEmptyWithInvalidCharactersOrTakenCaseNotMinded() {
        StateTreePropertyBag bag = new StateTreePropertyBag()
                .add("Speed", float.class)
                .add("Other", int.class)
                .add("my_value", int.class);
        assertEquals(NameRefusal.EMPTY, StateTreeEditorOps.checkParameterName(bag, "Speed", ""));
        for (String bad : List.of("a.b", "a/b", "it's", "a:b", "x(1)", "a=b", "100%", "tab\there")) {
            assertEquals(NameRefusal.INVALID_CHARACTERS, StateTreeEditorOps.checkParameterName(bag, "Speed", bad), bad);
        }
        assertEquals(NameRefusal.NOT_UNIQUE, StateTreeEditorOps.checkParameterName(bag, "Speed", "Other"));
        assertEquals(NameRefusal.NOT_UNIQUE, StateTreeEditorOps.checkParameterName(bag, "Speed", "other"));
        assertEquals(
                NameRefusal.NOT_UNIQUE,
                StateTreeEditorOps.checkParameterName(bag, "Speed", "my value"),
                "checked as it will be named: my_value");
        assertNull(StateTreeEditorOps.checkParameterName(bag, "Speed", "Speed"), "its own name");
        assertNull(StateTreeEditorOps.checkParameterName(bag, "Speed", "SPEED"));
        assertNull(StateTreeEditorOps.checkParameterName(bag, "Speed", "Top Speed"), "a space is allowed while typing");
    }

    @Test
    void aNameLosesWhatIsOnlyAllowedForTyping() {
        assertEquals("Top_Speed", StateTreeEditorOps.sanitizeParameterName("Top Speed"));
        assertEquals("a_b_c_d_e", StateTreeEditorOps.sanitizeParameterName("a,b|c+d*e"));
        assertEquals("Property", StateTreeEditorOps.sanitizeParameterName(""));
        assertEquals("Fine_42", StateTreeEditorOps.sanitizeParameterName("Fine_42"));
    }

    // ---- rename ----

    /** The tree's parameter Speed; Root → A with state parameters Target and Speed — two bags with a Speed each. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.rootParameters.add("Speed", float.class);
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        a.parameters.add("Target", float.class).add("Speed", float.class);
        return data;
    }

    /** A path a rename moves keeps the parameter's id — what it follows the parameter by through a rename made elsewhere. */
    @Test
    void aRenameKeepsTheIdItsPathsFollowTheParameterBy() {
        StateTreeEditorData data = tree();
        UUID node = UUID.randomUUID();
        UUID id = data.rootParameters.entry("Speed").id();
        // as validation leaves a path: its first step knows its parameter's id
        data.bindings.add(new StateTreeEditorPropertyBinding(
                new PropertyBindingPath(
                        data.rootParametersId,
                        List.of(new PropertyBindingPath.Segment("Speed", -1).withNameAndId("Speed", id))),
                PropertyBindingPath.parse(node, "value"),
                false));
        assertTrue(
                StateTreeEditorOps.renameParameter(data, data.rootParametersId, data.rootParameters, "Speed", "Pace"));
        PropertyBindingPath.Segment head =
                data.bindings.getFirst().sourcePath().segments().getFirst();
        assertEquals("Pace", head.name());
        assertEquals(id, head.id(), "its id kept");
    }

    @Test
    void aRenameKeepsThePropertyAndTakesTheBindingsWithIt() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        UUID node = UUID.randomUUID();
        data.addPropertyBinding(data.rootParametersId, "Speed", node, "value");
        data.addPropertyBinding(data.rootParametersId, "Speed", a.parametersId, "Target");
        data.addPropertyBinding(a.parametersId, "Speed", node, "other");
        data.addPropertyBinding(node, "list[2].Speed", a.parametersId, "Speed");
        data.rootParameters.add("Other", float.class);
        data.addPropertyBinding(data.rootParametersId, "Other", node, "third");
        // a member of Other that is also called Speed: only a path's first step is the parameter
        data.addPropertyBinding(data.rootParametersId, "Other.Speed", node, "fourth");
        data.rootParameters.set("Speed", 4.5f);
        UUID id = data.rootParameters.entry("Speed").id();

        assertTrue(StateTreeEditorOps.renameParameter(
                data, data.rootParametersId, data.rootParameters, "Speed", "Top Speed"));
        assertEquals(List.of("Top_Speed", "Other"), names(data.rootParameters));
        assertEquals(
                "Other", data.bindings.get(4).sourcePath().toString(), "the same bag's other parameter is left alone");
        assertEquals(
                "Other.Speed", data.bindings.get(5).sourcePath().toString(), "and a member that shares the old name");
        assertEquals(id, data.rootParameters.entry("Top_Speed").id(), "its id stays");
        assertEquals(4.5f, data.rootParameters.get("Top_Speed"), "its value too");
        assertEquals("Top_Speed", data.bindings.get(0).sourcePath().toString(), "a binding from it follows it");
        assertEquals("Top_Speed", data.bindings.get(1).sourcePath().toString());
        assertEquals("Target", data.bindings.get(1).targetPath().toString());
        assertEquals("Speed", data.bindings.get(2).sourcePath().toString(), "another bag's Speed is left alone");
        assertEquals("list[2].Speed", data.bindings.get(3).sourcePath().toString(), "a Speed deeper in a path too");

        assertTrue(StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Target", "Goal"));
        assertEquals("Goal", data.bindings.get(1).targetPath().toString(), "a binding into it follows it");
        assertEquals("Speed", data.bindings.get(2).sourcePath().toString(), "its bag's Speed is not it");
        assertEquals("Speed", data.bindings.get(3).targetPath().toString());
        assertEquals(List.of("Goal", "Speed"), names(a.parameters), "in its place");
    }

    @Test
    void aRefusedOrSameNameChangesNothing() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        assertFalse(StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Target", "speed"));
        assertFalse(StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Target", ""));
        assertFalse(StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Target", "a.b"));
        assertFalse(
                StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Target", "TARGET"),
                "a change of case alone: the same name, as Unreal's");
        assertFalse(StateTreeEditorOps.renameParameter(data, a.parametersId, a.parameters, "Gone", "Here"));
        assertEquals(List.of("Target", "Speed"), names(a.parameters));
    }

    // ---- a new type ----

    private static Object retyped(Class<?> from, Object value, Class<?> to) {
        StateTreePropertyBag bag = new StateTreePropertyBag().add("P", from);
        bag.set("P", value);
        assertTrue(StateTreeEditorOps.retypeParameter(bag, "P", StateTreePropertyType.of(to)));
        assertEquals(StateTreePropertyType.of(to), bag.typeOf("P"));
        return bag.get("P");
    }

    @Test
    void aNewTypeKeepsANumberAsANumber() {
        assertEquals(3.0f, retyped(int.class, 3, float.class));
        assertEquals(2, retyped(float.class, 2.7f, int.class), "a whole number cut toward zero");
        assertEquals(-2, retyped(double.class, -2.7, int.class));
        assertEquals(1, retyped(boolean.class, true, int.class), "a bool counts as a number");
        assertEquals(true, retyped(int.class, 5, boolean.class));
        assertEquals(false, retyped(int.class, 0, boolean.class));
        assertEquals(1.5, retyped(float.class, 1.5f, double.class));
        assertEquals(7L, retyped(int.class, 7, long.class));
    }

    @Test
    void aNewTypeKeepsAnObjectOfItsClassAndOtherwiseStartsFromItsDefault() {
        assertEquals(0, retyped(String.class, "12", int.class), "text is not a number");
        assertEquals("", retyped(int.class, 12, String.class));
        Object kept = retyped(String.class, "kept", CharSequence.class);
        assertEquals("kept", kept, "an object of the new class stays");
        assertEquals(false, retyped(String.class, "x", boolean.class));
        StateTreePropertyBag bag = new StateTreePropertyBag().add("L", StateTreePropertyType.listOf(Integer.class));
        assertTrue(StateTreeEditorOps.retypeParameter(bag, "L", StateTreePropertyType.of(int.class)));
        assertEquals(0, bag.get("L"), "a list to a number: the default");
    }

    @Test
    void aNewTypeKeepsTheIdAndThePlace() {
        StateTreePropertyBag bag = new StateTreePropertyBag()
                .add("A", int.class)
                .add("B", int.class)
                .add("C", int.class);
        UUID id = bag.entry("B").id();
        assertTrue(StateTreeEditorOps.retypeParameter(bag, "B", StateTreePropertyType.of(float.class)));
        assertEquals(List.of("A", "B", "C"), names(bag));
        assertEquals(id, bag.entry("B").id());
        assertFalse(StateTreeEditorOps.retypeParameter(bag, "Gone", StateTreePropertyType.of(float.class)));
    }

    // ---- the bag ----

    @Test
    void aPropertyMovesAPlaceAtATimeWithinTheBag() {
        StateTreePropertyBag bag = new StateTreePropertyBag()
                .add("A", int.class)
                .add("B", int.class)
                .add("C", int.class);
        assertTrue(bag.move("C", -1));
        assertEquals(List.of("A", "C", "B"), names(bag));
        assertTrue(bag.move("A", 1));
        assertEquals(List.of("C", "A", "B"), names(bag));
        assertFalse(bag.move("C", -1), "the first does not move up");
        assertFalse(bag.move("B", 1), "the last does not move down");
        assertFalse(bag.move("Gone", 1));
        assertEquals(List.of("C", "A", "B"), names(bag));
    }

    @Test
    void aBagsIdsStayThroughACopyAReplacementAndARename() {
        StateTreePropertyBag bag = new StateTreePropertyBag().add("A", int.class);
        UUID id = bag.entry("A").id();
        StateTreePropertyBag copy = bag.copy();
        assertEquals(id, copy.entry("A").id());
        assertNotSame(bag.entry("A"), copy.entry("A"));
        bag.add("A", float.class);
        assertEquals(id, bag.entry("A").id(), "added again under its name: the same property");
        assertTrue(bag.rename("A", "B"));
        assertSame(bag.entry("B"), bag.entry(id), "found by its id under its new name");
        bag.add("C", int.class);
        assertFalse(bag.rename("C", "B"), "a name taken");
        assertFalse(bag.rename("Gone", "D"));
        bag.clear();
        assertEquals(0, bag.size());
    }

    @Test
    void aNameFromAFileIsValidOnlyWithoutTheCharactersANameMayNotHave() {
        assertTrue(StateTreeEditorOps.isParameterNameValid("Top Speed"), "a space is cleaned, not invalid");
        assertTrue(StateTreeEditorOps.isParameterNameValid("a,b|c+d*e"));
        assertFalse(StateTreeEditorOps.isParameterNameValid(""));
        assertFalse(StateTreeEditorOps.isParameterNameValid("a.b"));
        assertFalse(StateTreeEditorOps.isParameterNameValid("$x"));
    }

    // ---- a Linked or Linked Asset state's parameters (Unreal's UStateTreeState::UpdateParametersFromLinkedSubtree,
    // GetDefaultParameters, SetLinkedState) ----

    /** Root → Linked (a task on it, then linked) · Subtree with P = 10 and Q = 1. */
    private static StateTreeEditorData linkedTree() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateTreeTypes.StateType.SUBTREE);
        subtree.parameters.add("P", int.class).set("P", 10);
        subtree.parameters.add("Q", int.class).set("Q", 1);
        StateTreeEditorState linked = root.addChildState("Linked");
        linked.addTask(new StateTreeTestFixtures.Stand("Task"));
        linked.type = StateTreeTypes.StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data, linked, StateTreeStateLink.to(subtree));
        return data;
    }

    private static StateTreeEditorState linked(StateTreeEditorData data) {
        return data.subTrees.getFirst().children.getFirst();
    }

    private static StateTreePropertyBag subtreeParameters(StateTreeEditorData data) {
        return data.subTrees.get(1).parameters;
    }

    private static UUID idOf(StateTreeEditorData data, String name) {
        return subtreeParameters(data).entry(name).id();
    }

    @Test
    void aStateLinkedToASubtreeHasItsParametersNoTasksAndEntersItself() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        assertTrue(linked.tasks.isEmpty());
        assertEquals(StateTreeTypes.SelectionBehavior.TRY_ENTER_STATE, linked.selectionBehavior);
        assertTrue(linked.parameters.sameStruct(subtreeParameters(data)), "the subtree's properties, their ids too");
        assertEquals(10, linked.parameters.get("P"));
        assertEquals(1, linked.parameters.get("Q"));
    }

    @Test
    void anOverriddenParameterKeepsItsValueAsTheSubtreesChangeAndTheOthersFollow() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        assertEquals(List.of(idOf(data, "P")), linked.parameterOverrides, "once");
        linked.parameters.set("P", 30);
        subtreeParameters(data).set("P", 11);
        subtreeParameters(data).set("Q", 2);
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertEquals(30, linked.parameters.get("P"), "its own");
        assertEquals(2, linked.parameters.get("Q"), "the subtree's");
    }

    @Test
    void aParameterGivenBackTakesTheSubtreesValueAndLosesTheBindingIntoIt() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        data.rootParameters.add("R", int.class);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        linked.parameters.set("P", 30);
        data.addPropertyBinding(data.rootParametersId, "R", linked.parametersId, "P");
        data.addPropertyBinding(data.rootParametersId, "R", linked.parametersId, "Q");
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), false);
        assertTrue(linked.parameterOverrides.isEmpty());
        assertEquals(10, linked.parameters.get("P"), "the subtree's again");
        assertEquals(
                List.of(PropertyBindingPath.parse(linked.parametersId, "Q")),
                data.bindings.stream()
                        .map(StateTreeEditorPropertyBinding::targetPath)
                        .toList(),
                "the binding into P went, the one into Q stayed");
    }

    @Test
    void anOverrideOfAPropertyTheSubtreeNoLongerHasGoes() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "Q"), true);
        subtreeParameters(data).remove("Q");
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertEquals(List.of("P"), names(linked.parameters));
        assertTrue(linked.parameterOverrides.isEmpty());
    }

    @Test
    void anOverriddenValueTakesTheSubtreesNewTypeAsUnrealConvertsIt() {
        assertEquals(30.0, retyped(30, int.class, double.class), "a number to a float, through a double");
        assertEquals(2, retyped(2.7, double.class, int.class), "a float to a whole number, cut towards zero");
        assertEquals(-2L, retyped(-2.7f, float.class, long.class));
        assertEquals(true, retyped(2, int.class, boolean.class), "a bool is a number: anything but 0 is true");
        assertEquals(false, retyped(0.4, double.class, boolean.class), "through a whole number: 0.4 is 0");
        assertEquals(1, retyped(true, boolean.class, int.class));
        assertEquals(0, retyped("30", String.class, int.class), "not a number: the subtree's value");
    }

    /** A Linked state's overridden {@code value} of type {@code from} after its subtree's property becomes a {@code to}. */
    private static Object retyped(Object value, Class<?> from, Class<?> to) {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        subtreeParameters(data).add("P", from);
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        linked.parameters.set("P", value);
        subtreeParameters(data).add("P", to);
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertEquals(StateTreePropertyType.of(to), linked.parameters.typeOf("P"));
        return linked.parameters.get("P");
    }

    @Test
    void aLinkedStateLinkedToNothingHasNoParameters() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        linked.linkedSubtree = new StateTreeStateLink();
        StateTreeEditorOps.updateParametersFromLinkedSubtree(data, linked);
        assertEquals(0, linked.parameters.size());
        assertTrue(linked.parameterOverrides.isEmpty());
    }

    // ---- linked states as the tree is edited (doc 52 §4.19.6) ----

    /**
     * Unreal's {@code UpdateLinkedStateParameters} (in {@code UStateTreeEditingSubsystem::ValidateStateTree}): validating
     * the tree makes a Linked state's parameters what its subtree has now — one added, one renamed (its override and value
     * kept, by id).
     */
    @Test
    void validatingMakesALinkedStatesParametersItsSubtreesAgain() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        linked.parameters.set("P", 30);
        subtreeParameters(data).add("R", int.class).set("R", 5);
        subtreeParameters(data).rename("P", "Renamed");
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("Renamed", "Q", "R"), names(linked.parameters));
        assertTrue(linked.parameters.sameStruct(subtreeParameters(data)));
        assertEquals(30, linked.parameters.get("Renamed"), "its own value, by the property's id");
        assertEquals(5, linked.parameters.get("R"));
    }

    /**
     * Unreal makes a Linked state follow its subtree's parameters as they change
     * ({@code UStateTreeEditorMode::OnStateParametersChanged}), before the edit's validation drops the bindings that no
     * longer resolve: a binding into a parameter the subtree took away goes with that same validation.
     */
    @Test
    void aBindingIntoAParameterTheSubtreeTookAwayGoesWithTheSameValidation() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        data.rootParameters.add("Source", int.class);
        data.addPropertyBinding(data.rootParametersId, "Source", linked.parametersId, "Q");
        subtreeParameters(data).remove("Q");
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("P"), names(linked.parameters));
        assertTrue(data.bindings.isEmpty());
    }

    /**
     * The same for a Linked Asset state whose asset compiled without a parameter it is bound into: one validation — the
     * editor's, or the game's before it compiles the tree — and the tree compiles; Unreal's re-syncs as the asset compiles
     * ({@code UStateTreeState::OnTreeCompiled}), before the tree's next validation.
     */
    @Test
    void aTreeWhoseLinkedAssetLostABoundParameterCompilesAfterOneValidation() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData asset = StateTreeTestSupport.newEditorData();
        asset.rootParameters.add("P", int.class);
        asset.rootParameters.add("Q", int.class);
        asset.addSubTree("AssetRoot");
        assets.compile("asset", asset);
        StateTreeEditorData data = assets.adopt("tree", StateTreeTestSupport.newEditorData());
        data.rootParameters.add("Source", int.class);
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        data.addPropertyBinding(data.rootParametersId, "Source", state.parametersId, "Q");
        StateTreeTestSupport.compile(data);

        asset.rootParameters.remove("Q");
        assets.compile("asset", asset);
        StateTreeEditorValidation.validate(data);
        assertTrue(data.bindings.isEmpty(), "the binding into Q gone with the validation that took Q away");
        StateTreeTestSupport.compile(data);
    }

    /**
     * A Linked Asset state's parameters are its asset's root parameters as it compiles now ({@code GetDefaultParameters}):
     * picked, and again as the tree is validated once the asset has others.
     */
    @Test
    void aLinkedAssetStatesParametersAreItsAssetsAndFollowItsNextCompile() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData asset = StateTreeTestSupport.newEditorData();
        asset.rootParameters.add("P", int.class).set("P", 4);
        asset.addSubTree("AssetRoot");
        assets.compile("asset", asset);

        StateTreeEditorData data = assets.adopt("tree", StateTreeTestSupport.newEditorData());
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        assertTrue(state.parameters.sameStruct(asset.rootParameters), "the asset's root parameters, ids too");
        assertEquals(4, state.parameters.get("P"));

        asset.rootParameters.add("Q", int.class).set("Q", 6);
        assets.compile("asset", asset);
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("P", "Q"), names(state.parameters));
        assertEquals(6, state.parameters.get("Q"));
    }

    /**
     * Unreal's reset arrow on a linked state's parameter ({@code FPropertyBagInstanceDataDetails::IsDefaultValue} /
     * {@code ResetToDefault}): only a parameter set here has one, back to the value it
     * follows — not the type's — and an element of a list has none; a state's own parameter keeps its type's default.
     */
    @Test
    void aLinkedParametersDefaultIsTheValueItFollows() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        PropertyBindingPath p = PropertyBindingPath.parse(linked.parametersId, "P");
        assertEquals(StateTreePropertyAccess.MISSING, StateTreeEditorBindings.defaultAt(data, p), "not set here: none");
        linked.parameters.set("P", 30);
        assertFalse(StateTreeEditorBindings.differsFromDefault(data, p), "however it reads, until it is set here");
        assertFalse(StateTreeEditorBindings.resetToDefault(data, p));
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "P"), true);
        assertEquals(10, StateTreeEditorBindings.defaultAt(data, p), "set here: the subtree's 10, not an int's 0");
        assertTrue(StateTreeEditorBindings.differsFromDefault(data, p));
        assertTrue(StateTreeEditorBindings.resetToDefault(data, p));
        assertEquals(10, linked.parameters.get("P"));
        assertTrue(linked.parameterOverrides.contains(idOf(data, "P")), "reset, still set here — as Unreal's");

        subtreeParameters(data)
                .add("L", StateTreePropertyType.listOf(Integer.class))
                .set("L", List.of(1, 2));
        StateTreeEditorValidation.validate(data);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, idOf(data, "L"), true);
        linked.parameters.set("L", new ArrayList<>(List.of(5, 2)));
        PropertyBindingPath element = PropertyBindingPath.parse(linked.parametersId, "L[0]");
        assertEquals(
                StateTreePropertyAccess.MISSING,
                StateTreeEditorBindings.defaultAt(data, element),
                "an element: none of its own");
        assertFalse(StateTreeEditorBindings.resetToDefault(data, element));
        assertTrue(StateTreeEditorBindings.resetToDefault(data, PropertyBindingPath.parse(linked.parametersId, "L")));
        assertEquals(List.of(1, 2), linked.parameters.get("L"), "the list as a whole back to the subtree's");

        StateTreeEditorState root = data.subTrees.getFirst();
        root.parameters.add("Own", int.class).set("Own", 8);
        assertEquals(
                0,
                StateTreeEditorBindings.defaultAt(data, PropertyBindingPath.parse(root.parametersId, "Own")),
                "a state's own parameter: its type's");
    }

    /**
     * What turns a Linked Asset state's linked override off — the compiler's {@code bCanOverrideLinkedAssetAtRuntime} and the
     * Details warning ({@code HandleDisableLinkedAssetOverrideVisibility}): a tag, and a binding into one of its structs to
     * or from its parameters; not without a tag, not on a Linked state.
     */
    @Test
    void aTaggedLinkedAssetStatesOverrideIsOffOnceABindingTouchesItsParameters() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.rootParameters.add("Source", int.class);
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        state.type = StateTreeTypes.StateType.LINKED_ASSET;
        state.parameters.add("P", int.class);
        StateTreeEditorNode<StateTreeTestFixtures.CondPrintValue> condition =
                state.addEnterCondition(new StateTreeTestFixtures.CondPrintValue("Condition"));
        assertFalse(StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "no tag, no binding");

        data.addPropertyBinding(data.rootParametersId, "Source", state.parametersId, "P");
        assertFalse(StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "no tag: no override finds it");
        state.tag = StateTreeTestSupport.TAG1;
        assertTrue(StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "bound to");

        data.bindings.clear();
        assertFalse(StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "nothing bound");
        data.addPropertyBinding(state.parametersId, "P", condition.id, "value");
        assertTrue(StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "bound from, into its condition");

        state.type = StateTreeTypes.StateType.LINKED;
        assertFalse(
                StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state), "a Linked state has none to turn off");

        state.type = StateTreeTypes.StateType.LINKED_ASSET;
        data.bindings.clear();
        StateTreeEditorNode<StateTreeTestFixtures.PrintValue> childTask =
                state.addChildState("Child").addTask(new StateTreeTestFixtures.PrintValue("ChildTask"));
        data.addPropertyBinding(state.parametersId, "P", childTask.id, "value");
        assertFalse(
                StateTreeEditorStructs.linkedAssetOverrideDisabled(data, state),
                "a binding into a state below it is not one of its own (StateTreeEditorData.cpp:1613-1637)");
    }

    /**
     * Not Unreal's: a Linked Asset state whose asset is named but not found now — not on this side, not compiling, being
     * compiled further up — keeps its parameters and overrides through validation, where Unreal's pointer is null only once
     * the asset is gone; a Linked state whose subtree is gone has none, as Unreal's
     * ({@code UpdateParametersFromLinkedSubtree}), its link keeping the id and name it had.
     */
    @Test
    void aLinkedAssetNotFoundNowKeepsItsParametersAndALinkedStateWhoseSubtreeIsGoneHasNone() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData asset = StateTreeTestSupport.newEditorData();
        asset.rootParameters.add("P", int.class);
        asset.addSubTree("AssetRoot");
        assets.compile("asset", asset);
        StateTreeEditorData data = assets.adopt("tree", StateTreeTestSupport.newEditorData());
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        StateTreeEditorOps.setParametersPropertyOverridden(
                data, state, asset.rootParameters.entry("P").id(), true);
        state.parameters.set("P", 7);
        assets.remove("asset");
        StateTreeEditorValidation.validate(data);
        assertEquals(7, state.parameters.get("P"), "kept");
        assertEquals(1, state.parameterOverrides.size());
        data.assets = StateTreeAssets.NONE;
        StateTreeEditorValidation.validate(data);
        assertEquals(7, state.parameters.get("P"), "nothing to find assets in: kept too");

        StateTreeEditorData linkedData = linkedTree();
        StateTreeEditorState linked = linked(linkedData);
        StateTreeEditorOps.setParametersPropertyOverridden(linkedData, linked, idOf(linkedData, "P"), true);
        UUID subtreeId = linkedData.subTrees.get(1).id;
        linkedData.subTrees.remove(1);
        StateTreeEditorValidation.validate(linkedData);
        assertEquals(0, linked.parameters.size(), "its subtree gone: no parameters");
        assertTrue(linked.parameterOverrides.isEmpty());
        assertEquals(subtreeId, linked.linkedSubtree.id, "the link keeps its id");
        assertEquals("Subtree", linked.linkedSubtree.name, "and its name");
    }

    /**
     * The same through the edits: while its asset is not found, a Linked Asset state's override switched off
     * keeps its value and leaves the others — only the binding into exactly it goes — and the same asset picked again
     * changes nothing; another asset not found is Unreal's null pointer: none. Another one found gives its parameters, an
     * override of a property with the same id kept (Unreal's {@code MigrateToNewBagInstanceWithOverrides} — a copied asset's).
     */
    @Test
    void aLinkedAssetNotFoundNowKeepsItsParametersThroughItsEdits() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData asset = StateTreeTestSupport.newEditorData();
        asset.rootParameters.add("P", int.class);
        asset.rootParameters.add("Q", int.class);
        asset.addSubTree("AssetRoot");
        assets.compile("asset", asset);
        StateTreeEditorData data = assets.adopt("tree", StateTreeTestSupport.newEditorData());
        data.rootParameters.add("Source", int.class);
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        UUID p = asset.rootParameters.entry("P").id();
        UUID q = asset.rootParameters.entry("Q").id();
        StateTreeEditorOps.setParametersPropertyOverridden(data, state, p, true);
        StateTreeEditorOps.setParametersPropertyOverridden(data, state, q, true);
        state.parameters.set("P", 7);
        state.parameters.set("Q", 8);
        data.addPropertyBinding(data.rootParametersId, "Source", state.parametersId, "P");
        data.addPropertyBinding(data.rootParametersId, "Source", state.parametersId, "Q");
        assets.remove("asset");

        StateTreeEditorOps.setParametersPropertyOverridden(data, state, p, false);
        assertEquals(List.of("P", "Q"), names(state.parameters), "nothing to follow: kept");
        assertEquals(7, state.parameters.get("P"), "its value kept");
        assertEquals(List.of(q), state.parameterOverrides);
        assertEquals(8, state.parameters.get("Q"));
        assertEquals(1, data.bindings.size());
        assertEquals("Q", data.bindings.getFirst().targetPath().toString(), "the binding into P gone, Q's kept");
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("P", "Q"), names(state.parameters));
        assertEquals(1, data.bindings.size(), "and validation keeps Q's");

        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        assertEquals(List.of("P", "Q"), names(state.parameters), "the same asset picked again: nothing changes");
        assertEquals(List.of(q), state.parameterOverrides);

        StateTreeEditorData copy = StateTreeTestSupport.newEditorData();
        copy.rootParameters.add(q, "Q", StateTreePropertyType.of(int.class));
        copy.rootParameters.add("R", int.class);
        copy.addSubTree("CopyRoot");
        assets.compile("copy", copy);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "copy");
        assertEquals(List.of("Q", "R"), names(state.parameters));
        assertEquals(List.of(q), state.parameterOverrides, "Q's override kept by its id");
        assertEquals(8, state.parameters.get("Q"));

        StateTreeEditorOps.setLinkedStateAsset(data, state, "gone");
        assertEquals(0, state.parameters.size(), "another asset not found: none");
        assertTrue(state.parameterOverrides.isEmpty());
    }

    /**
     * Unreal's {@code UStateTreeState::PreEditChange} and {@code PostEditChangeChainProperty}: a Linked Asset state made a
     * plain one loses the asset's parameters and its overrides; a state with parameters of its own made Linked or Linked
     * Asset with nothing to link has none.
     */
    @Test
    void aStateLeavingOrEnteringALinkedTypeTakesWhatItLinksOrNothing() {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData asset = StateTreeTestSupport.newEditorData();
        asset.rootParameters.add("P", int.class);
        asset.addSubTree("AssetRoot");
        assets.compile("asset", asset);
        StateTreeEditorData data = assets.adopt("tree", StateTreeTestSupport.newEditorData());
        StateTreeEditorState state = data.addSubTree("Root").addChildState("Linked");
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.LINKED_ASSET);
        StateTreeEditorOps.setLinkedStateAsset(data, state, "asset");
        StateTreeEditorOps.setParametersPropertyOverridden(
                data, state, asset.rootParameters.entry("P").id(), true);
        StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.STATE);
        assertEquals(0, state.parameters.size(), "the asset's parameters gone with it");
        assertTrue(state.parameterOverrides.isEmpty());

        for (StateTreeTypes.StateType linkedType :
                List.of(StateTreeTypes.StateType.LINKED, StateTreeTypes.StateType.LINKED_ASSET)) {
            state.parameters.add("Own", int.class);
            StateTreeEditorOps.setType(data, state, linkedType);
            assertEquals(0, state.parameters.size(), linkedType + " with nothing to link: none");
            StateTreeEditorOps.setType(data, state, StateTreeTypes.StateType.STATE);
        }
    }

    /** Unreal's {@code MigrateToNewBagInstanceWithOverrides}: a Linked state's parameters in the order its subtree has them. */
    @Test
    void validatingPutsALinkedStatesParametersInItsSubtreesOrder() {
        StateTreeEditorData data = linkedTree();
        StateTreeEditorState linked = linked(data);
        subtreeParameters(data).move("Q", -1);
        StateTreeEditorValidation.validate(data);
        assertEquals(List.of("Q", "P"), names(linked.parameters));
    }

    // ---- theme colours ----

    @Test
    void aNewColourIsAGreyWithoutANameAndItsOwnId() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorColor added = StateTreeEditorOps.addColor(data);
        assertEquals(
                List.of(StateTreeEditorColor.DEFAULT_ID, added.id),
                data.colors.stream().map(c -> c.id).toList());
        assertEquals("", added.name);
        assertEquals(0xAAAAAA, added.rgb, "Unreal's FLinearColor(0.4, 0.4, 0.4) as sRGB");
        assertNotEquals(added.id, StateTreeEditorOps.addColor(data).id);
    }

    @Test
    void noColoursLeftGetsTheDefaultBackAndAStateInAColourGoneIsDrawnInTheDefault() {
        StateTreeEditorData data = tree();
        StateTreeEditorColor red = StateTreeEditorOps.addColor(data);
        StateTreeEditorColor blue = StateTreeEditorOps.addColor(data);
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        StateTreeEditorState root = data.subTrees.getFirst();
        a.colorRef = red.id;
        root.colorRef = blue.id;
        data.colors.remove(red);
        StateTreeEditorValidation.fixColors(data);
        assertEquals(StateTreeEditorColor.DEFAULT_ID, a.colorRef, "its colour is gone");
        assertEquals(blue.id, root.colorRef, "its colour is still there");
        data.colors.clear();
        StateTreeEditorValidation.fixColors(data);
        assertEquals(List.of(StateTreeEditorColor.defaultColor()), data.colors);
        assertEquals(StateTreeEditorColor.DEFAULT_ID, root.colorRef);
    }
}
