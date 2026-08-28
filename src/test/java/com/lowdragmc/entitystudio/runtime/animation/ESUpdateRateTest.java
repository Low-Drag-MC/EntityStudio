package com.lowdragmc.entitystudio.runtime.animation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Update Rate Optimization: which frames an entity's animation is recomputed on, and what the ones
 * in between show.
 *
 * <p>Everything here is arithmetic over a frame counter, which is exactly why it is a unit test:
 * every one of these properties is invisible in a screenshot and expensive to see in a profiler, and
 * three of them (the stagger, the anti-deadlock, the owed time) are the ones a from-memory
 * implementation leaves out.
 */
class ESUpdateRateTest {

    private static final float EPS = 1e-5f;

    /** Bigger than the first threshold: something filling the screen. */
    private static final float NEAR = 0.9f;
    /** Between the two: one frame of skip. */
    private static final float MID = 0.15f;
    /** Under both: two frames of skip. */
    private static final float FAR = 0.05f;

    /** Runs one frame and reports whether it evaluated. */
    private static boolean frame(ESUpdateRate rate, int id, float screen) {
        rate.advance(id, 1f / 60f, true, screen);
        return rate.shouldEvaluate();
    }

    /** Gets past the forced first frame, so the tests below see the steady state. */
    private static void settle(ESUpdateRate rate, float screen) {
        frame(rate, 0, screen);
    }

    // ---- the tiers ----

