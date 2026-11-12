package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.CompareInt;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.UpdatePhase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * <b>The debugger's trace</b> ({@link StateTreeTrace}): what a run writes, nested as Unreal's debugger nests it — its
 * canonical start and transition from {@code ue-debugger.md} §1.3 — phases only where something happened in them, and a
 * breakpoint stopped at the event it names.
 */
class StateTreeTraceTest extends StateTreeTestBase {

    private long tick;

    /** Root ⟶ A (one tick, then B) and B, whose enter condition is the parameter Int (5) > 3. */
    private record Tree(StateTree compiled, StateTreeEditorState b, StateTreeEditorNode<CompareInt> condition) {}

    private static Tree tree() {
        StateTreeEditorData data = newEditorData();
        data.rootParameters.add("Int", int.class);
        data.rootParameters.set("Int", 5);
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new Stand("TaskA")).getNode().ticksToCompletion = 1;
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        b.addTask(new Stand("TaskB")).getNode().ticksToCompletion = 100;
        StateTreeEditorNode<CompareInt> condition =
                b.addEnterCondition(new CompareInt(ComparisonOperator.GREATER, false));
        condition.<CompareInt.Data>getInstanceData().right = 3;
        data.addPropertyBinding(
                PropertyBindingPath.parse(data.rootParametersId, "Int"),
                PropertyBindingPath.parse(condition.id, "left"));
        return new Tree(compile(data), b, condition);
    }

    private StateTreeTrace trace(StateTreeInstanceData storage) {
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        return trace;
    }

    /**
     * Unreal's start, as its debugger nests it: the run pushed, Start Tree, Try Enter Root and down to A, Enter States, the
     * new active states. No "Start Global Tasks" — the tree has none, and a phase with nothing in it is not written.
     */
    @Test
    void startIsNestedAsUnrealNestsIt() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = trace(storage);
        new TestContext(tree.compiled(), storage).start();

        assertEquals(
                """
                INSTANCE PUSH
                PHASE START_TREE
                  PHASE STATE_SELECTION Root
                    PHASE TRY_SELECT_BEHAVIOR Root
                      PHASE STATE_SELECTION A
                        STATE ON_STATE_SELECTED A
                  PHASE ENTER_STATES
                    STATE ON_ENTERING Root
                    STATE ON_ENTERED Root
                    STATE ON_ENTERING A
                    TASK ON_ENTERED TaskA -> RUNNING
                    STATE ON_ENTERED A
                  ACTIVE_STATES
                """,
                StateTreeTrace.outline(trace.eventsFrom(0)));
        assertEquals(1, trace.execution(), "the start begins execution 1");
    }

    /**
     * A tick whose task completes: the task's Completed under its state's scope in Tick Tasks, State(s) Completed leaf first,
     * the completion transition evaluated and requested in its state's Trigger Transitions, then applied — exit, enter, new
     * active states.
     */
    @Test
    void aCompletionTransitionIsEvaluatedRequestedAndApplied() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        exec.start();
        tick = 1;
        StateTreeTrace trace = trace(storage);
        exec.tick(0.1f);

        String outline = StateTreeTrace.outline(trace.eventsFrom(1));
        assertInOrder(
                outline,
                "PHASE TICK_STATE_TREE",
                "  PHASE TICKING_TASKS",
                "    STATE PUSH Root",
                "    STATE PUSH A",
                "      TASK ON_TASK_COMPLETED TaskA -> SUCCEEDED",
                "  PHASE STATE_COMPLETED",
                "    STATE ON_STATE_COMPLETED A",
                "    STATE ON_STATE_COMPLETED Root",
                "  PHASE TICK_TRANSITIONS",
                "    PHASE TRIGGER_TRANSITIONS",
                "      PHASE TRIGGER_TRANSITIONS A",
                "        TRANSITION ON_EVALUATING -> B",
                "        TRANSITION ON_REQUESTING -> B",
                "STATE ON_STATE_SELECTED B",
                "    PHASE APPLY_TRANSITIONS",
                "      TRANSITION ON_TRANSITION -> B",
                "      PHASE EXIT_STATES",
                "        STATE ON_EXITING A",
                "        TASK ON_EXITED TaskA -> SUCCEEDED",
                "        STATE ON_EXITED A",
                "      PHASE ENTER_STATES",
                "        STATE ON_ENTERING B",
                "        TASK ON_ENTERED TaskB -> RUNNING",
                "        STATE ON_ENTERED B",
                "      ACTIVE_STATES");
        StateTreeTraceEvent active = last(trace.eventsFrom(1), Kind.ACTIVE_STATES);
        assertEquals(List.of("Root", "B"), names(tree.compiled(), active));
    }

    /**
     * Unreal's custom trace text (SET_NODE_CUSTOM_TRACE_TEXT): a built-in condition says the test it made, instead of its data
     * — under the Enter conditions scope of the state it guards.
     */
    @Test
    void aConditionSaysTheTestItMade() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        exec.start();
        StateTreeTrace trace = trace(storage);
        exec.tick(0.1f);

        List<StateTreeTraceEvent> events = trace.eventsFrom(0);
        StateTreeTraceEvent condition = last(events, Kind.CONDITION);
        assertNotNull(condition, "the enter condition was traced");
        assertEquals(StateTreeTraceEventType.PASSED, condition.type());
        assertEquals("5 > 3", condition.text());
        assertNull(condition.data(), "Override: the words instead of the data");
        assertEquals(tree.condition().id, tree.compiled().nodeIdOf(condition.index()), "the condition's own id");
        int phase = events.indexOf(condition);
        boolean inEnterConditions = false;
        for (int i = phase - 1; i >= 0; i--) {
            if (events.get(i).isPhase(UpdatePhase.ENTER_CONDITIONS)) {
                inEnterConditions = events.get(i).type() == StateTreeTraceEventType.PUSH;
                break;
            }
        }
        assertTrue(inEnterConditions, "in the Enter conditions scope");
    }

    /** A task's data written out as it was after the call: Stand's tick counter, a tick on. */
    @Test
    void aTaskCarriesItsDataAsItWasAfterTheCall() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        StateTreeTrace trace = trace(storage);
        exec.start();

        StateTreeTraceEvent entered = last(trace.eventsFrom(0), Kind.TASK);
        assertNotNull(entered.data());
        assertTrue(
                entered.data().contains(new StateTreeTraceEvent.Property(0, "currentTick", "0")),
                entered.data().toString());
    }

    /** Unreal's breakpoint on entering a state: stopped at B's Entered — after its task entered. */
    @Test
    void aBreakpointStopsAtTheEventItNames() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        exec.start();
        StateTreeTrace trace = trace(storage);
        List<StateTreeTraceEvent> stopped = new ArrayList<>();
        trace.onBreakpoint(stopped::add);
        UUID b = tree.b().id;
        trace.setBreakpoint(new StateTreeTrace.Breakpoint(StateTreeTrace.Breakpoint.Type.ON_ENTER, b), true);
        exec.tick(0.1f);
        exec.tick(0.1f);

        assertEquals(1, stopped.size(), "B entered once: one hit");
        StateTreeTraceEvent hit = stopped.getFirst();
        assertEquals(Kind.STATE, hit.kind());
        assertEquals(StateTreeTraceEventType.ON_ENTERED, hit.type());
        assertEquals(b, tree.compiled().stateIdOf(hit.index()));
        assertEquals(hit, trace.hit());
        List<StateTreeTraceEvent> events = trace.eventsFrom(0);
        assertEquals(Kind.TASK, events.get(events.indexOf(hit) - 1).kind(), "after the state's task entered");
    }

    /** Nobody debugging: nothing is recorded and the run is the same — the trace is opt-in, per run. */
    @Test
    void anUntracedRunWritesNothing() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        exec.start();
        exec.tick(0.1f);
        assertNull(storage.trace());
        StateTreeTestSupport.assertActive(exec, "Root", "B");
    }

    /** A stopped run says so: no active states, Stop Tree closed, the run popped — and starting again is execution 2. */
    @Test
    void stopAndRestartAreTwoExecutions() {
        Tree tree = tree();
        StateTreeInstanceData storage = new StateTreeInstanceData();
        TestContext exec = new TestContext(tree.compiled(), storage);
        StateTreeTrace trace = trace(storage);
        exec.start();
        exec.stop();
        List<StateTreeTraceEvent> events = trace.eventsFrom(0);
        StateTreeTraceEvent popped = events.getLast();
        assertEquals(Kind.INSTANCE, popped.kind());
        assertEquals(StateTreeTraceEventType.POP, popped.type());
        StateTreeTraceEvent empty = last(events, Kind.ACTIVE_STATES);
        assertTrue(empty.frames().isEmpty(), "no active states as it stops");
        exec.start();
        assertEquals(2, trace.execution());
        assertEquals(2, trace.eventsFrom(0).getLast().execution());
    }

    private static StateTreeTraceEvent last(List<StateTreeTraceEvent> events, Kind kind) {
        for (int i = events.size() - 1; i >= 0; i--) {
            if (events.get(i).kind() == kind) {
                return events.get(i);
            }
        }
        return null;
    }

    private static List<String> names(StateTree tree, StateTreeTraceEvent active) {
        List<String> names = new ArrayList<>();
        for (StateTreeTraceEvent.Frame frame : active.frames()) {
            for (int state : frame.states()) {
                names.add(tree.states[state].name);
            }
        }
        return names;
    }

    /** Each line, in order, somewhere in the outline — what is between them is not this test's business. */
    private static void assertInOrder(String outline, String... lines) {
        List<String> got = outline.lines().toList();
        int at = 0;
        for (String line : lines) {
            boolean exact = line.startsWith(" ") || line.startsWith("PHASE");
            int found = -1;
            for (int i = at; i < got.size(); i++) {
                if (exact ? got.get(i).equals(line) : got.get(i).trim().equals(line)) {
                    found = i;
                    break;
                }
            }
            assertTrue(found >= 0, "missing, in order: '" + line + "'\n" + outline);
            at = found + 1;
        }
    }
}
