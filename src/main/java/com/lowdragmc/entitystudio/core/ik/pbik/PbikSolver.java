package com.lowdragmc.entitystudio.core.ik.pbik;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3fc;

/**
 * A full body IK solver: any number of goals for bones of one skeleton, reached all at once by bending every bone
 * between them and a root, each within its limits.
 *
 * <p>Each bone between a goal and the root is a rigid body; joints hold every body to its parent's, and each goal
 * pulls its bone towards it. Before the joints are solved the solve gets a head start: the whole skeleton is moved
 * and turned with the root by where the goals are on average ({@link PbikRootBehavior#PRE_PULL}), squashed chains are
 * turned towards their bones' preferred angles, and each goal's chain is turned and moved as a whole towards it. The
 * last iteration puts every limited joint exactly inside its limits.
 *
 * <p>How to use one: {@link #addBone} every bone of the skeleton in its reference pose, parents before children, one
 * of them the root; {@link #addEffector} for each bone that has a goal; {@link #initialize}. Then each frame
 * {@link #setBoneTransform} every bone to the pose coming in, set the goals ({@link #setEffectorGoal}) and the bone
 * settings ({@link #boneSettings}), {@link #solve}, and read the bones back ({@link #boneGlobalTransform}). All in one
 * space; lengths in blocks. Nothing allocates after the first solve.
 *
 * <p>Joint limits are measured from how each joint is in the reference pose: the rotations the bones were added
 * with, or have been given since ({@link #setBoneReferenceRotation}) when the reference pose changed.
 *
 * @implNote A port of Unreal 5.8's {@code FPBIKSolver} (Plugins/Experimental/FullBodyIK/Source/PBIK/
 *     Private/Core/PBIKSolver.cpp), function by function and in its order. Its bones, bodies, effectors and
 *     constraints are objects in arrays here, pointing at each other by index; its constraints are a list of pins (one
 *     for each effector, first) and then joints (one for each body with a parent body), as Unreal's are. Where this
 *     departs from it:
 *     <ul>
 *       <li>Lengths are blocks, not centimetres: the masses and every tolerance that is a length are scaled to match
 *           ({@link PbikBody#MIN_MASS}).
 *       <li>Joint limits are measured against the reference pose, the angle about y the right-hand way like the other
 *           two, a single locked axis and a limited range under 2 degrees are enforced, and three locked axes hold
 *           the reference rotation exactly ({@link PbikJointConstraint}).
 *       <li>Preferred angles and the pre-pull's per-axis rotation alphas are this project's Euler angles (x, y, z,
 *           composed {@code Rx · Ry · Rz}), not rotators.
 *       <li>The bodies are sorted with a stable sort (Unreal's is not, though for up to 16 bodies it happens to be).
 *       <li>Bones are to be added parents first; {@link #initialize} refuses a skeleton that is not, where Unreal's
 *           result is quietly wrong.
 *       <li>{@link #initialize} may be called again after it fails without the children being counted twice.
 *     </ul>
 */
public final class PbikSolver {

    PbikBone[] bones = new PbikBone[0];
    PbikBody[] bodies = new PbikBody[0];
    PbikEffector[] effectors = new PbikEffector[0];
    PbikPinConstraint[] pins = new PbikPinConstraint[0];
    PbikJointConstraint[] joints = new PbikJointConstraint[0];
    private int boneCount;
    private int effectorCount;
    private int solverRoot = -1;
    private boolean hasSubChains;
    private boolean readyToSimulate;

    /** The settings of the solve running now, which the bodies read. */
    PbikSolverSettings settings = new PbikSolverSettings();

