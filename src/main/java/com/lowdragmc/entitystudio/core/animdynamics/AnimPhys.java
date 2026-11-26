package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The physics-bone solver — a port of Unreal's {@code FAnimPhys}
 * ({@code Engine/Private/Animation/AnimPhysicsSolver.cpp}).
 *
 * <p>A sequential-impulse rigid-body solver Epic wrote for one job, the secondary motion of a braid, a tail, a cape or
 * a skirt; Unreal's third-party record for the file calls it a "simple physics engine" kept "just for educational
 * reference". Deliberately not Chaos, not PhysX, not the engine that simulates the world, and that distinction is the
 * whole design: Unreal's ragdolls go through {@code AnimNode_RigidBody}, which runs a private instance of the full
 * physics engine, while braids do not, because a braid has to be cheap, has to run on every character on screen, and
 * needs no correctness anyone can measure. This is the braid path.
 *
 * <pre>
 *   initialiseBodyVelocity   damping, then gravity and the wind into momentum
 *   external acceleration    the rig's own motion, injected
 *   fictitious forces        what makes turning on the spot move the tail at all
 *   preIterations × solve(limits)
 *   calculateNextPose        integrate position and orientation
 *   removeBias               see below
 *   postIterations × solve(limits)
 *   updatePose               commit
 * </pre>
 *
 * <p>{@code removeBias} is not an optimisation, and skipping it looks like a solver bug: the constraints reach their
 * targets by asking for extra velocity, which has done its job once the bodies have moved, and left in it makes
 * contacts jitter and joints oscillate. Unreal's comment says the same in the same place.
 *
 * <p>Blocks and seconds. Unreal is in centimetres, so none of its default numbers transfer directly: its 980 gravity is
 * our 9.8, its box extents of 10 are our 0.1.
 */
public final class AnimPhys {

    /** How hard a zero-angle cone limit pulls back. Unreal's {@code JointBiasFactor}. */
    public static final float JOINT_BIAS = 0.3f;

    /**
     * How much of each fictitious force is applied: Unreal's console-tunable {@code FAnimPhys::CentrifugalAlpha},
     * {@code CoriolisAlpha} and {@code EulerAlpha}, at their defaults.
     */
    private static final float CENTRIFUGAL_ALPHA = 1.0f;

    private static final float CORIOLIS_ALPHA = 0.5f;
    private static final float EULER_ALPHA = 1.0f;

    private AnimPhys() {}

    /**
     * One substep. Allocation-free: every temporary comes in through {@code scratch}, because this runs per chain per
     * substep on every character being drawn.
     *
     * @param bodies      the chain, root first
     * @param bodyCount   how many of {@code bodies} are in use
     * @param limits      the constraint set, already rebuilt for this step
     * @param gravity     acceleration in simulation space, already turned out of world space
     * @param externalAcc a uniform acceleration on every body, for injecting the rig's own travel
     * @param angularVel  the simulation space's own angular velocity, for the fictitious forces
     * @param angularAcc  and its angular acceleration
     */
    public static void physicsUpdate(
            float deltaTime,
            AnimPhysBody[] bodies,
            int bodyCount,
            AnimPhysLimits limits,
            Vector3f gravity,
            Vector3f externalAcc,
            Vector3f angularVel,
            Vector3f angularAcc,
            int preIterations,
            int postIterations,
            Scratch scratch) {
        for (int i = 0; i < bodyCount; i++) {
            initialiseBodyVelocity(deltaTime, bodies[i], gravity);
        }
        if (externalAcc.lengthSquared() > 1.0E-12f) {
            for (int i = 0; i < bodyCount; i++) {
                AnimPhysBody body = bodies[i];
                // acceleration → momentum needs the mass back
                float scale = deltaTime * body.mass;
                body.linearMomentum.x += externalAcc.x * scale;
                body.linearMomentum.y += externalAcc.y * scale;
                body.linearMomentum.z += externalAcc.z * scale;
            }
        }
        if (angularVel.lengthSquared() > 1.0E-12f || angularAcc.lengthSquared() > 1.0E-12f) {
            for (int i = 0; i < bodyCount; i++) {
                applyFictitiousForces(deltaTime, bodies[i], angularVel, angularAcc, scratch);
            }
        }

        for (int iteration = 0; iteration < preIterations; iteration++) {
            limits.iterate(deltaTime);
        }
        for (int i = 0; i < bodyCount; i++) {
            calculateNextPose(deltaTime, bodies[i], scratch);
        }
        limits.removeBias();
        for (int iteration = 0; iteration < postIterations; iteration++) {
            limits.iterate(deltaTime);
        }
        for (int i = 0; i < bodyCount; i++) {
            updatePose(bodies[i]);
        }
    }

