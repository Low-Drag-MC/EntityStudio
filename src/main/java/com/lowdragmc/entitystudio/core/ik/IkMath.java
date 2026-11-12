package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The handful of Unreal math helpers the IK solvers lean on, ported line for line so a solver
 * ported from {@code AnimationCore} lands on the same numbers — including the arbitrary choices
 * (which perpendicular axis to pick when two vectors are opposite) that JOML makes differently.
 *
 * <p>Zero allocation throughout: every method writes into a destination the caller owns.
 */
public final class IkMath {

    /** Unreal's {@code KINDA_SMALL_NUMBER}. */
    public static final float KINDA_SMALL = 1e-4f;
    /** Unreal's {@code SMALL_NUMBER}. */
    public static final float SMALL = 1e-8f;

    /**
     * {@code FMath::FInterpTo}: move a fraction {@code dt × speed} of the way, arriving at once when
     * the speed is zero or the gap is already negligible.
     *
     * <p>Here rather than beside its first caller because two unrelated controls now smooth a scalar
     * toward a target with Unreal's curve, and a second copy of it is a second thing to get wrong.
     */
    public static float interpTo(float current, float target, float deltaSeconds, float speed) {
        if (speed <= 0f) {
            return target;
        }
        float distance = target - current;
        if (distance * distance < SMALL) {
            return target;
        }
        float step = deltaSeconds * speed;
        return current + distance * (step < 0f ? 0f : Math.min(step, 1f));
    }

    /**
     * {@code FRotator::NormalizeAxis}: an angle in degrees brought into {@code (−180, 180]}.
     *
     * <p>⚠️ Not {@code % 360}: that leaves 350° as 350° rather than as the −10° it is, and an angle
     * a control then clamps or compares against a threshold answers for the long way round.
     */
    public static float normalizeAngleDegrees(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped > 180f) {
            wrapped -= 360f;
        } else if (wrapped <= -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }

    private IkMath() {}

    /**
     * The shortest rotation taking unit vector {@code a} onto unit vector {@code b} —
     * {@code FQuat::FindBetweenNormals} ({@code UnrealMath.cpp:1402-1444}), including its choice of
     * axis when the two are opposite: {@code +Y} when {@code a} is mostly along X, {@code -X}
     * otherwise.
     */
    public static Quaternionf findBetweenNormals(Vector3fc a, Vector3fc b, Quaternionf dest) {
        float w = 1f + a.dot(b);
        if (w >= 1e-6f) {
            dest.set(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x(), w);
        } else {
            float x = Math.abs(a.x());
            float y = Math.abs(a.y());
            float z = Math.abs(a.z());
            // an orthogonal basis: cross with +Y, or with -X when a lies mostly along X
            float bx = 0f, by = 0f, bz = 0f;
            if (x > y && x > z) {
                by = 1f;
            } else {
                bx = -1f;
            }
            dest.set(a.y() * bz - a.z() * by, a.z() * bx - a.x() * bz, a.x() * by - a.y() * bx, 0f);
        }
        return dest.normalize();
    }

    /**
     * Two unit vectors perpendicular to {@code v} and to each other —
     * {@code FVector::FindBestAxisVectors} ({@code Vector.h:2278-2291}).
     */
    public static void findBestAxisVectors(Vector3fc v, Vector3f axis1, Vector3f axis2) {
        float nx = Math.abs(v.x());
        float ny = Math.abs(v.y());
        float nz = Math.abs(v.z());
        if (nz > nx && nz > ny) {
            axis1.set(1f, 0f, 0f);
        } else {
            axis1.set(0f, 0f, 1f);
        }
        float along = axis1.dot(v);
        axis1.sub(v.x() * along, v.y() * along, v.z() * along);
        safeNormalize(axis1);
        axis1.cross(v, axis2);
    }

    /**
     * Splits a rotation into the part about {@code twistAxis} and the rest —
     * {@code FQuat::ToSwingTwist} ({@code UnrealMath.cpp:793-813}): the twist is the vector part
     * projected onto the axis, normalised; the swing is what is left when it is divided out.
     */
    public static void toSwingTwist(Quaternionfc q, Vector3fc twistAxis, Quaternionf swing, Quaternionf twist) {
        float along = twistAxis.x() * q.x() + twistAxis.y() * q.y() + twistAxis.z() * q.z();
        twist.set(twistAxis.x() * along, twistAxis.y() * along, twistAxis.z() * along, q.w());
        if (twist.lengthSquared() == 0f) {
            twist.identity();
        } else {
            twist.normalize();
        }
        // swing = q × twist⁻¹, and a unit quaternion's inverse is its conjugate
        swing.set(q).mul(-twist.x(), -twist.y(), -twist.z(), twist.w());
    }