    private final Vector3d initialCentroid = new Vector3d();
    private final Vector3d currentCentroid = new Vector3d();
    private final Vector3d scratch = new Vector3d();
    private final Vector3d scratch2 = new Vector3d();
    private final Vector3d dx = new Vector3d();
    private final Vector3d dy = new Vector3d();
    private final Vector3d dz = new Vector3d();
    private final Vector3d omega = new Vector3d();
    private final Vector3d column = new Vector3d();
    private final Vector3d chainStart = new Vector3d();
    private final Vector3d chainVecCurrent = new Vector3d();
    private final Vector3d chainVecNew = new Vector3d();
    private final Vector3d chainDeltaPosition = new Vector3d();
    private final Vector3d newRootPosition = new Vector3d();
    private final Vector3d rootPosition = new Vector3d();
    private final Quaterniond rotationOffset = new Quaterniond();
    private final Quaterniond newRootRotation = new Quaterniond();
    private final Quaterniond rootRotation = new Quaterniond();
    private final Quaterniond chainDeltaRotation = new Quaterniond();
    private final Quaterniond quat = new Quaterniond();
    private final Quaterniond identity = new Quaterniond();

    // ------------------------------------------------------------------------------------------------ set up

    /**
     * Adds a bone in its reference pose, the pose its joint limits are measured from.
     *
     * @param parentIndex  the bone it hangs under, added before it; -1 for none
     * @param position     where it is
     * @param rotation     how it is turned
     * @param isSolverRoot whether it is the root of the solve: the bone the goals' chains end at, and the one that
     *                     stays put or is moved by the pre-pull. Exactly one bone is
     * @return its index
     */
    public int addBone(int parentIndex, Vector3fc position, Quaternionfc rotation, boolean isSolverRoot) {
        PbikBone bone = new PbikBone(parentIndex, isSolverRoot);
        bone.position.set(position.x(), position.y(), position.z());
        setRotation(bone.rotation, rotation);
        bone.referenceRotation.set(bone.rotation);
        if (boneCount == bones.length) {
            bones = Arrays.copyOf(bones, Math.max(8, boneCount * 2));
        }
        bones[boneCount] = bone;
        readyToSimulate = false;
        return boneCount++;
    }

    /**
     * Gives a bone a goal. Several goals may be given one bone.
     *
     * @return the goal's index, for {@link #setEffectorGoal}; -1 for a bone that is not there
     */
    public int addEffector(int boneIndex) {
        if (boneIndex < 0 || boneIndex >= boneCount) {
            return -1;
        }
        PbikEffector effector = new PbikEffector(this, boneIndex);
        if (effectorCount == effectors.length) {
            effectors = Arrays.copyOf(effectors, Math.max(4, effectorCount * 2));
        }
        effectors[effectorCount] = effector;
        bones[boneIndex].effectorIndex = effectorCount;
        readyToSimulate = false;
        return effectorCount++;
    }

    /** Forgets every bone and goal. */
    public void reset() {
        readyToSimulate = false;
        solverRoot = -1;
        Arrays.fill(bones, 0, boneCount, null);
        Arrays.fill(effectors, 0, effectorCount, null);
        boneCount = 0;
        effectorCount = 0;
        bodies = new PbikBody[0];
        pins = new PbikPinConstraint[0];
        joints = new PbikJointConstraint[0];
    }

    public boolean isReadyToSimulate() {
        return readyToSimulate;
    }

    public int boneCount() {
        return boneCount;
    }

    public int effectorCount() {
        return effectorCount;
    }

    /**
     * Works out the bodies, the joints and the goals' chains from the bones and goals added.
     *
     * @return false, and nothing to solve, when there are no bones or no goals, not exactly one root, a parent that is
     *     not a bone added earlier, or a goal on a bone that does not hang under the root
     */
    public boolean initialize() {
        if (readyToSimulate) {
            return true;
        }
        if (!initBones() || !initBodies() || !initConstraints()) {
            return false;
        }
        readyToSimulate = true;
        return true;
    }

