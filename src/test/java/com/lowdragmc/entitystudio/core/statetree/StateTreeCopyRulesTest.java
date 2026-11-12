package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyObject;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStruct;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestEnum;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * <b>What is copied and what is shared</b> — ours, against Unreal's value semantics for instance data (a struct copy, so a
 * {@code TMap} / {@code TSet} / {@code TArray} is its own) and binding copies ({@code PropertyBindingBindingCollection.cpp}:
 * {@code CopyComplex} for containers, {@code CopyObject} writing null for a missing source, enums promoted to numbers), the
 * compiler's path update from values ({@code StateTreeCompiler.cpp:2931-2963}) and the editor's binding rules
 * ({@code AddOutputBinding}, {@code Includes}).
 */
class StateTreeCopyRulesTest extends StateTreeTestBase {

    /** A task whose data holds containers and references, with hooks to look at it. */
    static class Holder extends StateTreeTaskBase {
        Consumer<Data> onEnter;
        Consumer<Data> onTick;

        static class Data {
            public Map<String, Integer> seen = new HashMap<>();
            public Set<String> tags = new LinkedHashSet<>();
            public List<Integer> values = new ArrayList<>();

            @StateTreeProperty(fixedSize = true)
            public List<Integer> slots = new ArrayList<>(List.of(0, 0, 0));

            public Object target;
            public int number;
        }

        Holder() {}

        Holder(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (onEnter != null) {
                onEnter.accept(context.getInstanceData(this, Data.class));
            }
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            if (onTick != null) {
                onTick.accept(context.getInstanceData(this, Data.class));
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    @Test
    void mapsAndSetsInInstanceDataAreEachRunsOwn() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<Holder> holder = data.addSubTree("Root").addTask(new Holder("Holder"));
        List<Holder.Data> seen = new ArrayList<>();
        holder.getNode().onEnter = d -> {
            seen.add(d);
            d.seen.merge("enters", 1, Integer::sum);
            d.tags.add("entered");
            d.values.add(1);
        };
        StateTree tree = compile(data);
        new TestContext(tree, new StateTreeInstanceData()).start();
        new TestContext(tree, new StateTreeInstanceData()).start();
        assertEquals(2, seen.size());
        assertNotSame(seen.get(0).seen, seen.get(1).seen, "a map is copied, not shared between runs");
        assertNotSame(seen.get(0).tags, seen.get(1).tags, "a set too");
        assertNotSame(seen.get(0).values, seen.get(1).values, "a list too");
        assertEquals(Map.of("enters", 1), seen.get(1).seen, "the second run started from the defaults");
        assertEquals(Set.of("entered"), seen.get(1).tags);
        assertEquals(List.of(1), seen.get(1).values);
        assertTrue(holder.<Holder.Data>getInstanceData().seen.isEmpty(), "the editor's data is untouched");
        assertTrue(holder.<Holder.Data>getInstanceData().tags.isEmpty(), "its set too");
        assertTrue(holder.<Holder.Data>getInstanceData().values.isEmpty(), "and its list");
    }

    @Test
    void sortedSetsQueuesAndEnumSetsAreCopiedOfTheirOwnClassWithTheirOrder() {
        TreeSet<String> reversed = new TreeSet<>(Comparator.reverseOrder());
        reversed.addAll(List.of("a", "c", "b"));
        PriorityQueue<Integer> queue = new PriorityQueue<>(Comparator.reverseOrder());
        queue.addAll(List.of(1, 3, 2));
        ConcurrentSkipListSet<String> skipping = new ConcurrentSkipListSet<>(Comparator.reverseOrder());
        skipping.addAll(List.of("x", "z", "y"));
        EnumSet<TimeUnit> units = EnumSet.of(TimeUnit.SECONDS, TimeUnit.MINUTES);
        for (Object original : List.of(reversed, queue, skipping, units)) {
            Object copy = StateTreeStructs.copyValue(original);
            assertNotSame(original, copy, original.getClass().getSimpleName() + ": a copy");
            assertSame(
                    original.getClass(), copy.getClass(), original.getClass().getSimpleName() + ": of its own class");
        }
        TreeSet<?> reversedCopy = (TreeSet<?>) StateTreeStructs.copyValue(reversed);
        assertEquals(List.of("c", "b", "a"), List.copyOf(reversedCopy), "its comparator with it");
        PriorityQueue<?> queueCopy = (PriorityQueue<?>) StateTreeStructs.copyValue(queue);
        assertEquals(3, queueCopy.peek(), "the queue's order too");
        assertEquals(
                List.of("z", "y", "x"), List.copyOf((ConcurrentSkipListSet<?>) StateTreeStructs.copyValue(skipping)));
        assertEquals(units, StateTreeStructs.copyValue(units));
    }

    @Test
    void aBoundMapIsCopiedNotShared() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<Holder> source = root.addTask(new Holder("Source"));
        source.<Holder.Data>getInstanceData().seen.put("from source", 1);
        StateTreeEditorNode<Holder> target = root.addChildState("A").addTask(new Holder("Target"));
        data.addPropertyBinding(source, "seen", target, "seen");
        List<Holder.Data> sources = new ArrayList<>();
        List<Holder.Data> targets = new ArrayList<>();
        source.getNode().onEnter = sources::add;
        target.getNode().onEnter = d -> {
            targets.add(d);
            d.seen.put("by target", 2);
        };
        new TestContext(compile(data), new StateTreeInstanceData()).start();
        assertEquals(Map.of("from source", 1), sources.get(0).seen, "the target's change does not reach the source");
        assertEquals(Map.of("from source", 1, "by target", 2), targets.get(0).seen);
    }

