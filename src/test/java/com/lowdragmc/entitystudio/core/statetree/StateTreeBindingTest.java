package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.CondPrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.IntWrapper;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.OutputBindingsTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintAndReset;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueTNT;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueTT;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyCopy;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObject;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObjectRefs;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStruct;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StructWithEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestBodyEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code StateTreeBindingTest.cpp}, ported ({@code ue-test-suite.md} §3.4) — BD-03 with the property functions
 * ({@code StateTreePropertyFunctionTest}). Not ported yet: BD-05..BD-08 and the reference half of BD-12 need property
 * references; BD-11 needs struct references (which Unreal is deprecating). BD-02 and BD-04 are ported for the one kind of
 * object reference Java has.
 */
class StateTreeBindingTest extends StateTreeTestBase {

    // =====================================================================================================================
    // The binding compiler on its own (ue-test-suite.md "BD-H")
    // =====================================================================================================================

    /** One struct the bindings compiler is told about — Unreal's {@code FStateTreeBindableStructDesc} built by hand. */
    private static StateTreeBindableStructDesc desc(String name, Class<?> type, int contextIndex) {
        StateTreeDataHandle handle = contextIndex >= 0
                ? StateTreeDataHandle.of(StateTreeDataHandle.Source.CONTEXT, contextIndex)
                : StateTreeDataHandle.NONE;
        return new StateTreeBindableStructDesc(
                name, new StateTreePropertyAccess.ClassLayout(type), handle, UUID.randomUUID());
    }

    /** Unreal's {@code MakeBinding}. */
    private static StateTreeEditorPropertyBinding binding(
            StateTreeBindableStructDesc source,
            String sourcePath,
            StateTreeBindableStructDesc target,
            String targetPath) {
        return StateTreeEditorPropertyBinding.of(
                PropertyBindingPath.parse(source.id(), sourcePath), PropertyBindingPath.parse(target.id(), targetPath));
    }

    /** The copy loop of the BD-H tests: every copy of the batch, its source picked by the index of its handle. */
    private static boolean copyBatch(StateTreePropertyBindings bindings, int batch, Object[] sources, Object target) {
        boolean ok = true;
        for (StateTreePropertyBindings.Copy copy : bindings.batchCopies(batch)) {
            ok &= bindings.copyProperty(copy, sources[copy.sourceHandle().index()], target);
        }
        return ok;
    }

    /** BD-01 {@code System.StateTree.Binding.BindingsCompiler}. */
    @Test
    void bd01_bindingsCompiler() {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTreePropertyBindings bindings = new StateTreePropertyBindings();
        StateTreePropertyBindingCompiler compiler = new StateTreePropertyBindingCompiler(bindings, log);

        StateTreeBindableStructDesc sourceADesc = desc("SourceA", PropertyCopy.class, 0);
        StateTreeBindableStructDesc sourceBDesc = desc("SourceB", PropertyCopy.class, 1);
        StateTreeBindableStructDesc targetDesc = desc("Target", PropertyCopy.class, -1);
        int sourceAIndex = compiler.addSourceStruct(sourceADesc);
        int sourceBIndex = compiler.addSourceStruct(sourceBDesc);

        List<StateTreeEditorPropertyBinding> propertyBindings = new ArrayList<>();
        propertyBindings.add(binding(sourceBDesc, "item", targetDesc, "array[1]"));
        propertyBindings.add(binding(sourceADesc, "item.b", targetDesc, "array[1].b"));
        propertyBindings.add(binding(sourceADesc, "array", targetDesc, "array"));
        propertyBindings.add(binding(sourceBDesc, "item", targetDesc, "fixedArray[1]"));
        propertyBindings.add(binding(sourceADesc, "item.b", targetDesc, "fixedArray[1].b"));
        propertyBindings.add(binding(sourceADesc, "fixedArray", targetDesc, "fixedArray"));
        propertyBindings.add(binding(sourceBDesc, "item", targetDesc, "cArray[1]"));
        propertyBindings.add(binding(sourceADesc, "item.b", targetDesc, "cArray[1].b"));
        propertyBindings.add(binding(sourceADesc, "cArray", targetDesc, "cArray"));
        int copyBatchIndex = compiler.compileBatch(targetDesc, propertyBindings, false);
        assertTrue(copyBatchIndex >= 0, "CompileBatch should succeed: " + log);

        propertyBindings.clear();
        propertyBindings.add(binding(sourceADesc, "arrayOfFloat", targetDesc, "arrayOfDouble"));
        propertyBindings.add(binding(sourceADesc, "arrayOfDouble", targetDesc, "arrayOfFloat"));
        int copyBatchIndex2 = compiler.compileBatch(targetDesc, propertyBindings, false);
        assertTrue(copyBatchIndex2 >= 0, "CompileBatch 2 should succeed: " + log);

        assertTrue(bindings.resolvePaths(), "ResolvePaths should succeed");

        PropertyCopy sourceA = new PropertyCopy();
        sourceA.item.b = 123;
        sourceA.array.add(new PropertyStruct(1, 0));
        sourceA.array.add(new PropertyStruct(0, 2));
        int fixedArraySize = 4;
        for (int i = 0; i < fixedArraySize; i++) {
            sourceA.fixedArray.add(new PropertyStruct());
        }
        sourceA.fixedArray.get(0).a = 1;
        sourceA.fixedArray.get(1).b = 2;
        sourceA.cArray[0].a = 1;
        sourceA.cArray[0].b = 2;
        sourceA.arrayOfFloat.addAll(List.of(1.0f, 2.0f, 3.0f));
        sourceA.arrayOfDouble.addAll(List.of(11.0, 12.0));

        PropertyCopy sourceB = new PropertyCopy();
        sourceB.item.a = 41;
        sourceB.item.b = 42;
        for (int i = 0; i < fixedArraySize; i++) {
            sourceB.fixedArray.add(new PropertyStruct());
        }

        PropertyCopy target = new PropertyCopy();
        for (int i = 0; i < fixedArraySize; i++) {
            target.fixedArray.add(new PropertyStruct());
        }

        assertTrue(sourceAIndex < bindings.numBindableStructDescriptors());
        assertTrue(sourceBIndex < bindings.numBindableStructDescriptors());
        Object[] sourceViews = new Object[bindings.numBindableStructDescriptors()];
        sourceViews[sourceAIndex] = sourceA;
        sourceViews[sourceBIndex] = sourceB;

        // only the sort by target makes this pass: the whole array first, then an element, then a member of it
        assertTrue(copyBatch(bindings, copyBatchIndex, sourceViews, target), "CopyTo should succeed");

        assertEquals(sourceA.array.size(), target.array.size(), "Expect TargetArray to be copied from SourceA");
        assertEquals(sourceA.array.get(0).a, target.array.get(0).a);
        assertEquals(sourceA.array.get(0).b, target.array.get(0).b);
        assertEquals(sourceB.item.a, target.array.get(1).a, "Expect Target.Array[1].A copied from SourceB.Item.A");
        assertEquals(sourceA.item.b, target.array.get(1).b, "Expect Target.Array[1].B copied from SourceA.Item.B");

        assertEquals(sourceA.fixedArray.size(), target.fixedArray.size());
        assertEquals(sourceA.fixedArray.get(0).a, target.fixedArray.get(0).a);
        assertEquals(sourceA.fixedArray.get(0).b, target.fixedArray.get(0).b);
        assertEquals(sourceB.item.a, target.fixedArray.get(1).a);
        assertEquals(sourceA.item.b, target.fixedArray.get(1).b);
        assertEquals(fixedArraySize, target.fixedArray.size(), "Expect Target.FixedArray to not have changed size");

        assertEquals(sourceA.cArray[0].a, target.cArray[0].a);
        assertEquals(sourceA.cArray[0].b, target.cArray[0].b);
        assertEquals(sourceB.item.a, target.cArray[1].a);
        assertEquals(sourceA.item.b, target.cArray[1].b);

        // a copy is by value: the target's elements are not the source's
        assertTrue(target.array.get(0) != sourceA.array.get(0), "copied, not shared");

        assertTrue(bindings.resetObjects(copyBatchIndex, target), "ResetObjects should succeed");
        assertEquals(0, target.array.size(), "Expect Target dynamic array to be empty");
        assertEquals(
                fixedArraySize, target.fixedArray.size(), "Expect Target fixed size Array to not have changed size.");
        // Unreal counts the destroyed elements here; what can be seen in Java is that they are back to their defaults
        for (PropertyStruct element : target.fixedArray) {
            assertEquals(0, element.a, "fixed array element reset");
            assertEquals(0, element.b, "fixed array element reset");
        }
        assertEquals(0, target.cArray[0].a, "the array's elements reset");
        assertEquals(0, target.cArray[1].b, "the array's elements reset");
        assertEquals(3, target.cArray.length, "the array keeps its length");

        assertTrue(copyBatch(bindings, copyBatchIndex2, sourceViews, target), "CopyTo should succeed");
        assertEquals(
                List.of(1.0, 2.0, 3.0),
                target.arrayOfDouble,
                "Expect Target.ArrayOfDouble copied from SourceA.ArrayOfFloat");
        assertEquals(
                List.of(11.0f, 12.0f),
                target.arrayOfFloat,
                "Expect Target.ArrayOfFloat copied from SourceA.ArrayOfDouble");
    }

