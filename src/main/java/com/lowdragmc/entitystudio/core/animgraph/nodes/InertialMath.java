package com.lowdragmc.entitystudio.core.animgraph.nodes;

/**
 * The arithmetic of the two transition nodes, ported from Unreal and kept on plain floats so a frame allocates
 * nothing. Quaternions are {@code (x, y, z, w)} in a {@code float[4]} scratch the caller owns.
 */
final class InertialMath {

    private InertialMath() {}

    /** Unreal's {@code UE_SMALL_NUMBER}. */
    static final float SMALL_NUMBER = 1e-8f;
    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}. */
    static final float KINDA_SMALL_NUMBER = 1e-4f;

    private static final float TIME_EPSILON = 1.0e-7f;
    private static final float LN2 = 0.69314718056f;

    /**
     * Unreal's {@code CalcInertialFloat} ({@code AnimNode_Inertialization.cpp:109–224}), term for term: a quintic from
     * {@code x0} with velocity {@code v0} that reaches 0 at {@code t1} with zero velocity and acceleration there, its
     * start acceleration as small as it can be without overshooting below zero, and {@code t1} shortened if a large
     * velocity would overshoot anyway.
     */
    static float calcInertialFloat(float x0, float v0, float t, float t1) {
        if (t < 0f) {
            t = 0f;
        }
        if (t >= t1 - TIME_EPSILON) {
            return 0f;
        }
        float sign = 1f;
        if (x0 < 0f) {
            x0 = -x0;
            v0 = -v0;
            sign = -1f;
        }
        if (v0 > 0f) {
            v0 = 0f;
        }
        if (!(x0 >= 0f && v0 <= 0f && t >= 0f && t1 >= 0f)) {
            // NaN in, as Unreal's ensure: nothing out
            return 0f;
        }
        if (v0 < -KINDA_SMALL_NUMBER) {
            t1 = Math.min(t1, -5f * x0 / v0);
        }
        if (t >= t1 - TIME_EPSILON) {
            return 0f;
        }
        float t12 = t1 * t1;
        float t13 = t1 * t12;
        float t14 = t1 * t13;
        float t15 = t1 * t14;
        float a0 = Math.max(0f, (-8f * t1 * v0 - 20f * x0) / t12);
        float a = -0.5f * (a0 * t12 + 6f * t1 * v0 + 12f * x0) / t15;
        float b = 0.5f * (3f * a0 * t12 + 16f * t1 * v0 + 30f * x0) / t14;
        float c = -0.5f * (3f * a0 * t12 + 12f * t1 * v0 + 20f * x0) / t13;
        float d = 0.5f * a0;
        float x = ((((a * t + b) * t + c) * t + d) * t + v0) * t + x0;
        return x * sign;
    }

    /** Unreal's {@code FMath::InvExpApprox}: a cheap {@code e^-x} for x ≥ 0. */
    static float invExpApprox(float x) {
        return 1f / (1f + 1.00746054f * x + 0.45053901f * x * x + 0.25724632f * x * x * x);
    }

    /** Unreal's {@code FMath::UnwindRadians}: into (−π, π]. */
    static float unwindRadians(float a) {
        while (a > Math.PI) {
            a -= (float) (2 * Math.PI);
        }
        while (a < -Math.PI) {
            a += (float) (2 * Math.PI);
        }
        return a;
    }

    /** {@code Ln2 / max(halfLife, ε)}: Unreal's {@code VectorDivMax(Ln2, HalfLife)} per component. */
    static float decayRate(float halfLife) {
        return LN2 / Math.max(halfLife, SMALL_NUMBER);
    }

    /** How far a decaying velocity carries in {@code time}: {@code v / C × (1 − e^-Ct)}, per component. */
    static float decayedTravel(float velocity, float halfLife, float time) {
        float c = decayRate(halfLife);
        return velocity / Math.max(c, SMALL_NUMBER) * (1f - invExpApprox(c * time));
    }

    /**
     * Unreal's {@code ComputeDecayHalfLifeFromDiffAndVelocity} ({@code AnimNode_DeadBlending.cpp:226–242}): long when
     * the motion was already heading slowly where it is going, the minimum when it was heading away.
     */
    static float decayHalfLife(float diff, float velocity, float halfLife, float min, float max) {
        float clipped = velocity >= 0f && velocity < KINDA_SMALL_NUMBER
                ? KINDA_SMALL_NUMBER
                : velocity < 0f && velocity > -KINDA_SMALL_NUMBER ? -KINDA_SMALL_NUMBER : velocity;
        float x = halfLife * (diff / clipped);
        // FMath::Clamp's order, which does not throw when an author sets the minimum above the maximum
        return x < min ? min : x < max ? x : max;
    }

    // ---- quaternions on float[4] = (x, y, z, w)

    /** {@code out = a * b}; {@code out} may be {@code a} or {@code b}. */
    static void mul(float[] a, float[] b, float[] out) {
        float ax = a[0], ay = a[1], az = a[2], aw = a[3];
        float bx = b[0], by = b[1], bz = b[2], bw = b[3];
        out[0] = aw * bx + ax * bw + ay * bz - az * by;
        out[1] = aw * by - ax * bz + ay * bw + az * bx;
        out[2] = aw * bz + ax * by - ay * bx + az * bw;
        out[3] = aw * bw - ax * bx - ay * by - az * bz;
    }

    /** The inverse of a unit quaternion, in place. */
    static void conjugate(float[] q) {
        q[0] = -q[0];
        q[1] = -q[1];
        q[2] = -q[2];
    }

    /** Unreal's {@code GetShortestArcWith} / {@code EnforceShortestArcWith}: negated when the dot product is below 0. */
    static void shortestArcWith(float[] q, float[] other) {
        float dot = q[0] * other[0] + q[1] * other[1] + q[2] * other[2] + q[3] * other[3];
        if (dot < 0f) {
            q[0] = -q[0];
            q[1] = -q[1];
            q[2] = -q[2];
            q[3] = -q[3];
        }
    }

    /** With the identity: a non-negative w. */
    static void shortestArcWithIdentity(float[] q) {
        if (q[3] < 0f) {
            q[0] = -q[0];
            q[1] = -q[1];
            q[2] = -q[2];
            q[3] = -q[3];
        }
    }

    /** Unreal's {@code ToRotationVector} (twice {@code Log()}'s vector part) into {@code out[0..2]}. */
    static void toRotationVector(float[] q, float[] out) {
        float x = q[0], y = q[1], z = q[2], w = q[3];
        float scale = 1f;
        if (Math.abs(w) < 1f) {
            float angle = (float) Math.acos(w);
            float sin = (float) Math.sin(angle);
            if (Math.abs(sin) >= SMALL_NUMBER) {
                scale = angle / sin;
            }
        }
        out[0] = 2f * scale * x;
        out[1] = 2f * scale * y;
        out[2] = 2f * scale * z;
    }

    /** Unreal's {@code MakeFromRotationVector}: {@code Exp(v / 2)}, into {@code out}. */
    static void fromRotationVector(float vx, float vy, float vz, float[] out) {
        float hx = vx * 0.5f, hy = vy * 0.5f, hz = vz * 0.5f;
        float angle = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        float sin = (float) Math.sin(angle);
        float scale = Math.abs(sin) >= SMALL_NUMBER ? sin / angle : 1f;
        out[0] = scale * hx;
        out[1] = scale * hy;
        out[2] = scale * hz;
        out[3] = (float) Math.cos(angle);
    }

    /** Unreal's {@code FQuat(Axis, Angle)}. */
    static void fromAxisAngle(float ax, float ay, float az, float angle, float[] out) {
        float half = 0.5f * angle;
        float s = (float) Math.sin(half);
        out[0] = ax * s;
        out[1] = ay * s;
        out[2] = az * s;
        out[3] = (float) Math.cos(half);
    }
}
