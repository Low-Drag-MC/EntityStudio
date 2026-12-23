package com.lowdragmc.entitystudio.client.fx.surface;

import java.util.Arrays;
import net.minecraft.util.Mth;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What of a body is between two planes square to one axis, looked at along two others: the places a {@link TightLine} is
 * drawn round.
 */
final class Cut implements Edges {

    private final Vector3f axis = new Vector3f();
    private final Vector3f across = new Vector3f();
    private final Vector3f along = new Vector3f();
    private float from;
    private float to;
    private float left;
    private float right;
    private float[] places = new float[256];
    private int size;
    private final Vector2f leftmost = new Vector2f();
    private final Vector2f rightmost = new Vector2f();

    /** How much of an edge is in the cut, as shares of the way along it. */
    private float in;

    private float out;

    /** Starts anew: what is {@code from} to {@code to} up {@code axis}, seen {@code across} and {@code along}. */
    Cut begin(Vector3fc axis, float from, float to, Vector3fc across, Vector3fc along) {
        this.axis.set(axis);
        this.across.set(across);
        this.along.set(along);
        this.from = from;
        this.to = to;
        size = 0;
        leftmost.set(Float.POSITIVE_INFINITY, 0f);
        rightmost.set(Float.NEGATIVE_INFINITY, 0f);
        return within(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
    }

    /** Leaves out what is further than {@code left} to {@code right} across, but for {@link #furthest}. */
    Cut within(float left, float right) {
        this.left = left;
        this.right = right;
        return this;
    }

    @Override
    public void edge(float ax, float ay, float az, float bx, float by, float bz) {
        float a = axis.x * ax + axis.y * ay + axis.z * az;
        float b = axis.x * bx + axis.y * by + axis.z * bz;
        in = 0f;
        out = 1f;
        if (!Float.isFinite(a + b) || !clip(a, b, from, to)) {
            return;
        }
        float acrossA = across.x * ax + across.y * ay + across.z * az;
        float acrossB = across.x * bx + across.y * by + across.z * bz;
        float alongA = along.x * ax + along.y * ay + along.z * az;
        float alongB = along.x * bx + along.y * by + along.z * bz;
        reach(Mth.lerp(in, acrossA, acrossB), Mth.lerp(in, alongA, alongB));
        reach(Mth.lerp(out, acrossA, acrossB), Mth.lerp(out, alongA, alongB));
        if (!clip(acrossA, acrossB, left, right)) {
            return;
        }
        add(Mth.lerp(in, acrossA, acrossB), Mth.lerp(in, alongA, alongB));
        // the next edge of the face starts where this one ends
        if (out < 1f) {
            add(Mth.lerp(out, acrossA, acrossB), Mth.lerp(out, alongA, alongB));
        }
    }

    /** Takes off the edge from {@code a} to {@code b} what is not {@code low} to {@code high}; false when none is left. */
    private boolean clip(float a, float b, float low, float high) {
        float way = b - a;
        if (way == 0f) {
            return a >= low && a <= high;
        }
        in = Math.max(in, ((way > 0f ? low : high) - a) / way);
        out = Math.min(out, ((way > 0f ? high : low) - a) / way);
        return in <= out;
    }

    private void reach(float across, float along) {
        if (across < leftmost.x) {
            leftmost.set(across, along);
        }
        if (across > rightmost.x) {
            rightmost.set(across, along);
        }
    }

    private void add(float across, float along) {
        if (size * 2 == places.length) {
            places = Arrays.copyOf(places, places.length * 2);
        }
        places[size * 2] = across;
        places[size * 2 + 1] = along;
        size++;
    }

    int size() {
        return size;
    }

    float across(int i) {
        return places[i * 2];
    }

    float along(int i) {
        return places[i * 2 + 1];
    }

    /** What is furthest across, to the right or the left; nowhere finite when there is nothing. */
    Vector2f furthest(boolean right) {
        return right ? rightmost : leftmost;
    }
}
