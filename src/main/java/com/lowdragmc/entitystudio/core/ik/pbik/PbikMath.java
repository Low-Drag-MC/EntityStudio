package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The few vector and quaternion operations the solver needs, each the way Unreal's math library does it, which is
 * not always the way JOML does: rotating by a quaternion that is not of length one (the solver adds small rotations
 * into its bodies' quaternions and reads them before they are normalised again), a normalisation that falls back to
 * no rotation, the shortest rotation between two directions, its two interpolations. Nothing here allocates.
 *
 * @implNote {@code FQuat::RotateVector}, {@code Normalize}, {@code FindBetween_Helper} (UnrealMath.cpp:1402),
 *     {@code FastLerp} (Quat.h:1371), {@code Slerp_NotNormalized} (UnrealMath.cpp:1226), {@code FVector::GetSafeNormal}
 *     (Vector.h:2058), {@code ToDirectionAndLength} (Vector.h:1790), {@code GetClampedToMaxSize} (Vector.h:1904).
 */
final class PbikMath {

    private PbikMath() {}

    /** Unreal's {@code SMALL_NUMBER}, for what has no unit: directions, alphas, angles. */
    static final double SMALL_NUMBER = 1e-8;
    /** Unreal's {@code KINDA_SMALL_NUMBER}, for what has no unit. */
    static final double KINDA_SMALL_NUMBER = 1e-4;
    /**
     * {@code SMALL_NUMBER} where it is a length: Unreal's lengths are centimetres and ours are blocks, a hundred times
     * larger.
     */
    static final double SMALL_LENGTH = 1e-10;
    /** {@code KINDA_SMALL_NUMBER} where it is a length. */
    static final double KINDA_SMALL_LENGTH = 1e-6;
    /** {@code SMALL_NUMBER} where it is a squared length. */
    static final double SMALL_LENGTH_SQUARED = 1e-12;

    /** Unreal's {@code FMath::IsNearlyEqual} for a float setting and its default tolerance. */
    static boolean nearlyEqual(float a, float b) {
        return Math.abs(a - b) <= (float) SMALL_NUMBER;
    }

    /**
     * {@code q} applied to {@code v}, as Unreal applies it: right for a unit quaternion, and for any other the same
     * not-quite-rotation Unreal's solver gets. {@code dest} may be {@code v}.
     */
    static Vector3d rotate(Quaterniondc q, Vector3dc v, Vector3d dest) {
        return rotate(q.x(), q.y(), q.z(), q.w(), v.x(), v.y(), v.z(), dest);
    }

    /** {@code q}'s conjugate applied to {@code v}: Unreal's {@code q.Inverse() * v}, which is the conjugate. */
    static Vector3d rotateInverse(Quaterniondc q, Vector3dc v, Vector3d dest) {
        return rotate(-q.x(), -q.y(), -q.z(), q.w(), v.x(), v.y(), v.z(), dest);
    }

    static Vector3d rotate(double qx, double qy, double qz, double qw, double vx, double vy, double vz, Vector3d dest) {
        // T = 2 (q x v); v' = v + w T + q x T
        double tx = 2.0 * (qy * vz - qz * vy);
        double ty = 2.0 * (qz * vx - qx * vz);
        double tz = 2.0 * (qx * vy - qy * vx);
        return dest.set(
                vx + qw * tx + (qy * tz - qz * ty),
                vy + qw * ty + (qz * tx - qx * tz),
                vz + qw * tz + (qx * ty - qy * tx));
    }

    /** Unreal's {@code q.Inverse() * r}, its {@code Inverse} being the conjugate. {@code dest} may be either. */
    static Quaterniond conjugateMul(Quaterniondc q, Quaterniondc r, Quaterniond dest) {
        double ax = -q.x();
        double ay = -q.y();
        double az = -q.z();
        double aw = q.w();
        return mul(ax, ay, az, aw, r.x(), r.y(), r.z(), r.w(), dest);
    }

    /** {@code q * r.Inverse()}. {@code dest} may be either. */
    static Quaterniond mulConjugate(Quaterniondc q, Quaterniondc r, Quaterniond dest) {
        return mul(q.x(), q.y(), q.z(), q.w(), -r.x(), -r.y(), -r.z(), r.w(), dest);
    }

    static Quaterniond mul(
            double ax, double ay, double az, double aw, double bx, double by, double bz, double bw, Quaterniond dest) {
        return dest.set(
                aw * bx + ax * bw + ay * bz - az * by,
                aw * by - ax * bz + ay * bw + az * bx,
                aw * bz + ax * by - ay * bx + az * bw,
                aw * bw - ax * bx - ay * by - az * bz);
    }

    /** Normalises {@code q} in place, or makes it no rotation when it is too short to. */
    static Quaterniond normalize(Quaterniond q) {
        double squareSum = q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w;
        if (squareSum >= SMALL_NUMBER) {
            double scale = 1.0 / Math.sqrt(squareSum);
            return q.set(q.x * scale, q.y * scale, q.z * scale, q.w * scale);
        }
        return q.identity();
    }

    /** The shortest rotation from direction {@code a} to direction {@code b}, both of length one. */
    static Quaterniond findBetweenNormals(Vector3dc a, Vector3dc b, Quaterniond dest) {
        return findBetween(a, b, 1.0, dest);
    }

    /** The shortest rotation from {@code a}'s direction to {@code b}'s, of any lengths. */
    static Quaterniond findBetweenVectors(Vector3dc a, Vector3dc b, Quaterniond dest) {
        return findBetween(a, b, Math.sqrt(a.lengthSquared() * b.lengthSquared()), dest);
    }

    private static Quaterniond findBetween(Vector3dc a, Vector3dc b, double normAB, Quaterniond dest) {
        double w = normAB + a.dot(b);
        if (w >= 1e-6 * normAB) {
            dest.set(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x(), w);
        } else {
            // opposite: half a turn about any axis square to a
            double x = Math.abs(a.x());
            double y = Math.abs(a.y());
            double z = Math.abs(a.z());
            if (x > y && x > z) {
                // a x (0, 1, 0)
                dest.set(-a.z(), 0.0, a.x(), 0.0);
            } else {
                // a x (-1, 0, 0)
                dest.set(0.0, -a.z(), a.y(), 0.0);
            }
        }
        return normalize(dest);
    }

    /** Unreal's {@code FastLerp}: a straight blend the short way round, not normalised. {@code dest} may be either. */
    static Quaterniond fastLerp(Quaterniondc a, Quaterniondc b, double alpha, Quaterniond dest) {
        double dot = a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w();
        double bias = dot >= 0.0 ? 1.0 : -1.0;
        double s = bias * (1.0 - alpha);
        return dest.set(
                b.x() * alpha + a.x() * s,
                b.y() * alpha + a.y() * s,
                b.z() * alpha + a.z() * s,
                b.w() * alpha + a.w() * s);
    }

    /** Unreal's {@code Slerp}: normalised. {@code dest} may be either. */
    static Quaterniond slerp(Quaterniondc a, Quaterniondc b, double alpha, Quaterniond dest) {
        double rawCosom = a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w();
        double sign = rawCosom >= 0.0 ? 1.0 : -1.0;
        rawCosom *= sign;
        double scale0 = 1.0 - alpha;
        double scale1 = alpha * sign;
        if (rawCosom < 0.9999) {
            double omega = acos(rawCosom);
            double invSin = 1.0 / Math.sin(omega);
            scale0 = Math.sin(scale0 * omega) * invSin;
            scale1 = Math.sin(scale1 * omega) * invSin;
        }
        dest.set(
                scale0 * a.x() + scale1 * b.x(),
                scale0 * a.y() + scale1 * b.y(),
                scale0 * a.z() + scale1 * b.z(),
                scale0 * a.w() + scale1 * b.w());
        return normalize(dest);
    }

    /** Unreal's {@code FQuat(Axis, Angle)}: the axis is taken as it is, of length one or not. */
    static Quaterniond axisAngle(double ax, double ay, double az, double radians, Quaterniond dest) {
        double half = 0.5 * radians;
        double s = Math.sin(half);
        return dest.set(ax * s, ay * s, az * s, Math.cos(half));
    }

    /** Unreal's {@code Acos}, which clamps first. */
    static double acos(double value) {
        return Math.acos(value < -1.0 ? -1.0 : Math.min(value, 1.0));
    }

    /** Unreal's {@code GetSafeNormal}, in place, with the tolerance on the squared length it is given. */
    static Vector3d safeNormal(Vector3d v, double tolerance) {
        double squareSum = v.x * v.x + v.y * v.y + v.z * v.z;
        if (squareSum == 1.0) {
            return v;
        }
        if (squareSum < tolerance) {
            return v.zero();
        }
        return v.mul(1.0 / Math.sqrt(squareSum));
    }

    /**
     * Unreal's {@code ToDirectionAndLength}: writes {@code v}'s direction into {@code dir}, nothing when it is no longer
     * than {@code tolerance}.
     *
     * @return {@code v}'s length
     */
    static double toDirectionAndLength(Vector3dc v, Vector3d dir, double tolerance) {
        double length = v.length();
        if (length > tolerance) {
            double inv = 1.0 / length;
            dir.set(v.x() * inv, v.y() * inv, v.z() * inv);
        } else {
            dir.zero();
        }
        return length;
    }

    /** Unreal's {@code GetClampedToMaxSize}, in place, with our length tolerance. */
    static Vector3d clampToMaxSize(Vector3d v, double maxSize) {
        if (maxSize < KINDA_SMALL_LENGTH) {
            return v.zero();
        }
        double squared = v.lengthSquared();
        if (squared > maxSize * maxSize) {
            v.mul(maxSize / Math.sqrt(squared));
        }
        return v;
    }

    /** {@code v} less its part along the unit {@code normal}, in place: Unreal's {@code VectorPlaneProject}. */
    static Vector3d planeProject(Vector3d v, Vector3dc normal) {
        double along = v.dot(normal);
        return v.sub(normal.x() * along, normal.y() * along, normal.z() * along);
    }

    // ---- Euler angles in the project's order (EulerRotationOrder.XYZ: R = Rx Ry Rz), in degrees

    private static final double GIMBAL_LOCK = 0.9999995;

    /**
     * The angles, in degrees, that compose to the unit quaternion {@code q} as {@code Rx · Ry · Rz}: the middle one in
     * [-90, 90], the others in (-180, 180]. What {@code EulerRotationOrder.XYZ.fromQuaternion} gives, in doubles.
     */
    static Vector3d toEulerXyz(Quaterniondc q, Vector3d dest) {
        double x = q.x();
        double y = q.y();
        double z = q.z();
        double w = q.w();
        double sinB = 2.0 * (x * z + w * y);
        sinB = sinB < -1.0 ? -1.0 : Math.min(sinB, 1.0);
        double a;
        double c;
        if (Math.abs(sinB) > GIMBAL_LOCK) {
            a = Math.atan2(2.0 * (y * z + w * x), 1.0 - 2.0 * (x * x + z * z));
            c = 0.0;
        } else {
            a = Math.atan2(-2.0 * (y * z - w * x), 1.0 - 2.0 * (x * x + y * y));
            c = Math.atan2(-2.0 * (x * y - w * z), 1.0 - 2.0 * (y * y + z * z));
        }
        return dest.set(Math.toDegrees(a), Math.toDegrees(Math.asin(sinB)), Math.toDegrees(c));
    }

    /** The rotation {@code Rx · Ry · Rz} of the angles, in degrees. */
    static Quaterniond fromEulerXyz(double x, double y, double z, Quaterniond dest) {
        return dest.rotationXYZ(Math.toRadians(x), Math.toRadians(y), Math.toRadians(z));
    }
}