    @Test
    void aMissingObjectSourceCopiesNullAndAMissingNumberIsSkipped() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<Holder> source = root.addTask(new Holder("Source"));
        PropertyObject first = new PropertyObject("first");
        // the element must exist in the editor's value: the compiler resolves the path against it, as Unreal's does
        source.<Holder.Data>getInstanceData().values.add(7);
        StateTreeEditorNode<ObjectsTask> objects = root.addTask(new ObjectsTask("Objects"));
        objects.<ObjectsTask.Data>getInstanceData().targets.add(first);
        StateTreeEditorNode<Holder> target = root.addChildState("A").addTask(new Holder("Target"));
        data.addPropertyBinding(objects, "targets[0]", target, "target");
        data.addPropertyBinding(source, "values[0]", target, "number");
        List<Holder.Data> targets = new ArrayList<>();
        target.getNode().onTick = targets::add;
        objects.getNode().onTick = d -> d.targets.clear();
        source.getNode().onTick = d -> d.values.clear();
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        exec.tick(0.1f);
        Holder.Data last = targets.get(targets.size() - 1);
        assertNull(last.target, "Unreal's CopyObject writes null when the way to the source is gone");
        assertEquals(7, last.number, "a number with no source is left as it was");
    }

    /** A task holding a list of object references. */
    static class ObjectsTask extends StateTreeTaskBase {
        Consumer<Data> onTick;

        static class Data {
            public List<Object> targets = new ArrayList<>();
        }

        ObjectsTask() {}

        ObjectsTask(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            if (onTick != null) {
                onTick.accept(context.getInstanceData(this, Data.class));
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    @Test
    void anEnumBindsToANumberAsItsOrdinal() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Mode", TestEnum.class);
        data.rootParameters.set("Mode", TestEnum.C);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addTask(new StandNoTick("TaskA"));
        StateTreeEditorNode<CompareInt> cond = a.addEnterCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        cond.<CompareInt.Data>getInstanceData().right = 2;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Mode"), PropertyBindingPath.parse(cond.id, "left"));
        root.addChildState("B").addTask(new StandNoTick("TaskB"));
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "A");
    }

