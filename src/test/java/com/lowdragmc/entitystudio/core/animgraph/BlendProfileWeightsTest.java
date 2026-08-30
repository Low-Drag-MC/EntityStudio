package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link BlendProfileWeights} against Unreal's own wording for the two transition modes
 * ({@code BlendProfile.h:24-37}), because that wording is the specification: every number below is
 * an example Epic wrote down, not one this project invented.
 */
class BlendProfileWeightsTest {

    private static final float EPS = 1e-4f;

    private static float time(float factor, float alpha) {
        return BlendProfileWeights.boneAlpha(BlendProfileMode.TIME_FACTOR, factor, alpha);
    }

    private static float weight(float factor, float alpha) {
        return BlendProfileWeights.boneAlpha(BlendProfileMode.WEIGHT_FACTOR, factor, alpha);
    }

    // ------------------------------------------------------------------ time factor

    @Test
    void aFactorOfOneIsTheTransitionItself() {
        // "Most bones will have a bone factor of 1 [...] it will just follow the main weight."
        for (float alpha : new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}) {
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
        // ⚠️ Including at alpha 0 — the first frame of the transition. This is exactly why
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
        for (float factor : new float[]{0f, 0.1f, 0.33f, 0.5f, 0.9f, 1f}) {
            float previous = -1f;
            for (int step = 0; step <= 20; step++) {
                float alpha = step / 20f;
                float value = time(factor, alpha);
                assertTrue(value >= 0f && value <= 1f,
                        "factor " + factor + " left [0,1] at alpha " + alpha + ": " + value);
                assertTrue(value >= previous - EPS,
                        "factor " + factor + " went backwards at alpha " + alpha);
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
        // ⚠️ The one deliberate departure. Unreal returns the raw product and normalises N per-bone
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
        for (float factor : new float[]{0f, 0.5f, 1f}) {
            assertEquals(0.37f, BlendProfileWeights.boneAlpha(BlendProfileMode.BLEND_MASK, factor, 0.37f), EPS);
        }
    }
}
