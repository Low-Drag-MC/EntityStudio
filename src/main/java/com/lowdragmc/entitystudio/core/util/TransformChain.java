package com.lowdragmc.entitystudio.core.util;

import java.util.Arrays;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/**
 * A matrix kept as the links that made it — where the body is, then each object and each joint down to a bone — so
 * two of them can be blended link by link. A hand halfway between two frames of a swing is then where the shoulder and
 * the elbow halfway between them put it, on the arc; blending the hand's own two matrices cuts the chord across it.
 *
 * <p>Built root first with {@link #push}, each matrix absolute (the level's space); a link is the step from the one
 * before, kept as a translation, a turn and the scale or shear left over. Blending lerps the first, slerps the second
 * and lerps the third, then composes the links again. {@link #matrix} is the last matrix pushed, exactly.
 *
 * <p>Allocates nothing once its storage has grown to the longest chain it has held. Not thread safe.
 */
public final class TransformChain {

    /** More links than any rig has from the level to a bone; past it the chain starts again from what it has. */
    public static final int MAX_LINKS = 64;

    // translation xyz, turn xyzw, then the 3x3 left over once the turn is taken out, by column
    private static final int STRIDE = 16;

    private static final long RESTARTED = 0x9E3779B97F4A7C15L;

    private float[] links = new float[8 * STRIDE];
    private int size;
    private long key;
    private final Matrix4f whole = new Matrix4f();

    private final Matrix4f inverse = new Matrix4f();
    private final Matrix4f step = new Matrix4f();
    private final Matrix3f rest = new Matrix3f();
    private final Matrix3f unturn = new Matrix3f();
    private final Quaternionf turn = new Quaternionf();
    private final Quaternionf turnTo = new Quaternionf();
    private final float[] from = new float[STRIDE];
    private final float[] to = new float[STRIDE];

    public void clear() {
        size = 0;
        key = 0L;
        whole.identity();
    }

    /** How many links; 0 before anything is pushed. */
    public int size() {
        return size;
    }

    /**
     * What the links are, mixed from the identities pushed: two chains of the same size and key were built through
     * the same objects and joints, and blend link by link.
     */
    public long key() {
        return key;
    }

    /**
     * The next matrix down, absolute; {@code identity} says what it is (an object, a joint of a skeleton). After a
     * matrix whose axes do not span space (a bone scaled to nothing) the step to the next cannot be worked out, and
     * the chain starts again from {@code absolute}; so it does past {@link #MAX_LINKS}.
     */
    public TransformChain push(Matrix4fc absolute, long identity) {
        if (size == 0) {
            store(absolute, 0);
        } else if (size >= MAX_LINKS || !Rotations.whole(whole)) {
            // one link for everything down to here: not the chain that is built through the same links in full
            size = 0;
            key = RESTARTED;
            store(absolute, 0);
        } else {
            AffineInverse.of(whole, inverse).mul(absolute, step);
            store(step, size);
        }
        size++;
        key = key * 0x100000001B3L + identity;
        whole.set(absolute);
        return this;
    }

    /** The last matrix pushed, exactly; identity for an empty chain. */
    public Matrix4f matrix(Matrix4f dest) {
        return dest.set(whole);
    }

    /**
     * {@code f} of the way from this chain to {@code to}, link by link; this one at 0 and {@code to} at 1, exactly. Two
     * chains that were not built through the same links blend their whole matrices instead, as one link each.
     */
    public Matrix4f blend(TransformChain to, float f, Matrix4f dest) {
        if (f == 0f) {
            return dest.set(whole);
        }
        if (f == 1f) {
            return dest.set(to.whole);
        }
        if (size != to.size || key != to.key || size == 0) {
            decompose(whole, this.from, 0);
            decompose(to.whole, this.to, 0);
            return compose(this.from, 0, this.to, 0, f, dest);
        }
        dest.identity();
        for (int i = 0; i < size; i++) {
            compose(links, i * STRIDE, to.links, i * STRIDE, f, step);
            dest.mul(step);
        }
        return dest;
    }

    private void store(Matrix4fc link, int index) {
        int needed = (index + 1) * STRIDE;
        if (links.length < needed) {
            links = Arrays.copyOf(links, Math.max(needed, links.length * 2));
        }
        decompose(link, links, index * STRIDE);
    }

    private void decompose(Matrix4fc m, float[] into, int at) {
        Rotations.of(m, turn).normalize();
        // what is left once the turn is taken out: the turn's inverse times the 3x3, so the turn times it is the 3x3
        unturn.set(turn).transpose().mul(rest.set(m), rest);
        into[at] = m.m30();
        into[at + 1] = m.m31();
        into[at + 2] = m.m32();
        into[at + 3] = turn.x;
        into[at + 4] = turn.y;
        into[at + 5] = turn.z;
        into[at + 6] = turn.w;
        into[at + 7] = rest.m00;
        into[at + 8] = rest.m01;
        into[at + 9] = rest.m02;
        into[at + 10] = rest.m10;
        into[at + 11] = rest.m11;
        into[at + 12] = rest.m12;
        into[at + 13] = rest.m20;
        into[at + 14] = rest.m21;
        into[at + 15] = rest.m22;
    }

    private Matrix4f compose(float[] a, int i, float[] b, int j, float f, Matrix4f dest) {
        turn.set(a[i + 3], a[i + 4], a[i + 5], a[i + 6]);
        turnTo.set(b[j + 3], b[j + 4], b[j + 5], b[j + 6]);
        turn.slerp(turnTo, f).normalize();
        return dest.translationRotate(lerp(a, i, b, j, 0, f), lerp(a, i, b, j, 1, f), lerp(a, i, b, j, 2, f), turn)
                .mul3x3(
                        lerp(a, i, b, j, 7, f),
                        lerp(a, i, b, j, 8, f),
                        lerp(a, i, b, j, 9, f),
                        lerp(a, i, b, j, 10, f),
                        lerp(a, i, b, j, 11, f),
                        lerp(a, i, b, j, 12, f),
                        lerp(a, i, b, j, 13, f),
                        lerp(a, i, b, j, 14, f),
                        lerp(a, i, b, j, 15, f));
    }

    private static float lerp(float[] a, int i, float[] b, int j, int k, float f) {
        return a[i + k] + (b[j + k] - a[i + k]) * f;
    }
}