    /** A list class without a no-argument constructor — what a game's own list types often are. */
    static final class Names extends ArrayList<String> {
        Names(List<String> names) {
            super(names);
        }
    }

    /** A task whose data holds such a list. */
    static class NamesTask extends StateTreeTaskBase {
        static class Data {
            public Names names = new Names(List.of("a"));
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    @Test
    void aClassTheCopyCannotMakeIsACompileErrorUntilACopierIsRegistered() {
        StateTreeEditorData data = newEditorData();
        data.addSubTree("Root").addTask(new NamesTask());
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log), "Names cannot be made empty and filled: no constructor for it");
        assertTrue(log.toString().contains("register a copier"), log.toString());

        StateTreeStructs.registerCopier(Names.class, names -> new Names(new ArrayList<>(names)));
        StateTree tree = compile(data);
        NamesTask.Data defaults = (NamesTask.Data) tree.defaultInstanceData[
                tree.nodeIndexOf(data.subTrees.get(0).tasks.get(0).id)];
        assertEquals(List.of("a"), defaults.names);
        assertNotSame(data.subTrees.get(0).tasks.get(0).<NamesTask.Data>getInstanceData().names, defaults.names);
    }

    @Test
    void anUnmodifiableListTargetIsReplacedNotThrownAt() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Values", StateTreePropertyType.listOf(Integer.class));
        data.rootParameters.set("Values", new ArrayList<>(List.of(4, 5)));
        StateTreeEditorNode<Holder> target = data.addSubTree("Root").addTask(new Holder("Target"));
        target.<Holder.Data>getInstanceData().values = List.of();
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Values"),
                PropertyBindingPath.parse(target.id, "values"));
        List<List<Integer>> ticked = new ArrayList<>();
        // the copies a tree makes are modifiable; a task can still put an unmodifiable list in its own data
        target.getNode().onEnter = d -> d.values = List.of(9);
        target.getNode().onTick = d -> ticked.add(d.values);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        assertEquals(List.of(4, 5), ticked.get(0), "the binding before Tick filled it");
        ticked.get(0).add(6);
        assertEquals(List.of(4, 5, 6), ticked.get(0), "and the list it got can change");
    }

    @Test
    void aFixedSizeListIsFilledInPlace() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Values", StateTreePropertyType.listOf(Integer.class));
        data.rootParameters.set("Values", new ArrayList<>(List.of(4, 5)));
        StateTreeEditorNode<Holder> target = data.addSubTree("Root").addTask(new Holder("Target"));
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Values"),
                PropertyBindingPath.parse(target.id, "slots"));
        // a list that cannot grow or shrink, as Arrays.asList or a game's NonNullList
        List<Integer> fixed = Arrays.asList(0, 0, 0);
        List<List<Integer>> ticked = new ArrayList<>();
        target.getNode().onEnter = d -> d.slots = fixed;
        target.getNode().onTick = d -> ticked.add(d.slots);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        assertSame(fixed, ticked.get(0), "filled element by element, Unreal's CopyFixedArray — not replaced");
        assertEquals(List.of(4, 5, 0), fixed, "the shorter length copied, the length kept");
    }

    @Test
    void oneOutputCanBeBoundToSeveralPlaces() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("First", int.class);
        StateTreeEditorState root = data.addSubTree("Root");
        root.parameters.add("Second", int.class);
        StateTreeEditorNode<StateTreeTestFixtures.OutputBindingsTask> task =
                root.addTask(new StateTreeTestFixtures.OutputBindingsTask("Task"));
        task.<StateTreeTestFixtures.OutputBindingsTask.Data>getInstanceData().outputInt = 42;
        data.addPropertyBinding(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "First"),
                PropertyBindingPath.parse(task.id, "outputInt"),
                true));
        data.addPropertyBinding(new StateTreeEditorPropertyBinding(
                PropertyBindingPath.parse(root.parametersId, "Second"),
                PropertyBindingPath.parse(task.id, "outputInt"),
                true));
        assertEquals(2, data.bindings.size(), "the second output binding did not replace the first");
        StateTreeInstanceData instanceData = new StateTreeInstanceData();
        TestContext exec = new TestContext(compile(data), instanceData);
        exec.start();
        assertEquals(42, instanceData.globalParameters().get("First"));
        StateTreeExecutionFrame frame =
                instanceData.executionState().activeFrames().get(0);
        assertEquals(
                42,
                frame.stateData.get(frame.activeStates().stateId(0)).parameters.get("Second"));
    }

    @Test
    void removingABindingToAListRemovesTheBindingsToItsElements() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<Holder> source = data.addSubTree("Root").addTask(new Holder("Source"));
        StateTreeEditorNode<Holder> target =
                data.subTrees.get(0).addChildState("A").addTask(new Holder("Target"));
        data.addPropertyBinding(source, "values", target, "values");
        data.addPropertyBinding(source, "number", target, "values[1]");
        data.addPropertyBinding(source, "number", target, "number");
        data.removePropertyBinding(PropertyBindingPath.parse(target.id, "values"));
        assertEquals(1, data.bindings.size());
        assertEquals("number", data.bindings.get(0).targetPath().toString());
    }

    @Test
    void aBindingThroughAnObjectFieldResolvesInTheClassOfItsValue() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 31);
        StateTreeEditorNode<Holder> target = data.addSubTree("Root").addTask(new Holder("Target"));
        target.<Holder.Data>getInstanceData().target = new PropertyStruct();
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"),
                PropertyBindingPath.parse(target.id, "target.b"));
        List<Holder.Data> seen = new ArrayList<>();
        target.getNode().onEnter = seen::add;
        StateTree tree = compile(data);
        new TestContext(tree, new StateTreeInstanceData()).start();
        assertEquals(31, ((PropertyStruct) seen.get(0).target).b, "declared Object, holding a PropertyStruct");

        // and a source path through such a field
        StateTreeEditorData fromObject = newEditorData();
        StateTreeEditorState root = fromObject.addSubTree("Root");
        StateTreeEditorNode<Holder> source = root.addTask(new Holder("Source"));
        source.<Holder.Data>getInstanceData().target = new PropertyStruct(0, 23);
        StateTreeEditorNode<Holder> reader = root.addChildState("A").addTask(new Holder("Reader"));
        fromObject.addPropertyBinding(source, "target.b", reader, "number");
        List<Holder.Data> read = new ArrayList<>();
        reader.getNode().onEnter = read::add;
        new TestContext(compile(fromObject), new StateTreeInstanceData()).start();
        assertEquals(23, read.get(0).number);

        StateTreeEditorData noValue = newEditorData();
        StateTreeEditorNode<Holder> empty = noValue.addSubTree("Root").addTask(new Holder("Target"));
        noValue.addPropertyBinding(
                PropertyBindingPath.parse(noValue.rootParametersId, "Int"),
                PropertyBindingPath.parse(empty.id, "target.b"));
        noValue.rootParameters.add("Int", int.class);
        assertNull(tryCompile(noValue, new StateTreeCompilerLog()), "with nothing in the field, Object has no b");
    }

    @Test
    void theCompiledTreeDoesNotFollowLaterEditsOfTheEditorsParameters() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 3);
        StateTreeEditorNode<Holder> target = data.addSubTree("Root").addTask(new Holder("Target"));
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"),
                PropertyBindingPath.parse(target.id, "number"));
        List<Holder.Data> seen = new ArrayList<>();
        target.getNode().onEnter = seen::add;
        StateTreeEditorState root = data.subTrees.get(0);
        root.parameters.add("Own", int.class);
        root.parameters.set("Own", 4);
        StateTreeEditorNode<Holder> second = root.addChildState("A").addTask(new Holder("Second"));
        data.addPropertyBinding(
                PropertyBindingPath.parse(root.parametersId, "Own"), PropertyBindingPath.parse(second.id, "number"));
        second.getNode().onEnter = seen::add;
        StateTree tree = compile(data);
        data.rootParameters.remove("Int");
        data.rootParameters.add("Int", String.class);
        root.parameters.remove("Own");
        root.parameters.add("Own", String.class);
        assertTrue(tree.link(StateTreeLog.DEFAULT), "re-linking resolves against the tree's own parameters");
        new TestContext(tree, new StateTreeInstanceData()).start();
        assertEquals(3, seen.get(0).number);
        assertEquals(4, seen.get(1).number);
        assertSame(Integer.class, tree.defaultParameters().get("Int").getClass());
    }

    /** An immutable value — what a game's position or vector class is: not an object reference. */
    record Spot(int x, int y) {}

    /** A class registered as an object type — what an entity is. */
    static final class Mob {}

    /** A class with a field named like {@link PropertyStruct}'s — another class at run time than the path was made for. */
    static final class OtherWithB {
        public int b;
    }

    /** A task with value, object and Object fields to bind into. */
    static class Targets extends StateTreeTaskBase {
        Consumer<Data> onEnter;
        Consumer<Data> onTick;

        static class Data {
            public Spot spot = new Spot(0, 0);
            public Mob mob;
            public Object target;
            public List<Spot> spots = new ArrayList<>();
            public List<Mob> mobs = new ArrayList<>();
        }

        Targets() {}

        Targets(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (onEnter != null) {
                onEnter.accept(context.getInstanceData(this, Data.class));
            }
            return StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            if (onTick != null) {
                onTick.accept(context.getInstanceData(this, Data.class));
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    @Test
    void aMissingSourceNullsOnlyObjectTypesAndKeepsValues() {
        StateTreeStructs.registerObjectType(Mob.class);
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<Targets> source = root.addTask(new Targets("Source"));
        source.<Targets.Data>getInstanceData().spots.add(new Spot(1, 2));
        source.<Targets.Data>getInstanceData().mobs.add(new Mob());
        StateTreeEditorNode<Targets> target = root.addChildState("A").addTask(new Targets("Target"));
        data.addPropertyBinding(source, "spots[0]", target, "spot");
        data.addPropertyBinding(source, "mobs[0]", target, "mob");
        source.getNode().onTick = d -> {
            d.spots.clear();
            d.mobs.clear();
        };
        List<Targets.Data> ticked = new ArrayList<>();
        target.getNode().onTick = ticked::add;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        Targets.Data last = ticked.get(ticked.size() - 1);
        assertEquals(
                new Spot(1, 2), last.spot, "a value is left as it was — Unreal's struct copy fails, it does not clear");
        assertNull(last.mob, "an object type is nulled — Unreal's CopyObject");
    }

    @Test
    void aPathThroughAnObjectOfAnotherClassIsMissing() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 31);
        StateTreeEditorNode<Targets> target = data.addSubTree("Root").addTask(new Targets("Target"));
        target.<Targets.Data>getInstanceData().target = new PropertyStruct();
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"),
                PropertyBindingPath.parse(target.id, "target.b"));
        OtherWithB other = new OtherWithB();
        target.getNode().onEnter = d -> d.target = other;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        assertEquals(0, other.b, "the path was made through a PropertyStruct; another class's b is not written");
    }

    @Test
    void aJdkObjectOnAPathIsACompileErrorNotACrash() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Long", long.class);
        StateTreeEditorNode<Targets> target = data.addSubTree("Root").addTask(new Targets("Target"));
        target.<Targets.Data>getInstanceData().target = java.util.UUID.randomUUID();
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Long"),
                PropertyBindingPath.parse(target.id, "target.leastSigBits"));
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log), "a JDK class's private fields are not bindable");
        assertTrue(log.toString().contains("Malformed target property path"), log.toString());
    }

    /** A list class whose constructor puts something in. */
    static final class Prefilled extends ArrayList<String> {
        Prefilled() {
            add("from the constructor");
        }
    }

    /** A task holding one. */
    static class PrefilledTask extends StateTreeTaskBase {
        static class Data {
            public Prefilled names = new Prefilled();
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }
    }

    @Test
    void aContainerMadeThroughItsConstructorIsEmptiedFirst() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<PrefilledTask> task = data.addSubTree("Root").addTask(new PrefilledTask());
        task.<PrefilledTask.Data>getInstanceData().names.clear();
        task.<PrefilledTask.Data>getInstanceData().names.add("mine");
        StateTree tree = compile(data);
        PrefilledTask.Data defaults = (PrefilledTask.Data) tree.defaultInstanceData[tree.nodeIndexOf(task.id)];
        assertEquals(List.of("mine"), defaults.names, "a Prefilled still, holding only what was copied");
    }

    @Test
    void jomlValuesAreEachRunsOwn() {
        org.joml.Vector3i vector = new org.joml.Vector3i(1, 2, 3);
        Object copy = StateTreeStructs.copyValue(vector);
        assertNotSame(vector, copy);
        assertEquals(vector, copy);
        assertTrue(StateTreeStructs.isStruct(org.joml.Quaterniond.class));
        assertTrue(StateTreeStructs.isStruct(org.joml.Matrix4d.class));
        assertTrue(!StateTreeStructs.isStruct(org.joml.Vector3fc.class), "a read-only view is no value to copy");
    }

    /** A value interface and a class of it. */
    interface Shape {}

    static final class Circle implements Shape {
        int r;

        Circle(int r) {
            this.r = r;
        }
    }

    @Test
    void aCopierRegisteredForAnInterfaceCopiesItsClasses() {
        StateTreeStructs.registerCopier(Shape.class, shape -> new Circle(((Circle) shape).r));
        Circle circle = new Circle(3);
        Object copy = StateTreeStructs.copyValue(circle);
        assertNotSame(circle, copy);
        assertEquals(3, ((Circle) copy).r);
    }

    @Test
    void defaultsAreUnrealsDefaults() {
        StateTreePropertyBag bag = new StateTreePropertyBag();
        bag.add("Tag", com.lowdragmc.entitystudio.core.tags.GameplayTag.class);
        bag.add("Text", String.class);
        bag.add("Count", Integer.class);
        bag.add("Mode", TestEnum.class);
        bag.add("Sorted", java.util.SortedMap.class);
        assertEquals(com.lowdragmc.entitystudio.core.tags.GameplayTag.NONE, bag.get("Tag"));
        assertEquals("", bag.get("Text"));
        assertEquals(0, bag.get("Count"));
        assertEquals(TestEnum.A, bag.get("Mode"));
        assertTrue(bag.get("Sorted") instanceof java.util.SortedMap<?, ?>);
    }

    @Test
    void aNullChildStateIsSkipped() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.addChildState("A").addTask(new StandNoTick("TaskA"));
        root.children.add(null);
        data.subTrees.add(null);
        StateTreeEditorNode<Holder> task = root.addTask(new Holder("Holder"));
        data.rootParameters.add("Int", int.class);
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"), PropertyBindingPath.parse(task.id, "number"));
        assertNotNull(compile(data));
    }

    @Test
    void anEditorStructCopyKeepsKeysAndCopiesValues() {
        Map<PropertyObject, PropertyStruct> map = new HashMap<>();
        PropertyObject key = new PropertyObject("key");
        PropertyStruct value = new PropertyStruct(1, 2);
        map.put(key, value);
        @SuppressWarnings("unchecked")
        Map<PropertyObject, PropertyStruct> copy =
                (Map<PropertyObject, PropertyStruct>) StateTreeStructs.copyValue(map);
        assertNotNull(copy);
        assertNotSame(map, copy);
        assertSame(key, copy.keySet().iterator().next(), "keys are kept — a copied key would not find itself");
        assertNotSame(value, copy.get(key), "a struct value is copied");
        assertEquals(2, copy.get(key).b);
    }
}
