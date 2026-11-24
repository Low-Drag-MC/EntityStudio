package com.lowdragmc.entitystudio.core.clip;

import java.util.Arrays;

/**
 * Which keys of a curve keyed every frame can go: a key goes when a straight line between the keys kept either side
 * of it still passes within a tolerance of every frame between them. The first and last keys always stay.
 *
 * <p>The line is the one the curve is played through: a value interpolated linearly, a rotation normalized after (as
 * {@link Track#sample} does). How far off a frame is, is measured as what the channel is: a turn by its angle in
 * degrees, a place by its distance in the clip's own units, a scale and a plain number by each of its numbers.
 *
 * <p>Two rotation keys kept side by side are never as much as half a turn apart: played between them, a turn goes the
 * short way round, and two keys further apart than that would play the turn backwards however well the frames between
 * them fit.
 */
public final class KeyReduction {

    private KeyReduction() {}

    /**
     * The most two kept rotation keys may be apart, as the dot product of their quaternions: 160°, short enough of half
     * a turn that rounding cannot tip the short way round over to the other side.
     */
    private static final float MOST_TURN_DOT = (float) Math.cos(Math.toRadians(80));

    private static final int NUMBER = 0;
    private static final int PLACE = 1;
    private static final int TURN = 2;
    private static final int SIZE = 3;

    /**
     * For a clip track's channel.
     *
     * @param times     strictly ascending
     * @param values    the channel's numbers a key ({@link TrackPath#components})
     * @param tolerance the most a frame may be off: degrees for a rotation, the clip's units for a translation, each
     *                  number of a scale; every key is kept for none above zero
     * @return whether each key stays
     */
    public static boolean[] keep(float[] times, float[] values, TrackPath path, float tolerance) {
        int kind =
                switch (path) {
                    case TRANSLATION -> PLACE;
                    case ROTATION -> TURN;
                    case SCALE -> SIZE;
                };
        return keep(times, values, path.components(), kind, tolerance);
    }

    /** For a curve of one number a key: within {@code tolerance} of it. */
    public static boolean[] keep(float[] times, float[] values, float tolerance) {
        return keep(times, values, 1, NUMBER, tolerance);
    }

    private static boolean[] keep(float[] times, float[] values, int components, int kind, float tolerance) {
        int count = times.length;
        boolean[] kept = new boolean[count];
        if (!(tolerance > 0f) || count <= 2) {
            Arrays.fill(kept, true);
            return kept;
        }
        kept[0] = true;
        kept[count - 1] = true;
        // a turn of the tolerance as the distance between two unit quaternions: 2 sin(angle / 4)
        float most = kind == TURN ? 2f * (float) Math.sin(Math.toRadians(tolerance) / 4.0) : tolerance;
        float mostSquared = most * most;
        float[] line = new float[components];
        int from = 0;
        int to = 2;
        while (to < count) {
            if (fits(times, values, components, kind, tolerance, mostSquared, from, to, line)) {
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
            int kind,
            float tolerance,
            float mostSquared,
            int from,
            int to,
            float[] line) {
        int a = from * components;
        int b = to * components;
        if (kind == TURN) {
            float dot = 0f;
            for (int c = 0; c < 4; c++) {
                dot += values[a + c] * values[b + c];
            }
            if (dot < MOST_TURN_DOT) {
                return false;
            }
        }
        float span = times[to] - times[from];
        for (int i = from + 1; i < to; i++) {
            float alpha = (times[i] - times[from]) / span;
            float length = 0f;
            for (int c = 0; c < components; c++) {
                line[c] = values[a + c] + (values[b + c] - values[a + c]) * alpha;
                length += line[c] * line[c];
            }
            int at = i * components;
            switch (kind) {
                case TURN -> {
                    if (length > 1e-16f) {
                        float inverse = 1f / (float) Math.sqrt(length);
                        for (int c = 0; c < 4; c++) {
                            line[c] *= inverse;
                        }
                    }
                    // the frame's turn and the line's by the chord between them, either sign of the frame's quaternion:
                    // an arc cosine of a float dot product cannot see under a few hundredths of a degree
                    float dot = 0f;
                    for (int c = 0; c < 4; c++) {
                        dot += line[c] * values[at + c];
                    }
                    float sign = dot < 0f ? -1f : 1f;
                    float chord = 0f;
                    for (int c = 0; c < 4; c++) {
                        float d = line[c] - sign * values[at + c];
                        chord += d * d;
                    }
                    if (chord > mostSquared) {
                        return false;
                    }
                }
                case PLACE -> {
                    float distance = 0f;
                    for (int c = 0; c < 3; c++) {
                        float d = line[c] - values[at + c];
                        distance += d * d;
                    }
                    if (distance > mostSquared) {
                        return false;
                    }
                }
                default -> {
                    for (int c = 0; c < components; c++) {
                        if (Math.abs(line[c] - values[at + c]) > tolerance) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
}
