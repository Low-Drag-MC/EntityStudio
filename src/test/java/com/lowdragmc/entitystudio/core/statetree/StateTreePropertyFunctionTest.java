package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations.Constant;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.AbsoluteFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.AbsoluteInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.AddFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.AddInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.And;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.BoolOperationData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.BreakTransform;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.BreakTransformData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.DivideFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.DivideInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.FloatOperationData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.IntOperationData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.InvertFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.InvertInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MakeInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MakeIntervalData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MakeTransform;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MakeTransformData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MultiplyFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.MultiplyInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.Not;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.NotData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.Or;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.SingleFloatData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.SingleIntData;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.SubtractFloat;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.SubtractInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyFunctions.XOr;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintAndReset;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValue;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PrintValueData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.PropertyStructA;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>Property functions</b> (doc 52 §4.18.5) — Unreal's {@code System.StateTree.Binding.PropertyFunctions} (BD-03) ported, and
 * ours on what Unreal leaves untested: every built-in function, a function run on every copy and on fresh data each time,
 * the evaluators' functions between them and the global tasks, functions into conditions, considerations, state parameters
 * and a transition's event, and the compiler's refusals.
 */
class StateTreePropertyFunctionTest extends StateTreeTestBase {

    /** Unreal's {@code FTestPropertyFunction_InstanceData}. */
    public static class PlusOneData {
        public int input;

        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int result;
    }

