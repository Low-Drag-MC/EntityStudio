package com.lowdragmc.entitystudio.core.notify;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NotifyDispatcher}: the order Unreal's {@code TriggerAnimNotifies} makes its calls in, and
 * the bookkeeping that lets a state notify have a begin and an end at all.
 */
class NotifyDispatcherTest {

    private static final Object CLIP = new Object();

    /** A queue holding these crossings, in this order; a name ending in {@code !} reached its end. */
    private static NotifyQueue queueOf(NotifyEvent... events) {
        NotifyQueue queue = new NotifyQueue();
        for (NotifyEvent event : events) {
            queue.add(event, CLIP, 1f, 0f, false, true, 0);
        }
        return queue;
    }

    private static NotifyQueue reachedEnd(NotifyQueue queue, NotifyEvent event) {
        queue.add(event, CLIP, 1f, 0f, true, true, 0);
        return queue;
    }

    private static List<String> fired(NotifyDispatcher dispatcher, NotifyQueue queue, float dt) {
        List<String> out = new ArrayList<>();
        dispatcher.dispatch(queue, dt, fire -> out.add(fire.name() + ":" + fire.phase()
                + (fire.phase() == NotifyPhase.END ? (fire.reachedEnd() ? "!" : "x") : "")));
        return out;
    }