    /**
     * BD-02 {@code System.StateTree.Binding.BindingsCompilerWithObjectPtr}, for Java's one kind of object reference:
     * a reference is copied as the same object, into a value and into a list element, out of a list element, and a whole list
     * of them resizes the target.
     */
    @Test
    void bd02_bindingsCompilerWithObjectReferences() {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTreePropertyBindings bindings = new StateTreePropertyBindings();
        StateTreePropertyBindingCompiler compiler = new StateTreePropertyBindingCompiler(bindings, log);
        StateTreeBindableStructDesc sourceADesc = desc("SourceA", PropertyObjectRefs.class, 0);
        StateTreeBindableStructDesc targetDesc = desc("Target", PropertyObjectRefs.class, -1);
        int sourceAIndex = compiler.addSourceStruct(sourceADesc);

        int batch1 = compiler.compileBatch(
                targetDesc,
                List.of(binding(sourceADesc, "a", targetDesc, "a"), binding(sourceADesc, "a", targetDesc, "arrayA[1]")),
                false);
        int batch2 = compiler.compileBatch(
                targetDesc,
                List.of(
                        binding(sourceADesc, "arrayA[2]", targetDesc, "a"),
                        binding(sourceADesc, "arrayA[2]", targetDesc, "arrayA[1]")),
                false);
        int batch9 =
                compiler.compileBatch(targetDesc, List.of(binding(sourceADesc, "arrayA", targetDesc, "arrayA")), false);
        assertTrue(batch1 >= 0 && batch2 >= 0 && batch9 >= 0, "CompileBatch should succeed: " + log);
        assertTrue(bindings.resolvePaths(), "ResolvePaths should succeed");

        PropertyObject v = new PropertyObject("V");
        PropertyObject r = new PropertyObject("R");
        PropertyObjectRefs sourceA = new PropertyObjectRefs();
        sourceA.a = v;
        for (int i = 0; i < 4; i++) {
            sourceA.arrayA.add(null);
        }
        sourceA.arrayA.set(2, r);
        PropertyObjectRefs target = new PropertyObjectRefs();
        Object[] sourceViews = new Object[bindings.numBindableStructDescriptors()];
        sourceViews[sourceAIndex] = sourceA;

        resetTarget(target);
        assertTrue(copyBatch(bindings, batch1, sourceViews, target), "CopyTo should succeed");
        assertSame(v, target.a, "Expect A to be copied from SourceA.A");
        assertSame(v, target.arrayA.get(1), "Expect A[] to be copied from SourceA.A");

        resetTarget(target);
        assertTrue(copyBatch(bindings, batch2, sourceViews, target), "CopyTo should succeed");
        assertSame(r, target.a, "Expect A to be copied from SourceA.ArrayA");
        assertSame(r, target.arrayA.get(1), "Expect A[] to be copied from SourceA.ArrayA");

        for (int i = 0; i < 4; i++) {
            sourceA.arrayA.set(i, v);
        }
        resetTarget(target);
        assertTrue(copyBatch(bindings, batch9, sourceViews, target), "CopyTo should succeed");
        assertEquals(4, target.arrayA.size(), "the target list resized from 2 to 4");
        for (int i = 0; i < 4; i++) {
            assertSame(v, target.arrayA.get(i), "Expect A[] to be copied from SourceA.ArrayA");
        }
    }

