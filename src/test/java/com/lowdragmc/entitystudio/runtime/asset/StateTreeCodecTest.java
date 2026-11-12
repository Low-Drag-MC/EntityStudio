package com.lowdragmc.entitystudio.runtime.asset;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeAnyEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompiler;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCompilerLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorPropertyBinding;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorValidation;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEvaluatorBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeExecutionContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeGameplayTagConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeInstanceData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeRunStatus;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchema;
import com.lowdragmc.entitystudio.core.statetree.StateTreeSchemas;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTaskBase;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTransitionResult;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownSchema;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponentSchema;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeDebugTextTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeMoveToTask;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeObjectConditions;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * <b>An {@code es_state_tree} file says the whole tree</b> ({@link StateTreeCodec}): every field of every state, transition and
 * node comes back as it was written, a node's and its data's saved fields (and only those), parameters with their values,
 * bindings, a type the reader does not know kept as it was — and the tree read back compiles and runs as the one written.
 */
class StateTreeCodecTest {

    enum Mode {
        FIRST,
        SECOND
    }

    /** What a struct field of a node's data saves as. */
    public static class Inner {
        @Configurable(name = "count")
        public int count;
    }

    /** A task with a saved setting, data of each kind a node keeps, and fields that are not saved. */
    public static class EveryKind extends StateTreeTaskBase {
        @Configurable(name = "setting")
        public int setting = 3;

        public int notSaved = 9;

        public static class Data {
            @Configurable(name = "number")
            public int number = 1;

            @Configurable(name = "ratio")
            public float ratio = 0.5f;

            @Configurable(name = "text")
            public String text = "a";

            @Configurable(name = "tag")
            public GameplayTag tag = GameplayTag.NONE;

            @Configurable(name = "mode")
            public Mode mode = Mode.FIRST;

            @Configurable(name = "numbers")
            public List<Integer> numbers = new ArrayList<>();

            @Configurable(name = "inner", subConfigurable = true)
            public Inner inner = new Inner();

            @Configurable(name = "input")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int input;

            public int notSaved = 7;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    /** A task that says what its input was when it was entered. */
    public static class Reporter extends StateTreeTaskBase {
        static final List<Integer> SEEN = new ArrayList<>();

        public static class Data {
            @Configurable(name = "value")
            @StateTreeProperty(StateTreeProperty.Usage.INPUT)
            public int value;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            SEEN.add(context.getInstanceData(this, Data.class).value);
            return StateTreeRunStatus.RUNNING;
        }
    }

    /**
     * A task whose properties are a bag (doc 52 §4.1): its layout is what "the asset it is made from" says now, which a test
     * changes between writing and reading — and which is put back after every test.
     */
    public static class BagTask extends StateTreeTaskBase {
        static final UUID COUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
        static final UUID NAME = UUID.fromString("00000000-0000-0000-0000-0000000000c2");

        @Nullable
        static StateTreePropertyBag layout = firstLayout();

        static StateTreePropertyBag firstLayout() {
            return new StateTreePropertyBag()
                    .add(COUNT, "Count", StateTreePropertyType.of(int.class), StateTreeProperty.Usage.INPUT)
                    .add(NAME, "Name", StateTreePropertyType.of(String.class), StateTreeProperty.Usage.PARAMETER);
        }

        @Override
        public Class<?> getInstanceDataType() {
            return StateTreePropertyBag.class;
        }

        @Override
        public StateTreePropertyBag getInstanceDataBag() {
            return layout;
        }
    }

    /** A schema whose owner is any object — to run a tree here, with no entity. */
    public static class AnyOwnerSchema extends StateTreeSchema {}

    /** An evaluator with a saved setting. */
    public static class Evaluator extends StateTreeEvaluatorBase {
        @Configurable(name = "knob")
        public int knob;
    }

    @BeforeAll
    static void setUp() {
        HeadlessAccessors.registerAll();
        StateTreeBuiltins.bootstrap();
        StateTreeNodeTypes.register("estest:every_kind", EveryKind.class, EveryKind::new);
        StateTreeNodeTypes.register("estest:reporter", Reporter.class, Reporter::new);
        StateTreeNodeTypes.register("estest:evaluator", Evaluator.class, Evaluator::new);
        StateTreeNodeTypes.register("estest:bag_task", BagTask.class, BagTask::new);
        StateTreeSchemas.register("estest:any_owner", AnyOwnerSchema.class, AnyOwnerSchema::new);
    }

    @AfterEach
    void putBackTheBagLayout() {
        BagTask.layout = BagTask.firstLayout();
    }

    /** A tree using every part of the file. */
    private static StateTreeEditorData everything() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeComponentSchema schema = new StateTreeComponentSchema();
        schema.ownerClass = LivingEntity.class.getName();
        schema.scheduledTickPolicy = StateTreeComponentSchema.ScheduledTickPolicy.DENIED;
        data.schema = schema;
        data.globalTasksCompletion = TasksCompletion.ALL;
        data.rootParameters.add("Count", int.class);
        data.rootParameters.set("Count", 5);
        data.rootParameters.add("Speed", float.class);
        data.rootParameters.set("Speed", 1.5f);
        data.rootParameters.add("Name", String.class);
        data.rootParameters.set("Name", "guard");
        data.rootParameters.add("Tag", GameplayTag.class);
        data.rootParameters.set("Tag", GameplayTag.of("Test.StateTree.Codec"));
        data.rootParameters.add("Mode", Mode.class);
        data.rootParameters.set("Mode", Mode.SECOND);
        data.rootParameters.add("Numbers", StateTreePropertyType.listOf(Integer.class));
        data.rootParameters.set("Numbers", new ArrayList<>(List.of(1, 2, 3)));
        data.rootParameters.add("Target", Entity.class);

        StateTreeEditorNode<EveryKind> global = data.addGlobalTask(new EveryKind());
        global.getNode().name = "Global";
        global.getNode().setting = 11;
        global.getNode().notSaved = 99;
        global.getNode().taskEnabled = false;
        global.getNode().consideredForCompletion = false;
        EveryKind.Data globalData = global.getInstanceData();
        globalData.number = 42;
        globalData.ratio = 0.25f;
        globalData.text = "hello";
        globalData.tag = GameplayTag.of("Test.StateTree.Codec.Data");
        globalData.mode = Mode.SECOND;
        globalData.numbers.addAll(List.of(4, 5));
        globalData.inner.count = 6;
        globalData.notSaved = 77;

