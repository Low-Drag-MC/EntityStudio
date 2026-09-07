package com.lowdragmc.entitystudio.core.montage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Segment and slot-track arithmetic against {@code FAnimSegment} / {@code FAnimTrack}. */
class MontageSegmentTest {

    private static final float EPS = 1e-5f;

    @Test
    void lengthIsLapsOverTheAbsoluteRate() {
        assertEquals(2f, new MontageSegment("c", 0f, 0f, 2f, 1f, 1).length(), EPS);
        assertEquals(1f, new MontageSegment("c", 0f, 0f, 2f, 2f, 1).length(), EPS);
        assertEquals(1f, new MontageSegment("c", 0f, 0f, 2f, -2f, 1).length(), EPS);
        assertEquals(6f, new MontageSegment("c", 0f, 0f, 2f, 1f, 3).length(), EPS);
        assertEquals(1.5f, new MontageSegment("c", 0f, 0.5f, 2f, 1f, 1).length(), EPS);
    }

    @Test
    void aRateTooSmallToDivideByReadsAsOne() {
        MontageSegment segment = new MontageSegment("c", 0f, 0f, 2f, 0f, 1);
        assertEquals(1f, segment.validPlayRate(), 0f);
        assertEquals(2f, segment.length(), EPS);
    }

    /**
     * The bare-field form the editor's own segment asks every frame, and the record's, both against
     * the <b>number</b> — near-zero rate and all. A timeline that draws a segment one length and
     * plays it another is what this is here to catch.
     *
     * <p>⚠️ Against the literal, never against each other: {@code length()} is one line calling
     * {@code lengthOf}, so comparing the two asserted nothing at all — an arithmetic slip would
     * have moved both sides of the equals together and stayed green.
     */
    @Test
    void bothSpellingsOfTheLengthAgreeWithTheArithmetic() {
        // animStart, animEnd, rate, laps, expected length
        float[][] cases = {
                {0f, 2f, 1f, 1, 2f},
                {0f, 2f, 2f, 1, 1f},
                {0f, 2f, -2f, 1, 1f},              // backwards takes just as long
                {0f, 2f, 1f, 3, 6f},
                {0.5f, 2f, 1f, 1, 1.5f},
                {0f, 2f, 0f, 1, 2f},               // a rate too small to divide by reads as one
                {0.25f, 1.75f, -0.5f, 4, 12f},
        };
        for (float[] c : cases) {
            String where = "animStart " + c[0] + " animEnd " + c[1] + " rate " + c[2] + " laps " + (int) c[3];
            MontageSegment segment = new MontageSegment("c", 0f, c[0], c[1], c[2], (int) c[3]);
            assertEquals(c[4], segment.length(), EPS, where);
            assertEquals(c[4], MontageSegment.lengthOf(c[0], c[1], c[2], (int) c[3]), EPS,
                    "the bare-field spelling, " + where);
        }
    }

    @Test
    void trackPositionConvertsToClipTimeForwardBackwardAndAcrossLaps() {
        MontageSegment forward = new MontageSegment("c", 1f, 0.5f, 1.5f, 1f, 1);
        assertEquals(0.75f, forward.animPositionAt(1.25f), EPS);

        MontageSegment fast = new MontageSegment("c", 1f, 0.5f, 1.5f, 2f, 1);
        assertEquals(1.0f, fast.animPositionAt(1.25f), EPS);

        MontageSegment backward = new MontageSegment("c", 1f, 0.5f, 1.5f, -1f, 1);
        assertEquals(1.25f, backward.animPositionAt(1.25f), EPS);   // animEnd − 0.25

        MontageSegment looping = new MontageSegment("c", 0f, 0f, 1f, 1f, 3);
        assertEquals(0.5f, looping.animPositionAt(2.5f), EPS);
        assertEquals(0f, looping.animPositionAt(1f), EPS);          // Fmod lands on the lap start
    }

    @Test
    void theUncheckedConversionCapsAtTheLastLapAndCountsBackwardsLapsDownFromTheEnd() {
        MontageSegment looping = new MontageSegment("c", 0f, 0f, 1f, 1f, 3);
        assertEquals(0.5f, looping.convertTrackPosToAnimPos(2.5f), EPS);
        assertEquals(1f, looping.convertTrackPosToAnimPos(3f), EPS);        // lap capped at 2 → 1.0
        assertEquals(1.5f, looping.convertTrackPosToAnimPos(3.5f), EPS);    // past the end: last lap, unclamped

        MontageSegment backward = new MontageSegment("c", 0f, 0f, 1f, -1f, 2);
        assertEquals(0.75f, backward.convertTrackPosToAnimPos(0.25f), EPS);
        assertEquals(0.5f, backward.convertTrackPosToAnimPos(1.5f), EPS);   // second lap, again from the end
    }

    @Test
    void inRangeIsInclusiveAtBothEnds() {
        MontageSegment segment = new MontageSegment("c", 1f, 0f, 2f, 1f, 1);
        assertTrue(segment.isInRange(1f));
        assertTrue(segment.isInRange(3f));
        assertFalse(segment.isInRange(0.999f));
        assertFalse(segment.isInRange(3.001f));
    }

    @Test
    void nonsenseIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new MontageSegment("c", -0.1f, 0f, 1f, 1f, 1));
        assertThrows(IllegalArgumentException.class, () -> new MontageSegment("c", 0f, 1f, 0.5f, 1f, 1));
        assertThrows(IllegalArgumentException.class, () -> new MontageSegment("c", 0f, 0f, 1f, 1f, 0));
        assertThrows(IllegalArgumentException.class, () -> new MontageSegment("c", 0f, 0f, 1f, Float.NaN, 1));
    }

    @Test
    void aClipRangeLongerThanTheClipIsOutOfDate() {
        MontageSegment segment = new MontageSegment("c", 0f, 0f, 2f, 1f, 1);
        assertFalse(segment.isPlayLengthOutOfDate(2f));
        assertTrue(segment.isPlayLengthOutOfDate(1.5f));
    }

    @Test
    void aTrackIsAsLongAsItsFurthestSegmentEnd() {
        MontageSlotTrack track = new MontageSlotTrack("DefaultSlot", List.of(
                new MontageSegment("a", 0f, 0f, 1f, 1f, 1),
                new MontageSegment("b", 1f, 0f, 0.5f, 1f, 1)));
        assertEquals(1.5f, track.length(), EPS);
        assertEquals(0f, new MontageSlotTrack("empty").length(), 0f);
    }

    @Test
    void onTheSharedInstantTheLaterSegmentWins() {
        MontageSlotTrack track = new MontageSlotTrack("DefaultSlot", List.of(
                new MontageSegment("a", 0f, 0f, 1f, 1f, 1),
                new MontageSegment("b", 1f, 0f, 1f, 1f, 1)));
        assertEquals(0, track.segmentIndexAt(0.5f));
        assertEquals(1, track.segmentIndexAt(1f));
        assertEquals(1, track.segmentIndexAt(2f));
        assertEquals(-1, track.segmentIndexAt(2.5f));
        assertNull(track.segmentAt(-1f));
        assertSame(track.segments().get(1), track.segmentAt(1f));
    }

    // Packing segments end to end from 0 is the EDITOR's job — MontageDocument.collapse, covered by
    // MontageDocumentTest. The runtime does not assume it: a gap simply plays the bind pose, which
    // is what segmentIndexAt returning -1 above says.

    @Test
    void aSlotTrackNeedsAName() {
        assertThrows(IllegalArgumentException.class, () -> new MontageSlotTrack(""));
    }
}
