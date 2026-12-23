package com.lowdragmc.entitystudio.client.fx.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.RandomSource;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Triangles are picked by their size, whatever others lie among them. */
class TrianglesTest {

    /** The running sum of the areas of triangles whose corners follow one another in {@code p}. */
    private static float[] upTo(float... p) {
        float[] upTo = new float[p.length / 9];
        float sum = 0;
        for (int t = 0; t < upTo.length; t++) {
            sum += Triangles.area(p, t * 9, t * 9 + 3, t * 9 + 6, new Vector3f());
            upTo[t] = sum;
        }
        return upTo;
    }

    private static int[] picked(float[] upTo, int times) {
        RandomSource random = RandomSource.create(7);
        int[] picked = new int[upTo.length];
        for (int i = 0; i < times; i++) {
            picked[Triangles.pick(upTo, upTo.length, random)]++;
        }
        return picked;
    }

    @Test
    void oneThreeTimesAsLargeIsPickedThreeTimesAsOften() {
        int[] picked = picked(upTo(0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 0, 3, 0, 0, 0, 1, 0), 10_000);
        assertEquals(3f, picked[1] / (float) picked[0], 0.3f);
    }

    @Test
    void oneOfNoSizeOrNowhereIsNotPicked() {
        float nan = Float.NaN;
        float[] upTo = upTo(
                0, 0, 0, 0, 0, 0, 0, 0, 0, //
                0, 0, 0, 1, 0, 0, 0, 1, 0, //
                nan, 0, 0, 1, 0, 0, 0, 1, 0, //
                0, 0, 0, 1, 1, 1, 2, 2, 2, //
                0, 0, 0, 1, 0, 0, 0, 1, 0);
        assertEquals(1f, upTo[upTo.length - 1], 1e-6f);
        int[] picked = picked(upTo, 10_000);
        assertEquals(0, picked[0] + picked[2] + picked[3]);
        assertTrue(picked[1] > 4_500 && picked[4] > 4_500);
    }
}