    /**
     * Damping, then gravity and the wind. The damping is {@code (1 - d)^dt}, not {@code 1 - d·dt}, as Unreal's is: the
     * linear form loses a different fraction of the momentum at 30 fps than at 144, so a braid would settle differently
     * on a faster machine, a difference nobody reports as a bug because it never looks like one.
     */
    static void initialiseBodyVelocity(float deltaTime, AnimPhysBody body, Vector3f gravity) {
        body.linearMomentum.mul(body.linearKept(deltaTime));
        body.angularMomentum.mul(body.angularKept(deltaTime));

        float impulse = body.mass * body.gravityScale * deltaTime;
        body.linearMomentum.x += gravity.x * impulse;
        body.linearMomentum.y += gravity.y * impulse;
        body.linearMomentum.z += gravity.z * impulse;
        // the wind, a force and not an acceleration: a heavier body is pushed less (InitializeBodyVelocity)
        if (body.windEnabled) {
            body.linearMomentum.x += body.wind.x * deltaTime;
            body.linearMomentum.y += body.wind.y * deltaTime;
            body.linearMomentum.z += body.wind.z * deltaTime;
        }
        // No refreshWorldTensor here, where Unreal has one: the tensor depends only on the orientation and
        // the mass, and updatePose and placeAt already refresh it whenever either changes, so it would be
        // two matrix products per body per substep for a value already correct.
    }

    /**
     * Centrifugal, Coriolis and Euler: what makes a simulation running in the rig's own space feel the rig turning.
     * Without them a character can spin on the spot and its tail will not move, because in the rig's space nothing
     * happened. They are why Unreal simulates secondary motion in component space and injects the world's motion
     * rather than simulating in world space, where a braid follows a teleporting character across the map.
     *
     * <p>Unreal's fourth term is not ported: it also removes {@code InertiaTensor · angularAcc} from the angular
     * momentum, using the body-local tensor against a world-space acceleration. It corrects the spin to second order
     * where the three above correct the travel to first, and it needs a forward inertia tensor this port does not keep.
     * Its input is the space's angular acceleration, which is zero unless {@code SimSpaceAngularAlpha} is raised from
     * its default of 0.
     */
    private static void applyFictitiousForces(
            float deltaTime, AnimPhysBody body, Vector3f angularVel, Vector3f angularAcc, Scratch scratch) {
        Vector3f velocity = scratch.a.set(body.linearMomentum).mul(body.inverseMass);
        Vector3f wxr = angularVel.cross(body.position, scratch.b);
        Vector3f centrifugal = angularVel.cross(wxr, scratch.c).mul(CENTRIFUGAL_ALPHA);
        Vector3f coriolis = angularVel.cross(velocity, scratch.d).mul(2f * CORIOLIS_ALPHA);
        Vector3f euler = angularAcc.cross(body.position, scratch.e).mul(EULER_ALPHA);

        float scale = deltaTime * body.mass;
        body.linearMomentum.x -= (coriolis.x + centrifugal.x + euler.x) * scale;
        body.linearMomentum.y -= (coriolis.y + centrifugal.y + euler.y) * scale;
        body.linearMomentum.z -= (coriolis.z + centrifugal.z + euler.z) * scale;
    }

    /** Forward Euler for position, fourth-order Runge-Kutta for orientation. */
    static void calculateNextPose(float deltaTime, AnimPhysBody body, Scratch scratch) {
        float scale = body.inverseMass * deltaTime;
        body.nextPosition.set(
                body.position.x + body.linearMomentum.x * scale,
                body.position.y + body.linearMomentum.y * scale,
                body.position.z + body.linearMomentum.z * scale);
        updateOrientRK(body, deltaTime, scratch);
    }

    /** Commits what {@link #calculateNextPose} decided and refreshes the inertia for the next step. */
    static void updatePose(AnimPhysBody body) {
        body.position.set(body.nextPosition);
        body.orientation.set(body.nextOrientation);
        body.refreshWorldTensor();
    }