    private boolean initBones() {
        if (boneCount == 0 || effectorCount == 0) {
            return false;
        }
        solverRoot = -1;
        int roots = 0;
        for (int i = 0; i < boneCount; i++) {
            bones[i].clearInitialized();
            if (bones[i].isSolverRoot) {
                solverRoot = i;
                roots++;
            }
        }
        if (roots != 1) {
            return false;
        }
        for (int i = 0; i < boneCount; i++) {
            PbikBone bone = bones[i];
            if (bone.parentIndex == -1) {
                continue;
            }
            if (bone.parentIndex < 0 || bone.parentIndex >= i) {
                return false;
            }
            bone.parent = bone.parentIndex;
        }
        for (int i = 0; i < boneCount; i++) {
            PbikBone bone = bones[i];
            if (bone.isSolverRoot) {
                bone.isPartOfSolvedBranch = true;
                continue;
            }
            for (int at = bone.parent; at >= 0; at = bones[at].parent) {
                if (bones[at].isSolverRoot) {
                    bone.isPartOfSolvedBranch = true;
                    break;
                }
            }
        }
        // from each goal up to the root
        for (int e = 0; e < effectorCount; e++) {
            int at = effectors[e].bone;
            bones[at].isSolved = true;
            while (at >= 0) {
                bones[at].isSolved = true;
                if (bones[at].isSolverRoot) {
                    break;
                }
                at = bones[at].parent;
            }
        }
        int[] counts = new int[boneCount];
        for (int i = 0; i < boneCount; i++) {
            if (bones[i].isSolved && bones[i].parent >= 0) {
                counts[bones[i].parent]++;
            }
        }
        for (int i = 0; i < boneCount; i++) {
            bones[i].children = counts[i] == 0 ? PbikBone.NO_CHILDREN : new int[counts[i]];
            counts[i] = 0;
        }
        for (int i = 0; i < boneCount; i++) {
            int parent = bones[i].parent;
            if (bones[i].isSolved && parent >= 0) {
                bones[parent].children[counts[parent]++] = i;
            }
        }
        for (int i = 0; i < boneCount; i++) {
            PbikBone bone = bones[i];
            bone.isSubRoot = bone.children.length > 1 || bone.isSolverRoot || bone.effectorIndex != -1;
        }
        return true;
    }

    private boolean initBodies() {
        PbikBody[] made = new PbikBody[boneCount];
        int count = 0;
        for (int e = 0; e < effectorCount; e++) {
            int next = effectors[e].bone;
            while (true) {
                int bodyBone = bones[next].isSolverRoot ? next : bones[next].parent;
                if (bodyBone < 0) {
                    // the goal is not on or under the root
                    return false;
                }
                boolean known = false;
                for (int b = 0; b < count; b++) {
                    if (made[b].bone == bodyBone) {
                        known = true;
                        break;
                    }
                }
                if (!known) {
                    made[count++] = new PbikBody(this, bodyBone);
                }
                next = bodyBone;
                if (next == solverRoot) {
                    break;
                }
            }
        }
        for (int b = 0; b < count; b++) {
            made[b].initialize(solverRoot);
        }
        // root to leaf by a stable sort, then turned round: leaf to root
        for (int i = 1; i < count; i++) {
            PbikBody body = made[i];
            int at = i - 1;
            while (at >= 0 && made[at].numBonesToRoot > body.numBonesToRoot) {
                made[at + 1] = made[at];
                at--;
            }
            made[at + 1] = body;
        }
        bodies = new PbikBody[count];
        for (int b = 0; b < count; b++) {
            bodies[b] = made[count - 1 - b];
        }
        for (int b = 0; b < count; b++) {
            bones[bodies[b].bone].body = b;
        }
        for (int b = 0; b < count; b++) {
            int parent = bones[bodies[b].bone].parent;
            bodies[b].parentBody = parent < 0 ? -1 : bones[parent].body;
        }
        return true;
    }

