package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Hand-computed golden tests for the three glTF interpolation modes (05 §2). */
class TrackSamplingTest {
    private static final float EPS = 1e-5f;

    private static float[] sample(Track track, float t) {
        float[] out = new float[4];
        track.sample(t, -1, out);
        return out;
    }

    @Test
    void linearInterpolatesComponentWise() {
        Track track = new Track("j", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 2f, 4f, 6f
        });
        float[] mid = sample(track, 0.5f);
        assertEquals(1f, mid[0], EPS);
        assertEquals(2f, mid[1], EPS);
        assertEquals(3f, mid[2], EPS);
    }

    @Test
    void clampsBeforeFirstAndAfterLastKey() {
        Track track = new Track("j", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0.5f, 1f}, new float[] {
            1f, 1f, 1f, 5f, 5f, 5f
        });
        assertEquals(1f, sample(track, 0f)[0], EPS); // before first key -> first value
        assertEquals(5f, sample(track, 2f)[0], EPS); // after last key -> last value
        assertEquals(5f, sample(track, 1f)[0], EPS); // exactly last key
    }

    @Test
    void stepHoldsLeftValue() {
        Track track = new Track("j", TrackPath.SCALE, Interpolation.STEP, new float[] {0f, 1f, 2f}, new float[] {
            1f, 1f, 1f, 2f, 2f, 2f, 3f, 3f, 3f
        });
        assertEquals(1f, sample(track, 0.999f)[0], EPS);
        assertEquals(2f, sample(track, 1f)[0], EPS);
        assertEquals(2f, sample(track, 1.5f)[0], EPS);
        assertEquals(3f, sample(track, 2f)[0], EPS);
    }

    @Test
    void cubicWithZeroTangentsIsSmoothstepLike() {
        // keys at t=0 (v=0) and t=2 (v=1), all tangents zero -> hermite h00/h01 only
        Track track = new Track("j", TrackPath.TRANSLATION, Interpolation.CUBIC, new float[] {0f, 2f}, new float[] {
            0, 0, 0, 0, 0, 0, 0, 0, 0, // key0: in, value(0), out
            0, 0, 0, 1, 1, 1, 0, 0, 0
        }); // key1: in, value(1), out
        assertEquals(0.5f, sample(track, 1f)[0], EPS); // h00(0.5)=0.5, h01(0.5)=0.5
        assertEquals(0f, sample(track, 0f)[0], EPS);
        assertEquals(1f, sample(track, 2f)[0], EPS);
    }

    @Test
    void cubicUsesOutTangentOfLeftKey() {
        // p0=p1=0, out tangent of key0 = 1/s, in tangent of key1 = 0; td=2, s=0.5
        // v = h10 * td * m0 = 0.125 * 2 * 1 = 0.25
        Track track = new Track("j", TrackPath.TRANSLATION, Interpolation.CUBIC, new float[] {0f, 2f}, new float[] {
            0, 0, 0, 0, 0, 0, 1, 0, 0, // key0: out tangent x=1
            0, 0, 0, 0, 0, 0, 0, 0, 0
        });
        assertEquals(0.25f, sample(track, 1f)[0], EPS);
        assertEquals(0f, sample(track, 1f)[1], EPS);
    }

    @Test
    void rotationLinearIsNormalizedNlerp() {
        // identity -> 90 deg around Z; nlerp at alpha=0.5 equals exact 45 deg rotation
        float s = (float) Math.sin(Math.PI / 4);
        float c = (float) Math.cos(Math.PI / 4);
        Track track = new Track(
                "j", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0, 0, 0, 1, 0, 0, s, c
                });
        float[] mid = sample(track, 0.5f);
        float halfS = (float) Math.sin(Math.PI / 8);
        float halfC = (float) Math.cos(Math.PI / 8);
        assertEquals(halfS, mid[2], 1e-4f);
        assertEquals(halfC, mid[3], 1e-4f);
        // normalized
        float len = mid[0] * mid[0] + mid[1] * mid[1] + mid[2] * mid[2] + mid[3] * mid[3];
        assertEquals(1f, len, EPS);
    }

    @Test
    void sequentialCursorMatchesColdLookup() {
        int keys = 100;
        float[] times = new float[keys];
        float[] values = new float[keys * 3];
        for (int i = 0; i < keys; i++) {
            times[i] = i * 0.05f;
            values[i * 3] = i;
        }
        Track track = new Track("j", TrackPath.TRANSLATION, Interpolation.LINEAR, times, values);
        float[] warm = new float[4];
        float[] cold = new float[4];
        int cursor = -1;
        for (float t = 0; t < times[keys - 1]; t += 0.013f) {
            cursor = track.sample(t, cursor, warm);
            track.sample(t, -1, cold);
            assertEquals(cold[0], warm[0], EPS, "diverged at t=" + t);
        }
    }

    @Test
    void validatesKeyOrderAndValueCount() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Track("j", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0f}, new float[6]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Track("j", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[5]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Track(
                        "j",
                        TrackPath.ROTATION,
                        Interpolation.CUBIC,
                        new float[] {0f},
                        new float[4])); // CUBIC needs 12 per rotation key
    }
}
