package com.lowdragmc.entitystudio.core.animdynamics;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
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
    public void positionNailed(
            float deltaTime, @Nullable AnimPhysBody bodyA, Vector3f pointA, AnimPhysBody bodyB, Vector3f pointB) {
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
    public void coneAngle(
            float deltaTime,
            @Nullable AnimPhysBody bodyA,
            Vector3f normalA,
            AnimPhysBody bodyB,
            Vector3f normalB,
            float limitDegrees,
            float jointBias) {
        if (bodyA != null) {
            bodyA.orientation.transform(normalA, scratch);
        } else {
            scratch.set(normalA);
        }
        bodyB.orientation.transform(normalB, scratchB);
        // the axis the two directions have opened out around
        scratchB.cross(scratch, scratchAxis);
        if (scratchAxis.lengthSquared() < 1.0E-12f) {
            return; // perfectly aligned or perfectly opposed: no axis to push about
        }
        scratchAxis.normalize();
        boolean zeroLimit = limitDegrees == 0f;
        float cosine = Math.max(-1f, Math.min(1f, scratch.dot(scratchB)));
        // ⚠️ Clamped to [0, 1] like Unreal's, not [-1, 1]: past ninety degrees the pair has folded
        // over and the shortest way back is not around this axis at all.
        float bodyAngle = (float) Math.acos(Math.max(0f, cosine));
        float delta = bodyAngle - (float) Math.toRadians(limitDegrees);
        float spin = zeroLimit ? jointBias : delta / deltaTime;
        nextAngular().set(bodyA, bodyB, scratchAxis, spin, limitDegrees > 0f ? 0f : -Float.MAX_VALUE, Float.MAX_VALUE);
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
            return; // at the centre of the sphere it is trivially inside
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

    /**
     * <b>Holds a point on {@code bodyB} within a range of a point on {@code bodyA}, along one
     * axis</b> — Unreal's {@code ConstrainAlongDirection}, the prismatic half of a joint. Three of
     * these on the joint's three axes are a joint that may slide; a zero range on all three is the
     * ball joint {@link #positionNailed} builds in one go.
     *
     * <p>Equal bounds lock the axis with one two-sided limit; otherwise two one-sided limits bracket
     * the range, each able to push but never to pull. ⚠️ The locked limit's bias-free speed is zero,
     * as {@link #positionNailed}'s is — Unreal's own locked branch passes the target twice, which is
     * the settling bug that function's note is about.
     *
     * @param axis the direction, in simulation space
     */
    public void alongDirection(
            float deltaTime,
            @Nullable AnimPhysBody bodyA,
            Vector3f pointA,
            AnimPhysBody bodyB,
            Vector3f pointB,
            Vector3f axis,
            float min,
            float max) {
        if (bodyA != null) {
            bodyA.toSimSpace(pointA, scratch);
        } else {
            scratch.set(pointA);
        }
        bodyB.toSimSpace(pointB, scratchB);
        float distance = scratchB.sub(scratch).dot(axis);
        if (Math.abs(max - min) < 1.0E-6f) {
            float speed = (distance - min) / deltaTime;
            nextLinear().set(bodyA, bodyB, pointA, pointB, axis, speed, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);
            return;
        }
        float belowMin = (distance - min) / deltaTime;
        float aboveMax = (distance - max) / deltaTime;
        nextLinear().set(bodyA, bodyB, pointA, pointB, axis, belowMin, belowMin, 0f, Float.MAX_VALUE);
        nextLinear().set(bodyA, bodyB, pointA, pointB, axis, aboveMax, aboveMax, -Float.MAX_VALUE, 0f);
    }

    /**
     * <b>A range per axis</b> — Unreal's {@code ConstrainAngularRange}: swing on the two axes across
     * the twist axis and twist about it, each held within its own pair of angles. This is what says
     * "sideways yes, up and down a little, spin never", which a cone cannot.
     *
     * <p>Ported from {@code ConstrainAngularRangeInternal} with the first body kinematic: the joint
     * frame is where the <b>animation</b> has the bone, for the same reason every link's cone is
     * measured from the animation rather than from the link above (see the chain). ⚠️ Kept as
     * Unreal has it, asymmetries included: a locked first swing axis is driven home in one step,
     * a locked second one only by the bias, and the twist always by the bias. A port that tidied
     * that up would be a different solver from the one the tutorials were written against.
     *
     * @param frame0     the joint's reference frame in simulation space — the animated bone
     * @param minDegrees per-axis lower bounds, in the bone's own axes; equal to max locks an axis
     */
    public void angularRange(
            float deltaTime,
            Quaternionf frame0,
            AnimPhysBody bodyB,
            AnimPhysTwistAxis twistAxis,
            Vector3f minDegrees,
            Vector3f maxDegrees,
            float jointBias) {
        // Rotation0to1 = frame0⁻¹ · frame1
        scratchQA.set(frame0).conjugate().mul(bodyB.orientation);
        twistAxis.unit(scratchC);
        scratchQA.transform(scratchC, scratchB); // the twist axis as body B has turned it
        scratchQB.rotationTo(scratchC, scratchB); // swing: the shortest turn that explains it
        scratchQC.set(scratchQB).conjugate().mul(scratchQA); // twist: what is left
        if (scratchQB.w < 0f) {
            scratchQB.set(-scratchQB.x, -scratchQB.y, -scratchQB.z, -scratchQB.w);
        }
        if (scratchQC.w < 0f) {
            scratchQC.set(-scratchQC.x, -scratchQC.y, -scratchQC.z, -scratchQC.w);
        }
        float min0, max0, min1, max1, swing0, swing1, twist;
        switch (twistAxis) {
            case AxisX -> {
                min0 = minDegrees.y;
                max0 = maxDegrees.y;
                min1 = minDegrees.z;
                max1 = maxDegrees.z;
                swing0 = scratchQB.y;
                swing1 = scratchQB.z;
                twist = scratchQC.x;
                axisOf(bodyB, 1, scratchAxis);
                axisOf(bodyB, 2, scratchD);
                axisOf(bodyB, 0, scratchC);
            }
            case AxisY -> {
                min0 = minDegrees.x;
                max0 = maxDegrees.x;
                min1 = minDegrees.z;
                max1 = maxDegrees.z;
                swing0 = scratchQB.x;
                swing1 = scratchQB.z;
                twist = scratchQC.y;
                axisOf(bodyB, 0, scratchAxis);
                axisOf(bodyB, 2, scratchD);
                axisOf(bodyB, 1, scratchC);
            }
            default -> {
                min0 = minDegrees.x;
                max0 = maxDegrees.x;
                min1 = minDegrees.y;
                max1 = maxDegrees.y;
                swing0 = scratchQB.x;
                swing1 = scratchQB.y;
                twist = scratchQC.z;
                axisOf(bodyB, 0, scratchAxis);
                axisOf(bodyB, 1, scratchD);
                axisOf(bodyB, 2, scratchC);
            }
        }
        float rad0Min = (float) Math.toRadians(min0), rad0Max = (float) Math.toRadians(max0);
        float rad1Min = (float) Math.toRadians(min1), rad1Max = (float) Math.toRadians(max1);
        float full = (float) Math.toRadians(360.0);
        // scratchAxis = swing axis 0, scratchD = swing axis 1, scratchC = the twist axis (body B's frame)
        if (rad0Min == rad0Max) {
            float target = 2f * (-swing0 + (float) Math.sin(rad0Min / 2f)) / deltaTime;
            nextAngular().set(null, bodyB, scratchAxis, target, -Float.MAX_VALUE, Float.MAX_VALUE);
        } else if (rad0Max - rad0Min < full) {
            float towardsMin = 2f * (-swing0 + (float) Math.sin(rad0Min / 2f)) / deltaTime;
            float towardsMax = 2f * (swing0 - (float) Math.sin(rad0Max / 2f)) / deltaTime;
            nextAngular().set(null, bodyB, scratchAxis, towardsMin, 0f, Float.MAX_VALUE);
            scratchAxis.negate();
            nextAngular().set(null, bodyB, scratchAxis, towardsMax, 0f, Float.MAX_VALUE);
        }
        if (rad1Min == rad1Max) {
            float target = jointBias * 2f * (-swing1 + rad1Min) / deltaTime;
            nextAngular().set(null, bodyB, scratchD, target, -Float.MAX_VALUE, Float.MAX_VALUE);
        } else if (rad1Max - rad1Min < full) {
            float towardsMin = 2f * (-swing1 + (float) Math.sin(rad1Min / 2f)) / deltaTime;
            float towardsMax = 2f * (swing1 - (float) Math.sin(rad1Max / 2f)) / deltaTime;
            nextAngular().set(null, bodyB, scratchD, towardsMin, 0f, Float.MAX_VALUE);
            scratchD.negate();
            nextAngular().set(null, bodyB, scratchD, towardsMax, 0f, Float.MAX_VALUE);
        }
        float targetTwist = jointBias * 2f * -twist / deltaTime;
        nextAngular().set(null, bodyB, scratchC, targetTwist, -Float.MAX_VALUE, Float.MAX_VALUE);
    }

    /** One of a body's own axes, in simulation space. */
    private static void axisOf(AnimPhysBody body, int axis, Vector3f dest) {
        dest.set(axis == 0 ? 1f : 0f, axis == 1 ? 1f : 0f, axis == 2 ? 1f : 0f);
        body.orientation.transform(dest);
    }

    private final Vector3f scratchC = new Vector3f();
    private final Vector3f scratchD = new Vector3f();
    private final Quaternionf scratchQA = new Quaternionf();
    private final Quaternionf scratchQB = new Quaternionf();
    private final Quaternionf scratchQC = new Quaternionf();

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