    private boolean initConstraints() {
        pins = new PbikPinConstraint[effectorCount];
        for (int e = 0; e < effectorCount; e++) {
            PbikEffector effector = effectors[e];
            PbikBone bone = bones[effector.bone];
            int bodyBone = bone.isSolverRoot ? effector.bone : bone.parent;
            if (bodyBone < 0) {
                return false;
            }
            int body = bones[bodyBone].body;
            pins[e] = new PbikPinConstraint(this, body, effector.bone);
            effector.pin = e;
            bodies[body].effector = e;
            bodies[body].pin = e;
            if (effector.distancesFromEffector.length < boneCount + 1) {
                effector.distancesFromEffector = new double[boneCount + 1];
            }
        }
        int jointCount = 0;
        for (PbikBody body : bodies) {
            if (body.parentBody >= 0) {
                jointCount++;
            }
        }
        joints = new PbikJointConstraint[jointCount];
        int j = 0;
        for (int b = 0; b < bodies.length; b++) {
            if (bodies[b].parentBody >= 0) {
                joints[j++] = new PbikJointConstraint(this, bodies[b].parentBody, b);
            }
        }
        updateEffectorDepths(true);
        return true;
    }

    /** Finds the goals' chains again when a goal's chain depth has changed, or always when told to. */
    private void updateEffectorDepths(boolean force) {
        boolean dirty = false;
        hasSubChains = false;
        for (int e = 0; e < effectorCount; e++) {
            PbikEffector effector = effectors[e];
            if (force || effector.chainDepthInitializedWith != effector.settings.chainDepth) {
                dirty = true;
            }
            if (effector.settings.chainDepth > 0) {
                hasSubChains = true;
            }
        }
        if (!dirty) {
            return;
        }
        for (PbikBody body : bodies) {
            body.isPartOfSubChain = false;
            body.isLockedBySubSolve = false;
        }
        for (int e = 0; e < effectorCount; e++) {
            effectors[e].updateChainStates();
        }
    }

    // ------------------------------------------------------------------------------------- each frame: in

    /** Sets where a bone is in the pose coming in. */
    public void setBoneTransform(int index, Vector3fc position, Quaternionfc rotation, Vector3fc scale) {
        PbikBone bone = bones[checkBone(index)];
        bone.position.set(position.x(), position.y(), position.z());
        setRotation(bone.rotation, rotation);
        bone.scale.set(scale.x(), scale.y(), scale.z());
    }

    /**
     * Normalised again in doubles: a float rotation is of length one to a few parts in ten million, and a joint's
     * angle is read off with an arc cosine, which turns that into a hundredth of a degree near no angle at all.
     */
    private static void setRotation(Quaterniond dest, Quaternionfc rotation) {
        PbikMath.normalize(dest.set(rotation.x(), rotation.y(), rotation.z(), rotation.w()));
    }

    public void setBoneTransform(int index, Trs transform) {
        setBoneTransform(index, transform.translation, transform.rotation, transform.scale);
    }

    /**
     * Changes how a bone is turned in the reference pose, which the limits of its joint, and of the joints of the
     * bones under it, are measured from: for a reference pose that changed after the bones were added. Taken at the
     * next solve.
     */
    public void setBoneReferenceRotation(int index, Quaternionfc rotation) {
        setRotation(bones[checkBone(index)].referenceRotation, rotation);
    }

    /**
     * The settings of a bone, to be changed in place: its stiffness, its limits, its preferred angles. They stay as
     * they are set from one solve to the next. Only after {@link #initialize}.
     *
     * @return null for a bone the solve does not move, which has none: one that is not between a goal and the root
     */
    @Nullable
    public PbikBoneSettings boneSettings(int index) {
        if (!readyToSimulate) {
            return null;
        }
        int body = bones[checkBone(index)].body;
        return body < 0 ? null : bodies[body].j;
    }

    /** Puts every bone's settings back to the defaults: free, not stiff, no preferred angles. */
    public void resetBoneSettings() {
        for (PbikBody body : bodies) {
            body.j.reset();
        }
    }

