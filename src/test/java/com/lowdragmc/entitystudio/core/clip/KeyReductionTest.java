package com.lowdragmc.entitystudio.core.clip;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/** Which keys of a curve keyed every frame a tolerance lets go. */
class KeyReductionTest {

    private static final float[] TIMES = {0f, 0.25f, 0.5f, 0.75f, 1f};

    @Test
    void aLineIsItsTwoEndsAndACornerStays() {
        assertArrayEquals(
                new boolean[] {true, false, false, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 3f, 4f}, 1, false, 1e-4f));
        assertArrayEquals(
                new boolean[] {true, false, true, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 1f, 0f}, 1, false, 1e-4f));
        assertArrayEquals(
                new boolean[] {true, false, false, false, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2.05f, 3f, 4f}, 1, false, 0.1f),
                "a bump within the tolerance");
    }

    @Test
    void noToleranceKeepsEveryKey() {
        assertArrayEquals(
                new boolean[] {true, true, true, true, true},
                KeyReduction.keep(TIMES, new float[] {0f, 1f, 2f, 3f, 4f}, 1, false, 0f));
    }

    /** A steady turn is not a line through the quaternions' numbers, but it is once the line is normalized. */
    @Test
    void aTurnIsMeasuredAsItIsPlayedNormalized() {
        float[] values = new float[TIMES.length * 4];
        for (int i = 0; i < TIMES.length; i++) {
            Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(5 * i));
            values[i * 4] = turn.x;
            values[i * 4 + 1] = turn.y;
            values[i * 4 + 2] = turn.z;
            values[i * 4 + 3] = turn.w;
        }
        boolean[] kept = KeyReduction.keep(TIMES, values, 4, true, 2e-3f);
        assertArrayEquals(new boolean[] {true, false, false, false, true}, kept);
    }
}
