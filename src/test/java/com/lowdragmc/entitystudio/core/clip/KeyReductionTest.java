package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** Which keys of a curve keyed every frame a tolerance lets go. */
class KeyReductionTest {

    private static final float[] TIMES = {0f, 0.25f, 0.5f, 0.75f, 1f};

    @Test
    void aLineIsItsTwoEndsAndACornerStays() {
        assertArrayEquals(
                new boolean[] {true, false, false, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 3f, 4f}, 1e-4f));
        assertArrayEquals(
                new boolean[] {true, false, true, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 1f, 0f}, 1e-4f));
        assertArrayEquals(
                new boolean[] {true, false, false, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2.05f, 3f, 4f}, 0.1f),
                "a bump within the tolerance");
    }

    @Test
    void noToleranceKeepsEveryKey() {
        assertArrayEquals(
                new boolean[] {true, true, true, true, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 3f, 4f}, 0f));
    }

    /** A steady turn is not a line through the quaternions' numbers, but it is once the line is normalized. */
    @Test
    void aTurnIsMeasuredAsItIsPlayedNormalized() {
        float[] values = turnsAboutY(TIMES.length, 5f);
        boolean[] kept = KeyReduction.keep(TIMES, values, TrackPath.ROTATION, 0.1f);
        assertArrayEquals(new boolean[] {true, false, false, false, true}, kept);
    }

    /** A place is off by how far it is, not by each of its numbers: a corner off by 0.08 on two axes is 0.11 away. */
    @Test
    void aPlaceIsOffByItsDistance() {
        float[] values = {0f, 0f, 0f, 1f, 1f, 0f, 2.08f, 1.92f, 0f, 3f, 3f, 0f, 4f, 4f, 0f};
        assertArrayEquals(
                new boolean[] {true, false, true, false, true},
                KeyReduction.keep(TIMES, values, TrackPath.TRANSLATION, 0.1f),
                "0.113 off: kept");
        assertArrayEquals(
                new boolean[] {true, false, false, false, true},
                KeyReduction.keep(TIMES, values, TrackPath.TRANSLATION, 0.12f));
    }

    /**
     * A whole turn in a second, a key a frame: whatever the tolerance, the keys kept play it the same way round at every
     * frame. Two keys kept half a turn or more apart play the turn between them backwards (a rotation between two keys
     * goes the short way), and a turn that fits the frames between still fits whichever way round it goes.
     */
    @Test
    void aSpinIsNeverPlayedBackwards() {
        int frames = 31;
        float[] times = new float[frames];
        for (int i = 0; i < frames; i++) {
            times[i] = i / 30f;
        }
        float[] values = turnsAboutY(frames, 12f);
        for (float tolerance : new float[] {0.1f, 1f, 5f, 10f, 30f, 90f, 180f}) {
            boolean[] kept = KeyReduction.keep(times, values, TrackPath.ROTATION, tolerance);
            Track played = keptTrack(times, values, kept);
            float[] sampled = new float[4];
            float previousYaw = 0f;
            float unwound = 0f;
            int cursor = -1;
            for (int i = 0; i < frames; i++) {
                cursor = played.sample(times[i], cursor, sampled);
                float yaw = (float) Math.toDegrees(2 * Math.atan2(sampled[1], sampled[3]));
                float step = wrap(yaw - previousYaw);
                if (i > 0) {
                    assertTrue(
                            step > 0f,
                            "at a tolerance of " + tolerance + "°, frame " + i + " turns " + step
                                    + "° from the one before: the spin goes the other way");
                    unwound += step;
                }
                previousYaw = yaw;
                float off = Math.abs(wrap(unwound - 12f * i));
                assertTrue(
                        off <= tolerance + 1e-3f,
                        "at a tolerance of " + tolerance + "°, frame " + i + " is " + off + "° off");
            }
            assertEquals(360f, unwound, 1e-2f, "a whole turn, at a tolerance of " + tolerance + "°");
        }
    }

    private static Track keptTrack(float[] times, float[] values, boolean[] kept) {
        int count = 0;
        for (boolean each : kept) {
            count += each ? 1 : 0;
        }
        float[] keptTimes = new float[count];
        float[] keptValues = new float[count * 4];
        for (int i = 0, to = 0; i < kept.length; i++) {
            if (kept[i]) {
                keptTimes[to] = times[i];
                System.arraycopy(values, i * 4, keptValues, to * 4, 4);
                to++;
            }
        }
        return new Track("spun", TrackPath.ROTATION, Interpolation.LINEAR, keptTimes, keptValues);
    }

    /** A turn of {@code degrees} more each key about Y, each key on the same side of the sphere as the one before. */
    private static float[] turnsAboutY(int keys, float degrees) {
        float[] values = new float[keys * 4];
        for (int i = 0; i < keys; i++) {
            Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(degrees * i));
            if (i > 0) {
                float dot = values[i * 4 - 4] * turn.x
                        + values[i * 4 - 3] * turn.y
                        + values[i * 4 - 2] * turn.z
                        + values[i * 4 - 1] * turn.w;
                if (dot < 0f) {
                    turn.set(-turn.x, -turn.y, -turn.z, -turn.w);
                }
            }
            values[i * 4] = turn.x;
            values[i * 4 + 1] = turn.y;
            values[i * 4 + 2] = turn.z;
            values[i * 4 + 3] = turn.w;
        }
        return values;
    }

    private static float wrap(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped > 180f) {
            wrapped -= 360f;
        } else if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }
}
