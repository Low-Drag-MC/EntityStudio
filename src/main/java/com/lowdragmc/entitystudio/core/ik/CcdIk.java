package com.lowdragmc.entitystudio.core.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>CCDIK</b> — Unreal's {@code AnimationCore::SolveCCDIK} ({@code AnimationCore/Private/CCDIK.cpp}),
 * the solver under {@code FAnimNode_CCDIK}. Cyclic Coordinate Descent: walk the chain one joint at
 * a time and turn each one so the <b>tip</b> swings toward the goal, repeat until it is there.
 *
 * <p>Where {@link Fabrik} moves positions and rebuilds rotations afterwards, this turns joints and
 * lets the positions follow — which is why it is the one with a per-joint angle limit: a limit on a
 * rotation is a thing this solver can honour directly.
 *
 * <p><b>Link order is root → tip</b>, like {@link Fabrik}'s. Each link carries its component-space
 * transform and its transform relative to the previous link, because turning a joint has to carry
 * everything below it.
 */
public final class CcdIk {

    /** Unreal's default {@code RotationLimitPerJoints} entry, in degrees. */
    public static final float DEFAULT_ROTATION_LIMIT_DEGREES = 30f;

    /**
     * A chain being solved, reused across frames — no allocation per solve.
     */
    public static final class Chain {
        private Trs[] transform = new Trs[0];
        private Trs[] local = new Trs[0];
        private float[] angleDelta = new float[0];
        private int count;

        public void clear() {
            count = 0;
        }

        /**
         * Appends a link.
         *
         * @param componentSpace where the bone is now
         * @param localSpace     the bone relative to the <b>previous link</b> — which for a chain
         *                       that skipped zero-length bones is not always its parent in the
         *                       skeleton; the caller composes it
         */
        public void add(Trs componentSpace, Trs localSpace) {
            if (count == transform.length) {
                int size = Math.max(4, count * 2);
                transform = java.util.Arrays.copyOf(transform, size);
                local = java.util.Arrays.copyOf(local, size);
                angleDelta = java.util.Arrays.copyOf(angleDelta, size);
                for (int i = count; i < size; i++) {
                    transform[i] = new Trs();
                    local[i] = new Trs();
                }
            }
            transform[count].set(componentSpace);
            local[count].set(localSpace);
            angleDelta[count] = 0f;
            count++;
        }

        public int count() {
            return count;
        }

        public Trs transform(int link) {
            return transform[link];
        }

        /** How far this joint has been turned by the whole solve, radians — Unreal's {@code CurrentAngleDelta}. */
        public float angleDelta(int link) {
            return angleDelta[link];
        }
    }

    /** Scratch, so a solve allocates nothing. */
    public static final class Scratch {
        private final Vector3f toEnd = new Vector3f();
        private final Vector3f toTarget = new Vector3f();
        private final Vector3f axis = new Vector3f();
        private final Quaternionf delta = new Quaternionf();
        private final Trs work = new Trs();
        private final Trs scratch = new Trs();
    }

    private CcdIk() {}

