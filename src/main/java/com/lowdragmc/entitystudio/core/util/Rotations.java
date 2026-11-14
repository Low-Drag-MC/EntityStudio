package com.lowdragmc.entitystudio.core.util;

import org.joml.Matrix3d;
import org.joml.Matrix4dc;
import org.joml.Matrix4fc;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * The rotation in a matrix that may scale: JOML's {@code getUnnormalizedRotation}, which divides each axis by its length,
 * except where the axes no longer span space. Animations hide a part by scaling its bone to 0 (the snow sword's special
 * hides the whole body so for half a second), and JOML's answer there is NaN, which a physics world keeps for good. An
 * axis scaled away, or flattened into the plane of the others (a child turned under a parent scaled to 0 along one axis),
 * is rebuilt from the rest; with one left the turn is the shortest one onto it, with none it is no turn. A matrix that is
 * already NaN stays NaN: that is someone else's bug, and hiding it would switch off the checks that find it.
 */
public final class Rotations {

    /** An axis shorter than this is scaled away: Unreal's {@code SMALL_NUMBER} for a scale */
    private static final double GONE = 1e-8;

    private static final double GONE_SQUARED = GONE * GONE;
    /** Axes spanning less volume than this share of their lengths' product lie in a plane */
    private static final double FLAT = 1e-6;

    private Rotations() {}

    /** Whether {@code m}'s axes span space: JOML's rotation and inverse of it are sound. */
    public static boolean whole(Matrix4fc m) {
        return whole(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22());
    }

    /** Whether {@code m}'s axes span space: JOML's rotation and inverse of it are sound. */
    public static boolean whole(Matrix4dc m) {
        return whole(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22());
    }

    public static Quaternionf of(Matrix4fc m, Quaternionf dest) {
        if (whole(m) || !finite(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22())) {
            return m.getUnnormalizedRotation(dest);
        }
        return dest.set(frame(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22(), null));
    }

    public static Quaternionf of(Matrix4dc m, Quaternionf dest) {
        if (whole(m) || !finite(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22())) {
            return m.getUnnormalizedRotation(dest);
        }
        return dest.set(frame(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22(), null));
    }

    public static Quaterniond of(Matrix4dc m, Quaterniond dest) {
        if (whole(m) || !finite(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22())) {
            return m.getUnnormalizedRotation(dest);
        }
        return dest.set(frame(m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(), m.m20(), m.m21(), m.m22(), null));
    }

    static boolean whole(
            double m00,
            double m01,
            double m02,
            double m10,
            double m11,
            double m12,
            double m20,
            double m21,
            double m22) {
        double xx = m00 * m00 + m01 * m01 + m02 * m02;
        double yy = m10 * m10 + m11 * m11 + m12 * m12;
        double zz = m20 * m20 + m21 * m21 + m22 * m22;
        if (!(xx > GONE_SQUARED && yy > GONE_SQUARED && zz > GONE_SQUARED)) {
            return false;
        }
        double volume = m00 * (m11 * m22 - m12 * m21) - m01 * (m10 * m22 - m12 * m20) + m02 * (m10 * m21 - m11 * m20);
        return volume * volume > FLAT * FLAT * xx * yy * zz;
    }

    static boolean finite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The turn of axes that do not span space, and into {@code kept} (when given) the length each keeps, 0 for one scaled
     * away or lying in the plane of the others. The longest axis leads; of the rest, the one standing furthest off it
     * gives the second direction; the third is theirs, right-handed.
     */
    static Quaterniond frame(
            double m00,
            double m01,
            double m02,
            double m10,
            double m11,
            double m12,
            double m20,
            double m21,
            double m22,
            double[] kept) {
        Vector3d[] axes = {new Vector3d(m00, m01, m02), new Vector3d(m10, m11, m12), new Vector3d(m20, m21, m22)};
        double[] length = {axes[0].length(), axes[1].length(), axes[2].length()};
        if (kept != null) {
            kept[0] = kept[1] = kept[2] = 0;
        }
        int lead = length[0] >= length[1] && length[0] >= length[2] ? 0 : length[1] >= length[2] ? 1 : 2;
        if (!(length[lead] > GONE)) {
            return new Quaterniond();
        }
        Vector3d[] unit = new Vector3d[3];
        unit[lead] = new Vector3d(axes[lead]).div(length[lead]);
        int second = -1;
        double off = FLAT;
        for (int i = 0; i < 3; i++) {
            if (i != lead && length[i] > GONE) {
                double sine =
                        new Vector3d(axes[i]).div(length[i]).cross(unit[lead]).length();
                if (sine > off) {
                    off = sine;
                    second = i;
                }
            }
        }
        if (kept != null) {
            kept[lead] = length[lead];
        }
        if (second < 0) {
            Vector3d from = new Vector3d(lead == 0 ? 1 : 0, lead == 1 ? 1 : 0, lead == 2 ? 1 : 0);
            return new Quaterniond().rotationTo(from, unit[lead]);
        }
        unit[second] = new Vector3d(axes[second])
                .fma(-axes[second].dot(unit[lead]), unit[lead])
                .normalize();
        int third = 3 - lead - second;
        // x × y = z, y × z = x, z × x = y
        unit[third] = second == (lead + 1) % 3
                ? unit[lead].cross(unit[second], new Vector3d())
                : unit[second].cross(unit[lead], new Vector3d());
        if (kept != null) {
            kept[second] = length[second];
            if (length[third] > GONE && Math.abs(axes[third].dot(unit[third])) > FLAT * length[third]) {
                kept[third] = length[third];
            }
        }
        return new Matrix3d(unit[0], unit[1], unit[2]).getUnnormalizedRotation(new Quaterniond());
    }
}