    /** Unreal's {@code FTestPropertyFunction} ({@code StateTreeTestTypes.h:1167-1183}): its input and one. */
    public static class PlusOne extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return PlusOneData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            PlusOneData data = context.getInstanceData(this, PlusOneData.class);
            data.result = data.input + 1;
        }
    }

    /** What each run of {@link Counts} found its count at, before it counted. */
    static final List<Integer> COUNTED = new ArrayList<>();

    public static class CountsData {
        public int count;

        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int result;
    }

    /** Counts its own runs in its data — which is fresh for each, so every run starts from 0. */
    public static class Counts extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return CountsData.class;
        }

        @Override
        public void execute(StateTreeExecutionContext context) {
            CountsData data = context.getInstanceData(this, CountsData.class);
            COUNTED.add(data.count);
            data.count++;
            data.result = data.count;
        }
    }

    public static class RequiredInputData {
        @StateTreeProperty(StateTreeProperty.Usage.INPUT)
        public int input;

        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int result;
    }

    /** A function whose input must be bound. */
    public static class RequiredInput extends StateTreePropertyFunctionBase {
        @Override
        public Class<?> getInstanceDataType() {
            return RequiredInputData.class;
        }
    }

    /** What a {@link Sink} got, each time it was entered. */
    static final List<SinkData> SUNK = new ArrayList<>();

    /** One property of each type the built-in functions work out. */
    public static class SinkData {
        public boolean bool;
        public int integer;
        public float number;
        public StateTreeFloatInterval interval = new StateTreeFloatInterval();
        public StateTreeTransform transform = new StateTreeTransform();
        public Vec3 vector = Vec3.ZERO;
        public Quaternionf rotation = new Quaternionf();
    }

    /** Keeps a copy of its data as it is entered. */
    public static class Sink extends StateTreeTaskBase {
        @Override
        public Class<?> getInstanceDataType() {
            return SinkData.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            SUNK.add(StateTreeStructs.copy(context.getInstanceData(this, SinkData.class)));
            return StateTreeRunStatus.RUNNING;
        }
    }

    @BeforeEach
    void clear() {
        COUNTED.clear();
        SUNK.clear();
    }

    private static PropertyBindingPath path(UUID struct, String path) {
        PropertyBindingPath parsed = PropertyBindingPath.parse(struct, path);
        assertNotNull(parsed);
        return parsed;
    }

    // =====================================================================================================================
    // Unreal's test
    // =====================================================================================================================

    /** BD-03 {@code System.StateTree.Binding.PropertyFunctions}. */
    @Test
    void bd03_propertyFunctions() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");

        // condition with a property function binding
        StateTreeEditorNode<CompareInt> enterCond =
                root.addEnterCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        enterCond.<CompareInt.Data>getInstanceData().right = 1;
        data.addFunctionBinding(new PlusOne(), enterCond, "left");

        // task with nested property function bindings
        StateTreeEditorNode<PrintAndReset> taskA = root.addTask(new PrintAndReset("TaskA"));
        int taskAFunctions = 10;
        StateTreeEditorNode<PlusOne> last = data.addFunctionBinding(new PlusOne(), taskA, "value");
        for (int i = 0; i < taskAFunctions - 1; i++) {
            last = data.addFunctionBinding(new PlusOne(), last, "input");
        }

        // task bound to a state parameter with nested property function bindings
        StateTreeEditorNode<PrintAndReset> taskB = root.addTask(new PrintAndReset("TaskB"));
        int parameterFunctions = 5;
        root.parameters.add("Int", int.class);
        PropertyBindingPath toParameter = path(root.parametersId, "Int");
        data.addPropertyBinding(toParameter, path(taskB.id, "value"));
        last = data.addFunctionBinding(new PlusOne(), toParameter);
        for (int i = 0; i < parameterFunctions - 1; i++) {
            last = data.addFunctionBinding(new PlusOne(), last, "input");
        }

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertTrue(exec.isValid(), "StateTree should init");
        exec.start();
        assertLog(exec, exec.expect("TaskA", "EnterState" + taskAFunctions), "TaskA enters with 10");
        assertLog(exec, exec.expect("TaskB", "EnterState" + parameterFunctions), "TaskB enters with 5");
        exec.logClear();
        exec.tick(0.1f);
        assertLog(exec, exec.expect("TaskA", "Tick" + taskAFunctions), "TaskA ticks with 10");
        assertLog(exec, exec.expect("TaskB", "Tick" + parameterFunctions), "TaskB ticks with 5");
        exec.logClear();
        exec.stop();
        assertLog(exec, exec.expect("TaskA", "ExitState" + taskAFunctions), "TaskA exits with 10");
        assertLog(exec, exec.expect("TaskB", "ExitState" + parameterFunctions), "TaskB exits with 5");
        exec.logClear();
    }

    // =====================================================================================================================
    // the built-in functions, each in a tree
    // =====================================================================================================================

    /** Runs a tree whose one task's {@code property} is worked out by {@code function}, its inputs set by {@code inputs}. */
    @SuppressWarnings("unchecked")
    private static <T extends StateTreePropertyFunctionBase, D> SinkData run(
            T function, String property, String output, Consumer<D> inputs) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<Sink> sink = data.addSubTree("Root").addTask(new Sink());
        StateTreeEditorNode<T> node = data.addFunctionBinding(
                function, List.of(new PropertyBindingPath.Segment(output, -1)), path(sink.id, property));
        inputs.accept((D) node.instanceData());
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        exec.stop();
        assertEquals(1, SUNK.size(), "entered once");
        SinkData sunk = SUNK.removeFirst();
        return sunk;
    }

    private static boolean bool(StateTreePropertyFunctionBase function, boolean left, boolean right) {
        return run(function, "bool", "result", (BoolOperationData d) -> {
                    d.left = left;
                    d.right = right;
                })
                .bool;
    }

    @Test
    void theLogicFunctions() {
        boolean[][] pairs = {{false, false}, {false, true}, {true, false}, {true, true}};
        for (boolean[] pair : pairs) {
            assertEquals(pair[0] && pair[1], bool(new And(), pair[0], pair[1]), "And " + pair[0] + " " + pair[1]);
            assertEquals(pair[0] || pair[1], bool(new Or(), pair[0], pair[1]), "Or " + pair[0] + " " + pair[1]);
            assertEquals(pair[0] ^ pair[1], bool(new XOr(), pair[0], pair[1]), "XOr " + pair[0] + " " + pair[1]);
        }
        assertTrue(run(new Not(), "bool", "result", (NotData d) -> d.input = false).bool);
        assertFalse(run(new Not(), "bool", "result", (NotData d) -> d.input = true).bool);
    }

    private static float number(StateTreePropertyFunctionBase function, float left, float right) {
        return run(function, "number", "result", (FloatOperationData d) -> {
                    d.left = left;
                    d.right = right;
                })
                .number;
    }

    @Test
    void theFloatFunctions() {
        assertEquals(3.75f, number(new AddFloat(), 1.5f, 2.25f));
        assertEquals(-0.75f, number(new SubtractFloat(), 1.5f, 2.25f));
        assertEquals(3.375f, number(new MultiplyFloat(), 1.5f, 2.25f));
        assertEquals(0.75f, number(new DivideFloat(), 1.5f, 2.0f));
        assertEquals(0.0f, number(new DivideFloat(), 1.5f, 0.0f), "by 0 is 0, as Unreal's");
        assertEquals(-2.5f, run(new InvertFloat(), "number", "result", (SingleFloatData d) -> d.input = 2.5f).number);
        assertEquals(2.5f, run(new AbsoluteFloat(), "number", "result", (SingleFloatData d) -> d.input = -2.5f).number);
    }

    private static int integer(StateTreePropertyFunctionBase function, int left, int right) {
        return run(function, "integer", "result", (IntOperationData d) -> {
                    d.left = left;
                    d.right = right;
                })
                .integer;
    }

    @Test
    void theIntegerFunctions() {
        assertEquals(10, integer(new AddInt(), 7, 3));
        assertEquals(4, integer(new SubtractInt(), 7, 3));
        assertEquals(21, integer(new MultiplyInt(), 7, 3));
        assertEquals(2, integer(new DivideInt(), 7, 3), "a whole number's division");
        assertEquals(0, integer(new DivideInt(), 7, 0), "by 0 is 0, as Unreal's");
        assertEquals(-7, run(new InvertInt(), "integer", "result", (SingleIntData d) -> d.input = 7).integer);
        assertEquals(7, run(new AbsoluteInt(), "integer", "result", (SingleIntData d) -> d.input = -7).integer);
    }

    @Test
    void makeIntervalAndAFloatPromotedFromAnInteger() {
        StateTreeFloatInterval interval = run(new MakeInterval(), "interval", "result", (MakeIntervalData d) -> {
                    d.min = 2.0f;
                    d.max = 6.0f;
                })
                .interval;
        assertEquals(new StateTreeFloatInterval(2.0f, 6.0f), interval);
        assertEquals(0.25f, interval.getRangePct(3.0f));
        // a number function's result into an integer: Unreal's float → int promotion
        assertEquals(
                3,
                run(new AddFloat(), "integer", "result", (FloatOperationData d) -> {
                            d.left = 1.25f;
                            d.right = 2.5f;
                        })
                        .integer,
                "3.75 copied into an int");
    }

    @Test
    void makeAndBreakTransform() {
        Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(90));
        StateTreeTransform made = run(new MakeTransform(), "transform", "transform", (MakeTransformData d) -> {
                    d.translation = new Vec3(1, 2, 3);
                    d.rotation = new Quaternionf(turn);
                })
                .transform;
        assertEquals(new Vec3(1, 2, 3), made.translation);
        assertEquals(turn, made.rotation);
        assertEquals(StateTreeTransform.ONE, made.scale3D, "Unreal's FTransform(Rotation, Translation): scale 1");

        StateTreeTransform broken = new StateTreeTransform(turn, new Vec3(4, 5, 6));
        SinkData sunk =
                run(new BreakTransform(), "vector", "translation", (BreakTransformData d) -> d.transform = broken);
        assertEquals(new Vec3(4, 5, 6), sunk.vector);
        assertEquals(
                turn,
                run(new BreakTransform(), "rotation", "rotation", (BreakTransformData d) -> d.transform = broken)
                        .rotation,
                "its other Output");
    }

    // =====================================================================================================================
    // how they run
    // =====================================================================================================================

    /** A function works on data fresh from the defaults each run, as Unreal's evaluation scope: a count never carries over. */
    @Test
    void eachRunOfAFunctionStartsFromItsDefaults() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        data.addFunctionBinding(new Counts(), task, "value");
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        exec.tick(0.1f);
        exec.stop();
        assertEquals(List.of(0, 0, 0, 0), COUNTED, "entered, two ticks, exit — four runs, each from 0");
    }

    /**
     * The evaluators' functions come between them and the global tasks in the nodes (Unreal's layout): a global task still
     * finds its own data, and an evaluator's function its inputs.
     */
    @Test
    void anEvaluatorsFunctionsDoNotDisplaceTheGlobalTasksData() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Value", int.class);
        data.rootParameters.set("Value", 40);
        StateTreeEditorNode<PrintValue> globalTask = data.addGlobalTask(new PrintValue("Global"));
        globalTask.<PrintValueData>getInstanceData().value = 7;
        StateTreeEditorNode<StateTreeTestFixtures.EvalA> evaluator =
                data.addEvaluator(new StateTreeTestFixtures.EvalA("Eval"));
        StateTreeEditorNode<PlusOne> plusOne = data.addFunctionBinding(new PlusOne(), evaluator, "intA");
        data.addPropertyBinding(data.rootParametersId, "Value", plusOne.id, "input");
        data.addPropertyBinding(evaluator.id, "intA", globalTask.id, "value");
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        data.addPropertyBinding(evaluator.id, "intA", task.id, "value");
        StateTree tree = compile(data);
        assertEquals(tree.evaluatorsEnd() + 1, tree.globalTasksBegin, "the evaluator's function between them");
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        exec.start();
        assertLog(
                exec,
                exec.expect("Global", "EnterState41").then("Task", "EnterState41"),
                "the parameter and one, through the evaluator, in the global task and the state's");
        exec.stop();
    }

    @Test
    void aConsiderationsScoreWorkedOutByAFunction() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        root.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY;
        for (String name : List.of("A", "B")) {
            StateTreeEditorState child = root.addChildState(name);
            child.addTask(new StandNoTick("Task" + name));
            StateTreeEditorNode<Constant> score = child.addConsideration(new Constant());
            score.<Constant.Data>getInstanceData().constant = 0.5f;
            StateTreeEditorNode<MultiplyFloat> times = data.addFunctionBinding(new MultiplyFloat(), score, "constant");
            times.<FloatOperationData>getInstanceData().left = name.equals("A") ? 0.2f : 0.9f;
            times.<FloatOperationData>getInstanceData().right = 1.0f;
        }
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "B");
        exec.stop();
    }

    /** A function bound into a transition's condition reads the event the transition is tested with. */
    @Test
    void aTransitionConditionsFunctionReadsItsEvent() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState initial = root.addChildState("Initial");
        initial.addTask(new Stand("TaskInitial"));
        StateTreeEditorState next = root.addChildState("Next");
        next.addTask(new Stand("TaskNext"));
        StateTreeEditorTransition transition =
                initial.addTransition(TransitionTrigger.ON_EVENT, TransitionType.GOTO_STATE, next);
        transition.requiredEvent.payloadStruct = PropertyStructA.class;
        StateTreeEditorNode<CompareInt> condition =
                transition.addCondition(new CompareInt(ComparisonOperator.EQUAL, false));
        condition.<CompareInt.Data>getInstanceData().right = 3;
        StateTreeEditorNode<PlusOne> plusOne = data.addFunctionBinding(new PlusOne(), condition, "left");
        data.addPropertyBinding(transition.eventId(), "payload.a", plusOne.id, "input");
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.sendEvent(TAG1, new PropertyStructA(1), "");
        exec.tick(0.1f);
        assertActive(exec, "Root", "Initial");
        exec.sendEvent(TAG1, new PropertyStructA(2), "");
        exec.tick(0.1f);
        assertActive(exec, "Root", "Next");
        exec.stop();
    }

    /**
     * AE-21 {@code System.StateTree.AsyncExecution.CopyInputBindings.WithPropertyFunctions}: a node's bindings copied from
     * outside a tick are refused when they run a function — there is no context to run it on — and none of them is copied:
     * ours adds a second binding, from a parameter that could be read, which stays as it was.
     */
    @Test
    void ae21_copyInputBindingsWithPropertyFunctions() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Values", StateTreePropertyType.listOf(Integer.class));
        data.rootParameters.set("Values", new ArrayList<>(List.of(5, 6)));
        StateTreeEditorState state1 = data.addSubTree("Root").addChildState("State1");
        StateTreeEditorNode<PrintValue> task1 = state1.addTask(new PrintValue("Task1"));
        task1.<PrintValueData>getInstanceData().value = 99;
        StateTreeWeakExecutionContext[] weak = new StateTreeWeakExecutionContext[1];
        task1.getNode().customEnterStateFunc = (context, node) -> weak[0] = context.makeWeakExecutionContext();
        data.addFunctionBinding(new PlusOne(), task1, "value");
        data.addPropertyBinding(data.rootParametersId, "Values", task1.id, "arrayValue");
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertNotNull(weak[0]);
        StateTreeStrongExecutionContext strong = weak[0].makeStrongExecutionContext();
        assertTrue(strong.isValid());
        PrintValueData task = strong.getInstanceData(PrintValueData.class);
        assertNotNull(task);
        assertEquals(1, task.value, "the function ran as State1 was entered");
        task.value = 88;
        task.arrayValue = new ArrayList<>(List.of(7));
        assertFalse(strong.copyInputBindings(), "property functions cannot be evaluated in async context");
        assertEquals(88, task.value, "the function's copy skipped");
        assertEquals(List.of(7), task.arrayValue, "and the batch's other copy with it");
        exec.stop();
    }

    // =====================================================================================================================
    // what the compiler refuses
    // =====================================================================================================================

    @Test
    void aFunctionsInputThatMustBeBoundIsAnError() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<PrintValue> task = data.addSubTree("Root").addTask(new PrintValue("Task"));
        data.addFunctionBinding(new RequiredInput(), task, "value");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log));
        assertTrue(log.toString().contains("Input property 'input'"), log.toString());
    }

    @Test
    void aFunctionBoundIntoItselfIsAnError() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorNode<PrintValue> task = data.addSubTree("Root").addTask(new PrintValue("Task"));
        StateTreeEditorNode<PlusOne> plusOne = data.addFunctionBinding(new PlusOne(), task, "value");
        // by hand: its own input bound to a function holding itself
        data.bindings.add(new StateTreeEditorPropertyBinding(
                path(plusOne.id, "result"), path(plusOne.id, "input"), false, plusOne));
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log));
        assertTrue(log.toString().contains("bound into itself"), log.toString());
    }

    /** A function's inputs read what its owner may: a task after the owner is not updated before it. */
    @Test
    void aFunctionsInputReadsOnlyWhatItsOwnerMay() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> before = root.addTask(new PrintValue("Before"));
        StateTreeEditorNode<PrintValue> owner = root.addTask(new PrintValue("Owner"));
        StateTreeEditorNode<PrintValue> after = root.addTask(new PrintValue("After"));
        StateTreeEditorNode<PlusOne> plusOne = data.addFunctionBinding(new PlusOne(), owner, "value");
        data.addPropertyBinding(before.id, "value", plusOne.id, "input");
        compile(data);
        data.addPropertyBinding(after.id, "value", plusOne.id, "input");
        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(data, log));
        assertTrue(log.toString().contains("is not updated before"), log.toString());
    }

    // =====================================================================================================================
    // the editor's side
    // =====================================================================================================================

    /** {@code VisitStructBoundPropertyFunctions}: a struct's functions come right before it, each one's own before it. */
    @Test
    void aStructsFunctionsAreVisitedBeforeIt() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        StateTreeEditorNode<PlusOne> outer = data.addFunctionBinding(new PlusOne(), task, "value");
        StateTreeEditorNode<PlusOne> inner = data.addFunctionBinding(new PlusOne(), outer, "input");
        List<UUID> order = new ArrayList<>();
        for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.ofState(data, root)) {
            if (!struct.nodeStruct()) {
                order.add(struct.id());
            }
        }
        int at = order.indexOf(task.id);
        assertEquals(List.of(inner.id, outer.id, task.id), order.subList(at - 2, at + 1));
        StateTreeEditorStructs.Struct found = StateTreeEditorStructs.find(data, inner.id);
        assertNotNull(found);
        assertEquals(StateTreeDataHandle.Source.PROPERTY_FUNCTION, found.kind());
        assertEquals(root, found.state(), "a function belongs where what it is bound into does");
    }

    @Test
    void aFunctionBindingSaysWhatTheFunctionWorksOut() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<StateTreeTestFixtures.EvalA> evaluator =
                data.addEvaluator(new StateTreeTestFixtures.EvalA("Eval"));
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        StateTreeEditorNode<DivideInt> divide = data.addFunctionBinding(new DivideInt(), task, "value");
        divide.<IntOperationData>getInstanceData().right = 2;
        StateTreeEditorNode<AddInt> add = data.addFunctionBinding(new AddInt(), divide, "left");
        data.addPropertyBinding(evaluator.id, "intA", add.id, "left");
        add.<IntOperationData>getInstanceData().right = 3;
        StateTreeText bound = StateTreeEditorDescriptions.boundTo(data, task.id, "value");
        assertNotNull(bound);
        String said = bound.toPlainString(key -> key);
        assertTrue(
                said.startsWith("((Eval.") && said.endsWith(" + 3) / 2)"),
                "the outer function's words with the inner's in them, the evaluator's property in the inner's: "
                        + said);
    }

    /** A copied node takes its functions along as copies of their own, new ids and all; the original keeps its own. */
    @Test
    void aCopiedNodeTakesItsFunctionsAsItsOwnCopies() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        StateTreeEditorNode<AddInt> outer = data.addFunctionBinding(new AddInt(), task, "value");
        outer.<IntOperationData>getInstanceData().right = 5;
        StateTreeEditorNode<PlusOne> inner = data.addFunctionBinding(new PlusOne(), outer, "left");
        StateTreeEditorNode<?> copy = StateTreeEditorOps.duplicateNode(data, root.tasks, 0);
        assertEquals(4, data.bindings.size(), "two functions each, the original's and the copy's");
        StateTreeEditorPropertyBinding copied = null;
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (copy.id.equals(binding.targetPath().structId())) {
                copied = binding;
            }
        }
        assertNotNull(copied);
        assertNotNull(copied.function());
        assertNotSame(outer, copied.function(), "its own function");
        assertFalse(copied.function().id.equals(outer.id), "with a new id");
        assertEquals(5, copied.function().<IntOperationData>getInstanceData().right, "its inputs as they were set");
        assertEquals(copied.function().id, copied.sourcePath().structId(), "read from its own function");
        UUID copiedOuter = copied.function().id;
        boolean nestedMoved = data.bindings.stream()
                .anyMatch(b -> copiedOuter.equals(b.targetPath().structId())
                        && b.function() != null
                        && b.function() != inner
                        && !b.function().id.equals(inner.id));
        assertTrue(nestedMoved, "the function inside it copied too, onto the copy's: " + data.bindings);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertLog(exec, exec.expect("Task", "EnterState6").then("Task", "EnterState6"), "both work it out: 0 + 1 + 5");
        exec.stop();
    }

    /** A binding replaced leaves what was bound into its function, which the next validation drops. */
    @Test
    void aReplacedFunctionsInputsGoAtTheNextValidation() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorNode<PrintValue> source = root.addTask(new PrintValue("Source"));
        StateTreeEditorNode<PrintValue> task = root.addTask(new PrintValue("Task"));
        StateTreeEditorNode<PlusOne> plusOne = data.addFunctionBinding(new PlusOne(), task, "value");
        data.addPropertyBinding(source.id, "value", plusOne.id, "input");
        data.addPropertyBinding(path(source.id, "value"), path(task.id, "value"));
        assertEquals(2, data.bindings.size(), "the function's binding replaced; the one into its input left");
        StateTreeEditorValidation.validate(data);
        assertEquals(1, data.bindings.size(), "and dropped as the tree is validated: " + data.bindings);
    }
}
