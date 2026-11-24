package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Vector3d;

/**
 * Pulls a goal's bone to the goal: the bone is a point on its parent's body, and the body is turned and moved until
 * the point is there.
 *
 * @implNote Unreal's {@code PBIK::FPinConstraint} (PBIKConstraint.cpp:464-517). As there, the move ignores the body's
 *     position stiffness and locks: a goal on a child of a root held in place moves the root.
 */
final class PbikPinConstraint {

    private final PbikSolver solver;
    final int body;
    final int pinBone;

    final Vector3d goalPosition = new Vector3d();
    double alpha = 1.0;
    final Vector3d pinPointLocalToA = new Vector3d();

    private final Vector3d toPinPoint = new Vector3d();
    private final Vector3d correction = new Vector3d();

    PbikPinConstraint(PbikSolver solver, int body, int pinBone) {
        this.solver = solver;
        this.body = body;
        this.pinBone = pinBone;
        updateFromInputs();
        goalPosition.set(solver.bones[pinBone].position);
    }

    void solve(PbikSolverSettings settings) {
        if (alpha <= PbikMath.KINDA_SMALL_NUMBER) {
            return;
        }
        PbikBody b = solver.bodies[body];
        positionCorrection(correction);
        b.applyPushToRotateBody(correction, toPinPoint);
        // after the turn, the rest by moving
        positionCorrection(correction);
        b.position.fma(settings.overRelaxation, correction);
    }

    void setGoal(Vector3d position, double alpha) {
        goalPosition.set(position);
        this.alpha = alpha;
    }

    Vector3d currentPinPoint(Vector3d dest) {
        PbikBody b = solver.bodies[body];
        return PbikMath.rotate(b.rotation, pinPointLocalToA, dest).add(b.position);
    }

    void updateFromInputs() {
        PbikBody b = solver.bodies[body];
        pinPointLocalToA.set(solver.bones[pinBone].position).sub(b.position);
        PbikMath.rotateInverse(b.rotation, pinPointLocalToA, pinPointLocalToA);
    }

    private Vector3d positionCorrection(Vector3d dest) {
        PbikBody b = solver.bodies[body];
        PbikMath.rotate(b.rotation, pinPointLocalToA, toPinPoint);
        return dest.set(goalPosition).sub(b.position).sub(toPinPoint).mul(alpha);
    }
}
