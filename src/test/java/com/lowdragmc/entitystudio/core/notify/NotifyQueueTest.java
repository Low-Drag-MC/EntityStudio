package com.lowdragmc.entitystudio.core.notify;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NotifyQueue}: Unreal's queue-time filters ({@code FAnimNotifyQueue::AddAnimNotifiesToDest},
 * {@code AnimNotifyQueue.cpp:53-78}), one assertion each, and the state-uniqueness rule.
 */
class NotifyQueueTest {

    private static final Object CLIP = new Object();

    private static NotifyQueue add(NotifyQueue queue, NotifyEvent event, float weight, boolean leader) {
        queue.add(event, CLIP, weight, 0f, false, leader, 0);
        return queue;
    }

    @Test
    void aFollowerIsSkippedUnlessTheEventAllowsIt() {
        NotifyEvent silent = NotifyEvent.point(0.1f, "a");
        NotifyEvent loud = NotifyEvent.point(0.1f, "b").withTriggerOnFollower(true);
        NotifyQueue queue = new NotifyQueue();
        add(queue, silent, 1f, false);
        add(queue, loud, 1f, false);
        assertEquals(1, queue.size());
        assertEquals("b", queue.refs().get(0).event().name());
        add(queue, silent, 1f, true);
        assertEquals(2, queue.size(), "the leader's is taken");
    }

    @Test
    void aDedicatedServerSkipsWhatOptedOut() {
        NotifyEvent everywhere = NotifyEvent.point(0.1f, "a");
        NotifyEvent clientOnly = NotifyEvent.point(0.1f, "b").withTriggerOnDedicatedServer(false);
        NotifyQueue queue = new NotifyQueue();
        queue.setDedicatedServer(true);
        add(queue, everywhere, 1f, true);
        add(queue, clientOnly, 1f, true);
        assertEquals(1, queue.size());
        assertEquals("a", queue.refs().get(0).event().name());
        NotifyQueue client = new NotifyQueue();
        add(client, clientOnly, 1f, true);
        assertEquals(1, client.size(), "and a client takes it");
    }

    @Test
    void aSourceBelowTheWeightThresholdDoesNotFire() {
        NotifyEvent picky = NotifyEvent.point(0.1f, "a").withTriggerWeightThreshold(0.5f);
        NotifyQueue queue = new NotifyQueue();
        add(queue, picky, 0.4f, true);
        assertTrue(queue.isEmpty());
        add(queue, picky, 0.5f, true);
        assertEquals(1, queue.size(), "at the threshold it fires");
        assertTrue(add(new NotifyQueue(), NotifyEvent.point(0.1f, "z"), 0f, true).isEmpty(),
                "weight zero never passes the default threshold");
    }

    @Test
    void chanceZeroNeverFiresAndAStateNeverRolls() {
        NotifyEvent never = NotifyEvent.point(0.1f, "a").withTriggerChance(0f);
        NotifyEvent window = NotifyEvent.state(0.1f, 0.2f, "w").withTriggerChance(0f);
        NotifyQueue queue = new NotifyQueue();
        for (int i = 0; i < 50; i++) {
            add(queue, never, 1f, true);
        }
        assertTrue(queue.isEmpty());
        add(queue, window, 1f, true);
        assertEquals(1, queue.size(), "a state ignores its chance");
    }

    @Test
    void aStateIsQueuedOncePerUpdateAndRemembersReachingItsEnd() {
        NotifyEvent w = NotifyEvent.state(0.1f, 0.2f, "w");
        NotifyQueue queue = new NotifyQueue();
        queue.add(w, CLIP, 1f, 0.2f, false, true, 0);
        queue.add(w, CLIP, 1f, 0.4f, true, true, 0);
        queue.add(w, CLIP, 1f, 0.5f, false, true, 0);
        assertEquals(1, queue.size());
        assertTrue(queue.refs().get(0).reachedEnd(), "the crossing that saw the end wins");
        assertEquals(0.4f, queue.refs().get(0).atTime(), 1e-6f);
    }

    @Test
    void aPointIsQueuedEveryTimeItIsCrossed() {
        NotifyEvent p = NotifyEvent.point(0.1f, "p");
        NotifyQueue queue = new NotifyQueue();
        add(queue, p, 1f, true);
        add(queue, p, 1f, true);
        assertEquals(2, queue.size(), "two laps, two footsteps");
    }

    @Test
    void addAllKeepsStatesUniqueAcrossQueues() {
        NotifyEvent w = NotifyEvent.state(0.1f, 0.2f, "w");
        NotifyEvent p = NotifyEvent.point(0.1f, "p");
        NotifyQueue a = add(add(new NotifyQueue(), w, 1f, true), p, 1f, true);
        NotifyQueue b = add(add(new NotifyQueue(), w, 1f, true), p, 1f, true);
        a.addAll(b);
        assertEquals(3, a.size(), "the window once, the point twice");
    }

    /**
     * ⚠️ "The same state" is the same window <b>from the same montage play</b>. Two plays of one
     * montage — two slot tracks, or a group that does not stop its previous — each open their own
     * window, which is what the instance id travels for; two clip players on one clip are both
     * id 0 and do share one, as {@code AddUnique} has it.
     */
    @Test
    void aWindowFromTwoMontagePlaysIsTwoAndFromTwoClipPlayersIsOne() {
        NotifyEvent w = NotifyEvent.state(0.1f, 0.2f, "w");
        NotifyQueue montages = new NotifyQueue();
        montages.add(w, CLIP, 1f, 0.2f, false, true, 1);
        montages.add(w, CLIP, 1f, 0.2f, false, true, 2);
        assertEquals(2, montages.size(), "two plays, two windows");
        montages.add(w, CLIP, 1f, 0.3f, false, true, 1);
        assertEquals(2, montages.size(), "and one play crossing it twice in a step is still one");

        NotifyQueue clips = new NotifyQueue();
        clips.add(w, CLIP, 1f, 0.2f, false, true, 0);
        clips.add(w, CLIP, 1f, 0.2f, false, true, 0);
        assertEquals(1, clips.size(), "two clip players on one clip share it");
    }

    /** {@link NotifyQueue#addAll} tells the plays apart by the same rule {@code add} uses. */
    @Test
    void addAllTellsTwoMontagePlaysApartToo() {
        NotifyEvent w = NotifyEvent.state(0.1f, 0.2f, "w");
        NotifyQueue first = new NotifyQueue();
        first.add(w, CLIP, 1f, 0.2f, false, true, 1);
        NotifyQueue second = new NotifyQueue();
        second.add(w, CLIP, 1f, 0.2f, false, true, 2);
        NotifyQueue sameAgain = new NotifyQueue();
        sameAgain.add(w, CLIP, 1f, 0.4f, false, true, 1);

        first.addAll(second);
        assertEquals(2, first.size(), "another play's window is not this one's");
        first.addAll(sameAgain);
        assertEquals(2, first.size(), "but this play's own is");
    }

    @Test
    void resetForgetsEverything() {
        NotifyQueue queue = add(new NotifyQueue(), NotifyEvent.point(0.1f, "p"), 1f, true);
        queue.reset();
        assertTrue(queue.isEmpty());
    }
}
