package com.lowdragmc.entitystudio.core.ik.pbik;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * A goal for one bone: where it should be and how it should be turned, and the chain of bones above it that is
 * worked on with it.
 *
 * @implNote Unreal's {@code PBIK::FEffector} (PBIKSolver.h:195, PBIKSolver.cpp:13-218). Its distances along the
 *     chain are kept in an array as long as the skeleton, made once, where Unreal refills a list each frame; its
 *     place in the pose coming in starts at the bone's reference place, where Unreal's starts unset and is read
 *     before it is set by a goal whose chain ends at an effector listed after it.
 */
final class PbikEffector {

    private final PbikSolver solver;
    final int bone;
    int pin = -1;

    final Vector3d positionFinal = new Vector3d();
    final Quaterniond rotationFinal = new Quaterniond();
    final Vector3d positionOrig = new Vector3d();
    final Quaterniond rotationOrig = new Quaterniond();
    final Vector3d positionGoal = new Vector3d();
    final Quaterniond rotationGoal = new Quaterniond();
    final PbikEffectorSettings settings = new PbikEffectorSettings();

    int chainRootBody = -1;
    int chainDepthInitializedWith = -1;
    double distToChainRootInInputPose;
    /** From this bone up the chain: how far along the bones each is from this one. */
    double[] distancesFromEffector = new double[0];

    int distanceCount;
    double distToChainRootAlongBones;

    private final Vector3d scratch = new Vector3d();
    private final Quaterniond currentLocal = new Quaterniond();
    private final Quaterniond initialLocal = new Quaterniond();
    private final Vector3d angles = new Vector3d();

    PbikEffector(PbikSolver solver, int bone) {
        this.solver = solver;
        this.bone = bone;
        PbikBone b = solver.bones[bone];
        positionGoal.set(b.position);
        rotationGoal.set(b.rotation);
        positionOrig.set(b.position);
        rotationOrig.set(b.rotation);
        positionFinal.set(b.position);
        rotationFinal.set(b.rotation);
    }

    void setGoal(double x, double y, double z, double qx, double qy, double qz, double qw, PbikEffectorSettings in) {
        settings.set(in);
        positionGoal.set(x, y, z);
        rotationGoal.set(qx, qy, qz, qw);
    }

    /** Finds where this goal's chain ends. To be done once the bodies are made. */
    void updateChainStates() {
        PbikBone[] bones = solver.bones;
        chainRootBody = -1;
        int maxDepth = settings.chainDepth;
        int parent = bones[bone].parent;
        int child = bone;
        int depth = 1;
        while (parent >= 0) {
            PbikBone p = bones[parent];
            if (!p.isSolved) {
                // only for a goal on the solver's root
                break;
            }
            boolean atAnyRoot = p.isSubRoot || p.isSolverRoot;
            boolean atChainRoot = maxDepth > 0 ? depth > maxDepth || atAnyRoot : atAnyRoot;
            if (atChainRoot) {
                chainRootBody = bones[child].body;
                break;
            }
            solver.bodies[p.body].isPartOfSubChain = true;
            depth++;
            child = parent;
            parent = p.parent;
        }
        chainDepthInitializedWith = settings.chainDepth;
    }

    void updateFromInputs(PbikBone solverRoot, boolean allowStretch) {
        PbikBone b = solver.bones[bone];
        positionOrig.set(b.position);
        rotationOrig.set(b.rotation);

        positionOrig.lerp(positionGoal, settings.positionAlpha, positionFinal);
        PbikMath.slerp(rotationOrig, rotationGoal, settings.rotationAlpha, rotationFinal);

        // with the root held, a goal further than the bones reach would pull the solve apart
        if (solver.bodies[solverRoot.body].invMass <= PbikBody.INV_MASS_ZERO && !allowStretch) {
            double reach = distanceToSolveRootAlongBones();
            PbikMath.clampToMaxSize(positionFinal.sub(solverRoot.position), reach)
                    .add(solverRoot.position);
        }

        solver.pins[pin].setGoal(positionFinal, settings.strengthAlpha);

        distToChainRootInInputPose = distanceToChainRoot();

        if (chainRootBody >= 0) {
            distanceCount = 0;
            distToChainRootAlongBones = 0.0;
            int at = bone;
            while (true) {
                distancesFromEffector[distanceCount++] = distToChainRootAlongBones;
                if (at < 0 || solver.bones[at].body == chainRootBody) {
                    break;
                }
                distToChainRootAlongBones += solver.bones[at].length;
                at = solver.bones[at].parent;
            }
        }
    }