    private static void resetTarget(PropertyObjectRefs target) {
        target.a = null;
        target.arrayA.clear();
        target.arrayA.add(null);
        target.arrayA.add(null);
    }

    /**
     * BD-04 {@code System.StateTree.Binding.CopyObjects}, for Java: an object and a class are copied as themselves, and copying
     * into one target leaves another alone. Unreal's soft references (by path) and its garbage collection have no Java
     * counterpart.
     */
    @Test
    void bd04_copyObjects() {
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        StateTreePropertyBindings bindings = new StateTreePropertyBindings();
        StateTreePropertyBindingCompiler compiler = new StateTreePropertyBindingCompiler(bindings, log);
        StateTreeBindableStructDesc sourceDesc = desc("Source", PropertyObjectRefs.class, 0);
        StateTreeBindableStructDesc targetADesc = desc("TargetA", PropertyObjectRefs.class, -1);
        StateTreeBindableStructDesc targetBDesc = desc("TargetB", PropertyObjectRefs.class, -1);
        int sourceIndex = compiler.addSourceStruct(sourceDesc);
        List<StateTreeEditorPropertyBinding> all = List.of(
                binding(sourceDesc, "a", targetADesc, "a"),
                binding(sourceDesc, "type", targetADesc, "type"),
                binding(sourceDesc, "a", targetBDesc, "arrayA[0]"),
                binding(sourceDesc, "type", targetBDesc, "type"));
        int batchA = compiler.compileBatch(targetADesc, all, false);
        int batchB = compiler.compileBatch(targetBDesc, all, false);
        assertTrue(batchA >= 0, "CompileBatchResultA should succeed");
        assertTrue(batchB >= 0, "CompileBatchResultB should succeed");
        assertEquals(2, bindings.batchCopies(batchA).size(), "each batch keeps its own target's bindings");
        assertEquals(2, bindings.batchCopies(batchB).size(), "each batch keeps its own target's bindings");
        assertTrue(bindings.resolvePaths());

        PropertyObjectRefs source = new PropertyObjectRefs();
        source.a = new PropertyObject("ObjectA");
        source.type = PropertyObject.class;
        Object[] sourceViews = new Object[bindings.numBindableStructDescriptors()];
        sourceViews[sourceIndex] = source;

        PropertyObjectRefs targetA = new PropertyObjectRefs();
        assertTrue(copyBatch(bindings, batchA, sourceViews, targetA), "CopyTo should succeed");
        assertSame(source.a, targetA.a);
        assertSame(source.type, targetA.type);

        targetA.a = null;
        PropertyObjectRefs targetB = new PropertyObjectRefs();
        targetB.arrayA.add(null);
        assertTrue(copyBatch(bindings, batchB, sourceViews, targetB), "CopyTo should succeed");
        assertSame(source.a, targetB.arrayA.get(0));
        assertSame(source.type, targetB.type);
        assertEquals(null, targetA.a, "Expect TargetA.Object == nullptr after copy of TargetB");

        // Unreal's last step: the source object gone, the copy still succeeds and copies the null
        source.a = null;
        PropertyObjectRefs targetC = new PropertyObjectRefs();
        targetC.a = new PropertyObject("stale");
        assertTrue(copyBatch(bindings, batchA, sourceViews, targetC), "CopyTo should succeed");
        assertEquals(null, targetC.a);
    }

    // =====================================================================================================================
    // Bindings in a running tree
    // =====================================================================================================================

    /** BD-09 {@code System.StateTree.Binding.MutableArray}. */
    @Test
    void bd09_mutableArray() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", -111);
        data.rootParameters.add("ArrayValue", StateTreePropertyType.listOf(Integer.class));
        data.rootParameters.set("ArrayValue", new ArrayList<>(List.of(-11, -22, -33, -44)));

        StateTreeEditorNode<PrintValue> globalTask = data.addGlobalTask(new PrintValue("Tree1GlobalTaskA"));
        globalTask.<PrintValueData>getInstanceData().value = -2;
        globalTask.<PrintValueData>getInstanceData().arrayValue = new ArrayList<>(List.of(-1, -2));
        data.addPropertyBinding(data.rootParametersId, "Value", globalTask.id, "value");
        data.addPropertyBinding(data.rootParametersId, "ArrayValue", globalTask.id, "arrayValue");

        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        StateTreeEditorState state = root.addChildState("Tree1StateA", StateType.STATE);
        StateTreeEditorTransition transition = state.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        transition.delayTransition = true;
        transition.delayDuration = 60.0f;

        StateTreeEditorNode<PrintAndReset> taskA = state.addTask(new PrintAndReset("Tree1StateATaskA"));
        taskA.<PrintValueData>getInstanceData().value = -2;
        taskA.<PrintValueData>getInstanceData().arrayValue = new ArrayList<>(List.of(-1, -2, -3, -4));
        taskA.getNode().resetValue = 22;
        taskA.getNode().resetArrayValue = List.of(200, 201, 202, 203, 204, 205);
        data.addPropertyBinding(data.rootParametersId, "Value", taskA.id, "value");
        data.addPropertyBinding(data.rootParametersId, "ArrayValue[3]", taskA.id, "arrayValue[3]");

