package com.lowdragmc.entitystudio.core.notify;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NotifyQueue}'s four gates and its once-per-update rule for windows. */
class NotifyQueueTest {

    private static final Object SOURCE = "clip";

    private static void add(NotifyQueue queue, NotifyEvent event, float weight, boolean leader, int montageId) {
        queue.add(event, SOURCE, "clip", weight, event.time(), false, leader, montageId);
    }

    @Test
    void aFollowerIsSkippedUnlessTheEventAllowsIt() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent event = TestNotifies.point(0.5f, "a");
        add(queue, event, 1f, false, 0);
        assertTrue(queue.isEmpty(), "a follower's notify is dropped");
        add(queue, event.withTriggerOnFollower(true), 1f, false, 0);
        assertEquals(1, queue.size());
    }

    @Test
    void aDedicatedServerSkipsWhatOptedOut() {
        NotifyQueue queue = new NotifyQueue();
        queue.setDedicatedServer(true);
        NotifyEvent sound = TestNotifies.point(0.5f, "a").withTriggerOnDedicatedServer(false);
        add(queue, sound, 1f, true, 0);
        assertTrue(queue.isEmpty());
        add(queue, TestNotifies.point(0.5f, "b"), 1f, true, 0);
        assertEquals(1, queue.size());
        queue.setDedicatedServer(false);
        add(queue, sound, 1f, true, 0);
        assertEquals(2, queue.size(), "off a dedicated server it fires");
    }

    @Test
    void aSourceBelowTheWeightThresholdDoesNotFire() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent event = TestNotifies.point(0.5f, "a").withTriggerWeightThreshold(0.5f);
        add(queue, event, 0.4f, true, 0);
        assertTrue(queue.isEmpty());
        add(queue, event, 0.5f, true, 0);
        assertEquals(1, queue.size(), "at the threshold it fires");
    }

    @Test
    void chanceZeroNeverFiresAndAStateNeverRolls() {
        NotifyQueue queue = new NotifyQueue();
        add(queue, TestNotifies.point(0.5f, "a").withTriggerChance(0f), 1f, true, 0);
        assertTrue(queue.isEmpty());
        add(queue, TestNotifies.state(0.5f, 0.2f, "w").withTriggerChance(0f), 1f, true, 0);
        assertEquals(1, queue.size(), "a window is never a dice roll");
    }

    @Test
    void aStateIsQueuedOncePerUpdateAndRemembersReachingItsEnd() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent window = TestNotifies.state(0.5f, 0.2f, "w");
        queue.add(window, SOURCE, "clip", 1f, 0.6f, false, true, 0);
        queue.add(window, SOURCE, "clip", 1f, 0.8f, true, true, 0);
        assertEquals(1, queue.size());
        assertTrue(queue.refs().get(0).reachedEnd(), "the later crossing knew more");
    }

    @Test
    void anInstantIsQueuedEveryTimeItIsCrossed() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent event = TestNotifies.point(0.5f, "a");
        add(queue, event, 1f, true, 0);
        add(queue, event, 1f, true, 0);
        assertEquals(2, queue.size());
    }

    @Test
    void addAllKeepsStatesUniqueAcrossQueues() {
        NotifyQueue a = new NotifyQueue();
        NotifyQueue b = new NotifyQueue();
        NotifyEvent window = TestNotifies.state(0.5f, 0.2f, "w");
        add(a, window, 1f, true, 0);
        add(b, window, 1f, true, 0);
        add(b, TestNotifies.point(0.5f, "p"), 1f, true, 0);
        a.addAll(b);
        assertEquals(2, a.size());
    }

    /** Identity is the event id + the asset + the montage play, not the event object. */
    @Test
    void aWindowFromTwoMontagePlaysIsTwoAndFromTwoClipPlayersIsOne() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent window = TestNotifies.state(0.5f, 0.2f, "w");
        add(queue, window, 1f, true, 7);
        add(queue, window, 1f, true, 8);
        assertEquals(2, queue.size(), "two plays of one montage are two windows");
        add(queue, window.withTime(0.5f), 1f, true, 7);   // a rebuilt event with the same id
        assertEquals(2, queue.size(), "a rebuilt clip's event is the same window");
        queue.reset();
        add(queue, window, 1f, true, 0);
        add(queue, window, 1f, true, 0);
        assertEquals(1, queue.size(), "two clip players on one clip share one window");
    }

    @Test
    void theSameIdOnAnotherAssetIsAnotherWindow() {
        NotifyQueue queue = new NotifyQueue();
        NotifyEvent window = TestNotifies.state(0.5f, 0.2f, "w");
        queue.add(window, "walk", "walk", 1f, 0.6f, false, true, 0);
        queue.add(window, "run", "run", 1f, 0.6f, false, true, 0);
        assertEquals(2, queue.size(), "ids are unique within an asset, not across them");
    }

    @Test
    void resetForgetsEverything() {
        NotifyQueue queue = new NotifyQueue();
        // set, so that "reset leaves it alone" is a claim about reset and not about the field's
        // initial value: asserting false on a flag nobody had turned on tested nothing
        queue.setDedicatedServer(true);
        add(queue, TestNotifies.point(0.5f, "a"), 1f, true, 0);
        assertEquals(1, queue.size());
        queue.reset();
        assertTrue(queue.isEmpty());
        assertTrue(queue.isDedicatedServer(), "the flag is a setting, not queue content");
    }
}
