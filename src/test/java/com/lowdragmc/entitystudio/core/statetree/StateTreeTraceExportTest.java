package com.lowdragmc.entitystudio.core.statetree;

import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.compile;
import static com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.newEditorData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeDebugHistory;
import com.lowdragmc.entitystudio.client.debug.statetree.StateTreeFrameEventRow;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Element;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.ElementKind;
import com.lowdragmc.entitystudio.core.debug.StateTreeDebugSnapshot.Event;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestFixtures.Stand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTestSupport.TestContext;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTraceEvent.Kind;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

/**
 * <b>A recorded run, all the way to what the debugger draws</b> (doc 55): the server's trace read into a snapshot, across the
 * wire and back, into the client's history — its windows, its stepping — and one tick of it into the rows of the events view.
 */
class StateTreeTraceExportTest extends StateTreeTestBase {

    private long tick;

    /** Root ⟶ A (one tick, then B) ⟶ B. */
    private static StateTreeEditorData data() {
        StateTreeEditorData data = newEditorData();
        StateTreeEditorState root = data.addSubTree("Root");
        StateTreeEditorState a = root.addChildState("A");
        StateTreeEditorState b = root.addChildState("B");
        a.addTask(new Stand("TaskA")).getNode().ticksToCompletion = 1;
        a.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, b);
        b.addTask(new Stand("TaskB")).getNode().ticksToCompletion = 100;
        return data;
    }

    private StateTreeDebugSnapshot read(StateTreeTrace trace, StateTreeInstanceData storage, long from) {
        return StateTreeTraceExport.snapshot(trace, storage, "tree", true, false, tick, from, 3000, false);
    }

    private static StateTreeDebugSnapshot acrossTheWire(StateTreeDebugSnapshot snapshot) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        StateTreeDebugSnapshot.STREAM_CODEC.encode(buffer, snapshot);
        return StateTreeDebugSnapshot.STREAM_CODEC.decode(buffer);
    }

    /** What the snapshot names, in the words Unreal's trace says them with — and the same after the wire. */
    @Test
    void aSnapshotNamesWhatItsEventsAreAboutAndCrossesTheWireWhole() {
        StateTreeEditorData data = data();
        StateTree tree = compile(data);
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        TestContext exec = new TestContext(tree, storage);
        exec.start();
        tick = 1;
        exec.tick(0.1f);

        StateTreeDebugSnapshot snapshot = read(trace, storage, 0);
        assertEquals(snapshot, acrossTheWire(snapshot), "decoded as it was encoded");
        Event applied = snapshot.events().stream()
                .filter(e -> e.kind() == Kind.TRANSITION && e.type() == StateTreeTraceEventType.ON_TRANSITION)
                .findFirst()
                .orElse(null);
        assertNotNull(applied, "the transition applied was traced");
        Element target = applied.target();
        assertNotNull(target);
        assertEquals(ElementKind.STATE, target.kind());
        assertEquals("B", target.name());
        assertEquals("Root.B", target.detail(), "a state's path from its root");
        assertEquals(data.subTrees.getFirst().children.get(1).id, target.id(), "named by its editor id");
        Event task = snapshot.events().stream()
                .filter(e -> e.kind() == Kind.TASK)
                .findFirst()
                .orElseThrow();
        assertEquals("TaskA", task.element().name());
        assertEquals("Stand", task.element().detail(), "a node's type");
        assertEquals(
                List.of("Root", "B"),
                snapshot.active().getFirst().states().stream()
                        .map(Element::name)
                        .toList(),
                "the active states now");
    }

    /**
     * Readings overlap — each carries the last few ticks — and the history keeps each event once: two windows, A's then B's,
     * the second running to the server's now.
     */
    @Test
    void theHistoryKeepsEachEventOnceAndMakesWindowsOfTheChanges() {
        StateTree tree = compile(data());
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        TestContext exec = new TestContext(tree, storage);
        StateTreeDebugHistory history = new StateTreeDebugHistory();
        exec.start();
        history.accept(acrossTheWire(read(trace, storage, -6)));
        for (tick = 1; tick <= 4; tick++) {
            exec.tick(0.1f);
            history.accept(acrossTheWire(read(trace, storage, tick - 6)));
        }

        assertEquals(
                trace.eventsFrom(0).size(), history.events().size(), "each event once, however many readings had it");
        List<StateTreeDebugHistory.Window> windows = history.windows();
        assertEquals(2, windows.size(), windows.toString());
        assertEquals("Root.A", windows.get(0).path());
        assertEquals(0, windows.get(0).start());
        assertEquals(1, windows.get(0).end(), "A's window ends where B's begins");
        assertEquals("Root.B", windows.get(1).path());
        assertEquals(5, windows.get(1).end(), "the last runs to the server's now");
        assertEquals("Root.B", StateTreeDebugHistory.path(history.activeAt(3)));
        assertEquals("Root.A", StateTreeDebugHistory.path(history.activeAt(0)));
        // Unreal's stepping: the change before the one at tick 3 is tick 1's start of B's window, then A's
        assertEquals(1, history.previousChange(3));
        assertEquals(0, history.previousChange(1));
        assertEquals(1, history.nextChange(0));
        assertTrue(history.gaps().isEmpty(), "nothing missed");
        Element b = history.activeAt(3).getFirst().states().getLast();
        assertEquals(2, history.ticksInState(b.id(), 3), "B entered in tick 1");
    }

    /**
     * Readings this client never took — it stopped drawing for longer than it keeps them — are a gap, and the run goes on
     * after it in the states the next reading has active, nothing having changed since; a recording started again whose start
     * was never taken, the same.
     */
    @Test
    void readingsNeverTakenAreAGapAndTheRunGoesOnAfterIt() {
        StateTreeEditorData data = data();
        StateTree tree = compile(data);
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        TestContext exec = new TestContext(tree, storage);
        StateTreeDebugHistory history = new StateTreeDebugHistory();
        exec.start();
        history.accept(acrossTheWire(read(trace, storage, -6)));
        for (tick = 1; tick <= 13; tick++) {
            exec.tick(0.1f);
            // the readings of ticks 4 to 12 never taken: what they had is older than the one at 13 looks back over
            if (tick <= 3 || tick == 13) {
                history.accept(acrossTheWire(read(trace, storage, tick - 6)));
            }
        }
        assertEquals(List.of(new StateTreeDebugHistory.Gap(4, 7)), history.gaps());
        List<StateTreeDebugHistory.Window> windows = history.windows();
        assertEquals(
                List.of("Root.A", "Root.B", "Root.B"),
                windows.stream().map(StateTreeDebugHistory.Window::path).toList());
        assertEquals(4, windows.get(1).end(), "B's window ends where the gap begins");
        assertEquals(7, windows.get(2).start(), "and goes on where it ends");
        assertEquals(14, windows.get(2).end(), "to the server's now");
        assertTrue(history.activeAt(5).isEmpty(), "nothing is known in the gap");
        UUID b = data.subTrees.getFirst().children.get(1).id;
        assertEquals(2, history.ticksInState(b, 3));
        assertEquals(-1, history.ticksInState(b, 10), "B may have been left and entered again in the gap");

        // let go and recorded again from tick 14, its first readings never taken
        StateTreeTrace again = new StateTreeTrace(() -> tick, 1);
        again.activeStates(storage.executionState().activeFrames());
        storage.setTrace(again);
        for (; tick <= 26; tick++) {
            exec.tick(0.1f);
        }
        tick = 26;
        history.accept(acrossTheWire(read(again, storage, tick - 6)));
        assertEquals(
                List.of(new StateTreeDebugHistory.Gap(4, 7), new StateTreeDebugHistory.Gap(14, 20)), history.gaps());
        windows = history.windows();
        assertEquals(14, windows.get(2).end(), "the first recording's last window ends where it was let go");
        assertEquals(20, windows.getLast().start(), "the second's begins with the first events taken");
        assertEquals("Root.B", windows.getLast().path());
    }

    /**
     * A reading with no events in it still says whether some were missed: the run did something this client never took,
     * and then nothing for as long as the reading looks back — a gap up to it, and the states it has active from there.
     */
    @Test
    void aReadingWithNoEventsStillSaysSomeWereMissed() {
        StateTree tree = compile(data());
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        TestContext exec = new TestContext(tree, storage);
        StateTreeDebugHistory history = new StateTreeDebugHistory();
        exec.start();
        history.accept(acrossTheWire(read(trace, storage, -6)));
        tick = 5;
        trace.log(StateTreeTraceEvent.Verbosity.LOG, "never taken");
        tick = 20;
        StateTreeDebugSnapshot quiet = acrossTheWire(read(trace, storage, tick - 6));
        assertTrue(quiet.events().isEmpty(), "nothing in the ticks it looks back over");
        history.accept(quiet);
        assertEquals(List.of(new StateTreeDebugHistory.Gap(1, 20)), history.gaps());
        assertEquals(
                List.of("Root.A", "Root.A"),
                history.windows().stream()
                        .map(StateTreeDebugHistory.Window::path)
                        .toList(),
                "A before the gap and after it");
        assertEquals(20, history.windows().getLast().start());
        assertFalse(
                history.accept(acrossTheWire(read(trace, storage, tick - 6))),
                "the same reading again changes nothing");
        assertEquals(2, history.windows().size());
    }

    /**
     * One tick into the events view's rows, Unreal's nesting: the task's completion under its state in Tick Tasks, the
     * transition requested and applied, the state with no tasks kept under Enter States.
     */
    @Test
    void aTickBecomesTheRowsUnrealNestsItInto() {
        StateTree tree = compile(data());
        StateTreeInstanceData storage = new StateTreeInstanceData();
        StateTreeTrace trace = new StateTreeTrace(() -> tick, 0);
        storage.setTrace(trace);
        TestContext exec = new TestContext(tree, storage);
        exec.start();
        tick = 1;
        exec.tick(0.1f);
        StateTreeDebugHistory history = new StateTreeDebugHistory();
        history.accept(acrossTheWire(read(trace, storage, 0)));

        StateTreeFrameEventRow rows = StateTreeFrameEventRow.build(history.eventsAt(1), id -> null);
        String outline = rows.outline();
        String tickTasks = "es.state_tree.debugger.phase.ticking_tasks";
        // Root ticked nothing: its empty scope is dropped, and A is the first under Tick Tasks
        assertTrue(
                outline.contains("es.state_tree.debugger.phase.tick_state_tree\n  " + tickTasks + "\n    Root.A\n"
                        + "      ✔ TaskA\n"),
                outline);
        assertTrue(
                outline.contains("✔ es.state_tree.debugger.phase.state_completed\n    Root.A\n    Root\n"),
                "completed leaf first\n" + outline);
        assertTrue(outline.contains("➜ Root.B"), "B selected\n" + outline);
        assertTrue(outline.contains("es.state_tree.debugger.transition"), outline);
        Event entered = history.eventsAt(0).stream()
                .filter(e -> e.kind() == Kind.STATE && e.type() == StateTreeTraceEventType.ON_ENTERED)
                .findFirst()
                .orElseThrow();
        StateTreeFrameEventRow start = StateTreeFrameEventRow.build(history.eventsAt(0), id -> null);
        assertTrue(
                start.outline().contains("→ es.state_tree.debugger.phase.enter_states\n    Root\n"),
                "Root has no tasks and is kept under Enter States — Unreal drops it\n" + start.outline());
        assertNotNull(start.find(entered.seq()), "an event that closes a scope finds the scope's row");
    }
}
