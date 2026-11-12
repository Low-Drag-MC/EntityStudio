package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/**
 * {@link ClipCurve} — the named float curve an author attaches to a finished animation, and the
 * {@code curves} segment that carries it.
 */
class ClipCurveTest {

    private static final float EPS = 1e-5f;

    private static ClipCurve linear(String name, float... timeValuePairs) {
        int n = timeValuePairs.length / 2;
        float[] times = new float[n];
        float[] values = new float[n];
        for (int i = 0; i < n; i++) {
            times[i] = timeValuePairs[i * 2];
            values[i] = timeValuePairs[i * 2 + 1];
        }
        return new ClipCurve(name, Interpolation.LINEAR, times, values);
    }

    private static Track flatTrack() {
        return new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0, 0, 0, 0, 0, 0
                });
    }

    private static Clip clipWith(ClipCurve... curves) {
        return new Clip("c", 1f, false, new Track[] {flatTrack()}, Clip.NO_NOTIFIES, curves, null);
    }

    // ---- sampling

    @Test
    void linearInterpolatesBetweenKeys() {
        ClipCurve curve = linear("FootIK", 0f, 0f, 1f, 10f);
        assertEquals(0f, curve.valueAt(0f), EPS);
        assertEquals(2.5f, curve.valueAt(0.25f), EPS);
        assertEquals(10f, curve.valueAt(1f), EPS);
    }

    /** Outside the key range a curve holds its end key — the same rule a {@link Track} obeys. */
    @Test
    void outsideTheKeyRangeItHoldsTheEndKeys() {
        ClipCurve curve = linear("FootIK", 0.25f, 3f, 0.75f, 7f);
        assertEquals(3f, curve.valueAt(0f), EPS);
        assertEquals(7f, curve.valueAt(5f), EPS);
    }

    @Test
    void stepHoldsUntilTheNextKey() {
        ClipCurve curve = new ClipCurve("Gate", Interpolation.STEP, new float[] {0f, 0.5f}, new float[] {0f, 1f});
        assertEquals(0f, curve.valueAt(0.49f), EPS);
        assertEquals(1f, curve.valueAt(0.5f), EPS);
    }

    /**
     * CUBIC is glTF CUBICSPLINE: three floats per key, {@code (in, value, out)}, tangents per
     * second. A curve that assumed one float per key would read the in-tangent as the value —
     * and for a curve whose tangents happen to be zero that even looks right.
     */
    @Test
    void cubicReadsTheMiddleOfEachKeyTriple() {
        ClipCurve curve = new ClipCurve(
                "Ramp",
                Interpolation.CUBIC,
                new float[] {0f, 1f},
                //  in    value  out  |  in   value  out
                new float[] {-99f, 0f, 1f, 1f, 1f, -99f});
        assertEquals(0f, curve.valueAt(0f), EPS, "the key's value, not its in-tangent");
        assertEquals(1f, curve.valueAt(1f), EPS);
        // a Hermite with matching unit slopes over a unit interval is the straight line
        assertEquals(0.5f, curve.valueAt(0.5f), 1e-4f);
    }

    /** A one-key curve is a constant, and must not divide by a zero interval. */
    @Test
    void aSingleKeyIsAConstant() {
        ClipCurve curve = linear("Const", 0.4f, 5f);
        assertEquals(5f, curve.valueAt(0f), EPS);
        assertEquals(5f, curve.valueAt(0.4f), EPS);
        assertEquals(5f, curve.valueAt(9f), EPS);
    }

    @Test
    void theSameInvariantsAsATrackAreEnforced() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ClipCurve("x", Interpolation.LINEAR, new float[0], new float[0]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ClipCurve("x", Interpolation.LINEAR, new float[] {1f, 1f}, new float[] {0f, 0f}),
                "times must be strictly ascending");
        assertThrows(
                IllegalArgumentException.class,
                () -> new ClipCurve("x", Interpolation.CUBIC, new float[] {0f}, new float[] {0f}),
                "CUBIC needs three floats per key");
    }

    /** The cursor makes sequential reads O(1); it must not change the answer. */
    @Test
    void aCursorDoesNotChangeWhatIsSampled() {
        ClipCurve curve = linear("R", 0f, 0f, 0.25f, 1f, 0.5f, 2f, 0.75f, 3f, 1f, 4f);
        float[] out = new float[1];
        int cursor = -1;
        for (float t = 0f; t <= 1f; t += 0.05f) {
            cursor = curve.sample(t, cursor, out);
            assertEquals(curve.valueAt(t), out[0], EPS, "at t=" + t);
        }
    }

    // ---- on a clip

    @Test
    void aClipCarriesItsCurvesAndFindsThemByName() {
        Clip clip = clipWith(linear("A", 0f, 1f), linear("B", 0f, 2f));
        assertEquals(2, clip.curveCount());
        assertEquals(0, clip.curveIndexOf("A"));
        assertEquals(1, clip.curveIndexOf("B"));
        assertEquals(-1, clip.curveIndexOf("Nope"));
    }

    /**
     * A curve outliving the clip is the same inexpressible state a track past the duration is, and
     * is refused the same way — which is exactly why {@code ClipDocument} derives its duration
     * instead of letting one be authored below the content.
     */
    @Test
    void aCurveEndingPastTheDurationIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> clipWith(linear("Late", 0f, 0f, 2f, 1f)));
    }

    @Test
    void aClipWithNoCurvesIsStillTheOrdinaryCase() {
        Clip clip = new Clip("c", 1f, false, new Track[] {flatTrack()}, Clip.NO_NOTIFIES, null);
        assertEquals(0, clip.curveCount());
    }

    // ---- codec

    @Test
    void curvesSurviveTheCodecRoundTrip() {
        Clip clip = clipWith(
                linear("FootIK", 0f, 0f, 0.5f, 1f, 1f, 0f),
                new ClipCurve(
                        "Tangented", Interpolation.CUBIC, new float[] {0f, 1f}, new float[] {0f, 1f, 2f, 3f, 4f, 5f}));
        Clip back = ClipCodec.read(ClipCodec.write(clip));

        assertEquals(2, back.curveCount());
        assertEquals("FootIK", back.curve(0).name());
        assertEquals(Interpolation.CUBIC, back.curve(1).interp());
        assertArrayEquals(
                clip.curve(1).copyValues(),
                back.curve(1).copyValues(),
                EPS,
                "the CUBIC (in, value, out) triples come back intact");
        for (float t = 0f; t <= 1f; t += 0.1f) {
            assertEquals(clip.curve(0).valueAt(t), back.curve(0).valueAt(t), EPS, "at t=" + t);
        }
    }

    /**
     * The segment is absent for a clip with no curves, so every file written before curves existed
     * loads unchanged — an added segment must never need a converter to read an old file.
     */
    @Test
    void anOldFileWithNoCurvesSegmentReadsBackAsNoCurves() {
        Clip plain = new Clip("c", 1f, false, new Track[] {flatTrack()}, Clip.NO_NOTIFIES, null);
        CompoundTag tag = ClipCodec.write(plain);
        assertFalse(tag.contains("curves"), "nothing is written when there is nothing to write");

        // and a tag that never had the key — which is literally what an old file is
        tag.remove("curves");
        assertEquals(0, ClipCodec.read(tag).curveCount());
    }
}
