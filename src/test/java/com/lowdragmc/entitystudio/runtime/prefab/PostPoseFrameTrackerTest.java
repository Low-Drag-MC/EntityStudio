package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link PostPoseFrame.Tracker}: the rules a body's post-pose stages are told it jumped by — a tick's move further than
 * anything walks, or its mover saying so, the same two a blueprint's Rigid Body nodes are reset by — and the body put
 * somewhere rather than moved there.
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
        assertFalse(tracker.put(NONE, 0, 0, 0, 0, 0, 0, null, false));
        assertFalse(tracker.put(NONE, 100, 0, 0, 100, 0, 0, null, false), "nor a place set off a tick");
    }

    /**
     * A body put somewhere rather than moved there — its place and the place it is drawn eased from set together off its
     * tick (a teleport, a dismount, the server setting a player right), or its place set alone between two frames — counts
     * from the frame that shows it until the next tick has been drawn, however short the way; a tick's own move, eased
     * from where the last tick left it, does not, however long.
     */
    @Test
    void aBodyPutSomewhereCountsUntilTheNextTickIsDrawn() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        assertFalse(tracker.put(1, 0, 0, 0, 0, 0, 0, null, false), "the first sight is not a put");
        assertFalse(tracker.put(1, 0, 0, 0, 0, 0, 0, null, false));
        assertFalse(tracker.put(2, 0, 0, 3, 0, 0, 0, null, false), "a tick's move of three blocks");
        assertFalse(tracker.put(2, 0, 0, 3, 0, 0, 0, null, false));

        assertTrue(tracker.put(2, 0, 0, 4, 0, 0, 4, null, false), "a block further, put there at once");
        assertTrue(tracker.put(2, 0, 0, 4, 0, 0, 4, null, false), "the rest of its tick");
        assertTrue(tracker.put(3, 0, 0, 4.2, 0, 0, 4, null, false), "and the next");
        assertFalse(tracker.put(4, 0, 0, 4.4, 0, 0, 4.2, null, false), "then moving on");

        assertTrue(tracker.put(4, 0, 1, 5.4, 0, 0, 4.2, null, false), "its place set alone: eased there");
        assertTrue(tracker.put(5, 0, 1, 5.4, 0, 1, 5.4, null, false), "over the rest of its tick and the next");
        assertFalse(tracker.put(6, 0, 1, 5.4, 0, 1, 5.4, null, false));
    }

    /**
     * Set every frame along its way, as a sequence puts a body it moves, or set right by a little: not a put. Only a body
     * put further than {@link PostPoseFrame#PUT_DISTANCE} counts; nearer than that, it is a move.
     */
    @Test
    void aPlaceSetEveryFrameAlongTheWayOrSetRightByALittleIsNotAPut() {
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        double z = 0;
        for (int frame = 0; frame < 30; frame++) {
            z += 0.25; // 15 blocks a second at 60 frames
            assertFalse(tracker.put(frame / 3, 0, 0, z, 0, 0, z, null, false), "frame " + frame);
        }
        assertFalse(tracker.put(10, 0, 0, z + 0.4, 0, 0, z + 0.4, null, false), "set right by less than half a block");
    }

    @Test
    void gettingOnOrOffAMountOrIntoOrOutOfBedIsAPut() {
        Object boat = new Object();
        PostPoseFrame.Tracker tracker = new PostPoseFrame.Tracker();
        tracker.put(1, 0, 0, 0, 0, 0, 0, null, false);
        assertTrue(tracker.put(1, 0, 0, 0, 0, 0, 0, boat, false), "on");
        assertTrue(tracker.put(2, 1, 0.5, 0, 0, 0, 0, boat, false), "and eased into its seat over the next tick");
        assertFalse(tracker.put(3, 1, 0.5, 0, 1, 0.5, 0, boat, false), "sitting");
        assertTrue(tracker.put(3, 1, 0.5, 0, 1, 0.5, 0, null, false), "off");
        assertFalse(tracker.put(5, 1, 0.5, 0, 1, 0.5, 0, null, false));
        assertTrue(tracker.put(5, 1, 0.5, 0, 1, 0.5, 0, null, true), "into bed");
        assertFalse(tracker.put(7, 1, 0.5, 0, 1, 0.5, 0, null, true));
        assertTrue(tracker.put(7, 1, 0.5, 0, 1, 0.5, 0, null, false), "and out");
    }
}
