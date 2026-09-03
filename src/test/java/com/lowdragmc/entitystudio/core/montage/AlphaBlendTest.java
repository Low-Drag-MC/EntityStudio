package com.lowdragmc.entitystudio.core.montage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link AlphaBlend} against the numbers {@code FAlphaBlend} produces (doc 24 §4.9.2). */
class AlphaBlendTest {

    private static final float EPS = 1e-5f;

    @Test
    void aFreshBlendStartsAtZeroAndArrivesAfterItsTime() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        assertEquals(0f, blend.blendedValue(), EPS);
        assertFalse(blend.isComplete());
        assertEquals(0f, blend.update(0.25f), EPS);
        assertEquals(0.25f, blend.blendedValue(), EPS);
        assertEquals(0.75f, blend.blendTimeRemaining(), EPS);
        blend.update(0.75f);
        assertEquals(1f, blend.blendedValue(), 0f);
        assertTrue(blend.isComplete());
    }

    @Test
    void theDefaultCurveIsHermiteCubic() {
        AlphaBlend blend = new AlphaBlend(0.2f);
        assertEquals(AlphaBlendOption.HERMITE_CUBIC, blend.option());
        blend.update(0.05f);   // alpha 0.25 -> smoothstep = 0.25² · (3 − 0.5)
        assertEquals(0.15625f, blend.blendedValue(), EPS);
        blend.update(0.05f);   // alpha 0.5 -> 0.5
        assertEquals(0.5f, blend.blendedValue(), EPS);
    }

    @Test
    void aZeroBlendTimeIsCompleteAtOnce() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 0f);
        assertEquals(1f, blend.blendedValue(), 0f);
        assertTrue(blend.isComplete());
        assertEquals(0f, blend.blendTimeRemaining(), 0f);
    }

    @Test
    void updateReturnsTheOvershoot() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        assertEquals(0.5f, blend.update(1.5f), EPS);
        assertEquals(1f, blend.blendedValue(), 0f);
        assertEquals(0f, blend.update(1f), 0f);
    }

    @Test
    void aStopLikeUnrealsRestartsOverTheFullBlendOutTimeFromWhereTheValueIs() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        blend.update(0.5f);
        assertEquals(0.5f, blend.blendedValue(), EPS);
        // FAnimMontageInstance::Stop: InitializeBlend (option + time), desired 0, and the
        // Update(0) that forces both resets now
        blend.initializeBlend(new MontageBlend(1f, AlphaBlendOption.LINEAR, ""));
        blend.setDesiredValue(0f);
        assertEquals(0f, blend.update(0f), 0f);
        assertEquals(0.5f, blend.blendedValue(), EPS);       // nothing moved yet
        assertEquals(0f, blend.alpha(), EPS);                 // but the alpha restarted
        assertEquals(1f, blend.blendTimeRemaining(), EPS);    // over the whole blend-out time
        blend.update(0.5f);
        assertEquals(0.25f, blend.blendedValue(), EPS);
        blend.update(0.5f);
        assertEquals(0f, blend.blendedValue(), 0f);
        assertTrue(blend.isComplete());
    }

    @Test
    void reversingWithoutANewBlendTimeKeepsWhatWasLeftOfTheOldOne() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        blend.update(0.5f);
        blend.setDesiredValue(0f);
        blend.update(0f);
        assertEquals(0.5f, blend.blendTimeRemaining(), EPS);   // SetValueRange raises only the alpha flag
        blend.update(0.25f);
        assertEquals(0.25f, blend.blendedValue(), EPS);
    }

    @Test
    void shorteningTheBlendTimeRescalesWhatIsLeft() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        blend.update(0.5f);
        blend.setBlendTime(0.25f);
        blend.update(0f);
        assertEquals(0.125f, blend.blendTimeRemaining(), EPS);   // 0.25 · (1 − 0.5)
        blend.update(0.125f);
        assertTrue(blend.isComplete());
    }

    @Test
    void askingForWhereItAlreadyIsIsComplete() {
        AlphaBlend blend = new AlphaBlend(AlphaBlendOption.LINEAR, 1f);
        blend.update(0.3f);
        blend.setValueRange(0.3f, 0.3f);
        blend.update(0f);
        assertTrue(blend.isComplete());
        assertEquals(0.3f, blend.blendedValue(), EPS);
    }

    @Test
    void completionIsAnExactComparison() {
        AlphaBlend blend = new AlphaBlend(1f);
        blend.update(0.999f);
        assertFalse(blend.isComplete());
        blend.update(0.001f);
        assertTrue(blend.isComplete());
        assertEquals(1f, blend.blendedValue(), 0f);
    }

    @Test
    void everyOptionIsPinnedAtBothEndsAndNeverGoesBackwards() {
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            assertEquals(0f, option.apply(0f), EPS, option.name());
            assertEquals(1f, option.apply(1f), EPS, option.name());
            float previous = 0f;
            for (int i = 1; i <= 100; i++) {
                float value = option.apply(i / 100f);
                assertTrue(value >= previous - EPS, option + " went backwards at " + i);
                previous = value;
            }
        }
    }

    @Test
    void theFormulasAreUnreals() {
        assertEquals(0.5f, AlphaBlendOption.SINUSOIDAL.apply(0.5f), EPS);
        assertEquals(0.15625f, AlphaBlendOption.CUBIC.apply(0.25f), EPS);
        assertEquals(0.15625f, AlphaBlendOption.HERMITE_CUBIC.apply(0.25f), EPS);
        assertEquals(0.125f, AlphaBlendOption.QUADRATIC_IN_OUT.apply(0.25f), EPS);
        assertEquals(0.0625f, AlphaBlendOption.CUBIC_IN_OUT.apply(0.25f), EPS);
        assertEquals(0.984375f, AlphaBlendOption.QUINTIC_IN_OUT.apply(0.75f), EPS);
        assertEquals(1f - (float) Math.sqrt(0.75), AlphaBlendOption.CIRCULAR_IN.apply(0.5f), EPS);
        assertEquals((float) Math.sqrt(0.75), AlphaBlendOption.CIRCULAR_OUT.apply(0.5f), EPS);
        assertEquals(0.03125f, AlphaBlendOption.EXP_IN.apply(0.5f), EPS);
        assertEquals(0.96875f, AlphaBlendOption.EXP_OUT.apply(0.5f), EPS);
        assertEquals(0.015625f, AlphaBlendOption.EXP_IN_OUT.apply(0.25f), EPS);
        assertEquals(0.5f, AlphaBlendOption.CIRCULAR_IN_OUT.apply(0.5f), EPS);
    }

    @Test
    void parseIsForgivingAboutCaseAndFallsBackOnNonsense() {
        assertEquals(AlphaBlendOption.EXP_IN_OUT, AlphaBlendOption.parse("exp_in_out", AlphaBlendOption.LINEAR));
        assertEquals(AlphaBlendOption.LINEAR, AlphaBlendOption.parse("Bezier", AlphaBlendOption.LINEAR));
        assertEquals(AlphaBlendOption.LINEAR, AlphaBlendOption.parse("", AlphaBlendOption.LINEAR));
    }

    @Test
    void copyFromIsFieldForField() {
        AlphaBlend source = new AlphaBlend(AlphaBlendOption.CUBIC, 1f);
        source.update(0.4f);
        source.setDesiredValue(0f);
        AlphaBlend copy = new AlphaBlend();
        copy.copyFrom(source);
        source.update(0.1f);
        copy.update(0.1f);
        assertEquals(source.blendedValue(), copy.blendedValue(), 0f);
        assertEquals(source.blendTimeRemaining(), copy.blendTimeRemaining(), 0f);
        assertEquals(source.isComplete(), copy.isComplete());
    }
}
