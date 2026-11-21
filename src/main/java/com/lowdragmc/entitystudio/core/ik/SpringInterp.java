package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Unreal's spring interpolators — {@code UKismetMathLibrary::FloatSpringInterp}, {@code VectorSpringInterp} and
 * {@code QuaternionSpringInterp} over {@code FMath::SpringDamper}: a damped spring that is solved analytically per step
 * rather than integrated, so a big frame does not blow it up, with the exponential approximated the way Unreal
 * approximates it ({@code InvExpApprox}).
 *
 * <p>Foot Placement runs eight of these per leg (plant offset, plant plane height and normal,
 * separation) and two for the pelvis; the state objects hold the velocity and the previous target
 * between frames and a few scratch lanes, so a frame allocates nothing.
 *
 * <p>The quaternion form is Unreal's: the four components are sprung as a 4-vector and renormalised,
 * the angular velocity kept in the body frame — an approximation that is exact for small deltas and
 * is what every Foot Placement rotation spring in Unreal runs on.
 */
public final class SpringInterp {

    private static final float SMALL = 1e-8f;
    private static final float TWO_PI = (float) (2.0 * Math.PI);

    private SpringInterp() {}

    /** {@code FFloatSpringState}. */
    public static final class FloatState {
        float prevTarget;
        boolean prevTargetValid;
        float velocity;
        private final Lanes lanes = new Lanes();

        public void reset() {
            prevTarget = 0f;
            prevTargetValid = false;
            velocity = 0f;
        }

        public float velocity() {
            return velocity;
        }

        /** Pushes the spring: a change of speed from outside it. */
        public void addVelocity(float delta) {
            velocity += delta;
        }

        /** Whether the spring has taken a step yet. */
        public boolean isStarted() {
            return prevTargetValid;
        }
    }

    /** {@code FVectorSpringState}. */
    public static final class VectorState {
        final Vector3f prevTarget = new Vector3f();
        boolean prevTargetValid;
        final Vector3f velocity = new Vector3f();
        private final Lanes lanes = new Lanes();

        public void reset() {
            prevTarget.set(0f, 0f, 0f);
            prevTargetValid = false;
            velocity.set(0f, 0f, 0f);
        }

        public Vector3f velocity(Vector3f dest) {
            return dest.set(velocity);
        }

        /** Pushes the spring: a change of speed from outside it. */
        public void addVelocity(float x, float y, float z) {
            velocity.add(x, y, z);
        }

        /** Whether the spring has taken a step yet. */
        public boolean isStarted() {
            return prevTargetValid;
        }
    }

    /** {@code FQuaternionSpringState}. */
    public static final class QuatState {
        final Quaternionf prevTarget = new Quaternionf();
        boolean prevTargetValid;
        final Vector3f angularVelocity = new Vector3f();
        private final Lanes lanes = new Lanes();

        public void reset() {
            prevTarget.identity();
            prevTargetValid = false;
            angularVelocity.set(0f, 0f, 0f);
        }

        /** How fast it is turning, about its own axes, in radians a second. */
        public Vector3f angularVelocity(Vector3f dest) {
            return dest.set(angularVelocity);
        }

        /** Pushes the spring: a change of its turning speed from outside it. */
        public void addAngularVelocity(float x, float y, float z) {
            angularVelocity.add(x, y, z);
        }

        /** Whether the spring has taken a step yet. */
        public boolean isStarted() {
            return prevTargetValid;
        }
    }

    /** Scratch for one interpolation: up to four lanes of value, target, velocity and target velocity. */
    private static final class Lanes {
        final float[] value = new float[4];
        final float[] target = new float[4];
        final float[] velocity = new float[4];
        final float[] targetVelocity = new float[4];
        final float[] prevTarget = new float[4];
    }

    // ---- the three entry points

    /**
     * {@code FloatSpringInterp} without the clamp: {@code current} sprung towards {@code target}.
     *
     * @param stiffness            the spring's stiffness; with {@code mass} 1 the undamped angular frequency is its square root
     * @param criticalDamping      1 is critically damped, below overshoots, above crawls
     * @param targetVelocityAmount how much of the target's own motion the spring anticipates (0 in every Foot Placement use)
     * @return the new value; the velocity is kept in {@code state}
     */
    public static float interp(
            float current,
            float target,
            FloatState state,
            float stiffness,
            float criticalDamping,
            float dt,
            float mass,
            float targetVelocityAmount) {
        Lanes l = state.lanes;
        l.value[0] = current;
        l.target[0] = target;
        l.velocity[0] = state.velocity;
        l.prevTarget[0] = state.prevTarget;
        state.prevTargetValid = genericSpringInterp(
                l, 1, state.prevTargetValid, stiffness, criticalDamping, dt, targetVelocityAmount, mass);
        state.velocity = l.velocity[0];
        state.prevTarget = l.prevTarget[0];
        return l.value[0];
    }

