package com.lowdragmc.entitystudio.core.blend;

import com.lowdragmc.entitystudio.core.clip.Interpolation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hand-authored blend shape: keys, in the three interpolation modes every other keyframed
 * thing in this project uses, read the way Unreal reads a {@code UCurveFloat} — across the key
 * range, clamped.
 */
class BlendCurveTest {

    private static final float EPS = 1e-3f;

    private static BlendCurve curve(Interpolation interp, float... xy) {
        float[] times = new float[xy.length / 2];
        float[] values = new float[xy.length / 2];
        for (int key = 0; key < times.length; key++) {
            times[key] = xy[key * 2];
            values[key] = xy[key * 2 + 1];
        }
        return new BlendCurve(interp, times, values);
    }

    /** The default has to be exactly the identity, or switching to Custom would change a blend. */
    @Test
    void theLinearRampIsTheIdentity() {
        for (float x = 0f; x <= 1f; x += 0.05f) {
            assertEquals(x, BlendCurve.LINEAR.apply(x), EPS, "at " + x);
        }
        assertTrue(BlendCurve.LINEAR.isLinearRamp());
        assertEquals(2, BlendCurve.LINEAR.keyCount());
    }

    /**
     * ⚠️ The alpha is mapped onto the <b>key range</b>, not read as an x — Unreal's
     * {@code GetTimeRange} then {@code GetFloatValue(Min + (Max - Min) * Alpha)}
     * ({@code AlphaBlend.cpp:260-263}). So where the keys sit does not matter, only their shape:
     * the first key is always the start of the blend and the last always its end.
     */
    @Test
    void theAlphaIsMappedOntoWhateverRangeTheKeysSpan() {
        BlendCurve wide = curve(Interpolation.LINEAR, 0.2f, 0f, 1.2f, 1f);
        assertEquals(0f, wide.apply(0f), EPS, "the first key is the start of the blend");
        assertEquals(1f, wide.apply(1f), EPS, "and the last is its end");
        assertEquals(0.5f, wide.apply(0.5f), EPS);
        // the same shape shifted and scaled reads identically
        BlendCurve narrow = curve(Interpolation.LINEAR, 0f, 0f, 0.25f, 1f);
        for (float a = 0f; a <= 1f; a += 0.1f) {
            assertEquals(wide.apply(a), narrow.apply(a), EPS, "at " + a);
        }
    }

    @Test
    void stepHoldsEachKeyUntilTheNext() {
        BlendCurve stepped = curve(Interpolation.STEP, 0f, 0f, 0.5f, 0.5f, 1f, 1f);
        assertEquals(0f, stepped.apply(0.1f), EPS);
        assertEquals(0f, stepped.apply(0.49f), EPS);
        assertEquals(0.5f, stepped.apply(0.5f), EPS);
        assertEquals(0.5f, stepped.apply(0.99f), EPS);
        assertEquals(1f, stepped.apply(1f), EPS);
    }

    @Test
    void linearRunsStraightBetweenKeys() {
        BlendCurve held = curve(Interpolation.LINEAR, 0f, 0f, 0.5f, 0.1f, 1f, 1f);
        assertEquals(0.05f, held.apply(0.25f), EPS, "half way along the slow first segment");
        assertEquals(0.1f, held.apply(0.5f), EPS, "the key itself");
        assertEquals(0.55f, held.apply(0.75f), EPS, "half way along the rush");
    }

    /**
     * ⚠️ Cubic must pass <b>through</b> every key — the tangents are derived from the neighbours
     * (Catmull-Rom), which is an interpolating spline, not a bezier that only approaches them.
     * Between keys it has to differ from linear, or "smooth" would be a mode that does nothing.
     */
    @Test
    void cubicRunsThroughEveryKeyAndBendsBetweenThem() {
        float[] xs = {0f, 0.5f, 1f};
        float[] ys = {0f, 0.1f, 1f};
        BlendCurve smooth = curve(Interpolation.CUBIC, xs[0], ys[0], xs[1], ys[1], xs[2], ys[2]);
        for (int key = 0; key < xs.length; key++) {
            assertEquals(ys[key], smooth.apply(xs[key]), EPS, "at key " + key);
        }
        BlendCurve straight = curve(Interpolation.LINEAR, xs[0], ys[0], xs[1], ys[1], xs[2], ys[2]);
        assertNotEquals(straight.apply(0.25f), smooth.apply(0.25f), 1e-2f,
                "a smooth segment is not the chord");
        // ⚠️ And it does not FLATTEN at the key, which is what zero tangents would give: the
        // derived tangent is the slope through the key's neighbours (1.0 here), so a key in the
        // middle of a rise is passed through at that rise rather than levelled off.
        float slope = (smooth.apply(0.52f) - smooth.apply(0.48f)) / 0.04f;
        assertTrue(slope > 0.5f, "expected the neighbours' slope through the key, got " + slope);
    }

