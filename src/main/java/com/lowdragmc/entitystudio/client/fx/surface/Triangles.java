package com.lowdragmc.entitystudio.client.fx.surface;

import java.util.Arrays;
import net.minecraft.util.RandomSource;
import org.joml.Vector3f;

/** Picks among triangles by their size, and a place on the one picked. */
final class Triangles {

    /** Tries at a place that can be seen, before giving one up. */
    static final int TRIES = 24;
    /** Places tried to tell how much of a surface can be seen. */
    static final int TRIED_FOR_SHARE = 400;

    private Triangles() {}

    /** The triangle {@code upTo}, the running sum of the areas of the first {@code count}, has at a random height. */
    static int pick(float[] upTo, int count, RandomSource random) {
        return at(upTo, count, random.nextFloat());
    }

    /** The triangle {@code upTo} has {@code share} of the way up. */
    static int at(float[] upTo, int count, float share) {
        int found = Arrays.binarySearch(upTo, 0, count, share * upTo[count - 1]);
        return Math.min(count - 1, found < 0 ? -found - 1 : found);
    }

    /** Shares of a triangle's three corners in a place on it, any as likely as another. */
    static void place(RandomSource random, Vector3f shares) {
        float r = random.nextFloat();
        place(r, random.nextFloat(), shares);
    }

    /** The same, by two numbers below 1. */
    static void place(float r, float q, Vector3f shares) {
        float out = (float) Math.sqrt(r);
        shares.set(1f - out, out * (1f - q), out * q);
    }

    static float mix(Vector3f shares, float a, float b, float c) {
        return shares.x * a + shares.y * b + shares.z * c;
    }

    /** Across the triangle whose corners start at {@code a}, {@code b} and {@code c} of {@code p}: twice its area long. */
    static Vector3f across(float[] p, int a, int b, int c, Vector3f dest) {
        return across(p[a], p[a + 1], p[a + 2], p[b], p[b + 1], p[b + 2], p[c], p[c + 1], p[c + 2], dest);
    }

    static Vector3f across(
            float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, Vector3f dest) {
        float ux = bx - ax;
        float uy = by - ay;
        float uz = bz - az;
        float vx = cx - ax;
        float vy = cy - ay;
        float vz = cz - az;
        return dest.set(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx);
    }

    /** Its area; 0 for one with a corner that is nowhere, which would leave every sum after it without a value. */
    static float area(float[] p, int a, int b, int c, Vector3f scratch) {
        float area = across(p, a, b, c, scratch).length() / 2f;
        return Float.isFinite(area) ? area : 0f;
    }
}
