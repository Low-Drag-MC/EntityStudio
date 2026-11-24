package com.lowdragmc.entitystudio.core.clip;

import java.util.Arrays;

/**
 * Which keys of a curve keyed every frame can go: a key goes when a straight line between the keys kept either side
 * of it still passes within a tolerance of every frame between them. The first and last keys always stay.
 *
 * <p>The line is the one the curve is played through: a value interpolated linearly, a rotation normalized after (as
 * {@link Track#sample} does).
 */
public final class KeyReduction {

    private KeyReduction() {}

    /**
     * @param times      strictly ascending
     * @param values     {@code components} numbers a key
     * @param rotation   whether each key is a quaternion, normalized when interpolated
     * @param tolerance  the most any one number may be off at a frame; every key is kept for none above zero
     * @return whether each key stays
     */
    public static boolean[] keep(float[] times, float[] values, int components, boolean rotation, float tolerance) {
        int count = times.length;
        boolean[] kept = new boolean[count];
        if (!(tolerance > 0f) || count <= 2) {
            Arrays.fill(kept, true);
            return kept;
        }
        kept[0] = true;
        kept[count - 1] = true;
        float[] line = new float[components];
        int from = 0;
        int to = 2;
        while (to < count) {
            if (fits(times, values, components, rotation, tolerance, from, to, line)) {
                to++;
                continue;
            }
            kept[to - 1] = true;
            from = to - 1;
            to = from + 2;
        }
        return kept;
    }

    /** Whether every frame strictly between {@code from} and {@code to} is within the tolerance of their line. */
    private static boolean fits(
            float[] times,
            float[] values,
            int components,
            boolean rotation,
            float tolerance,
            int from,
            int to,
            float[] line) {
        float span = times[to] - times[from];
        for (int i = from + 1; i < to; i++) {
            float alpha = (times[i] - times[from]) / span;
            float length = 0f;
            for (int c = 0; c < components; c++) {
                float a = values[from * components + c];
                line[c] = a + (values[to * components + c] - a) * alpha;
                length += line[c] * line[c];
            }
            if (rotation && length > 1e-16f) {
                float inverse = 1f / (float) Math.sqrt(length);
                for (int c = 0; c < components; c++) {
                    line[c] *= inverse;
                }
            }
            for (int c = 0; c < components; c++) {
                if (Math.abs(line[c] - values[i * components + c]) > tolerance) {
                    return false;
                }
            }
        }
        return true;
    }
}
