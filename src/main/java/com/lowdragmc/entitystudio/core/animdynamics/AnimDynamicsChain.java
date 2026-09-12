package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>One simulated bone chain</b> — a braid, a tail, a strand of a cape.
 *
 * <p>Unreal's {@code FAnimNode_AnimDynamics} with {@code bChain} set: a run of bones from a root down
 * to a tip, one rigid body per bone, each nailed to the one above it and limited to a cone. The root
 * is nailed to wherever the <b>animation</b> put its bone, which is what makes the whole chain follow
 * the character while still lagging behind it.
 *
 * <h2>The frame</h2>
 *
 * <ol>
 *   <li>{@link #step} advances the solver at a fixed rate, however long the frame was.</li>
 *   <li>{@link #writeInto} puts the result back into the model-space pose, and re-derives any joint
 *       that hangs off the chain.</li>
 * </ol>
 *
 * <p>Both run on the worker thread, inside the pose evaluation. Neither touches the world: everything
 * the simulation needs from outside — where the rig is, how fast it is turning, which spheres it must
 * miss — is measured on the game thread and handed over.
 *
 * <h2>⚠️ Space</h2>
 *
 * <p>Everything here is in <b>model space</b>: the rig's own frame, which is what {@link ModelPose}
 * holds. That is Unreal's {@code ComponentSpace}, and it is the choice that makes a teleport free —
 * the chain never notices — at the cost of having to inject the rig's own motion by hand
 * ({@link AnimDynamicsSettings#simSpaceAngularAlpha}).
 */
public final class AnimDynamicsChain {

    /**
     * ⚠️ A ceiling on catching up, in substeps.
     *
     * <p>A frame that took a second — a chunk load, a window drag — would otherwise ask for sixty
     * substeps at once, which costs more than the stall did and can make the chain overshoot wildly.
     * Unreal clamps the same way, and keeps the remainder as debt so a steady 50 fps still averages
     * out to the right amount of simulation.
     */
    private static final int MAX_SUBSTEPS = 4;
    /** How much unspent time may be carried, in substeps. Unreal's {@code MaxTimeDebt} is five. */
    private static final int MAX_DEBT_STEPS = 5;

    private AnimPhysBody[] bodies = new AnimPhysBody[0];
    private int[] joints = new int[0];
    /** Body centre relative to its bone, in the bone's own axes. */
    private Vector3f[] jointOffsets = new Vector3f[0];
    /** Down the bone, in the bone's own axes — the body's side of the cone limit. */
    private Vector3f[] forwards = new Vector3f[0];
    /**
     * Down the bone as the <b>animation</b> has it this frame, in model space — the cone's reference.
     *
     * <p>Rewritten every step from the incoming pose, which is what keeps a chain following a walk
     * cycle instead of wandering away from it; see {@code buildLimits}.
     */
    private Vector3f[] animatedForwards = new Vector3f[0];
    /** The bone's origin in the <b>previous</b> body's axes, so the chain link has both ends. */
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
    private final Vector3f anchorForward = new Vector3f();
    private final Vector3f scratchA = new Vector3f();
    private final Vector3f scratchB = new Vector3f();
    private final Vector3f scratchC = new Vector3f();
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

    /**
     * Works out which bones the chain is, builds a body for each, and puts them where the animation
     * currently has them.
     *
     * @param rootBone the top of the chain; the first bone that is simulated
     * @param tipBone  the bottom, or empty to follow first children down to a leaf
     * @return whether a chain of at least one bone was found
     */
    public boolean build(Skeleton skeleton, ModelPose animated, String rootBone, String tipBone,
                         AnimDynamicsSettings settings) {
        built = false;
        bodyCount = 0;
        int root = skeleton.indexOf(rootBone);
        if (root < 0) {
            return false;
        }
        int[] chain = resolveChain(skeleton, root, tipBone);
        if (chain == null || chain.length == 0) {
            return false;
        }
        ensureCapacity(chain.length, skeleton.jointCount());
        bodyCount = chain.length;
        System.arraycopy(chain, 0, joints, 0, chain.length);

        for (int i = 0; i < bodyCount; i++) {
            int joint = joints[i];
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
                // ⚠️ A tip bone with nothing under it — which is most tips. There is no direction to
                // read off the rig, so the link above lends both its direction and its length; a
                // chain of one bone has neither and falls back to the bone's own +Y.
                if (i > 0) {
                    forwards[i].set(forwards[i - 1]);
                    length = lengths[i - 1];
                } else {
                    forwards[i].set(0f, 1f, 0f);
                }
                length = Math.max(length, settings.sphereCollisionRadius * 2f);
            } else {
                // the direction to the child, expressed in this bone's own axes
                scratchQ.transformInverse(scratchB, forwards[i]).normalize();
            }
            lengths[i] = length;

            float half = length * 0.5f;
            jointOffsets[i].set(forwards[i]).mul(half);
            AnimPhysBody body = bodies[i];
            // ⚠️ The box is fitted to the bone rather than authored: the long axis is however the
            // rig runs, which differs per exporter, so projecting the forward direction onto each
            // axis is what makes one "thickness" setting work on any rig.
            float t = Math.max(settings.sphereCollisionRadius, 1.0E-3f);
            body.setBox(
                    t + Math.abs(forwards[i].x) * Math.max(0f, half - t),
                    t + Math.abs(forwards[i].y) * Math.max(0f, half - t),
                    t + Math.abs(forwards[i].z) * Math.max(0f, half - t),
                    1f);
            body.collisionRadius = t;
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

    /** Every bone from {@code root} down, or null when {@code tipBone} is not under {@code root}. */
    private static int[] resolveChain(Skeleton skeleton, int root, String tipBone) {
        if (tipBone == null || tipBone.isEmpty()) {
            java.util.List<Integer> walk = new java.util.ArrayList<>();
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
        java.util.List<Integer> upwards = new java.util.ArrayList<>();
        int at = tip;
        while (at >= 0 && at != root) {
            upwards.add(at);
            at = skeleton.joint(at).parent();
        }
        if (at != root) {
            return null;   // the tip is not under the root at all
        }
        upwards.add(root);
        java.util.Collections.reverse(upwards);
        return toArray(upwards);
    }

    private static int[] toArray(java.util.List<Integer> list) {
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
            for (int i = bodies.length; i < count; i++) {
                grownBodies[i] = new AnimPhysBody();
                grownOffsets[i] = new Vector3f();
                grownForwards[i] = new Vector3f();
                grownAnchors[i] = new Vector3f();
                grownAnimated[i] = new Vector3f();
            }
            bodies = grownBodies;
            jointOffsets = grownOffsets;
            forwards = grownForwards;
            parentAnchors = grownAnchors;
            animatedForwards = grownAnimated;
            joints = new int[count];
            jointScales = new float[count];
            lengths = new float[count];
        }
        if (touched.length < jointCount) {
            touched = new boolean[jointCount];
        }
    }

    /**
     * Puts the whole chain back exactly where the animation has it, at rest.
     *
     * <p>What a teleport, a mount and the first frame all need. Also what {@link #step} falls back to
     * when the chain has ended up further from the animation than
     * {@link AnimDynamicsSettings#resetDistance} — see the note there.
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
     * @param animated   the pose the graph produced this frame — read, never written
     * @param gravity    gravity in <b>model space</b>, already turned out of the world
     * @param externalAcc the rig's own motion as a pseudo-force, in model space
     * @param angularVel the rig's angular velocity in model space
     * @param angularAcc and its derivative
     * @param colliders  this frame's shapes, or null for none
     * @return the number of substeps run, which is zero for a frame that was too short to need one
     */
    public int step(float deltaTime, ModelPose animated, AnimDynamicsSettings settings,
                    Vector3f gravity, Vector3f externalAcc, Vector3f angularVel, Vector3f angularAcc,
                    AnimDynamicsColliders colliders) {
        if (!built || bodyCount == 0 || !(deltaTime > 0f)) {
            return 0;
        }
        Matrix4f rootModel = animated.matrix(joints[0]);
        rootModel.getTranslation(anchorPosition);
        rotationOf(rootModel, anchorRotation);
        anchorRotation.transform(forwards[0], anchorForward);
        // ⚠️⚠️ Where the ANIMATION has each bone pointing, this frame, in model space. This is what
        // every link's cone is measured against — see buildLimits — so it has to be re-read every
        // step rather than captured when the chain was built, or the limit is a cone around where
        // the tail was when the character spawned.
        for (int i = 0; i < bodyCount; i++) {
            rotationOf(animated.matrix(joints[i]), scratchQ);
            scratchQ.transform(forwards[i], animatedForwards[i]).normalize();
        }

        // ⚠️ Before anything else: a chain that is nowhere near the animation is not a simulation
        // that needs more iterations, it is one that was teleported. Snapping is the only recovery
        // that takes one frame.
        anchorRotation.transform(jointOffsets[0], scratchA).add(anchorPosition);
        if (scratchA.distanceSquared(bodies[0].position)
                > settings.resetDistance * settings.resetDistance || !bodies[0].isFinite()) {
            reset(animated);
            return 0;
        }

        // ⚠️ Pushed every frame, so the Inspector is live: an author dragging the damping slider has
        // to see the tail change while they drag it, not after a reload. Three float comparisons per
        // body; the ones that need the bodies rebuilding — the thickness — are the component's job.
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
            AnimPhys.physicsUpdate(fixed, bodies, bodyCount, limits, gravity, externalAcc,
                    angularVel, angularAcc, settings.numSolverIterationsPreUpdate, settings.numSolverIterationsPostUpdate, scratch);
        }
        return steps;
    }

    /**
     * Rebuilds the constraint set for one substep.
     *
     * <p>Rebuilt rather than kept because every constraint is a <i>target speed</i>, which is only
     * true for the positions the bodies are in right now — see {@link AnimPhysLimits}.
     */
    private void buildLimits(float deltaTime, AnimDynamicsSettings settings,
                             AnimDynamicsColliders colliders) {
        limits.clear();
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            // the bone's origin in this body's own axes — the body sits half a bone further down
            scratchB.set(jointOffsets[i]).negate();
            if (i == 0) {
                limits.positionNailed(deltaTime, null, anchorPosition, body, scratchB);
            } else {
                limits.positionNailed(deltaTime, bodies[i - 1], parentAnchors[i], body, scratchB);
            }
            // ⚠️⚠️ Every link's cone is measured against WHERE THE ANIMATION PUT THAT BONE, in model
            // space — which is what Unreal's first link does
            // ({@code ConstrainConeAngle(.., nullptr, BoundBoneTransform.GetAxisX(), ..)}: with no
            // first body the reference axis is used as given). Unreal passes the parent body for the
            // links below it, so their reference is the parent's SIMULATED orientation carrying that
            // axis, and the animation stops anchoring them at all: three links of 30° compose to 90°
            // from anywhere, nothing pulls the chain back, and a tail knots and then drifts off. The
            // rule here is the one an author can hold in their head — "a bone may bend this far from
            // where the animation has it" — and it is the difference between a tail that follows a
            // walk cycle and one that wanders.
            limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i],
                    settings.coneAngle, AnimPhys.JOINT_BIAS);
            springTowardsAnimation(deltaTime, settings.angularSpringConstant, body, i);
            if (colliders != null) {
                colliders.constrain(deltaTime, body, limits);
            }
        }
    }

    /**
     * <b>A torque back towards where the animation has this bone</b>, proportional to how far off it
     * is — Unreal's {@code FAnimPhysSpring::ApplyAngular}, which takes the rotation from the body's
     * own forward to the target and adds {@code axis · (K · angle) · dt} to its angular momentum.
     *
     * <p>A force and not a constraint, so it goes on before the solver's iterations rather than into
     * the limit list. ⚠️ Without it the cone is the only thing resisting gravity, so a chain sags to
     * the limit and stops there: a tail that hangs off the animation instead of swinging about it.
     *
     * <p>One deliberate difference from Unreal: it puts the equal and opposite momentum on the
     * <i>parent body</i>, because its spring joins two bodies. Ours pulls towards the animation,
     * which is kinematic — there is no body on the other end to push, and handing the reaction to
     * the link above would have each link shoving its parent off the pose it is also being pulled
     * towards.
     */
    private void springTowardsAnimation(float deltaTime, float stiffness, AnimPhysBody body,
                                        int index) {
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
            return;   // exactly opposed: no axis to turn about, and the cone will break the tie
        }
        scratchA.mul(stiffness * angle * deltaTime / length);
        body.angularMomentum.add(scratchA);
    }

    /**
     * Writes the simulated chain back into the pose, and re-derives everything hanging off it.
     *
     * <p>⚠️ <b>The second half is not optional.</b> {@link ModelPose} is fully composed — every
     * joint's matrix already has its parents multiplied in — so moving a bone leaves every descendant
     * of it holding a matrix derived from where that bone used to be. For a tail that ends at a leaf
     * nothing shows; hang a bell off the end of it and the bell stays where the animation had it,
     * which looks like the bell being broken rather than the pass being incomplete.
     */
    /**
     * <b>Writes the chain back as LOCAL transforms</b> — what a pose graph node outputs.
     *
     * <p>The solver works in model space, so each chained joint's answer is a model matrix; a node
     * hands on a {@link LocalPose} and whoever consumes it composes the model pose again. So each
     * joint is converted by its parent's <i>already written</i> model matrix, which is what Unreal's
     * {@code LocalBlendCSBoneTransforms} does with the component-space transforms a skeletal control
     * produces.
     *
     * <p>⚠️ This and {@link #writeInto} are not interchangeable. {@code writeInto} edits a model pose
     * in place and leaves the local pose alone — which was right when a chain ran <i>after</i> a pose
     * source had finished and was the last thing to touch its matrices. Called from a node, that
     * writes into a scratch nobody reads: the tail then moves by whatever the animation was doing and
     * every counter says the simulation is running.
     *
     * @param model scratch, already holding the incoming pose in model space; used for the parents
     */
    public void writeLocal(Skeleton skeleton, ModelPose model, LocalPose local) {
        if (!built || bodyCount == 0) {
            return;
        }
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            body.orientation.transform(jointOffsets[i], scratchA);
            scratchA.set(body.position.x - scratchA.x, body.position.y - scratchA.y,
                    body.position.z - scratchA.z);
            float scale = jointScales[i];
            int joint = joints[i];
            // the joint's own model matrix, as the solver has it
            model.matrix(joint).translationRotateScale(
                    scratchA.x, scratchA.y, scratchA.z,
                    body.orientation.x, body.orientation.y, body.orientation.z, body.orientation.w,
                    scale, scale, scale);
            // …and back into its parent's frame. The parent is either outside the chain (untouched,
            // so the incoming model pose is its answer) or the previous link, written a moment ago —
            // which is why one forward pass in joint order is enough.
            int parent = skeleton.joint(joint).parent();
            if (parent < 0) {
                scratchMatrix.set(model.matrix(joint));
            } else {
                scratchMatrix.set(model.matrix(parent)).invertAffine().mul(model.matrix(joint));
            }
            scratchMatrix.getTranslation(scratchA);
            scratchMatrix.getUnnormalizedRotation(scratchQ);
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

    public void writeInto(Skeleton skeleton, ModelPose pose, LocalPose local) {
        if (!built || bodyCount == 0) {
            return;
        }
        java.util.Arrays.fill(touched, 0, skeleton.jointCount(), false);
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < bodyCount; i++) {
            AnimPhysBody body = bodies[i];
            body.orientation.transform(jointOffsets[i], scratchA);
            scratchA.set(body.position.x - scratchA.x, body.position.y - scratchA.y,
                    body.position.z - scratchA.z);
            float scale = jointScales[i];
            pose.matrix(joints[i]).translationRotateScale(
                    scratchA.x, scratchA.y, scratchA.z,
                    body.orientation.x, body.orientation.y, body.orientation.z, body.orientation.w,
                    scale, scale, scale);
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
                    local.tx(i), local.ty(i), local.tz(i),
                    local.rx(i), local.ry(i), local.rz(i), local.rw(i),
                    local.sx(i), local.sy(i), local.sz(i));
            pose.matrix(parent).mulAffine(scratchMatrix, pose.matrix(i));
            touched[i] = true;
        }
    }

    /** The rotation of a model matrix that may carry a scale, as a unit quaternion. */
    private static Quaternionf rotationOf(Matrix4f matrix, Quaternionf dest) {
        matrix.getUnnormalizedRotation(dest);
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
