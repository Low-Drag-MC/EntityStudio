package com.lowdragmc.entitystudio.core.montage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hand-drawn blend shape: the two-handle cubic bezier {@link AlphaBlendOption#CUSTOM} reads.
 *
 * <p>The load-bearing part is the <b>solve</b>: the bezier is a curve in the plane, so reading
 * {@code y} at a given {@code alpha} means first finding the parameter where {@code x == alpha}.
 * A solve that quietly returns the parameter instead of the answer looks almost right — it is
 * exactly right for the linear handles and wrong by a little everywhere else — so it is checked
 * against the bezier polynomial rather than against eyeballed numbers.
 */
class BlendCurveTest {

    private static final float EPS = 1e-3f;

    /** Straight-line handles have to be exactly the identity, or "Custom" would change a blend. */
    @Test
    void theLinearHandlesAreTheIdentity() {
        for (float x = 0f; x <= 1f; x += 0.05f) {
            assertEquals(x, BlendCurve.LINEAR.apply(x), EPS, "at " + x);
        }
        assertTrue(BlendCurve.LINEAR.isLinear());
    }

    @Test
    void theEndsArePinnedAndTheAlphaIsClamped() {
        BlendCurve curve = new BlendCurve(0.9f, 0.1f, 0.1f, 0.9f);
        assertEquals(0f, curve.apply(0f), 0f);
        assertEquals(1f, curve.apply(1f), 0f);
        assertEquals(0f, curve.apply(-3f), 0f, "an alpha below 0 reads as 0, not as an extrapolation");
        assertEquals(1f, curve.apply(7f), 0f);
    }

    /**
     * ⚠️ The test that catches a solve that never ran: {@code apply(x(u))} must be {@code y(u)}.
     * Feeding it the parameter instead of the solved one passes at the ends and at 0.5 by symmetry,
     * so the samples are deliberately off-centre.
     *
     * <p>⚠️⚠️ <b>Both curves, and the second one is the load-bearing one.</b> Newton answers the
     * first outright; on the corner curve it steps off the end of the curve around {@code x = 0.45}
     * (the x derivative there is almost zero) and the <b>bisection fallback</b> is what returns the
     * answer. Without that row a bisection searching the wrong half of the interval passed every
     * test in this file.
     */
    @Test
    void theSolveInvertsTheCurvesOwnX() {
        for (BlendCurve curve : new BlendCurve[]{
                new BlendCurve(0.8f, 0.1f, 0.35f, 0.95f),
                new BlendCurve(1f, 0f, 0f, 1f)}) {
            for (float u : new float[]{0.07f, 0.19f, 0.31f, 0.43f, 0.47f, 0.53f, 0.63f, 0.78f, 0.91f}) {
                float x = bezier(u, curve.x1(), curve.x2());
                float y = bezier(u, curve.y1(), curve.y2());
                assertEquals(y, curve.apply(x), EPS, curve + " at parameter " + u);
            }
        }
    }

    /** An ease-in (CSS's, handle by handle) has to sit below the diagonal, and an ease-out above. */
    @Test
    void anEaseInLagsAndAnEaseOutLeads() {
        BlendCurve easeIn = new BlendCurve(0.42f, 0f, 1f, 1f);
        BlendCurve easeOut = new BlendCurve(0f, 0f, 0.58f, 1f);
        for (float x = 0.1f; x < 1f; x += 0.1f) {
            assertTrue(easeIn.apply(x) < x - 1e-3f, "ease-in should lag at " + x);
            assertTrue(easeOut.apply(x) > x + 1e-3f, "ease-out should lead at " + x);
        }
    }

    /**
     * Both handles pinned to the ends is what an author gets by dragging them into the corners, and
     * it is where Newton stalls: the x derivative is 0 at both ends. The bisection fallback is what
     * has to answer, and the answer still has to be the curve's.
     */
    @Test
    void handlesInTheCornersStillSolve() {
        BlendCurve snap = new BlendCurve(1f, 0f, 0f, 1f);   // the "hold, snap, hold" S
        assertEquals(0.5f, snap.apply(0.5f), EPS, "symmetric, so the middle is the middle");
        assertTrue(snap.apply(0.25f) < 0.25f);
        assertTrue(snap.apply(0.75f) > 0.75f);
        for (float x = 0f; x <= 1f; x += 0.05f) {
            float y = snap.apply(x);
            assertTrue(y >= 0f && y <= 1f && !Float.isNaN(y), "in range at " + x + " (got " + y + ")");
        }
    }

    /**
     * {@code y} outside the unit square is allowed on the way in and clamped on the way out — which
     * is what Unreal does to every branch of {@code AlphaToBlendOption}, so a curve that dips below
     * zero holds at zero rather than driving the pose backwards past the source.
     */
    @Test
    void aCurveThatDipsOutsideTheRangeIsClampedNotExtrapolated() {
        BlendCurve overshoot = new BlendCurve(0.25f, -1.5f, 0.75f, 2.5f);
        assertEquals(0f, overshoot.apply(0.15f), 0f, "the dip reads as a hold at 0");
        assertEquals(1f, overshoot.apply(0.85f), 0f, "and the overshoot as a hold at 1");
        for (float x = 0f; x <= 1f; x += 0.05f) {
            float y = overshoot.apply(x);
            assertTrue(y >= 0f && y <= 1f, "in range at " + x + " (got " + y + ")");
        }
    }

    /**
     * ⚠️ {@code x} is clamped into {@code [0, 1]} by the constructor, not by the reader: that is
     * what keeps {@code x(u)} non-decreasing, and a non-monotone x has more than one answer for the
     * same alpha — the solve would pick one of them per frame.
     */
    @Test
    void theHandlesXIsClampedIntoTheUnitInterval() {
        BlendCurve curve = new BlendCurve(-2f, 0.5f, 4f, 0.5f);
        assertEquals(0f, curve.x1(), 0f);
        assertEquals(1f, curve.x2(), 0f);
        assertEquals(0.5f, curve.y1(), 0f, "y is left alone");
    }

    /** A NaN out of a half-typed field or a bad file must not poison every alpha after it. */
    @Test
    void aNaNHandleFallsBackToTheStraightLine() {
        BlendCurve curve = new BlendCurve(Float.NaN, Float.NaN, Float.NaN, Float.NaN);
        assertTrue(curve.isLinear(), () -> "expected the straight line, got " + curve);
        assertEquals(0.4f, curve.apply(0.4f), EPS);
    }

    @Test
    void isLinearOnlyAnswersYesForHandlesNobodyMoved() {
        assertTrue(BlendCurve.LINEAR.isLinear());
        assertFalse(new BlendCurve(1f / 3f, 0.4f, 2f / 3f, 2f / 3f).isLinear(),
                "one handle nudged is a drawn curve");
        assertFalse(new BlendCurve(0.42f, 0f, 1f, 1f).isLinear());
    }

    @Test
    void aHandleCanBeReplacedWithoutDisturbingTheOther() {
        BlendCurve curve = BlendCurve.LINEAR.withHandle(0, 0.9f, 0.1f);
        assertEquals(0.9f, curve.handleX(0), 0f);
        assertEquals(0.1f, curve.handleY(0), 0f);
        assertEquals(BlendCurve.LINEAR.x2(), curve.handleX(1), 0f);
        assertEquals(BlendCurve.LINEAR.y2(), curve.handleY(1), 0f);
    }

    // ============================================================ the option beside it

    /**
     * ⚠️ A {@code CUSTOM} with no curve is <b>linear</b>, not an error and not the default easing —
     * Unreal's {@code Custom} with an empty curve slot falls through to linear
     * ({@code AlphaBlend.cpp:256-269}).
     */
    @Test
    void customWithoutACurveIsLinear() {
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f, null), EPS);
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f), EPS);
    }

    @Test
    void customWithACurveReadsTheCurve() {
        BlendCurve curve = new BlendCurve(0.42f, 0f, 1f, 1f);
        assertEquals(curve.apply(0.3f), AlphaBlendOption.CUSTOM.apply(0.3f, curve), EPS);
        assertNotEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f, curve), 1e-2f,
                "and that is a different number from linear, or this proves nothing");
    }

    /** Every other option ignores the curve — the handles stay remembered but unread. */
    @Test
    void anyOtherOptionIgnoresTheCurve() {
        BlendCurve curve = new BlendCurve(0.42f, 0f, 1f, 1f);
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            if (option == AlphaBlendOption.CUSTOM) {
                continue;
            }
            assertEquals(option.apply(0.3f), option.apply(0.3f, curve), 0f, option.name());
        }
    }

    /** One coordinate of the bezier, ends pinned at 0 and 1 — the formula the curve is defined by. */
    private static float bezier(float u, float c1, float c2) {
        float k = 1f - u;
        return 3f * k * k * u * c1 + 3f * k * u * u * c2 + u * u * u;
    }
}
