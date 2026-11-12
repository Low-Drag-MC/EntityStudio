package com.lowdragmc.entitystudio.runtime.statetree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorBindings;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>Property functions as the editor makes them</b> (doc 52 §4.18.5) — Unreal's binding extension for functions
 * ({@code StateTreeBindingExtension.cpp}): what the menu offers, a pick, the bound row's button and its inputs, Copy and
 * Paste Binding, and a file read back — with the built-in functions, as the game has them.
 */
class StateTreeFunctionEditorTest {

    private static UnaryOperator<String> translate;

    @BeforeAll
    static void setUp() throws IOException {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        try (InputStream in =
                StateTreeFunctionEditorTest.class.getResourceAsStream("/assets/entitystudio/lang/en_us.json")) {
            assertNotNull(in);
            JsonObject english = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            translate = key -> english.has(key) ? english.get(key).getAsString() : key;
        }
    }

    private static String say(StateTreeText text) {
        return text.toPlainString(translate);
    }

    /** A tree whose Root runs two Delays; the component schema. */
    private record Tree(
            StateTreeEditorData data,
            StateTreeEditorNode<StateTreeDelayTask> first,
            StateTreeEditorNode<StateTreeDelayTask> second) {}

    private static Tree tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        StateTreeEditorState root = data.addSubTree("Root");
        return new Tree(data, root.addTask(new StateTreeDelayTask()), root.addTask(new StateTreeDelayTask()));
    }

    private static PropertyBindingPath path(UUID struct, String path) {
        PropertyBindingPath parsed = PropertyBindingPath.parse(struct, path);
        assertNotNull(parsed);
        return parsed;
    }

    private static StateTreeNodeTypes.Type type(String id) {
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byId(id);
        assertNotNull(type, id);
        return type;
    }

    @Nullable
    private static StateTreeEditorBindings.FunctionChoice offered(
            List<StateTreeEditorBindings.FunctionChoice> choices, String id) {
        return choices.stream()
                .filter(choice -> choice.type().id().equals(id))
                .findFirst()
                .orElse(null);
    }

    @Test
    void theMenuOffersTheFunctionsWhoseOutputFits() {
        Tree t = tree();
        List<StateTreeEditorBindings.FunctionChoice> choices =
                StateTreeEditorBindings.functions(t.data(), path(t.first().id, "duration"));
        StateTreeEditorBindings.FunctionChoice add = offered(choices, "es:add_float");
        assertNotNull(add, "a number's Add, picked whole");
        assertTrue(add.whole());
        assertEquals(
                List.of("es.state_tree.category.math", "es.state_tree.category.float"),
                add.type().categoryPath());
        assertNotNull(offered(choices, "es:add_int"), "a whole number's too: an int promotes to a float");
        StateTreeEditorBindings.FunctionChoice interval = offered(choices, "es:make_interval");
        assertNotNull(interval, "Make Interval by what is under its Output");
        assertFalse(interval.whole());
        assertEquals(
                List.of("result"),
                interval.members().stream()
                        .map(StateTreeEditorBindings.Member::label)
                        .toList());
        assertEquals(
                List.of("min", "max"),
                interval.members().getFirst().members().stream()
                        .map(StateTreeEditorBindings.Member::label)
                        .toList());
        assertNotNull(offered(choices, "es:bool_and"), "a bool too: Unreal's promotion makes it a 0 or a 1");
        StateTreeEditorNode<StateTreeDebugTextTask> text =
                t.data().subTrees.getFirst().addTask(new StateTreeDebugTextTask());
        assertTrue(
                StateTreeEditorBindings.functions(t.data(), path(text.id, "bindableText")).stream()
                        .noneMatch(choice -> choice.whole()),
                "nothing works out a string");
    }

    /** A function's inputs are rows of their own, offered functions in turn; its Output is no row (the editor hides it). */
    @Test
    void aFunctionsInputsAreRowsItsOutputNone() {
        Tree t = tree();
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add =
                t.data().addFunctionBinding(new StateTreePropertyFunctions.AddFloat(), t.first(), "duration");
        assertNull(StateTreeEditorBindings.target(t.data(), path(add.id, "result")));
        assertTrue(StateTreeEditorBindings.functions(t.data(), path(add.id, "result"))
                .isEmpty());
        assertNotNull(StateTreeEditorBindings.target(t.data(), path(add.id, "left")));
        assertNotNull(
                offered(StateTreeEditorBindings.functions(t.data(), path(add.id, "left")), "es:multiply_float"),
                "a function into a function's input");
    }

    @Test
    void aPickedFunctionIsBoundAndItsButtonSaysWhatItWorksOut() {
        Tree t = tree();
        PropertyBindingPath duration = path(t.first().id, "duration");
        StateTreeEditorNode<?> add = StateTreeEditorBindings.bindFunction(
                t.data(), type("es:add_float"), List.of(new PropertyBindingPath.Segment("result", -1)), duration);
        StateTreeEditorPropertyBinding bound = StateTreeEditorBindings.at(t.data(), duration);
        assertNotNull(bound);
        assertEquals(add, bound.function());
        assertEquals(add.id, bound.sourcePath().structId());
        add.<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right = 2.5f;
        StateTreeEditorNode<?> times = StateTreeEditorBindings.bindFunction(
                t.data(),
                type("es:multiply_float"),
                List.of(new PropertyBindingPath.Segment("result", -1)),
                path(add.id, "left"));
        times.<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right = 3f;
        StateTreeEditorBindings.Shown shown = StateTreeEditorBindings.shown(t.data(), duration);
        assertEquals(StateTreeEditorBindings.Look.BOUND, shown.look());
        assertEquals("((0 * 3) + 2.5)", say(shown.text()), "the inner function's words in the outer's");
        // a bound function is no source of its own in the menu, functions being offered afresh — the Add's Right can
        // read
        // the Multiply bound into its Left (it comes before the Add, Unreal's IsPropertyFunctionOwnedByNode), and is
        // not
        // offered it
        assertTrue(
                com.lowdragmc.entitystudio.core.statetree.StateTreeEditorStructs.accessible(t.data(), add.id).stream()
                        .anyMatch(struct -> struct.id().equals(times.id)),
                "the Multiply is one the Add's inputs can read");
        for (StateTreeEditorBindings.Section section :
                StateTreeEditorBindings.sources(t.data(), path(add.id, "right"))) {
            for (StateTreeEditorBindings.SourceStruct struct : section.structs()) {
                assertNotEquals(times.id, struct.struct().id(), "but it is not offered in the menu");
            }
        }
    }

    @Test
    void copyAndPasteGiveTheRowPastedOntoItsOwnFunctions() {
        Tree t = tree();
        PropertyBindingPath first = path(t.first().id, "duration");
        PropertyBindingPath second = path(t.second().id, "duration");
        StateTreeEditorNode<?> add = StateTreeEditorBindings.bindFunction(
                t.data(), type("es:add_float"), List.of(new PropertyBindingPath.Segment("result", -1)), first);
        add.<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right = 2.5f;
        StateTreeEditorBindings.bindFunction(
                t.data(),
                type("es:multiply_float"),
                List.of(new PropertyBindingPath.Segment("result", -1)),
                path(add.id, "left"));
        List<StateTreeEditorPropertyBinding> copied =
                StateTreeEditorBindings.copied(t.data(), StateTreeEditorBindings.at(t.data(), first));
        assertEquals(2, copied.size(), "the binding and the one into its function");
        // through the clipboard's text, as the editor does
        StateTreeCodec.EditorDataFragment fragment = StateTreeCodec.readEditorDataText(
                StateTreeCodec.writeEditorData(List.of(), List.of(), copied).toString());
        assertNotNull(fragment);
        assertNull(
                StateTreeEditorBindings.checkPaste(t.data(), fragment.bindings().getFirst(), second));
        StateTreeEditorBindings.paste(t.data(), fragment.bindings(), second);
        StateTreeEditorPropertyBinding pasted = StateTreeEditorBindings.at(t.data(), second);
        assertNotNull(pasted);
        assertNotNull(pasted.function());
        assertNotEquals(add.id, pasted.function().id, "its own Add");
        assertEquals(
                2.5f,
                pasted.function().<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right,
                "its inputs as they were set");
        StateTreeEditorPropertyBinding nested =
                StateTreeEditorBindings.at(t.data(), path(pasted.function().id, "left"));
        assertNotNull(nested, "the Multiply moved onto it");
        assertNotNull(nested.function());
        assertNotEquals(
                StateTreeEditorBindings.at(t.data(), path(add.id, "left")).function().id, nested.function().id);
        assertEquals(4, t.data().bindings.size());
    }

    // =====================================================================================================================
    // every edit that makes bindings again keeps their functions — or gives the copies their own
    // =====================================================================================================================

    /** An Add on the Delay's Duration, its Right 2.5, a Multiply bound into its Left. */
    private static StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> addWithMultiply(
            StateTreeEditorData data, StateTreeEditorNode<?> owner, String property) {
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add =
                data.addFunctionBinding(new StateTreePropertyFunctions.AddFloat(), owner, property);
        add.<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right = 2.5f;
        data.addFunctionBinding(new StateTreePropertyFunctions.MultiplyFloat(), add, "left");
        return add;
    }

    /** {@code target}'s function is a copy of {@code original}'s chain: its own Add, its own Multiply in it. */
    private static void assertOwnCopy(
            StateTreeEditorData data, PropertyBindingPath target, StateTreeEditorNode<?> original, float right) {
        StateTreeEditorPropertyBinding bound = StateTreeEditorBindings.at(data, target);
        assertNotNull(bound, "bound: " + data.bindings);
        assertNotNull(bound.function(), "worked out by a function");
        assertNotEquals(original.id, bound.function().id, "its own");
        assertEquals(right, bound.function().<StateTreePropertyFunctions.FloatOperationData>getInstanceData().right);
        StateTreeEditorPropertyBinding nested = StateTreeEditorBindings.at(data, path(bound.function().id, "left"));
        assertNotNull(nested, "the Multiply moved onto it");
        assertNotNull(nested.function());
        StateTreeEditorPropertyBinding originalNested = StateTreeEditorBindings.at(data, path(original.id, "left"));
        assertNotNull(originalNested, "the original keeps its own");
        assertNotEquals(originalNested.function().id, nested.function().id);
    }

    @Test
    void aParameterRenamedKeepsTheFunctionBoundIntoIt() {
        Tree t = tree();
        StateTreeEditorState root = t.data().subTrees.getFirst();
        root.parameters.add("P", float.class);
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add =
                t.data().addFunctionBinding(new StateTreePropertyFunctions.AddFloat(), path(root.parametersId, "P"));
        assertTrue(StateTreeEditorOps.renameParameter(t.data(), root.parametersId, root.parameters, "P", "Q"));
        StateTreeEditorPropertyBinding bound = StateTreeEditorBindings.at(t.data(), path(root.parametersId, "Q"));
        assertNotNull(bound);
        assertEquals(add, bound.function(), "the binding renamed with it, its function kept");
    }

    /** A parameter renamed in its bag alone: validation follows it by its id, the binding's function kept. */
    @Test
    void aBindingFollowingARenameKeepsItsFunction() {
        Tree t = tree();
        StateTreeEditorState root = t.data().subTrees.getFirst();
        root.parameters.add("P", float.class);
        UUID id = root.parameters.entry("P").id();
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = t.data()
                .addFunctionBinding(
                        new StateTreePropertyFunctions.AddFloat(),
                        new PropertyBindingPath(
                                root.parametersId,
                                List.of(new PropertyBindingPath.Segment("P", -1).withNameAndId("P", id))));
        assertTrue(root.parameters.rename("P", "Q"));
        StateTreeEditorValidation.updateBindings(t.data());
        StateTreeEditorPropertyBinding bound = StateTreeEditorBindings.at(t.data(), path(root.parametersId, "Q"));
        assertNotNull(bound, "followed: " + t.data().bindings);
        assertEquals(add, bound.function());
    }

    /** Copy and paste of a state (as Duplicate does), through the clipboard's text. */
    @Test
    void aCopiedStateTakesItsFunctionsAsItsOwn() {
        Tree t = tree();
        StateTreeEditorState a = t.data().subTrees.getFirst().addChildState("A");
        StateTreeEditorNode<StateTreeDelayTask> delay = a.addTask(new StateTreeDelayTask());
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = addWithMultiply(t.data(), delay, "duration");
        StateTreeCodec.StatesFragment fragment = StateTreeCodec.readStates(
                StateTreeCodec.writeStates(List.of(a), StateTreeEditorOps.bindingsInto(t.data(), List.of(a))));
        assertNotNull(fragment);
        List<StateTreeEditorPropertyBinding> moved =
                StateTreeEditorOps.reidentify(fragment.states(), fragment.bindings());
        StateTreeEditorOps.insertAfter(t.data(), a, fragment.states());
        moved.forEach(t.data()::addPropertyBinding);
        StateTreeEditorNode<?> copied = fragment.states().getFirst().tasks.getFirst();
        assertOwnCopy(t.data(), path(copied.id, "duration"), add, 2.5f);
        assertNotNull(
                new com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler(
                                new com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog())
                        .compile(t.data()),
                "and it compiles");
    }

    /** Copy and paste of a transition: its condition's function its own. */
    @Test
    void aCopiedTransitionsConditionTakesItsFunctionAsItsOwn() {
        Tree t = tree();
        StateTreeEditorState root = t.data().subTrees.getFirst();
        com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition transition = root.addTransition(
                com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger.ON_TICK,
                com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType.SUCCEEDED);
        StateTreeEditorNode<?> condition = transition.addCondition(
                new com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareFloat());
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = addWithMultiply(t.data(), condition, "left");
        StateTreeCodec.EditorDataFragment fragment = StateTreeCodec.readEditorData(StateTreeCodec.writeEditorData(
                List.of(),
                List.of(transition),
                StateTreeEditorOps.bindingsIntoTransitions(t.data(), List.of(transition))));
        assertNotNull(fragment);
        List<StateTreeEditorPropertyBinding> moved =
                StateTreeEditorOps.reidentifyNodes(List.of(), fragment.transitions(), fragment.bindings());
        root.transitions.addAll(fragment.transitions());
        moved.forEach(t.data()::addPropertyBinding);
        StateTreeEditorNode<?> copied =
                fragment.transitions().getFirst().conditions.getFirst();
        assertOwnCopy(t.data(), path(copied.id, "left"), add, 2.5f);
    }

    /** Paste As Nodes and Transitions: each state its own copies, functions and all. */
    @Test
    void pastedNodesTakeTheirFunctionsAsTheirOwn() {
        Tree t = tree();
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = addWithMultiply(t.data(), t.first(), "duration");
        net.minecraft.nbt.CompoundTag copied = StateTreeCodec.writeEditorData(
                List.of(t.first()), List.of(), StateTreeEditorOps.bindingsIntoNodes(t.data(), List.of(t.first())));
        StateTreeEditorState b = t.data().subTrees.getFirst().addChildState("B");
        StateTreeEditorState c = t.data().subTrees.getFirst().addChildState("C");
        StateTreeEditorOps.pasteNodesAndTransitions(t.data(), List.of(b, c), () -> {
            StateTreeCodec.EditorDataFragment fragment = StateTreeCodec.readEditorData(copied);
            return new StateTreeEditorOps.CopiedNodes(fragment.nodes(), fragment.transitions(), fragment.bindings());
        });
        assertOwnCopy(t.data(), path(b.tasks.getFirst().id, "duration"), add, 2.5f);
        assertOwnCopy(t.data(), path(c.tasks.getFirst().id, "duration"), add, 2.5f);
        assertNotEquals(
                StateTreeEditorBindings.at(t.data(), path(b.tasks.getFirst().id, "duration"))
                        .function()
                        .id,
                StateTreeEditorBindings.at(t.data(), path(c.tasks.getFirst().id, "duration"))
                        .function()
                        .id,
                "each state its own");
    }

    /**
     * Two nodes sharing an id (a file written by hand): the second gets a new one and the bindings into the first — Unreal's
     * {@code CopyBindings}: a function binding made again with a new function of its type at its defaults, what was bound
     * into the old function copied onto the new one.
     */
    @Test
    void aDuplicateIdsBindingsAreCopiedWithNewFunctions() {
        Tree t = tree();
        StateTreeEditorNode<StateTreePropertyFunctions.AddFloat> add = addWithMultiply(t.data(), t.first(), "duration");
        t.second().id = t.first().id;
        StateTreeEditorValidation.fixDuplicateIds(t.data());
        assertNotEquals(t.first().id, t.second().id);
        assertOwnCopy(t.data(), path(t.second().id, "duration"), add, 0f);
    }

    @Test
    void aFunctionIsNotPastedWhereItsOutputDoesNotFit() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<StateTreeDelayTask> delay = root.addTask(new StateTreeDelayTask());
        StateTreeEditorNode<StateTreeDebugTextTask> text = root.addTask(new StateTreeDebugTextTask());
        StateTreeEditorBindings.bindFunction(
                data,
                type("es:add_float"),
                List.of(new PropertyBindingPath.Segment("result", -1)),
                path(delay.id, "duration"));
        StateTreeEditorPropertyBinding copied = StateTreeEditorBindings.at(data, path(delay.id, "duration"));
        StateTreeEditorBindings.PasteCheck check =
                StateTreeEditorBindings.checkPaste(data, copied, path(text.id, "bindableText"));
        assertNotNull(check);
        assertEquals(StateTreeEditorBindings.PasteRefusal.NOT_COMPATIBLE, check.refusal());
        assertEquals("es:add_float", say(check.source()), "named by its type, as Unreal names it by its struct");
    }

    @Test
    void aFunctionBindingIsReadBackAsItWasWritten() {
        Tree t = tree();
        StateTreeEditorNode<?> add = StateTreeEditorBindings.bindFunction(
                t.data(),
                type("es:add_float"),
                List.of(new PropertyBindingPath.Segment("result", -1)),
                path(t.first().id, "duration"));
        add.<StateTreePropertyFunctions.FloatOperationData>getInstanceData().left = 1.5f;
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(t.data()));
        StateTreeEditorPropertyBinding binding = read.bindings.getFirst();
        assertNotNull(binding.function());
        assertEquals(add.id, binding.function().id);
        assertTrue(binding.function().getNode() instanceof StateTreePropertyFunctions.AddFloat);
        assertEquals(1.5f, binding.function().<StateTreePropertyFunctions.FloatOperationData>getInstanceData().left);
        assertEquals(
                "(1.5 + 0)",
                say(StateTreeEditorBindings.shown(read, path(t.first().id, "duration"))
                        .text()));
    }
}
