package com.lowdragmc.entitystudio.core.animgraph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.junit.jupiter.api.Test;

/**
 * {@link BlendProfileWeights} against Unreal's own wording for the two transition modes
 * ({@code EBlendProfileMode} and {@code UBlendProfile::CalculateBoneWeight}), because that wording is the
 * specification: every number below is an example Epic wrote down, not one this project invented.
 */
class BlendProfileWeightsTest {

    private static final float EPS = 1e-4f;

    /**
     * The factor arithmetic on its own — {@code LINEAR} so these read as the numbers Epic's own
     * example gives. Which alpha each mode eases is asserted separately, below.
     */
    private static float time(float factor, float alpha) {
        return BlendProfileWeights.boneAlpha(
                BlendProfileMode.TIME_FACTOR, factor, alpha, AlphaBlendOption.LINEAR, null);
    }

    private static float weight(float factor, float alpha) {
        return BlendProfileWeights.boneAlpha(
                BlendProfileMode.WEIGHT_FACTOR, factor, alpha, AlphaBlendOption.LINEAR, null);
    }

    // ------------------------------------------------------------------ time factor

    @Test
    void aFactorOfOneIsTheTransitionItself() {
        // "Most bones will have a bone factor of 1 [...] it will just follow the main weight."
        for (float alpha : new float[] {0f, 0.25f, 0.5f, 0.75f, 1f}) {
            assertEquals(alpha, time(1f, alpha), EPS);
        }
    }

    @Test
    void aFactorOfAHalfTakesHalfTheTransitionTime() {
        // "0.5 means it takes half the time of the transition"
        assertEquals(0f, time(0.5f, 0f), EPS);
        assertEquals(0.5f, time(0.5f, 0.25f), EPS);
        assertEquals(1f, time(0.5f, 0.5f), EPS, "arrived at the half-way point");
        assertEquals(1f, time(0.5f, 0.9f), EPS, "and stays arrived");
    }

    @Test
    void aFactorOfATenthTakesATenthOfIt() {
        // "0.1 means one tenth of the transition time"
        assertEquals(1f, time(0.1f, 0.1f), EPS);
        assertEquals(0.5f, time(0.1f, 0.05f), EPS);
    }

    @Test
    void aFactorOfZeroArrivesInstantly() {
        // "A bone value of 0 means the bone will instantly transition into the target state."
        // Including at alpha 0 — the first frame of the transition. This is exactly why
        // StateMachineNode cannot keep its "alpha <= eps, just show the source" shortcut.
        assertEquals(1f, time(0f, 0f), EPS);
        assertEquals(1f, time(0f, 0.5f), EPS);
    }

    @Test
    void anOutOfRangeFactorIsClampedRatherThanDividedBy() {
        // "Values should be between 0 and 1. They will be clamped if they go out of this range."
        assertEquals(time(1f, 0.4f), time(3f, 0.4f), EPS);
        assertEquals(time(0f, 0.4f), time(-2f, 0.4f), EPS);
    }

    @Test
    void everyTimeFactorIsMonotonicAndBounded() {
        for (float factor : new float[] {0f, 0.1f, 0.33f, 0.5f, 0.9f, 1f}) {
            float previous = -1f;
            for (int step = 0; step <= 20; step++) {
                float alpha = step / 20f;
                float value = time(factor, alpha);
                assertTrue(
                        value >= 0f && value <= 1f,
                        "factor " + factor + " left [0,1] at alpha " + alpha + ": " + value);
                assertTrue(value >= previous - EPS, "factor " + factor + " went backwards at alpha " + alpha);
                previous = value;
            }
        }
    }

    // ------------------------------------------------------------------ weight factor

    @Test
    void aWeightFactorMultipliesTheTransitionWeight() {
        // "2.0 means the bone's blend weight is twice as high as the transition's blend weight."
        assertEquals(0.4f, weight(2f, 0.2f), EPS);
        assertEquals(0.15f, weight(0.5f, 0.3f), EPS);
    }

    @Test
    void aWeightFactorIsClampedToOneWhereUnrealWouldNotBe() {
        // The one deliberate departure. Unreal returns the raw product and normalises N per-bone
        // weights afterwards; LocalPose.blendPerJoint lerps exactly two poses, where >1 means PAST
        // the target — an extrapolated pose that overshoots and snaps back.
        assertEquals(1f, weight(2f, 0.8f), EPS);
        assertEquals(1f, weight(4f, 1f), EPS);
    }

    @Test
    void aWeightFactorBelowOneNeverFullyArrives() {
        // Unreal's own note is that these "should typically be equal or greater than 1.0"; below it
        // the bone is still short of the target when the transition ends and the machine snaps.
        // Asserted so that behaviour is a recorded consequence rather than a surprise.
        assertTrue(weight(0.5f, 1f) < 1f);
        assertEquals(0.5f, weight(0.5f, 1f), EPS);
    }

    // ------------------------------------------------------------------ masks

    @Test
    void aMaskHasNoOpinionAboutATransitionsTiming() {
        // A mask's number is an alpha, not a timing — asked as a transition modifier it answers with
        // the transition's own alpha, which is "no profile" rather than a reinterpretation.
        for (float factor : new float[] {0f, 0.5f, 1f}) {
            assertEquals(
                    0.37f,
                    BlendProfileWeights.boneAlpha(
                            BlendProfileMode.BLEND_MASK, factor, 0.37f, AlphaBlendOption.LINEAR, null),
                    EPS);
        }
    }

    // ------------------------------------------------------------------ which alpha gets eased

