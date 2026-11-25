package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link PostPoseFrame.Tracker}: the rules a body's post-pose stages are told it jumped by — a tick's move further than
 * anything walks, or its mover saying so — the same two a blueprint's Rigid Body nodes are reset by.
 */
class PostPoseFrameTrackerTest {

    private static final int NONE = Integer.MIN_VALUE;

    @Test
    void theFirstSightIsNotAJump() {
        assertFalse(new PostPoseFrame.Tracker().sample(5, 1000, 64, -1000, NONE));
    }

    @Test
    void aTicksMoveFurtherThanEightBlocksIsAJumpAndAShorterOneIsNot() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        tracker.sample(1, 0, 0, 0, NONE);
        assertFalse(tracker.sample(2, 7.9, 0, 0, NONE), "a sprint is not a jump");
        assertTrue(tracker.sample(3, 7.9, 0, 8.1, NONE), "8.1 blocks in one tick is");
        assertFalse(tracker.sample(4, 8, 0, 8.1, NONE), "and the next tick from there is not");
    }

    @Test
    void sampledOnceATickWhateverTheFramesBetween() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        tracker.sample(1, 0, 0, 0, NONE);
        // the frames of tick 1 see the body where it is drawn, not where it was at the tick: they compare nothing
        assertFalse(tracker.sample(1, 20, 0, 0, NONE));
        assertFalse(tracker.sample(1, 40, 0, 0, NONE));
        assertTrue(tracker.sample(2, 9, 0, 0, NONE), "the next tick compares with tick 1's place");
    }

    @Test
    void aJumpItsMoverReportsCountsHoweverShort() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        assertFalse(tracker.sample(1, 0, 0, 0, 3), "the first count read is not a change");
        assertFalse(tracker.sample(2, 0.5, 0, 0, 3));
        assertTrue(tracker.sample(3, 1, 0, 0, 4), "one more teleport, one block away");
        assertFalse(tracker.sample(4, 1, 0, 0, 4));
        assertFalse(tracker.sample(5, 1, 0, 0, NONE), "a mover gone is not a teleport");
        assertFalse(tracker.sample(6, 1, 0, 0, 9), "nor is one come back");
    }

    @Test
    void aTreeWithNoHostIsMovedWhenItIsMovedAndOnlyItsMoverCounts() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        assertFalse(tracker.sample(NONE, 0, 0, 0, NONE));
        assertFalse(tracker.sample(NONE, 100, 0, 0, NONE), "no ticks to compare across");
    }
}