        StateTreeEditorState root = data.addSubTree("Root");
        root.description = "the top";
        root.tag = GameplayTag.of("Test.StateTree.Codec.Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM;
        root.tasksCompletion = TasksCompletion.ALL;
        root.hasCustomTickRate = true;
        root.customTickRate = 0.5f;
        root.copyParameterBindingsOnTick = true;
        root.parameters.add("Local", double.class);
        root.parameters.set("Local", 2.5);
        root.checkPrerequisitesWhenActivatingChildDirectly = false;
        root.hasRequiredEventToEnter = true;
        root.requiredEventToEnter.tag = GameplayTag.of("Test.StateTree.Codec.Enter");
        root.requiredEventToEnter.payloadStruct = Inner.class;
        root.requiredEventToEnter.consumeEventOnSelect = false;
        root.weight = 2.0f;
        StateTreeEditorNode<CompareInt> condition =
                root.addEnterCondition(new CompareInt(ComparisonOperator.GREATER, true));
        condition.expressionIndent = 2;
        condition.expressionOperand = ExpressionOperand.OR;
        condition.getNode().evaluationMode = ConditionEvaluationMode.FORCED_TRUE;
        condition.<CompareInt.Data>getInstanceData().right = 8;
        StateTreeEditorNode<StateTreeCommonConsiderations.Constant> consideration =
                root.addConsideration(new StateTreeCommonConsiderations.Constant());
        consideration.<StateTreeCommonConsiderations.Constant.Data>getInstanceData().constant = 0.75f;
        consideration.expressionIndent = 1;
        consideration.expressionOperand = ExpressionOperand.MULTIPLY;
        StateTreeEditorNode<Evaluator> evaluator = data.addEvaluator(new Evaluator());
        evaluator.getNode().knob = 13;
        StateTreeEditorState a = root.addChildState("A");
        a.enabled = false;
        a.type = StateType.GROUP;
        // a rate set with its switch off: both kept, as Unreal's
        a.hasCustomTickRate = false;
        a.customTickRate = 0.25f;
        StateTreeEditorState b = root.addChildState("B");
        b.linkedSubtree = StateTreeStateLink.to(a);
        Reporter single = new Reporter();
        single.name = "Single";
        b.singleTask = new StateTreeEditorNode<>(single);
        StateTreeEditorState c = root.addChildState("C");
        c.type = StateType.LINKED_ASSET;
        c.linkedAsset = "estest:codec/linked";
        c.parameters.add("Shared", int.class).set("Shared", 3);
        c.parameters.add("Followed", int.class);
        c.parameterOverrides.add(c.parameters.entry("Shared").id());
        StateTreeEditorTransition transition = root.addTransition(
                TransitionTrigger.ON_EVENT, GameplayTag.of("Test.StateTree.Codec.Go"), TransitionType.GOTO_STATE, b);
        transition.priority = TransitionPriority.HIGH;
        transition.delayTransition = true;
        transition.delayDuration = 1.5f;
        transition.delayRandomVariance = 0.5f;
        transition.reactivateTargetState = ReactivateRule.FORCE_CHANGED;
        transition.transitionEnabled = false;
        transition.requiredEvent.consumeEventOnSelect = false;
        transition.addCondition(new CompareInt());
        root.addTransition(TransitionTrigger.ON_STATE_FAILED, TransitionType.SUCCEEDED);

        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Count"),
                PropertyBindingPath.parse(global.id, "input"));
        data.addPropertyBinding(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Count"),
                PropertyBindingPath.parse(global.id, "numbers[1]"),
                true));
        return data;
    }

    @Test
    void writingWhatWasReadWritesTheSameFile() {
        CompoundTag written = StateTreeCodec.write(everything());
        CompoundTag again = StateTreeCodec.write(StateTreeCodec.read(written));
        assertEquals(written, again);
    }

    @Test
    void everyFieldComesBack() {
        StateTreeEditorData original = everything();
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(original));

        StateTreeComponentSchema schema = assertInstanceOf(StateTreeComponentSchema.class, read.schema);
        assertSame(LivingEntity.class, schema.ownerClass());
        assertEquals(StateTreeComponentSchema.ScheduledTickPolicy.DENIED, schema.scheduledTickPolicy);
        assertEquals(TasksCompletion.ALL, read.globalTasksCompletion);
        assertEquals(original.rootParametersId, read.rootParametersId);

        EveryKind global = (EveryKind) read.globalTasks.get(0).getNode();
        assertEquals(original.globalTasks.get(0).id, read.globalTasks.get(0).id);
        assertEquals("Global", global.name);
        assertEquals(11, global.setting);
        assertEquals(9, global.notSaved, "a node field that is not @Configurable is the class's default");
        assertFalse(global.taskEnabled);
        assertFalse(global.consideredForCompletion);
        EveryKind.Data data = read.globalTasks.get(0).getInstanceData();
        assertEquals(42, data.number);
        assertEquals(0.25f, data.ratio);
        assertEquals("hello", data.text);
        assertEquals(GameplayTag.of("Test.StateTree.Codec.Data"), data.tag);
        assertEquals(Mode.SECOND, data.mode);
        assertEquals(List.of(4, 5), data.numbers);
        assertEquals(6, data.inner.count);
        assertEquals(7, data.notSaved, "a data field that is not @Configurable is the class's default");