    @Test
    void aPointFiresOncePerCrossingInQueueOrder() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent a = NotifyEvent.point(0.1f, "a");
        NotifyEvent b = NotifyEvent.point(0.2f, "b");
        assertEquals(List.of("a:POINT", "b:POINT"), fired(dispatcher, queueOf(a, b), 0.1f));
        assertEquals(List.of(), fired(dispatcher, queueOf(), 0.1f), "nothing lingers");
    }

    /** Begin on first sight, tick every dispatch it is mentioned, end the first dispatch it is not. */
    @Test
    void aStateBeginsTicksAndEnds() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent w = NotifyEvent.state(0.1f, 0.5f, "w");
        assertEquals(List.of("w:BEGIN", "w:TICK"), fired(dispatcher, queueOf(w), 0.1f));
        assertEquals(List.of("w:TICK"), fired(dispatcher, queueOf(w), 0.1f));
        assertEquals(List.of("w:TICK"), fired(dispatcher, reachedEnd(queueOf(), w), 0.1f),
                "reported as reaching its end, still ticking");
        assertEquals(List.of("w:END!"), fired(dispatcher, queueOf(), 0.1f), "gone: ended, and it played through");
        assertEquals(0, dispatcher.activeCount());
    }

    /** A state that vanishes without ever reaching its end was cut short. */
    @Test
    void aStateCutShortEndsWithReachedEndFalse() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent w = NotifyEvent.state(0.1f, 0.5f, "w");
        fired(dispatcher, queueOf(w), 0.1f);
        assertEquals(List.of("w:ENDx"), fired(dispatcher, queueOf(), 0.1f));
    }

    /**
     * The order that matters: points, then ends, then begins, then ticks — a window replacing
     * another on the same frame sees the old one close before the new one opens.
     */
    @Test
    void endsComeBeforeBeginsAndBeforeTicks() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent old = NotifyEvent.state(0.0f, 0.3f, "old");
        NotifyEvent fresh = NotifyEvent.state(0.3f, 0.3f, "fresh");
        NotifyEvent p = NotifyEvent.point(0.3f, "p");
        fired(dispatcher, reachedEnd(queueOf(), old), 0.1f);   // old is active, and reached its end
        assertEquals(List.of("p:POINT", "old:END!", "fresh:BEGIN", "fresh:TICK"),
                fired(dispatcher, queueOf(p, fresh), 0.1f));
    }

    /** The same event mentioned twice in one queue is one state — two players, or two laps. */
    @Test
    void oneEventIsOneStateHoweverManyTimesItIsQueued() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent w = NotifyEvent.state(0.1f, 0.5f, "w");
        assertEquals(List.of("w:BEGIN", "w:TICK"), fired(dispatcher, queueOf(w, w), 0.1f));
        assertEquals(1, dispatcher.activeCount());
    }

    /**
     * "The same window" is name, lane and span — not identity. The editor rebuilds a clip on every
     * edit, and a window that ended and began again each time the author touched an unrelated key
     * would flicker for no reason; two windows that differ in where they sit are two.
     */
    @Test
    void theSameWindowFromARebuiltClipIsStillOneState() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent one = NotifyEvent.state(0.1f, 0.5f, "w");
        NotifyEvent again = NotifyEvent.state(0.1f, 0.5f, "w");
        NotifyEvent elsewhere = NotifyEvent.state(0.2f, 0.5f, "w");
        assertEquals(List.of("w:BEGIN", "w:TICK"), fired(dispatcher, queueOf(one), 0.1f));
        assertEquals(List.of("w:TICK"), fired(dispatcher, queueOf(again), 0.1f), "a rebuilt clip's copy continues it");
        assertEquals(List.of("w:BEGIN", "w:TICK", "w:TICK"), fired(dispatcher, queueOf(again, elsewhere), 0.1f),
                "a differently placed window with the same name is its own state");
        assertEquals(2, dispatcher.activeCount());
        assertTrue(dispatcher.isActive(one));
        assertTrue(dispatcher.isActive(elsewhere));
    }

    /** A state keeps one instance id from begin to end; a point gets a fresh one every crossing. */
    @Test
    void instanceIdsAreStablePerActivation() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent w = NotifyEvent.state(0.1f, 0.5f, "w");
        NotifyEvent p = NotifyEvent.point(0.1f, "p");
        List<NotifyFire> fires = new ArrayList<>();
        dispatcher.dispatch(queueOf(w, p), 0.1f, fires::add);
        dispatcher.dispatch(queueOf(w, p), 0.1f, fires::add);
        dispatcher.dispatch(queueOf(), 0.1f, fires::add);
        int begin = fires.stream().filter(f -> f.phase() == NotifyPhase.BEGIN).findFirst().orElseThrow().instanceId();
        int end = fires.stream().filter(f -> f.phase() == NotifyPhase.END).findFirst().orElseThrow().instanceId();
        assertEquals(begin, end, "one activation, one id");
        List<Integer> points = fires.stream().filter(f -> f.phase() == NotifyPhase.POINT).map(NotifyFire::instanceId).toList();
        assertNotEquals(points.get(0), points.get(1), "two crossings, two ids");
        assertTrue(fires.stream().filter(f -> f.phase() == NotifyPhase.TICK).allMatch(f -> f.instanceId() == begin));
    }

    /** The tick reports the dispatch's delta; the begin reports the window's length. */
    @Test
    void phasesCarryTheirNumbers() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent w = NotifyEvent.state(0.1f, 0.5f, "w");
        List<NotifyFire> fires = new ArrayList<>();
        dispatcher.dispatch(queueOf(w), 0.25f, fires::add);
        assertEquals(NotifyPhase.BEGIN, fires.get(0).phase());
        assertEquals(0.5f, fires.get(0).totalDuration(), 1e-6f);
        assertEquals(NotifyPhase.TICK, fires.get(1).phase());
        assertEquals(0.25f, fires.get(1).frameDelta(), 1e-6f);
    }

    @Test
    void endAllCutsEveryOpenWindowShort() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent a = NotifyEvent.state(0.1f, 0.5f, "a");
        NotifyEvent b = NotifyEvent.state(0.1f, 0.5f, "b");
        fired(dispatcher, reachedEnd(queueOf(b), a), 0.1f);
        List<String> out = new ArrayList<>();
        dispatcher.endAll(fire -> out.add(fire.name() + ":" + fire.phase() + (fire.reachedEnd() ? "!" : "x")));
        assertEquals(2, out.size());
        assertTrue(out.stream().allMatch(s -> s.endsWith("ENDx")), "cut short, whatever the last crossing said: " + out);
        assertEquals(0, dispatcher.activeCount());
    }

    /**
     * A sink runs author code, and that code may stop the animation — {@code endAll} on this very
     * dispatcher, from inside a dispatch. Nothing throws, and every state ends exactly once.
     */
    @Test
    void aSinkThatEndsEverythingMidDispatchIsSurvived() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyEvent a = NotifyEvent.state(0.1f, 0.5f, "a");
        NotifyEvent b = NotifyEvent.state(0.1f, 0.5f, "b");
        NotifyEvent c = NotifyEvent.state(0.1f, 0.5f, "c");
        fired(dispatcher, queueOf(a, b, c), 0.1f);
        List<String> out = new ArrayList<>();
        // a and b vanish; c stays. The first END a sink sees stops everything.
        dispatcher.dispatch(queueOf(c), 0.1f, fire -> {
            out.add(fire.name() + ":" + fire.phase());
            if (fire.phase() == NotifyPhase.END && out.stream().filter(s -> s.endsWith("END")).count() == 1) {
                dispatcher.endAll(f -> out.add(f.name() + ":" + f.phase() + "(all)"));
            }
        });
        assertEquals(0, dispatcher.activeCount());
        assertEquals(1, out.stream().filter(s -> s.startsWith("a:")).count(), "a ended once: " + out);
        assertEquals(1, out.stream().filter(s -> s.startsWith("b:")).count(), "b ended once: " + out);
        assertEquals(List.of("c:END(all)"), out.stream().filter(s -> s.startsWith("c:")).toList(),
                "c was ended by the stop, and not ticked afterwards: " + out);
    }

    /** The queue is drained by the dispatch, so nothing is delivered twice. */
    @Test
    void dispatchDrainsTheQueue() {
        NotifyDispatcher dispatcher = new NotifyDispatcher();
        NotifyQueue queue = queueOf(NotifyEvent.point(0.1f, "a"));
        fired(dispatcher, queue, 0.1f);
        assertTrue(queue.isEmpty());
        assertEquals(List.of(), fired(dispatcher, queue, 0.1f));
    }
}
