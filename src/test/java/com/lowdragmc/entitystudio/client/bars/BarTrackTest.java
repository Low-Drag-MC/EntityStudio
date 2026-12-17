package com.lowdragmc.entitystudio.client.bars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.combat.StatBar;
import org.junit.jupiter.api.Test;

/** A bar's fill eases to its value; a loss leaves a trail that holds, then drains; a gain leaves none. */
class BarTrackTest {

    private static final double FRAME = 1.0 / 60.0;

    private static BarTrack track() {
        return new BarTrack(new StatBar("test:bar", 0xFF0000, (body, system, into) -> false));
    }

    /** Frames from {@code from} to {@code to} seconds at the value given. */
    private static double run(BarTrack track, float value, float max, double from, double to) {
        double now = from;
        while (now < to) {
            now += FRAME;
            track.update(value, max, now);
        }
        return now;
    }

    @Test
    void theFirstValueIsDrawnAtOnce() {
        BarTrack track = track();
        track.update(10f, 20f, 0.0);
        assertEquals(0.5f, track.fill(), 1e-6f);
        assertEquals(0.5f, track.trail(), 1e-6f);
    }

    @Test
    void aLossEasesTheFillAndLeavesATrailThatHoldsThenDrains() {
        BarTrack track = track();
        track.update(20f, 20f, 0.0);
        track.update(10f, 20f, FRAME);
        assertTrue(
                track.fill() < 1f && track.fill() > 0.5f, "the fill eases down rather than jumping: " + track.fill());
        double now = run(track, 10f, 20f, FRAME, 0.5);
        assertEquals(0.5f, track.fill(), 0.01f, "the fill has reached the value");
        assertEquals(1f, track.trail(), 1e-6f, "the trail still holds where the bar was");
        now = run(track, 10f, 20f, now, BarTrack.TRAIL_HOLD + FRAME * 3);
        assertTrue(track.trail() < 1f, "the hold over, it drains: " + track.trail());
        run(track, 10f, 20f, now, 2.0);
        assertEquals(track.fill(), track.trail(), 1e-6f, "drained down to the fill, no further");
    }

    @Test
    void aLossDuringTheHoldHoldsAgain() {
        BarTrack track = track();
        track.update(20f, 20f, 0.0);
        double now = run(track, 15f, 20f, 0.0, 0.5);
        now = run(track, 10f, 20f, now, 1.0);
        assertEquals(1f, track.trail(), 1e-6f, "the trail of both losses is kept from where it began");
    }

    @Test
    void aGainLeavesNoTrail() {
        BarTrack track = track();
        track.update(5f, 20f, 0.0);
        double now = 0.0;
        for (int i = 0; i < 30; i++) {
            now += FRAME;
            track.update(20f, 20f, now);
            assertEquals(track.fill(), track.trail(), 1e-6f);
        }
        assertTrue(track.fill() > 0.95f, "the fill rose to the value: " + track.fill());
    }

    @Test
    void aLongPauseEasesNoMoreThanAQuarterSecondDoes() {
        BarTrack track = track();
        track.update(20f, 20f, 0.0);
        track.update(0f, 20f, 100.0);
        BarTrack quarter = track();
        quarter.update(20f, 20f, 0.0);
        quarter.update(0f, 20f, BarTrack.MAX_STEP);
        assertEquals(quarter.fill(), track.fill(), 1e-6f);
    }

    @Test
    void droppedIsALossOnlyOnceStarted() {
        BarTrack track = track();
        assertFalse(track.dropped(0f), "nothing to have lost from yet");
        track.update(10f, 20f, 0.0);
        assertTrue(track.dropped(9f));
        assertFalse(track.dropped(10f));
        assertFalse(track.dropped(11f));
    }

    @Test
    void theExtraIsShownAsItIsAndNeverPastTheBar() {
        BarTrack track = track();
        track.update(10f, 20f, 5f, 0.0);
        assertEquals(0.25f, track.extra(), 1e-6f);
        track.update(10f, 20f, 50f, FRAME);
        assertEquals(1f, track.extra(), 1e-6f, "more than the ceiling is the whole bar");
        track.update(10f, 20f, Float.NaN, FRAME * 2);
        assertEquals(0f, track.extra(), "a broken one is none");
        track.update(10f, 20f, FRAME * 3);
        assertEquals(0f, track.extra(), "a bar with no extra has none");
    }

    @Test
    void aBrokenValueOrCeilingDrawsEmpty() {
        BarTrack track = track();
        track.update(Float.NaN, 0f, 0.0);
        assertEquals(0f, track.fill());
        assertTrue(track.full(), "a bar with no ceiling is not 'not full'");
        track.update(5f, Float.POSITIVE_INFINITY, FRAME);
        assertEquals(0f, track.fill());
        track.update(30f, 20f, FRAME * 2);
        assertTrue(track.fill() <= 1f && track.trail() <= 1f, "over the ceiling is drawn full, not past it");
    }
}
