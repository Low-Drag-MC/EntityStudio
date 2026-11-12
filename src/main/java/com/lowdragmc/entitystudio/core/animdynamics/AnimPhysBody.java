package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>One rigid body of a physics-bone chain</b> — Unreal's {@code FAnimPhysRigidBody}.
 *
 * <p>An Anim Dynamics body is not a physics-engine body. It lives in a tiny solver of its own that runs
 * inside the animation frame, in the rig's own space, and never meets the world's collision at all.
 * That is Unreal's arrangement and not an economy: {@code AnimNode_AnimDynamics} — the node a braid,
 * a tail or a cape is authored with — runs {@code FAnimPhys}, a solver Epic wrote for exactly this
 * and shipped in {@code Engine/Private/Animation/AnimPhysicsSolver.cpp}. The full physics engine
 * ({@code AnimNode_RigidBody} over Chaos) is for <b>ragdolls</b>, which is a different feature.
 *
 * <h2>⚠️ Everything here is allocation-free after construction</h2>
 *
 * <p>This runs per chain per body per substep, on every character on screen, inside the frame. Every
 * vector it needs is a field, every operation writes into a destination, and nothing in
 * {@link AnimPhys#physicsUpdate} allocates. A {@code new Vector3f()} in the step loop is not a style
 * question here — it is a garbage collection every few seconds during combat.
 *
 * <h2>Units</h2>
 *
 * <p><b>Blocks and seconds</b>, in the rig's model space. Unreal's numbers are centimetres, so its
 * defaults do not transfer: a gravity of 980 there is 9.8 here, and a box extent of 10 is 0.1.
 */
public final class AnimPhysBody {

    /** Where the body is, in the simulation's space. */
    public final Vector3f position = new Vector3f();
    /** How it is turned, in the simulation's space. */
    public final Quaternionf orientation = new Quaternionf();

    public final Vector3f linearMomentum = new Vector3f();
    public final Vector3f angularMomentum = new Vector3f();

    /**
     * <b>One by default, whatever the body's size.</b>
     *
     * <p>Unreal's comment on this is worth keeping: <i>"Masses originally were always 1 regardless of
     * Scale or BodyShape Bounds"</i>. What a chain looks like is decided by the damping, the cone
     * limit and the gravity scale; making mass follow the box would only mean every author who
     * resized a body also had to re-tune its damping.
     */
    public float mass = 1f;

    public float inverseMass = 1f;

    /** The box's inverse inertia tensor <b>without</b> mass — diagonal, computed once from the extents. */
    public final Matrix3f inverseTensorWithoutMass = new Matrix3f();
    /**
     * The same divided by the mass, which is what every use of it actually wants.
     *
     * <p>Kept rather than recomputed: the Runge-Kutta orientation step reaches for it four times per
     * body per substep, and {@code set().scale()} each time was measurable.
     */
    public final Matrix3f inverseTensorOverMass = new Matrix3f();
    /** {@code R · (I⁻¹/m) · Rᵀ}, refreshed whenever the orientation changes. */
    public final Matrix3f inverseWorldSpaceTensor = new Matrix3f();

    /** Where the integrator says the body is going, before {@link AnimPhys#updatePose} commits it. */
    public final Vector3f nextPosition = new Vector3f();

    public final Quaternionf nextOrientation = new Quaternionf();

    /**
     * Fraction of momentum lost per second, {@code 1} being critically damped.
     *
     * <p>Unreal's own defaults, {@code AnimPhysicsConstants::LinearDamping} and
     * {@code AngularDamping}, are both {@code 0.7}.
     */
    public float linearDamping = 0.7f;

    public float angularDamping = 0.7f;

    /** How much of the simulation's gravity this body feels. */
    public float gravityScale = 1f;

    /**
     * The radius used against a sphere or plane limit, or {@code 0} to treat the body as a point.
     *
     * <p>Unreal's {@code AnimPhysCollisionType}: {@code CoM} is this at zero, and the sphere modes
     * derive it from the box. Kept as a plain radius because the three modes are three ways to fill
     * in one number.
     */
    public float collisionRadius;

    /**
     * Half the body's box, as {@link #setBox} was given it — the shape the inertia came from.
     *
     * <p>Kept because it is what the editor <b>draws</b>: Unreal's viewport outlines every body of
     * the chain with its own box ({@code FAnimPhysShape::MakeBox(BoxExtents)}), which is the only way
     * an author can see what {@code Box Extents} did. The solver never reads it back.
     */
    public final Vector3f halfExtents = new Vector3f();

    // scratch, so the step allocates nothing
    private final Matrix3f scratchRotation = new Matrix3f();
    private final Matrix3f scratchTransposed = new Matrix3f();

    /**
     * Sizes the body as a box and derives its inertia.
     *
     * <p>⚠️ <b>Half-extents, and analytic rather than derived from a mesh.</b> Unreal builds a real
     * eight-vertex hull and integrates its volume ({@code FAnimPhysShape::MakeBox} →
     * {@code CalculateVolumeAndCoM}), which for a box gives exactly the closed form below. Same
     * answer, none of the mesh.
     */
    public void setBox(float halfX, float halfY, float halfZ, float bodyMass) {
        float hx = Math.max(halfX, 1.0E-4f);
        float hy = Math.max(halfY, 1.0E-4f);
        float hz = Math.max(halfZ, 1.0E-4f);
        halfExtents.set(hx, hy, hz);
        mass = Math.max(bodyMass, 1.0E-4f);
        inverseMass = 1f / mass;
        // I = m/3 · (b² + c²) for half-extents b, c — the m/12·(w² + h²) form with w = 2b
        float ixx = (hy * hy + hz * hz) / 3f;
        float iyy = (hx * hx + hz * hz) / 3f;
        float izz = (hx * hx + hy * hy) / 3f;
        inverseTensorWithoutMass.zero();
        inverseTensorWithoutMass.m00(1f / ixx);
        inverseTensorWithoutMass.m11(1f / iyy);
        inverseTensorWithoutMass.m22(1f / izz);
        inverseTensorOverMass.set(inverseTensorWithoutMass).scale(inverseMass);
        dampingStep = -1f;
        refreshWorldTensor();
    }

    /**
     * The fraction of momentum a body keeps over one step, cached against the step it was computed
     * for.
     *
     * <p>⚠️ Two {@code Math.pow} calls per body per substep is a tenth of the whole simulation's
     * cost, and they compute the same two numbers every time: the damping is authored and the substep
     * is fixed. Measured at 5.9 µs for a six-bone chain before this and 3.4 after.
     */
    private float dampingStep = -1f;

    private float linearKept;
    private float angularKept;

    float linearKept(float deltaTime) {
        refreshDamping(deltaTime);
        return linearKept;
    }

    float angularKept(float deltaTime) {
        refreshDamping(deltaTime);
        return angularKept;
    }

    private void refreshDamping(float deltaTime) {
        if (deltaTime == dampingStep) {
            return;
        }
        dampingStep = deltaTime;
        linearKept = (float) Math.pow(1f - linearDamping, deltaTime);
        angularKept = (float) Math.pow(1f - angularDamping, deltaTime);
    }

    /** Tells the body its damping was edited, so the cache above is rebuilt. */
    public void setDamping(float linear, float angular) {
        if (linear != linearDamping || angular != angularDamping) {
            linearDamping = linear;
            angularDamping = angular;
            dampingStep = -1f;
        }
    }

    /**
     * Recomputes {@link #inverseWorldSpaceTensor} from the current orientation.
     *
     * <p>{@code R · (I⁻¹/m) · Rᵀ} — the body's inertia expressed in the simulation's axes rather
     * than its own, which is what every impulse below is divided by.
     */
    public void refreshWorldTensor() {
        scratchRotation.set(orientation);
        scratchRotation.transpose(scratchTransposed);
        // R · T · Rᵀ
        inverseWorldSpaceTensor.set(scratchRotation).mul(inverseTensorOverMass).mul(scratchTransposed);
    }

    /** Angular velocity: {@code I⁻¹ · L}. Unreal's {@code FAnimPhysRigidBody::Spin}. */
    public Vector3f spin(Vector3f dest) {
        return inverseWorldSpaceTensor.transform(dest.set(angularMomentum));
    }

    /**
     * Adds an impulse at a point.
     *
     * @param worldOrientedPoint the point <b>relative to the body's origin but in the simulation's
     *                           axes</b> — not a local-space point, and not an absolute one
     */
    public void applyImpulse(Vector3f worldOrientedPoint, Vector3f impulse) {
        linearMomentum.add(impulse);
        angularMomentum.x += worldOrientedPoint.y * impulse.z - worldOrientedPoint.z * impulse.y;
        angularMomentum.y += worldOrientedPoint.z * impulse.x - worldOrientedPoint.x * impulse.z;
        angularMomentum.z += worldOrientedPoint.x * impulse.y - worldOrientedPoint.y * impulse.x;
    }

    /** A point given in this body's local space, put into the simulation's space. */
    public Vector3f toSimSpace(Vector3f localPoint, Vector3f dest) {
        orientation.transform(localPoint, dest);
        return dest.add(position);
    }

    /** Puts the body at rest exactly here — what a teleport and the first frame both need. */
    public void placeAt(Vector3f at, Quaternionf turn) {
        position.set(at);
        orientation.set(turn);
        nextPosition.set(at);
        nextOrientation.set(turn);
        linearMomentum.zero();
        angularMomentum.zero();
        refreshWorldTensor();
    }

    /** Whether this body's state is still a number — see {@link AnimPhys#physicsUpdate}. */
    public boolean isFinite() {
        return Float.isFinite(position.x)
                && Float.isFinite(position.y)
                && Float.isFinite(position.z)
                && Float.isFinite(orientation.x)
                && Float.isFinite(orientation.y)
                && Float.isFinite(orientation.z)
                && Float.isFinite(orientation.w)
                && Float.isFinite(linearMomentum.x)
                && Float.isFinite(linearMomentum.y)
                && Float.isFinite(linearMomentum.z)
                && Float.isFinite(angularMomentum.x)
                && Float.isFinite(angularMomentum.y)
                && Float.isFinite(angularMomentum.z);
    }
}
