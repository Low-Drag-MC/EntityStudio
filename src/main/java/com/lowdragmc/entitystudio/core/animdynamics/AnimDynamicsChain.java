package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One simulated bone chain (a braid, a tail, a strand of a cape) or one body on one bone — Unreal's
 * {@code FAnimNode_AnimDynamics}: one rigid body per bone from a bound bone down to a chain end, each joined to the one
 * above by the joint its {@link AnimPhysBodyDefinition} describes and limited to a cone or a per-axis range. The root
 * is joined to wherever the animation put its bone, which makes the chain follow the character while lagging behind
 * it.
 *
 * <p>{@link #step} advances the solver at a fixed rate however long the frame was, and {@link #writeLocal} puts the
 * result back as local transforms, which is what a graph node hands on. Both run on the worker thread inside pose
 * evaluation and touch nothing outside: where the rig is and how fast it turns are measured on the game thread and
 * handed over; the shapes it must miss come from the pose being evaluated ({@link AnimDynamicsColliders}).
 *
 * <p>Everything here is in one space, that of the pose it is handed. {@link AnimDynamicsSim} decides which (the rig's,
 * a bone's, the world's: {@link AnimPhysSimSpaceType}) and hands the pose over already expressed in it; the chain never
 * knows.
 */
public final class AnimDynamicsChain {

    /**
     * A ceiling on catching up, in substeps. A frame that took a second (a chunk load, a window drag) would otherwise
     * ask for sixty at once, which costs more than the stall did and can make the chain overshoot wildly. Unreal clamps
     * the same way and keeps the remainder as debt, so a steady 50 fps still averages out to the right amount of
     * simulation.
     */
    private static final int MAX_SUBSTEPS = 4;
    /** How much unspent time may be carried, in substeps. Unreal's {@code MaxTimeDebt} is five. */
    private static final int MAX_DEBT_STEPS = 5;
    /** The definition a bone gets when the node has none for it and none to copy. */
    private static final AnimPhysBodyDefinition DEFAULT_DEFINITION = new AnimPhysBodyDefinition();

    private AnimPhysBody[] bodies = new AnimPhysBody[0];
    private AnimPhysBodyDefinition[] definitions = new AnimPhysBodyDefinition[0];
    private int[] joints = new int[0];
    /** Body centre relative to its bone, in the bone's own axes. */
    private Vector3f[] jointOffsets = new Vector3f[0];
    /** Down the bone, in the bone's own axes — the body's side of the cone limit. */
    private Vector3f[] forwards = new Vector3f[0];
    /**
     * Where the animation has each bone this frame: its rotation, the direction down it, and where that puts the
     * body's centre. Rewritten every step from the incoming pose, which keeps a chain following a walk cycle instead of
     * wandering away from it; see {@code buildLimits}.
     */
    private Quaternionf[] animatedRotations = new Quaternionf[0];

    private Vector3f[] animatedForwards = new Vector3f[0];
    private Vector3f[] animatedCentres = new Vector3f[0];
    /** The bone's origin in the previous body's axes, so the chain link has both ends. */
    private Vector3f[] parentAnchors = new Vector3f[0];
    /** The joint's own scale, kept out of the simulation and put back on the way out. */
    private float[] jointScales = new float[0];
    /** How long each bone is, in model units — the box is fitted to it and a tip inherits it. */
    private float[] lengths = new float[0];

    private int bodyCount;

    private final AnimPhysLimits limits = new AnimPhysLimits();
    private final AnimPhys.Scratch scratch = new AnimPhys.Scratch();
    private float timeDebt;
    private boolean built;

    // scratch for the frame — nothing here allocates once the chain is built
    private final Vector3f anchorPosition = new Vector3f();
    private final Quaternionf anchorRotation = new Quaternionf();
    private final Vector3f scratchA = new Vector3f();
    private final Vector3f scratchB = new Vector3f();
    private final Vector3f scratchC = new Vector3f();
    private final Vector3f scratchAxis = new Vector3f();
    private final Vector3f scratchExtents = new Vector3f();
    private final Quaternionf scratchQ = new Quaternionf();
    private final Matrix4f scratchMatrix = new Matrix4f();
    private boolean[] touched = new boolean[0];

    public boolean isBuilt() {
        return built;
    }

    public int bodyCount() {
        return bodyCount;
    }

    /** The skeleton joint this body drives — for tests and for the editor's gizmo. */
    public int jointOf(int body) {
        return joints[body];
    }

    public AnimPhysBody body(int index) {
        return bodies[index];
    }

    /** The definition this body was built from — for tests. */
    public AnimPhysBodyDefinition definition(int index) {
        return definitions[index];
    }

    /**
     * Where the joint this body hangs off is, in the simulation's space: the body's centre less its offset arm, which
     * is also where the link above it ends. For the gizmo (Unreal draws the same line from every live body,
     * {@code LocalPinOffset} in {@code FAnimDynamicsEditMode::Render}); it is the position {@link #writeLocal} writes
     * back to the bone, so a picture drawn from it is what the pose will say.
     */
    public Vector3f jointAnchor(int index, Vector3f dest) {
        bodies[index].orientation.transform(jointOffsets[index], dest);
        return dest.negate().add(bodies[index].position);
    }

    /**
     * Works out which bones the chain is, builds a body for each, and puts them where the animation
     * currently has them.
     *
     * @param rootBone    the bound bone; the first bone that is simulated
     * @param tipBone     the chain end, or empty to follow first children down to a leaf
     * @param chain       whether to run down to the tip at all — off, the bound bone is the whole chain
     * @param definitions per-body setup, already in the pose's units; a bone finds its row by name,
     *                    falls back to the first row, then to the defaults
     * @return whether a chain of at least one bone was found
     */
    public boolean build(
            Skeleton skeleton,
            ModelPose animated,
            String rootBone,
            String tipBone,
            boolean chain,
            AnimDynamicsSettings settings,
            List<AnimPhysBodyDefinition> definitions) {
        built = false;
        bodyCount = 0;
        int[] run = chainJoints(skeleton, rootBone, tipBone, chain);
        if (run == null || run.length == 0) {
            return false;
        }
        ensureCapacity(run.length, skeleton.jointCount());
        bodyCount = run.length;
        System.arraycopy(run, 0, joints, 0, run.length);

        for (int i = 0; i < bodyCount; i++) {
            int joint = joints[i];
            AnimPhysBodyDefinition definition =
                    definitionFor(definitions, skeleton.joint(joint).name());
            this.definitions[i] = definition;
            Matrix4f model = animated.matrix(joint);
            jointScales[i] = uniformScale(model);
            model.getTranslation(scratchA);
            rotationOf(model, scratchQ);

            int child = i + 1 < bodyCount ? joints[i + 1] : firstChild(skeleton, joint);
            float length = 0f;
            if (child >= 0) {
                animated.matrix(child).getTranslation(scratchB);
                scratchB.sub(scratchA);
                length = scratchB.length();
            }
            if (length < 1.0E-5f) {
                // A tip bone with nothing under it, which is most tips: no direction to read off the rig, so
                // the link above lends its direction and length; a one-bone chain has neither and falls back
                // to the bone's own +Y.
                if (i > 0) {
                    forwards[i].set(forwards[i - 1]);
                    length = lengths[i - 1];
                } else {
                    forwards[i].set(0f, 1f, 0f);
                }
                length = Math.max(length, definition.sphereCollisionRadius * 2f);
            } else {
                // the direction to the child, expressed in this bone's own axes
                scratchQ.transformInverse(scratchB, forwards[i]).normalize();
            }
            lengths[i] = length;
            float half = length * 0.5f;

            // ---- where the body sits on the bone: authored, or half a bone down ----
            if (definition.fitsOffset()) {
                jointOffsets[i].set(forwards[i]).mul(half);
            } else {
                jointOffsets[i].set(definition.localJointOffset);
            }
            // ---- the box the inertia comes from: authored, or fitted to the bone ----
            AnimPhysBody body = bodies[i];
            float t = Math.max(definition.sphereCollisionRadius, 1.0E-3f);
            if (definition.fitsBox()) {
                // The long axis is however the rig runs, which differs per exporter, so projecting the
                // forward direction onto each axis is what makes one radius work on any rig.
                scratchExtents.set(
                        t + Math.abs(forwards[i].x) * Math.max(0f, half - t),
                        t + Math.abs(forwards[i].y) * Math.max(0f, half - t),
                        t + Math.abs(forwards[i].z) * Math.max(0f, half - t));
                body.setBox(scratchExtents.x, scratchExtents.y, scratchExtents.z, 1f);
                scratchExtents.mul(2f); // full widths, for the collision types that read them
            } else {
                scratchExtents.set(definition.boxExtents);
                body.setBox(
                        Math.max(1.0E-3f, Math.abs(scratchExtents.x) * 0.5f),
                        Math.max(1.0E-3f, Math.abs(scratchExtents.y) * 0.5f),
                        Math.max(1.0E-3f, Math.abs(scratchExtents.z) * 0.5f),
                        1f);
            }
            body.collisionRadius = definition.collisionType.radius(scratchExtents, definition.sphereCollisionRadius);
            body.setDamping(settings.linearDamping, settings.angularDamping);
            body.gravityScale = settings.gravityScale;

            scratchQ.transform(jointOffsets[i], scratchC);
            body.placeAt(scratchC.add(scratchA), scratchQ);
        }
        // where each bone's origin sits in the body above it — fixed for the life of the chain
        for (int i = 1; i < bodyCount; i++) {
            animated.matrix(joints[i]).getTranslation(scratchA);
            scratchA.sub(bodies[i - 1].position);
            bodies[i - 1].orientation.transformInverse(scratchA, parentAnchors[i]);
        }
        timeDebt = 0f;
        built = true;
        return true;
    }

    /**
     * The row for a bone: its own, else the first row as a prototype (Unreal copies the first row
     * onto every bone that joins a chain), else the defaults.
     */
    private static AnimPhysBodyDefinition definitionFor(List<AnimPhysBodyDefinition> definitions, String bone) {
        for (int i = 0; i < definitions.size(); i++) {
            if (bone.equals(definitions.get(i).boundBone.name())) {
                return definitions.get(i);
            }
        }
        return definitions.isEmpty() ? DEFAULT_DEFINITION : definitions.get(0);
    }

    /**
     * Which joints the chain is, root first: the bound bone alone when {@code chain} is off, else every bone from it
     * down to the chain end (or, with no chain end, down first children to a leaf). Null when the rig has no such root
     * or the tip is not under it.
     *
     * <p>Public because the editor keeps one body definition per bone of the chain, as Unreal's
     * {@code UpdateChainPhysicsBodyDefinitions} does, and has to agree with the solver about which bones those are.
     */
    public static int[] chainJoints(Skeleton skeleton, String rootBone, String tipBone, boolean chain) {
        int root = skeleton.indexOf(rootBone);
        if (root < 0) {
            return null;
        }
        return chain ? resolveChain(skeleton, root, tipBone) : new int[] {root};
    }

    /** Every bone from {@code root} down, or null when {@code tipBone} is not under {@code root}. */
    private static int[] resolveChain(Skeleton skeleton, int root, String tipBone) {
        if (tipBone == null || tipBone.isEmpty()) {
            List<Integer> walk = new ArrayList<>();
            int at = root;
            while (at >= 0) {
                walk.add(at);
                at = firstChild(skeleton, at);
            }
            return toArray(walk);
        }
        int tip = skeleton.indexOf(tipBone);
        if (tip < 0) {
            return null;
        }
        List<Integer> upwards = new ArrayList<>();
        int at = tip;
        while (at >= 0 && at != root) {
            upwards.add(at);
            at = skeleton.joint(at).parent();
        }
        if (at != root) {
            return null; // the tip is not under the root at all
        }
        upwards.add(root);
        Collections.reverse(upwards);
        return toArray(upwards);
    }

    private static int[] toArray(List<Integer> list) {
        int[] array = new int[list.size()];
        for (int i = 0; i < array.length; i++) {
            array[i] = list.get(i);
        }
        return array;
    }

    private static int firstChild(Skeleton skeleton, int joint) {
        for (int i = joint + 1; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() == joint) {
                return i;
            }
        }
        return -1;
    }

    private void ensureCapacity(int count, int jointCount) {
        if (bodies.length < count) {
            AnimPhysBody[] grownBodies = new AnimPhysBody[count];
            System.arraycopy(bodies, 0, grownBodies, 0, bodies.length);
            Vector3f[] grownOffsets = new Vector3f[count];
            System.arraycopy(jointOffsets, 0, grownOffsets, 0, jointOffsets.length);
            Vector3f[] grownForwards = new Vector3f[count];
            System.arraycopy(forwards, 0, grownForwards, 0, forwards.length);
            Vector3f[] grownAnchors = new Vector3f[count];
            System.arraycopy(parentAnchors, 0, grownAnchors, 0, parentAnchors.length);
            Vector3f[] grownAnimated = new Vector3f[count];
            System.arraycopy(animatedForwards, 0, grownAnimated, 0, animatedForwards.length);
            Vector3f[] grownCentres = new Vector3f[count];
            System.arraycopy(animatedCentres, 0, grownCentres, 0, animatedCentres.length);
            Quaternionf[] grownRotations = new Quaternionf[count];
            System.arraycopy(animatedRotations, 0, grownRotations, 0, animatedRotations.length);
            for (int i = bodies.length; i < count; i++) {
                grownBodies[i] = new AnimPhysBody();
                grownOffsets[i] = new Vector3f();
                grownForwards[i] = new Vector3f();
                grownAnchors[i] = new Vector3f();
                grownAnimated[i] = new Vector3f();
                grownCentres[i] = new Vector3f();
                grownRotations[i] = new Quaternionf();
            }
            bodies = grownBodies;
            jointOffsets = grownOffsets;
            forwards = grownForwards;
            parentAnchors = grownAnchors;
            animatedForwards = grownAnimated;
            animatedCentres = grownCentres;
            animatedRotations = grownRotations;
            definitions = new AnimPhysBodyDefinition[count];
            joints = new int[count];
            jointScales = new float[count];
            lengths = new float[count];
        }
        if (touched.length < jointCount) {
            touched = new boolean[jointCount];
        }
    }

    /**
     * Puts the whole chain back exactly where the animation has it, at rest: what a teleport, a mount and the first
     * frame need. {@link #step} falls back to it when the chain has ended up further from the animation than
     * {@link AnimDynamicsSettings#resetDistance}.
     */
    public void reset(ModelPose animated) {
        for (int i = 0; i < bodyCount; i++) {
            Matrix4f model = animated.matrix(joints[i]);
            model.getTranslation(scratchA);
            rotationOf(model, scratchQ);
            scratchQ.transform(jointOffsets[i], scratchC);
            bodies[i].placeAt(scratchC.add(scratchA), scratchQ);
        }
        timeDebt = 0f;
    }

    /**
     * Advances the simulation.
     *
     * @param animated   the pose the graph produced this frame, in the simulation's space — read, never written
     * @param gravity    gravity in the simulation's space, already turned out of the world
     * @param externalAcc the rig's own motion as a pseudo-force, plus any authored push, in the simulation's space
     * @param angularVel the simulation space's angular velocity
     * @param angularAcc and its derivative
     * @param colliders  this frame's shapes, or null for none
     * @return the number of substeps run, which is zero for a frame that was too short to need one
     */
    public int step(
            float deltaTime,
            ModelPose animated,
            AnimDynamicsSettings settings,
            Vector3f gravity,
            Vector3f externalAcc,
            Vector3f angularVel,
            Vector3f angularAcc,
            AnimDynamicsColliders colliders) {
        if (!built || bodyCount == 0 || !(deltaTime > 0f)) {
            return 0;
        }
        Matrix4f rootModel = animated.matrix(joints[0]);
        rootModel.getTranslation(anchorPosition);
        rotationOf(rootModel, anchorRotation);
        // Where the animation has each bone this frame. Every link's limits and springs are measured
        // against it (see buildLimits), so it is re-read every step rather than captured at build, or the
        // limit is a cone around where the tail was when the character spawned.
        for (int i = 0; i < bodyCount; i++) {
            Matrix4f model = animated.matrix(joints[i]);
            rotationOf(model, animatedRotations[i]);
            animatedRotations[i].transform(forwards[i], animatedForwards[i]).normalize();
            model.getTranslation(animatedCentres[i]);
            animatedRotations[i].transform(jointOffsets[i], scratchC);
            animatedCentres[i].add(scratchC);
        }

        // First: a chain nowhere near the animation does not need more iterations, it was teleported, and
        // snapping is the only recovery that takes one frame.
        if (animatedCentres[0].distanceSquared(bodies[0].position) > settings.resetDistance * settings.resetDistance
                || !bodies[0].isFinite()) {
            reset(animated);
            return 0;
        }

        // Pushed every frame (three float comparisons per body) so the Inspector is live: dragging the
        // damping slider changes the tail while dragging, not after a reload. Settings that need the bodies
        // rebuilt (the box, the offset) are the sim's job.
        for (int i = 0; i < bodyCount; i++) {
            bodies[i].setDamping(settings.linearDamping, settings.angularDamping);
            bodies[i].gravityScale = settings.gravityScale;
        }

        float fixed = 1f / Math.max(1, settings.substepHz);
        int steps = (int) ((deltaTime + timeDebt) / fixed);
        steps = Math.min(steps, MAX_SUBSTEPS);
        timeDebt = Math.min(deltaTime + timeDebt - steps * fixed, MAX_DEBT_STEPS * fixed);
        if (timeDebt < 0f) {
            timeDebt = 0f;
        }
        for (int iteration = 0; iteration < steps; iteration++) {
            buildLimits(fixed, settings, colliders);
            AnimPhys.physicsUpdate(
                    fixed,
                    bodies,
                    bodyCount,
                    limits,
                    gravity,
                    externalAcc,
                    angularVel,
                    angularAcc,
                    settings.numSolverIterationsPreUpdate,
                    settings.numSolverIterationsPostUpdate,
                    scratch);
        }
        return steps;
    }

    /**
     * Rebuilds the constraint set for one substep: every constraint is a target speed, true only for where the bodies
     * are right now (see {@link AnimPhysLimits}).
     *
     * <p>Every link's limits are measured against where the animation put that bone. That is what Unreal does for the
     * first link ({@code ConstrainConeAngle} with no first body uses {@code BoundBoneTransform.GetAxisX()} as given),
     * but for the links below Unreal passes the parent body, so their reference is the parent's simulated orientation
     * and the animation stops anchoring them: three links of 30° compose to 90° from anywhere, nothing pulls the chain
     * back, and a tail knots and drifts off. Deliberately different here: "a bone may bend this far from where the
     * animation has it" is a rule an author can hold in their head, and is what makes a tail follow a walk cycle
     * rather than wander.
     */
    private void buildLimits(float deltaTime, AnimDynamicsSettings settings, AnimDynamicsColliders colliders) {
        limits.clear();
        float bias = settings.angularBiasOverride;
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            AnimPhysBodyDefinition definition = definitions[i];
            // the bone's origin in this body's own axes — the body sits its joint offset further down
            scratchB.set(jointOffsets[i]).negate();
            AnimPhysBody parent = i == 0 ? null : bodies[i - 1];
            Vector3f anchor = i == 0 ? anchorPosition : parentAnchors[i];

            // ---- the joint: a ball joint in one go, or up to three sliding axes ----
            if (definition.linearFullyLocked()) {
                limits.positionNailed(deltaTime, parent, anchor, body, scratchB);
            } else {
                // each axis of the animated bone's frame, as the reference for how far it may slide
                slide(
                        deltaTime,
                        definition.linearXLimitType,
                        0,
                        definition.linearAxesMin.x,
                        definition.linearAxesMax.x,
                        parent,
                        anchor,
                        body,
                        i);
                slide(
                        deltaTime,
                        definition.linearYLimitType,
                        1,
                        definition.linearAxesMin.y,
                        definition.linearAxesMax.y,
                        parent,
                        anchor,
                        body,
                        i);
                slide(
                        deltaTime,
                        definition.linearZLimitType,
                        2,
                        definition.linearAxesMin.z,
                        definition.linearAxesMax.z,
                        parent,
                        anchor,
                        body,
                        i);
            }

            // ---- how far it may turn: a cone about the bone, or a range per axis ----
            if (definition.angularConstraintType == AnimPhysAngularConstraintType.Cone) {
                limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i], definition.coneAngle, bias);
            } else {
                limits.angularRange(
                        deltaTime,
                        animatedRotations[i],
                        body,
                        definition.twistAxis,
                        definition.angularLimitsMin,
                        definition.angularLimitsMax,
                        bias);
            }

            // ---- the springs back to the pose, and the shapes to miss ----
            springTowardsAnimation(deltaTime, settings.angularSpringConstant, body, i);
            springTowardsAnimatedCentre(deltaTime, settings.linearSpringConstant, body, i);
            if (colliders != null) {
                colliders.constrain(deltaTime, body, limits);
            }
        }
    }

    /** One axis of a joint that may slide — see {@link AnimPhysLimits#alongDirection}. */
    private void slide(
            float deltaTime,
            AnimPhysLinearConstraintType type,
            int axis,
            float min,
            float max,
            AnimPhysBody parent,
            Vector3f anchor,
            AnimPhysBody body,
            int index) {
        if (type == AnimPhysLinearConstraintType.Free) {
            return;
        }
        scratchAxis.set(axis == 0 ? 1f : 0f, axis == 1 ? 1f : 0f, axis == 2 ? 1f : 0f);
        animatedRotations[index].transform(scratchAxis);
        limits.alongDirection(deltaTime, parent, anchor, body, scratchB, scratchAxis, min, max);
    }

    /**
     * A torque back towards where the animation has this bone, proportional to how far off it is — Unreal's
     * {@code FAnimPhysSpring::ApplyAngular}, which takes the rotation from the body's own forward to the target and
     * adds {@code axis · (K · angle) · dt} to its angular momentum. A force, not a constraint, so it goes on before the
     * solver's iterations rather than into the limit list. Without it the cone is all that resists gravity, so a chain
     * sags to the limit and stays there, hanging off the animation instead of swinging about it.
     *
     * <p>Deliberately unlike Unreal's, which puts the equal and opposite momentum on the parent body because its spring
     * joins two bodies. Ours pulls towards the kinematic animation, with no body on the other end; handing the reaction
     * to the link above would have each link shove its parent off the pose it is also being pulled towards.
     */
    private void springTowardsAnimation(float deltaTime, float stiffness, AnimPhysBody body, int index) {
        if (!(stiffness > 0f)) {
            return;
        }
        body.orientation.transform(forwards[index], scratchC).normalize();
        Vector3f target = animatedForwards[index];
        float dot = Math.max(-1f, Math.min(1f, scratchC.dot(target)));
        float angle = (float) Math.acos(dot);
        if (!(angle > 1.0E-5f)) {
            return;
        }
        scratchC.cross(target, scratchA);
        float length = scratchA.length();
        if (!(length > 1.0E-6f)) {
            return; // exactly opposed: no axis to turn about, and the cone will break the tie
        }
        scratchA.mul(stiffness * angle * deltaTime / length);
        body.angularMomentum.add(scratchA);
    }

    /**
     * A pull back to where the animation has this body's centre — Unreal's {@code FAnimPhysSpring::ApplyLinear}, an
     * impulse of {@code K · distance · dt} along the line from the body to its anchor. Unreal's anchor is the joint on
     * the parent body; ours is the body's own animated centre, because our bodies hang below their joints and a pull
     * towards the joint would drag every body up onto its bone.
     */
    private void springTowardsAnimatedCentre(float deltaTime, float stiffness, AnimPhysBody body, int index) {
        if (!(stiffness > 0f)) {
            return;
        }
        animatedCentres[index].sub(body.position, scratchA);
        scratchA.mul(stiffness * deltaTime * body.mass);
        body.linearMomentum.add(scratchA);
    }

    /**
     * Writes the chain back as local transforms, which is what a pose graph node outputs.
     *
     * <p>Each chained joint's answer is a matrix in the pose's space, while a node hands on a {@link LocalPose} that
     * its consumer composes again. So each joint is converted by its parent's already-written matrix, as Unreal's
     * {@code LocalBlendCSBoneTransforms} does with the component-space transforms a skeletal control produces. A local
     * transform is the same in any common space of parent and child, which is what lets {@link AnimDynamicsSim} choose
     * the space.
     *
     * <p>Not interchangeable with {@link #writeInto}, which edits a model pose in place and leaves the local pose
     * alone: called from a node, that writes into a scratch nobody reads, and the tail moves by the animation alone
     * while every counter says the simulation is running.
     *
     * @param model scratch, already holding the incoming pose in the simulation's space; used for the parents
     */
    public void writeLocal(Skeleton skeleton, ModelPose model, LocalPose local) {
        if (!built || bodyCount == 0) {
            return;
        }
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            body.orientation.transform(jointOffsets[i], scratchA);
            scratchA.set(body.position.x - scratchA.x, body.position.y - scratchA.y, body.position.z - scratchA.z);
            float scale = jointScales[i];
            int joint = joints[i];
            // the joint's own matrix, as the solver has it
            model.matrix(joint)
                    .translationRotateScale(
                            scratchA.x,
                            scratchA.y,
                            scratchA.z,
                            body.orientation.x,
                            body.orientation.y,
                            body.orientation.z,
                            body.orientation.w,
                            scale,
                            scale,
                            scale);
            // …and back into its parent's frame. The parent is either outside the chain (untouched, so the
            // incoming pose is its answer) or the previous link, written a moment ago, so one forward pass in
            // joint order is enough.
            int parent = skeleton.joint(joint).parent();
            if (parent < 0) {
                scratchMatrix.set(model.matrix(joint));
            } else {
                AffineInverse.of(model.matrix(parent), scratchMatrix).mul(model.matrix(joint));
            }
            scratchMatrix.getTranslation(scratchA);
            Rotations.of(scratchMatrix, scratchQ);
            float length = scratchQ.lengthSquared();
            if (length > 1.0E-12f && Float.isFinite(length)) {
                scratchQ.normalize();
            } else {
                scratchQ.identity();
            }
            local.setTranslation(joint, scratchA.x, scratchA.y, scratchA.z);
            local.setRotation(joint, scratchQ.x, scratchQ.y, scratchQ.z, scratchQ.w);
        }
    }

    /**
     * Writes the simulated chain into a model pose in place and re-derives everything hanging off it, for tests and
     * tools that hold a model pose rather than a graph. The re-derivation is not optional: {@link ModelPose} is fully
     * composed, so moving a bone leaves every descendant holding a matrix derived from where that bone used to be.
     */
    public void writeInto(Skeleton skeleton, ModelPose pose, LocalPose local) {
        if (!built || bodyCount == 0) {
            return;
        }
        Arrays.fill(touched, 0, skeleton.jointCount(), false);
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            body.orientation.transform(jointOffsets[i], scratchA);
            scratchA.set(body.position.x - scratchA.x, body.position.y - scratchA.y, body.position.z - scratchA.z);
            float scale = jointScales[i];
            pose.matrix(joints[i])
                    .translationRotateScale(
                            scratchA.x,
                            scratchA.y,
                            scratchA.z,
                            body.orientation.x,
                            body.orientation.y,
                            body.orientation.z,
                            body.orientation.w,
                            scale,
                            scale,
                            scale);
            touched[joints[i]] = true;
            lowest = Math.min(lowest, joints[i]);
        }
        // one forward pass, which is all a topologically ordered skeleton needs
        for (int i = lowest + 1; i < skeleton.jointCount(); i++) {
            if (touched[i]) {
                continue;
            }
            int parent = skeleton.joint(i).parent();
            if (parent < 0 || !touched[parent]) {
                continue;
            }
            scratchMatrix.translationRotateScale(
                    local.tx(i),
                    local.ty(i),
                    local.tz(i),
                    local.rx(i),
                    local.ry(i),
                    local.rz(i),
                    local.rw(i),
                    local.sx(i),
                    local.sy(i),
                    local.sz(i));
            pose.matrix(parent).mulAffine(scratchMatrix, pose.matrix(i));
            touched[i] = true;
        }
    }

    /** The rotation of a model matrix that may carry a scale, as a unit quaternion. */
    private static Quaternionf rotationOf(Matrix4f matrix, Quaternionf dest) {
        Rotations.of(matrix, dest);
        float length = dest.lengthSquared();
        if (length > 1.0E-12f && Float.isFinite(length)) {
            dest.normalize();
        } else {
            dest.identity();
        }
        return dest;
    }

    /** How much this joint's matrix scales by — kept out of the simulation and put back afterwards. */
    private static float uniformScale(Matrix4f matrix) {
        float x = matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01() + matrix.m02() * matrix.m02();
        float scale = (float) Math.sqrt(x);
        return Float.isFinite(scale) && scale > 1.0E-5f ? scale : 1f;
    }
}
