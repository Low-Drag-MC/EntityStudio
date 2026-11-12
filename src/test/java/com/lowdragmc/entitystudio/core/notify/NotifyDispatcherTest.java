package com.lowdragmc.entitystudio.core.notify;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * {@link NotifyDispatcher}: Unreal's order, one table of windows, the state a window carries
 * from begin to end, and a type that throws being survived rather than obeyed.
 */
class NotifyDispatcherTest {

    private static final Object SOURCE = "clip";

    private static void queue(NotifyQueue queue, NotifyEvent event, float atTime, boolean reachedEnd) {
        queue.add(event, SOURCE, "clip", 1f, atTime, reachedEnd, true, 0);
    }

    private static void queue(NotifyQueue queue, NotifyEvent event, int montageId) {
        queue.add(event, SOURCE, "clip", 1f, event.time(), false, true, montageId);
    }

    /** Every delivery, as {@code label:PHASE}. */
    private static List<String> listen(NotifyDispatcher dispatcher) {
        List<String> seen = new ArrayList<>();
        dispatcher.addListener(fire -> seen.add(fire.name() + ":" + fire.phase()));
        return seen;
    }

    @Test
    void anInstantFiresOncePerCrossingInQueueOrder() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        TestNotifies.Recording a = new TestNotifies.Recording("a");
        TestNotifies.Recording b = new TestNotifies.Recording("b");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.point(0.5f, b), 0.5f, false);
        queue(queue, TestNotifies.point(0.2f, a), 0.2f, false);
        List<String> seen = listen(dispatcher);
        dispatcher.dispatch(queue, 0.5f);
        assertEquals(List.of("b:POINT", "a:POINT"), seen, "queue order — the queue was built in crossing order");
        assertEquals(List.of("POINT:b"), b.calls);
        assertEquals(List.of("POINT:a"), a.calls);
        assertTrue(queue.isEmpty(), "the dispatch drained the queue");
    }

    @Test
    void aStateBeginsTicksAndEndsWithItsStatePassedAlong() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        TestNotifies.RecordingState w = new TestNotifies.RecordingState("w");
        NotifyEvent window = TestNotifies.state(0.3f, 0.2f, w);
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 0.4f, false);
        dispatcher.dispatch(queue, 0.1f);
        queue(queue, window, 0.6f, true);
        dispatcher.dispatch(queue, 0.2f);
        dispatcher.dispatch(queue, 0.2f); // not mentioned: gone
        assertEquals(List.of("BEGIN:w:0.2", "TICK:w:0.1", "TICK:w:0.2", "END:w:true:ticks=2"), w.calls);
        assertEquals(0, dispatcher.activeCount());
    }

    @Test
    void aStateCutShortEndsWithReachedEndFalse() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        TestNotifies.RecordingState w = new TestNotifies.RecordingState("w");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.state(0.3f, 0.5f, w), 0.4f, false);
        dispatcher.dispatch(queue, 0.1f);
        dispatcher.dispatch(queue, 0.1f); // vanished without ever reaching its end
        assertEquals("END:w:false:ticks=1", w.calls.get(w.calls.size() - 1));
    }

    @Test
    void endsComeBeforeBeginsAndBeforeTicks() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyEvent first = TestNotifies.state(0.1f, 0.2f, "first");
        NotifyEvent second = TestNotifies.state(0.3f, 0.2f, "second");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, first, 0.2f, false);
        dispatcher.dispatch(queue, 0.1f);
        seen.clear();
        queue(queue, second, 0.35f, false); // first is gone, second is new, in one update
        dispatcher.dispatch(queue, 0.15f);
        assertEquals(List.of("first:END", "second:BEGIN", "second:TICK"), seen);
    }

    @Test
    void oneEventIsOneWindowHoweverManyTimesItIsQueued() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyEvent window = TestNotifies.state(0.3f, 0.2f, "w");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 0.4f, false);
        queue(queue, window, 0.45f, false); // a second player on the same clip
        dispatcher.dispatch(queue, 0.1f);
        assertEquals(List.of("w:BEGIN", "w:TICK"), seen);
        assertEquals(1, dispatcher.activeCount());
    }

    /** The editor rebuilds the asset on every edit; the id is what says "the same window". */
    @Test
    void theSameWindowFromARebuiltClipIsStillOneWindow() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyEvent before = TestNotifies.state(0.3f, 0.2f, "w");
        NotifyEvent after = NotifyEvent.state(before.id(), 0.3f, 0.2f, 0, new TestNotifies.NamedState("w"));
        assertNotEquals(before, after, "a different record …");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, before, 0.4f, false);
        dispatcher.dispatch(queue, 0.1f);
        queue(queue, after, 0.45f, false);
        dispatcher.dispatch(queue, 0.05f);
        assertEquals(List.of("w:BEGIN", "w:TICK", "w:TICK"), seen, "… but the same window: no second begin");
    }

    @Test
    void instanceIdsAreStablePerActivation() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<Integer> ids = new ArrayList<>();
        dispatcher.addListener(fire -> ids.add(fire.instanceId()));
        NotifyEvent window = TestNotifies.state(0.3f, 0.2f, "w");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 0.4f, false);
        dispatcher.dispatch(queue, 0.1f);
        queue(queue, window, 0.45f, false);
        dispatcher.dispatch(queue, 0.05f);
        dispatcher.dispatch(queue, 0.05f);
        assertEquals(4, ids.size(), "begin, tick, tick, end");
        assertEquals(1, ids.stream().distinct().count(), "one activation, one id");
        queue(queue, window, 0.4f, false);
        dispatcher.dispatch(queue, 0.1f);
        assertNotEquals(ids.get(0), ids.get(4), "the next activation gets a fresh id");
    }

    @Test
    void endAllCutsEveryOpenWindowShort() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        TestNotifies.RecordingState a = new TestNotifies.RecordingState("a");
        TestNotifies.RecordingState b = new TestNotifies.RecordingState("b");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.state(0.1f, 0.5f, a), 0.2f, false);
        queue(queue, TestNotifies.state(0.1f, 0.5f, b), 0.2f, false);
        dispatcher.dispatch(queue, 0.1f);
        dispatcher.endAll();
        assertEquals(0, dispatcher.activeCount());
        assertEquals("END:a:false:ticks=1", a.calls.get(a.calls.size() - 1));
        assertEquals("END:b:false:ticks=1", b.calls.get(b.calls.size() - 1));
    }

    /** A notify may stop the animation from inside its own delivery; nothing ends twice. */
    @Test
    void aNotifyThatEndsEverythingMidDispatchIsSurvived() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        StateNotify<Void> stopper = new StateNotify<>() {
            @Override
            public NotifyType<?> type() {
                return TestNotifies.NamedState.TYPE;
            }

            @Override
            public String label() {
                return "stopper";
            }

            @Override
            public Void begin(NotifyContext ctx) {
                dispatcher.endAll(); // the animation stops from inside the begin
                return null;
            }

            @Override
            public void end(NotifyContext ctx, Void state) {}

            @Override
            public CompoundTag save() {
                return new CompoundTag();
            }

            @Override
            public void load(CompoundTag tag) {}
        };
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.state(0.1f, 0.5f, stopper), 0.2f, false);
        queue(queue, TestNotifies.state(0.1f, 0.5f, "other"), 0.2f, false);
        assertDoesNotThrow(() -> dispatcher.dispatch(queue, 0.1f));
        assertEquals(0, dispatcher.activeCount());
        assertEquals(1, seen.stream().filter("stopper:END"::equals).count(), "ended once, from inside");
        assertEquals(1, seen.stream().filter("other:END"::equals).count());
        assertFalse(seen.contains("other:TICK"), "nothing ticked after everything ended");
    }

    @Test
    void oneWindowFromTwoMontagePlaysIsTwoWindows() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyEvent window = TestNotifies.state(0.3f, 0.2f, "w");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 7);
        queue(queue, window, 8);
        dispatcher.dispatch(queue, 0.1f);
        assertEquals(2, dispatcher.activeCount());
        assertEquals(2, seen.stream().filter("w:BEGIN"::equals).count());
    }

    @Test
    void endWhereEndsWhatItPicksOutAndLeavesTheRestRunning() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyEvent clipWindow = TestNotifies.state(0.3f, 0.2f, "clip");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.state(0.3f, 0.2f, "montage"), 7);
        queue(queue, clipWindow, 0);
        dispatcher.dispatch(queue, 0.1f);
        seen.clear();
        dispatcher.endWhere(ref -> ref.montageInstanceId() != 0);
        assertEquals(List.of("montage:END"), seen);
        assertEquals(1, dispatcher.activeCount());
        assertTrue(dispatcher.isActive(clipWindow), "the clip's window is still open");
    }

    /**
     * ⭐ <b>A window handed to another dispatcher is still the one window</b>: no END where it was, no
     * second BEGIN where it went, its state carried across, and one END when it really closes. The
     * clip's own window stays behind, running.
     */
    @Test
    void aHandedOverWindowNeitherEndsNorBeginsAgainAndEndsOnceWithItsState() {
        NotifyDispatcher frame = new NotifyDispatcher();
        NotifyDispatcher tick = new NotifyDispatcher();
        TestNotifies.RecordingState held = new TestNotifies.RecordingState("held");
        NotifyEvent window = TestNotifies.state(0.1f, 0.5f, held);
        NotifyEvent clipWindow = TestNotifies.state(0.1f, 0.5f, "clip");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 7);
        queue(queue, clipWindow, 0);
        frame.dispatch(queue, 0.1f);

        frame.handOver(ref -> ref.montageInstanceId() != 0, tick);
        assertEquals(1, frame.activeCount(), "the clip's window stays where it was");
        assertEquals(1, tick.activeCount());

        queue(queue, window, 7);
        tick.dispatch(queue, 0.1f);
        tick.dispatch(new NotifyQueue(), 0.1f);
        assertEquals(
                List.of("BEGIN:held:0.5", "TICK:held:0.1", "TICK:held:0.1", "END:held:false:ticks=2"),
                held.calls,
                "begun once on one side, ended once on the other, the same state throughout");
        assertEquals(0, tick.activeCount());
    }

    /**
     * A type that throws is logged once and <b>keeps being called</b>: the window whose begin
     * threw still gets its tick and its end, and the notify after it is not silenced.
     */
    @Test
    void aThrowingTypeIsSurvivedAndStillGetsItsEnd() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        TestNotifies.Bomb bomb = new TestNotifies.Bomb();
        TestNotifies.InstantBomb instant = new TestNotifies.InstantBomb();
        TestNotifies.Recording calm = new TestNotifies.Recording("calm");
        NotifyEvent window = TestNotifies.state(0.1f, 0.3f, bomb);
        NotifyQueue queue = new NotifyQueue();
        queue(queue, window, 0.2f, false);
        queue(queue, TestNotifies.point(0.15f, instant), 0.15f, false);
        queue(queue, TestNotifies.point(0.18f, calm), 0.18f, false);
        assertDoesNotThrow(() -> dispatcher.dispatch(queue, 0.1f));
        queue(queue, TestNotifies.point(0.25f, instant), 0.25f, false);
        assertDoesNotThrow(() -> dispatcher.dispatch(queue, 0.1f)); // the window vanished: end
        assertEquals(
                List.of("BEGIN:es_test:bomb", "TICK:es_test:bomb", "END:es_test:bomb:false"),
                bomb.calls,
                "every phase was attempted despite every phase throwing");
        assertEquals(2, instant.calls, "a throwing instant is still called next time");
        assertEquals(List.of("POINT:calm"), calm.calls, "and a type that behaves is untouched");
        assertTrue(seen.contains("es_test:bomb:END"), "listeners saw the end too: " + seen);
    }

    /** The preview honours an event's Fire In Editor; the listeners still see the crossing. */
    @Test
    void aPreviewSkipsAnEventThatSaysNotInTheEditor() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        dispatcher.env().setEditorPreview(true);
        List<String> seen = listen(dispatcher);
        TestNotifies.Recording shy = new TestNotifies.Recording("shy");
        TestNotifies.Recording bold = new TestNotifies.Recording("bold");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.point(0.2f, shy).withFireInEditor(false), 0.2f, false);
        queue(queue, TestNotifies.point(0.3f, bold), 0.3f, false);
        dispatcher.dispatch(queue, 0.1f);
        assertTrue(shy.calls.isEmpty(), "not in a preview");
        assertEquals(List.of("POINT:bold"), bold.calls);
        assertEquals(List.of("shy:POINT", "bold:POINT"), seen, "the timeline still lights both");

        NotifyDispatcher world = new NotifyDispatcher();
        queue(queue, TestNotifies.point(0.2f, shy).withFireInEditor(false), 0.2f, false);
        world.dispatch(queue, 0.1f);
        assertEquals(List.of("POINT:shy"), shy.calls, "in the world it fires");
    }

    /** An unknown type is never called; the listeners still hear the crossing. */
    @Test
    void anUnknownTypeIsDeliveredToListenersOnly() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> seen = listen(dispatcher);
        NotifyQueue queue = new NotifyQueue();
        queue(queue, NotifyEvent.of(1, 0.2f, 0f, 0, new UnknownNotify("addon:x", NotifyKind.INSTANT)), 0.2f, false);
        assertDoesNotThrow(() -> dispatcher.dispatch(queue, 0.1f));
        assertEquals(List.of("addon:x:POINT"), seen);
    }

    /** What the context carries: the host, the named target, the environment, the crossing. */
    @Test
    void theContextCarriesWhatTheDispatcherWasGiven() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        Object host = new Object();
        NamedNotifyTarget target = ctx -> {};
        dispatcher.setHost(host);
        dispatcher.setNamedTarget(target);
        TestNotifies.Recording recording = new TestNotifies.Recording("r");
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.point(0.2f, recording), 0.2f, false);
        dispatcher.dispatch(queue, 0.1f);
        NotifyContext ctx = recording.contexts.get(0);
        assertSame(host, ctx.host());
        assertSame(target, ctx.namedTarget());
        assertSame(dispatcher.env(), ctx.env());
        assertEquals("clip", ctx.sourceName());
        assertEquals(0.2f, ctx.atTime(), 1e-6f);
    }

    /** A named notify reaches the named target with the phase and the name. */
    @Test
    void aNamedNotifyReachesTheNamedTarget() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        List<String> heard = new ArrayList<>();
        dispatcher.setNamedTarget(ctx -> heard.add(ctx.name() + ":" + ctx.phase()));
        NotifyQueue queue = new NotifyQueue();
        queue(queue, TestNotifies.point(0.2f, "footstep"), 0.2f, false);
        queue(queue, TestNotifies.state(0.3f, 0.2f, "window"), 0.35f, false);
        dispatcher.dispatch(queue, 0.1f);
        assertEquals(List.of("footstep:POINT", "window:BEGIN", "window:TICK"), heard);
    }
}
