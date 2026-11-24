package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Holds a child body to its parent at the joint between them, and keeps the child's turn about each of its axes
 * within its bone's limits.
 *
 * <p>A joint's angles are measured in a frame that is the parent's rotation now times the child's rotation relative
 * to the parent in the reference pose: about the child's own axes as the reference pose has them, from how the joint
 * is there. So a limit of 0 to 150 is where the joint really is, whatever the pose coming in did to it; an animation
 * that bends a knee past its limit has the solve bend it back.
 *
 * @implNote Unreal's {@code PBIK::FJointConstraint} (PBIKConstraint.h, PBIKConstraint.cpp). Where this departs from
 *     it:
 *     <ul>
 *       <li>The frame: Unreal's is the parent's turn since the pose coming in times the child's reference axes
 *           ({@code ARot * XOrig}, PBIKConstraint.cpp:409-414,433-441), and the child's axes are its turn since the
 *           pose coming in times the same reference axes. That measures how far the solve turned the joint from where
 *           the pose had it, which is the reference pose only when the pose coming in is the reference pose.
 *       <li>A single locked axis is held, as a limit of [0, 0]; and a limited axis whose range is under 2 degrees is
 *           a limit like any other. Unreal treats such a range as locked (:294-297) and a lone locked axis is then
 *           neither a hinge, nor fixed, nor limited (:339-341): it does nothing.
 *       <li>Three locked axes hold the child at {@code parent * referenceLocal}. Unreal compares
 *           {@code A * B.Inverse()} with its value in the pose coming in (:302-307), which keeps the local rotation
 *           only while it commutes with the error; and the error is taken the short way round.
 *       <li>Every angle is the right-hand turn about its axis, as this project's Euler angles are. Unreal negates the
 *           angle about y (:448, and the axis it turns about, :354), which matches its rotator's pitch; here that
 *           would have a preferred angle about y and a limit about y count opposite ways.
 *     </ul>
 */
final class PbikJointConstraint {

    private final PbikSolver solver;
    final int a;
    final int b;

    final Vector3d pinPointLocalToA = new Vector3d();
    final Vector3d pinPointLocalToB = new Vector3d();
    /** The child's rotation relative to the parent's in the reference pose. */
    final Quaterniond referenceLocal = new Quaterniond();

    final Vector3d xa = new Vector3d();
    final Vector3d ya = new Vector3d();
    final Vector3d za = new Vector3d();
    final Vector3d xb = new Vector3d();
    final Vector3d yb = new Vector3d();
    final Vector3d zb = new Vector3d();
    final Vector3d zbProjOnX = new Vector3d();
    final Vector3d zbProjOnY = new Vector3d();
    final Vector3d ybProjOnZ = new Vector3d();
    double angleX;
    double angleY;
    double angleZ;

    private boolean inFinalPass;

    private final Vector3d offsetA = new Vector3d();
    private final Vector3d offsetB = new Vector3d();
    private final Vector3d correction = new Vector3d();
    private final Vector3d direction = new Vector3d();
    private final Vector3d correctA = new Vector3d();
    private final Vector3d correctB = new Vector3d();
    private final Vector3d pinOnA = new Vector3d();
    private final Vector3d pinOnB = new Vector3d();
    private final Vector3d cross = new Vector3d();
    private final Vector3d target = new Vector3d();
    private final Quaterniond frame = new Quaterniond();
    private final Quaterniond delta = new Quaterniond();

    /** Made when the bodies are where the bones were added: in the reference pose. */
    PbikJointConstraint(PbikSolver solver, int a, int b) {
        this.solver = solver;
        this.a = a;
        this.b = b;
        updateFromInputs();
    }

    void solve() {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        if (bodyA.isLockedBySubSolve && bodyB.isLockedBySubSolve) {
            return;
        }
        double w = bodyA.invMass + bodyB.invMass;
        if (Math.abs(w) <= PbikBody.INV_MASS_ZERO) {
            return;
        }
        positionCorrection(correction);
        double c = PbikMath.toDirectionAndLength(correction, direction, PbikMath.SMALL_LENGTH);
        direction.mul(c * (1.0 / w));
        direction.mul(bodyA.invMass, correctA);
        direction.mul(-bodyB.invMass, correctB);

        bodyA.applyPushToRotateBody(correctA, offsetA);
        bodyB.applyPushToRotateBody(correctB, offsetB);

        updateJointLimits();

        bodyA.applyPositionDelta(correctA);
        bodyB.applyPositionDelta(correctB);

        // the small rotations were added into the quaternions
        PbikMath.normalize(bodyA.rotation);
        PbikMath.normalize(bodyB.rotation);
    }