        StateTreeEditorNode<PrintAndReset> taskB = state.addTask(new PrintAndReset("Tree1StateATaskB"));
        taskB.<PrintValueData>getInstanceData().value = -2;
        taskB.<PrintValueData>getInstanceData().arrayValue = new ArrayList<>(List.of(-1, -2, -3, -4));
        taskB.getNode().resetValue = 33;
        List<Integer> reset = new ArrayList<>();
        for (int i = 300; i <= 315; i++) {
            reset.add(i);
        }
        taskB.getNode().resetArrayValue = reset;
        data.addPropertyBinding(taskA.id, "value", taskB.id, "value");
        data.addPropertyBinding(taskA.id, "arrayValue[3]", taskB.id, "arrayValue[3]");

        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        StateTreePropertyBag parameters = tree.defaultParameters().copy();
        parameters.set("Value", 11);
        parameters.set("ArrayValue", new ArrayList<>(List.of(911, 922)));
        assertEquals(
                StateTreeRunStatus.RUNNING,
                exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withGlobalParameters(parameters)));
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "EnterState11")
                        .then("Tree1GlobalTaskA", "EnterState:{911, 922}")
                        .then("Tree1StateATaskA", "EnterState11")
                        .then("Tree1StateATaskA", "EnterState:{-1, -2, -3, -4}")
                        .then("Tree1StateATaskB", "EnterState22")
                        .then("Tree1StateATaskB", "EnterState:{-1, -2, -3, 203}"),
                "the whole list copied, an element past the source's end skipped, a task reading the one before it");
        exec.logClear();
        exec.stop();
    }

    /** BD-10 {@code System.StateTree.Binding.TransitionTaskWithBinding}. */
    @Test
    void bd10_transitionTaskWithBinding() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", -111);
        bindValue(data, data.addGlobalTask(new PrintValue("Tree1GlobalTaskA")));
        bindValue(data, data.addGlobalTask(new PrintValueTT("Tree1GlobalTaskB")));
        bindValue(data, data.addGlobalTask(new PrintValueTNT("Tree1GlobalTaskC")));
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        bindValue(data, root.addTask(new PrintValue("Tree1StateRootTaskA")));
        bindValue(data, root.addTask(new PrintValueTT("Tree1StateRootTaskB")));
        bindValue(data, root.addTask(new PrintValueTNT("Tree1StateRootTaskC")));
        StateTreeEditorState state = root.addChildState("Tree1StateA", StateType.STATE);
        StateTreeEditorTransition transition = state.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        transition.delayTransition = true;
        transition.delayDuration = 5.0f;
        bindValue(data, state.addTask(new PrintValue("Tree1StateATaskA")));
        bindValue(data, state.addTask(new PrintValueTT("Tree1StateATaskB")));
        bindValue(data, state.addTask(new PrintValueTNT("Tree1StateATaskC")));

        StateTree tree = compile(data);
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree, instanceData);
        assertTrue(exec.isValid());
        StateTreePropertyBag parameters = tree.defaultParameters().copy();
        parameters.set("Value", 99);
        assertEquals(
                StateTreeRunStatus.RUNNING,
                exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withGlobalParameters(parameters)));
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "EnterState99")
                        .then("Tree1GlobalTaskB", "EnterState99")
                        .then("Tree1GlobalTaskC", "EnterState99")
                        .then("Tree1StateRootTaskA", "EnterState99")
                        .then("Tree1StateRootTaskB", "EnterState99")
                        .then("Tree1StateRootTaskC", "EnterState99")
                        .then("Tree1StateATaskA", "EnterState99")
                        .then("Tree1StateATaskB", "EnterState99")
                        .then("Tree1StateATaskC", "EnterState99"),
                "Start should enter Global tasks");
        exec.logClear();

        // Unreal's SetGlobalParameters on the running storage
        StateTreePropertyBag running = instanceData.globalParameters();
        assertNotNull(running);
        running.set("Value", 88);

        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(1.0f));
        assertActive(exec, "Tree1StateRoot", "Tree1StateA");
        assertLog(
                exec,
                exec.expect("Tree1GlobalTaskA", "Tick88")
                        .then("Tree1GlobalTaskB", "Tick88")
                        .then("Tree1StateRootTaskA", "Tick88")
                        .then("Tree1StateRootTaskB", "Tick88")
                        .then("Tree1StateATaskA", "Tick88")
                        .then("Tree1StateATaskB", "Tick88")
                        .then("Tree1StateATaskC", "TriggerTransitions88")
                        .then("Tree1StateATaskB", "TriggerTransitions88")
                        .then("Tree1StateRootTaskC", "TriggerTransitions88")
                        .then("Tree1StateRootTaskB", "TriggerTransitions88")
                        .then("Tree1GlobalTaskC", "TriggerTransitions88")
                        .then("Tree1GlobalTaskB", "TriggerTransitions88"),
                "2nd Tick should tick tasks");
        // ours: only tasks that affect transitions are asked, as Unreal's TriggerTransitions
        for (String plain : new String[] {"Tree1GlobalTaskA", "Tree1StateRootTaskA", "Tree1StateATaskA"}) {
            assertNoLog(exec, exec.expect(plain, "TriggerTransitions88"), plain + " does not affect transitions");
        }
        exec.logClear();
        exec.stop();
    }

    private static void bindValue(StateTreeEditorData data, StateTreeEditorNode<? extends PrintValue> task) {
        task.<PrintValueData>getInstanceData().value = -2;
        data.addPropertyBinding(data.rootParametersId, "Value", task.id, "value");
    }

    /**
     * BD-12 {@code System.StateTree.Binding.Enum}, its binding half: enum parameters and a struct of enums copied into a
     * child state's parameters on enter. Java has one kind of enum where Unreal has four; an enum whose constants have
     * bodies (each its own class) stands in for the others.
     */
    @Test
    void bd12_enum() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Tree1StateRoot");
        StateTreeEditorState state1 = root.addChildState("Tree1State1", StateType.STATE);
        root.parameters.add("StructWithEnum", StructWithEnum.class);
        root.parameters.set("StructWithEnum", new StructWithEnum(TestEnum.B, TestBodyEnum.B));
        root.parameters.add("PlainEnum", TestEnum.class);
        root.parameters.set("PlainEnum", TestEnum.B);
        root.parameters.add("BodyEnum", TestBodyEnum.class);
        root.parameters.set("BodyEnum", TestBodyEnum.B);

        state1.parameters.add("StructWithEnum", StructWithEnum.class);
        state1.parameters.set("StructWithEnum", new StructWithEnum(TestEnum.C, TestBodyEnum.C));
        state1.parameters.add("PlainEnum", TestEnum.class);
        state1.parameters.set("PlainEnum", TestEnum.C);
        state1.parameters.add("BodyEnum", TestBodyEnum.class);
        state1.parameters.set("BodyEnum", TestBodyEnum.C);
        for (String name : new String[] {"StructWithEnum", "PlainEnum", "BodyEnum"}) {
            assertTrue(data.addPropertyBinding(root.parametersId, name, state1.parametersId, name));
        }

        StateTree tree = compile(data);
        int state1Handle = tree.stateHandleOf(state1.id);
        assertTrue(state1Handle > 0, "Invalid state");

        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree, instanceData);
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start(), "Start should complete with Running");
        assertEquals(1, instanceData.executionState().activeFrames().size(), "A single frame");
        StateTreeExecutionFrame frame =
                instanceData.executionState().activeFrames().get(0);
        int index = frame.activeStates().indexOfReverse(state1Handle);
        assertTrue(index >= 0, "State1 is active");
        StateTreePropertyBag parameters =
                frame.stateData.get(frame.activeStates().stateId(index)).parameters;
        assertNotNull(parameters, "Valid data view");

        StructWithEnum struct = (StructWithEnum) parameters.get("StructWithEnum");
        assertNotNull(struct);
        assertEquals(TestEnum.B, struct.plain, "StructWithEnum");
        assertEquals(TestBodyEnum.B, struct.withBody, "StructWithEnum");
        assertEquals(TestEnum.B, parameters.get("PlainEnum"));
        assertEquals(TestBodyEnum.B, parameters.get("BodyEnum"));
        exec.stop();
    }

    /** BD-13 {@code System.StateTree.Binding.OutputBinding}. */
    @Test
    void bd13_outputBinding() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int1Param", int.class);
        data.rootParameters.add("Int2Param", int.class);
        data.rootParameters.add("IntWrapperParam", IntWrapper.class);
        data.rootParameters.add("IntWrapperArrayParam", StateTreePropertyType.listOf(IntWrapper.class));

        StateTreeEditorNode<OutputBindingsTask> taskA = data.addGlobalTask(new OutputBindingsTask("Tree1GlobalTaskA"));
        OutputBindingsTask.Data taskAData = taskA.getInstanceData();
        taskAData.outputBool = true;
        taskAData.outputInt = 2;
        taskAData.outputIntWrapper = new IntWrapper(3);
        taskAData.outputIntWrapperArray =
                new ArrayList<>(List.of(new IntWrapper(4), new IntWrapper(5), new IntWrapper(6)));
        outputBinding(data, data.rootParametersId, "Int1Param", taskA.id, "outputBool");
        outputBinding(data, data.rootParametersId, "Int2Param", taskA.id, "outputInt");
        outputBinding(data, data.rootParametersId, "IntWrapperParam", taskA.id, "outputIntWrapper");
        outputBinding(data, data.rootParametersId, "IntWrapperArrayParam", taskA.id, "outputIntWrapperArray");
        data.addPropertyBinding(data.rootParametersId, "Int1Param", taskA.id, "inputIntA");
        data.addPropertyBinding(data.rootParametersId, "Int2Param", taskA.id, "inputIntB");
        data.addPropertyBinding(data.rootParametersId, "IntWrapperParam", taskA.id, "inputIntWrapper");
        data.addPropertyBinding(data.rootParametersId, "IntWrapperArrayParam", taskA.id, "inputIntWrapperArray");

        StateTreeEditorState root = data.addSubTree("Root");
        root.parameters.add("IntParam", int.class);
        StateTreeEditorNode<OutputBindingsTask> taskB = root.addTask(new OutputBindingsTask("Tree1RootTaskB"));
        OutputBindingsTask.Data taskBData = taskB.getInstanceData();
        taskBData.outputBool = true;
        taskBData.outputInt = 8;
        taskBData.outputIntWrapper = new IntWrapper(9);
        taskBData.outputIntWrapperArray =
                new ArrayList<>(List.of(new IntWrapper(10), new IntWrapper(11), new IntWrapper(12)));
        outputBinding(data, root.parametersId, "IntParam", taskB.id, "outputIntWrapperArray[1].value");
        data.addPropertyBinding(root.parametersId, "IntParam", taskB.id, "inputIntA");

        StateTree tree = compile(data);

        // the copies of each task's output batch, sorted by where they are on the task: Unreal checks its copy
        // types here
        StateTreeNodeBase compiledA = tree.node(tree.nodeIndexOf(taskA.id));
        List<StateTreePropertyBindings.Copy> copiesA = tree.bindings().batchCopies(compiledA.outputBindingsBatch);
        assertEquals(4, copiesA.size(), "TaskA should have 4 output bindings");
        assertEquals(StateTreePropertyAccess.CopyType.PROMOTE, copiesA.get(0).type(), "bool to int");
        assertEquals(StateTreePropertyAccess.CopyType.ASSIGN, copiesA.get(1).type(), "int to int");
        assertEquals(StateTreePropertyAccess.CopyType.STRUCT, copiesA.get(2).type(), "struct to struct");
        assertEquals(StateTreePropertyAccess.CopyType.LIST, copiesA.get(3).type(), "list to list");
        StateTreeNodeBase compiledB = tree.node(tree.nodeIndexOf(taskB.id));
        List<StateTreePropertyBindings.Copy> copiesB = tree.bindings().batchCopies(compiledB.outputBindingsBatch);
        assertEquals(1, copiesB.size(), "TaskB should have 1 output bindings");
        assertEquals(StateTreePropertyAccess.CopyType.ASSIGN, copiesB.get(0).type());

        OutputBindingsTask.Data[] seenA = new OutputBindingsTask.Data[1];
        OutputBindingsTask.Data[] seenB = new OutputBindingsTask.Data[1];
        ((OutputBindingsTask) compiledA).customTickFunc = d -> seenA[0] = d;
        ((OutputBindingsTask) compiledB).customTickFunc = d -> seenB[0] = d;

        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root");
        exec.logClear();
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(1.0f));
        assertActive(exec, "Root");
        assertNotNull(seenA[0]);
        assertEquals(1, seenA[0].inputIntA, "Task A pushed output values to parameters successfully.");
        assertEquals(2, seenA[0].inputIntB);
        assertEquals(3, seenA[0].inputIntWrapper.value);
        assertEquals(List.of(new IntWrapper(4), new IntWrapper(5), new IntWrapper(6)), seenA[0].inputIntWrapperArray);
        assertNotNull(seenB[0]);
        assertEquals(11, seenB[0].inputIntA, "Task B pushed output values to parameters successfully.");
        exec.logClear();
        exec.stop();
    }

    /**
     * Ours: a task whose Tick fails does not copy its outputs (Unreal's {@code TickTasks}; Enter alike,
     * {@code EnterState}), so a transition testing the bound parameter in the same tick still reads what Enter copied.
     * The tree is {@link #failingOutputTree}'s.
     */
    @Test
    void outputsOfAFailedTickAreNotCopied() {
        // the control: the transition does fire when its condition reads the value Enter copied
        {
            StateTreeEditorData data = failingOutputTree(true, 5);
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            exec.tick(0.1f);
            assertActive(exec, "Root", "B");
        }
        for (boolean failTick : new boolean[] {true, false}) {
            StateTreeEditorData data = failingOutputTree(failTick, 9);
            StateTreeInstanceData instanceData = new StateTreeInstanceData();
            TestContext exec = new TestContext(compile(data), instanceData);
            exec.start();
            assertEquals(5, instanceData.globalParameters().get("Int"), "Enter copied the output");
            exec.tick(0.1f);
            if (failTick) {
                // the condition read 5, so no transition to B: the failed state was reselected
                assertActive(exec, "Root", "A");
            } else {
                assertEquals(9, instanceData.globalParameters().get("Int"), "a running tick copies it");
            }
        }
    }

    /** Root (Int 0) → A ⟨task: out 5, Tick sets 9 (and fails)⟩ · T: OnStateFailed → B if Int == {@code right}, B. */
    private static StateTreeEditorData failingOutputTree(boolean failTick, int right) {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new StateTreeTestFixtures.StandNoTick("TaskB"));
        StateTreeEditorNode<OutputBindingsTask> task = a.addTask(new OutputBindingsTask("Task"));
        task.<OutputBindingsTask.Data>getInstanceData().outputInt = 5;
        task.getNode().shouldFailTick = failTick;
        task.getNode().customTickFunc = d -> d.outputInt = 9;
        outputBinding(data, data.rootParametersId, "Int", task.id, "outputInt");
        StateTreeEditorTransition t =
                a.addTransition(StateTreeTypes.TransitionTrigger.ON_STATE_FAILED, TransitionType.GOTO_STATE, b);
        StateTreeEditorNode<StateTreeCommonConditions.CompareInt> cond = t.addCondition(
                new StateTreeCommonConditions.CompareInt(StateTreeCommonConditions.ComparisonOperator.EQUAL, false));
        cond.<StateTreeCommonConditions.CompareInt.Data>getInstanceData().right = right;
        data.addPropertyBinding(data.rootParametersId, "Int", cond.id, "left");
        return data;
    }

    /** Unreal's {@code AddOutputBinding(SourcePath, TargetPath)}: the target is the node's Output property. */
    private static void outputBinding(
            StateTreeEditorData data, UUID sourceId, String sourcePath, UUID targetId, String targetPath) {
        data.addPropertyBinding(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(sourceId, sourcePath),
                PropertyBindingPath.parse(targetId, targetPath),
                true));
    }

    // ---- Linked → Subtree (doc 52 §4.19) ----

    /** Unreal's {@code State.Type = Linked; State.SetLinkedState(Subtree.GetLinkToState())}. */
    private static void link(StateTreeEditorData data, StateTreeEditorState state, StateTreeEditorState subtree) {
        state.type = StateType.LINKED;
        StateTreeEditorOps.setLinkedState(data, state, StateTreeStateLink.to(subtree));
    }

    /**
     * BD-14 {@code System.StateTree.Binding.SubtreeParameter}: the subtree's enter condition reads, while it is being
     * selected, the Linked state's parameters held for the selection — its overridden 30, not the subtree's 10 — and its task
     * reads them once entered.
     */
    @Test
    void bd14_subtreeParameter() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        subtreeA.parameters.add("SubtreeAInt", int.class).set("SubtreeAInt", 10);
        UUID subtreeAIntId = subtreeA.parameters.entry("SubtreeAInt").id();
        StateTreeEditorNode<CondPrintValue> conditionA = subtreeA.addEnterCondition(new CondPrintValue("ConditionA"));
        data.addPropertyBinding(subtreeA.parametersId, "SubtreeAInt", conditionA.id, "value");
        StateTreeEditorNode<PrintValue> taskA = subtreeA.addTask(new PrintValue("TaskA"));
        data.addPropertyBinding(subtreeA.parametersId, "SubtreeAInt", taskA.id, "value");
        StateTreeEditorState linkedState = root.addChildState("LinkedState");
        link(data, linkedState, subtreeA);
        StateTreeEditorOps.setParametersPropertyOverridden(data, linkedState, subtreeAIntId, true);
        linkedState.parameters.set("SubtreeAInt", 30);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "LinkedState", "SubtreeA");
        assertLog(
                exec,
                exec.expect("ConditionA", "TestCondition30"),
                "conditions read the Linked state's parameters from the selection's temporary data");
        assertLog(exec, exec.expect("TaskA", "EnterState30"), "tasks read them from the instance data");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code EnterState} and L.7 of {@code 52-research/ue-linked-states.md}: a Linked state
     * selected again as a new instance (Reselected State Creates New States) has its selection-time copy land in the
     * instance it replaces and starts from its defaults — what its subtree reads is right only because entering it copies
     * its parameter bindings again.
     */
    @Test
    void aLinkedStateMadeAgainCopiesItsParameterBindingsAsItIsEntered() {
        StateTreeEditorData data = newEditorData();
        ((StateTreeTestSupport.TestSchema) data.schema).rules =
                StateTreeTypes.SelectionRules.RESELECTED_STATE_CREATES_NEW_STATES;
        data.rootParameters.add("Seven", int.class).set("Seven", 7);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        subtree.parameters.add("P", int.class);
        StateTreeEditorNode<PrintValue> subTask = subtree.addTask(new PrintValue("SubTask"));
        data.addPropertyBinding(subtree.parametersId, "P", subTask.id, "value");
        StateTreeEditorState linked = root.addChildState("Linked");
        link(data, linked, subtree);
        data.addPropertyBinding(data.rootParametersId, "Seven", linked.parametersId, "P");
        linked.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, linked);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertLog(exec, exec.expect("SubTask", "EnterState7"), "a new Linked state: its selection's copy");
        exec.logClear();
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Linked", "Subtree");
        assertLog(
                exec,
                exec.expect("SubTask", "EnterState7"),
                "made again: the selection's copy went to the old instance — entering copied the bindings again");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — {@code CopyAllBindingsOnActiveInstances}: a Linked state's parameter bindings are copied
     * again before anything exits, so the subtree's tasks leave with what the Linked state reads now, not what it read when
     * it was selected.
     */
    @Test
    void aLinkedStatesParameterBindingsAreCopiedAgainBeforeItsSubtreeExits() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeTestFixtures.Stand counter = new StateTreeTestFixtures.Stand("Counter");
        counter.ticksToCompletion = 100;
        StateTreeEditorNode<StateTreeTestFixtures.Stand> counterNode = root.addTask(counter);
        StateTreeEditorState subtree = data.addSubTree("Subtree", StateType.SUBTREE);
        subtree.parameters.add("P", int.class);
        StateTreeEditorNode<PrintValue> subTask = subtree.addTask(new PrintValue("SubTask"));
        data.addPropertyBinding(subtree.parametersId, "P", subTask.id, "value");
        StateTreeEditorState linked = root.addChildState("Linked");
        link(data, linked, subtree);
        data.addPropertyBinding(counterNode.id, "currentTick", linked.parametersId, "P");
        StateTreeEditorState other = root.addChildState("Other");
        linked.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, other);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertLog(exec, exec.expect("SubTask", "EnterState0"), "selected with the counter at 0");
        exec.logClear();
        assertEquals(StateTreeRunStatus.RUNNING, exec.tick(0.1f));
        assertActive(exec, "Root", "Other");
        assertLog(exec, exec.expect("SubTask", "ExitState1"), "leaving: copied again, the counter at 1");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — the shape of LK-08's Linked half: what the Linked state's parameter binding
     * copies is what every state of its subtree reads — the subtree's root and a state below it, their enter conditions while
     * they are being selected and their tasks once entered.
     */
    @Test
    void aSubtreesStatesReadTheParametersItsLinkedStateIsBoundTo() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Seven", int.class).set("Seven", 7);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        subtreeA.parameters.add("SubtreeAInt", int.class).set("SubtreeAInt", 10);
        StateTreeEditorState childA = subtreeA.addChildState("ChildA");
        for (StateTreeEditorState reader : List.of(subtreeA, childA)) {
            StateTreeEditorNode<CondPrintValue> condition =
                    reader.addEnterCondition(new CondPrintValue(reader.name + "Condition"));
            data.addPropertyBinding(subtreeA.parametersId, "SubtreeAInt", condition.id, "value");
            StateTreeEditorNode<PrintValue> task = reader.addTask(new PrintValue(reader.name + "Task"));
            data.addPropertyBinding(subtreeA.parametersId, "SubtreeAInt", task.id, "value");
        }
        StateTreeEditorState linkedState = root.addChildState("LinkedState");
        link(data, linkedState, subtreeA);
        data.addPropertyBinding(data.rootParametersId, "Seven", linkedState.parametersId, "SubtreeAInt");

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "LinkedState", "SubtreeA", "ChildA");
        assertLog(
                exec,
                exec.expect("SubtreeACondition", "TestCondition7").then("ChildACondition", "TestCondition7"),
                "while selecting: the Linked state's parameters, its binding copied in");
        assertLog(exec, exec.expect("SubtreeATask", "EnterState7").then("ChildATask", "EnterState7"), "once entered");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — the frame of a linked subtree reads the global tasks' running data, not data of its own: a
     * global task whose value comes from a binding is read with the bound value from two subtrees down.
     */
    @Test
    void aLinkedSubtreeReadsTheGlobalTasksRunningData() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Ten", int.class).set("Ten", 10);
        StateTreeEditorNode<PrintValue> globalTask = data.addGlobalTask(new PrintValue("GlobalTask"));
        data.addPropertyBinding(data.rootParametersId, "Ten", globalTask.id, "value");
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        StateTreeEditorState subtreeB = data.addSubTree("SubtreeB", StateType.SUBTREE);
        conditionAndTask(data, globalTask, subtreeA, "ConditionA", "TaskA");
        conditionAndTask(data, globalTask, subtreeB, "ConditionB", "TaskB");
        link(data, root.addChildState("LinkedStateA"), subtreeA);
        link(data, subtreeA.addChildState("LinkedStateB"), subtreeB);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "LinkedStateA", "SubtreeA", "LinkedStateB", "SubtreeB");
        assertLog(
                exec,
                exec.expect("ConditionA", "TestCondition10").then("ConditionB", "TestCondition10"),
                "while selecting, the value bound in, not the global task's 0");
        assertLog(exec, exec.expect("TaskA", "EnterState10").then("TaskB", "EnterState10"), "once entered");
        exec.logClear();
        exec.stop();
    }

    /**
     * BD-16 {@code System.StateTree.Binding.GlobalParameter}: "root parameters" are each asset's own — read
     * from a linked subtree's frame in the tree that runs, and from a linked subtree's frame inside a linked asset, whose
     * root parameters are the Linked Asset state's.
     */
    @Test
    void bd16_globalParameter() {
        TestContext exec = new TestContext(bd16Tree(null), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(
                exec, "RootA", "LinkedStateB", "SubtreeB", "LinkedAssetStateC", "RootC", "LinkedStateD", "SubtreeD");
        assertLog(
                exec,
                exec.expect("ConditionA", "TestCondition10")
                        .then("ConditionB", "TestCondition10")
                        .then("ConditionC", "TestCondition20")
                        .then("ConditionD", "TestCondition20"),
                "Conditions should correctly update bindings from temporary data");
        assertLog(
                exec,
                exec.expect("TaskA", "EnterState10")
                        .then("TaskB", "EnterState10")
                        .then("TaskC", "EnterState20")
                        .then("TaskD", "EnterState20"),
                "Tasks should correctly update bindings from instance data");
        exec.logClear();
        exec.stop();
    }

    /**
     * Not one of Unreal's tests — BD-16 with the Linked Asset state giving the asset's parameter a value of its own: 30 is
     * the root parameter the asset's frame reads, and the linked subtree's frame inside it — not the asset's 20.
     */
    @Test
    void aLinkedAssetStatesOwnParameterValueIsTheRootParameterOfEveryFrameOfTheAsset() {
        TestContext exec = new TestContext(bd16Tree(30), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(
                exec, "RootA", "LinkedStateB", "SubtreeB", "LinkedAssetStateC", "RootC", "LinkedStateD", "SubtreeD");
        assertLog(
                exec,
                exec.expect("ConditionC", "TestCondition30").then("ConditionD", "TestCondition30"),
                "while selecting: the Linked Asset state's value");
        assertLog(exec, exec.expect("TaskC", "EnterState30").then("TaskD", "EnterState30"), "once entered");
        exec.logClear();
        exec.stop();
    }

    /** BD-16's two trees, the Linked Asset state giving the asset's parameter {@code linkedAssetValue} when there is one. */
    private static StateTree bd16Tree(Integer linkedAssetValue) {
        StateTreeTestSupport.TestAssets assets = new StateTreeTestSupport.TestAssets();
        StateTreeEditorData dataC = assets.adopt("tree_c", newEditorData());
        dataC.rootParameters.add("TreeCInt32", int.class).set("TreeCInt32", 20);
        StateTreeEditorState rootC = dataC.addSubTree("RootC");
        rootParameterConditionAndTask(dataC, rootC, "ConditionC", "TaskC", "TreeCInt32");
        StateTreeEditorState subtreeD = dataC.addSubTree("SubtreeD", StateType.SUBTREE);
        rootParameterConditionAndTask(dataC, subtreeD, "ConditionD", "TaskD", "TreeCInt32");
        link(dataC, rootC.addChildState("LinkedStateD"), subtreeD);
        assets.compile("tree_c", dataC);

        StateTreeEditorData dataA = assets.adopt("tree_a", newEditorData());
        dataA.rootParameters.add("TreeAInt32", int.class).set("TreeAInt32", 10);
        StateTreeEditorState rootA = dataA.addSubTree("RootA");
        rootParameterConditionAndTask(dataA, rootA, "ConditionA", "TaskA", "TreeAInt32");
        StateTreeEditorState subtreeB = dataA.addSubTree("SubtreeB", StateType.SUBTREE);
        rootParameterConditionAndTask(dataA, subtreeB, "ConditionB", "TaskB", "TreeAInt32");
        StateTreeEditorState linkedAssetStateC = subtreeB.addChildState("LinkedAssetStateC");
        linkedAssetStateC.type = StateType.LINKED_ASSET;
        StateTreeEditorOps.setLinkedStateAsset(dataA, linkedAssetStateC, "tree_c");
        if (linkedAssetValue != null) {
            StateTreeEditorOps.setParametersPropertyOverridden(
                    dataA,
                    linkedAssetStateC,
                    dataC.rootParameters.entry("TreeCInt32").id(),
                    true);
            linkedAssetStateC.parameters.set("TreeCInt32", linkedAssetValue);
        }
        link(dataA, rootA.addChildState("LinkedStateB"), subtreeB);
        return assets.compile("tree_a", dataA);
    }

    /** BD-16's {@code AddStateConditionAndTask}: a condition and a task on {@code state}, both reading a root parameter. */
    private static void rootParameterConditionAndTask(
            StateTreeEditorData data,
            StateTreeEditorState state,
            String conditionName,
            String taskName,
            String parameter) {
        StateTreeEditorNode<CondPrintValue> condition = state.addEnterCondition(new CondPrintValue(conditionName));
        data.addPropertyBinding(data.rootParametersId, parameter, condition.id, "value");
        StateTreeEditorNode<PrintValue> task = state.addTask(new PrintValue(taskName));
        data.addPropertyBinding(data.rootParametersId, parameter, task.id, "value");
    }

    /** Unreal's {@code AddStateConditionAndTask}: a condition and a task on {@code state}, both reading the global task's value. */
    private static void conditionAndTask(
            StateTreeEditorData data,
            StateTreeEditorNode<PrintValue> globalTask,
            StateTreeEditorState state,
            String conditionName,
            String taskName) {
        StateTreeEditorNode<CondPrintValue> condition = state.addEnterCondition(new CondPrintValue(conditionName));
        data.addPropertyBinding(globalTask, "value", condition, "value");
        StateTreeEditorNode<PrintValue> task = state.addTask(new PrintValue(taskName));
        data.addPropertyBinding(globalTask, "value", task, "value");
    }

    /**
     * BD-15 {@code System.StateTree.Binding.GlobalInstanceData}: from two nested linked subtrees' frames, a global task's
     * data — read by their conditions while those frames are still being selected, and by their tasks once entered.
     */
    @Test
    void bd15_globalInstanceData() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<PrintValue> globalTask = data.addGlobalTask(new PrintValue("GlobalTask"));
        globalTask.<PrintValueData>getInstanceData().value = 10;
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState subtreeA = data.addSubTree("SubtreeA", StateType.SUBTREE);
        StateTreeEditorState subtreeB = data.addSubTree("SubtreeB", StateType.SUBTREE);
        conditionAndTask(data, globalTask, root, "RootCondition", "RootTask");
        conditionAndTask(data, globalTask, subtreeA, "ConditionA", "TaskA");
        conditionAndTask(data, globalTask, subtreeB, "ConditionB", "TaskB");
        link(data, root.addChildState("LinkedStateA"), subtreeA);
        link(data, subtreeA.addChildState("LinkedStateB"), subtreeB);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertActive(exec, "Root", "LinkedStateA", "SubtreeA", "LinkedStateB", "SubtreeB");
        assertLog(
                exec,
                exec.expect("RootCondition", "TestCondition10")
                        .then("ConditionA", "TestCondition10")
                        .then("ConditionB", "TestCondition10"),
                "conditions read the global task's data while selecting");
        assertLog(
                exec,
                exec.expect("RootTask", "EnterState10")
                        .then("TaskA", "EnterState10")
                        .then("TaskB", "EnterState10"),
                "tasks read it once entered");
        exec.logClear();
        exec.stop();
    }
}