    /**
     * The two modes ease different alphas, and it is Unreal's arrangement rather than a
     * choice (see {@link BlendProfileWeights#boneAlpha}): a Time Factor divides the linear
     * alpha and eases the result — a shorter blend of the same shape — while a Weight Factor scales
     * the eased weight. The two disagree for every factor that is not 1, which is what makes
     * this assertable at all.
     */
    @Test
    void aTimeFactorEasesAfterDividingWhileAWeightFactorScalesTheEasedAlpha() {
        AlphaBlendOption cubic = AlphaBlendOption.HERMITE_CUBIC;
        // 0.15, not 0.25: with factor 0.5 the quotient would be 0.5, and 0.5 is HermiteCubic's
        // FIXED POINT — ease(0.5) == 0.5 — so the assertion could not tell "eases the quotient"
        // from "does not ease at all". 0.15 / 0.5 = 0.3, and ease(0.3) = 0.216.
        float linear = 0.15f;

        assertEquals(
                cubic.apply(0.3f),
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 0.5f, linear, cubic, null),
                EPS);
        assertTrue(
                Math.abs(cubic.apply(0.3f) - 0.3f) > 1e-2f,
                "the sample must not sit on the easing's fixed point, or this proves nothing");
        // weight: ease(0.15) * 2, which is NOT ease(0.15 * 2)
        assertEquals(
                cubic.apply(linear) * 2f,
                BlendProfileWeights.boneAlpha(BlendProfileMode.WEIGHT_FACTOR, 2f, linear, cubic, null),
                EPS);
        assertTrue(
                Math.abs(cubic.apply(linear) * 2f - cubic.apply(linear * 2f)) > 1e-3f,
                "the fixture must be able to tell the two orders apart, or it proves nothing");
    }

    @Test
    void anUnprofiledBoneGetsTheEasedAlphaWhicheverModeTheTableIsIn() {
        AlphaBlendOption cubic = AlphaBlendOption.HERMITE_CUBIC;
        // factor 1 is "this bone is not in the table", and then both modes collapse to the
        // transition's own eased alpha — the same number every bone of a plain crossfade gets
        assertEquals(
                cubic.apply(0.3f),
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 1f, 0.3f, cubic, null),
                EPS);
        assertEquals(
                cubic.apply(0.3f),
                BlendProfileWeights.boneAlpha(BlendProfileMode.WEIGHT_FACTOR, 1f, 0.3f, cubic, null),
                EPS);
    }

    @Test
    void aNullEasingIsTakenAsLinearRatherThanThrowing() {
        assertEquals(0.4f, BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 1f, 0.4f, null, null), EPS);
    }

    /**
     * Unreal's begin-value term, which only a drawn curve can make visible:
     * {@code BoneWeight = ease(0) + ease(alpha / factor) * (1 - ease(0))}
     * ({@code UBlendProfile::CalculateBoneWeight}). {@code ease(0)} is 0 for all fourteen built-in easings, so
     * this test needs a curve whose first key sits above zero — otherwise the term is 0 and
     * dropping it entirely (which an earlier version of this file did, deliberately) passes.
     */
    @Test
    void aCurveThatStartsAboveZeroStartsThereForAProfiledBoneToo() {
        RichCurve fromAThird = curve(0f, 0.3f, 1f, 1f);
        AlphaBlendOption custom = AlphaBlendOption.CUSTOM;
        float begin = custom.apply(0f, fromAThird);
        assertEquals(0.3f, begin, EPS, "the fixture's curve has to start above the floor");

        float boneAlpha = custom.apply(0.5f, fromAThird); // factor 0.5 halves the time: 0.25 -> 0.5
        assertEquals(
                begin + boneAlpha * (1f - begin),
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 0.5f, 0.25f, custom, fromAThird),
                EPS);
        assertTrue(
                Math.abs(begin + boneAlpha * (1f - begin) - boneAlpha) > 1e-2f,
                "and the term has to be worth something at this sample, or this proves nothing");

        // the factor >= 1 fast path is Unreal's own and has NO begin term: it returns the
        // transition's eased alpha unchanged ("it will just follow the main weight")
        assertEquals(
                custom.apply(0.25f, fromAThird),
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 1f, 0.25f, custom, fromAThird),
                EPS);
    }

    /** A drawn curve eases each mode in the same place a built-in option does. */
    @Test
    void aCustomEasingReadsItsCurveInTheSameTwoPlaces() {
        RichCurve drawn = curve(0f, 0f, 0.5f, 0.1f, 1f, 1f);
        AlphaBlendOption custom = AlphaBlendOption.CUSTOM;
        float linear = 0.25f;

        assertEquals(
                custom.apply(0.5f, drawn),
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 0.5f, linear, custom, drawn),
                EPS);
        assertEquals(
                custom.apply(linear, drawn) * 2f,
                BlendProfileWeights.boneAlpha(BlendProfileMode.WEIGHT_FACTOR, 2f, linear, custom, drawn),
                EPS);
        assertEquals(
                custom.apply(linear, drawn),
                BlendProfileWeights.boneAlpha(BlendProfileMode.BLEND_MASK, 1f, linear, custom, drawn),
                EPS);
    }

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }

    /** Custom without a curve is linear, so an unprofiled bone reads the alpha unchanged. */
    @Test
    void aCustomEasingWithNoCurveIsLinear() {
        assertEquals(
                0.3f,
                BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, 1f, 0.3f, AlphaBlendOption.CUSTOM, null),
                EPS);
    }
}
