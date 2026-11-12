package com.lowdragmc.entitystudio.core.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.sun.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code FRichCurve}, branch by branch (doc 52 research {@code ue-curves.md} §1). Unreal cannot be run here, so every
 * expected value is worked out by hand from Unreal's code — what each comment shows.
 */
class RichCurveTest {

    private static final float EPS = 1e-6f;

    /** Keys at (time, value) pairs, all with {@code interp}. */
    private static RichCurve curve(RichCurveInterpMode interp, float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]).interpMode = interp;
        }
        return curve;
    }

    private static RichCurveKey cubicKey(float time, float value, float arrive, float leave) {
        RichCurveKey key = new RichCurveKey(time, value, arrive, leave, RichCurveInterpMode.CUBIC);
        key.tangentMode = RichCurveTangentMode.USER;
        return key;
    }

    private static RichCurve cubic(RichCurveKey... keys) {
        RichCurve curve = new RichCurve();
        for (RichCurveKey key : keys) {
            RichCurveKey added = curve.addKey(key.time, key.value);
            added.set(key);
        }
        return curve;
    }

    // ------------------------------------------------------------------------------------------------------ no keys,
    // one key

    @Test
    void aCurveWithNoKeysReadsTheCallersDefaultUnlessItHasOneOfItsOwn() {
        RichCurve curve = new RichCurve();
        assertEquals(0f, curve.eval(3f));
        assertEquals(5f, curve.eval(3f, 5f));
        assertFalse(curve.hasAnyData());
        curve.defaultValue = 2f;
        assertEquals(2f, curve.eval(3f, 5f), "its own default wins over the caller's");
        assertTrue(curve.hasAnyData());
        curve.clearDefaultValue();
        assertEquals(5f, curve.eval(3f, 5f));
        assertTrue(curve.isEmpty());
    }

    /** One key is its value everywhere, even with linear extrapolation (Unreal needs two keys for a slope) and a default. */
    @Test
    void oneKeyIsItsValueEverywhere() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 1f, 3f);
        curve.preInfinityExtrap = RichCurveExtrapolation.LINEAR;
        curve.postInfinityExtrap = RichCurveExtrapolation.LINEAR;
        curve.defaultValue = 9f;
        assertEquals(3f, curve.eval(-10f));
        assertEquals(3f, curve.eval(1f));
        assertEquals(3f, curve.eval(10f));
        assertFalse(curve.isEmpty());
    }

    // ------------------------------------------------------------------------------------------------------ one
    // segment

    @Test
    void aLinearSegmentIsAStraightLine() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 2f, 4f);
        // alpha 0.25: 0 + 0.25 * (4 - 0)
        assertEquals(1f, curve.eval(0.5f));
        assertEquals(0f, curve.eval(0f));
        // the last key: the upper bound lands on it, alpha 1
        assertEquals(4f, curve.eval(2f));
    }

    /** A step holds the key's value up to the next key and is the next key's value exactly there (Unreal's {@code t < k2.time}). */
    @Test
    void aConstantSegmentIsAStepThatIsTheNextValueRightAtTheNextKey() {
        RichCurve curve = curve(RichCurveInterpMode.CONSTANT, 0f, 1f, 1f, 5f);
        assertEquals(1f, curve.eval(0.99f));
        assertEquals(5f, curve.eval(1f));
    }

    /**
     * Control points P0 = 1, P1 = 1 + (-2 · 2 / 3), P2 = 3 - (4 · 2 / 3), P3 = 3; at alpha 0.25 the Bezier is
     * 0.421875 · 1 + 0.140625 · (-1/3) · 3 + 0.046875 · (1/3) · 3 + 0.015625 · 3 = 0.375.
     */
    @Test
    void aCubicSegmentIsTheBezierThroughAThirdOfTheTangents() {
        RichCurve curve = cubic(cubicKey(0f, 1f, 0f, -2f), cubicKey(2f, 3f, 4f, 0f));
        assertEquals(0.375f, curve.eval(0.5f), EPS);
        assertEquals(1f, curve.eval(0f), EPS);
        assertEquals(3f, curve.eval(2f), EPS);
    }

    /** Unreal's {@code EvalForTwoKeys} tests "not Constant" then "Linear": the hidden None mode takes the cubic way. */
    @Test
    void theNoneInterpolationIsCubic() {
        RichCurveKey first = cubicKey(0f, 1f, 0f, -2f);
        first.interpMode = RichCurveInterpMode.NONE;
        RichCurve curve = cubic(first, cubicKey(2f, 3f, 4f, 0f));
        assertEquals(0.375f, curve.eval(0.5f), EPS);
    }

    @Test
    void aKeyAddedAtATimeAlreadyTakenGoesBeforeTheKeyThere() {
        RichCurve curve = new RichCurve();
        RichCurveKey five = curve.addKey(1f, 5f);
        RichCurveKey seven = curve.addKey(1f, 7f);
        assertEquals(List.of(seven, five), curve.keys());
    }

    /**
     * Two keys at one time: the segment between them is the first one's value, and exactly at that time the upper-bound search
     * lands on the later of the two — unless they are the last two keys, when it is the earlier.
     */
    @Test
    void keysSharingATimeReadTheLaterExceptAsTheLastTwo() {
        RichCurve inner = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 5f, 2f, 9f);
        inner.addKey(1f, 7f).interpMode = RichCurveInterpMode.LINEAR;
        // keys (0,0) (1,7) (1,5) (2,9): first = 1, count = 2 → middle 2 (t 1 ≤ 1) → first 3 → (1,5)..(2,9) at alpha 0
        assertEquals(5f, inner.eval(1f));
        // before them: (0,0)..(1,7) at alpha 0.5
        assertEquals(3.5f, inner.eval(0.5f));

        RichCurve last = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 5f);
        last.addKey(1f, 7f).interpMode = RichCurveInterpMode.LINEAR;
        // keys (0,0) (1,7) (1,5): first = 1, count = 1 → middle 1 → first 2 → (1,7)..(1,5): no time between ⇒ 7
        assertEquals(7f, last.eval(1f));
    }

    // ------------------------------------------------------------------------------------------------------
    // extrapolation

    @Test
    void constantExtrapolationHoldsTheEndValues() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 1f, 2f, 3f);
        assertEquals(1f, curve.eval(-1f));
        assertEquals(3f, curve.eval(5f));
    }

    /** The end segment's straight line, key to key — even when the segment is a step (Unreal never reads a tangent there). */
    @Test
    void linearExtrapolationFollowsTheEndSegmentsChordWhateverItsInterpolation() {
        RichCurve curve = cubic(cubicKey(0f, 0f, 0f, 50f), cubicKey(2f, 4f, -50f, 0f));
        curve.key(0).interpMode = RichCurveInterpMode.CONSTANT;
        curve.preInfinityExtrap = RichCurveExtrapolation.LINEAR;
        curve.postInfinityExtrap = RichCurveExtrapolation.LINEAR;
        // slope (4 - 0) / (2 - 0) = 2: 2 · (-1 - 0) + 0
        assertEquals(-2f, curve.eval(-1f));
        // dt = 0 - 2, dv = 0 - 4, slope 2: 2 · (3 - 2) + 4
        assertEquals(6f, curve.eval(3f));
    }

    @Test
    void linearExtrapolationAlongASegmentWithNoTimeHoldsTheEndValue() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 1f, 1f, 5f);
        curve.addKey(0f, 3f);
        // keys (0,3) (0,1) (1,5): dt 0 ⇒ the first key's value
        curve.preInfinityExtrap = RichCurveExtrapolation.LINEAR;
        assertEquals(3f, curve.eval(-1f));
    }

    @Test
    void cycleRepeatsTheKeysBothWays() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 10f);
        curve.preInfinityExtrap = RichCurveExtrapolation.CYCLE;
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE;
        // after: floor((1 - 1.25) / 1) = -1 ⇒ 1.25 + 1 · -1 = 0.25
        assertEquals(2.5f, curve.eval(1.25f));
        // before: floor((-0.25 - 0) / 1) = -1 ⇒ -0.25 - 1 · -1 = 0.75
        assertEquals(7.5f, curve.eval(-0.25f));
        // two cycles out: floor(-2.25) = -3 ⇒ -2.25 + 3 = 0.75
        assertEquals(7.5f, curve.eval(-2.25f));
        // a whole cycle out lands on the last key: floor(-1) = -1 ⇒ 2 - 1 = 1
        assertEquals(10f, curve.eval(2f));
    }

    @Test
    void cycleWithOffsetMovesEachRepeatByTheEndsDifference() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 10f);
        curve.preInfinityExtrap = RichCurveExtrapolation.CYCLE_WITH_OFFSET;
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE_WITH_OFFSET;
        // one cycle after: 2.5 + (10 - 0) · 1
        assertEquals(12.5f, curve.eval(1.25f));
        // one cycle before: 7.5 + (0 - 10) · 1
        assertEquals(-2.5f, curve.eval(-0.25f));
        // two after: floor((1 - 2.25) / 1) = -2 ⇒ 0.25, offset 10 · 2
        assertEquals(22.5f, curve.eval(2.25f));
    }

    @Test
    void oscillateMirrorsEveryOtherCycle() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 10f);
        curve.postInfinityExtrap = RichCurveExtrapolation.OSCILLATE;
        curve.preInfinityExtrap = RichCurveExtrapolation.OSCILLATE;
        // one cycle (odd): 0.25 ⇒ 0 + (1 - 0.25)
        assertEquals(7.5f, curve.eval(1.25f));
        // two cycles (even): 0.25 as it is
        assertEquals(2.5f, curve.eval(2.25f));
        // one before: 0.75 ⇒ 0 + (1 - 0.75)
        assertEquals(2.5f, curve.eval(-0.25f));
    }

    /** Unreal remaps the time for anything that is neither Linear nor Constant: None is a cycle. */
    @Test
    void noneExtrapolationCycles() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 10f);
        curve.postInfinityExtrap = RichCurveExtrapolation.NONE;
        curve.preInfinityExtrap = RichCurveExtrapolation.NONE;
        assertEquals(2.5f, curve.eval(1.25f));
        assertEquals(7.5f, curve.eval(-0.25f));
    }

    /**
     * All keys at one time, cycling: the cycle count is {@code FloorToInt} of an infinity, which Unreal's Windows build makes
     * {@code INT_MIN >> 1}; the time is left as it is and Cycle With Offset adds that many times the ends' difference. Unreal's
     * garbage, kept.
     */
    @Test
    void cyclingKeysThatShareOneTimeIsUnrealsGarbage() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 1f, 2f, 1f, 5f);
        // keys (1,5) (1,2)
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE;
        assertEquals(2f, curve.eval(3f));
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE_WITH_OFFSET;
        assertEquals(2f + (2f - 5f) * (float) (1 << 30), curve.eval(3f));
    }

    @Test
    void notANumberTimeReadsTheLastKeyOrNotANumber() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 1f, 2f, 3f);
        assertEquals(3f, curve.eval(Float.NaN));
        curve.postInfinityExtrap = RichCurveExtrapolation.LINEAR;
        assertTrue(Float.isNaN(curve.eval(Float.NaN)));
    }

    @Test
    void floorToIntIsUnrealsWindowsRounding() {
        assertEquals(0, RichCurve.floorToInt(0.25f));
        assertEquals(-1, RichCurve.floorToInt(-0.25f));
        assertEquals(-1, RichCurve.floorToInt(-1f));
        assertEquals(2, RichCurve.floorToInt(2.5f));
        assertEquals(3, RichCurve.floorToInt(3f));
        assertEquals(-3, RichCurve.floorToInt(-2.25f));
        assertEquals(Integer.MIN_VALUE >> 1, RichCurve.floorToInt(Float.NEGATIVE_INFINITY));
        assertEquals(Integer.MIN_VALUE >> 1, RichCurve.floorToInt(Float.POSITIVE_INFINITY));
        assertEquals(Integer.MIN_VALUE >> 1, RichCurve.floorToInt(Float.NaN));
    }

    // ------------------------------------------------------------------------------------------------------ weighted
    // tangents

    /**
     * A line y = t with the first key's leaving side weighted a third of the chord along its tangent ({@code √2 / 3}): the
     * same handles as unweighted, so the time cubic is linear and the value reads the time back — through the cubic solve, where
     * the almost-zero cubic coefficient falls to three real roots and the one in [0, 1] is picked.
     */
    @Test
    void weightsOfAThirdOfTheChordReadAsTheUnweightedCubic() {
        RichCurveKey first = cubicKey(0f, 0f, 0f, 1f);
        first.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_LEAVE;
        first.leaveTangentWeight = (float) Math.sqrt(2.0) / 3f;
        RichCurve curve = cubic(first, cubicKey(1f, 1f, 1f, 0f));
        for (float t = 0.1f; t < 1f; t += 0.2f) {
            assertEquals(t, curve.eval(t), 1e-5f, "at " + t);
        }
    }

    /**
     * A longer, flat leaving handle: (0,0) leaves along tangent 0 with weight 1 ⇒ handle (1, 0); (1,1) arrives along 0 unweighted
     * ⇒ weight 1/3, handle (2/3, 1). Time cubic x(u) = 3u - 4u² + 2u³, value cubic y(u) = 3u² - 2u³: the value is y where x
     * reaches the time — found here by bisection, independently of Unreal's Cardano.
     */
    @Test
    void aWeightedSegmentReadsTheValueCubicWhereTheTimeCubicReachesTheTime() {
        RichCurveKey first = cubicKey(0f, 0f, 0f, 0f);
        first.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_LEAVE;
        first.leaveTangentWeight = 1f;
        RichCurve curve = cubic(first, cubicKey(1f, 1f, 0f, 0f));
        for (float t = 0.1f; t < 1f; t += 0.2f) {
            double low = 0;
            double high = 1;
            for (int i = 0; i < 60; i++) {
                double u = (low + high) / 2;
                if (3 * u - 4 * u * u + 2 * u * u * u < t) {
                    low = u;
                } else {
                    high = u;
                }
            }
            double u = (low + high) / 2;
            assertEquals((float) (3 * u * u - 2 * u * u * u), curve.eval(t), 1e-5f, "at " + t);
        }
        // and it is not the unweighted cubic, which at 0.5 is 0.5
        assertTrue(Math.abs(curve.eval(0.5f) - 0.5f) > 0.1f);
        curve.key(0).tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_NONE;
        assertEquals(0.5f, curve.eval(0.5f), EPS);
    }

    /** Which sides count as weighted: the first key's leaving side and the second key's arriving side. */
    @Test
    void onlyTheFacingSidesWeightsAreRead() {
        RichCurveKey first = cubicKey(0f, 0f, 0f, 0f);
        first.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_ARRIVE;
        first.arriveTangentWeight = 5f;
        RichCurveKey second = cubicKey(1f, 1f, 0f, 0f);
        second.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_LEAVE;
        second.leaveTangentWeight = 5f;
        RichCurve curve = cubic(first, second);
        // both weights face away: the plain cubic, 3t² - 2t³
        assertEquals(0.5f, curve.eval(0.5f), EPS);
        assertEquals(0.15625f, curve.eval(0.25f), EPS);
        // the second key arriving with weight 1 along 0 ⇒ handle (0, 1); the first leaves a third ⇒ (1/3, 0):
        // x(u) = u - 2u² + 2u³ is 0.25 at u = 0.5, where y = 3u² - 2u³ = 0.5
        curve.key(1).tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        curve.key(1).arriveTangentWeight = 1f;
        assertEquals(0.5f, curve.eval(0.25f), 1e-5f);
    }

    @Test
    void solveCubicFindsEachKindOfRoots() {
        double[] roots = new double[3];
        // x³ + x - 2: D = 1 + 1/27 > 0, one real root
        assertEquals(1, RichCurve.solveCubic(new double[] {-2, 1, 0, 1}, roots));
        assertEquals(1.0, roots[0], 1e-12);
        // (x - 1)(x - 2)(x - 3): p = -1/3, q = 0, D < 0 ⇒ T cos(π/6) etc. less A/3 = -2
        assertEquals(3, RichCurve.solveCubic(new double[] {-6, 11, -6, 1}, roots));
        assertEquals(3.0, roots[0], 1e-12);
        assertEquals(2.0, roots[1], 1e-12);
        assertEquals(1.0, roots[2], 1e-12);
        // (x - 1)²(x + 2) = x³ - 3x + 2: p = -1, q = 1, D = 0 ⇒ 2·cbrt(-1), -cbrt(-1)
        assertEquals(2, RichCurve.solveCubic(new double[] {2, -3, 0, 1}, roots));
        assertEquals(-2.0, roots[0], 1e-12);
        assertEquals(1.0, roots[1], 1e-12);
        // (x - 1)³: p = q = 0 ⇒ 0 less A/3 = -1
        assertEquals(1, RichCurve.solveCubic(new double[] {-1, 3, -3, 1}, roots));
        assertEquals(1.0, roots[0], 1e-12);
        // no cubic term: Unreal divides by 1e-16 instead, and the one real root is still the line's
        assertEquals(1, RichCurve.solveCubic(new double[] {-0.5, 1, 0, 0}, roots));
        assertEquals(0.5, roots[0], 1e-6);
    }

    @Test
    void bezierToPowerOfEvenlySpacedPointsIsALine() {
        double[] coeff = new double[4];
        RichCurve.bezierToPower(0, 1.0 / 3, 2.0 / 3, 1, coeff);
        assertEquals(0.0, coeff[0], 1e-15);
        assertEquals(1.0, coeff[1], 1e-15);
        assertEquals(0.0, coeff[2], 1e-15);
        assertEquals(0.0, coeff[3], 1e-15);
        // (0, 0, 1, 1) ⇒ 3t² - 2t³
        RichCurve.bezierToPower(0, 0, 1, 1, coeff);
        assertEquals(0.0, coeff[1], 1e-15);
        assertEquals(3.0, coeff[2], 1e-15);
        assertEquals(-2.0, coeff[3], 1e-15);
    }

    /** Unreal's own polynomial for the float SinCos, within its accuracy of the library's, folded and unfolded. */
    @Test
    void sinCosIsUnrealsPolynomial() {
        assertEquals(0f, RichCurve.sin(0f));
        assertEquals(1f, RichCurve.cos(0f));
        for (float angle : new float[] {0.3f, -0.7f, 1.5f, -1.5f, 2.5f, -2.9f, 4f, 10f, -20f}) {
            assertEquals((float) Math.sin(angle), RichCurve.sin(angle), 2e-6f, "sin " + angle);
            assertEquals((float) Math.cos(angle), RichCurve.cos(angle), 2e-6f, "cos " + angle);
        }
    }

    // ------------------------------------------------------------------------------------------------------ automatic
    // tangents

    /** (0,0) (1,2) (3,6), all cubic Auto: the inner one is ((2 - 0) + (6 - 2)) / (3 - 0) = 2 both ways; the ends are flat. */
    @Test
    void autoTangentsAreTheSlopeFromThePreviousKeyToTheNextWithFlatEnds() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 2f, 3f, 6f);
        curve.key(0).arriveTangent = 9f;
        curve.key(2).leaveTangent = 9f;
        curve.autoSetTangents();
        assertEquals(0f, curve.key(0).leaveTangent);
        assertEquals(9f, curve.key(0).arriveTangent, "the first key's arriving side is left as it is");
        assertEquals(2f, curve.key(1).arriveTangent);
        assertEquals(2f, curve.key(1).leaveTangent);
        assertEquals(0f, curve.key(2).arriveTangent);
        assertEquals(9f, curve.key(2).leaveTangent, "the last key's leaving side is left as it is");
        // two cubic Auto keys ease in and out
        RichCurve two = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 1f);
        two.autoSetTangents();
        assertEquals(0.5f, two.eval(0.5f), EPS);
        assertEquals(0.15625f, two.eval(0.25f), EPS);
    }

    @Test
    void autoTangentsDivideByATenThousandthAtLeast() {
        RichCurve curve = new RichCurve();
        curve.setKeys(List.of(
                new RichCurveKey(0f, 0f, 0f, 0f, RichCurveInterpMode.CUBIC),
                new RichCurveKey(0f, 1f, 0f, 0f, RichCurveInterpMode.CUBIC),
                new RichCurveKey(0f, 3f, 0f, 0f, RichCurveInterpMode.CUBIC)));
        // ((1 - 0) + (3 - 1)) / max(1e-4, 0 - 0)
        assertEquals(3f / 1e-4f, curve.key(1).arriveTangent);
        assertEquals(3f / 1e-4f, curve.key(1).leaveTangent);
    }

    @Test
    void tensionScalesTheAutoTangent() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 2f, 3f, 6f);
        curve.autoSetTangents(0.5f);
        assertEquals(1f, curve.key(1).leaveTangent);
    }

    /**
     * An inner key that is not cubic Auto, next to a Constant segment: it leaves flat — a User key too — and arrives flat unless
     * the previous key is cubic.
     */
    @Test
    void aKeyNextToAConstantSegmentLosesItsTangentsWhateverItsMode() {
        RichCurve afterStep = cubic(cubicKey(0f, 0f, 0f, 0f), cubicKey(1f, 1f, 5f, 7f), cubicKey(2f, 2f, 0f, 0f));
        afterStep.key(0).interpMode = RichCurveInterpMode.CONSTANT;
        afterStep.autoSetTangents();
        assertEquals(0f, afterStep.key(1).leaveTangent);
        assertEquals(0f, afterStep.key(1).arriveTangent);

        RichCurve step = cubic(cubicKey(0f, 0f, 0f, 0f), cubicKey(1f, 1f, 5f, 7f), cubicKey(2f, 2f, 0f, 0f));
        step.key(1).interpMode = RichCurveInterpMode.CONSTANT;
        step.autoSetTangents();
        assertEquals(0f, step.key(1).leaveTangent);
        assertEquals(5f, step.key(1).arriveTangent, "the previous key is cubic: it arrives as it was");

        RichCurve smooth = cubic(cubicKey(0f, 0f, 0f, 0f), cubicKey(1f, 1f, 5f, 7f), cubicKey(2f, 2f, 0f, 0f));
        smooth.autoSetTangents();
        assertEquals(5f, smooth.key(1).arriveTangent, "a User key with no step next to it keeps its tangents");
        assertEquals(7f, smooth.key(1).leaveTangent);
    }

    @Test
    void theEndsKeepTheirTangentsUnlessAuto() {
        RichCurve curve = cubic(cubicKey(0f, 0f, 3f, 4f), cubicKey(1f, 1f, 5f, 6f));
        curve.autoSetTangents();
        assertEquals(4f, curve.key(0).leaveTangent, "a User first key leaves as it was");
        assertEquals(5f, curve.key(1).arriveTangent, "a User last key arrives as it was");

        RichCurve linearLast = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 1f);
        linearLast.key(1).interpMode = RichCurveInterpMode.LINEAR;
        linearLast.key(1).arriveTangent = 5f;
        linearLast.autoSetTangents();
        assertEquals(
                5f,
                linearLast.key(1).arriveTangent,
                "a Linear last key (what AddKey makes) keeps its arriving tangent");

        RichCurve single = curve(RichCurveInterpMode.CUBIC, 0f, 0f);
        single.key(0).leaveTangent = 3f;
        single.autoSetTangents();
        assertEquals(3f, single.key(0).leaveTangent, "one key: nothing to work out");
    }

    /** Unreal's rich curves never work Smart Auto out: it keeps its tangents, as User. */
    @Test
    void smartAutoIsNotWorkedOut() {
        RichCurve curve = cubic(cubicKey(0f, 0f, 0f, 0f), cubicKey(1f, 2f, 3f, 3f), cubicKey(3f, 6f, 0f, 0f));
        curve.key(1).tangentMode = RichCurveTangentMode.SMART_AUTO;
        curve.autoSetTangents();
        assertEquals(3f, curve.key(1).arriveTangent);
        assertEquals(3f, curve.key(1).leaveTangent);
    }

    // ------------------------------------------------------------------------------------------------------ key
    // operations

    @Test
    void addingAKeyDoesNotWorkTheTangentsOutAndSettingAValueDoes() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 2f, 3f, 6f);
        curve.autoSetTangents();
        RichCurveKey added = curve.addKey(4f, 100f);
        assertEquals(RichCurveInterpMode.LINEAR, added.interpMode);
        assertEquals(RichCurveTangentMode.AUTO, added.tangentMode);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_NONE, added.tangentWeightMode);
        assertEquals(0f, curve.key(2).leaveTangent, "(3,6) was the last key: still flat, as the pass left it");
        assertEquals(0f, curve.key(2).arriveTangent);
        curve.setKeyValue(curve.key(1), 2f);
        // (3,6) is inner now: ((6 - 2) + (100 - 6)) / (4 - 1)
        assertEquals(98f / 3f, curve.key(2).arriveTangent, EPS);
        curve.setKeyValue(curve.key(1), 4f, false);
        assertEquals(98f / 3f, curve.key(2).arriveTangent, EPS, "not when told not to");
    }

    @Test
    void setKeysCopiesThemAndWorksTheTangentsOut() {
        RichCurveKey middle = new RichCurveKey(1f, 2f, 9f, 9f, RichCurveInterpMode.CUBIC);
        List<RichCurveKey> given = List.of(new RichCurveKey(0f, 0f), middle, new RichCurveKey(3f, 6f));
        RichCurve curve = new RichCurve();
        curve.defaultValue = 4f;
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE;
        curve.addKey(10f, 10f);
        curve.setKeys(given);
        assertEquals(3, curve.numKeys());
        assertNotSame(middle, curve.key(1));
        assertEquals(2f, curve.key(1).leaveTangent);
        assertEquals(9f, middle.leaveTangent, "the given key is not changed");
        assertEquals(4f, curve.defaultValue);
        assertEquals(RichCurveExtrapolation.CYCLE, curve.postInfinityExtrap);
    }

    @Test
    void deletingAKeyWorksTheTangentsOutWithoutIt() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 2f, 2f, 8f, 3f, 6f);
        curve.autoSetTangents();
        // ((2 - 0) + (8 - 2)) / (2 - 0)
        assertEquals(4f, curve.key(1).leaveTangent);
        curve.deleteKey(curve.key(2));
        // (1,2) is between (0,0) and (3,6) now: ((2 - 0) + (6 - 2)) / 3
        assertEquals(2f, curve.key(1).leaveTangent);
        assertThrows(IllegalArgumentException.class, () -> curve.deleteKey(new RichCurveKey()));
    }

    @Test
    void updateOrAddKeyChangesOnlyTheValueOfTheFirstKeyInReach() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 2f, 3f, 6f);
        curve.autoSetTangents();
        RichCurveKey middle = curve.key(1);
        assertSame(middle, curve.updateOrAddKey(1.00005f, 5f));
        assertEquals(5f, middle.value);
        assertEquals(1f, middle.time, "only the value");
        assertEquals(2f, middle.leaveTangent, "and the tangents are not worked out again");
        assertEquals(3, curve.numKeys());
        RichCurveKey added = curve.updateOrAddKey(1.00005f, 7f, 0f);
        assertEquals(4, curve.numKeys(), "no tolerance: a new key");
        assertSame(added, curve.key(2));
    }

    /**
     * Moving a key in time: the pass taking it out works its old neighbours out without it, then it goes back in as it was —
     * its own tangents and its new neighbours' not worked out again — and it is still the same key.
     */
    @Test
    void movingAKeyInTimeKeepsItAndItsTangents() {
        RichCurve curve = curve(RichCurveInterpMode.CUBIC, 0f, 0f, 1f, 3f, 2f, 4f, 3f, 6f, 4f, 0f);
        curve.autoSetTangents();
        RichCurveKey moved = curve.key(1);
        // ((3 - 0) + (4 - 3)) / 2; (2,4): ((4 - 3) + (6 - 4)) / 2; (3,6): ((6 - 4) + (0 - 6)) / 2
        assertEquals(2f, moved.leaveTangent);
        assertEquals(1.5f, curve.key(2).leaveTangent);
        assertEquals(-2f, curve.key(3).leaveTangent);
        curve.setKeyTime(moved, 3.5f);
        assertSame(moved, curve.key(3));
        assertEquals(3.5f, moved.time);
        // not ((3 - 6) + (0 - 3)) / (4 - 3) between its new neighbours
        assertEquals(2f, moved.leaveTangent);
        // (2,4) lost (1,3): between (0,0) and (3,6) now ⇒ ((4 - 0) + (6 - 4)) / 3
        assertEquals(2f, curve.key(1).leaveTangent);
        // (3,6) worked out with (2,4) and (4,0) before the key came back next to it — not ((6 - 4) + (3 - 6)) / 1.5
        assertEquals(-2f, curve.key(2).leaveTangent);
        curve.setKeyTime(new RichCurveKey(), 1f);
        assertEquals(5, curve.numKeys(), "a key not in the curve: nothing");
    }

    @Test
    void movingAKeyOntoAnotherPutsItFirst() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 1f, 2f, 2f);
        RichCurveKey first = curve.key(0);
        curve.setKeyTime(first, 2f);
        assertSame(first, curve.key(1));
    }

    @Test
    void modeSettersWorkTheTangentsOutUnlessToldNot() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 2f, 3f, 6f);
        RichCurveKey middle = curve.key(1);
        curve.setKeyInterpMode(middle, RichCurveInterpMode.CUBIC, false);
        assertEquals(0f, middle.leaveTangent);
        curve.setKeyInterpMode(middle, RichCurveInterpMode.CUBIC);
        assertEquals(2f, middle.leaveTangent);
        middle.leaveTangent = 0f;
        curve.setKeyTangentMode(middle, RichCurveTangentMode.AUTO, false);
        assertEquals(0f, middle.leaveTangent);
        curve.setKeyTangentMode(middle, RichCurveTangentMode.AUTO);
        assertEquals(2f, middle.leaveTangent);
        middle.leaveTangent = 0f;
        curve.setKeyTangentWeightMode(middle, RichCurveTangentWeightMode.WEIGHTED_BOTH, false);
        assertEquals(0f, middle.leaveTangent);
        curve.setKeyTangentWeightMode(middle, RichCurveTangentWeightMode.WEIGHTED_BOTH);
        assertEquals(2f, middle.leaveTangent);
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, middle.tangentWeightMode);
    }

    @Test
    void findKeyMatchesWithinTheTolerance() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 1f, 2f, 2f);
        assertSame(curve.key(1), curve.findKey(1.00009f));
        assertNull(curve.findKey(1.0002f));
        assertSame(curve.key(1), curve.findKey(1.1f, 0.2f));
        assertTrue(curve.keyExistsAtTime(2f));
        assertFalse(curve.keyExistsAtTime(1.5f));
        assertNull(new RichCurve().findKey(0f));
    }

    @Test
    void resetDropsTheKeysButNotTheRest() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 1f);
        curve.defaultValue = 3f;
        curve.preInfinityExtrap = RichCurveExtrapolation.OSCILLATE;
        curve.reset();
        assertTrue(curve.isEmpty());
        assertEquals(3f, curve.defaultValue);
        assertEquals(RichCurveExtrapolation.OSCILLATE, curve.preInfinityExtrap);
    }

    @Test
    void isConstantWhenAllValuesAgreeAndNoneIsCubic() {
        assertTrue(new RichCurve().isConstant());
        assertTrue(curve(RichCurveInterpMode.CUBIC, 0f, 3f).isConstant());
        assertTrue(curve(RichCurveInterpMode.LINEAR, 0f, 3f, 1f, 3f).isConstant());
        assertFalse(curve(RichCurveInterpMode.CUBIC, 0f, 3f, 1f, 3f).isConstant());
        assertFalse(curve(RichCurveInterpMode.LINEAR, 0f, 3f, 1f, 3.1f).isConstant());
        assertTrue(curve(RichCurveInterpMode.LINEAR, 0f, 3f, 1f, 3.1f).isConstant(0.2f));
    }

    // ------------------------------------------------------------------------------------------------------ ranges

    @Test
    void theTimeRangeIsTheEndKeys() {
        assertEquals(new RichCurve.Range(0f, 0f), new RichCurve().timeRange());
        assertEquals(
                new RichCurve.Range(-1f, 4f),
                curve(RichCurveInterpMode.LINEAR, -1f, 0f, 2f, 5f, 4f, 1f).timeRange());
    }

    /**
     * Control points 0, 4/3, 4/3, 0 ⇒ y(u) = 4u(1 - u), highest 1 at the middle: the keys alone say [0, 0]; stepping a fifth
     * of the segment, then closer in twice where the slope turns, finds 0.999936 (at 0.504).
     */
    @Test
    void theValueRangeLooksAlongCubicSegmentsForWhereTheyTurn() {
        assertEquals(new RichCurve.Range(0f, 0f), new RichCurve().valueRange());
        assertEquals(
                new RichCurve.Range(-1f, 5f),
                curve(RichCurveInterpMode.LINEAR, 0f, 2f, 1f, 5f, 2f, -1f).valueRange());
        RichCurve hill = cubic(cubicKey(0f, 0f, 0f, 4f), cubicKey(1f, 0f, -4f, 0f));
        RichCurve.Range range = hill.valueRange();
        assertEquals(0f, range.min());
        assertTrue(range.max() > 0.999f && range.max() <= 1f, "max " + range.max());
        hill.key(0).interpMode = RichCurveInterpMode.LINEAR;
        assertEquals(new RichCurve.Range(0f, 0f), hill.valueRange(), "only cubic segments are looked along");
    }

    // ------------------------------------------------------------------------------------------------------ keys and
    // copies

    @Test
    void keysCompareAsUnrealsDo() {
        RichCurveKey a = new RichCurveKey(1f, 2f, 3f, 4f, RichCurveInterpMode.LINEAR);
        RichCurveKey b = new RichCurveKey(1f, 2f, 5f, 6f, RichCurveInterpMode.LINEAR);
        b.arriveTangentWeight = 7f;
        assertTrue(a.isSame(b), "not cubic: tangents and weights not compared");
        a.interpMode = RichCurveInterpMode.CUBIC;
        b.interpMode = RichCurveInterpMode.CUBIC;
        assertFalse(a.isSame(b), "cubic: the tangents are");
        b.arriveTangent = 3f;
        b.leaveTangent = 4f;
        assertTrue(a.isSame(b), "the weights never are");
        b.tangentMode = RichCurveTangentMode.BREAK;
        assertFalse(a.isSame(b));
    }

    @Test
    void aCopyHasKeysOfItsOwn() {
        RichCurve curve = curve(RichCurveInterpMode.LINEAR, 0f, 0f, 1f, 1f);
        curve.defaultValue = 2f;
        curve.postInfinityExtrap = RichCurveExtrapolation.LINEAR;
        RichCurve copy = curve.copy();
        assertNotSame(curve.key(0), copy.key(0));
        assertTrue(curve.key(0).isSame(copy.key(0)));
        assertEquals(2f, copy.defaultValue);
        assertEquals(RichCurveExtrapolation.LINEAR, copy.postInfinityExtrap);
        copy.key(0).value = 5f;
        assertEquals(0f, curve.key(0).value);
        assertEquals(-1, curve.indexOf(copy.key(0)));
        assertFalse(curve.contains(copy.key(0)));
    }

    /**
     * Two curves are equal field for field — stricter than Unreal's {@code ==}, which leaves the weights and the default value
     * out: either changed is a change. Equal curves hash alike.
     */
    @Test
    void curvesAreEqualFieldForField() {
        RichCurve curve = cubic(cubicKey(0f, 0f, 0f, 1f), cubicKey(1f, 1f, 1f, 0f));
        RichCurve copy = curve.copy();
        assertEquals(curve, copy);
        assertEquals(curve.hashCode(), copy.hashCode());
        // each field on its own makes another curve
        List<Consumer<RichCurve>> changes = List.of(
                c -> c.key(0).time = 0.5f,
                c -> c.key(0).value = 0.5f,
                c -> c.key(0).interpMode = RichCurveInterpMode.LINEAR,
                c -> c.key(0).tangentMode = RichCurveTangentMode.BREAK,
                c -> c.key(0).tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH,
                c -> c.key(1).arriveTangent = 2f,
                c -> c.key(0).leaveTangent = 2f,
                c -> c.key(1).arriveTangentWeight = 0.5f,
                c -> c.key(0).leaveTangentWeight = 0.5f,
                c -> c.defaultValue = 3f,
                c -> c.preInfinityExtrap = RichCurveExtrapolation.CYCLE,
                c -> c.postInfinityExtrap = RichCurveExtrapolation.CYCLE,
                c -> c.addKey(2f, 1f));
        for (int i = 0; i < changes.size(); i++) {
            RichCurve changed = curve.copy();
            changes.get(i).accept(changed);
            assertFalse(curve.equals(changed), "change " + i);
            assertFalse(changed.equals(curve), "change " + i + ", the other way");
        }
        assertEquals(new RichCurve(), new RichCurve());
    }

    /**
     * A weighted segment is read every frame where a pose is worked out: it allocates nothing — its root finding works in each
     * thread's own scratch rather than in arrays of its own.
     */
    @Test
    void aWeightedSegmentIsReadWithoutAllocating() {
        ThreadMXBean threads =
                java.lang.management.ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        RichCurveKey first = cubicKey(0f, 0f, 0f, 2f);
        first.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        first.leaveTangentWeight = 1f;
        RichCurveKey second = cubicKey(1f, 1f, 2f, 0f);
        second.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        second.arriveTangentWeight = 0.5f;
        RichCurve curve = cubic(first, second);
        float sum = 0;
        for (int i = 0; i < 200; i++) {
            sum += curve.eval(i / 200f);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 2000; i++) {
            sum += curve.eval((i % 200) / 200f);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(sum > 0);
        // a fresh pair of arrays a read was 80 bytes: 160 000 over these reads
        assertTrue(allocated < 16_000, allocated + " bytes over 2000 weighted reads");
    }

    /**
     * A curve on a state stream comes back key for key — a cubic key's weighted tangents, the arrive tangent of the Linear key
     * after it (the cubic segment reads it), modes, the default value and both extrapolations.
     */
    @Test
    void aCurveSurvivesAStateStream() {
        RichCurve curve = new RichCurve();
        RichCurveKey cubic = curve.addKey(0f, 1f);
        RichCurveKey after = curve.addKey(1f, 3f);
        RichCurveKey step = curve.addKey(2f, -1f);
        cubic.interpMode = RichCurveInterpMode.CUBIC;
        cubic.tangentMode = RichCurveTangentMode.USER;
        cubic.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        cubic.leaveTangent = 2.5f;
        cubic.leaveTangentWeight = 0.4f;
        after.arriveTangent = -1.25f;
        step.interpMode = RichCurveInterpMode.CONSTANT;
        curve.defaultValue = 7f;
        curve.preInfinityExtrap = RichCurveExtrapolation.LINEAR;
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE;

        ESStateBytes bytes = new ESStateBytes(64);
        RichCurveCodec.write(bytes, curve);
        RichCurve back = RichCurveCodec.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(curve, back);
        assertEquals(curve.eval(0.5f), back.eval(0.5f));

        bytes = new ESStateBytes(16);
        RichCurveCodec.write(bytes, new RichCurve());
        assertEquals(
                new RichCurve(),
                RichCurveCodec.read(ESStateBytes.reading(bytes.toByteArray())),
                "and a curve of nothing");
    }

    /** A tangent of -0 is sent: a curve read back is the curve sent, bit for bit. */
    @Test
    void aNegativeZeroTangentSurvivesAStateStream() {
        RichCurve curve = new RichCurve();
        curve.addKey(0f, 0f).arriveTangent = -0.0f;
        curve.addKey(1f, 1f);
        ESStateBytes bytes = new ESStateBytes(64);
        RichCurveCodec.write(bytes, curve);
        RichCurve back = RichCurveCodec.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(back.key(0).arriveTangent));
        assertEquals(curve, back);
    }

    /**
     * A curve past {@link RichCurveCodec#MAX_KEYS} goes out cut to that many keys, so what follows it on the stream is read
     * as itself and not out of the curve's keys.
     */
    @Test
    void aCurveTooLongForTheStreamIsCutAndWhatFollowsSurvives() {
        List<RichCurveKey> keys = new ArrayList<>();
        for (int i = 0; i <= RichCurveCodec.MAX_KEYS; i++) {
            keys.add(new RichCurveKey(i, i));
        }
        RichCurve curve = new RichCurve();
        curve.loadKeys(keys);
        ESStateBytes bytes = new ESStateBytes(1 << 20);
        RichCurveCodec.write(bytes, curve);
        bytes.i32(0x5EED);
        ESStateBytes in = ESStateBytes.reading(bytes.toByteArray());
        RichCurve back = RichCurveCodec.read(in);
        assertEquals(RichCurveCodec.MAX_KEYS, back.numKeys());
        assertEquals(RichCurveCodec.MAX_KEYS - 1, back.lastKey().time);
        assertEquals(0x5EED, in.i32());
    }

    /**
     * A number that is not finite, or keys too far apart for their time range to be a number, would come out of the curve as a
     * NaN velocity: refused — the curve read to its end, so what follows it is read as itself.
     */
    @Test
    void aCurveOfNumbersThatAreNoNumbersIsRefused() {
        RichCurve nan = new RichCurve();
        nan.addKey(0f, Float.NaN);
        nan.addKey(1f, 1f);
        RichCurve infiniteTangent = new RichCurve();
        infiniteTangent.addKey(0f, 0f).leaveTangent = Float.POSITIVE_INFINITY;
        RichCurve tooWide = new RichCurve();
        tooWide.addKey(-3e38f, 0f);
        tooWide.addKey(3e38f, 1f);
        RichCurve infiniteDefault = new RichCurve();
        infiniteDefault.defaultValue = Float.NEGATIVE_INFINITY;
        for (RichCurve broken : List.of(nan, infiniteTangent, tooWide, infiniteDefault)) {
            ESStateBytes bytes = new ESStateBytes(64);
            RichCurveCodec.write(bytes, broken);
            bytes.i32(0x5EED);
            ESStateBytes in = ESStateBytes.reading(bytes.toByteArray());
            assertNull(RichCurveCodec.read(in), broken.toString());
            assertEquals(0x5EED, in.i32(), "what follows " + broken);
        }
    }

    /** A key count more than the frame's bytes can hold is a broken stream: refused before any key is made. */
    @Test
    void aKeyCountPastTheFrameIsRefused() {
        ESStateBytes bytes = new ESStateBytes(16);
        bytes.varInt(1000);
        bytes.i8(0);
        assertNull(RichCurveCodec.read(ESStateBytes.reading(bytes.toByteArray())));
    }
}
