package com.lowdragmc.entitystudio.core.util;

import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/**
 * A matrix kept as the links that made it — where the body is, then each object and each joint down to a bone — so
 * two of them can be blended link by link. A hand halfway between two frames of a swing is then where the shoulder and
 * the elbow halfway between them put it, on the arc; blending the hand's own two matrices cuts the chord across it.
 *
 * <p>Built root first with {@link #push}, each matrix measured from the chain's {@link #origin}, a point in doubles
 * near the body: far from the level's zero a float cannot say where a thing is to the block, and every link is the
 * difference of two neighbouring matrices, so measured from zero each would lose what the float lost twice. A link is
 * the step from the one before, kept as a translation, a turn and the scale or shear left over. Blending lerps the
 * first, slerps the second and lerps the third, then composes the links again. {@link #matrix} is the last matrix
 * pushed, exactly.
 *
 * <p>Allocates nothing once its storage has grown to the longest chain it has held. Not thread safe.
 */
public final class TransformChain {

    /** More links than any rig has from the level to a bone; past it the chain starts again from what it has. */
    public static final int MAX_LINKS = 64;

    /**
     * Half the turn of one link between two chains past which which way it went cannot be told, as a quaternion dot
     * product: 120 degrees. A slerp takes the short way round, so a prop spinning further than half a turn between two
     * frames would be blended backwards; past 120 the short way is a guess too near that to stand. Past 240 the turn
     * looks like a small one the other way, and two frames cannot tell it from one.
     */
    private static final float MIN_TURN_DOT = (float) Math.cos(Math.toRadians(120) / 2);

    // translation xyz, turn xyzw, then the 3x3 left over once the turn is taken out, by column
    private static final int STRIDE = 16;

    private static final long RESTARTED = 0x9E3779B97F4A7C15L;

    private float[] links = new float[8 * STRIDE];
    private int size;
    private long key;
    private double originX;
    private double originY;
    private double originZ;
    private final Matrix4f whole = new Matrix4f();

    private final Matrix4f scratch = new Matrix4f();
    private final Matrix4f inverse = new Matrix4f();
    private final Matrix4f step = new Matrix4f();
    private final Matrix4f flipped = new Matrix4f();
    private final Matrix3f rest = new Matrix3f();
    private final Matrix3f unturn = new Matrix3f();
    private final Quaternionf turn = new Quaternionf();
    private final Quaternionf turnTo = new Quaternionf();
    private final float[] from = new float[STRIDE];
    private final float[] to = new float[STRIDE];

    /** Empties the chain, measured from the level's zero. */
    public void clear() {
        clear(0.0, 0.0, 0.0);
    }

    /** Empties the chain; what is pushed next is measured from {@code origin}. */
    public void clear(double originX, double originY, double originZ) {
        size = 0;
        key = 0L;
        whole.identity();
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
    }

    public double originX() {
        return originX;
    }

    public double originY() {
        return originY;
    }