    /** From this bone to the bone its chain ends at, straight. */
    double distanceToChainRoot() {
        if (chainRootBody < 0) {
            return 0.0;
        }
        PbikBody root = solver.bodies[chainRootBody];
        Vector3d rootAt = root.effector >= 0 ? solver.effectors[root.effector].positionOrig : root.position;
        return rootAt.distance(solver.bones[bone].position);
    }

    /** From this bone to the solver's root, along the bones. */
    double distanceToSolveRootAlongBones() {
        PbikBone[] bones = solver.bones;
        int at = bone;
        double total = 0.0;
        while (!bones[at].isSolverRoot) {
            total += bones[at].length;
            at = bones[at].parent;
        }
        return total;
    }

    /**
     * Turns the bodies of the chain towards their preferred angles, as far as the chain is squashed: a goal brought
     * nearer the chain's root than the pose has it bends the chain the way its bones prefer.
     */
    void applyPreferredAngles() {
        if (chainRootBody < 0) {
            return;
        }
        if (distToChainRootInInputPose <= PbikMath.SMALL_LENGTH) {
            return;
        }
        PbikBody chainRoot = solver.bodies[chainRootBody];
        Vector3d rootAt =
                chainRoot.effector >= 0 ? solver.effectors[chainRoot.effector].positionFinal : chainRoot.position;
        double distToSubRootCurrent = rootAt.distance(positionFinal);
        if (distToSubRootCurrent >= distToChainRootInInputPose) {
            // stretched
            return;
        }
        double squash = (distToChainRootInInputPose - distToSubRootCurrent) / distToChainRootInInputPose;
        // circular ease out
        squash = Math.sqrt(1.0 - (squash - 1.0) * (squash - 1.0));
        if (Math.abs(squash) <= PbikMath.SMALL_NUMBER) {
            return;
        }

        PbikBone[] bones = solver.bones;
        int parent = bones[bone].parent;
        while (parent >= 0 && bones[parent].isSolved) {
            PbikBody body = solver.bodies[bones[parent].body];
            PbikBoneSettings j = body.j;
            if (j.usePreferredAngles) {
                if (body.parentBody >= 0) {
                    PbikBody p = solver.bodies[body.parentBody];
                    PbikMath.conjugateMul(p.rotation, body.rotation, currentLocal);
                    PbikMath.conjugateMul(p.initialRotation, body.initialRotation, initialLocal);
                } else {
                    currentLocal.set(body.rotation);
                    initialLocal.set(body.initialRotation);
                }
                // the offset from the pose coming in, as angles
                PbikMath.mulConjugate(currentLocal, initialLocal, currentLocal);
                PbikMath.toEulerXyz(currentLocal, angles);
                double dx = deltaAngle(j.preferredX * squash, angles.x);
                double dy = deltaAngle(j.preferredY * squash, angles.y);
                double dz = deltaAngle(j.preferredZ * squash, angles.z);
                PbikMath.fromEulerXyz(dx, dy, dz, currentLocal);
                body.rotation.mul(currentLocal);
                PbikMath.normalize(body.rotation);
            }
            if (parent == chainRoot.bone) {
                return;
            }
            parent = bones[parent].parent;
        }
    }

    /** How much further to turn to a preferred angle: none when it is unset or the bone is bent past it already. */
    private static double deltaAngle(double preferred, double input) {
        if (Math.abs(preferred) <= PbikMath.SMALL_NUMBER) {
            return 0.0;
        }
        if (Math.abs(preferred) > Math.abs(input)) {
            return preferred - input;
        }
        return 0.0;
    }
}
