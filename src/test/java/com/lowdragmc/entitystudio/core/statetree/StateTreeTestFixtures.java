package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateChangeType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * <b>Unreal's test nodes, ported one for one</b> ({@code StateTreeTestSuite/Private/StateTreeTestTypes.h}, catalogued in
 * {@code docs/design/52-research/ue-test-suite.md} §1): the same settings, defaults and log lines, so a ported test asserts
 * what Unreal's asserts. Class and field names are Java's ({@code Stand} for {@code FTestTask_Stand},
 * {@code ticksToCompletion} for {@code TicksToCompletion}); binding paths in the ported tests follow.
 */
final class StateTreeTestFixtures {

    private StateTreeTestFixtures() {
    }

    /** Unreal's {@code FStateTreeTestLog}: what the nodes say, by node name. */
    static final class TestLog {
        record Item(String name, String message) {
        }

        final List<Item> items = new ArrayList<>();

        void log(String name, String message) {
            items.add(new Item(name, message));
        }
    }

    /** Unreal's enum display name: {@code CHANGED} → {@code Changed}. */
    static String ueName(Enum<?> value) {
        StringBuilder out = new StringBuilder();
        for (String part : value.name().split("_")) {
            if (!part.isEmpty()) {
                out.append(part.charAt(0)).append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return out.toString();
    }

    static String change(StateChangeType type) {
        return ueName(type);
    }

    // =====================================================================================================================
    // Tasks
    // =====================================================================================================================

    /** Unreal's {@code FTestTask_Stand} (:661-757). */
    static class Stand extends StateTreeTaskBase {
        public int ticksToCompletion = 1;
        public StateTreeRunStatus tickCompletionResult = StateTreeRunStatus.SUCCEEDED;
        public StateTreeRunStatus enterStateResult = StateTreeRunStatus.RUNNING;
        StateTreeLinker.Handle<TestLog> logHandle;

        static class Data {
            public int value;
            public int currentTick;
        }

        Stand() {
        }

        Stand(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            TestLog log = context.getExternalData(logHandle);
            log.log(name, "EnterState");
            log.log(name, "EnterState=" + change(transition.changeType));
            Data data = context.getInstanceData(this, Data.class);
            if (transition.changeType == StateChangeType.CHANGED) {
                data.currentTick = 0;
            }
            return enterStateResult;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            TestLog log = context.getExternalData(logHandle);
            if (transition.currentRunStatus == StateTreeRunStatus.SUCCEEDED) {
                log.log(name, "ExitSucceeded");
            } else if (transition.currentRunStatus == StateTreeRunStatus.FAILED) {
                log.log(name, "ExitFailed");
            } else if (transition.currentRunStatus == StateTreeRunStatus.STOPPED) {
                log.log(name, "ExitStopped");
            }
            log.log(name, "ExitState");
            log.log(name, "ExitState=" + change(transition.changeType));
        }

        @Override
        public void stateCompleted(StateTreeExecutionContext context, StateTreeRunStatus completionStatus,
                                   StateTreeActiveStates completedActiveStates) {
            context.getExternalData(logHandle).log(name, "StateCompleted");
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            TestLog log = context.getExternalData(logHandle);
            log.log(name, "Tick");
            Data data = context.getInstanceData(this, Data.class);
            data.currentTick++;
            log.log(name, "CurrentTick=" + data.currentTick);
            return data.currentTick >= ticksToCompletion ? tickCompletionResult : StateTreeRunStatus.RUNNING;
        }
    }

    /** Unreal's {@code FTestTask_StandNoTick} (:759-774). */
    static class StandNoTick extends Stand {
        StandNoTick() {
            shouldCallTick = false;
        }

        StandNoTick(String name) {
            super(name);
            shouldCallTick = false;
        }
    }

    /** Unreal's {@code FTestTask_StandNoStateChangeOnReselect} (:776-791). */
    static class StandNoReselect extends Stand {
        StandNoReselect() {
            shouldStateChangeOnReselect = false;
        }

        StandNoReselect(String name) {
            super(name);
            shouldStateChangeOnReselect = false;
        }
    }

    /** Unreal's {@code FTestTask_PrintValueInstanceData} (:354-395). */
    static class PrintValueData {
        public int value;
        @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
        public int outputValue;
        public List<Integer> arrayValue = new ArrayList<>();
        public StateTreeRunStatus enterStateRunStatus = StateTreeRunStatus.RUNNING;
        public StateTreeRunStatus tickRunStatus = StateTreeRunStatus.RUNNING;

        String arrayDescription() {
            if (arrayValue.isEmpty()) {
                return "{}";
            }
            StringBuilder out = new StringBuilder("{");
            for (int i = 0; i < arrayValue.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(arrayValue.get(i));
            }
            return out.append('}').toString();
        }
    }

    /** Unreal's {@code FTestTask_PrintValueExecutionRuntimeData} (:397-404). */
    static class PrintValueRuntimeData {
        public int value;
    }

    /** Unreal's {@code FTestTask_PrintValue} (:406-482). */
    static class PrintValue extends StateTreeTaskBase {
        StateTreeLinker.Handle<TestLog> logHandle;
        BiConsumer<StateTreeExecutionContext, PrintValue> customEnterStateFunc;
        BiConsumer<StateTreeExecutionContext, PrintValue> customExitStateFunc;
        BiConsumer<StateTreeExecutionContext, PrintValue> customTickFunc;

        PrintValue() {
        }

        PrintValue(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return PrintValueData.class;
        }

        @Override
        public Class<?> getExecutionRuntimeDataType() {
            return PrintValueRuntimeData.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            TestLog log = context.getExternalData(logHandle);
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            log.log(name, "EnterState" + data.value);
            log.log(name, "EnterState:" + data.arrayDescription());
            log.log(name, "EnterState=" + change(transition.changeType));
            PrintValueRuntimeData exec = (PrintValueRuntimeData) context.getExecutionRuntimeData(this);
            log.log(name, "EnterStateExec=" + exec.value);
            if (customEnterStateFunc != null) {
                customEnterStateFunc.accept(context, this);
            }
            return data.enterStateRunStatus;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            TestLog log = context.getExternalData(logHandle);
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            log.log(name, "ExitState" + data.value);
            log.log(name, "ExitState:" + data.arrayDescription());
            log.log(name, "ExitState=" + change(transition.changeType));
            if (customExitStateFunc != null) {
                customExitStateFunc.accept(context, this);
            }
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            TestLog log = context.getExternalData(logHandle);
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            log.log(name, "Tick" + data.value);
            log.log(name, "Tick:" + data.arrayDescription());
            if (customTickFunc != null) {
                customTickFunc.accept(context, this);
            }
            return data.tickRunStatus;
        }

        @Override
        public void triggerTransitions(StateTreeExecutionContext context) {
            TestLog log = context.getExternalData(logHandle);
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            log.log(name, "TriggerTransitions" + data.value);
            log.log(name, "TriggerTransitions:" + data.arrayDescription());
        }
    }

    /** Unreal's {@code FTestTask_PrintAndResetValue} (:527-565). */
    static class PrintAndReset extends PrintValue {
        public int resetValue;
        public List<Integer> resetArrayValue = new ArrayList<>();

        PrintAndReset() {
        }

        PrintAndReset(String name) {
            super(name);
        }

        private void reset(StateTreeExecutionContext context) {
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            data.value = resetValue;
            data.arrayValue = new ArrayList<>(resetArrayValue);
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            StateTreeRunStatus status = super.enterState(context, transition);
            reset(context);
            return status;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            StateTreeRunStatus status = super.tick(context, deltaTime);
            reset(context);
            return status;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            super.exitState(context, transition);
            reset(context);
        }
    }

    /** Unreal's {@code FTestTask_PrintValue_TransitionTick} (:567-583). */
    static class PrintValueTT extends PrintValue {
        PrintValueTT() {
            shouldCallTick = true;
            shouldAffectTransitions = true;
        }

        PrintValueTT(String name) {
            super(name);
            shouldCallTick = true;
            shouldAffectTransitions = true;
        }
    }

    /** Unreal's {@code FTestTask_PrintValue_TransitionNoTick} (:585-601). */
    static class PrintValueTNT extends PrintValue {
        PrintValueTNT() {
            shouldCallTick = false;
            shouldAffectTransitions = true;
        }

        PrintValueTNT(String name) {
            super(name);
            shouldCallTick = false;
            shouldAffectTransitions = true;
        }
    }

    /** Unreal's {@code FTestTask_B} (:310-352). */
    static class TaskB extends StateTreeTaskBase {
        StateTreeLinker.Handle<TestLog> logHandle;

        static class Data {
            public float floatB;
            public int intB;
            public boolean boolB;
        }

        TaskB() {
        }

        TaskB(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            context.getExternalData(logHandle).log(name, "EnterState");
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Unreal's {@code FTestTask_StopTree} (:603-659): calls Stop from the phase it is set to. */
    static class StopTree extends StateTreeTaskBase {
        public UpdatePhase phase = UpdatePhase.UNSET;
        StateTreeLinker.Handle<TestLog> logHandle;

        StopTree() {
        }

        StopTree(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return PrintValueData.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            return phase == UpdatePhase.ENTER_STATES ? context.stop() : StateTreeRunStatus.RUNNING;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (phase == UpdatePhase.EXIT_STATES) {
                context.stop();
            }
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            return phase == UpdatePhase.TICK_STATE_TREE ? context.stop() : StateTreeRunStatus.RUNNING;
        }
    }

    /** Unreal's {@code FTestTask_IntegersOutput} (:793-833). */
    static class IntegersOutput extends StateTreeTaskBase {
        BiConsumer<StateTreeExecutionContext, IntegersOutput> customEnterStateFunc;

        static class Data {
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public int intA;
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public int intB;
        }

        IntegersOutput() {
        }

        IntegersOutput(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (customEnterStateFunc != null) {
                customEnterStateFunc.accept(context, this);
            }
            return StateTreeRunStatus.RUNNING;
        }
    }

    /** Unreal's {@code FIntWrapper} (:1589-1599). */
    @StateTreeStruct
    static class IntWrapper {
        public int value;

        IntWrapper() {
        }

        IntWrapper(int value) {
            this.value = value;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof IntWrapper other && other.value == value;
        }

        @Override
        public int hashCode() {
            return value;
        }

        @Override
        public String toString() {
            return "IntWrapper(" + value + ")";
        }
    }

    /** Unreal's {@code FTestTask_OutputBindingsTask} (:1601-1684). */
    static class OutputBindingsTask extends StateTreeTaskBase {
        Consumer<Data> customEnterFunc;
        Consumer<Data> customTickFunc;
        Consumer<Data> customExitFunc;
        public boolean shouldFailEnter;
        public boolean shouldFailTick;

        static class Data {
            public IntWrapper inputIntWrapper = new IntWrapper();
            public List<IntWrapper> inputIntWrapperArray = new ArrayList<>();
            public int inputIntA;
            public int inputIntB;
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public boolean outputBool;
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public int outputInt;
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public IntWrapper outputIntWrapper = new IntWrapper();
            @StateTreeProperty(StateTreeProperty.Usage.OUTPUT)
            public List<IntWrapper> outputIntWrapperArray = new ArrayList<>();
        }

        OutputBindingsTask() {
        }

        OutputBindingsTask(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public StateTreeRunStatus enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (customEnterFunc != null) {
                customEnterFunc.accept(context.getInstanceData(this, Data.class));
            }
            return shouldFailEnter ? StateTreeRunStatus.FAILED : StateTreeRunStatus.RUNNING;
        }

        @Override
        public StateTreeRunStatus tick(StateTreeExecutionContext context, float deltaTime) {
            if (customTickFunc != null) {
                customTickFunc.accept(context.getInstanceData(this, Data.class));
            }
            return shouldFailTick ? StateTreeRunStatus.FAILED : StateTreeRunStatus.RUNNING;
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            if (customExitFunc != null) {
                customExitFunc.accept(context.getInstanceData(this, Data.class));
            }
        }
    }

    // =====================================================================================================================
    // Evaluators
    // =====================================================================================================================

    /** Unreal's {@code FTestEval_AInstanceData} (:229-242). */
    static class EvalAData {
        public float floatA;
        public int intA;
        public boolean boolA;
    }

    /** Unreal's {@code FTestEval_A} (:244-256). */
    static class EvalA extends StateTreeEvaluatorBase {
        EvalA() {
        }

        EvalA(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return EvalAData.class;
        }
    }

    /** Unreal's {@code FTestEval_Custom} (:258-308). */
    static class EvalCustom extends StateTreeEvaluatorBase {
        StateTreeLinker.Handle<TestLog> logHandle;
        BiConsumer<StateTreeExecutionContext, EvalCustom> customEnterStateFunc;
        BiConsumer<StateTreeExecutionContext, EvalCustom> customExitStateFunc;
        BiConsumer<StateTreeExecutionContext, EvalCustom> customTickFunc;

        EvalCustom() {
        }

        EvalCustom(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return EvalAData.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public void treeStart(StateTreeExecutionContext context) {
            if (customEnterStateFunc != null) {
                customEnterStateFunc.accept(context, this);
            }
        }

        @Override
        public void treeStop(StateTreeExecutionContext context) {
            if (customExitStateFunc != null) {
                customExitStateFunc.accept(context, this);
            }
        }

        @Override
        public void tick(StateTreeExecutionContext context, float deltaTime) {
            if (customTickFunc != null) {
                customTickFunc.accept(context, this);
            }
        }
    }

    // =====================================================================================================================
    // Conditions
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeTestConditionInstanceData}: its counter is process-wide, as Unreal's static atomic. */
    static class TestCondData {
        public int count = 1;
        static final AtomicInteger GLOBAL_COUNTER = new AtomicInteger();
    }

    /** Unreal's {@code FStateTreeTestCondition} (:906-943). */
    static class TestCond extends StateTreeConditionBase {
        public boolean testConditionResult = true;

        TestCond() {
        }

        TestCond(boolean result) {
            this.testConditionResult = result;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return TestCondData.class;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            TestCondData.GLOBAL_COUNTER.incrementAndGet();
            return testConditionResult;
        }
    }

    /** Unreal's {@code FStateTreeTestBooleanCondition} (:1220-1255). */
    static class BoolCond extends StateTreeConditionBase {
        StateTreeLinker.Handle<TestLog> logHandle;

        static class Data {
            public boolean success = true;
        }

        BoolCond() {
        }

        BoolCond(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return Data.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            Data data = context.getInstanceData(this, Data.class);
            context.getExternalData(logHandle).log(name, "TestCondition=" + (data.success ? 1 : 0));
            return data.success;
        }
    }

    /** Unreal's {@code FTestCondition_PrintValue} (:484-525). */
    static class CondPrintValue extends StateTreeConditionBase {
        StateTreeLinker.Handle<TestLog> logHandle;
        BiPredicate<StateTreeExecutionContext, CondPrintValue> customTestConditionFunc;

        CondPrintValue() {
        }

        CondPrintValue(String name) {
            this.name = name;
        }

        @Override
        public Class<?> getInstanceDataType() {
            return PrintValueData.class;
        }

        @Override
        public Class<?> getExecutionRuntimeDataType() {
            return PrintValueRuntimeData.class;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            TestLog log = context.getExternalData(logHandle);
            PrintValueData data = context.getInstanceData(this, PrintValueData.class);
            log.log(name, "TestCondition" + data.value);
            log.log(name, "TestCondition:" + data.arrayDescription());
            if (customTestConditionFunc != null) {
                return customTestConditionFunc.test(context, this);
            }
            return true;
        }
    }

    // =====================================================================================================================
    // Plain data
    // =====================================================================================================================

    /** Unreal's {@code FStateTreeTest_PropertyStructA} (:951-958). */
    @StateTreeStruct
    static class PropertyStructA {
        public int a;

        PropertyStructA() {
        }

        PropertyStructA(int a) {
            this.a = a;
        }
    }

    /**
     * Unreal's {@code FStateTreeTest_PropertyStructB} (:960-978) — without its constructed-count, which only a destructor
     * gives meaning (BD-01 checks the reset values instead).
     */
    @StateTreeStruct
    static class PropertyStructB {
        public int b;
    }

    /** Unreal's {@code FStateTreeTest_PropertyStruct} (:1004-1017). */
    @StateTreeStruct
    static class PropertyStruct {
        public int a;
        public int b;
        public PropertyStructB structB = new PropertyStructB();

        PropertyStruct() {
        }

        PropertyStruct(int a, int b) {
            this.a = a;
            this.b = b;
        }
    }

    /**
     * Unreal's {@code FStateTreeTest_PropertyCopy} (:1080-1103): a struct, a list, a fixed-size list ({@code EditFixedSize}),
     * an array (the C array) and two number lists.
     */
    @StateTreeStruct
    static class PropertyCopy {
        public PropertyStruct item = new PropertyStruct();
        public List<PropertyStruct> array = new ArrayList<>();
        @StateTreeProperty(fixedSize = true)
        public List<PropertyStruct> fixedArray = new ArrayList<>();
        public PropertyStruct[] cArray = {new PropertyStruct(), new PropertyStruct(), new PropertyStruct()};
        public List<Float> arrayOfFloat = new ArrayList<>();
        public List<Double> arrayOfDouble = new ArrayList<>();
    }

    /** An object a binding copies by reference — what Unreal's tests use a {@code UObject} for. */
    static final class PropertyObject {
        final String name;

        PropertyObject(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * Unreal's {@code FStateTreeTest_PropertyStructObjectPtr} (:980-1002) and {@code FStateTreeTest_PropertyCopyObjects}
     * (:1135-1151) as Java has them: one kind of object reference (Unreal's hard, weak, soft and lazy pointers are all
     * this), a list of them and a class reference.
     */
    @StateTreeStruct
    static class PropertyObjectRefs {
        public Object a;
        public List<Object> arrayA = new ArrayList<>();
        public Class<?> type;
    }

    /**
     * Unreal's {@code UStateTreeTest_PropertyObjectInstanced} (:1019-1033) — an object held by reference, so a path through it
     * goes on in the class of the object there; {@code instancedStruct} is Unreal's {@code FInstancedStruct}: any struct.
     */
    static class PropertyObjectInstanced {
        public int a;
        public Object instancedStruct;
        public List<GameplayTag> arrayOfTags = new ArrayList<>();
    }

    /** Unreal's {@code UStateTreeTest_PropertyObjectInstancedWithB} (:1035-1043). */
    static class PropertyObjectInstancedWithB extends PropertyObjectInstanced {
        public int b;
    }

    /** Unreal's {@code UStateTreeTest_PropertyObject} (:1045-1071). */
    static class PropertyObjectHolder {
        public PropertyObjectInstanced instancedObject;
        public List<PropertyObjectInstanced> arrayOfInstancedObjects = new ArrayList<>();
        public List<Integer> arrayOfInts = new ArrayList<>();
        public Object instancedStruct;
        public List<Object> arrayOfInstancedStructs = new ArrayList<>();
        public PropertyStruct struct = new PropertyStruct();
        public List<PropertyStruct> arrayOfStruct = new ArrayList<>();
    }

    /** Unreal's {@code ECppClassEnumByte} and friends (:162-196), as Java's one kind of enum. */
    enum TestEnum {
        A, B, C
    }

    /** An enum whose constants have bodies — each its own class, the Java flavour that Unreal's four do not have. */
    enum TestBodyEnum {
        A {
        },
        B {
        },
        C {
        }
    }

    /** Unreal's {@code FStructWithEnum} (:198-211). */
    @StateTreeStruct
    static class StructWithEnum {
        public TestEnum plain = TestEnum.A;
        public TestBodyEnum withBody = TestBodyEnum.A;

        StructWithEnum() {
        }

        StructWithEnum(TestEnum plain, TestBodyEnum withBody) {
            this.plain = plain;
            this.withBody = withBody;
        }
    }
}
