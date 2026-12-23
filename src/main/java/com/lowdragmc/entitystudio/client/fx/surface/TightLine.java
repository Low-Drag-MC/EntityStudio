package com.lowdragmc.entitystudio.client.fx.surface;

import net.minecraft.util.Mth;
import org.joml.Vector2f;

/**
 * A line drawn tight round what a {@link Cut} holds, as a cord pulled round it would lie: closed all round it, or over it
 * from one place to another. A place on it is told by how far along the line it is.
 */
final class TightLine {

    /** The ways it is pulled out in, all round. */
    private static final int WAYS = 32;

    private static final float[] X = new float[WAYS];
    private static final float[] Y = new float[WAYS];

    static {
        for (int i = 0; i < WAYS; i++) {
            X[i] = Mth.cos(i * Mth.TWO_PI / WAYS);
            Y[i] = Mth.sin(i * Mth.TWO_PI / WAYS);
        }
    }

    /** The furthest place each way of what it is drawn round. */
    private final float[] outX = new float[WAYS];

    private final float[] outY = new float[WAYS];
    private boolean empty = true;

    private final float[] x = new float[WAYS + 2];
    private final float[] y = new float[WAYS + 2];
    private final float[] upTo = new float[WAYS + 2];
    private int size;
    private boolean closed;
    private float start;
    private final Vector2f middle = new Vector2f();

    /** Takes what {@code cut} holds as what it is to be drawn round from now on. */
    TightLine take(Cut cut) {
        empty = cut.size() == 0;
        for (int way = 0; way < WAYS && !empty; way++) {
            float most = Float.NEGATIVE_INFINITY;
            for (int i = 0, count = cut.size(); i < count; i++) {
                float far = cut.across(i) * X[way] + cut.along(i) * Y[way];
                if (far > most) {
                    most = far;
                    outX[way] = cut.across(i);
                    outY[way] = cut.along(i);
                }
            }
        }
        return this;
    }

    boolean isEmpty() {
        return empty;
    }

    /**
     * All round, {@code off} outside, unless there is nothing to go round.
     *
     * @param facingX with {@code facingY}, the way from its middle it starts in
     */
    void round(float off, float facingX, float facingY) {
        begin(true);
        if (empty) {
            return;
        }
        for (int way = 0; way < WAYS; way++) {
            add(outX[way] + X[way] * off, outY[way] + Y[way] * off);
        }
        add(x[0], y[0]);
        findMiddle();
        start = towards(facingX, facingY);
    }

    /**
     * Over it, {@code off} outside, from {@code ax, ay} to {@code bx, by}: the first at the near end of the first axis, the
     * other at its far one, and the second axis pointing the way it goes over.
     */
    void over(float off, float ax, float ay, float bx, float by) {
        begin(false);
        add(ax, ay);
        for (int way = WAYS / 2; way >= 0 && !empty; way--) {
            float ends = Math.max(ax * X[way] + ay * Y[way], bx * X[way] + by * Y[way]);
            if (outX[way] * X[way] + outY[way] * Y[way] + off > ends) {
                add(outX[way] + X[way] * off, outY[way] + Y[way] * off);
            }
        }
        add(bx, by);
        findMiddle();
    }

    private void begin(boolean closed) {
        this.closed = closed;
        start = 0f;
        size = 0;
    }

    private void add(float px, float py) {
        upTo[size] = size == 0 ? 0f : upTo[size - 1] + Vector2f.distance(x[size - 1], y[size - 1], px, py);
        x[size] = px;
        y[size] = py;
        size++;
    }

    private void findMiddle() {
        float left = Float.POSITIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY;
        float low = Float.POSITIVE_INFINITY;
        float high = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < size; i++) {
            left = Math.min(left, x[i]);
            right = Math.max(right, x[i]);
            low = Math.min(low, y[i]);
            high = Math.max(high, y[i]);
        }
        middle.set((left + right) / 2f, (low + high) / 2f);
    }

    Vector2f middle() {
        return middle;
    }

    /** How many corners it has; the first of a closed one is its last as well. */
    int size() {
        return size;
    }

    float x(int i) {
        return x[i];
    }

    float y(int i) {
        return y[i];
    }

    /** How much of the way round a closed one is from its first corner to where it starts. */
    float startShare() {
        return length() > 0f ? start / length() : 0f;
    }

    float length() {
        return size == 0 ? 0f : upTo[size - 1];
    }

    /** How far along the line, from its first corner, it is met going from its middle {@code wayX, wayY}. */
    private float towards(float wayX, float wayY) {
        float found = 0f;
        float best = Float.NEGATIVE_INFINITY;
        for (int i = 1; i < size; i++) {
            float ax = x[i - 1] - middle.x;
            float ay = y[i - 1] - middle.y;
            float bx = x[i] - middle.x;
            float by = y[i] - middle.y;
            float sideA = wayX * ay - wayY * ax;
            float sideB = wayX * by - wayY * bx;
            if (sideA * sideB > 0f || sideA == sideB) {
                continue;
            }
            float t = sideA / (sideA - sideB);
            float ahead = wayX * Mth.lerp(t, ax, bx) + wayY * Mth.lerp(t, ay, by);
            if (ahead > best) {
                best = ahead;
                found = Mth.lerp(t, upTo[i - 1], upTo[i]);
            }
        }
        return found;
    }

    /** The place {@code far} along it from where it starts, going on round a closed one. */
    Vector2f at(float far, Vector2f dest) {
        float length = length();
        if (closed) {
            far = length > 0f ? Mth.positiveModulo(far + start, length) : 0f;
        }
        if (size < 2) {
            return size == 0 ? dest.set(0f) : dest.set(x[0], y[0]);
        }
        int i = piece(upTo, size, far);
        float t = share(upTo, i, far);
        return dest.set(Mth.lerp(t, x[i - 1], x[i]), Mth.lerp(t, y[i - 1], y[i]));
    }

    /**
     * The corner at the end of the piece {@code far} along a line is on.
     *
     * @param upTo how far along it each of its {@code size} corners is, of which it has two or more
     */
    static int piece(float[] upTo, int size, float far) {
        int i = 1;
        while (i < size - 1 && upTo[i] < far) {
            i++;
        }
        return i;
    }

    /** How much of the piece that ends at corner {@code i} is before {@code far}. */
    static float share(float[] upTo, int i, float far) {
        float piece = upTo[i] - upTo[i - 1];
        return piece > 0f ? Mth.clamp((far - upTo[i - 1]) / piece, 0f, 1f) : 0f;
    }

    /** The place where it is met going from its middle {@code wayX, wayY}. */
    Vector2f met(float wayX, float wayY, Vector2f dest) {
        return at(towards(wayX, wayY) - start, dest);
    }
}