    /**
     * A key outside {@code [0, 1]} is allowed and the <b>result</b> is clamped — which is what
     * Unreal does to every branch of {@code AlphaToBlendOption}, so a curve that dips below zero
     * holds at zero rather than driving the pose past the source.
     */
    @Test
    void aCurveThatLeavesTheRangeIsClampedNotExtrapolated() {
        BlendCurve overshoot = curve(Interpolation.LINEAR, 0f, -0.5f, 0.5f, 1.5f, 1f, 1f);
        assertEquals(0f, overshoot.apply(0f), 0f, "the dip reads as a hold at 0");
        assertEquals(1f, overshoot.apply(0.5f), 0f, "and the overshoot as a hold at 1");
        for (float a = 0f; a <= 1f; a += 0.05f) {
            float value = overshoot.apply(a);
            assertTrue(value >= 0f && value <= 1f, "in range at " + a + " (got " + value + ")");
        }
    }

    // ---- editing

    @Test
    void aKeyCanBeAddedAnywhereInOrder() {
        BlendCurve three = BlendCurve.LINEAR.withKeyAdded(0.4f, 0.9f);
        assertEquals(3, three.keyCount());
        assertEquals(0.4f, three.keyTime(1), EPS, "sorted in, not appended");
        assertEquals(0.9f, three.keyValue(1), EPS);
        assertEquals(1f, three.keyTime(2), EPS);
        assertFalse(three.isLinearRamp());
    }

    /**
     * Two keys at one x has no single answer, so a key landing on one is refused — and "landing on"
     * means <b>within the gap</b>, from either side.
     *
     * <p>⚠️ Both sides on purpose: an exact hit stops the scan at that key and is refused by the
     * first guard, so with only exact hits here the second guard — the one for a key dropped just
     * to the RIGHT of an existing one — was never run at all.
     */
    @Test
    void aKeyOnTopOfAnExistingOneIsRefusedFromEitherSide() {
        assertSame(BlendCurve.LINEAR, BlendCurve.LINEAR.withKeyAdded(0f, 0.5f), "exactly on the first");
        assertSame(BlendCurve.LINEAR, BlendCurve.LINEAR.withKeyAdded(1f, 0.5f), "exactly on the last");
        assertSame(BlendCurve.LINEAR, BlendCurve.LINEAR.withKeyAdded(5e-4f, 0.5f),
                "half a gap to the right of the first");
        assertSame(BlendCurve.LINEAR, BlendCurve.LINEAR.withKeyAdded(1f - 5e-4f, 0.5f),
                "half a gap to the left of the last");
        assertEquals(3, BlendCurve.LINEAR.withKeyAdded(0.5f, 0.5f).keyCount(), "and clear of both");
    }

    /**
     * ⚠️ A dragged key stays between its neighbours. Letting one cross another would reorder the
     * keys under the hand that is holding one, and "which key am I dragging" stops having an answer
     * — {@code CurveSampling} would also reject the non-ascending times outright.
     */
    @Test
    void aKeyCannotBeDraggedPastItsNeighbours() {
        BlendCurve three = curve(Interpolation.LINEAR, 0f, 0f, 0.5f, 0.5f, 1f, 1f);
        BlendCurve pushed = three.withKeyMoved(1, 5f, 0.5f);
        assertTrue(pushed.keyTime(1) < pushed.keyTime(2), "stopped short of the next key");
        assertTrue(pushed.keyTime(1) > 0.9f, "but it did move as far as it could");
        BlendCurve pulled = three.withKeyMoved(1, -5f, 0.5f);
        assertTrue(pulled.keyTime(1) > pulled.keyTime(0), "and short of the previous one");
    }

    @Test
    void aKeyCanBeRemovedButNeverBelowTwo() {
        BlendCurve three = curve(Interpolation.LINEAR, 0f, 0f, 0.5f, 0.5f, 1f, 1f);
        BlendCurve two = three.withKeyRemoved(1);
        assertEquals(2, two.keyCount());
        assertEquals(1f, two.keyTime(1), EPS, "the right one went");
        assertSame(two, two.withKeyRemoved(0), "a curve of two keys refuses to lose one");
    }

    @Test
    void changingTheModeKeepsTheKeysWhereTheyAre() {
        BlendCurve three = curve(Interpolation.LINEAR, 0f, 0f, 0.4f, 0.9f, 1f, 1f);
        BlendCurve smooth = three.withInterp(Interpolation.CUBIC);
        assertEquals(Interpolation.CUBIC, smooth.interp());
        for (int key = 0; key < 3; key++) {
            assertEquals(three.keyTime(key), smooth.keyTime(key), 0f);
            assertEquals(three.keyValue(key), smooth.keyValue(key), 0f);
        }
        assertSame(three, three.withInterp(Interpolation.LINEAR), "already that mode");
    }

    /** Every edit returns a new curve: a transition mid-blend must not see the editor's keys. */
    @Test
    void editingLeavesTheOriginalAlone() {
        BlendCurve original = BlendCurve.LINEAR;
        original.withKeyAdded(0.5f, 0.5f).withKeyMoved(0, 0f, 0.5f);
        assertEquals(2, original.keyCount());
        assertTrue(original.isLinearRamp());
    }