    /** {@code VectorSpringInterp} without the clamp; {@code current} is updated in place and handed back. */
    public static Vector3f interp(
            Vector3f current,
            Vector3fc target,
            VectorState state,
            float stiffness,
            float criticalDamping,
            float dt,
            float mass,
            float targetVelocityAmount) {
        Lanes l = state.lanes;
        l.value[0] = current.x;
        l.value[1] = current.y;
        l.value[2] = current.z;
        l.target[0] = target.x();
        l.target[1] = target.y();
        l.target[2] = target.z();
        l.velocity[0] = state.velocity.x;
        l.velocity[1] = state.velocity.y;
        l.velocity[2] = state.velocity.z;
        l.prevTarget[0] = state.prevTarget.x;
        l.prevTarget[1] = state.prevTarget.y;
        l.prevTarget[2] = state.prevTarget.z;
        state.prevTargetValid = genericSpringInterp(
                l, 3, state.prevTargetValid, stiffness, criticalDamping, dt, targetVelocityAmount, mass);
        state.velocity.set(l.velocity[0], l.velocity[1], l.velocity[2]);
        state.prevTarget.set(l.prevTarget[0], l.prevTarget[1], l.prevTarget[2]);
        return current.set(l.value[0], l.value[1], l.value[2]);
    }

    /**
     * {@code QuaternionSpringInterp}: {@code current} sprung towards {@code target}, updated in place
     * and handed back normalised. The target is flipped to the same hemisphere first, so the spring
     * takes the short way round.
     */
    public static Quaternionf interp(
            Quaternionf current,
            Quaternionfc target,
            QuatState state,
            float stiffness,
            float criticalDamping,
            float dt,
            float mass,
            float targetVelocityAmount) {
        Lanes l = state.lanes;
        float tx = target.x();
        float ty = target.y();
        float tz = target.z();
        float tw = target.w();
        if (tx * current.x + ty * current.y + tz * current.z + tw * current.w < 0f) {
            tx = -tx;
            ty = -ty;
            tz = -tz;
            tw = -tw;
        }
        // Velocity = 0.5 * Current * VelocityQuat, VelocityQuat = (AngularVelocity, 0)
        hamilton(
                current.x,
                current.y,
                current.z,
                current.w,
                state.angularVelocity.x,
                state.angularVelocity.y,
                state.angularVelocity.z,
                0f,
                l.velocity);
        for (int i = 0; i < 4; i++) {
            l.velocity[i] *= 0.5f;
        }
        l.value[0] = current.x;
        l.value[1] = current.y;
        l.value[2] = current.z;
        l.value[3] = current.w;
        l.target[0] = tx;
        l.target[1] = ty;
        l.target[2] = tz;
        l.target[3] = tw;
        l.prevTarget[0] = state.prevTarget.x;
        l.prevTarget[1] = state.prevTarget.y;
        l.prevTarget[2] = state.prevTarget.z;
        l.prevTarget[3] = state.prevTarget.w;
        state.prevTargetValid = genericSpringInterp(
                l, 4, state.prevTargetValid, stiffness, criticalDamping, dt, targetVelocityAmount, mass);
        state.prevTarget.set(l.prevTarget[0], l.prevTarget[1], l.prevTarget[2], l.prevTarget[3]);
        current.set(l.value[0], l.value[1], l.value[2], l.value[3]).normalize();
        // VelocityQuat = Current.Inverse() * 2 * Velocity — the inverse of a unit quaternion is its conjugate
        hamilton(
                -current.x,
                -current.y,
                -current.z,
                current.w,
                l.velocity[0] * 2f,
                l.velocity[1] * 2f,
                l.velocity[2] * 2f,
                l.velocity[3] * 2f,
                l.target);
        state.angularVelocity.set(l.target[0], l.target[1], l.target[2]);
        return current;
    }

    // ---- the kernels

    /**
     * {@code GenericSpringInterp}: the target's velocity out of its previous value, the stiffness turned
     * into a frequency, then {@link #springDamper}. Nothing happens for a zero step or a zero mass.
     *
     * @return whether the previous target is now valid
     */
    private static boolean genericSpringInterp(
            Lanes l,
            int lanes,
            boolean prevTargetValid,
            float stiffness,
            float criticalDamping,
            float dt,
            float targetVelocityAmount,
            float mass) {
        if (dt <= SMALL || Math.abs(mass) <= SMALL) {
            return prevTargetValid;
        }
        for (int i = 0; i < lanes; i++) {
            l.targetVelocity[i] = prevTargetValid ? (l.target[i] - l.prevTarget[i]) * (targetVelocityAmount / dt) : 0f;
        }
        float omega = (float) Math.sqrt(stiffness / mass);
        float frequency = omega / TWO_PI;
        springDamper(l.value, l.velocity, l.target, l.targetVelocity, lanes, dt, frequency, criticalDamping);
        for (int i = 0; i < lanes; i++) {
            l.prevTarget[i] = l.target[i];
        }
        return true;
    }