    /** Sets a goal: where its bone should be, how it should be turned, and how it pulls. */
    public void setEffectorGoal(int index, Vector3fc position, Quaternionfc rotation, PbikEffectorSettings goal) {
        if (index < 0 || index >= effectorCount) {
            throw new IndexOutOfBoundsException(index);
        }
        effectors[index].setGoal(
                position.x(), position.y(), position.z(), rotation.x(), rotation.y(), rotation.z(), rotation.w(), goal);
    }

    // ------------------------------------------------------------------------------------------ the solve

    /** Solves the pose coming in for the goals. Does nothing until {@link #initialize} has succeeded. */
    public void solve(PbikSolverSettings solverSettings) {
        if (!initialize()) {
            return;
        }
        settings = solverSettings;
        for (int i = 0; i < boneCount; i++) {
            bones[i].updateFromInputs(bones);
        }
        for (PbikBody body : bodies) {
            body.updateFromInputs(solverSettings);
        }
        PbikBone root = bones[solverRoot];
        if (solverSettings.rootBehavior == PbikRootBehavior.PIN_TO_INPUT) {
            // the next solve's updateFromInputs gives it back its mass
            bodies[root.body].invMass = 0.0;
        }
        updateEffectorDepths(false);
        for (int e = 0; e < effectorCount; e++) {
            effectors[e].updateFromInputs(root, solverSettings.allowStretch);
        }
        for (PbikPinConstraint pin : pins) {
            pin.updateFromInputs();
        }
        for (PbikJointConstraint joint : joints) {
            joint.updateFromInputs();
        }
        applyRootPrePull(solverSettings);
        applyPreferredAngles();
        applyPullChainAlpha(solverSettings.globalPullChainAlpha);
        solveConstraints(solverSettings);
        updateBonesFromBodies();
    }

    private void updateBonesFromBodies() {
        for (int i = 0; i < boneCount; i++) {
            PbikBone bone = bones[i];
            if (!bone.isPartOfSolvedBranch) {
                continue;
            }
            if (!bone.isSolved && bone.parent >= 0) {
                // carried by its parent
                PbikBone parent = bones[bone.parent];
                PbikMath.rotate(parent.rotation, bone.localPositionFromInput, bone.position)
                        .add(parent.position);
                parent.rotation.mul(bone.localRotationFromInput, bone.rotation);
                continue;
            }
            if (bone.body >= 0) {
                PbikBody body = bodies[bone.body];
                PbikMath.rotate(body.rotation, body.boneLocalPosition, bone.position)
                        .add(body.position);
                bone.rotation.set(body.rotation);
            }
            if (bone.effectorIndex != -1) {
                PbikEffector effector = effectors[bone.effectorIndex];
                // a goal's bone with no body of its own is put back where its parent has it
                if (bone.body < 0) {
                    if (bone.parent >= 0) {
                        PbikBone parent = bones[bone.parent];
                        PbikMath.rotate(parent.rotation, bone.localPositionFromInput, bone.position)
                                .add(parent.position);
                    } else {
                        bone.position.set(effector.positionFinal);
                    }
                }
                if (PbikMath.nearlyEqual(effector.settings.pinRotation, 1f)) {
                    bone.rotation.set(effector.rotationFinal);
                } else {
                    Quaterniond without = quat;
                    if (bone.parent >= 0) {
                        bones[bone.parent].rotation.mul(bone.localRotationFromInput, without);
                    } else {
                        without.set(bone.rotation);
                    }
                    float amount = Math.max(0f, Math.min(effector.settings.pinRotation, 1f));
                    PbikMath.normalize(PbikMath.fastLerp(without, effector.rotationFinal, amount, bone.rotation));
                }
            }
        }
    }

