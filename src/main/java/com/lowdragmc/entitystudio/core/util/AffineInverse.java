package com.lowdragmc.entitystudio.core.util;

import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaterniond;
import org.joml.Quaternionf;

/**
 * The inverse of a bone's or an object's matrix, finite when its axes no longer span space: JOML's {@code invertAffine}
 * divides by the determinant, 0 there, and everything under such a bone became NaN. As Unreal's
 * {@code GetRelativeTransform} with its safe scale reciprocal: an axis scaled away (or flattened into the plane of the
 * others) inverts to 0, the turn is the one {@link Rotations} reads. A matrix whose axes span space is JOML's answer
 * exactly; one already NaN stays NaN.
 */
public final class AffineInverse {

    private AffineInverse() {}

    /** {@code m} inverted in place. */
    public static Matrix4f invert(Matrix4f m) {
        return of(m, m);
    }

    /** {@code m} inverted in place. */
    public static Matrix4d invert(Matrix4d m) {
        return of(m, m);
    }

    /** {@code m}'s inverse into {@code dest}, which may be {@code m}. */
    public static Matrix4f of(Matrix4fc m, Matrix4f dest) {
        if (Rotations.whole(m)
                || !Rotations.finite(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22())) {
            return m.invertAffine(dest);
        }
        double[] kept = new double[3];
        Quaterniond turn = Rotations.frame(
                        m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22(), kept)
                .conjugate();
        float tx = m.m30(), ty = m.m31(), tz = m.m32();
        return dest.scaling((float) reciprocal(kept[0]), (float) reciprocal(kept[1]), (float) reciprocal(kept[2]))
                .rotate(new Quaternionf(turn))
                .translate(-tx, -ty, -tz);
    }

    /** {@code m}'s inverse into {@code dest}, which may be {@code m}. */
    public static Matrix4d of(Matrix4dc m, Matrix4d dest) {
        if (Rotations.whole(m)
                || !Rotations.finite(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22())) {
            return m.invertAffine(dest);
        }
        double[] kept = new double[3];
        Quaterniond turn = Rotations.frame(
                        m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22(), kept)
                .conjugate();
        double tx = m.m30(), ty = m.m31(), tz = m.m32();
        return dest.scaling(reciprocal(kept[0]), reciprocal(kept[1]), reciprocal(kept[2]))
                .rotate(turn)
                .translate(-tx, -ty, -tz);
    }

    private static double reciprocal(double length) {
        return length > 0 ? 1 / length : 0;
    }
}