    /**
     * {@code FMath::SpringDamper}, lane by lane: the closed-form step of a damped spring, over-, under-
     * and critically damped each by its own formula, with {@link #invExpApprox} standing in for
     * {@code exp(-x)} as it does in Unreal.
     */
    static void springDamper(
            float[] value,
            float[] rate,
            float[] target,
            float[] targetRate,
            int lanes,
            float dt,
            float undampedFrequency,
            float dampingRatio) {
        if (dt <= 0f) {
            return;
        }
        float w = undampedFrequency * TWO_PI;
        if (w < SMALL) {
            // no strength, which means no damping either
            for (int i = 0; i < lanes; i++) {
                value[i] += rate[i] * dt;
            }
            return;
        }
        if (dampingRatio < SMALL) {
            // no damping at all
            float s = (float) Math.sin(w * dt);
            float c = (float) Math.cos(w * dt);
            for (int i = 0; i < lanes; i++) {
                float err = value[i] - target[i];
                float b = rate[i] / w;
                value[i] = target[i] + err * c + b * s;
                rate[i] = rate[i] * c - err * (w * s);
            }
            return;
        }
        // the target's velocity turns into an offset to the position
        float smoothingTime = 2f / w;
        if (dampingRatio > 1f) {
            float wd = w * (float) Math.sqrt(dampingRatio * dampingRatio - 1f);
            float a1 = wd - dampingRatio * w;
            float a2 = -(wd + dampingRatio * w);
            float e1 = invExpApprox(-a1 * dt);
            float e2 = invExpApprox(-a2 * dt);
            for (int i = 0; i < lanes; i++) {
                float adjustedTarget = target[i] + targetRate[i] * (dampingRatio * smoothingTime);
                float err = value[i] - adjustedTarget;
                float c2 = -(rate[i] + (w * dampingRatio - wd) * err) / (2f * wd);
                float c1 = err - c2;
                value[i] = adjustedTarget + e1 * c1 + e2 * c2;
                rate[i] = e1 * c1 * a1 + e2 * c2 * a2;
            }
        } else if (dampingRatio < 1f) {
            float wd = w * (float) Math.sqrt(1f - dampingRatio * dampingRatio);
            float s = (float) Math.sin(wd * dt);
            float c = (float) Math.cos(wd * dt);
            float e = invExpApprox(dampingRatio * w * dt);
            for (int i = 0; i < lanes; i++) {
                float adjustedTarget = target[i] + targetRate[i] * (dampingRatio * smoothingTime);
                float err = value[i] - adjustedTarget;
                float a = err;
                float b = (rate[i] + err * (dampingRatio * w)) / wd;
                float v = e * (a * c + b * s);
                float r = -v * dampingRatio * w;
                r += e * (b * (wd * c) - a * (wd * s));
                value[i] = v + adjustedTarget;
                rate[i] = r;
            }
        } else {
            float e = invExpApprox(w * dt);
            for (int i = 0; i < lanes; i++) {
                float adjustedTarget = target[i] + targetRate[i] * (dampingRatio * smoothingTime);
                float err = value[i] - adjustedTarget;
                float c1 = err;
                float c2 = rate[i] + err * w;
                value[i] = adjustedTarget + (c1 + c2 * dt) * e;
                rate[i] = (c2 - c1 * w - c2 * (w * dt)) * e;
            }
        }
    }

    /** {@code FMath::InvExpApprox}: {@code 1 / exp(x)} by a fitted cubic, good for the steps a spring sees. */
    static float invExpApprox(float x) {
        final float a = 1.00746054f;
        final float b = 0.45053901f;
        final float c = 0.25724632f;
        return 1f / (1f + a * x + b * x * x + c * x * x * x);
    }

    /** {@code out = a × b}, the Hamilton product, components x, y, z, w. */
    private static void hamilton(
            float ax, float ay, float az, float aw, float bx, float by, float bz, float bw, float[] out) {
        out[0] = aw * bx + ax * bw + ay * bz - az * by;
        out[1] = aw * by - ax * bz + ay * bw + az * bx;
        out[2] = aw * bz + ax * by - ay * bx + az * bw;
        out[3] = aw * bw - ax * bx - ay * by - az * bz;
    }
}