    /**
     * Moves and turns every body with the root by the turn and the move that best take where the goals' bones are to
     * where the goals are.
     */
    private void applyRootPrePull(PbikSolverSettings s) {
        if (s.rootBehavior != PbikRootBehavior.PRE_PULL) {
            return;
        }
        rotationFromDeformedPoints();

        scratch.set(currentCentroid).sub(initialCentroid);
        scratch.mul(s.prePullPositionAlphaX, s.prePullPositionAlphaY, s.prePullPositionAlphaZ);
        scratch.mul(s.prePullPositionAlpha);

        PbikMath.toEulerXyz(rotationOffset, scratch2);
        PbikMath.fromEulerXyz(
                scratch2.x * s.prePullRotationAlphaX,
                scratch2.y * s.prePullRotationAlphaY,
                scratch2.z * s.prePullRotationAlphaZ,
                rotationOffset);
        PbikMath.normalize(PbikMath.fastLerp(identity, rotationOffset, s.prePullRotationAlpha, rotationOffset));

        PbikBody rootBody = bodies[bones[solverRoot].body];
        rootPosition.set(rootBody.position);
        rootRotation.set(rootBody.rotation);
        newRootPosition.set(rootPosition).add(scratch);
        rotationOffset.mul(rootRotation, newRootRotation);
        for (PbikBody body : bodies) {
            // where it is and how it is turned in the root's frame, before and after
            scratch2.set(body.position).sub(rootPosition);
            PbikMath.rotateInverse(rootRotation, scratch2, scratch2);
            PbikMath.conjugateMul(rootRotation, body.rotation, quat);
            PbikMath.rotate(newRootRotation, scratch2, body.position).add(newRootPosition);
            newRootRotation.mul(quat, body.rotation);
        }
    }

    /**
     * The turn that best takes where the goals' bones are (about their middle) to where the goals are (about theirs),
     * into {@link #rotationOffset}, and the two middles into {@link #initialCentroid} and {@link #currentCentroid}.
     *
     * @implNote Unreal's {@code GetRotationFromDeformedPoints}: the polar decomposition of the deformation gradient of
     *     "Meshless Deformations Based on Shape Matching", by the iteration of "A Robust Method to Extract the
     *     Rotational Part of Deformations". The points are read straight off the goals, where Unreal copies them into
     *     two lists first.
     */
    private void rotationFromDeformedPoints() {
        rotationOffset.identity();
        if (effectorCount <= 1) {
            initialCentroid.set(effectors[0].positionOrig);
            currentCentroid.set(effectors[0].positionFinal);
            return;
        }
        initialCentroid.zero();
        currentCentroid.zero();
        for (int e = 0; e < effectorCount; e++) {
            initialCentroid.add(effectors[e].positionOrig);
            currentCentroid.add(effectors[e].positionFinal);
        }
        double inverseCount = 1.0 / effectorCount;
        initialCentroid.mul(inverseCount);
        currentCentroid.mul(inverseCount);

        // the rows of the deformation gradient, the sum of the outer products P Q^T
        dx.zero();
        dy.zero();
        dz.zero();
        for (int e = 0; e < effectorCount; e++) {
            Vector3d p = PbikMath.safeNormal(
                    scratch.set(effectors[e].positionOrig).sub(initialCentroid), PbikMath.SMALL_LENGTH_SQUARED);
            Vector3d q = PbikMath.safeNormal(
                    scratch2.set(effectors[e].positionFinal).sub(currentCentroid), PbikMath.SMALL_LENGTH_SQUARED);
            dx.fma(p.x, q);
            dy.fma(p.y, q);
            dz.fma(p.z, q);
        }

        Quaterniond q = rotationOffset;
        for (int iteration = 0; iteration < 50; iteration++) {
            // the rotation's axes, which are the rows of Unreal's rotation matrix
            omega.zero();
            double dots = 0.0;
            PbikMath.rotate(q.x, q.y, q.z, q.w, 1.0, 0.0, 0.0, column);
            omega.add(column.cross(dx, scratch));
            dots += column.dot(dx);
            PbikMath.rotate(q.x, q.y, q.z, q.w, 0.0, 1.0, 0.0, column);
            omega.add(column.cross(dy, scratch));
            dots += column.dot(dy);
            PbikMath.rotate(q.x, q.y, q.z, q.w, 0.0, 0.0, 1.0, column);
            omega.add(column.cross(dz, scratch));
            dots += column.dot(dz);
            omega.mul(1.0 / (Math.abs(dots) + PbikMath.SMALL_NUMBER));
            double w = omega.length();
            if (w < PbikMath.SMALL_NUMBER) {
                break;
            }
            PbikMath.axisAngle(omega.x / w, omega.y / w, omega.z / w, w, quat);
            quat.mul(q, q);
            PbikMath.normalize(q);
        }
    }

