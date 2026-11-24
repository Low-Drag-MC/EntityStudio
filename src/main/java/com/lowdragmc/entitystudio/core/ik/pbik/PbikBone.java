package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * One bone of the skeleton the solver was given: where it is in the pose coming in and, after a solve, where the
 * solve put it. A bone between a goal and the root is moved by the rigid body made for it; one hanging off those is
 * carried along.
 *
 * @implNote Unreal's {@code PBIK::FBone} (PBIKBody.h, PBIKBody.cpp), its pointers indices into the solver's arrays.
 *     Its {@code LocalRotationInitial} is written once and read by nothing, and is not here.
 */
final class PbikBone {

    static final int[] NO_CHILDREN = new int[0];

    /** As added: -1 for none. */
    final int parentIndex;

    final boolean isSolverRoot;

    final Vector3d position = new Vector3d();
    final Quaterniond rotation = new Quaterniond();
    /** How it is turned in the reference pose, which its joint's limits are measured from. */
    final Quaterniond referenceRotation = new Quaterniond();
    /** Carried through, never changed. */
    final Vector3d scale = new Vector3d(1.0, 1.0, 1.0);

    final Vector3d localPositionFromInput = new Vector3d();
    final Quaterniond localRotationFromInput = new Quaterniond();

    // set up by initialize()
    int body = -1;
    int parent = -1;
    /** The solved bones that hang under this one. */
    int[] children = NO_CHILDREN;

    int effectorIndex = -1;
    boolean isSolved;
    boolean isSubRoot;
    boolean isPartOfSolvedBranch;
    /** How far it is from its parent in the pose coming in. */
    double length;

    PbikBone(int parentIndex, boolean isSolverRoot) {
        this.parentIndex = parentIndex;
        this.isSolverRoot = isSolverRoot;
    }

    /** Back to how it was added: nothing about it worked out. */
    void clearInitialized() {
        body = -1;
        parent = -1;
        children = NO_CHILDREN;
        isSolved = false;
        isSubRoot = false;
        isPartOfSolvedBranch = false;
        length = 0.0;
    }

    /** Where it is relative to its parent in the pose coming in: what it is carried by when it is not solved. */
    void updateFromInputs(PbikBone[] bones) {
        if (!isPartOfSolvedBranch || parent < 0) {
            return;
        }
        PbikBone p = bones[parent];
        localPositionFromInput.set(position).sub(p.position);
        PbikMath.rotateInverse(p.rotation, localPositionFromInput, localPositionFromInput);
        PbikMath.conjugateMul(p.rotation, rotation, localRotationFromInput);
        length = localPositionFromInput.length();
    }
}