    // ---- storage

    @Test
    void encodeAndParseRoundTripEveryMode() {
        for (Interpolation mode : Interpolation.values()) {
            BlendCurve written = curve(mode, 0f, 0.25f, 0.3f, 0.75f, 0.65f, 0.1f, 1f, 1f);
            BlendCurve read = BlendCurve.parse(written.encode(), BlendCurve.LINEAR);
            assertEquals(written, read, mode + ": " + written.encode());
            assertEquals(written.encode(), read.encode(), mode.name());
        }
    }

    /**
     * ⚠️ A malformed curve must come back as the fallback and never as an exception: this is the
     * one path that reads a string nobody validated (a hand-edited asset, a file from a newer
     * build), and it runs inside the blueprint compile. A negative key time is the sharp one —
     * {@code CurveSampling.validate} <b>throws</b> on it, so letting one through here used to take
     * the whole compile down.
     */
    @Test
    void parseKeepsTheFallbackForAnythingItCannotRead() {
        BlendCurve fallback = curve(Interpolation.STEP, 0f, 0f, 1f, 1f);
        for (String malformed : new String[]{
                null, "", "   ", "LINEAR", "|0,0;1,1", "SPLINE|0,0;1,1", "LINEAR|0,0",
                "LINEAR|1,0;0,1",          // not ascending
                "LINEAR|0,0;0,1",          // two keys at one x
                "LINEAR|-0.5,0.0;1.0,1.0", // negative time: validate would throw
                "LINEAR|0,x;1,1", "LINEAR|0;1,1", "LINEAR|NaN,0;1,1", "LINEAR|Infinity,0;1,1"}) {
            assertSame(fallback, BlendCurve.parse(malformed, fallback),
                    "should have been refused: " + malformed);
        }
    }

    /** The constructor enforces what the fields claim, rather than leaving it to the sampler. */
    @Test
    void oneKeyIsNotACurveAndNaNIsNotAKey() {
        assertThrows(IllegalArgumentException.class,
                () -> new BlendCurve(Interpolation.LINEAR, new float[]{0.5f}, new float[]{0.3f}),
                "a single key is a constant, not a shape");
        assertThrows(IllegalArgumentException.class,
                () -> new BlendCurve(Interpolation.LINEAR, new float[]{0f, Float.NaN},
                        new float[]{0f, 1f}),
                "CurveSampling's ascending check cannot see a NaN — every comparison with it is false");
    }

    /**
     * ⚠️ Keys closer together than two gaps leave nowhere to put the one being dragged. Clamping
     * into that empty interval would push it past its neighbour and throw out of the constructor,
     * so it stays where it is. Only a file can be this tight — {@code withKeyAdded} keeps a gap.
     */
    @Test
    void draggingAKeyWithNoRoomLeavesItAlone() {
        BlendCurve tight = BlendCurve.parse("LINEAR|0.0,0.0;0.0005,0.5;0.001,1.0", BlendCurve.LINEAR);
        assertEquals(3, tight.keyCount(), "the fixture has to be the tight curve, not the fallback");
        BlendCurve dragged = tight.withKeyMoved(1, 0.8f, 0.9f);
        assertEquals(tight.keyTime(1), dragged.keyTime(1), 0f, "x could not move");
        assertEquals(0.9f, dragged.keyValue(1), EPS, "but y still did");
    }

    @Test
    void isLinearRampOnlyAnswersYesForTheUntouchedCurve() {
        assertTrue(BlendCurve.LINEAR.isLinearRamp());
        assertFalse(BlendCurve.LINEAR.withKeyAdded(0.5f, 0.9f).isLinearRamp(), "a key was added");
        assertFalse(BlendCurve.LINEAR.withKeyMoved(1, 1f, 0.5f).isLinearRamp(), "an end was moved");
        assertFalse(curve(Interpolation.STEP, 0f, 0f, 1f, 1f).isLinearRamp(),
                "a step from 0 to 1 is not a ramp — it holds at 0 and then arrives");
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
        BlendCurve drawn = curve(Interpolation.LINEAR, 0f, 0f, 0.5f, 0.1f, 1f, 1f);
        assertEquals(drawn.apply(0.3f), AlphaBlendOption.CUSTOM.apply(0.3f, drawn), EPS);
        assertNotEquals(0.3f, AlphaBlendOption.CUSTOM.apply(0.3f, drawn), 1e-2f,
                "and that is a different number from linear, or this proves nothing");
    }

    /** Every other option ignores the curve — the keys stay remembered but unread. */
    @Test
    void anyOtherOptionIgnoresTheCurve() {
        BlendCurve drawn = curve(Interpolation.LINEAR, 0f, 0f, 0.5f, 0.1f, 1f, 1f);
        for (AlphaBlendOption option : AlphaBlendOption.values()) {
            if (option == AlphaBlendOption.CUSTOM) {
                continue;
            }
            assertEquals(option.apply(0.3f), option.apply(0.3f, drawn), 0f, option.name());
        }
    }
}
