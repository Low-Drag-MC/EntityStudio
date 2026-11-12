package com.lowdragmc.entitystudio.core.ik;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Unreal's {@code FVectorRK4SpringInterpolator}</b> ({@code Engine/SpringInterpolator.h}): a
 * damped spring integrated with Runge-Kutta 4 at a <b>fixed 60 Hz</b>, whatever the frame rate.
 *
 * <p>⚠️ Not the same spring as {@link SpringInterp}, and not interchangeable with it. That one is
 * Kismet's, solved analytically per step from the previous <i>target</i>; this one carries a
 * position and a velocity of its own and integrates towards a target, so it keeps going after the
 * target stops moving and overshoots the way a real spring does. Unreal uses each in its own places
 * — Foot Placement's plant planes are Kismet springs, Stride Warping's pelvis pull-down is this —
 * and the difference is visible, so the port keeps both.
 *
 * <p>The constants are Unreal's, in {@code AnimInstance.cpp:104-107}: 60 Hz steps, at most four of
 * them per frame, a tenth of a second of accumulated time at most. A frame longer than four steps
 * therefore <b>loses</b> time rather than taking a huge step — Unreal's choice, and the reason the
 * spring cannot explode on a stutter.
 *
 * <p>Damping is given as a <b>ratio</b>: the damping constant is {@code ratio × 2 × √stiffness}, so
 * 1 is critical damping, below 1 overshoots, above 1 crawls in.
 */
public final class Rk4Spring {

    /** {@code RK4_SPRING_INTERPOLATOR_UPDATE_RATE}: the fixed step, 60 per second. */
    private static final float STEP = 1f / 60f;
    /** {@code RK4_SPRING_INTERPOLATOR_MAX_ITER}. */
    private static final int MAX_STEPS = 4;
    /** The hard cap on accumulated time — Unreal's comment calls it "10Hz". */
    private static final float MAX_TIME = 0.1f;

    private static final float POSITION_TOLERANCE = 1e-5f;
    private static final float VELOCITY_TOLERANCE = 1e-4f;

    private final Vector3f position = new Vector3f();
    private final Vector3f velocity = new Vector3f();
    private float timeRemaining;
    private boolean inMotion;

    // scratch for one Integrate call: four derivatives, each a velocity and an acceleration
    private final Vector3f statePos = new Vector3f();
    private final Vector3f stateVel = new Vector3f();
    private final Vector3f[] derivativeVel = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f[] derivativeAcc = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
    private final Vector3f sumVel = new Vector3f();
    private final Vector3f sumAcc = new Vector3f();

    /** Back to rest at the origin, the way a leg that stopped being relevant has to start again. */
    public void reset() {
        position.set(0f, 0f, 0f);
        velocity.set(0f, 0f, 0f);
        timeRemaining = 0f;
        inMotion = false;
    }

    /** Where the spring is now. */
    public Vector3f position(Vector3f dest) {
        return dest.set(position);
    }

    /**
     * One frame towards {@code target}.
     *
     * @param dampingRatio 1 is critical damping; the damping constant is {@code ratio × 2 × √stiffness}
     * @return {@link #position(Vector3f)}, for reading straight after
     */
    public Vector3f update(Vector3fc target, float stiffness, float dampingRatio, float dt, Vector3f dest) {
        if (dt <= 0f) {
            return dest.set(position);
        }
        // ⚠️ Unreal only starts integrating once the target is somewhere else, and keeps going until
        // both position and velocity settle — a spring already at rest on its target costs nothing
        inMotion = inMotion || position.distanceSquared(target) > POSITION_TOLERANCE * POSITION_TOLERANCE;
        if (!inMotion) {
            return dest.set(position);
        }
        float damping = dampingRatio * 2f * (float) Math.sqrt(Math.max(stiffness, 0f));
        timeRemaining = Math.min(timeRemaining + dt, MAX_TIME);
        int steps = Math.min((int) (timeRemaining / STEP), MAX_STEPS);
        timeRemaining -= steps * STEP;
        while (steps-- > 0) {
            integrate(target, stiffness, damping, STEP);
        }
        // and one short step for the rest, so the frame's answer is not a step behind
        if (timeRemaining > 0f && timeRemaining < STEP) {
            integrate(target, stiffness, damping, timeRemaining);
            timeRemaining = 0f;
        }
        if (position.distanceSquared(target) <= POSITION_TOLERANCE * POSITION_TOLERANCE
                && velocity.lengthSquared() <= VELOCITY_TOLERANCE * VELOCITY_TOLERANCE) {
            position.set(target);
            velocity.set(0f, 0f, 0f);
            inMotion = false;
        }
        return dest.set(position);
    }

    /** {@code RK4Integrator::Integrate}: four derivative samples, weighted 1-2-2-1. */
    private void integrate(Vector3fc target, float stiffness, float damping, float dt) {
        sample(0, target, stiffness, damping, 0f, null);
        sample(1, target, stiffness, damping, dt * 0.5f, derivativeVel[0]);
        sample(2, target, stiffness, damping, dt * 0.5f, derivativeVel[1]);
        sample(3, target, stiffness, damping, dt, derivativeVel[2]);
        sumVel.set(derivativeVel[0])
                .add(derivativeVel[3])
                .fma(2f, derivativeVel[1])
                .fma(2f, derivativeVel[2])
                .mul(1f / 6f);
        sumAcc.set(derivativeAcc[0])
                .add(derivativeAcc[3])
                .fma(2f, derivativeAcc[1])
                .fma(2f, derivativeAcc[2])
                .mul(1f / 6f);
        position.fma(dt, sumVel);
        velocity.fma(dt, sumAcc);
    }

    /**
     * {@code RK4Integrator::Evaluate}: the state stepped by {@code dt} along the derivative at index
     * {@code from}, and the velocity and acceleration read there.
     */
    private void sample(int index, Vector3fc target, float stiffness, float damping, float dt, Vector3f fromVelocity) {
        statePos.set(position);
        stateVel.set(velocity);
        if (fromVelocity != null) {
            statePos.fma(dt, fromVelocity);
            stateVel.fma(dt, derivativeAcc[index - 1]);
        }
        derivativeVel[index].set(stateVel);
        // Accelerate: (target - position) × stiffness - velocity × damping
        derivativeAcc[index].set(target).sub(statePos).mul(stiffness).fma(-damping, stateVel);
    }
}