    public double originZ() {
        return originZ;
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

    /** A matrix whoever builds the chain may work in between pushes; the chain itself never touches it. */
    public Matrix4f scratch() {
        return scratch;
    }

    /**
     * The next matrix down, measured from the origin; {@code identity} says what it is (an object, a joint of a
     * skeleton). After a matrix whose axes do not span space (a bone scaled to nothing) the step to the next cannot be
     * worked out, and the chain starts again from {@code matrix}; so it does past {@link #MAX_LINKS}.
     */
    public TransformChain push(Matrix4fc matrix, long identity) {
        if (size == 0) {
            store(matrix, 0);
        } else if (size >= MAX_LINKS || !Rotations.whole(whole)) {
            // one link for everything down to here: not the chain that is built through the same links in full
            size = 0;
            key = RESTARTED;
            store(matrix, 0);
        } else {
            AffineInverse.of(whole, inverse).mul(matrix, step);
            store(step, size);
        }
        size++;
        key = key * 0x100000001B3L + identity;
        whole.set(matrix);
        return this;
    }

    /** The last matrix pushed, measured from the origin, exactly; identity for an empty chain. */
    public Matrix4f matrix(Matrix4f dest) {
        return dest.set(whole);
    }

    /**
     * {@code f} of the way from this chain to {@code to}, link by link, measured from this chain's origin; this one at
     * 0 and {@code to} at 1, exactly. Two chains that were not built through the same links blend their last matrices
     * instead, as one link each. Null where which way it went cannot be told: a link turned further than 120 degrees
     * between the two, or turned inside out (a scale going through zero).
     */
    @Nullable
    public Matrix4f blend(TransformChain to, float f, Matrix4f dest) {
        // where to's origin is, from this one's: the two are a frame apart, so this is small and keeps its precision
        float dx = (float) (to.originX - originX);
        float dy = (float) (to.originY - originY);
        float dz = (float) (to.originZ - originZ);
        if (f == 0f) {
            return dest.set(whole);
        }
        if (f == 1f) {
            dest.set(to.whole);
            return dest.m30(dest.m30() + dx).m31(dest.m31() + dy).m32(dest.m32() + dz);
        }
        if (size != to.size || key != to.key || size == 0) {
            decompose(whole, this.from, 0);
            decompose(to.whole, this.to, 0);
            return compose(this.from, 0, this.to, 0, dx, dy, dz, f, dest);
        }
        dest.identity();
        for (int i = 0; i < size; i++) {
            // only the first link is measured from the origin; the rest are steps from the one before
            Matrix4f link = i == 0
                    ? compose(links, 0, to.links, 0, dx, dy, dz, f, step)
                    : compose(links, i * STRIDE, to.links, i * STRIDE, 0f, 0f, 0f, f, step);
            if (link == null) {
                return null;
            }
            dest.mul(link);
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
        // A mirrored 3x3 is no turn: the turn is taken from it with one axis turned back, and the mirror is left in the
        // rest, which the turn times the rest gives back. Taken straight, the turn jumps about as the matrix turns.
        if (m.determinant3x3() < 0f) {
            Rotations.of(flipped.set(m).scale(-1f, 1f, 1f), turn).normalize();
        } else {
            Rotations.of(m, turn).normalize();
        }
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

    @Nullable
    private Matrix4f compose(float[] a, int i, float[] b, int j, float dx, float dy, float dz, float f, Matrix4f dest) {
        turn.set(a[i + 3], a[i + 4], a[i + 5], a[i + 6]);
        turnTo.set(b[j + 3], b[j + 4], b[j + 5], b[j + 6]);
        if (Math.abs(turn.dot(turnTo)) < MIN_TURN_DOT || mirrored(a, i) != mirrored(b, j)) {
            return null;
        }
        turn.slerp(turnTo, f).normalize();
        return dest.translationRotate(
                        lerp(a[i], b[j] + dx, f),
                        lerp(a[i + 1], b[j + 1] + dy, f),
                        lerp(a[i + 2], b[j + 2] + dz, f),
                        turn)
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

    /** Whether the rest stored at {@code i} turns space inside out. */
    private static boolean mirrored(float[] a, int i) {
        float m00 = a[i + 7], m01 = a[i + 8], m02 = a[i + 9];
        float m10 = a[i + 10], m11 = a[i + 11], m12 = a[i + 12];
        float m20 = a[i + 13], m21 = a[i + 14], m22 = a[i + 15];
        return m00 * (m11 * m22 - m12 * m21) - m01 * (m10 * m22 - m12 * m20) + m02 * (m10 * m21 - m11 * m20) < 0f;
    }

    private static float lerp(float a, float b, float f) {
        return a + (b - a) * f;
    }

    private static float lerp(float[] a, int i, float[] b, int j, int k, float f) {
        return a[i + k] + (b[j + k] - a[i + k]) * f;
    }
}