    /**
     * Turns the chain onto {@code target}, in place.
     *
     * @param startFromTail        Unreal's {@code bStartFromTail}: sweep from the joint nearest the
     *                             tip down to the root (on) or from the root up (off). On, the tip
     *                             does most of the reaching and the root barely moves — which looks
     *                             like an arm; off, the whole chain swings.
     * @param enableRotationLimit  Unreal's {@code bEnableRotationLimit}: whether the per-joint
     *                             limit <b>accumulates</b> over the solve
     * @param rotationLimitDegrees per joint, root first. ⚠️ <b>Used whether or not
     *                             {@code enableRotationLimit} is on</b> — see below
     * @return whether anything moved
     */
    public static boolean solve(
            Chain chain,
            Vector3fc target,
            float precision,
            int maxIterations,
            boolean startFromTail,
            boolean enableRotationLimit,
            float[] rotationLimitDegrees,
            Scratch s) {
        int links = chain.count;
        if (links < 3) {
            // the sweep runs strictly between the root and the tip, so two links have nothing to turn
            return false;
        }
        int tip = links - 1;
        boolean updated = false;
        boolean localUpdated = false;
        float distance = chain.transform[tip].translation.distance(target);
        int iteration = 0;
        while (distance > precision && iteration++ < maxIterations) {
            if (startFromTail) {
                for (int i = tip - 1; i > 0; i--) {
                    localUpdated |= turn(chain, i, target, enableRotationLimit, rotationLimitDegrees, s);
                }
            } else {
                for (int i = 1; i < tip; i++) {
                    localUpdated |= turn(chain, i, target, enableRotationLimit, rotationLimitDegrees, s);
                }
            }
            distance = chain.transform[tip].translation.distance(target);
            updated |= localUpdated;
            // ⚠️ `localUpdated` is never reset between iterations — Unreal's own flag works this
            // way, so once any pass has moved something the early-out below can no longer fire and
            // the solve runs its full budget. Kept: the alternative converges differently, and a
            // solver that quietly disagrees with the engine it was ported from is worse than one
            // that spends the iterations it was given.
            if (!localUpdated) {
                break;
            }
        }
        return updated;
    }

    /**
     * {@code UpdateChainLink}: one joint turned so the tip swings toward the goal.
     *
     * <p>⚠️⚠️ <b>The per-joint limit clamps the step whether or not limits are "enabled".</b> The
     * angle is dropped into {@code ±RotationLimitPerJoints[i]} before anything looks at
     * {@code bEnableRotationLimit}; the flag only decides whether the joint's <b>running total</b>
     * is tracked and enforced. So that array is not the parameter of a feature that can be off — it
     * is the per-iteration step size, 30° by default, and setting it to zero freezes the joint
     * whatever the checkbox says.
     */
    private static boolean turn(
            Chain chain, int index, Vector3fc target, boolean enableLimit, float[] limitsDegrees, Scratch s) {
        int tip = chain.count - 1;
        Trs link = chain.transform[index];
        s.toEnd.set(chain.transform[tip].translation).sub(link.translation);
        s.toTarget.set(target).sub(link.translation);
        if (!IkMath.safeNormalize(s.toEnd) || !IkMath.safeNormalize(s.toTarget)) {
            return false;
        }
        float limit = (float) Math.toRadians(
                limitsDegrees != null && index < limitsDegrees.length
                        ? limitsDegrees[index]
                        : DEFAULT_ROTATION_LIMIT_DEGREES);
        float angle = (float) Math.acos(Math.max(-1f, Math.min(1f, s.toEnd.dot(s.toTarget))));
        angle = Math.max(-limit, Math.min(limit, angle));
        boolean canRotate = Math.abs(angle) > IkMath.KINDA_SMALL && (!enableLimit || limit > chain.angleDelta[index]);
        if (!canRotate) {
            return false;
        }
        if (enableLimit) {
            if (limit < chain.angleDelta[index] + angle) {
                angle = limit - chain.angleDelta[index];
                if (angle <= IkMath.KINDA_SMALL) {
                    return false;
                }
            }
            chain.angleDelta[index] += angle;
        }
        s.axis.set(s.toEnd).cross(s.toTarget);
        if (!IkMath.safeNormalize(s.axis)) {
            return false; // the tip is already on the line to the goal, or exactly behind it
        }
        s.delta.fromAxisAngleRad(s.axis.x, s.axis.y, s.axis.z, angle);
        s.delta.mul(link.rotation, link.rotation);
        link.rotation.normalize();
        if (index > 0) {
            chain.local[index].relative(link, chain.transform[index - 1], s.scratch);
        }
        // everything below this joint rides it
        Trs parent = link;
        for (int child = index + 1; child <= tip; child++) {
            s.work.mul(parent, chain.local[child]);
            chain.transform[child].set(s.work);
            chain.transform[child].rotation.normalize();
            parent = chain.transform[child];
        }
        return true;
    }
}
