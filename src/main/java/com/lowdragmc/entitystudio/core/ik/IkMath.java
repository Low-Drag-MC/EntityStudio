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

    private IkMath() {
    }

    /**
     * The shortest rotation taking unit vector {@code a} onto unit vector {@code b} —
     * {@code FQuat::FindBetweenNormals} ({@code UnrealMath.cpp:1402-1444}), including its choice of
     * axis when the two are opposite: {@code +Y} when {@code a} is mostly along X, {@code -X}
     * otherwise.
     */
    public static Quaternionf findBetweenNormals(Vector3fc a, Vector3fc b, Quaternionf dest) {
        float w = 1f + a.dot(b);
        if (w >= 1e-6f) {
            dest.set(a.y() * b.z() - a.z() * b.y(),
                    a.z() * b.x() - a.x() * b.z(),
                    a.x() * b.y() - a.y() * b.x(), w);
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
            dest.set(a.y() * bz - a.z() * by,
                    a.z() * bx - a.x() * bz,
                    a.x() * by - a.y() * bx, 0f);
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
    public static void softenEffector(Vector3fc root, float chainLength, float softPercent, float alpha,
                                      Vector3f inOutEffector, Vector3f scratch) {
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
        return Math.abs(a.x() - b.x()) <= tolerance && Math.abs(a.y() - b.y()) <= tolerance
                && Math.abs(a.z() - b.z()) <= tolerance;
    }
}