        StateTreeEditorState originalRoot = original.subTrees.get(0);
        StateTreeEditorState root = read.subTrees.get(0);
        assertEquals(originalRoot.id, root.id);
        assertEquals(originalRoot.parametersId, root.parametersId);
        assertEquals("Root", root.name);
        assertEquals("the top", root.description);
        assertEquals(GameplayTag.of("Test.StateTree.Codec.Root"), root.tag);
        assertEquals(SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM, root.selectionBehavior);
        assertEquals(TasksCompletion.ALL, root.tasksCompletion);
        assertTrue(root.hasCustomTickRate);
        assertEquals(0.5f, root.customTickRate);
        assertTrue(root.copyParameterBindingsOnTick);
        assertEquals(2.5, root.parameters.get("Local"));
        assertFalse(root.checkPrerequisitesWhenActivatingChildDirectly);
        assertTrue(root.hasRequiredEventToEnter);
        assertEquals(GameplayTag.of("Test.StateTree.Codec.Enter"), root.requiredEventToEnter.tag);
        assertSame(Inner.class, root.requiredEventToEnter.payloadStruct);
        assertFalse(root.requiredEventToEnter.consumeEventOnSelect);
        assertEquals(2.0f, root.weight);

        StateTreeEditorNode<?> condition = root.enterConditions.get(0);
        CompareInt compare = (CompareInt) condition.getNode();
        assertEquals(ComparisonOperator.GREATER, compare.operator);
        assertTrue(compare.invert);
        assertEquals(ConditionEvaluationMode.FORCED_TRUE, compare.evaluationMode);
        assertEquals(8, condition.<CompareInt.Data>getInstanceData().right);
        assertEquals(2, condition.expressionIndent);
        assertEquals(ExpressionOperand.OR, condition.expressionOperand);

        StateTreeEditorNode<?> consideration = root.considerations.get(0);
        assertEquals(0.75f, consideration.<StateTreeCommonConsiderations.Constant.Data>getInstanceData().constant);
        assertEquals(1, consideration.expressionIndent);
        assertEquals(ExpressionOperand.MULTIPLY, consideration.expressionOperand);
        assertEquals(1, root.enterConditions.size(), "a consideration is not read back as anything else");
        assertEquals(13, ((Evaluator) read.evaluators.get(0).getNode()).knob);
        assertEquals(original.evaluators.get(0).id, read.evaluators.get(0).id);

        StateTreeEditorState a = root.children.get(0);
        StateTreeEditorState b = root.children.get(1);
        assertFalse(a.enabled);
        assertEquals(StateType.GROUP, a.type);
        assertFalse(a.hasCustomTickRate);
        assertEquals(0.25f, a.customTickRate, "the rate kept while its switch is off, as Unreal's");
        assertSame(root, a.parent(), "parents are set again after reading");
        assertSame(root, b.parent());
        assertEquals(TransitionType.GOTO_STATE, b.linkedSubtree.linkType);
        assertEquals(a.id, b.linkedSubtree.id);
        assertTrue(b.tasks.isEmpty());
        assertEquals("Single", b.singleTask.getNode().name);
        assertEquals(original.subTrees.get(0).children.get(1).singleTask.id, b.singleTask.id);
        StateTreeEditorState c = root.children.get(2);
        assertEquals(StateType.LINKED_ASSET, c.type);
        assertEquals("estest:codec/linked", c.linkedAsset, "the linked asset, by its reference");
        assertEquals(
                List.of(originalRoot.children.get(2).parameters.entry("Shared").id()),
                c.parameterOverrides,
                "the parameters it sets itself, by their ids");
        assertEquals(List.of(c.parameters.entry("Shared").id()), c.parameterOverrides, "which are its parameters' ids");
        assertEquals(3, c.parameters.get("Shared"));

        StateTreeEditorTransition transition = root.transitions.get(0);
        assertEquals(originalRoot.transitions.get(0).id, transition.id);
        assertEquals(TransitionTrigger.ON_EVENT, transition.trigger);
        assertEquals(GameplayTag.of("Test.StateTree.Codec.Go"), transition.requiredEvent.tag);
        assertFalse(transition.requiredEvent.consumeEventOnSelect);
        assertEquals(TransitionType.GOTO_STATE, transition.state.linkType);
        assertEquals(b.id, transition.state.id);
        assertEquals("B", transition.state.name);
        assertEquals(TransitionPriority.HIGH, transition.priority);
        assertTrue(transition.delayTransition);
        assertEquals(1.5f, transition.delayDuration);
        assertEquals(0.5f, transition.delayRandomVariance);
        assertEquals(ReactivateRule.FORCE_CHANGED, transition.reactivateTargetState);
        assertFalse(transition.transitionEnabled);
        assertInstanceOf(CompareInt.class, transition.conditions.get(0).getNode());
        StateTreeEditorTransition second = root.transitions.get(1);
        assertEquals(TransitionTrigger.ON_STATE_FAILED, second.trigger);
        assertEquals(TransitionType.SUCCEEDED, second.state.linkType);
        assertNull(second.state.id);