    void removeStretch(double percent) {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        PbikMath.rotate(bodyA.rotation, pinPointLocalToA, pinOnA).add(bodyA.position);
        PbikMath.rotate(bodyB.rotation, pinPointLocalToB, pinOnB).add(bodyB.position);
        pinOnB.sub(pinOnA).mul(percent);
        bodyB.position.sub(pinOnB);
    }

    void finalPass() {
        if (solver.bodies[b].isLockedBySubSolve) {
            return;
        }
        inFinalPass = true;
        updateJointLimits();
        inFinalPass = false;
    }

    void updateFromInputs() {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        Vector3d pinPoint = solver.bones[bodyB.bone].position;
        PbikMath.rotateInverse(bodyA.rotation, pinPointLocalToA.set(pinPoint).sub(bodyA.position), pinPointLocalToA);
        PbikMath.rotateInverse(bodyB.rotation, pinPointLocalToB.set(pinPoint).sub(bodyB.position), pinPointLocalToB);
        // each solve, as the reference pose may have been changed since the last
        PbikMath.conjugateMul(
                solver.bones[bodyA.bone].referenceRotation, solver.bones[bodyB.bone].referenceRotation, referenceLocal);
    }

    /** From the joint as the parent has it to the joint as the child has it; the two offsets are left in fields. */
    private Vector3d positionCorrection(Vector3d dest) {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        PbikMath.rotate(bodyA.rotation, pinPointLocalToA, offsetA);
        PbikMath.rotate(bodyB.rotation, pinPointLocalToB, offsetB);
        return dest.set(bodyB.position).add(offsetB).sub(bodyA.position).sub(offsetA);
    }

    private void applyRotationCorrection(double x, double y, double z, double w) {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        double sa = 1.0 - bodyA.j.rotationStiffness;
        bodyA.applyRotationDelta(x * sa, y * sa, z * sa, w * sa);
        double sb = -1.0 * (1.0 - bodyB.j.rotationStiffness);
        bodyB.applyRotationDelta(x * sb, y * sb, z * sb, w * sb);
    }

    private void updateJointLimits() {
        PbikBoneSettings j = solver.bodies[b].j;
        if (j.isFree()) {
            return;
        }
        // the most at least the least
        j.maxX = j.maxX < j.minX ? j.minX + 1f : j.maxX;
        j.maxY = j.maxY < j.minY ? j.minY + 1f : j.maxY;
        j.maxZ = j.maxZ < j.minZ ? j.minZ + 1f : j.maxZ;

        boolean lockX = j.x == PbikLimitType.LOCKED;
        boolean lockY = j.y == PbikLimitType.LOCKED;
        boolean lockZ = j.z == PbikLimitType.LOCKED;
        if (lockX && lockY && lockZ) {
            holdReferenceRotation();
            return;
        }

        boolean xHinge = !lockX && lockY && lockZ;
        boolean yHinge = lockX && !lockY && lockZ;
        boolean zHinge = lockX && lockY && !lockZ;
        if (xHinge) {
            updateLocalRotateAxes(true, false, false);
            rotateToAlignAxes(xa, xb);
        } else if (yHinge) {
            updateLocalRotateAxes(false, true, false);
            rotateToAlignAxes(ya, yb);
        } else if (zHinge) {
            updateLocalRotateAxes(false, false, true);
            rotateToAlignAxes(za, zb);
        }

        // a locked axis a hinge has not taken care of is a limit of nothing
        boolean hinge = xHinge || yHinge || zHinge;
        boolean limitX = j.x == PbikLimitType.LIMITED || (lockX && !hinge);
        boolean limitY = j.y == PbikLimitType.LIMITED || (lockY && !hinge);
        boolean limitZ = j.z == PbikLimitType.LIMITED || (lockZ && !hinge);
        if (limitX || limitY || limitZ) {
            decomposeRotationAngles();
        }
        if (limitX) {
            rotateWithinLimits(lockX ? 0f : j.minX, lockX ? 0f : j.maxX, angleX, xa, zbProjOnX, za);
        }
        if (limitY) {
            rotateWithinLimits(lockY ? 0f : j.minY, lockY ? 0f : j.maxY, angleY, ya, zbProjOnY, za);
        }
        if (limitZ) {
            rotateWithinLimits(lockZ ? 0f : j.minZ, lockZ ? 0f : j.maxZ, angleZ, za, ybProjOnZ, ya);
        }
    }

    /** All three axes locked: the child is held at the parent times its reference rotation relative to it. */
    private void holdReferenceRotation() {
        PbikBody bodyA = solver.bodies[a];
        PbikBody bodyB = solver.bodies[b];
        // the turn that takes where the child should be to where it is: B * referenceLocal^-1 * A^-1
        PbikMath.mulConjugate(bodyB.rotation, referenceLocal, delta);
        PbikMath.mulConjugate(delta, bodyA.rotation, delta);
        if (delta.w < 0.0) {
            delta.set(-delta.x, -delta.y, -delta.z, -delta.w);
        }
        if (inFinalPass) {
            PbikMath.conjugateMul(delta, bodyB.rotation, bodyB.rotation);
            return;
        }
        applyRotationCorrection(delta.x, delta.y, delta.z, 0.0);
    }

