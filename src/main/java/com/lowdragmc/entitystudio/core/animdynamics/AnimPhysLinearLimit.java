package com.lowdragmc.entitystudio.core.animdynamics;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * One linear constraint — Unreal's {@code FAnimPhysLinearLimit}. A sequential-impulse constraint along a single axis:
 * it knows the speed the two attachment points should be separating at, measures the speed they are, and applies the
 * impulse that closes the difference, clamped to a force range. The range is what makes a one-sided limit (push
 * apart, never pull together) the same object as a welded joint: three along x, y and z are a ball joint, one along a
 * sphere's outward normal with a force range of {@code [0, ∞)} is a collision.
 *
 * <p>Pooled and re-aimed, never allocated per frame: the whole set is rebuilt every substep (see
 * {@link AnimPhysLimits}), so these are held there and {@link #set} is the constructor.
 */
public final class AnimPhysLinearLimit {

    @Nullable
    AnimPhysBody bodyA;

    @Nullable
    AnimPhysBody bodyB;

    /** Attachment point on A, in A's local space (or in simulation space when A is null). */
    private final Vector3f localA = new Vector3f();

    private final Vector3f localB = new Vector3f();
    /** The axis this limit acts along, in simulation space. */
    private final Vector3f normal = new Vector3f();

    private float targetSpeed;
    private float targetSpeedWithoutBias;
    private float minimumForce;
    private float maximumForce;
    private float sumImpulses;

    /** The attachment points turned into simulation axes but still relative to each body's origin. */
    private final Vector3f simOrientedA = new Vector3f();

    private final Vector3f simOrientedB = new Vector3f();
    private float inverseInertiaImpulse;

    private final Vector3f scratch = new Vector3f();
    private final Vector3f scratchB = new Vector3f();
    private final Vector3f impulse = new Vector3f();

    void set(
            @Nullable AnimPhysBody a,
            @Nullable AnimPhysBody b,
            Vector3f pointA,
            Vector3f pointB,
            Vector3f axis,
            float speed,
            float speedWithoutBias,
            float minForce,
            float maxForce) {
        bodyA = a;
        bodyB = b;
        localA.set(pointA);
        localB.set(pointB);
        normal.set(axis);
        targetSpeed = speed;
        targetSpeedWithoutBias = speedWithoutBias;
        minimumForce = Math.min(minForce, maxForce);
        maximumForce = Math.max(minForce, maxForce);
        sumImpulses = 0f;
        updateCachedData();
    }

    /**
     * The effective mass along {@link #normal}, inverted: {@code 1 / Σ (1/m + ((I⁻¹ (r × n)) × r) · n)}, the standard
     * constraint denominator. Cached because it depends only on the orientations and the axis, which do not change
     * while the solver iterates.
     */
    private void updateCachedData() {
        if (bodyA != null) {
            bodyA.orientation.transform(localA, simOrientedA);
        } else {
            simOrientedA.set(localA);
        }
        if (bodyB != null) {
            bodyB.orientation.transform(localB, simOrientedB);
        } else {
            simOrientedB.set(localB);
        }
        float denominator = contribution(bodyA, simOrientedA) + contribution(bodyB, simOrientedB);
        // Guarded, unlike Unreal: two bodies whose attachment points are both exactly on their own axis of
        // least inertia give a zero here, and an infinite impulse turns the whole chain to NaN.
        inverseInertiaImpulse = denominator > 1.0E-9f ? 1f / denominator : 0f;
    }

    private float contribution(@Nullable AnimPhysBody body, Vector3f arm) {
        if (body == null) {
            return 0f;
        }
        arm.cross(normal, scratch);
        body.inverseWorldSpaceTensor.transform(scratch);
        scratch.cross(arm, scratchB);
        return body.inverseMass + scratchB.dot(normal);
    }

    /** One solver iteration. */
    void iter(float deltaTime) {
        float deltaVelocity = pointSpeed(bodyB, simOrientedB) - pointSpeed(bodyA, simOrientedA);
        float wanted = (-targetSpeed - deltaVelocity) * inverseInertiaImpulse;
        wanted = Math.min(maximumForce * deltaTime - sumImpulses, wanted);
        wanted = Math.max(minimumForce * deltaTime - sumImpulses, wanted);
        if (bodyA != null) {
            impulse.set(normal).mul(-wanted);
            bodyA.applyImpulse(simOrientedA, impulse);
        }
        if (bodyB != null) {
            impulse.set(normal).mul(wanted);
            bodyB.applyImpulse(simOrientedB, impulse);
        }
        sumImpulses += wanted;
    }

    /** How fast the attachment point is travelling along {@link #normal}. */
    private float pointSpeed(@Nullable AnimPhysBody body, Vector3f arm) {
        if (body == null) {
            return 0f;
        }
        body.spin(scratch).cross(arm, scratchB);
        scratchB.x += body.linearMomentum.x * body.inverseMass;
        scratchB.y += body.linearMomentum.y * body.inverseMass;
        scratchB.z += body.linearMomentum.z * body.inverseMass;
        return scratchB.dot(normal);
    }

    /**
     * Drops the part of the target speed that only existed to undo an overlap. Unreal's note, the reason the pass
     * exists: "take away any velocity that was added strictly for purposes of reaching the constraint or contact…
     * otherwise we will have lots of jitter from our contacts and oscillations from constraints".
     */
    void removeBias() {
        targetSpeed = targetSpeedWithoutBias;
    }
}
