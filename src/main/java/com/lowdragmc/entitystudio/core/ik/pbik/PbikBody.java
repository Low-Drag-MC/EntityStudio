package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The rigid body a solved bone is moved as: it sits at the middle of the bone and the solved bones under it, weighs
 * what those bones are long, and is pushed and turned by the constraints on it.
 *
 * @implNote Unreal's {@code PBIK::FRigidBody} (PBIKBody.h, PBIKBody.cpp). Its mass is scaled for blocks rather than
 *     centimetres (see {@link #MIN_MASS}); its {@code InputPosition} (written, never read) and {@code MaxAngle} (never
 *     used) are not here.
 */
final class PbikBody {

    /**
     * The least a body weighs, in blocks. Unreal's inverse mass is {@code 1 / max(0.5, mass * multiplier * 100)} with
     * the mass in centimetres; a turn it gives is that times a length squared, which comes out the same in blocks (a
     * hundredth of a centimetre squared over a hundredth of the mass) when the mass is in blocks and not scaled, and
     * the least mass is 0.5 / 100 / 100.
     */
    static final double MIN_MASS = 5e-5;
    /**
     * What an inverse mass counts as none below: Unreal's {@code SMALL_NUMBER}, times the 10000 our inverse masses are
     * larger by (see {@link #MIN_MASS}).
     */
    static final double INV_MASS_ZERO = 1e-4;

    private final PbikSolver solver;
    final int bone;
    final PbikBoneSettings j = new PbikBoneSettings();
    int pin = -1;
    int effector = -1;

    final Vector3d position = new Vector3d();
    final Quaterniond rotation = new Quaterniond();
    /** The bone's rotation in the pose coming in. */
    final Quaterniond initialRotation = new Quaterniond();

    final Vector3d boneLocalPosition = new Vector3d();
    double invMass;
    double mass;
    boolean isLockedBySubSolve;
    boolean isPartOfSubChain;
    int numBonesToRoot;
    /** The body of the bone's parent, or -1. */
    int parentBody = -1;

    private final Vector3d omega = new Vector3d();

    PbikBody(PbikSolver solver, int bone) {
        this.solver = solver;
        this.bone = bone;
    }

    void initialize(int solverRoot) {
        updateTransformAndMassFromBones();
        numBonesToRoot = 0;
        PbikBone[] bones = solver.bones;
        int at = bone;
        while (at >= 0 && at != solverRoot) {
            numBonesToRoot++;
            at = bones[at].parent;
        }
    }

    void updateFromInputs(PbikSolverSettings settings) {
        updateTransformAndMassFromBones();
        invMass = 1.0 / Math.max(MIN_MASS, mass * settings.massMultiplier);
    }

    void updateTransformAndMassFromBones() {
        PbikBone b = solver.bones[bone];
        Vector3d centroid = position.set(b.position);
        mass = 0.0;
        int[] children = b.children;
        for (int i = 0; i < children.length; i++) {
            Vector3d child = solver.bones[children[i]].position;
            centroid.add(child);
            mass += b.position.distance(child);
        }
        centroid.mul(1.0 / (children.length + 1.0));
        rotation.set(b.rotation);
        initialRotation.set(b.rotation);
        boneLocalPosition.set(b.position).sub(centroid);
        PbikMath.rotateInverse(b.rotation, boneLocalPosition, boneLocalPosition);
    }

    boolean isPositionLocked() {
        return isLockedBySubSolve || invMass <= INV_MASS_ZERO || PbikMath.nearlyEqual(j.positionStiffness, 1f);
    }

    boolean isRotationLocked() {
        return isLockedBySubSolve || invMass <= INV_MASS_ZERO || PbikMath.nearlyEqual(j.rotationStiffness, 1f);
    }

    void applyPushToRotateBody(Vector3dc push, Vector3dc offset) {
        if (isRotationLocked()) {
            return;
        }
        // equation 8 in "Detailed Rigid Body Simulation with XPBD"
        double lambda = invMass * (1.0 - j.rotationStiffness) * solver.settings.overRelaxation;
        offset.cross(push, omega).mul(lambda);
        applyRotationDelta(omega.x, omega.y, omega.z, 0.0);
    }

    void applyPositionDelta(Vector3dc delta) {
        if (isPositionLocked()) {
            return;
        }
        double scale = (1.0 - j.positionStiffness) * solver.settings.overRelaxation;
        position.add(delta.x() * scale, delta.y() * scale, delta.z() * scale);
    }

    /** Turns the body by the small rotation {@code (x, y, z, w)}, no more than the most a step may. */
    void applyRotationDelta(double x, double y, double z, double w) {
        if (isRotationLocked()) {
            return;
        }
        double maxPhi = Math.toRadians(solver.settings.maxAngle);
        double phi = Math.sqrt(x * x + y * y + z * z + w * w);
        if (phi > maxPhi) {
            double scale = maxPhi / phi;
            x *= scale;
            y *= scale;
            z *= scale;
            w *= scale;
        }
        Quaterniond r = rotation;
        // rotation += (delta * rotation) / 2
        double rx = w * r.x + x * r.w + y * r.z - z * r.y;
        double ry = w * r.y - x * r.z + y * r.w + z * r.x;
        double rz = w * r.z + x * r.y - y * r.x + z * r.w;
        double rw = w * r.w - x * r.x - y * r.y - z * r.z;
        r.set(r.x + rx * 0.5, r.y + ry * 0.5, r.z + rz * 0.5, r.w + rw * 0.5);
    }
}
