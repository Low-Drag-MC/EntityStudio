package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorColor;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownNode;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>What the editor adds to an {@code es_state_tree} file</b> ({@link StateTreeCodec}): the theme colours, a state's colour
 * and open row, the clipboard's copies with the bindings into them, a tree with nothing to fix written back the same, and
 * what is kept of a file this build cannot all read.
 */
class StateTreeCodecEditorTest {

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
    }

    /** Root → A (A1), B; a parameter Value bound into a condition of A1's transition. */
    private static StateTreeEditorData tree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new StateTreeComponentSchema();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState a1 = a.addChildState("A1");
        StateTreeEditorState b = root.addChildState("B");
        StateTreeEditorTransition toB =
                a1.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> guard =
                toB.addCondition(new StateTreeCommonConditions.CompareInt());
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(guard.id, "left"));
        return data;
    }

    // ---- the theme, a state's colour, an open row ----

    @Test
    void theThemeIsWrittenOnlyWhenItIsMoreThanTheDefault() {
        StateTreeEditorData data = tree();
        assertFalse(StateTreeCodec.write(data).contains("colors"), "just the default: nothing written");
        StateTreeEditorColor red = new StateTreeEditorColor(UUID.randomUUID(), "Red", 0xFF0000);
        data.colors.add(red);
        CompoundTag written = StateTreeCodec.write(data);
        assertTrue(written.contains("colors"));
        StateTreeEditorData read = StateTreeCodec.read(written);
        assertEquals(
                List.of(StateTreeEditorColor.defaultColor(), red),
                read.colors,
                "read back as written — the default not added a second time");
        assertEquals(
                List.of(StateTreeEditorColor.defaultColor()),
                StateTreeCodec.read(StateTreeCodec.write(tree())).colors,
                "a file without a theme reads as the default alone");
    }

    @Test
    void aStatesColourAndWhetherItsRowIsOpenAreKept() {
        StateTreeEditorData data = tree();
        StateTreeEditorColor red = new StateTreeEditorColor(UUID.randomUUID(), "Red", 0xFF0000);
        data.colors.add(red);
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        a.colorRef = red.id;
        a.expanded = false;
        CompoundTag written = StateTreeCodec.write(data);
        CompoundTag root = written.getList("states", Tag.TAG_COMPOUND).getCompound(0);
        assertFalse(root.contains("color") || root.contains("expanded"), "the defaults are left out: " + root);
        StateTreeEditorState readA =
                StateTreeCodec.read(written).subTrees.getFirst().children.getFirst();
        assertEquals(red.id, readA.colorRef);
        assertFalse(readA.expanded);
        assertTrue(StateTreeCodec.read(written).subTrees.getFirst().expanded, "an open row reads open");
    }

    @Test
    void aStateNamingAColourTheThemeDoesNotHaveIsDrawnInTheDefault() {
        StateTreeEditorData data = tree();
        data.subTrees.getFirst().colorRef = UUID.randomUUID();
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        StateTreeEditorValidation.validate(read);
        assertEquals(StateTreeEditorColor.DEFAULT_ID, read.subTrees.getFirst().colorRef);
        assertEquals(StateTreeEditorColor.DEFAULT_RGB, read.colorOf(read.subTrees.getFirst()));
    }

    // ---- the clipboard ----

    @Test
    void copiedStatesComeBackWithEverythingUnderThemAndTheBindingsIntoThem() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        List<StateTreeEditorPropertyBinding> bindings = StateTreeEditorOps.bindingsInto(data, List.of(a));
        assertEquals(1, bindings.size());
        String text = StateTreeCodec.writeStates(List.of(a), bindings).toString();
        StateTreeCodec.StatesFragment copy = StateTreeCodec.readStatesText(text);
        assertNotNull(copy);
        assertEquals(1, copy.states().size());
        StateTreeEditorState readA = copy.states().getFirst();
        assertEquals(a.id, readA.id, "the same ids — the editor gives new ones as it pastes");
        assertEquals("A1", readA.children.getFirst().name);
        assertEquals(
                a.children.getFirst().transitions.getFirst().conditions.getFirst().id,
                readA.children.getFirst().transitions.getFirst().conditions.getFirst().id);
        assertEquals(bindings, copy.bindings());
    }

    @Test
    void copiedTransitionsComeBackWithTheirConditionsAndTheBindingsIntoThem() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 =
                data.subTrees.getFirst().children.getFirst().children.getFirst();
        StateTreeEditorTransition transition = a1.transitions.getFirst();
        transition.priority = com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority.HIGH;
        List<StateTreeEditorPropertyBinding> bindings =
                StateTreeEditorOps.bindingsIntoTransitions(data, List.of(transition));
        String text = StateTreeCodec.writeEditorData(List.of(), List.of(transition), bindings)
                .toString();
        StateTreeCodec.EditorDataFragment copy = StateTreeCodec.readEditorDataText(text);
        assertNotNull(copy);
        assertTrue(copy.nodes().isEmpty());
        StateTreeEditorTransition read = copy.transitions().getFirst();
        assertEquals(transition.id, read.id);
        assertEquals(transition.state.id, read.state.id);
        assertEquals(transition.priority, read.priority);
        assertEquals(transition.conditions.getFirst().id, read.conditions.getFirst().id);
        assertEquals(1, bindings.size());
        assertEquals(bindings, copy.bindings());
    }

    @Test
    void copiedNodesComeBackWithTheirDataTheirPlaceInTheExpressionAndTheBindingsIntoThem() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 =
                data.subTrees.getFirst().children.getFirst().children.getFirst();
        StateTreeEditorNode<?> guard = a1.transitions.getFirst().conditions.getFirst();
        guard.expressionIndent = 2;
        guard.expressionOperand = com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand.OR;
        guard.<StateTreeCommonConditions.CompareInt.Data>getInstanceData().right = 7;
        guard.getNode().name = "Guard";
        List<StateTreeEditorPropertyBinding> bindings = StateTreeEditorOps.bindingsIntoNodes(data, List.of(guard));
        assertEquals(1, bindings.size(), "Value → left");
        StateTreeCodec.EditorDataFragment copy =
                StateTreeCodec.readEditorDataText(StateTreeCodec.writeEditorData(List.of(guard), List.of(), bindings)
                        .toString());
        assertNotNull(copy);
        assertTrue(copy.transitions().isEmpty());
        StateTreeEditorNode<?> read = copy.nodes().getFirst();
        assertEquals(guard.id, read.id, "the same id — the editor gives a new one as it pastes");
        assertInstanceOf(StateTreeCommonConditions.CompareInt.class, read.getNode());
        assertEquals("Guard", read.getNode().name);
        assertEquals(7, read.<StateTreeCommonConditions.CompareInt.Data>getInstanceData().right);
        assertEquals(2, read.expressionIndent);
        assertEquals(guard.expressionOperand, read.expressionOperand);
        assertEquals(bindings, copy.bindings());
    }

    @Test
    void aCopyIsReadOnlyAsWhatItIs() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        String states = StateTreeCodec.writeStates(List.of(a), List.of()).toString();
        String transitions = StateTreeCodec.writeEditorData(List.of(), a.children.getFirst().transitions, List.of())
                .toString();
        assertNull(StateTreeCodec.readEditorDataText(states), "states are not nodes or transitions");
        assertNull(StateTreeCodec.readStatesText(transitions), "transitions are not states");
        assertNull(StateTreeCodec.readStatesText(StateTreeCodec.write(data).toString()), "a whole tree is not a copy");
        assertNull(StateTreeCodec.readEditorDataText(StateTreeCodec.write(data).toString()));
        assertNull(StateTreeCodec.readStatesText("{kind: \"states\", states: [{"), "text that does not read");
        assertNull(StateTreeCodec.readStatesText("some words someone copied"));
        assertNull(StateTreeCodec.readStatesText(""));
        assertNull(StateTreeCodec.readStatesText(null));
        assertNull(StateTreeCodec.readEditorDataText(null));
        assertNull(StateTreeCodec.readEditorDataText("[1, 2, 3]"), "not even a compound");
    }

    // ---- a tree with nothing to fix ----

    /**
     * A file with nothing to fix comes back the same — but for the ids its binding paths learn of the properties they name,
     * which validation records ({@code StateTreeEditorValidation.updateBindings}).
     */
    @Test
    void aTreeValidationHasNothingToFixIsWrittenBackTheSame() {
        StateTreeEditorData data = tree();
        CompoundTag written = StateTreeCodec.write(data);
        StateTreeEditorData read = StateTreeCodec.read(written);
        StateTreeEditorValidation.validate(read);
        assertEquals(written, withoutPathIds(StateTreeCodec.write(read)));
    }

    /** {@code tree} with its binding paths' ids taken off. */
    private static CompoundTag withoutPathIds(CompoundTag tree) {
        CompoundTag copy = tree.copy();
        for (Tag binding : copy.getList("bindings", Tag.TAG_COMPOUND)) {
            ((CompoundTag) binding).getCompound("source").remove("ids");
            ((CompoundTag) binding).getCompound("target").remove("ids");
        }
        return copy;
    }

    @Test
    void aNodeOfATypeThisBuildDoesNotHaveKeepsWhatIsBoundIntoIt() {
        StateTreeEditorData data = tree();
        CompoundTag written = StateTreeCodec.write(data);
        UUID unknownId = UUID.randomUUID();
        CompoundTag unknown = new CompoundTag();
        unknown.putUUID("id", unknownId);
        unknown.putString("type", "othermod:task");
        CompoundTag unknownData = new CompoundTag();
        unknownData.putInt("speed", 3);
        unknown.put("data", unknownData);
        ListTag tasks = new ListTag();
        tasks.add(unknown);
        written.getList("states", Tag.TAG_COMPOUND).getCompound(0).put("tasks", tasks);
        CompoundTag binding = new CompoundTag();
        CompoundTag source = new CompoundTag();
        source.putUUID("struct", data.rootParametersId);
        source.putString("path", "Value");
        CompoundTag target = new CompoundTag();
        target.putUUID("struct", unknownId);
        target.putString("path", "speed");
        binding.put("source", source);
        binding.put("target", target);
        written.getList("bindings", Tag.TAG_COMPOUND).add(binding);

        StateTreeEditorData read = StateTreeCodec.read(written);
        assertInstanceOf(
                StateTreeUnknownNode.class,
                read.subTrees.getFirst().tasks.getFirst().getNode());
        StateTreeEditorValidation.validate(read);
        assertEquals(
                written,
                withoutPathIds(StateTreeCodec.write(read)),
                "the binding into it is kept with it, the file as it was");
    }

    // ---- what is kept of a file that cannot all be read ----

    @Test
    void anUnknownNodesNameIsWrittenAsTheEditorLeftIt() {
        StateTreeEditorData data = tree();
        CompoundTag written = StateTreeCodec.write(data);
        CompoundTag unknown = new CompoundTag();
        unknown.putUUID("id", UUID.randomUUID());
        unknown.putString("type", "othermod:task");
        unknown.putString("name", "Theirs");
        ListTag tasks = new ListTag();
        tasks.add(unknown);
        CompoundTag nameless = unknown.copy();
        nameless.putUUID("id", UUID.randomUUID());
        nameless.remove("name");
        tasks.add(nameless);
        written.getList("states", Tag.TAG_COMPOUND).getCompound(0).put("tasks", tasks);

        StateTreeEditorData read = StateTreeCodec.read(written);
        assertEquals(written, StateTreeCodec.write(read), "unchanged, it is written back as it was — no name added");
        read.subTrees.getFirst().tasks.get(0).getNode().name = "Mine";
        read.subTrees.getFirst().tasks.get(1).getNode().name = "Named";
        ListTag again = StateTreeCodec.write(read)
                .getList("states", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("tasks", Tag.TAG_COMPOUND);
        assertEquals("Mine", again.getCompound(0).getString("name"), "renamed in the editor: the new name");
        assertEquals("Named", again.getCompound(1).getString("name"));
        read.subTrees.getFirst().tasks.get(0).getNode().name = "";
        assertFalse(
                StateTreeCodec.write(read)
                        .getList("states", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .getList("tasks", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .contains("name"),
                "its name cleared: none written");
    }

    @Test
    void anEnumValueThisBuildDoesNotHaveIsWrittenBackAsItWasRead() {
        StateTreeAnyEnum known = StateTreeAnyEnum.parse(DayOfWeek.class.getName() + "#FRIDAY");
        assertSame(DayOfWeek.FRIDAY, known.value);
        StateTreeAnyEnum gone = StateTreeAnyEnum.parse("othermod.Gone#FAST");
        assertNull(gone.value, "an enum this build does not have: nothing");
        assertEquals("othermod.Gone#FAST", gone.write(), "written back as it was read");
        StateTreeAnyEnum noConstant = StateTreeAnyEnum.parse(DayOfWeek.class.getName() + "#NEVERDAY");
        assertNull(noConstant.value);
        assertEquals(DayOfWeek.class.getName() + "#NEVERDAY", noConstant.write(), "a constant it does not have too");
        gone.set(DayOfWeek.MONDAY);
        assertEquals(DayOfWeek.class.getName() + "#MONDAY", gone.write(), "set: the new value");
        gone.set(null);
        assertEquals("", gone.write(), "set to nothing: what the file said is forgotten");
        assertEquals("", StateTreeAnyEnum.parse("").write());

        StateTreeEditorData data = tree();
        StateTreeEditorNode<StateTreeCommonConditions.CompareEnum> compare =
                data.subTrees.getFirst().addEnterCondition(new StateTreeCommonConditions.CompareEnum());
        compare.<StateTreeCommonConditions.CompareEnum.Data>getInstanceData().right =
                StateTreeAnyEnum.of(DayOfWeek.FRIDAY);
        CompoundTag written = StateTreeCodec.write(data);
        CompoundTag saved = written.getList("states", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getList("enterConditions", Tag.TAG_COMPOUND)
                .getCompound(0)
                .getCompound("data");
        String key = saved.getAllKeys().stream()
                .filter(k -> saved.getString(k).endsWith("#FRIDAY"))
                .findFirst()
                .orElseThrow();
        saved.putString(key, "othermod.Gone#FAST");
        StateTreeEditorData read = StateTreeCodec.read(written);
        assertNull(read.subTrees
                .getFirst()
                .enterConditions
                .getFirst()
                .<StateTreeCommonConditions.CompareEnum.Data>getInstanceData()
                .right
                .value);
        assertEquals(written, StateTreeCodec.write(read), "a condition's value this build does not have: saved back");
    }

    @Test
    void aParametersIdIsKeptByTheFile() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        a.parameters.add("Speed", float.class);
        UUID root = data.rootParameters.entry("Value").id();
        UUID state = a.parameters.entry("Speed").id();
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        assertEquals(root, read.rootParameters.entry("Value").id());
        assertEquals(
                state,
                read.subTrees
                        .getFirst()
                        .children
                        .getFirst()
                        .parameters
                        .entry("Speed")
                        .id());
        StateTreePropertyBag overrides = new StateTreePropertyBag().add("Value", int.class);
        StateTreePropertyBag back = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(StateTreeCodec.writeOverrides(overrides), back);
        assertEquals(
                overrides.entry("Value").id(), back.entry("Value").id(), "a component's overrides keep theirs too");
    }

    @Test
    void aComponentsOverridesAreEachUnderItsParametersId() {
        StateTreePropertyBag overrides =
                new StateTreePropertyBag().add("Speed", float.class).add("Count", int.class);
        overrides.set("Speed", 2.5f);
        CompoundTag written = StateTreeCodec.writeOverrides(overrides);
        UUID speed = overrides.entry("Speed").id();
        assertEquals(
                Set.of(speed.toString(), overrides.entry("Count").id().toString()),
                written.getAllKeys(),
                "a key per parameter, its id — nothing a nested prefab patches by position");
        assertEquals("Speed", written.getCompound(speed.toString()).getString("name"));
        StateTreePropertyBag back = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(written, back);
        assertEquals(2.5f, back.get("Speed"));
        assertEquals(speed, back.entry("Speed").id());
        assertEquals(
                new CompoundTag(),
                StateTreeCodec.writeOverrides(new StateTreePropertyBag()),
                "none: an empty compound");
    }

    /**
     * An object or a component parameter's override is its reference (StateTreeComponent): written as the reference's own
     * form, so a copy of a prefab beside its original ({@code ESObject.copyWithNewIds}) re-points it as it does every
     * component's.
     */
    @Test
    void anObjectOrAComponentOverrideIsItsReferenceAndFollowsACopy() {
        UUID object = UUID.randomUUID();
        UUID holder = UUID.randomUUID();
        UUID component = UUID.randomUUID();
        CompoundTag part = new CompoundTag();
        part.putUUID("object", holder);
        part.putUUID("component", component);
        StateTreePropertyBag overrides =
                new StateTreePropertyBag().add("Thing", ESObjectRef.class).add("Part", ESComponentRef.class);
        overrides.set("Thing", ESObjectRef.deserialize(object.toString()));
        overrides.set("Part", ESComponentRef.deserialize(part));
        CompoundTag written = StateTreeCodec.writeOverrides(overrides);
        StateTreePropertyBag back = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(written, back);
        assertEquals(object, ((ESObjectRef) back.get("Thing")).target());
        assertEquals(holder, ((ESComponentRef) back.get("Part")).object());
        assertEquals(component, ((ESComponentRef) back.get("Part")).component());
        UUID newObject = UUID.randomUUID();
        UUID newHolder = UUID.randomUUID();
        StateTreePropertyBag copied = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(ESReferences.remap(written, Map.of(object, newObject, holder, newHolder)), copied);
        assertEquals(newObject, ((ESObjectRef) copied.get("Thing")).target(), "the object the copy has");
        assertEquals(newHolder, ((ESComponentRef) copied.get("Part")).object(), "the copy's object");
        assertEquals(component, ((ESComponentRef) copied.get("Part")).component(), "a component keeps its id");
    }

    @Test
    void aParameterOfAClassThisBuildDoesNotHaveIsWrittenBackAsTheFileHadIt() {
        StateTreePropertyBag bag = new StateTreePropertyBag().add("Value", int.class);
        String key = bag.entry("Value").id().toString();
        CompoundTag written = StateTreeCodec.writeOverrides(bag);
        CompoundTag entry = written.getCompound(key);
        // as a mod this build does not have wrote it: its class, a value of it
        entry.putString("type", "othermod.Missing");
        CompoundTag value = new CompoundTag();
        value.putString("anything", "kept");
        entry.put("value", value);
        StateTreePropertyBag read = new StateTreePropertyBag();
        StateTreeCodec.readOverrides(written, read);
        StateTreePropertyBag.Entry unread = read.entry("Value");
        assertEquals(StateTreePropertyType.of(Object.class), unread.type(), "an Object meanwhile");
        assertNull(unread.value());
        assertEquals(written, StateTreeCodec.writeOverrides(read), "written back as the file had it");
        read.rename("Value", "Renamed");
        CompoundTag renamed = StateTreeCodec.writeOverrides(read).getCompound(key);
        assertEquals("Renamed", renamed.getString("name"), "renamed meanwhile: under its new name");
        assertEquals("othermod.Missing", renamed.getString("type"));
        assertEquals(value, renamed.getCompound("value"));
        assertEquals(entry.getUUID("id"), renamed.getUUID("id"));
        StateTreeEditorOps.retypeParameter(read, "Renamed", StateTreePropertyType.of(float.class));
        assertEquals(
                float.class.getName(),
                StateTreeCodec.writeOverrides(read).getCompound(key).getString("type"),
                "given a type here: that type");
    }

    @Test
    void aTaskWhoseCompletionCannotBeChangedKeepsItsOwnWhateverTheFileSays() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a = data.subTrees.getFirst().children.getFirst();
        // the file says the opposite of each default: Debug Text's switch cannot be changed, Delay's can
        a.addTask(new StateTreeDebugTextTask()).getNode().consideredForCompletion = true;
        a.addTask(new StateTreeDelayTask()).getNode().consideredForCompletion = false;
        StateTreeEditorState readA = StateTreeCodec.read(StateTreeCodec.write(data))
                .subTrees
                .getFirst()
                .children
                .getFirst();
        assertFalse(
                ((StateTreeTaskBase) readA.tasks.get(0).getNode()).consideredForCompletion,
                "Debug Text: never, as Unreal's bCanEditConsideredForCompletion = false");
        assertFalse(
                ((StateTreeTaskBase) readA.tasks.get(1).getNode()).consideredForCompletion, "Delay: as the file says");
    }

    @Test
    void anEventTagReadsBackOnACopiedTransition() {
        StateTreeEditorData data = tree();
        StateTreeEditorState a1 =
                data.subTrees.getFirst().children.getFirst().children.getFirst();
        StateTreeEditorTransition onEvent = a1.addTransition(
                TransitionTrigger.ON_EVENT, GameplayTag.of("Test.StateTree.Clipboard"), TransitionType.SUCCEEDED, null);
        StateTreeCodec.EditorDataFragment copy =
                StateTreeCodec.readEditorDataText(StateTreeCodec.writeEditorData(List.of(), List.of(onEvent), List.of())
                        .toString());
        assertNotNull(copy);
        assertEquals(
                GameplayTag.of("Test.StateTree.Clipboard"), copy.transitions().getFirst().requiredEvent.tag);
    }
}