        assertEquals(original.bindings, read.bindings);
        assertTrue(read.bindings.get(1).output());
    }

    /**
     * {@code ue-linked-states-editor.md} §9: a Linked state copied — the clipboard is {@link StateTreeCodec#writeStates} —
     * keeps the parameters it sets itself: pasted into its own tree without its subtree, it still links that subtree and
     * keeps them; pasted into another tree, where that subtree is not, it has none, as Unreal's.
     */
    @Test
    void aLinkedStateCopiedKeepsWhatItSetsWhereItsSubtreeIsAndHasNoneElsewhere() {
        StateTreeEditorData data = new StateTreeEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        subtree.parameters.add("P", int.class).set("P", 10);
        StateTreeEditorState linked = root.addChildState("Linked");
        StateTreeEditorOps.setType(data, linked, StateType.LINKED);
        StateTreeEditorOps.setLinkedState(data, linked, StateTreeStateLink.to(subtree));
        UUID p = subtree.parameters.entry("P").id();
        StateTreeEditorOps.setParametersPropertyOverridden(data, linked, p, true);
        linked.parameters.set("P", 30);
        CompoundTag clipboard = StateTreeCodec.writeStates(List.of(linked), List.of());

        StateTreeCodec.StatesFragment pasted = StateTreeCodec.readStates(clipboard);
        StateTreeEditorOps.reidentify(pasted.states(), pasted.bindings());
        StateTreeEditorState copy = pasted.states().getFirst();
        root.children.add(copy);
        StateTreeEditorValidation.validate(data);
        assertTrue(!linked.id.equals(copy.id), "a state of its own");
        assertEquals(subtree.id, copy.linkedSubtree.id, "linking the subtree it linked");
        assertEquals(List.of(p), copy.parameterOverrides);
        assertEquals(30, copy.parameters.get("P"), "what it set itself kept");

        StateTreeEditorData other = new StateTreeEditorData();
        StateTreeCodec.StatesFragment elsewhere = StateTreeCodec.readStates(clipboard);
        StateTreeEditorOps.reidentify(elsewhere.states(), elsewhere.bindings());
        other.addSubTree("Root").children.add(elsewhere.states().getFirst());
        StateTreeEditorValidation.validate(other);
        assertEquals(0, elsewhere.states().getFirst().parameters.size(), "its subtree not there: none");
        assertTrue(elsewhere.states().getFirst().parameterOverrides.isEmpty());
    }

    @Test
    void parametersKeepTheirTypesAndValues() {
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(everything()));
        assertEquals(StateTreePropertyType.of(int.class), read.rootParameters.typeOf("Count"));
        assertEquals(5, read.rootParameters.get("Count"));
        assertEquals(1.5f, read.rootParameters.get("Speed"));
        assertEquals("guard", read.rootParameters.get("Name"));
        assertEquals(GameplayTag.of("Test.StateTree.Codec"), read.rootParameters.get("Tag"));
        assertEquals(Mode.SECOND, read.rootParameters.get("Mode"));
        assertEquals(StateTreePropertyType.listOf(Integer.class), read.rootParameters.typeOf("Numbers"));
        assertEquals(List.of(1, 2, 3), read.rootParameters.get("Numbers"));
        assertEquals(StateTreePropertyType.of(Entity.class), read.rootParameters.typeOf("Target"));
        assertNull(read.rootParameters.get("Target"), "an object reference has no value in a file");
    }

    @Test
    void anArrayParameterKeepsItsElements() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new AnyOwnerSchema();
        data.rootParameters.add("Weights", float[].class);
        data.rootParameters.set("Weights", new float[] {0.5f, 2f});
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        assertEquals(StateTreePropertyType.of(float[].class), read.rootParameters.typeOf("Weights"));
        assertArrayEquals(new float[] {0.5f, 2f}, (float[]) read.rootParameters.get("Weights"));
    }

    /** A node of a type this build does not have, as a file says it. */
    private static CompoundTag unknownNode(String type) {
        CompoundTag unknown = new CompoundTag();
        unknown.putUUID("id", UUID.randomUUID());
        unknown.putString("type", type);
        unknown.putString("name", "Theirs");
        CompoundTag unknownData = new CompoundTag();
        unknownData.putString("whatever", "kept");
        unknown.put("data", unknownData);
        return unknown;
    }

    private static ListTag listOf(CompoundTag... tags) {
        ListTag list = new ListTag();
        list.addAll(List.of(tags));
        return list;
    }

    /**
     * A tree that compiles, given node types this build does not have in every place a node goes — evaluators, global
     * tasks, a state's tasks, enter conditions and considerations, a transition's conditions — and a schema it does not
     * have: kept as they were, saved back the same, and refused by the compiler, which names each. Without them it
     * compiles.
     */
    @Test
    void aTypeThisBuildDoesNotHaveIsKeptAsItWasAndDoesNotCompile() {
        StateTreeEditorData runnable = runnableTree();
        runnable.subTrees
                .get(0)
                .children
                .get(0)
                .addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
        compile(StateTreeCodec.read(StateTreeCodec.write(runnable)));
        CompoundTag tag = StateTreeCodec.write(runnable);
        tag.put("evaluators", listOf(unknownNode("othermod:evaluator")));
        tag.put("globalTasks", listOf(unknownNode("othermod:global")));
        CompoundTag first =
                tag.getList("states", 10).getCompound(0).getList("children", 10).getCompound(0);
        first.put("tasks", listOf(unknownNode("othermod:task")));
        first.getList("enterConditions", 10).add(unknownNode("othermod:condition"));
        first.put("considerations", listOf(unknownNode("othermod:consideration")));
        first.getList("transitions", 10).getCompound(0).put("conditions", listOf(unknownNode("othermod:guard")));

        StateTreeEditorData read = StateTreeCodec.read(tag);
        StateTreeUnknownNode node = assertInstanceOf(
                StateTreeUnknownNode.class,
                read.subTrees.get(0).children.get(0).tasks.get(0).getNode());
        assertEquals("othermod:task", node.typeId());
        assertEquals(tag, StateTreeCodec.write(read), "written back as it was read");
        StateTreeCompilerLog nodeLog = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(nodeLog).compile(read));
        for (String id : List.of(
                "othermod:evaluator",
                "othermod:global",
                "othermod:task",
                "othermod:condition",
                "othermod:consideration",
                "othermod:guard")) {
            assertTrue(
                    nodeLog.toString().contains("The node type '" + id + "' is not registered (missing node)"),
                    id + ": " + nodeLog);
        }

        CompoundTag schema = new CompoundTag();
        schema.putString("type", "othermod:schema");
        CompoundTag schemaData = new CompoundTag();
        schemaData.putInt("knob", 4);
        schema.put("data", schemaData);
        CompoundTag theirSchema = StateTreeCodec.write(runnable);
        theirSchema.put("schema", schema);
        StateTreeEditorData readSchema = StateTreeCodec.read(theirSchema);
        StateTreeUnknownSchema unknownSchema = assertInstanceOf(StateTreeUnknownSchema.class, readSchema.schema);
        assertEquals("othermod:schema", unknownSchema.typeId());
        assertEquals(theirSchema, StateTreeCodec.write(readSchema), "written back as it was read");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(new StateTreeCompiler(log).compile(readSchema));
        assertTrue(log.toString().contains("The schema 'othermod:schema' is not registered"), log.toString());
    }

    /**
     * The kind of tree a payload holds, read off it without reading the tree — what the Linked Asset picker offers trees by:
     * the id a tree of that schema is written with; for a schema this build does not have, the id it was saved under; for
     * none, nothing.
     */
    @Test
    void aTreesKindIsReadOffItsPayloadAsItsSchemaIsWritten() {
        StateTreeEditorData data = runnableTree();
        CompoundTag payload = StateTreeCodec.write(data);
        assertEquals("estest:any_owner", StateTreeCodec.schemaTypeOf(payload));
        assertEquals("estest:any_owner", StateTreeCodec.schemaTypeOf(data.schema));
        payload.getCompound("schema").putString("type", "othermod:schema");
        assertEquals("othermod:schema", StateTreeCodec.schemaTypeOf(StateTreeCodec.read(payload).schema));
        data.schema = null;
        assertEquals("", StateTreeCodec.schemaTypeOf(StateTreeCodec.write(data)));
        assertEquals("", StateTreeCodec.schemaTypeOf((StateTreeSchema) null));
    }

    /** Root ⟨param Value 17⟩ → First ⟨enter: Value &lt; 10⟩, Second ⟨Reporter ← Value⟩. */
    private static StateTreeEditorData runnableTree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new AnyOwnerSchema();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", 17);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState first = root.addChildState("First");
        StateTreeEditorNode<CompareInt> never = first.addEnterCondition(new CompareInt(ComparisonOperator.LESS, false));
        never.<CompareInt.Data>getInstanceData().right = 10;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"), PropertyBindingPath.parse(never.id, "left"));
        StateTreeEditorState second = root.addChildState("Second");
        StateTreeEditorNode<Reporter> reporter = second.addTask(new Reporter());
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Value"),
                PropertyBindingPath.parse(reporter.id, "value"));
        return data;
    }

    /**
     * A class parameter keeps its class through a save; a class this build does not have — in a parameter or a node's
     * field — reads as nothing, and the rest of the tree still loads (Unreal's missing class reference is null).
     */
    @Test
    void aClassIsSavedAndOneThisBuildDoesNotHaveReadsAsNothing() {
        StateTreeEditorData data = runnableTree();
        data.rootParameters.add("Kind", Class.class);
        data.rootParameters.set("Kind", LivingEntity.class);
        StateTreeEditorNode<StateTreeObjectConditions.ClassIs> classIs =
                data.subTrees.get(0).children.get(1).addEnterCondition(new StateTreeObjectConditions.ClassIs());
        classIs.<StateTreeObjectConditions.ClassIs.Data>getInstanceData().type = LivingEntity.class;
        CompoundTag tag = StateTreeCodec.write(data);
        StateTreeEditorData read = StateTreeCodec.read(tag);
        assertSame(LivingEntity.class, read.rootParameters.get("Kind"), "a class parameter keeps its class");
        assertSame(
                LivingEntity.class,
                read.subTrees
                        .get(0)
                        .children
                        .get(1)
                        .enterConditions
                        .get(0)
                        .<StateTreeObjectConditions.ClassIs.Data>getInstanceData()
                        .type);

        String saved = tag.toString();
        CompoundTag missing = StateTreeCodec.write(data);
        missing.getCompound("parameters").getList("entries", 10).getCompound(1).putString("value", "othermod.Gone");
        missing.getList("states", 10)
                .getCompound(0)
                .getList("children", 10)
                .getCompound(1)
                .getList("enterConditions", 10)
                .getCompound(0)
                .getCompound("data")
                .putString("type", "othermod.Gone");
        StateTreeEditorData readMissing = StateTreeCodec.read(missing);
        assertNull(readMissing.rootParameters.get("Kind"), "a class this build does not have is nothing: " + saved);
        assertNull(readMissing
                .subTrees
                .get(0)
                .children
                .get(1)
                .enterConditions
                .get(0)
                .<StateTreeObjectConditions.ClassIs.Data>getInstanceData()
                .type);
        assertEquals(17, readMissing.rootParameters.get("Value"), "and the rest of the tree is there");
    }

    /**
     * A node's field that cannot be read — a damaged or hand-edited file, a place written as words — costs only what of
     * that node's saved fields could not be read, left at its default; the node, its own settings and the rest of the tree
     * are read.
     */
    @Test
    void aFieldThatCannotBeReadIsLeftAtItsDefault() {
        StateTreeEditorData data = runnableTree();
        StateTreeCommonConditions.CompareDistance condition =
                new StateTreeCommonConditions.CompareDistance(ComparisonOperator.GREATER, true);
        StateTreeEditorNode<StateTreeCommonConditions.CompareDistance> distance =
                data.subTrees.get(0).children.get(1).addEnterCondition(condition);
        distance.<StateTreeCommonConditions.CompareDistance.Data>getInstanceData().target = new Vec3(1, 2, 3);
        CompoundTag damaged = StateTreeCodec.write(data);
        damaged.getList("states", 10)
                .getCompound(0)
                .getList("children", 10)
                .getCompound(1)
                .getList("enterConditions", 10)
                .getCompound(0)
                .getCompound("data")
                .putString("target", "not a place");
        StateTreeEditorData read = StateTreeCodec.read(damaged);
        StateTreeEditorNode<?> readBack =
                read.subTrees.get(0).children.get(1).enterConditions.get(0);
        assertEquals(
                Vec3.ZERO,
                readBack.<StateTreeCommonConditions.CompareDistance.Data>getInstanceData().target,
                "the place that could not be read is at its default");
        StateTreeCommonConditions.CompareDistance node = (StateTreeCommonConditions.CompareDistance) readBack.getNode();
        assertEquals(ComparisonOperator.GREATER, node.operator, "the node's own fields are read");
        assertTrue(node.invert);
        assertEquals(17, read.rootParameters.get("Value"), "and the rest of the tree is there");
        assertEquals(
                List.of("First", "Second"),
                read.subTrees.get(0).children.stream().map(s -> s.name).toList());
    }

    @Test
    void aTreeReadBackRunsAsTheOneWritten() {
        StateTree tree = compile(StateTreeCodec.read(StateTreeCodec.write(runnableTree())));
        Reporter.SEEN.clear();
        StateTreeExecutionContext context =
                new StateTreeExecutionContext(new Object(), tree, new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, context.start());
        assertEquals(
                List.of("Root", "Second"),
                context.getActiveStateNames(),
                "17 is not less than 10: First's condition, bound to the parameter, still holds after reading");
        assertEquals(List.of(17), Reporter.SEEN, "the binding into the task still reaches it");
    }

    /**
     * Every built-in node with every saved field off its default comes back the same — Vec3, any-enum, class, filter, tag,
     * container, query and colour fields through their serializers; a field nothing saves (an object) is left out.
     */
    @Test
    void everyBuiltInNodeSavesItsFields() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new AnyOwnerSchema();
        StateTreeEditorState root = data.addSubTree("Root");

        StateTreeEditorNode<StateTreeDelayTask> delay = root.addTask(new StateTreeDelayTask());
        delay.<StateTreeDelayTask.Data>getInstanceData().duration = 2.5f;
        delay.<StateTreeDelayTask.Data>getInstanceData().randomDeviation = 0.5f;
        delay.<StateTreeDelayTask.Data>getInstanceData().runForever = true;

        StateTreeDebugTextTask debugText = new StateTreeDebugTextTask();
        debugText.text = "hello";
        debugText.textColor = 0xFF00FF00;
        debugText.fontScale = 2f;
        debugText.offset = new Vec3(1.5, 2.25, -3);
        StateTreeEditorNode<?> text = root.addTask(debugText);
        ((StateTreeDebugTextTask.Data) text.getInstanceData()).enabled = false;
        ((StateTreeDebugTextTask.Data) text.getInstanceData()).bindableText = "bound";

        StateTreeEditorNode<StateTreeMoveToTask> moveTo = root.addTask(new StateTreeMoveToTask());
        var move = moveTo.<StateTreeMoveToTask.Data>getInstanceData();
        move.destination = new Vec3(12_000_000.5, 70, -4_000_000.25);
        move.acceptableRadius = 1.5f;
        move.destinationMoveTolerance = 0.25f;
        move.filter = NavFilterName.of("estest:filter");
        move.allowStrafe = true;
        move.allowPartialPath = false;
        move.trackMovingGoal = false;
        move.requireNavigableEndLocation = false;
        move.projectGoalLocation = false;
        move.reachTestIncludesAgentRadius = false;
        move.reachTestIncludesGoalRadius = false;

        var compareEnum = root.addEnterCondition(new StateTreeCommonConditions.CompareEnum(true));
        compareEnum.<StateTreeCommonConditions.CompareEnum.Data>getInstanceData().right =
                StateTreeAnyEnum.of(Mode.SECOND);
        var distance =
                root.addEnterCondition(new StateTreeCommonConditions.CompareDistance(ComparisonOperator.GREATER, true));
        var distanceData = distance.<StateTreeCommonConditions.CompareDistance.Data>getInstanceData();
        distanceData.target = new Vec3(4, 5, 6);
        distanceData.distance = 7.5;
        var name = root.addEnterCondition(new StateTreeCommonConditions.CompareName(true));
        name.<StateTreeCommonConditions.CompareName.Data>getInstanceData().right = "Guard";
        var hasTags = new StateTreeGameplayTagConditions.HasTags();
        hasTags.matchType = StateTreeGameplayTagConditions.ContainerMatchType.ALL;
        hasTags.exactMatch = true;
        hasTags.invert = true;
        var tags = root.addEnterCondition(hasTags);
        tags.<StateTreeGameplayTagConditions.HasTags.Data>getInstanceData().otherContainer = GameplayTagContainer.of(
                GameplayTag.of("Test.StateTree.Codec.A"), GameplayTag.of("Test.StateTree.Codec.B"));
        var query = new StateTreeGameplayTagConditions.MatchesQuery();
        query.tagQuery =
                GameplayTagQuery.matchingAll(GameplayTagContainer.of(GameplayTag.of("Test.StateTree.Codec.A")));
        query.invert = true;
        root.addEnterCondition(query);
        var classIs = root.addEnterCondition(new StateTreeObjectConditions.ClassIs());
        classIs.<StateTreeObjectConditions.ClassIs.Data>getInstanceData().type = LivingEntity.class;
        classIs.getNode().invert = true;
        var matchesTag = new StateTreeGameplayTagConditions.MatchesTag();
        matchesTag.exactMatch = true;
        matchesTag.invert = true;
        root.addEnterCondition(matchesTag).<StateTreeGameplayTagConditions.MatchesTag.Data>getInstanceData().right =
                GameplayTag.of("Test.StateTree.Codec.B");
        var hasTag = new StateTreeGameplayTagConditions.HasTag();
        hasTag.exactMatch = true;
        var hasTagData = root.addEnterCondition(hasTag).<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData();
        hasTagData.tagContainer = GameplayTagContainer.of(GameplayTag.of("Test.StateTree.Codec.C"));
        hasTagData.tag = GameplayTag.of("Test.StateTree.Codec.D");
        var isValid = new StateTreeObjectConditions.IsValid();
        isValid.invert = true;
        root.addEnterCondition(isValid);
        var equals = new StateTreeObjectConditions.Equals();
        equals.invert = true;
        root.addEnterCondition(equals);
        root.addEnterCondition(new StateTreeCommonConditions.Random())
                .<StateTreeCommonConditions.Random.Data>getInstanceData()
                .threshold = 0.25f;
        root.addEnterCondition(new StateTreeCommonConditions.CompareFloat(ComparisonOperator.LESS, true))
                .<StateTreeCommonConditions.CompareFloat.Data>getInstanceData()
                .right = 2.5;
        root.addEnterCondition(new StateTreeCommonConditions.CompareBool(true))
                .<StateTreeCommonConditions.CompareBool.Data>getInstanceData()
                .right = true;

        CompoundTag written = StateTreeCodec.write(data);
        StateTreeEditorData read = StateTreeCodec.read(written);
        assertEquals(written, StateTreeCodec.write(read), "written back the same");
        CompoundTag textTag = written.getList("states", 10)
                .getCompound(0)
                .getList("tasks", 10)
                .getCompound(1);
        assertFalse(
                textTag.contains("completion"),
                "Debug Text's own not-for-completion is its default — not written: " + textTag);

        StateTreeEditorState back = read.subTrees.get(0);
        var delayBack = back.tasks.get(0).<StateTreeDelayTask.Data>getInstanceData();
        assertEquals(2.5f, delayBack.duration);
        assertEquals(0.5f, delayBack.randomDeviation);
        assertTrue(delayBack.runForever);
        var textBack = (StateTreeDebugTextTask) back.tasks.get(1).getNode();
        assertEquals("hello", textBack.text);
        assertEquals(0xFF00FF00, textBack.textColor);
        assertEquals(2f, textBack.fontScale);
        assertEquals(new Vec3(1.5, 2.25, -3), textBack.offset);
        assertFalse(textBack.consideredForCompletion, "Debug Text's own default kept: never what finishes its state");
        var textDataBack = (StateTreeDebugTextTask.Data) back.tasks.get(1).getInstanceData();
        assertFalse(textDataBack.enabled);
        assertEquals("bound", textDataBack.bindableText);
        var moveBack = back.tasks.get(2).<StateTreeMoveToTask.Data>getInstanceData();
        assertEquals(
                new Vec3(12_000_000.5, 70, -4_000_000.25),
                moveBack.destination,
                "a far place to the last bit — doubles");
        assertEquals(1.5f, moveBack.acceptableRadius);
        assertEquals(0.25f, moveBack.destinationMoveTolerance);
        assertEquals("estest:filter", moveBack.filter.id());
        assertTrue(moveBack.allowStrafe);
        assertFalse(moveBack.allowPartialPath
                || moveBack.trackMovingGoal
                || moveBack.requireNavigableEndLocation
                || moveBack.projectGoalLocation
                || moveBack.reachTestIncludesAgentRadius
                || moveBack.reachTestIncludesGoalRadius);
        List<StateTreeEditorNode<?>> conditions = back.enterConditions;
        assertEquals(
                Mode.SECOND,
                conditions.get(0).<StateTreeCommonConditions.CompareEnum.Data>getInstanceData().right.value);
        assertTrue(((StateTreeCommonConditions.CompareEnum) conditions.get(0).getNode()).invert);
        var distanceBack = conditions.get(1).<StateTreeCommonConditions.CompareDistance.Data>getInstanceData();
        assertEquals(new Vec3(4, 5, 6), distanceBack.target);
        assertEquals(7.5, distanceBack.distance);
        var distanceNode =
                (StateTreeCommonConditions.CompareDistance) conditions.get(1).getNode();
        assertEquals(ComparisonOperator.GREATER, distanceNode.operator);
        assertTrue(distanceNode.invert);
        assertEquals("Guard", conditions.get(2).<StateTreeCommonConditions.CompareName.Data>getInstanceData().right);
        assertTrue(((StateTreeCommonConditions.CompareName) conditions.get(2).getNode()).invert);
        var tagsBack =
                (StateTreeGameplayTagConditions.HasTags) conditions.get(3).getNode();
        assertEquals(StateTreeGameplayTagConditions.ContainerMatchType.ALL, tagsBack.matchType);
        assertTrue(tagsBack.exactMatch && tagsBack.invert);
        assertEquals(
                2,
                conditions
                        .get(3)
                        .<StateTreeGameplayTagConditions.HasTags.Data>getInstanceData()
                        .otherContainer
                        .size());
        var queryBack =
                (StateTreeGameplayTagConditions.MatchesQuery) conditions.get(4).getNode();
        assertEquals(query.tagQuery, queryBack.tagQuery);
        assertTrue(queryBack.invert);
        assertSame(
                LivingEntity.class, conditions.get(5).<StateTreeObjectConditions.ClassIs.Data>getInstanceData().type);
        assertTrue(((StateTreeObjectConditions.ClassIs) conditions.get(5).getNode()).invert);
        var matchesTagBack =
                (StateTreeGameplayTagConditions.MatchesTag) conditions.get(6).getNode();
        assertTrue(matchesTagBack.exactMatch && matchesTagBack.invert);
        assertEquals(
                GameplayTag.of("Test.StateTree.Codec.B"),
                conditions.get(6).<StateTreeGameplayTagConditions.MatchesTag.Data>getInstanceData().right);
        assertTrue(((StateTreeGameplayTagConditions.HasTag) conditions.get(7).getNode()).exactMatch);
        var hasTagBack = conditions.get(7).<StateTreeGameplayTagConditions.HasTag.Data>getInstanceData();
        assertTrue(hasTagBack.tagContainer.hasTagExact(GameplayTag.of("Test.StateTree.Codec.C")));
        assertEquals(GameplayTag.of("Test.StateTree.Codec.D"), hasTagBack.tag);
        assertTrue(((StateTreeObjectConditions.IsValid) conditions.get(8).getNode()).invert);
        assertTrue(((StateTreeObjectConditions.Equals) conditions.get(9).getNode()).invert);
        assertEquals(0.25f, conditions.get(10).<StateTreeCommonConditions.Random.Data>getInstanceData().threshold);
        var floatNode =
                (StateTreeCommonConditions.CompareFloat) conditions.get(11).getNode();
        assertEquals(ComparisonOperator.LESS, floatNode.operator);
        assertTrue(floatNode.invert);
        assertEquals(2.5, conditions.get(11).<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right);
        assertTrue(((StateTreeCommonConditions.CompareBool) conditions.get(12).getNode()).invert);
        assertTrue(conditions.get(12).<StateTreeCommonConditions.CompareBool.Data>getInstanceData().right);
    }

    @Test
    void everyBuiltInTypeIsRegistered() {
        for (String id : List.of(
                "es:delay",
                "es:debug_text",
                "es:move_to",
                "es:compare_int",
                "es:compare_float",
                "es:compare_bool",
                "es:compare_enum",
                "es:compare_distance",
                "es:compare_name",
                "es:random",
                "es:matches_tag",
                "es:has_tag",
                "es:has_tags",
                "es:matches_tag_query",
                "es:object_is_valid",
                "es:object_equals",
                "es:object_class_is",
                "es:constant")) {
            StateTreeNodeTypes.Type type = StateTreeNodeTypes.byId(id);
            assertNotNull(type, id);
            assertSame(type.nodeClass(), type.create().getClass(), id + " makes its own class");
        }
        assertSame(
                StateTreeComponentSchema.class,
                StateTreeSchemas.byId(StateTreeBuiltins.COMPONENT_SCHEMA)
                        .create()
                        .getClass());
    }

    // ---- a node whose properties are a bag ----

    /** Root ⟨a {@link BagTask}: Count 7 bound from the tree's Value, Name "guard"⟩, validated as the editor saves it. */
    private static StateTreeEditorData bagTree() {
        StateTreeEditorData data = new StateTreeEditorData();
        data.schema = new AnyOwnerSchema();
        data.rootParameters.add("Value", int.class);
        StateTreeEditorNode<BagTask> task = data.addSubTree("Root").addTask(new BagTask());
        StateTreePropertyBag bag = task.getInstanceData();
        bag.set("Count", 7);
        bag.set("Name", "guard");
        data.addPropertyBinding(data.rootParametersId, "Value", task.id, "Count");
        StateTreeEditorValidation.validate(data);
        return data;
    }

    private static StateTreePropertyBag bagOf(StateTreeEditorData data) {
        return data.subTrees.get(0).tasks.get(0).getInstanceData();
    }

    @Test
    void aBagNodesValuesAndItsBindingsIdsComeBack() {
        StateTreeEditorData data = bagTree();
        StateTreeEditorData read = StateTreeCodec.read(StateTreeCodec.write(data));
        StateTreePropertyBag bag = bagOf(read);
        assertEquals(7, bag.get("Count"));
        assertEquals("guard", bag.get("Name"));
        assertEquals(StateTreeProperty.Usage.INPUT, bag.entry("Count").usage(), "its usages are its layout's");
        StateTreeEditorPropertyBinding binding = read.bindings.get(0);
        assertEquals(BagTask.COUNT, binding.targetPath().segments().get(0).id());
        assertEquals(
                data.rootParameters.entry("Value").id(),
                binding.sourcePath().segments().get(0).id());
        assertEquals(StateTreeCodec.write(data), StateTreeCodec.write(read), "and it writes back the same");
    }

    @Test
    void aBagNodeReadAfterItsLayoutChangedTakesTheNewOne() {
        CompoundTag written = StateTreeCodec.write(bagTree());
        // what it is made from changed while the tree was closed: Count renamed, Name gone, Extra added
        BagTask.layout = new StateTreePropertyBag()
                .add(BagTask.COUNT, "Amount", StateTreePropertyType.of(int.class), StateTreeProperty.Usage.INPUT)
                .add(
                        UUID.randomUUID(),
                        "Extra",
                        StateTreePropertyType.of(float.class),
                        StateTreeProperty.Usage.PARAMETER);
        StateTreeEditorData read = StateTreeCodec.read(written);
        StateTreePropertyBag bag = bagOf(read);
        assertEquals(
                List.of("Amount", "Extra"),
                bag.entries().stream().map(StateTreePropertyBag.Entry::name).toList());
        assertEquals(7, bag.get("Amount"), "the value kept by its id");
        assertEquals(0.0f, bag.get("Extra"));
        StateTreeEditorValidation.validate(read);
        assertEquals("Amount", read.bindings.get(0).targetPath().toString(), "the binding follows the rename");
        compile(read);
    }

    @Test
    void aStateLinkInABagIsSavedAndReadBack() {
        UUID next = UUID.randomUUID();
        BagTask.layout = BagTask.firstLayout()
                .add(
                        next,
                        "Next",
                        StateTreePropertyType.of(StateTreeStateLink.class),
                        StateTreeProperty.Usage.PARAMETER);
        StateTreeEditorData data = bagTree();
        StateTreeEditorState root = data.subTrees.get(0);
        bagOf(data).set("Next", StateTreeStateLink.to(root));
        StateTreeStateLink read = (StateTreeStateLink)
                bagOf(StateTreeCodec.read(StateTreeCodec.write(data))).get("Next");
        assertEquals(TransitionType.GOTO_STATE, read.linkType);
        assertEquals(root.id, read.id);
        assertEquals("Root", read.name);
    }

    /** What a node made of an asset that cannot be read now saved: kept as it was, and written back so. */
    @Test
    void aBagWhoseLayoutCannotBeToldIsKeptAsSaved() {
        CompoundTag written = StateTreeCodec.write(bagTree());
        BagTask.layout = null;
        StateTreeEditorData read = StateTreeCodec.read(written);
        StateTreePropertyBag bag = bagOf(read);
        assertEquals(7, bag.get("Count"));
        assertEquals("guard", bag.get("Name"));
        StateTreeEditorValidation.validate(read);
        assertEquals(1, read.bindings.size(), "and what is bound into it");
        assertEquals(written, StateTreeCodec.write(read));
    }

    /** A path of two segments through a bag keeps its ids too: a rename made while the tree was closed is followed. */
    @Test
    void aRenameUnderAPathOfTwoSegmentsIsFollowed() {
        UUID position = UUID.randomUUID();
        BagTask.layout = BagTask.firstLayout()
                .add(position, "Pos", StateTreePropertyType.of(Vector3f.class), StateTreeProperty.Usage.PARAMETER);
        StateTreeEditorData data = bagTree();
        data.rootParameters.add("Height", float.class);
        data.addPropertyBinding(
                data.rootParametersId, "Height", data.subTrees.get(0).tasks.get(0).id, "Pos.y");
        StateTreeEditorValidation.validate(data);
        CompoundTag written = StateTreeCodec.write(data);
        BagTask.layout = BagTask.firstLayout()
                .add(position, "Position", StateTreePropertyType.of(Vector3f.class), StateTreeProperty.Usage.PARAMETER);
        StateTreeEditorData read = StateTreeCodec.read(written);
        StateTreeEditorValidation.validate(read);
        assertTrue(
                read.bindings.stream()
                        .anyMatch(binding -> binding.targetPath().toString().equals("Position.y")),
                "the binding into Pos.y follows: " + read.bindings);
    }

    private static StateTree compile(StateTreeEditorData data) {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTree tree = new StateTreeCompiler(log).compile(data);
        assertNotNull(tree, log.toString());
        return tree;
    }
}
