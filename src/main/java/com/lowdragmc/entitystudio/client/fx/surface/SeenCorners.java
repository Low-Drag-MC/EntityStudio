package com.lowdragmc.entitystudio.client.fx.surface;

import java.util.Arrays;
import net.minecraft.util.Mth;

/**
 * The corners of what can be seen of a face, which may be much less than the face: a wing is painted on a square. They
 * go round it, each as two shares, of the way along the face's first side and of the way along the one it starts at.
 */
final class SeenCorners {

    /** Pixels a side is looked at in at the most. */
    private static final int MOST_PIXELS = 32;

    private static final float[] NONE = {};

    private SeenCorners() {}

    /**
     * Empty when nothing of it is seen.
     *
     * @param uv the place on the texture of each corner of the face, two numbers each
     * @param corners how many it has, 3 or 4
     */
    static float[] of(SeenPixels pixels, float[] uv, int corners) {
        int last = (corners - 1) * 2;
        float au = uv[2] - uv[0];
        float av = uv[3] - uv[1];
        float bu = uv[last] - uv[0];
        float bv = uv[last + 1] - uv[1];
        int columns = pixels.between(au, av, MOST_PIXELS);
        int rows = pixels.between(bu, bv, MOST_PIXELS);
        boolean quad = corners == 4;
        // what a quad's far corner is off a parallelogram's
        float cu = quad ? uv[4] - uv[0] - au - bu : 0f;
        float cv = quad ? uv[5] - uv[1] - av - bv : 0f;

        // how far what is seen goes on each line between two rows
        int[] first = new int[rows + 1];
        int[] end = new int[rows + 1];
        Arrays.fill(first, columns);
        boolean any = false;
        for (int row = 0; row < rows; row++) {
            float t = (row + 0.5f) / rows;
            for (int column = 0; column < columns; column++) {
                float s = (column + 0.5f) / columns;
                if (!quad && s + t > 1f) {
                    break;
                }
                if (pixels.at(uv[0] + s * au + t * bu + s * t * cu, uv[1] + s * av + t * bv + s * t * cv)) {
                    any = true;
                    for (int line = row; line <= row + 1; line++) {
                        first[line] = Math.min(first[line], column);
                        end[line] = Math.max(end[line], column + 1);
                    }
                }
            }
        }
        if (!any) {
            return NONE;
        }

        float[] found = new float[(rows + 1) * 4];
        int size = 0;
        for (int line = 0; line <= rows; line++) {
            if (first[line] < end[line]) {
                size = add(found, 0, size, end[line] / (float) columns, line / (float) rows);
            }
        }
        int start = size;
        for (int line = rows; line >= 0; line--) {
            if (first[line] < end[line]) {
                size = add(found, start, size, first[line] / (float) columns, line / (float) rows);
            }
        }
        if (!quad) {
            for (int i = 0; i < size; i += 2) {
                float over = Math.max(0f, found[i] + found[i + 1] - 1f) / 2f;
                found[i] = Mth.clamp(found[i] - over, 0f, 1f);
                found[i + 1] = Mth.clamp(found[i + 1] - over, 0f, 1f);
            }
        }
        return Arrays.copyOf(found, size);
    }

    /** Adds one, taking out those since {@code start} that are inside of the line to it. */
    private static int add(float[] to, int start, int size, float s, float t) {
        while (size - start >= 4) {
            float as = to[size - 4];
            float at = to[size - 3];
            if ((to[size - 2] - as) * (t - at) - (to[size - 1] - at) * (s - as) > 0f) {
                break;
            }
            size -= 2;
        }
        to[size] = s;
        to[size + 1] = t;
        return size + 2;
    }
}