    /** Turns and moves each goal's chain as a whole towards the goal. */
    private void applyPullChainAlpha(float globalPullChainAlpha) {
        if (Math.abs(globalPullChainAlpha) <= PbikMath.SMALL_NUMBER) {
            return;
        }
        for (int e = 0; e < effectorCount; e++) {
            PbikEffector effector = effectors[e];
            if (effector.chainRootBody < 0
                    || effector.distToChainRootAlongBones < PbikMath.SMALL_LENGTH
                    || effector.settings.pullChainAlpha < PbikMath.SMALL_NUMBER) {
                continue;
            }
            PbikBody rootBody = bodies[effector.chainRootBody];
            PbikMath.rotate(rootBody.rotation, rootBody.boneLocalPosition, chainStart)
                    .add(rootBody.position);
            if (rootBody.effector >= 0) {
                // the chain's root is a goal's bone, and moves with it
                PbikEffector rootEffector = effectors[rootBody.effector];
                chainStart.add(rootEffector.positionFinal).sub(rootEffector.positionOrig);
            }
            pins[effector.pin].currentPinPoint(scratch).sub(chainStart);
            double lengthCurrent = PbikMath.toDirectionAndLength(scratch, chainVecCurrent, PbikMath.SMALL_LENGTH);
            scratch.set(effector.positionFinal).sub(chainStart);
            double lengthNew = PbikMath.toDirectionAndLength(scratch, chainVecNew, PbikMath.SMALL_LENGTH);

            PbikMath.findBetweenNormals(chainVecCurrent, chainVecNew, chainDeltaRotation);
            double alpha = effector.settings.pullChainAlpha * effector.settings.strengthAlpha * globalPullChainAlpha;
            PbikMath.normalize(PbikMath.fastLerp(identity, chainDeltaRotation, alpha, chainDeltaRotation));
            chainVecNew.mul((lengthNew - lengthCurrent) * alpha, chainDeltaPosition);

            int at = bones[effector.bone].parent;
            int chainIndex = 0;
            double inverseChainLength = 1.0 / effector.distToChainRootAlongBones;
            while (at >= 0) {
                PbikBody body = bodies[bones[at].body];
                if (!body.isPositionLocked()) {
                    scratch.set(body.position).sub(chainStart);
                    PbikMath.rotate(chainDeltaRotation, scratch, body.position).add(chainStart);
                    double strength = 1.0 - effector.distancesFromEffector[chainIndex] * inverseChainLength;
                    body.position.fma(strength, chainDeltaPosition);
                }
                if (!body.isRotationLocked()) {
                    chainDeltaRotation.mul(body.rotation, body.rotation);
                }
                if (bones[at].body == effector.chainRootBody) {
                    break;
                }
                at = bones[at].parent;
                chainIndex++;
            }
        }
    }

    private void applyPreferredAngles() {
        for (int e = 0; e < effectorCount; e++) {
            effectors[e].applyPreferredAngles();
        }
        // which stretches the joints: taken out, so as not to bias the first iteration
        for (int c = joints.length - 1; c >= 0; c--) {
            joints[c].removeStretch(1.0);
        }
    }

    private void solveConstraints(PbikSolverSettings s) {
        if (hasSubChains && s.subIterations > 0) {
            // the chains first, everything outside them held still
            for (PbikBody body : bodies) {
                body.isLockedBySubSolve = !body.isPartOfSubChain;
            }
            for (int i = 0; i < s.subIterations; i++) {
                constraintPass(s, i, s.subIterations);
            }
            for (PbikBody body : bodies) {
                body.isLockedBySubSolve = false;
            }
        }
        for (int i = 0; i < s.iterations; i++) {
            constraintPass(s, i, s.iterations);
        }
    }