    @Test
    void whatFillsTheScreenIsNeverThrottled() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, NEAR);
        for (int id = 1; id <= 10; id++) {
            assertTrue(frame(rate, id, NEAR), "frame " + id);
        }
        assertEquals(1, rate.evaluationRate());
    }

    @Test
    void theTwoDefaultThresholdsGiveThreeTiers() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, NEAR);
        frame(rate, 1, NEAR);
        assertEquals(1, rate.evaluationRate());
        frame(rate, 2, MID);
        assertEquals(2, rate.evaluationRate());
        frame(rate, 3, FAR);
        assertEquals(3, rate.evaluationRate());
    }

    /**
     * ⚠️ Off screen is 1 frame in 4, <b>not frozen</b> — Unreal's {@code BaseNonRenderedUpdateRate}.
     * Only reached by a component that asked to keep running while unseen; the default is that the
     * frame pass never gets there at all.
     */
    @Test
    void whatNothingIsDrawingRunsAtAQuarterRate() {
        ESUpdateRate rate = new ESUpdateRate(0);
        rate.advance(0, 1f / 60f, false, 0f);   // forced: nothing had been drawn before it either
        int evaluated = 0;
        for (int id = 1; id <= 12; id++) {
            rate.advance(id, 1f / 60f, false, 0f);
            if (rate.shouldEvaluate()) {
                evaluated++;
            }
        }
        assertEquals(4, rate.evaluationRate());
        assertEquals(3, evaluated);
        assertFalse(rate.interpolating(), "an unseen subject has nothing to interpolate for");
    }

    /**
     * The frame something comes into view is a full one. It has no recent pose to trail from — and
     * the size that would have chosen its tier was measured while nothing was drawing it, so it is
     * zero, which is the slowest tier.
     */
    @Test
    void comingIntoViewForcesAFullFrame() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, FAR);
        rate.advance(1, 1f / 60f, false, 0f);
        rate.advance(2, 1f / 60f, false, 0f);

        rate.advance(3, 1f / 60f, true, 0f);
        assertTrue(rate.shouldEvaluate());
        assertFalse(rate.interpolating(), "there is nothing to trail from on the first frame");
    }

    // ---- the stagger ----

    /**
     * ⚠️ <b>Two entities at the same distance must not evaluate on the same frames.</b> Without the
     * shift the total work is unchanged but its shape is: a spike every third frame instead of a
     * third of the cost every frame, which is a stutter rather than a saving. This is the property
     * that is completely invisible in an average.
     */
    @Test
    void neighboursDoNotEvaluateOnTheSameFrames() {
        ESUpdateRate a = new ESUpdateRate(0);
        ESUpdateRate b = new ESUpdateRate(1);
        ESUpdateRate c = new ESUpdateRate(2);
        for (ESUpdateRate rate : new ESUpdateRate[]{a, b, c}) {
            settle(rate, FAR);
        }

        int[] perFrame = new int[9];
        for (int id = 1; id <= 8; id++) {
            for (ESUpdateRate rate : new ESUpdateRate[]{a, b, c}) {
                if (frame(rate, id, FAR)) {
                    perFrame[id]++;
                }
            }
        }
        // three subjects at rate 3: one of them, every frame — never all three at once
        for (int id = 3; id <= 8; id++) {
            assertEquals(1, perFrame[id], "frame " + id + " evaluated " + perFrame[id] + " of 3");
        }
    }

    // ---- the anti-deadlock ----

    /**
     * ⚠️ <b>A rate that keeps changing must not step over the update frame for ever.</b> An entity
     * walking towards the camera changes tier every few frames, and {@code counter % rate} against a
     * moving rate can miss zero indefinitely — the entity would freeze while visibly on screen, and
     * nothing in the code would look wrong.
     */
    @Test
    void aChangingRateStillForcesAnUpdate() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, NEAR);
        int longestGap = 0;
        int sinceEvaluated = 0;
        // ⚠️ Not any oscillation — THIS one. Rate 2 on odd frames and rate 3 on even ones is the
        // sequence where `counter % rate` is never zero, so the entity would freeze on screen for
        // five frames at a time. An alternation the other way round evaluates almost every frame and
        // would pass this test with the safeguard deleted, which is what the first version of it did.
        for (int id = 1; id <= 12; id++) {
            if (frame(rate, id, id % 2 == 1 ? MID : FAR)) {
                sinceEvaluated = 0;
            } else {
                longestGap = Math.max(longestGap, ++sinceEvaluated);
            }
        }
        assertTrue(longestGap <= 2, "went " + longestGap + " frames without evaluating");
    }

    // ---- the owed time ----

    /**
     * ⚠️ <b>Skipped time is handed over, not dropped.</b> A throttled character must play the same
     * amount of animation as an unthrottled one. Dropping it makes distant characters walk in slow
     * motion — an error proportional to the skip rate, so it grows with distance and reads as an
     * animation bug rather than a throttling one.
     */
    @Test
    void everySkippedSecondIsHandedToTheFrameThatRuns() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, FAR);
        float dt = 0.1f;
        float played = 0f;
        float elapsed = 0f;
        for (int id = 1; id <= 12; id++) {
            rate.advance(id, dt, true, FAR);
            elapsed += dt;
            if (rate.shouldUpdate()) {
                played += dt + rate.additionalTime();
            }
        }
        assertEquals(elapsed, played, EPS);
    }

    /** And it is handed over exactly once — a second frame must not be paid the same debt again. */
    @Test
    void owedTimeIsNotHandedOverTwice() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, FAR);
        float first = 0f;
        for (int id = 1; id <= 3; id++) {
            rate.advance(id, 0.1f, true, FAR);
            if (rate.shouldUpdate()) {
                first = rate.additionalTime();
            }
        }
        assertTrue(first > 0f, "the skipped frames owed something");
        rate.advance(4, 0.1f, true, NEAR);   // now at full rate, nothing outstanding
        assertEquals(0f, rate.additionalTime(), EPS);
    }

    // ---- interpolation ----

    /**
     * The alpha opens up as the next evaluation approaches, so the displayed pose arrives exactly on
     * the last frame before it rather than easing towards the target for ever.
     */
    @Test
    void theInterpolationAlphaReachesOneOnTheLastSkippedFrame() {
        ESUpdateRate rate = new ESUpdateRate(0);
        settle(rate, FAR);
        // rate 3: evaluate, skip, skip, evaluate …
        frame(rate, 3, FAR);
        assertTrue(rate.shouldEvaluate());
        assertEquals(1f / 3f, rate.interpolationAlpha(), EPS);
        frame(rate, 4, FAR);
        assertEquals(1f / 2f, rate.interpolationAlpha(), EPS);
        frame(rate, 5, FAR);
        assertEquals(1f, rate.interpolationAlpha(), EPS);
        assertTrue(rate.interpolating(), "still trailing on the frame it arrives");
    }

    /**
     * Beyond four, interpolating looks worse than freezing: the pose visibly lags where the character
     * is. Unreal caps it at the same place.
     */
    @Test
    void interpolationIsOffBeyondItsRateCap() {
        ESUpdateRate rate = new ESUpdateRate(0);
        rate.setThresholds(0.24f, 0.12f, 0.06f, 0.03f);   // five tiers, so the last is rate 5
        settle(rate, NEAR);
        frame(rate, 1, 0.01f);
        assertEquals(5, rate.evaluationRate());
        assertFalse(rate.interpolating());
        assertEquals(1f, rate.interpolationAlpha(), EPS);
    }

    // ---- invariants ----

    /** Evaluating a graph that was not advanced produces the pose it already had, at full price. */
    @Test
    void aFrameThatEvaluatesHasAlwaysUpdated() {
        ESUpdateRate rate = new ESUpdateRate(7);
        settle(rate, MID);
        for (int id = 1; id <= 30; id++) {
            rate.advance(id, 1f / 60f, true, id % 2 == 0 ? MID : FAR);
            assertTrue(!rate.shouldEvaluate() || rate.shouldUpdate(), "frame " + id);
            assertEquals(0, rate.evaluationRate() % rate.updateRate());
        }
    }

    @Test
    void thresholdsMustDescend() {
        ESUpdateRate rate = new ESUpdateRate(0);
        assertThrows(IllegalArgumentException.class, () -> rate.setThresholds(0.1f, 0.2f));
    }

    /** No thresholds means no throttling for anything on screen — the way to turn the feature off. */
    @Test
    void anEmptyThresholdListNeverThrottlesWhatIsVisible() {
        ESUpdateRate rate = new ESUpdateRate(0);
        rate.setThresholds();
        settle(rate, NEAR);
        for (int id = 1; id <= 10; id++) {
            assertTrue(frame(rate, id, 0f), "frame " + id);
        }
    }
}
