package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty.Usage;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.stateNamed;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>A node whose properties are a bag</b> — the shape a graph-written node has (doc 52 §4.1, Unreal's Blueprint node, whose
 * instance data is an object of the Blueprint's class): a new one starts as its node's layout; the compiler holds its
 * Inputs, Contexts and Outputs to Unreal's rules; values flow through the bags at run time; a property renamed where the
 * layout comes from keeps what is bound to and from it, by its id; one removed drops what is bound into it and fails what is
 * bound from it; one retyped takes its new default.
 */
class StateTreeBagNodeTest extends StateTreeTestBase {

    static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID SPEED = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID LABEL = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID DOUBLED = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    static final UUID NEXT = UUID.fromString("00000000-0000-0000-0000-00000000000e");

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

        BagTask() {
        }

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
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            StateTreePropertyBag data = context.getInstanceData(this, StateTreePropertyBag.class);
            int speed = (Integer) data.entry(SPEED).value();
            SEEN.add(name + " " + data.entry(OWNER).value() + " " + speed + " " + data.entry(LABEL).value());
            StateTreePropertyBag.Entry next = data.entry(NEXT);
            if (next != null && next.value() instanceof StateTreeStateLink link) {
                SEEN.add(name + " next " + link.stateHandle);
            }
            data.set(data.entry(DOUBLED).name(), speed * 2);
            return StateTreeRunStatus.RUNNING;
        }
    }

    @BeforeEach
    void clearSeen() {
        SEEN.clear();
    }

    /** Root → A ⟨First⟩ → B ⟨Second⟩; the tree's Value (21) bound into First's Speed, First's Doubled into Second's. */
    private record Tree(StateTreeEditorData data, StateTreeEditorNode<BagTask> first, StateTreeEditorNode<BagTask> second) {
    }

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

    @Test
    void anUnboundInputFailsTheCompile() {
        assertTrue(compileErrors(tree(false).data()).contains("Input property 'Speed' on Root/A/First is expected to have a"
                + " binding."));
    }

    @Test
    void valuesFlowThroughTheBags() {
        TestContext exec = new TestContext(new Body("hound"), compile(tree(true).data()), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(List.of("First hound 21 first", "Second hound 42 "), SEEN,
                "the owner by its class, the bound Input, the Parameter as set; the Output into the next task's Input");
    }

    @Test
    void aBindingToAnOutputIsMadeAnOutputBinding() {
        Tree t = tree(true);
        t.data().rootParameters.add("Result", int.class);
        t.data().addPropertyBinding(t.data().rootParametersId, "Result", t.first().id, "Doubled");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNotNull(tryCompile(t.data(), log), log::toString);
        assertTrue(log.toString().contains("Automatically fixed Binding to be output one because target property"),
                "Doubled is an Output: " + log);
    }

    /** Unreal takes an object or a struct property as a Context: no number, no text, no list. */
    @Test
    void aContextThatCannotHoldAnObjectFailsTheCompile() {
        Tree t = tree(true);
        t.first().getNode().layout.add(UUID.randomUUID(), "Count", StateTreePropertyType.of(int.class), Usage.CONTEXT)
                .add(UUID.randomUUID(), "Words", StateTreePropertyType.of(String.class), Usage.CONTEXT)
                .add(UUID.randomUUID(), "Bodies", StateTreePropertyType.listOf(Body.class), Usage.CONTEXT);
        StateTreeEditorValidation.validate(t.data());
        String errors = compileErrors(t.data());
        for (String name : List.of("Count", "Words", "Bodies")) {
            assertTrue(errors.contains("The type of Context property '" + name + "' on Root/A/First is expected to be"
                    + " Object Reference or Struct."), name + ": " + errors);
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
        assertEquals(List.of("Start", "Twice"), t.data().bindings.stream()
                .map(binding -> binding.sourcePath().toString()).toList());
        assertEquals(List.of("Speed", "Pace"), t.data().bindings.stream()
                .map(binding -> binding.targetPath().toString()).toList());
        assertEquals(List.of("Owner", "Speed", "Label", "Twice"), names(t.first().getInstanceData()));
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
        assertEquals(List.of("Speed", "Bonus", "Speed"), t.data().bindings.stream()
                .map(binding -> binding.targetPath().toString()).toList(),
                "First's Speed; Second's old Speed, now Bonus; Second's old Bonus, now Speed");
        TestContext exec = new TestContext(new Body("hound"), compile(t.data()), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(List.of("First hound 21 first", "Second hound 42 "), SEEN,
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
        assertTrue(compileErrors(t.data()).contains("'Doubled'"));
    }

    @Test
    void aRetypedPropertyTakesItsNewDefault() {
        Tree t = tree(true);
        t.first().getNode().layout.retype("Label", StateTreePropertyType.of(int.class), 0);
        StateTreeEditorValidation.validate(t.data());
        assertEquals(0, t.first().<StateTreePropertyBag>getInstanceData().get("Label"));
        assertEquals(Integer.class, t.first().<StateTreePropertyBag>getInstanceData().get("Label").getClass());
    }

    @Test
    void aStateLinkInABagIsResolved() {
        Tree t = tree(true);
        t.first().getNode().layout.add(NEXT, "Next", StateTreePropertyType.of(StateTreeStateLink.class), Usage.PARAMETER);
        StateTreeEditorValidation.validate(t.data());
        StateTreeEditorState b = t.data().subTrees.getFirst().children.getFirst().children.getFirst();
        StateTreeStateLink link = new StateTreeStateLink(StateTreeTypes.TransitionType.GOTO_STATE);
        link.id = b.id;
        link.name = b.name;
        t.first().<StateTreePropertyBag>getInstanceData().set("Next", link);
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
}
