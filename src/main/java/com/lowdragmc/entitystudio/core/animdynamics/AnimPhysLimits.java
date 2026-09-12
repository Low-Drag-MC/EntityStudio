package com.lowdragmc.entitystudio.core.animdynamics;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>The constraint set of one simulation, rebuilt every substep</b> — Unreal's two
 * {@code TArray<FAnimPhysLimit>} containers plus the {@code FAnimPhys::Constrain*} family that fills
 * them.
 *
 * <h2>Why rebuilt rather than kept</h2>
 *
 * <p>Every constraint here is expressed as a <b>target speed</b>: "these two points should be
 * separating at exactly this rate, because that is the rate that puts them back where they belong by
 * the end of the step". That number depends on where the bodies are <i>now</i>, so it is only valid
 * for one step. Unreal rebuilds the whole set inside the substep loop for the same reason
 * ({@code FAnimNode_AnimDynamics::UpdateLimits}).
 *
 * <p>Rebuilding is free: the objects are pooled and {@link #clear()} only resets two counters.
 */
public final class AnimPhysLimits {

    private AnimPhysLinearLimit[] linear = new AnimPhysLinearLimit[16];
    private AnimPhysAngularLimit[] angular = new AnimPhysAngularLimit[8];
    private int linearCount;
    private int angularCount;

    private final Vector3f scratch = new Vector3f();
    private final Vector3f scratchB = new Vector3f();
    private final Vector3f scratchAxis = new Vector3f();
    private final Vector3f axisX = new Vector3f(1f, 0f, 0f);
    private final Vector3f axisY = new Vector3f(0f, 1f, 0f);
    private final Vector3f axisZ = new Vector3f(0f, 0f, 1f);
    private final Vector3f origin = new Vector3f();

    public void clear() {
        linearCount = 0;
        angularCount = 0;
    }

    public int linearCount() {
        return linearCount;
    }

    public int angularCount() {
        return angularCount;
    }

    private AnimPhysLinearLimit nextLinear() {
        if (linearCount == linear.length) {
            AnimPhysLinearLimit[] grown = new AnimPhysLinearLimit[linear.length * 2];
            System.arraycopy(linear, 0, grown, 0, linear.length);
            linear = grown;
        }
        AnimPhysLinearLimit limit = linear[linearCount];
        if (limit == null) {
            limit = new AnimPhysLinearLimit();
            linear[linearCount] = limit;
        }
        linearCount++;
        return limit;
    }

    private AnimPhysAngularLimit nextAngular() {
        if (angularCount == angular.length) {
            AnimPhysAngularLimit[] grown = new AnimPhysAngularLimit[angular.length * 2];
            System.arraycopy(angular, 0, grown, 0, angular.length);
            angular = grown;
        }
        AnimPhysAngularLimit limit = angular[angularCount];
        if (limit == null) {
            limit = new AnimPhysAngularLimit();
            angular[angularCount] = limit;
        }
        angularCount++;
        return limit;
    }

    // ---- the constraints ----

    /**
     * <b>A ball joint</b>: two points, one on each body, that must coincide. Three axis-locked
     * linear limits, which is exactly Unreal's {@code ConstrainPositionNailed}.
     *
     * <p>{@code bodyA} may be null, in which case {@code pointA} is a fixed point in simulation
     * space — that is how the top of a chain is pinned to the bone that animates it.
     */
    public void positionNailed(float deltaTime, @Nullable AnimPhysBody bodyA, Vector3f pointA,
                               AnimPhysBody bodyB, Vector3f pointB) {
        if (bodyA != null) {
            bodyA.toSimSpace(pointA, scratch);
        } else {
            scratch.set(pointA);
        }
        bodyB.toSimSpace(pointB, scratchB);
        float inverseDt = 1f / deltaTime;
        float sx = (scratchB.x - scratch.x) * inverseDt;
        float sy = (scratchB.y - scratch.y) * inverseDt;
        float sz = (scratchB.z - scratch.z) * inverseDt;
        // ⚠️⚠️ The bias-free speed is ZERO, not the same number again — and that is not a detail.
        // The target speed above is "close the gap between the two ends within this step"; once the
        // step has moved them, that velocity has done its job and must not survive into the next
        // one. Passing the same value twice makes removeBias a no-op, and the chain then never
        // settles: it hangs correctly and shivers for ever, at a few centimetres a second, which
        // looks like damping not working rather than like a constraint bug. Unreal reaches the same
        // place by omission — `ConstrainPositionNailed` passes only the first argument and lets the
        // second default to 0 — which is easy to read straight past.
        nextLinear().set(bodyA, bodyB, pointA, pointB, axisX, sx, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);
        nextLinear().set(bodyA, bodyB, pointA, pointB, axisY, sy, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);
        nextLinear().set(bodyA, bodyB, pointA, pointB, axisZ, sz, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);
    }

    /**
     * <b>A cone limit</b>: how far {@code bodyB}'s own axis may open away from {@code bodyA}'s.
     *
     * <p>Unreal's {@code ConstrainConeAngle}, whose comment is worth keeping: <i>"a hinge is a cone
     * with 0 limitangle"</i>. At zero the limit is two-sided and holds the bones aligned with a
     * constant bias; above zero it is one-sided and does nothing until the cone is exceeded.
     *
     * @param normalA        the reference direction in {@code bodyA}'s local space (or in simulation
     *                       space when it is null)
     * @param normalB        the direction in {@code bodyB}'s local space that is being limited
     * @param limitDegrees   half-angle of the cone
     * @param jointBias      how hard a zero-angle limit pulls back — Unreal's
     *                       {@code JointBiasFactor}, 0.3
     */
    public void coneAngle(float deltaTime, @Nullable AnimPhysBody bodyA, Vector3f normalA,
                          AnimPhysBody bodyB, Vector3f normalB, float limitDegrees, float jointBias) {
        if (bodyA != null) {
            bodyA.orientation.transform(normalA, scratch);
        } else {
            scratch.set(normalA);
        }
        bodyB.orientation.transform(normalB, scratchB);
        // the axis the two directions have opened out around
        scratchB.cross(scratch, scratchAxis);
        if (scratchAxis.lengthSquared() < 1.0E-12f) {
            return;   // perfectly aligned or perfectly opposed: no axis to push about
        }
        scratchAxis.normalize();
        boolean zeroLimit = limitDegrees == 0f;
        float cosine = Math.max(-1f, Math.min(1f, scratch.dot(scratchB)));
        // ⚠️ Clamped to [0, 1] like Unreal's, not [-1, 1]: past ninety degrees the pair has folded
        // over and the shortest way back is not around this axis at all.
        float bodyAngle = (float) Math.acos(Math.max(0f, cosine));
        float delta = bodyAngle - (float) Math.toRadians(limitDegrees);
        float spin = zeroLimit ? jointBias : delta / deltaTime;
        nextAngular().set(bodyA, bodyB, scratchAxis, spin,
                limitDegrees > 0f ? 0f : -Float.MAX_VALUE, Float.MAX_VALUE);
    }

    /**
     * <b>Keeps a body outside a sphere</b> — Unreal's {@code ConstrainSphericalOuter}, and the whole
     * of "the braid does not go through the head".
     *
     * <p>One-sided: the force range is {@code [0, ∞)}, so it can push the body out and never pull it
     * in. A body already outside produces a positive target speed the solver has no reason to act on.
     */
    public void sphericalOuter(float deltaTime, AnimPhysBody body, Vector3f centre, float radius) {
        body.position.sub(centre, scratch);
        float distance = scratch.length();
        if (distance < 1.0E-6f) {
            // dead centre: no outward direction exists, so push along +Y rather than divide by zero
            scratch.set(0f, 1f, 0f);
            distance = 0f;
        } else {
            scratch.div(distance);
        }
        float toLimit = distance - radius - body.collisionRadius;
        float speed = toLimit / deltaTime;
        nextLinear().set(null, body, centre, origin, scratch, speed, speed, 0f, Float.MAX_VALUE);
    }

    /** <b>Keeps a body inside a sphere</b> — Unreal's {@code ConstrainSphericalInner}. */
    public void sphericalInner(float deltaTime, AnimPhysBody body, Vector3f centre, float radius) {
        body.position.sub(centre, scratch);
        float distance = scratch.length();
        if (distance < 1.0E-6f) {
            return;   // at the centre of the sphere it is trivially inside
        }
        scratch.div(distance);
        float toLimit = distance - radius + body.collisionRadius;
        float speed = toLimit / deltaTime;
        nextLinear().set(null, body, centre, origin, scratch, speed, speed, -Float.MAX_VALUE, 0f);
    }

    /**
     * <b>Keeps a body on the positive side of a plane</b> — Unreal's {@code ConstrainPlanar}.
     *
     * @param normal the plane's normal, in simulation space; the body is held on the side it points to
     */
    public void planar(float deltaTime, AnimPhysBody body, Vector3f point, Vector3f normal) {
        body.position.sub(point, scratch);
        float distance = scratch.dot(normal) - body.collisionRadius;
        float speed = distance / deltaTime;
        nextLinear().set(null, body, point, origin, normal, speed, speed, 0f, Float.MAX_VALUE);
    }

    // ---- the solver's view ----

    void iterate(float deltaTime) {
        for (int i = 0; i < linearCount; i++) {
            linear[i].iter(deltaTime);
        }
        for (int i = 0; i < angularCount; i++) {
            angular[i].iter(deltaTime);
        }
    }

    void removeBias() {
        for (int i = 0; i < linearCount; i++) {
            linear[i].removeBias();
        }
        for (int i = 0; i < angularCount; i++) {
            angular[i].removeBias();
        }
    }
}
