package com.lowdragmc.entitystudio.core.animdynamics;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>One angular constraint</b> — Unreal's {@code FAnimPhysAngularLimit}.
 *
 * <p>The rotational twin of {@link AnimPhysLinearLimit}: it knows how fast the two bodies should be
 * turning relative to each other about one axis, measures how fast they are, and applies the torque
 * that closes the difference. A cone limit is one of these about the axis the two bones' forward
 * directions have opened out around, with a torque range that only ever pushes them back together.
 */
public final class AnimPhysAngularLimit {

    /** ⚠️ Unreal's sentinel for "this limit does nothing this iteration", checked by value. */
    static final float INACTIVE = -Float.MAX_VALUE;

    @Nullable
    AnimPhysBody bodyA;

    @Nullable
    AnimPhysBody bodyB;

    private final Vector3f axis = new Vector3f();
    private float torque;
    private float targetSpin;
    private float minimumTorque;
    private float maximumTorque;
    private float cachedSpinToTorque;

    private final Vector3f scratch = new Vector3f();

    void set(
            @Nullable AnimPhysBody a,
            @Nullable AnimPhysBody b,
            Vector3f simSpaceAxis,
            float spin,
            float minTorque,
            float maxTorque) {
        bodyA = a;
        bodyB = b;
        axis.set(simSpaceAxis);
        torque = 0f;
        targetSpin = spin;
        minimumTorque = minTorque;
        maximumTorque = maxTorque;
        // n · I⁻¹ n, inverted — the angular effective mass about this axis
        float denominator = contribution(bodyA) + contribution(bodyB);
        // guarded for the same reason as the linear one: an infinite torque never recovers
        cachedSpinToTorque = denominator > 1.0E-9f ? 1f / denominator : 0f;
    }

    private float contribution(@Nullable AnimPhysBody body) {
        if (body == null) {
            return 0f;
        }
        body.inverseWorldSpaceTensor.transform(scratch.set(axis));
        return axis.dot(scratch);
    }

    void iter(float deltaTime) {
        if (targetSpin == INACTIVE) {
            return;
        }
        float currentSpin = spinAbout(bodyB) - spinAbout(bodyA);
        float deltaTorque = (targetSpin - currentSpin) * cachedSpinToTorque;
        deltaTorque = Math.min(deltaTorque, maximumTorque * deltaTime - torque);
        deltaTorque = Math.max(deltaTorque, minimumTorque * deltaTime - torque);
        if (bodyA != null) {
            bodyA.angularMomentum.x -= axis.x * deltaTorque;
            bodyA.angularMomentum.y -= axis.y * deltaTorque;
            bodyA.angularMomentum.z -= axis.z * deltaTorque;
        }
        if (bodyB != null) {
            bodyB.angularMomentum.x += axis.x * deltaTorque;
            bodyB.angularMomentum.y += axis.y * deltaTorque;
            bodyB.angularMomentum.z += axis.z * deltaTorque;
        }
        torque += deltaTorque;
    }

    private float spinAbout(@Nullable AnimPhysBody body) {
        return body == null ? 0f : body.spin(scratch).dot(axis);
    }

    /**
     * ⚠️ Not simply zero, and Unreal says why in one line: <i>"not zero since its ok to let one-sided
     * constraints fall to their bound"</i>. A cone limit that has been pushed back inside its bound
     * should be allowed to keep travelling inwards; only a two-sided limit is asked to hold still.
     */
    void removeBias() {
        targetSpin = minimumTorque < 0f ? 0f : Math.min(targetSpin, 0f);
    }
}