    /**
     * {@code dq/dt = ½ ω ⊗ q}, integrated RK4 — Unreal's {@code UpdateOrientRK} ("RK update for orientation, preserves
     * realistic spin"). Forward Euler is visibly wrong for a body spinning about anything but a principal axis, which
     * is every bone of a tail being swung sideways while it falls.
     */
    private static void updateOrientRK(AnimPhysBody body, float deltaTime, Scratch scratch) {
        Quaternionf start = body.orientation;
        // The first stage is the body's own orientation, whose R·I⁻¹·Rᵀ is already in
        // inverseWorldSpaceTensor, so it skips the three matrix products the other three need.
        Quaternionf d1 = spinQuat(body.inverseWorldSpaceTensor, body, start, scratch.d1, scratch);
        Quaternionf d2 = diffQ(addScaled(scratch.stage, start, d1, deltaTime / 2f), body, scratch.d2, scratch);
        Quaternionf d3 = diffQ(addScaled(scratch.stage, start, d2, deltaTime / 2f), body, scratch.d3, scratch);
        Quaternionf d4 = diffQ(addScaled(scratch.stage, start, d3, deltaTime), body, scratch.d4, scratch);

        float sixth = deltaTime / 6f;
        float third = deltaTime / 3f;
        body.nextOrientation.set(
                start.x + d1.x * sixth + d2.x * third + d3.x * third + d4.x * sixth,
                start.y + d1.y * sixth + d2.y * third + d3.y * third + d4.y * sixth,
                start.z + d1.z * sixth + d2.z * third + d3.z * third + d4.z * sixth,
                start.w + d1.w * sixth + d2.w * third + d3.w * third + d4.w * sixth);
        float length = body.nextOrientation.lengthSquared();
        if (length > 1.0E-12f && Float.isFinite(length)) {
            body.nextOrientation.normalize();
        } else {
            body.nextOrientation.set(start);
        }
    }

    /** {@code dest = base + delta · scale}, componentwise — quaternions as four-vectors, as RK needs. */
    private static Quaternionf addScaled(Quaternionf dest, Quaternionf base, Quaternionf delta, float scale) {
        return dest.set(
                base.x + delta.x * scale, base.y + delta.y * scale, base.z + delta.z * scale, base.w + delta.w * scale);
    }

    /**
     * {@code ½ (I⁻¹ L) ⊗ q}, the derivative of an orientation carrying angular momentum {@code L}. The tensor is
     * re-expressed in the axes of the given orientation rather than the body's current one, which is what makes the
     * intermediate Runge-Kutta stages mean anything.
     */
    private static Quaternionf diffQ(Quaternionf orientation, AnimPhysBody body, Quaternionf dest, Scratch scratch) {
        Quaternionf unit = scratch.unit.set(orientation);
        float length = unit.lengthSquared();
        if (length > 1.0E-12f && Float.isFinite(length)) {
            unit.normalize();
        } else {
            unit.identity();
        }
        Matrix3f rotation = scratch.rotation.set(unit);
        Matrix3f applied = scratch.applied
                .set(rotation)
                .mul(body.inverseTensorOverMass)
                .mul(rotation.transpose(scratch.transposed));
        return spinQuat(applied, body, unit, dest, scratch);
    }

    /** {@code ½ (T · L) ⊗ q}, given the world-space inverse tensor {@code T} already composed. */
    private static Quaternionf spinQuat(
            Matrix3f worldInverseTensor, AnimPhysBody body, Quaternionf unit, Quaternionf dest, Scratch scratch) {
        Vector3f halfSpin = worldInverseTensor
                .transform(scratch.g.set(body.angularMomentum))
                .mul(0.5f);
        // (halfSpin, 0) ⊗ unit
        return dest.set(
                halfSpin.x * unit.w + halfSpin.y * unit.z - halfSpin.z * unit.y,
                halfSpin.y * unit.w + halfSpin.z * unit.x - halfSpin.x * unit.z,
                halfSpin.z * unit.w + halfSpin.x * unit.y - halfSpin.y * unit.x,
                -halfSpin.x * unit.x - halfSpin.y * unit.y - halfSpin.z * unit.z);
    }

    /**
     * Every temporary the step needs, held by the caller so {@link #physicsUpdate} allocates nothing. One per chain,
     * not per body: the solver is single-threaded within a chain and chains never share one.
     */
    public static final class Scratch {
        final Vector3f a = new Vector3f();
        final Vector3f b = new Vector3f();
        final Vector3f c = new Vector3f();
        final Vector3f d = new Vector3f();
        final Vector3f e = new Vector3f();
        final Vector3f g = new Vector3f();
        final Quaternionf d1 = new Quaternionf();
        final Quaternionf d2 = new Quaternionf();
        final Quaternionf d3 = new Quaternionf();
        final Quaternionf d4 = new Quaternionf();
        /** Reused across the four RK stages, which is safe only because each is consumed at once. */
        final Quaternionf stage = new Quaternionf();

        final Quaternionf unit = new Quaternionf();
        final Matrix3f rotation = new Matrix3f();
        final Matrix3f applied = new Matrix3f();
        final Matrix3f transposed = new Matrix3f();
    }
}