    private void constraintPass(PbikSolverSettings s, int iteration, int iterations) {
        for (PbikPinConstraint pin : pins) {
            pin.solve(s);
        }
        for (PbikJointConstraint joint : joints) {
            joint.solve();
        }
        if (iteration == iterations - 1) {
            // root to leaf, to put every limit exactly
            for (int c = joints.length - 1; c >= 0; c--) {
                joints[c].finalPass();
            }
        }
        if (!s.allowStretch) {
            float stretch = Math.min(1f, (iteration + 1) / (iterations / 2f));
            for (int c = joints.length - 1; c >= 0; c--) {
                joints[c].removeStretch(stretch);
            }
        }
    }

    // --------------------------------------------------------------------------------------- each frame: out

    /** Where a bone is: after a solve, where the solve put it. */
    public Trs boneGlobalTransform(int index, Trs dest) {
        PbikBone bone = bones[checkBone(index)];
        dest.translation.set((float) bone.position.x, (float) bone.position.y, (float) bone.position.z);
        dest.rotation.set(
                (float) bone.rotation.x, (float) bone.rotation.y, (float) bone.rotation.z, (float) bone.rotation.w);
        dest.scale.set((float) bone.scale.x, (float) bone.scale.y, (float) bone.scale.z);
        return dest;
    }

    /**
     * Whether the solve moves a bone itself: one between a goal and the root, or with a goal. The bones hanging off
     * those are carried along as they hang.
     */
    public boolean isBoneSolved(int index) {
        return readyToSimulate && bones[checkBone(index)].isSolved;
    }

    /** How far a bone is from its parent in the pose that came in last. */
    public double boneLength(int index) {
        return bones[checkBone(index)].length;
    }

    // ------------------------------------------------------------------------------------- the joints, to look at

    /** How many joints there are: one for each moved bone that hangs under another moved bone. */
    public int jointCount() {
        return joints.length;
    }

    /** The bone a joint turns: the one below the joint, which the joint is at. */
    public int jointBone(int joint) {
        return bodies[joints[joint].b].bone;
    }

    /** The bone above a joint, whose rotation the joint's frame turns with. */
    public int jointParentBone(int joint) {
        return bodies[joints[joint].a].bone;
    }

    /** The settings of the bone a joint turns. */
    public PbikBoneSettings jointSettings(int joint) {
        return bodies[joints[joint].b].j;
    }

    /**
     * The frame a joint's angles are measured in, as the last solve left it: the parent's rotation times the child's
     * rotation relative to it in the reference pose. Its axes are what the angles about x, y and z are about.
     */
    public Quaterniond jointLimitFrame(int joint, Quaterniond dest) {
        return PbikMath.normalize(joints[joint].limitFrame(dest));
    }

    /**
     * How far a joint is turned about each axis of its frame, in degrees, measured exactly as its limits are: each
     * the right-hand turn about that axis of where the child's own axis lies, projected square to it. About x, of
     * the child's z from the frame's z; about y, of the child's z from the frame's z; about z, of the child's y from
     * the frame's y.
     */
    public Vector3d jointAngles(int joint, Vector3d dest) {
        PbikJointConstraint constraint = joints[joint];
        constraint.decomposeRotationAngles();
        return dest.set(constraint.angleX, constraint.angleY, constraint.angleZ);
    }

    /** Where a bone is, as the last solve left it. */
    public Vector3d bonePosition(int index, Vector3d dest) {
        return dest.set(bones[checkBone(index)].position);
    }

    private int checkBone(int index) {
        if (index < 0 || index >= boneCount) {
            throw new IndexOutOfBoundsException(index);
        }
        return index;
    }
}
