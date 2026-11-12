package com.lowdragmc.entitystudio.core.blend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import org.junit.jupiter.api.Test;

/**
 * {@code Custom} reading its curve as Unreal's {@code FAlphaBlend::AlphaToBlendOption} does ({@code AlphaBlend.cpp:256-266}):
 * across the curve's own time range, clamped to 0..1.
 */
class AlphaBlendOptionTest {

    private static final float EPS = 1e-5f;

    /** Linear keys at (time, value) pairs. */
    private static RichCurve curve(float... timeValues) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < timeValues.length; i += 2) {
            curve.addKey(timeValues[i], timeValues[i + 1]);
        }
        return curve;
    }

    /**
     * ⚠️ A {@code Custom} with no curve is <b>linear</b> — Unreal's falls through to linear with no curve asset
     * ({@code AlphaBlend.cpp:266-270}). A curve of no keys is linear too, where Unreal's would read its default value at
     * time 0: what the row draws is what plays (doc 53).
     */
    @Test
    void customWithoutACurveOrWithNoKeysIsLinear() {
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f, null), EPS);
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f, new RichCurve()), EPS);
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f), EPS);
    }

    @Test
    void customWithACurveReadsTheCurve() {
        RichCurve drawn = curve(0f, 0f, 0.5f, 0.1f, 1f, 1f);
        assertEquals(drawn.eval(0.3f), AlphaBlendOption.CUSTOM.apply(0.3f, drawn), EPS);
        assertNotEquals(
                0.3f,
                AlphaBlendOption.CUSTOM.apply(0.3f, drawn),
                1e-2f,
                "and that is a different number from linear, or this proves nothing");
    }

    /** {@code Min + (Max - Min) * InAlpha} over the curve's {@code GetTimeRange}: a curve drawn over 1 to 3 s still blends 0 to 1. */
    @Test
    void customReadsTheCurveAcrossItsOwnTimeRange() {
        RichCurve drawn = curve(1f, 0f, 2f, 0.1f, 3f, 1f);
        assertEquals(0f, AlphaBlendOption.CUSTOM.apply(0f, drawn), EPS);
        assertEquals(0.1f, AlphaBlendOption.CUSTOM.apply(0.5f, drawn), EPS, "halfway is 2 s");
        assertEquals(drawn.eval(2.5f), AlphaBlendOption.CUSTOM.apply(0.75f, drawn), EPS);
        assertEquals(1f, AlphaBlendOption.CUSTOM.apply(1f, drawn), EPS);
    }

    /** {@code FMath::Clamp<float>(…, 0.0f, 1.0f)}: a curve drawn past either end blends no further. */
    @Test
    void customClampsTheCurveToZeroToOne() {
        RichCurve overshoot = curve(0f, -0.5f, 0.5f, 1.5f, 1f, 1f);
        assertEquals(0f, AlphaBlendOption.CUSTOM.apply(0f, overshoot), EPS);
        assertEquals(1f, AlphaBlendOption.CUSTOM.apply(0.5f, overshoot), EPS);
        assertEquals(0.3f, overshoot.eval(0.2f), EPS, "the fixture's curve has to be inside 0..1 here");
        assertEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.2f, overshoot), EPS, "and inside 0..1 it is the curve");
    }

    /** One key is a range of no length: its value whatever the alpha, as Unreal's reads it. */
    @Test
    void customWithOneKeyIsThatKeysValue() {
        RichCurve one = curve(0.5f, 0.7f);
        assertEquals(0.7f, AlphaBlendOption.CUSTOM.apply(0f, one), EPS);
        assertEquals(0.7f, AlphaBlendOption.CUSTOM.apply(1f, one), EPS);
    }

    /** Every other option ignores the curve — the keys stay remembered but unread. */
    @Test
    void anyOtherOptionIgnoresTheCurve() {
        RichCurve drawn = curve(0f, 0f, 0.5f, 0.1f, 1f, 1f);
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            if (option == AlphaBlendOption.CUSTOM) {
                continue;
            }
            assertEquals(option.apply(0.3f), option.apply(0.3f, drawn), 0f, option.name());
        }
    }
}
