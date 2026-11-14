package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.change;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TAG1;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertActive;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.assertNoLog;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.tryCompile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareBool;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoReselect;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.StandNoTick;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.TestLog;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Selection and transition rules no Unreal test reaches ({@code ue-test-suite.md} §4.4) — ours, written against Unreal's
 * source: the eight-state depth ({@code FStateTreeCompiler::CreateStateTasksAndParameters}),
 * {@code bCheckPrerequisitesWhenActivatingChildDirectly} ({@code SelectStateInternal}), the Medium priority
 * ({@code TriggerTransitions}), and enter conditions' state-change callbacks ({@code RunAllConditionsInternal}, called
 * from {@code EnterState}, {@code ExitState} and {@code StateCompleted}).
 */
class StateTreeSelectionTest extends StateTreeTestBase {

    // ---- depth ----

    private static StateTreeEditorData chain(int depth) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState state = data.addSubTree("S0");
        for (int i = 1; i < depth; i++) {
            state = state.addChildState("S" + i);
        }
        state.addTask(new StandNoTick("Leaf"));
        return data;
    }

    @Test
    void eightStatesDeepRunsAndNineDoesNotCompile() {
        TestContext exec = new TestContext(compile(chain(8)), new StateTreeInstanceData());
        assertEquals(StateTreeRunStatus.RUNNING, exec.start());
        assertEquals(8, exec.getActiveStateNames().size());

        StateTreeCompilerLog log = new StateTreeCompilerLog();
        assertNull(tryCompile(chain(9), log), "a ninth level cannot be active in one frame");
        assertTrue(log.toString().contains("Exceeds the maximum depth of execution (8)"), log.toString());
    }

    // ---- starting in a state by tag ----

    /**
     * {@code UStateTree::GetStateHandleFromGameplayTag} searches breadth first: with a tag on a grandchild and a parent tag
     * on a later child, a hierarchical start picks the shallower state.
     */
    @Test
    void aStartStateByTagIsFoundBreadthFirst() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState a1 = a.addChildState("A1");
        a1.tag = GameplayTag.of("Test.StateTree.Tag.Melee");
        a1.addTask(new StandNoTick("TaskA1"));
        StateTreeEditorState b = root.addChildState("B");
        b.tag = StateTreeTestSupport.TAG1;
        b.addTask(new StandNoTick("TaskB"));
        StateTreeEditorState c = root.addChildState("C");
        StateTreeEditorState c1 = c.addChildState("C1");
        c1.tag = GameplayTag.of("Test.StateTree.Tag.Ranged");
        c1.addTask(new StandNoTick("TaskC1"));
        StateTree tree = compile(data);
        TestContext exec = new TestContext(tree, new StateTreeInstanceData());
        // breadth first finds B; in array order A1 would come first, and last-in-first-out C1
        exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(StateTreeTestSupport.TAG1, false));
        assertActive(exec, "Root", "B");
        exec.stop();
        exec.start(StateTreeExecutionContext.StartParameters.DEFAULT.withStartState(a1.tag, true));
        assertActive(exec, "Root", "A", "A1");
    }

    // ---- prerequisites of a state passed through ----

    /** Root → S ⟨T: OnEvent Tag1 → C⟩, P ⟨enter: forced false⟩ → C. */
    private static TestContext throughBlockedParent(boolean checkPrerequisites) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState s = root.addChildState("S");
        StateTreeEditorState p = root.addChildState("P");
        StateTreeEditorState c = p.addChildState("C");
        s.addTask(new StandNoTick("TaskS"));
        c.addTask(new StandNoTick("TaskC"));
        StateTreeEditorNode<CompareBool> blocked = p.addEnterCondition(new CompareBool());
        blocked.getNode().evaluationMode = ConditionEvaluationMode.FORCED_FALSE;
        data.addPropertyBinding(data.addEvaluator(new StateTreeTestFixtures.EvalA()), "boolA", blocked, "left");
        p.checkPrerequisitesWhenActivatingChildDirectly = checkPrerequisites;
        s.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, c);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "S");
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        return exec;
    }

    @Test
    void aParentsEnterConditionsGuardAChildTargetedDirectly() {
        assertActive(throughBlockedParent(true), "Root", "S");
    }

    @Test
    void unlessTheParentSaysNotToCheckThem() {
        assertActive(throughBlockedParent(false), "Root", "P", "C");
    }

    @Test
    void theTargetItselfIsAlwaysChecked() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState s = root.addChildState("S");
        StateTreeEditorState t = root.addChildState("T");
        s.addTask(new StandNoTick("TaskS"));
        t.addTask(new StandNoTick("TaskT"));
        StateTreeEditorNode<CompareBool> blocked = t.addEnterCondition(new CompareBool());
        blocked.getNode().evaluationMode = ConditionEvaluationMode.FORCED_FALSE;
        data.addPropertyBinding(data.addEvaluator(new StateTreeTestFixtures.EvalA()), "boolA", blocked, "left");
        t.checkPrerequisitesWhenActivatingChildDirectly = false;
        s.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, t);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.sendEvent(TAG1);
        exec.tick(0.1f);
        assertActive(exec, "Root", "S");
    }

    // ---- priorities ----

    /** Root ⟨T: OnTick → Y at {@code rootPriority}⟩ → A ⟨T: OnTick → X at {@code leafPriority}⟩, X, Y. */
    private static String winner(TransitionPriority leafPriority, TransitionPriority rootPriority) {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState x = root.addChildState("X");
        StateTreeEditorState y = root.addChildState("Y");
        a.addTask(new StandNoTick("TaskA"));
        x.addTask(new StandNoTick("TaskX"));
        y.addTask(new StandNoTick("TaskY"));
        a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, x).priority = leafPriority;
        root.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, y).priority = rootPriority;
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        exec.tick(0.1f);
        List<String> active = exec.getActiveStateNames();
        return active.get(active.size() - 1);
    }

    @Test
    void mediumSitsBetweenNormalAndHigh() {
        assertEquals("Y", winner(TransitionPriority.NORMAL, TransitionPriority.MEDIUM), "Medium beats Normal");
        assertEquals("Y", winner(TransitionPriority.MEDIUM, TransitionPriority.HIGH), "High beats Medium");
        assertEquals("X", winner(TransitionPriority.MEDIUM, TransitionPriority.MEDIUM), "a tie keeps the leaf's");
        assertEquals("X", winner(TransitionPriority.MEDIUM, TransitionPriority.NORMAL));
        assertEquals("X", winner(TransitionPriority.HIGH, TransitionPriority.MEDIUM));
        assertEquals("Y", winner(TransitionPriority.LOW, TransitionPriority.NORMAL));
        assertEquals("Y", winner(TransitionPriority.HIGH, TransitionPriority.CRITICAL));
    }

    /**
     * Unreal's {@code TriggerTransitions}: tasks asked about transitions run highest {@code transitionHandlingPriority}
     * first, then — a stable sort — in the order collected: within a state, last task first.
     */
    @Test
    void tasksAreAskedAboutTransitionsByTheirPriority() {
        for (boolean firstIsHigh : new boolean[] {false, true}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState a = data.addSubTree("Root").addChildState("A");
            StateTreeEditorNode<StateTreeTestFixtures.PrintValueTT> t1 =
                    a.addTask(new StateTreeTestFixtures.PrintValueTT("T1"));
            a.addTask(new StateTreeTestFixtures.PrintValueTT("T2"));
            if (firstIsHigh) {
                t1.getNode().transitionHandlingPriority = TransitionPriority.HIGH;
            }
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            exec.logClear();
            exec.tick(0.1f);
            String first = firstIsHigh ? "T1" : "T2";
            String second = firstIsHigh ? "T2" : "T1";
            assertLog(
                    exec,
                    exec.expect(first, "TriggerTransitions0").then(second, "TriggerTransitions0"),
                    first + " is asked first");
        }
    }

    @Test
    void aTransitionNoHigherThanTheOneRequestedIsNotEvenTested() {
        for (TransitionPriority rootPriority :
                new TransitionPriority[] {TransitionPriority.NORMAL, TransitionPriority.HIGH}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorState x = root.addChildState("X");
            StateTreeEditorState y = root.addChildState("Y");
            a.addTask(new StandNoTick("TaskA"));
            x.addTask(new StandNoTick("TaskX"));
            y.addTask(new StandNoTick("TaskY"));
            a.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, x);
            StateTreeEditorTransition fromRoot =
                    root.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, y);
            fromRoot.priority = rootPriority;
            fromRoot.addCondition(new StateTreeTestFixtures.CondPrintValue("RootCond"));
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            exec.tick(0.1f);
            if (rootPriority == TransitionPriority.HIGH) {
                assertActive(exec, "Root", "Y");
                assertLog(exec, exec.expect("RootCond", "TestCondition0"), "a higher one is tested");
            } else {
                assertActive(exec, "Root", "X");
                assertNoLog(exec, exec.expect("RootCond", "TestCondition0"), "EC:5997 skips it before its conditions");
            }
        }
    }

    @Test
    void followingTransitionsALaterOneOfTheSamePriorityDoesNotReplaceTheFirst() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState follow = root.addChildState("Follow");
        follow.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_FOLLOW_TRANSITIONS;
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        StateTreeEditorState c = root.addChildState("C");
        a.addTask(new StandNoTick("TaskA"));
        b.addTask(new StandNoTick("TaskB"));
        c.addTask(new StandNoTick("TaskC"));
        follow.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, a);
        follow.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, b);
        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "A");
        follow.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, c).priority =
                TransitionPriority.HIGH;
        exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertActive(exec, "Root", "C");
    }

    // ---- completion for lack of tasks ----

    /**
     * Unreal's {@code TickTasks} counts the enabled tasks of the states on the whole active path — global tasks not
     * counted: a leaf without tasks completes only when no state above it has one either (Unreal's own tests only have
     * paths with no tasks at all, and pin the global half only in ST-08, a linked test).
     */
    @Test
    void aTasklessLeafCompletesOnlyWhenTheWholePathHasNoTasks() {
        for (String taskOn : new String[] {"root", "global", "nowhere"}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            if (taskOn.equals("root")) {
                root.addTask(new StandNoTick("RootTask"));
            } else if (taskOn.equals("global")) {
                data.addGlobalTask(new StandNoTick("GlobalTask"));
            }
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorState b = root.addChildState("B");
            b.addTask(new StandNoTick("TaskB"));
            a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            assertActive(exec, "Root", "A");
            exec.tick(0.1f);
            if (taskOn.equals("root")) {
                assertActive(exec, "Root", "A");
            } else {
                assertActive(exec, "Root", "B");
            }
        }
    }

    // ---- enter conditions' state-change callbacks ----

    /** An enter condition that asks for Enter / Exit / StateCompleted and logs them. */
    static class CallbackCond extends StateTreeConditionBase {
        StateTreeLinker.Handle<TestLog> logHandle;
        boolean result = true;

        CallbackCond() {
            hasShouldCallStateChangeEvents = true;
        }

        CallbackCond(String name) {
            this();
            this.name = name;
        }

        @Override
        public boolean link(StateTreeLinker linker) {
            logHandle = linker.linkExternalData(TestLog.class);
            return true;
        }

        @Override
        public boolean testCondition(StateTreeExecutionContext context) {
            context.getExternalData(logHandle).log(name, "TestCondition");
            return result;
        }

        @Override
        public void enterState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            context.getExternalData(logHandle).log(name, "EnterState=" + change(transition.changeType));
        }

        @Override
        public void exitState(StateTreeExecutionContext context, StateTreeTransitionResult transition) {
            context.getExternalData(logHandle).log(name, "ExitState=" + change(transition.changeType));
        }

        @Override
        public void stateCompleted(
                StateTreeExecutionContext context,
                StateTreeRunStatus completionStatus,
                StateTreeActiveStates completedActiveStates) {
            context.getExternalData(logHandle).log(name, "StateCompleted");
        }
    }

    @Test
    void enterConditionsAreToldWhenTheirStateIsEnteredExitedAndCompleted() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        a.addEnterCondition(new CallbackCond("Cond1"));
        a.addEnterCondition(new CallbackCond("Cond2"));
        StateTreeEditorNode<CallbackCond> silent = a.addEnterCondition(new CallbackCond("Silent"));
        silent.getNode().hasShouldCallStateChangeEvents = false;
        a.addTask(new Stand("TaskA")).getNode().ticksToCompletion = 1;
        StateTreeEditorState b = root.addChildState("B");
        b.addTask(new StandNoTick("TaskB"));
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);

        TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
        exec.start();
        assertLog(
                exec,
                exec.expect("Cond1", "TestCondition")
                        .then("Cond2", "TestCondition")
                        .then("Cond1", "EnterState=Changed")
                        .then("Cond2", "EnterState=Changed")
                        .then("TaskA", "EnterState"),
                "tested while selecting; told in order before the state's tasks enter");
        assertNoLog(exec, exec.expect("Silent", "EnterState=Changed"), "only conditions that ask are told");
        exec.logClear();

        exec.tick(0.1f);
        assertActive(exec, "Root", "B");
        assertLog(
                exec,
                exec.expect("TaskA", "StateCompleted")
                        .then("Cond2", "StateCompleted")
                        .then("Cond1", "StateCompleted")
                        .then("TaskA", "ExitState")
                        .then("Cond2", "ExitState=Changed")
                        .then("Cond1", "ExitState=Changed")
                        .then("TaskB", "EnterState"),
                "completed after the tasks, in reverse; exited after the tasks, in reverse");
        assertNoLog(exec, exec.expect("Silent", "StateCompleted"), "silent");
        assertNoLog(exec, exec.expect("Silent", "ExitState=Changed"), "silent");
    }

    @Test
    void aSustainedStatesConditionsAreToldOnlyIfTheyAsk() {
        List<String> runs = new ArrayList<>();
        for (boolean onReselect : new boolean[] {true, false}) {
            StateTreeEditorData data = newEditorData();
            StateTreeEditorState root = data.addSubTree("Root");
            StateTreeEditorState a = root.addChildState("A");
            StateTreeEditorNode<CallbackCond> cond = a.addEnterCondition(new CallbackCond("Cond"));
            cond.getNode().shouldStateChangeOnReselect = onReselect;
            a.addTask(new StandNoReselect("TaskA")).getNode().ticksToCompletion = 100;
            StateTreeEditorTransition reselect =
                    a.addTransition(TransitionTrigger.ON_EVENT, TAG1, TransitionType.GOTO_STATE, a);
            reselect.reactivateTargetState = ReactivateRule.DEFAULT;
            TestContext exec = new TestContext(compile(data), new StateTreeInstanceData());
            exec.start();
            exec.logClear();
            exec.sendEvent(TAG1);
            exec.tick(0.1f);
            assertActive(exec, "Root", "A");
            runs.add(onReselect + ": exit "
                    + exec.expect("Cond", "ExitState=Sustained").found() + ", enter "
                    + exec.expect("Cond", "EnterState=Sustained").found());
            assertNoLog(exec, exec.expect("TaskA", "ExitState"), "the task does not ask");
        }
        assertEquals(List.of("true: exit true, enter true", "false: exit false, enter false"), runs);
    }
}