    /**
     * Pulls an effector that is near or past full extension back along a curve so the joint does
     * not snap straight — {@code AnimationCore::SoftenIKEffectorPosition} ({@code SoftIK.cpp}).
     *
     * @param softPercent the fraction of the chain's length at which softening starts; 1 is off
     * @param alpha       how much of the softening to apply, 0..1
     */
    public static void softenEffector(
            Vector3fc root,
            float chainLength,
            float softPercent,
            float alpha,
            Vector3f inOutEffector,
            Vector3f scratch) {
        if (Math.abs(1f - softPercent) < KINDA_SMALL || chainLength <= KINDA_SMALL) {
            return;
        }
        scratch.set(inOutEffector).sub(root);
        float current = scratch.length();
        if (current > 0f) {
            scratch.div(current);
        }
        float softDistance = chainLength * (1f - Math.min(1f, softPercent));
        float hardLength = chainLength - softDistance;
        float delta = current - hardLength;
        if (delta <= KINDA_SMALL || softDistance <= KINDA_SMALL) {
            return;
        }
        float into = delta / softDistance;
        float softened = hardLength + softDistance * (1f - (float) Math.exp(-into));
        float a = alpha < 0f ? 0f : Math.min(alpha, 1f);
        float length = softened;
        if (a < 1f) {
            float max = Math.min(current, chainLength);
            length = max + (softened - max) * a;
        }
        inOutEffector.set(root).fma(length, scratch);
    }

    /**
     * {@code AnimationCore::SolveAim} ({@code AnimationCoreLibrary.cpp:98-136}): the rotation that
     * turns {@code aim} — a unit direction the bone currently points along — at {@code target}
     * from {@code location}, turning no further than {@code clampDegrees} (0 is unlimited) and,
     * with {@code up} given, only within the plane perpendicular to it.
     *
     * @param up       a unit vector, read only when {@code useUp}
     * @param scratch  two vectors of the caller's
     * @return {@code dest}: the delta rotation, identity when the target is at the location
     */
    public static Quaternionf solveAim(
            Vector3fc location,
            Vector3fc target,
            Vector3fc aim,
            boolean useUp,
            Vector3fc up,
            float clampDegrees,
            Quaternionf dest,
            Vector3f scratch,
            Vector3f scratch2) {
        Vector3f toTarget = scratch.set(target).sub(location);
        if (!safeNormalize(toTarget)) {
            return dest.identity();
        }
        if (clampDegrees > 0.00001f) {
            double clampRadians = Math.toRadians(Math.min(clampDegrees, 180f));
            double diff = Math.acos(Math.max(-1.0, Math.min(1.0, aim.dot(toTarget))));
            if (diff > clampRadians) {
                // the delta to the target shrunk to the ratio, then re-aimed
                Vector3f delta = scratch2.set(toTarget).sub(aim).mul((float) (clampRadians / diff));
                toTarget.set(aim).add(delta);
                safeNormalize(toTarget);
            }
        }
        if (useUp) {
            // FVector::VectorPlaneProject: the target dropped onto the plane the up axis is normal to
            float along = toTarget.dot(up);
            toTarget.fma(-along, up);
            safeNormalize(toTarget);
        }
        return findBetweenNormals(aim, toTarget, dest);
    }

    /**
     * Normalises in place, or zeroes a vector too short to have a direction —
     * {@code GetSafeNormal}.
     *
     * @return whether there was a direction
     */
    public static boolean safeNormalize(Vector3f v) {
        float len2 = v.lengthSquared();
        if (len2 < SMALL) {
            v.set(0f, 0f, 0f);
            return false;
        }
        v.div((float) Math.sqrt(len2));
        return true;
    }

    /** Whether two vectors are within {@code tolerance} of each other on every component — {@code FVector::Equals}. */
    public static boolean nearlyEqual(Vector3fc a, Vector3fc b, float tolerance) {
        return Math.abs(a.x() - b.x()) <= tolerance
                && Math.abs(a.y() - b.y()) <= tolerance
                && Math.abs(a.z() - b.z()) <= tolerance;
    }
}
