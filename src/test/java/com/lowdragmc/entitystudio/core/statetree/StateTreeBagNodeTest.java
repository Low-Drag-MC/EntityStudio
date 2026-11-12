package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.stateNamed;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty.Usage;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>A node whose properties are a bag</b> — the shape a graph-written node has (doc 52 §4.1, Unreal's Blueprint node, whose
 * instance data is an object of the Blueprint's class): a new one starts as its node's layout; the compiler holds its
 * Inputs, Contexts and Outputs to Unreal's rules; values flow through the bags at run time; a property renamed where the
 * layout comes from keeps what is bound to and from it, by its id; one removed drops what is bound into it, and a binding
 * from it fails the compile; one retyped takes the layout's value.
 */
class StateTreeBagNodeTest extends StateTreeTestBase {

    static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID SPEED = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID LABEL = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID DOUBLED = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    static final UUID NEXT = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    static final UUID LEVEL = UUID.fromString("00000000-0000-0000-0000-00000000000f");

    /** What the tasks saw as they entered. */
    static final List<String> SEEN = new ArrayList<>();

    /** What runs the tree. */
    static final class Body {
        final String name;

        Body(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** A schema whose context is a {@link Body}. */
    static final class BodySchema extends StateTreeSchema {
        private final List<ContextDataDesc> context = List.of(new ContextDataDesc("Owner", Body.class));

        @Override
        public List<ContextDataDesc> contextData() {
            return context;
        }
    }

    /**
     * A task whose properties are a bag: Owner (Context), Speed (Input), Label (Parameter), Doubled (Output). Entering, it
     * says what it was given and writes twice its Speed — finding each by id, as it would after a rename.
     */
    static final class BagTask extends StateTreeTaskBase {
        StateTreePropertyBag layout = new StateTreePropertyBag()
                .add(OWNER, "Owner", StateTreePropertyType.of(Body.class), Usage.CONTEXT)
                .add(SPEED, "Speed", StateTreePropertyType.of(int.class), Usage.INPUT)
                .add(LABEL, "Label", StateTreePropertyType.of(String.class), Usage.PARAMETER)
                .add(DOUBLED, "Doubled", StateTreePropertyType.of(int.class), Usage.OUTPUT);
        /** What it says it is made from — a graph's payload, for a node written as one. */
        Object asset;

        BagTask() {}

        BagTask(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return StateTreePropertyBag.class;
        }

        @Override
        public StateTreePropertyBag getInstanceDataBag() {
            return layout;
        }

        @Override
        public Object getSourceAsset() {
            return asset;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
            int speed = (Integer) data.entry(SPEED).value();
            SEEN.add(name + " " + data.entry(OWNER).value() + " " + speed + " "
                    + data.entry(LABEL).value());
            StateTreePropertyBag.Entry next = data.entry(NEXT);
            if (next != null && next.value() instanceof StateTreeStateLink link) {
                SEEN.add(name + " next " + link.stateHandle);
            }
            data.set(data.entry(DOUBLED).name(), speed * 2);
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** A condition whose properties are a bag — one Input, Level; always true. */
    static final class BagCondition extends StateTreeConditionBase {
        StateTreePropertyBag layout =
                new StateTreePropertyBag().add(LEVEL, "Level", StateTreePropertyType.of(int.class), Usage.PARAMETER);

        @Override
        public Class<?> getInstanceDataType() {
            return StateTreePropertyBag.class;
        }

        @Override
        public StateTreePropertyBag getInstanceDataBag() {
            return layout;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            return true;
        }
    }

    /** Not the owner's class. */
    static final class Thing {}

    /** A task named for something of its own, as a node written as a graph goes by its graph's name. */
    static final class OwnNameTask extends StateTreeTaskBase {
        @Override
        public String getTypeName() {
            return "Own Name";
        }
    }

    @BeforeEach
    void clearSeen() {
        SEEN.clear();
    }

    /** Root → A ⟨First⟩ → B ⟨Second⟩; the tree's Value (21) bound into First's Speed, First's Doubled into Second's. */
    private record Tree(
            StateTreeEditorData data, StateTreeEditorNode<BagTask> first, StateTreeEditorNode<BagTask> second) {}

    private static Tree tree(boolean bindFirst) {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new BodySchema();
        data.rootParameters.add("Value", int.class).set("Value", 21);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorNode<BagTask> first = a.addTask(new BagTask("First"));
        first.<StateTreePropertyBag>getInstanceData().set("Label", "first");
        StateTreeEditorState b = a.addChildState("B");
        StateTreeEditorNode<BagTask> second = b.addTask(new BagTask("Second"));
        if (bindFirst) {
            data.addPropertyBinding(data.rootParametersId, "Value", first.id, "Speed");
        }
        data.addPropertyBinding(first.id, "Doubled", second.id, "Speed");
        return new Tree(data, first, second);
    }

    private static List<String> names(StateTreePropertyBag bag) {
        return bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList();
    }

    private static String compileErrors(StateTreeEditorData data) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log), "the tree does not compile");
        return log.toString();
    }

    @Test
    void aNewNodeStartsAsItsLayout() {
        BagTask task = new BagTask();
        StateTreeEditorNode<BagTask> node = new StateTreeEditorNode<>(task);
        StateTreePropertyBag bag = node.getInstanceData();
        assertEquals(List.of("Owner", "Speed", "Label", "Doubled"), names(bag));
        assertEquals(Usage.INPUT, bag.entry("Speed").usage());
        assertEquals(DOUBLED, bag.entry("Doubled").id());
        assertNotSame(task.layout, bag, "a copy of the layout");
        bag.set("Label", "changed");
        assertEquals("", task.layout.get("Label"));
    }

    /**
     * What each node is made from, by its id — a global node's too, none for a node made of nothing else: what an open editor
     * holds to see by identity that one was saved.
     */
    @Test
    void sourceAssetsAreWhatEachNodeIsMadeFromByItsId() {
        Tree t = tree(true);
        Object graph = new Object();
        Object other = new Object();
        t.first().getNode().asset = graph;
        StateTreeEditorNode<BagTask> global = t.data().addGlobalTask(new BagTask("Global"));
        global.getNode().asset = other;
        assertEquals(
                Map.of(t.first().id, graph, global.id, other),
                StateTreeEditorValidation.sourceAssets(t.data()),
                "Second is made of nothing else");
    }

    @Test
    void anUnboundInputFailsTheCompile() {
        assertTrue(compileErrors(tree(false).data())
                .contains("Input property 'Speed' on Root/A/First is expected to have a" + " binding."));
    }

    @Test
    void valuesFlowThroughTheBags() {
        TestContext exec = new TestContext(new Body("hound"), compile(tree(true).data()), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(
                List.of("First hound 21 first", "Second hound 42 "),
                SEEN,
                "the owner by its class, the bound Input, the Parameter as set; the Output into the next task's Input");
    }

    @Test
    void aBindingToAnOutputIsMadeAnOutputBinding() {
        Tree t = tree(true);
        t.data().rootParameters.add("Result", int.class);
        t.data().addPropertyBinding(t.data().rootParametersId, "Result", t.first().id, "Doubled");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = tryCompile(t.data(), log);
        assertNotNull(tree, log::toString);
        assertTrue(
                log.toString().contains("Automatically fixed Binding to be output one because target property"),
                "Doubled is an Output: " + log);
        StateTreeInstanceData instance = new StateTreeInstanceData();
        assertEquals(StateTreeRunStatus.RUNNING, new TestContext(new Body("hound"), tree, instance).start());
        assertEquals(
                42, instance.globalParameters().get("Result"), "copied out to the tree's Result after Enter State");
    }

    /** Unreal takes an object or a struct property as a Context: no number, no text, no list. */
    @Test
    void aContextThatCannotHoldAnObjectFailsTheCompile() {
        Tree t = tree(true);
        t.first()
                .getNode()
                .layout
                .add(UUID.randomUUID(), "Count", StateTreePropertyType.of(int.class), Usage.CONTEXT)
                .add(UUID.randomUUID(), "Words", StateTreePropertyType.of(String.class), Usage.CONTEXT)
                .add(UUID.randomUUID(), "Bodies", StateTreePropertyType.listOf(Body.class), Usage.CONTEXT);
        StateTreeEditorValidation.validate(t.data());
        String errors = compileErrors(t.data());
        for (String name : List.of("Count", "Words", "Bodies")) {
            assertTrue(
                    errors.contains("The type of Context property '" + name + "' on Root/A/First is expected to be"
                            + " Object Reference or Struct."),
                    name + ": " + errors);
        }
    }

    @Test
    void aRenamedPropertyKeepsWhatIsBoundToAndFromIt() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        for (StateTreeEditorPropertyBinding binding : t.data().bindings) {
            assertNotNull(binding.sourcePath().segments().getFirst().id(), "each path learned its property's id");
            assertNotNull(binding.targetPath().segments().getFirst().id());
        }
        // renamed where they come from — not through the editor, which renames the paths along with a parameter
        t.data().rootParameters.rename("Value", "Start");
        t.first().getNode().layout.rename("Doubled", "Twice");
        t.second().getNode().layout.rename("Speed", "Pace");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(
                List.of("Start", "Twice"),
                t.data().bindings.stream()
                        .map(binding -> binding.sourcePath().toString())
                        .toList());
        assertEquals(
                List.of("Speed", "Pace"),
                t.data().bindings.stream()
                        .map(binding -> binding.targetPath().toString())
                        .toList());
        assertEquals(
                List.of("Owner", "Speed", "Label", "Twice"), names(t.first().getInstanceData()));
        assertEquals("first", t.first().<StateTreePropertyBag>getInstanceData().get("Label"), "the values kept");
        TestContext exec = new TestContext(new Body("hound"), compile(t.data()), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(List.of("First hound 21 first", "Second hound 42 "), SEEN);
    }

    /** ⚠️ Not Unreal's, which looks by name first: two properties that swapped names keep their own bindings. */
    @Test
    void twoPropertiesThatSwappedNamesKeepTheirOwnBindings() {
        Tree t = tree(true);
        UUID bonus = UUID.randomUUID();
        t.second().getNode().layout.add(bonus, "Bonus", StateTreePropertyType.of(int.class), Usage.INPUT);
        StateTreeEditorValidation.validate(t.data());
        t.data().addPropertyBinding(t.data().rootParametersId, "Value", t.second().id, "Bonus");
        StateTreeEditorValidation.validate(t.data());
        StateTreePropertyBag layout = t.second().getNode().layout;
        layout.rename("Speed", "Swap");
        layout.rename("Bonus", "Speed");
        layout.rename("Swap", "Bonus");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(
                List.of("Speed", "Bonus", "Speed"),
                t.data().bindings.stream()
                        .map(binding -> binding.targetPath().toString())
                        .toList(),
                "First's Speed; Second's old Speed, now Bonus; Second's old Bonus, now Speed");
        TestContext exec = new TestContext(new Body("hound"), compile(t.data()), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(
                List.of("First hound 21 first", "Second hound 42 "),
                SEEN,
                "Second's Speed property, called Bonus now, still gets First's Doubled");
    }

    @Test
    void aRemovedPropertyDropsWhatIsBoundIntoIt() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        t.second().getNode().layout.remove("Speed");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(1, t.data().bindings.size(), "the binding into Second's Speed is gone");
        assertEquals(List.of("Owner", "Label", "Doubled"), names(t.second().getInstanceData()));
        compile(t.data());
    }

    @Test
    void aPropertyBoundFromThatIsGoneFailsTheCompile() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        t.first().getNode().layout.remove("Doubled");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(2, t.data().bindings.size(), "a binding from what is gone stays, for the author to see");
        String errors = compileErrors(t.data());
        assertTrue(errors.contains("Malformed target property path for binding source property 'Doubled'"), errors);
    }

    @Test
    void aRetypedPropertyTakesTheLayoutsValue() {
        Tree t = tree(true);
        t.first().getNode().layout.retype("Label", StateTreePropertyType.of(int.class), 3);
        StateTreeEditorValidation.validate(t.data());
        assertEquals(
                3, t.first().<StateTreePropertyBag>getInstanceData().get("Label"), "the layout's, not the type's 0");
    }

    /** One taken away and made again under its name, a new id: the value it had is kept, as Unreal's matches by name. */
    @Test
    void aPropertyTakenAwayAndMadeAgainKeepsItsValue() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        UUID again = UUID.randomUUID();
        t.first().getNode().layout.remove("Label");
        t.first().getNode().layout.add(again, "Label", StateTreePropertyType.of(String.class), Usage.PARAMETER);
        StateTreeEditorValidation.validate(t.data());
        StateTreePropertyBag bag = t.first().getInstanceData();
        assertEquals(again, bag.entry("Label").id());
        assertEquals("first", bag.get("Label"));
    }

    @Test
    void aLayoutsDefaultIsNotSharedWithANode() {
        BagTask task = new BagTask();
        task.layout.add(UUID.randomUUID(), "Counts", StateTreePropertyType.listOf(Integer.class), Usage.PARAMETER);
        task.layout.set("Counts", new ArrayList<>(List.of(1, 2)));
        StateTreeEditorNode<BagTask> node = new StateTreeEditorNode<>(task);
        @SuppressWarnings("unchecked")
        List<Integer> counts =
                (List<Integer>) node.<StateTreePropertyBag>getInstanceData().get("Counts");
        counts.add(3);
        assertEquals(List.of(1, 2), task.layout.get("Counts"));
    }

    /** What runs is a copy: the editor's data stays as it was, and a second run starts from it again. */
    @Test
    void aRunLeavesTheEditorsBagAndASecondRunStartsAfresh() {
        Tree t = tree(true);
        StateTree tree = compile(t.data());
        assertEquals(
                StateTreeRunStatus.RUNNING,
                new TestContext(new Body("hound"), tree, new StateTreeInstanceData()).start());
        assertEquals(
                0, t.first().<StateTreePropertyBag>getInstanceData().get("Doubled"), "the editor's data untouched");
        assertEquals(
                StateTreeRunStatus.RUNNING,
                new TestContext(new Body("hound"), tree, new StateTreeInstanceData()).start());
        assertEquals(
                List.of("First hound 21 first", "Second hound 42 ", "First hound 21 first", "Second hound 42 "), SEEN);
    }

    /** A Context bound by hand stays bound so: the owner is only what an unbound one is given. */
    @Test
    void aContextBoundByHandKeepsItsBinding() {
        Tree t = tree(true);
        t.data().rootParameters.add("Other", Body.class).set("Other", new Body("other"));
        t.data().addPropertyBinding(t.data().rootParametersId, "Other", t.first().id, "Owner");
        assertEquals(
                StateTreeRunStatus.RUNNING,
                new TestContext(new Body("hound"), compile(t.data()), new StateTreeInstanceData()).start());
        assertEquals("First other 21 first", SEEN.getFirst());
    }

    @Test
    void aContextOfAClassTheContextHasNotIsAnError() {
        Tree t = tree(true);
        t.first().getNode().layout.add(UUID.randomUUID(), "Item", StateTreePropertyType.of(Thing.class), Usage.CONTEXT);
        StateTreeEditorValidation.validate(t.data());
        String errors = compileErrors(t.data());
        assertTrue(
                errors.contains("Could not find matching Context object for Context property 'Item' on"
                        + " 'Root/A/First'. Property must have manual binding."),
                errors);
    }

    /** The compiler holds a bag to its layout itself: one whose usage changed since it was validated is refused. */
    @Test
    void aBagNotItsLayoutIsRefused() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        t.first().getNode().layout.remove("Label");
        t.first().getNode().layout.add(LABEL, "Label", StateTreePropertyType.of(String.class), Usage.INPUT);
        assertTrue(compileErrors(t.data()).contains("The instance data type does not match."));
    }

    @Test
    void aPropertyWhoseNameAPathCannotHoldIsAnError() {
        Tree t = tree(true);
        t.first()
                .getNode()
                .layout
                .add(UUID.randomUUID(), "Look.At", StateTreePropertyType.of(int.class), Usage.PARAMETER);
        StateTreeEditorValidation.validate(t.data());
        assertTrue(compileErrors(t.data())
                .contains("Property 'Look.At' on Root/A/First has a name a binding path cannot" + " hold"));
    }

    /**
     * A node that cannot tell its layout now — what it is made from cannot be read: its bag and what is bound into it are
     * kept as they are, the tree does not compile, and a new one starts empty.
     */
    @Test
    void aLayoutThatCannotBeToldKeepsTheBagAndItsBindings() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        t.second().getNode().layout = null;
        StateTreeEditorValidation.validate(t.data());
        assertEquals(
                List.of("Owner", "Speed", "Label", "Doubled"), names(t.second().getInstanceData()));
        assertEquals(2, t.data().bindings.size(), "the binding into it kept");
        assertTrue(compileErrors(t.data()).contains("The instance data's layout cannot be told"));
        BagTask unknown = new BagTask();
        unknown.layout = null;
        assertEquals(
                0,
                new StateTreeEditorNode<>(unknown)
                        .<StateTreePropertyBag>getInstanceData()
                        .size());
    }

    // ---- the editor's side ----

    @Test
    void anOutputsRowMakesOutputBindingsAndAContextsTakesNoDeepOne() {
        Tree t = tree(true);
        StateTreeEditorValidation.validate(t.data());
        StateTreeEditorBindings.Target doubled =
                StateTreeEditorBindings.target(t.data(), PropertyBindingPath.parse(t.first().id, "Doubled"));
        assertNotNull(doubled);
        assertTrue(doubled.output());
        t.data().rootParameters.add("A", int.class).add("B", int.class);
        StateTreeEditorBindings.bind(
                t.data(),
                PropertyBindingPath.parse(t.data().rootParametersId, "A"),
                PropertyBindingPath.parse(t.first().id, "Doubled"));
        StateTreeEditorBindings.bind(
                t.data(),
                PropertyBindingPath.parse(t.data().rootParametersId, "B"),
                PropertyBindingPath.parse(t.first().id, "Doubled"));
        assertEquals(
                2,
                t.data().bindings.stream()
                        .filter(binding -> binding.output()
                                && binding.targetPath().equals(PropertyBindingPath.parse(t.first().id, "Doubled")))
                        .count(),
                "an Output is copied out to each");
        assertNull(
                StateTreeEditorBindings.target(t.data(), PropertyBindingPath.parse(t.first().id, "Owner.name")),
                "a Context takes a binding only at the top");
    }

    @Test
    void theResetArrowGoesBackToTheLayoutsValue() {
        Tree t = tree(true);
        t.first().getNode().layout.set("Label", "idle");
        StateTreeEditorValidation.validate(t.data());
        PropertyBindingPath label = PropertyBindingPath.parse(t.first().id, "Label");
        assertTrue(StateTreeEditorBindings.differsFromDefault(t.data(), label), "first is not idle");
        assertTrue(StateTreeEditorBindings.resetToDefault(t.data(), label));
        assertEquals("idle", t.first().<StateTreePropertyBag>getInstanceData().get("Label"));
    }

    /** A copy of a state takes a link in a bag node of it to the copy of the state it named. */
    @Test
    void aLinkInABagFollowsACopyOfItsStates() {
        Tree t = tree(true);
        t.first()
                .getNode()
                .layout
                .add(NEXT, "Next", StateTreePropertyType.of(StateTreeStateLink.class), Usage.PARAMETER);
        StateTreeEditorValidation.validate(t.data());
        StateTreeEditorState a = t.data().subTrees.getFirst().children.getFirst();
        StateTreeEditorState b = a.children.getFirst();
        t.first().<StateTreePropertyBag>getInstanceData().set("Next", StateTreeStateLink.to(b));
        StateTreeEditorOps.reidentify(List.of(a), List.of());
        StateTreeStateLink link = (StateTreeStateLink)
                t.first().<StateTreePropertyBag>getInstanceData().get("Next");
        assertEquals(b.id, link.id, "the copy's link names the copy of B");
    }

    /** An evaluator, a global task and a condition whose properties are bags follow a rename as a task does. */
    @Test
    void everyKindOfBagNodeFollowsARename() {
        Tree t = tree(true);
        StateTreeEditorNode<BagTask> global = t.data().addGlobalTask(new BagTask("Global"));
        StateTreeEditorNode<BagCondition> guard =
                t.data().subTrees.getFirst().children.getFirst().addEnterCondition(new BagCondition());
        t.data().addPropertyBinding(t.data().rootParametersId, "Value", global.id, "Speed");
        t.data().addPropertyBinding(t.data().rootParametersId, "Value", guard.id, "Level");
        StateTreeEditorValidation.validate(t.data());
        global.getNode().layout.rename("Speed", "Pace");
        guard.getNode().layout.rename("Level", "Height");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(List.of("Owner", "Pace", "Label", "Doubled"), names(global.getInstanceData()));
        assertEquals(List.of("Height"), names(guard.getInstanceData()));
        assertTrue(t.data().bindings.stream()
                .anyMatch(binding -> binding.targetPath().equals(PropertyBindingPath.parse(global.id, "Pace"))));
        assertTrue(t.data().bindings.stream()
                .anyMatch(binding -> binding.targetPath().equals(PropertyBindingPath.parse(guard.id, "Height"))));
    }

    @Test
    void aStateLinkInABagIsResolved() {
        Tree t = tree(true);
        t.first()
                .getNode()
                .layout
                .add(NEXT, "Next", StateTreePropertyType.of(StateTreeStateLink.class), Usage.PARAMETER);
        StateTreeEditorValidation.validate(t.data());
        StateTreeEditorState b =
                t.data().subTrees.getFirst().children.getFirst().children.getFirst();
        t.first().<StateTreePropertyBag>getInstanceData().set("Next", StateTreeStateLink.to(b));
        StateTree tree = compile(t.data());
        TestContext exec = new TestContext(new Body("hound"), tree, new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        int handle = stateNamed(tree, "B");
        assertNotEquals(StateTreeStateHandle.INVALID, handle);
        assertTrue(SEEN.contains("First next " + handle), "the link in the bag resolved to B: " + SEEN);
    }

    @Test
    void aSegmentIsEqualWhateverIdItKeeps() {
        PropertyBindingPath.Segment plain = new PropertyBindingPath.Segment("Speed", -1);
        PropertyBindingPath.Segment withId = plain.withNameAndId("Speed", SPEED);
        assertEquals(plain, withId);
        assertEquals(plain.hashCode(), withId.hashCode());
        assertNotEquals(plain, plain.withNameAndId("Pace", SPEED));
    }

    /**
     * A node with no name of its own goes by the name it gives — in the editor, in the compiler's messages, at runtime —
     * as Unreal's Blueprint node goes by its class's ({@code StateTreeEditorNode.cpp:201-234}); one given a name, by that.
     */
    @Test
    void aNodeGoesByTheNameItGivesWhenItHasNoneOfItsOwn() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new BodySchema();
        StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
        StateTreeEditorNode<OwnNameTask> unnamed = a.addTask(new OwnNameTask());
        StateTreeEditorNode<OwnNameTask> named = a.addTask(new OwnNameTask());
        named.getNode().name = "Given";
        assertEquals("Own Name", unnamed.getName());
        assertEquals("Own Name", StateTreeEditorDescriptions.nodeName(unnamed).toString());
        assertEquals("Given", named.getName(), "a name of its own first");
        StateTree tree = compile(data);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < tree.numNodes(); i++) {
            if (tree.node(i) instanceof OwnNameTask task) {
                names.add(task.getName());
            }
        }
        assertEquals(List.of("Own Name", "Given"), names, "the compiled nodes go by the same");
    }

    /** {@link BagTask}'s layout as a graph saved again gives it: the same properties and ids, Speed and Label at these. */
    private static StateTreePropertyBag savedAgain(int speed, String label) {
        StateTreePropertyBag layout = new StateTreePropertyBag()
                .add(OWNER, "Owner", StateTreePropertyType.of(Body.class), Usage.CONTEXT)
                .add(SPEED, "Speed", StateTreePropertyType.of(int.class), Usage.INPUT)
                .add(LABEL, "Label", StateTreePropertyType.of(String.class), Usage.PARAMETER)
                .add(DOUBLED, "Doubled", StateTreePropertyType.of(int.class), Usage.OUTPUT);
        layout.set("Speed", speed);
        layout.set("Label", label);
        return layout;
    }

    /**
     * Its layout saved with new defaults — a new layout, as a graph's save gives one: what no author changed on the node takes
     * them and what one changed stays, as Unreal's reinstancing copies a node object's properties only where they differ from
     * its old class default (doc 52 §4.6 ①).
     */
    @Test
    void aValueNoAuthorChangedTakesANewDefault() {
        Tree t = tree(true);
        t.first().getNode().layout = savedAgain(5, "idle");
        t.second().getNode().layout = savedAgain(5, "idle");
        StateTreeEditorValidation.validate(t.data());
        StateTreePropertyBag first = t.first().getInstanceData();
        assertEquals(5, first.get("Speed"), "no author changed it: the new default");
        assertEquals("first", first.get("Label"), "an author's own stays");
        assertEquals("idle", t.second().<StateTreePropertyBag>getInstanceData().get("Label"));
    }

    /** A value set back to its default is no author's again — Unreal leaves a value identical to its archetype's unsaved. */
    @Test
    void aValueSetBackToItsDefaultTakesTheNextOne() {
        Tree t = tree(true);
        t.first().<StateTreePropertyBag>getInstanceData().set("Label", "");
        t.first().getNode().layout = savedAgain(0, "idle");
        StateTreeEditorValidation.validate(t.data());
        assertEquals("idle", t.first().<StateTreePropertyBag>getInstanceData().get("Label"));
    }

    /** What a file keeps of a node's data: what differs from the defaults it follows — none once those are its values. */
    @Test
    void whatDiffersFromTheDefaultsIsWhatIsKept() {
        Tree t = tree(true);
        StateTreePropertyBag first = t.first().getInstanceData();
        assertEquals(
                List.of("Label"),
                first.changed().stream().map(StateTreePropertyBag.Entry::name).toList());
        assertEquals(
                List.of(), t.second().<StateTreePropertyBag>getInstanceData().changed());
        t.first().getNode().layout = savedAgain(0, "first");
        StateTreeEditorValidation.validate(t.data());
        assertEquals(List.of(), first.changed(), "the default is the node's own value now");
    }

    /** A copy — a duplicated node's — follows the defaults its original does. */
    @Test
    void aCopyFollowsWhatItsOriginalFollows() {
        Tree t = tree(true);
        StateTreePropertyBag copy =
                t.first().<StateTreePropertyBag>getInstanceData().copy();
        copy.reconcile(savedAgain(5, "idle"));
        assertEquals(5, copy.get("Speed"));
        assertEquals("first", copy.get("Label"));
    }

    /**
     * A bag that follows nothing — read from a file, which keeps only what an author changed — keeps every value it has and
     * takes the layout's for what it lacks.
     */
    @Test
    void aBagThatFollowsNothingKeepsWhatItHas() {
        StateTreePropertyBag read = new StateTreePropertyBag().add(SPEED, "Speed", StateTreePropertyType.of(int.class));
        assertEquals(1, read.changed().size(), "nothing to tell its values from: all of them");
        read.reconcile(savedAgain(5, "idle"));
        assertEquals(0, read.get("Speed"), "what the file said");
        assertEquals("idle", read.get("Label"), "what it left out");
        assertEquals(
                List.of("Speed"),
                read.changed().stream().map(StateTreePropertyBag.Entry::name).toList());
    }
}