    private void rotateToAlignAxes(Vector3dc axisA, Vector3dc axisB) {
        if (inFinalPass) {
            Quaterniond turn = PbikMath.findBetweenVectors(axisB, axisA, delta);
            Quaterniond rotationB = solver.bodies[b].rotation;
            PbikMath.mul(turn.x, turn.y, turn.z, turn.w, rotationB.x, rotationB.y, rotationB.z, rotationB.w, rotationB);
            return;
        }
        axisA.cross(axisB, cross);
        double magnitude = PbikMath.toDirectionAndLength(cross, direction, PbikMath.SMALL_NUMBER);
        double effectiveInvMass = direction.dot(direction);
        if (effectiveInvMass < PbikMath.KINDA_SMALL_NUMBER) {
            return;
        }
        double deltaLambda = magnitude / effectiveInvMass;
        applyRotationCorrection(direction.x * deltaLambda, direction.y * deltaLambda, direction.z * deltaLambda, 0.0);
    }

    private void rotateWithinLimits(
            float minAngle,
            float maxAngle,
            double currentAngle,
            Vector3dc rotAxis,
            Vector3dc curVec,
            Vector3dc refVec) {
        boolean beyondMin = currentAngle < minAngle;
        boolean beyondMax = currentAngle > maxAngle;
        if (!(beyondMin || beyondMax)) {
            return;
        }
        double targetAngle = beyondMin ? minAngle : maxAngle;
        PbikMath.axisAngle(rotAxis.x(), rotAxis.y(), rotAxis.z(), Math.toRadians(targetAngle), delta);
        PbikMath.rotate(delta, refVec, target);
        rotateToAlignAxes(target, curVec);
    }

    /** The parent's frame for the joint: its rotation now times the child's reference rotation relative to it. */
    Quaterniond limitFrame(Quaterniond dest) {
        Quaterniond rotationA = solver.bodies[a].rotation;
        Quaterniond r = referenceLocal;
        return PbikMath.mul(rotationA.x, rotationA.y, rotationA.z, rotationA.w, r.x, r.y, r.z, r.w, dest);
    }

    private void updateLocalRotateAxes(boolean x, boolean y, boolean z) {
        limitFrame(frame);
        Quaterniond rotationB = solver.bodies[b].rotation;
        if (x) {
            PbikMath.rotate(frame.x, frame.y, frame.z, frame.w, 1.0, 0.0, 0.0, xa);
            PbikMath.rotate(rotationB.x, rotationB.y, rotationB.z, rotationB.w, 1.0, 0.0, 0.0, xb);
        }
        if (y) {
            PbikMath.rotate(frame.x, frame.y, frame.z, frame.w, 0.0, 1.0, 0.0, ya);
            PbikMath.rotate(rotationB.x, rotationB.y, rotationB.z, rotationB.w, 0.0, 1.0, 0.0, yb);
        }
        if (z) {
            PbikMath.rotate(frame.x, frame.y, frame.z, frame.w, 0.0, 0.0, 1.0, za);
            PbikMath.rotate(rotationB.x, rotationB.y, rotationB.z, rotationB.w, 0.0, 0.0, 1.0, zb);
        }
    }

    /** The child's turn about each axis of the frame, in degrees, into {@link #angleX} and the others. */
    void decomposeRotationAngles() {
        updateLocalRotateAxes(true, true, true);
        PbikMath.safeNormal(PbikMath.planeProject(zbProjOnX.set(zb), xa), PbikMath.SMALL_NUMBER);
        PbikMath.safeNormal(PbikMath.planeProject(zbProjOnY.set(zb), ya), PbikMath.SMALL_NUMBER);
        PbikMath.safeNormal(PbikMath.planeProject(ybProjOnZ.set(yb), za), PbikMath.SMALL_NUMBER);
        angleX = signedAngleBetweenNormals(za, zbProjOnX, xa);
        angleY = signedAngleBetweenNormals(za, zbProjOnY, ya);
        angleZ = signedAngleBetweenNormals(ya, ybProjOnZ, za);
    }

    private double signedAngleBetweenNormals(Vector3dc from, Vector3dc to, Vector3dc axis) {
        double angle = Math.toDegrees(PbikMath.acos(from.dot(to)));
        from.cross(to, cross);
        return cross.dot(axis) >= 0.0 ? angle : -angle;
    }
}
