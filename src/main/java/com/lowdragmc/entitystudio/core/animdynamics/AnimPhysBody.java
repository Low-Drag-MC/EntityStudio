package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One rigid body of a physics-bone chain — Unreal's {@code FAnimPhysRigidBody}. Not a physics-engine body: it lives in
 * the small solver of {@link AnimPhys}, inside the animation frame, in the rig's own space, and never meets the world's
 * collision. That is Unreal's arrangement, not an economy (see {@link AnimPhys} for why ragdolls are a different
 * feature).
 *
 * <p>Allocation-free after construction: this runs per body per substep on every character on screen, inside the
 * frame, so every vector it needs is a field, every operation writes into a destination, and nothing in
 * {@link AnimPhys#physicsUpdate} allocates. A {@code new Vector3f()} in the step loop is a garbage collection every few
 * seconds during combat.
 *
 * <p>Blocks and seconds, in the rig's model space; Unreal's centimetre defaults do not transfer (980 gravity there is
 * 9.8 here, a box extent of 10 is 0.1).
 */
public final class AnimPhysBody {

    /** Where the body is, in the simulation's space. */
    public final Vector3f position = new Vector3f();
    /** How it is turned, in the simulation's space. */
    public final Quaternionf orientation = new Quaternionf();

    public final Vector3f linearMomentum = new Vector3f();
    public final Vector3f angularMomentum = new Vector3f();

    /**
     * One by default, whatever the body's size; Unreal's comment: "Masses originally were always 1 regardless of Scale
     * or BodyShape Bounds". What a chain looks like is decided by the damping, the cone limit and the gravity scale;
     * making mass follow the box would only mean every author who resized a body also had to re-tune its damping.
     */
    public float mass = 1f;

    public float inverseMass = 1f;

    /** The box's inverse inertia tensor without mass — diagonal, computed once from the extents. */
    public final Matrix3f inverseTensorWithoutMass = new Matrix3f();
    /**
     * The same divided by the mass, which is what every use of it wants. Kept rather than recomputed: the Runge-Kutta
     * orientation step reaches for it four times per body per substep, and {@code set().scale()} each time was
     * measurable.
     */
    public final Matrix3f inverseTensorOverMass = new Matrix3f();
    /** {@code R · (I⁻¹/m) · Rᵀ}, refreshed whenever the orientation changes. */
    public final Matrix3f inverseWorldSpaceTensor = new Matrix3f();

    /** Where the integrator says the body is going, before {@link AnimPhys#updatePose} commits it. */
    public final Vector3f nextPosition = new Vector3f();

    public final Quaternionf nextOrientation = new Quaternionf();

    /**
     * Fraction of momentum lost per second, {@code 1} being critically damped. Unreal's defaults,
     * {@code AnimPhysicsConstants::LinearDamping} and {@code AngularDamping}, are both {@code 0.7}.
     */
    public float linearDamping = 0.7f;

    public float angularDamping = 0.7f;

    /** How much of the simulation's gravity this body feels. */
    public float gravityScale = 1f;

    /**
     * The wind's push on this body this frame, a force in the simulation's space, set by the frame's measurement while
     * the chain feels the wind — Unreal's {@code bWindEnabled} and {@code FAnimPhysWindData}, already multiplied out.
     */
    public boolean windEnabled;

    public final Vector3f wind = new Vector3f();

    /**
     * The radius used against a sphere or plane limit, or {@code 0} to treat the body as a point. Unreal's
     * {@code AnimPhysCollisionType}: {@code CoM} is this at zero, and the sphere modes derive it from the box. A plain
     * radius because the modes are ways to fill in one number.
     */
    public float collisionRadius;

    /**
     * Half the body's box, as {@link #setBox} was given it — the shape the inertia came from. Kept for the editor to
     * draw: Unreal's viewport outlines every body of the chain with its own box
     * ({@code FAnimPhysShape::MakeBox(BoxExtents)}), the only way an author can see what {@code Box Extents} did. The
     * solver never reads it back.
     */
    public final Vector3f halfExtents = new Vector3f();

    // scratch, so the step allocates nothing
    private final Matrix3f scratchRotation = new Matrix3f();
    private final Matrix3f scratchTransposed = new Matrix3f();

    /**
     * Sizes the body as a box, from half-extents, and derives its inertia analytically. Unreal builds a real
     * eight-vertex hull and integrates its volume ({@code FAnimPhysShape::MakeBox} → {@code CalculateVolumeAndCoM}),
     * which for a box gives exactly the closed form below: the same answer, none of the mesh.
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
     * The fraction of momentum a body keeps over one step, cached against the step it was computed for. Two
     * {@code Math.pow} calls per body per substep were a tenth of the whole simulation's cost, computing the same two
     * numbers every time (the damping is authored, the substep fixed): 5.9 µs for a six-bone chain before the cache,
     * 3.4 after.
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
     * Recomputes {@link #inverseWorldSpaceTensor} from the current orientation: {@code R · (I⁻¹/m) · Rᵀ}, the body's
     * inertia in the simulation's axes rather than its own, which is what every impulse below is divided by.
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
     * @param worldOrientedPoint the point relative to the body's origin but in the simulation's axes — not a
     *                           local-space point, and not an absolute one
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

    /**
     * Moved and turned along with a jump of the space it hangs in, its momentum kept — what a teleport needs.
     *
     * @param move the jump, in the simulation's space
     * @param turn the jump's turn
     */
    public void carry(Matrix4f move, Quaternionf turn) {
        move.transformPosition(position);
        turn.mul(orientation, orientation).normalize();
        nextPosition.set(position);
        nextOrientation.set(orientation);
        refreshWorldTensor();
    }

    /** Whether this body's state is still finite; {@link AnimDynamicsChain#step} resets a chain whose root's is not. */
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
