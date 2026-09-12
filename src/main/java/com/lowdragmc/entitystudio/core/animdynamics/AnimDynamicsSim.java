package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * <b>One swinging chain, running.</b> The state and the two halves of a frame, with nothing in it
 * that knows about entities, components or graphs.
 *
 * <p>{@link AnimDynamicsChain} is the solver over a run of bones; this is everything around it that
 * has to be remembered between frames — the chain, the limit balls, the rig's motion turned into the
 * simulation's own space, and the rig's scale.
 *
 * <h2>The two halves, and why they are separate calls</h2>
 *
 * <ul>
 *   <li>{@link #measure} takes the rig's <b>world</b> matrix and the world's gravity, and
 *       {@link #sampleMotion} how that matrix has moved. Everything they read comes from outside
 *       the rig, so they belong on whichever thread owns those — the render thread, here as in
 *       Unreal, whose {@code FAnimNode_AnimDynamics::PreUpdate} does the same and for the same
 *       reason. ⚠️ They are two calls because they run on two clocks: gravity is a per-frame fact,
 *       but a ticked entity's motion is only true once a tick — see {@code sampleMotion}.</li>
 *   <li>{@link #apply} takes a pose and edits it. It reads nothing but that pose and what the two
 *       above left behind, which is what makes it safe on a worker.</li>
 * </ul>
 *
 * <p>⚠️ Not thread-safe and not meant to be: one of these belongs to one chain on one rig, and the
 * two calls are ordered by the frame rather than by a lock.
 */
public final class AnimDynamicsSim {

    /** ⚠️ A ceiling on the injected turn, so a teleport-sized rotation does not fling the chain. */
    private static final float MAX_ANGULAR_VELOCITY = 40f;
    /**
     * And on its derivative.
     *
     * <p>⚠️ A constant rather than {@code maxAcceleration}, which is a <b>linear</b> clamp in blocks
     * per second squared. Radians and blocks are not the same units, and reusing one clamp for both
     * would silently make the turn response depend on the size of the model.
     */
    private static final float MAX_ANGULAR_ACCELERATION = 400f;

    private final AnimDynamicsChain chain = new AnimDynamicsChain();
    private final AnimDynamicsColliders colliders = new AnimDynamicsColliders();
    /** The settings with their lengths turned into the rig's own units — see {@code copyScaledInto}. */
    private final AnimDynamicsSettings inModelUnits = new AnimDynamicsSettings();
    private float modelUnitsPerBlock = 1f;
    private boolean needsRebuild = true;
    private float builtThickness = Float.NaN;

    /** What {@link #measure} leaves for {@link #apply}. */
    private final Vector3f gravity = new Vector3f();
    /** The authored external force, turned into the rig's space — Unreal's {@code OrientedExternalForce}. */
    private final Vector3f externalForce = new Vector3f();
    private final Vector3f externalAcceleration = new Vector3f();
    private final Vector3f angularVelocity = new Vector3f();
    private final Vector3f angularAcceleration = new Vector3f();
    private final Vector3f scratchPush = new Vector3f();
    private final Vector3f scratchNormal = new Vector3f();

    // previous-frame state, all on whichever thread calls measure
    private final Vector3f previousPosition = new Vector3f();
    private final Quaternionf previousRotation = new Quaternionf();
    private final Vector3f previousVelocity = new Vector3f();
    private final Vector3f previousAngularVelocity = new Vector3f();
    private boolean hasPrevious;

    private final Vector3f scratchA = new Vector3f();
    private final Vector3f scratchB = new Vector3f();
    private final Quaternionf scratchQ = new Quaternionf();
    private final Quaternionf scratchQB = new Quaternionf();
    private final Vector3f scratchLimit = new Vector3f();

    private int posesApplied;
    private int substepsRun;
    private int framesMeasured;

    /** Asks for the bodies to be rebuilt — the chain changed, or the rig did. */
    public void rebuild() {
        needsRebuild = true;
    }

    /** Forgets where the rig was, so the next frame measures no travel. For a reattach. */
    public void reset() {
        hasPrevious = false;
        needsRebuild = true;
    }

    /**
     * <b>The render-thread half, per frame</b>: the world's gravity and the rig's scale, turned into
     * the simulation's space — what the rig <i>is</i> this frame, as opposed to how it is moving,
     * which is {@link #sampleMotion}'s and arrives on its own clock.
     *
     * @param rigToWorld the rig root's <b>full</b> matrix into the level, entity and all
     * @param worldGravity blocks per second squared, positive
     */
    public void measure(Matrix4f rigToWorld, float worldGravity, AnimDynamicsSettings settings) {
        framesMeasured++;
        rigToWorld.getUnnormalizedRotation(scratchQ);
        normalise(scratchQ);
        // ⚠️⚠️ The rig's scale is not a detail. glTF carries no unit convention, so a model's own
        // space can be anything — the Khronos fox is about eighty units tall where a Mixamo rig is
        // about one — and the import bakes "how many blocks is one of those" onto the rig's root
        // joint. Every length and every acceleration crossing between the world and the simulation
        // has to go through it, or a fox's tail gets a gravity eighty times too small and a reset
        // distance eighty times too short, and the chain decides it has been teleported every frame.
        float scale = uniformScale(rigToWorld);
        modelUnitsPerBlock = scale > 1.0E-4f ? 1f / scale : 1f;
        // ⚠️ Compared against the SCALED radius, so that a rig whose scale changed — a model
        // swapped, an entity resized — rebuilds the boxes too. Comparing the authored number would
        // leave a fox wearing a humanoid's link sizes.
        if (settings.sphereCollisionRadius * modelUnitsPerBlock != builtThickness) {
            needsRebuild = true;
        }
        // gravity, turned out of the world and into the rig
        scratchB.set(0f, -worldGravity / scale, 0f);
        scratchQ.transformInverse(scratchB, gravity);
        // and the authored push the same way — Unreal's TransformWorldVectorToSimSpace(ExternalForce)
        scratchB.set(settings.externalForce).div(scale);
        scratchQ.transformInverse(scratchB, externalForce);
    }

    /**
     * <b>How the rig moved</b> since the last sample: its velocity, acceleration, angular velocity
     * and angular acceleration in the world, turned into the simulation's space and kept until the
     * next sample. The frames in between run on these numbers.
     *
     * <h2>⚠️ Why the rig's motion has to be injected at all</h2>
     *
     * <p>The simulation runs in the rig's own frame, so a character walking or turning has not moved
     * as far as the solver can see — a chain would hang perfectly still while its owner sprinted
     * past. Unreal solves it the same way and calls the knobs {@code ComponentLinearAccScale} and
     * {@code SimSpaceAngularAlpha}: measure the rig's motion in the world, turn it round, and apply
     * it as the pseudo-force of an accelerating frame. (⚠️ Unreal ships all three at <b>zero</b> —
     * the tail there follows the animation and nothing else until an author opts in. Ours default
     * on, see {@link AnimDynamicsSettings#simSpaceAngularAlpha}.)
     *
     * <p>The alternative — simulating in world space — is worse in exactly one important way: a
     * teleport becomes a chain stretched across the map.
     *
     * <h2>⚠️⚠️ Sample it where the motion is MADE, not where it is drawn</h2>
     *
     * <p>Unreal measures per frame because its actors move per frame. A Minecraft entity moves
     * <b>per tick</b> and is drawn between ticks by interpolation, so its rendered position is a
     * line with a corner in it twenty times a second. Differentiate that per frame and the velocity
     * is a staircase; differentiate twice and the acceleration is <i>zero everywhere except at the
     * corners</i>, where it is the whole tick's change of speed divided by one frame's sixteen
     * milliseconds — a hammer blow at 60 fps, three times harder at 180. A fox walking at a perfectly
     * steady pace was being told it accelerated at several g every tick, and its tail flew about
     * accordingly. A caller with a ticked host therefore hands this the host's <b>tick</b> transform
     * once per tick, with a tick's worth of seconds; a caller whose rig moves smoothly (a preview
     * playing root motion) samples per frame, which is then the truth.
     *
     * @param rigToWorld   the rig root's full matrix into the level at the moment of the sample
     * @param deltaSeconds the time since the previous sample
     */
    public void sampleMotion(Matrix4f rigToWorld, float deltaSeconds, AnimDynamicsSettings settings) {
        if (!(deltaSeconds > 0f)) {
            return;
        }
        rigToWorld.getTranslation(scratchA);
        rigToWorld.getUnnormalizedRotation(scratchQ);
        normalise(scratchQ);
        float scale = uniformScale(rigToWorld);
        if (!(scale > 1.0E-4f)) {
            scale = 1f;
        }

        externalAcceleration.zero();
        angularVelocity.zero();
        angularAcceleration.zero();
        if (!hasPrevious) {
            hasPrevious = true;
            previousPosition.set(scratchA);
            previousRotation.set(scratchQ);
            previousVelocity.zero();
            previousAngularVelocity.zero();
            return;
        }

        float inverseDt = 1f / deltaSeconds;
        // ---- travel: the pseudo-force of an accelerating frame is minus its acceleration ----
        scratchA.sub(previousPosition, scratchB).mul(inverseDt);       // world velocity
        previousPosition.set(scratchA);
        scratchB.sub(previousVelocity, scratchA).mul(inverseDt);       // world acceleration
        previousVelocity.set(scratchB);
        if (settings.componentLinearAccScale > 0f) {
            scratchA.mul(-settings.componentLinearAccScale / scale);
            scratchQ.transformInverse(scratchA, externalAcceleration);
            clamp(externalAcceleration, settings.componentAppliedLinearAccClamp);
        }

        // ---- turn: the angular velocity of the rig, and its derivative ----
        if (settings.simSpaceAngularAlpha > 0f) {
            angularVelocityBetween(previousRotation, scratchQ, inverseDt, scratchA);
            clamp(scratchA, MAX_ANGULAR_VELOCITY);
            scratchA.sub(previousAngularVelocity, scratchB).mul(inverseDt);
            previousAngularVelocity.set(scratchA);
            scratchA.mul(settings.simSpaceAngularAlpha);
            scratchB.mul(settings.simSpaceAngularAlpha);
            // into the rig's own axes, which is where the solver's positions are
            scratchQ.transformInverse(scratchA, angularVelocity);
            scratchQ.transformInverse(scratchB, angularAcceleration);
            clamp(angularAcceleration, MAX_ANGULAR_ACCELERATION);
        } else {
            previousAngularVelocity.zero();
        }
        previousRotation.set(scratchQ);
        motionSamples++;
        lastSampleSeconds = deltaSeconds;
        peakExternalAcceleration = Math.max(peakExternalAcceleration, externalAcceleration.length());
        peakAngularVelocity = Math.max(peakAngularVelocity, angularVelocity.length());
    }

    private static void normalise(Quaternionf q) {
        float lengthSquared = q.lengthSquared();
        if (lengthSquared > 1.0E-12f && Float.isFinite(lengthSquared)) {
            q.normalize();
        } else {
            q.identity();
        }
    }

    // ---- what the last samples looked like, for a test that wants to know WHY a tail moved ----

    private int motionSamples;
    private float lastSampleSeconds;
    private float peakExternalAcceleration;
    private float peakAngularVelocity;

    /** How many motion samples have been taken. */
    public int motionSamples() {
        return motionSamples;
    }

    /** The interval the last motion sample covered — whole ticks, on a ticked host. */
    public float lastSampleSeconds() {
        return lastSampleSeconds;
    }

    /** The largest travel acceleration handed to the solver since {@link #resetPeaks}, model units per s². */
    public float peakExternalAcceleration() {
        return peakExternalAcceleration;
    }

    /** The largest turn rate handed to the solver since {@link #resetPeaks}, radians per second. */
    public float peakAngularVelocity() {
        return peakAngularVelocity;
    }

    public void resetPeaks() {
        peakExternalAcceleration = 0f;
        peakAngularVelocity = 0f;
    }

    /**
     * <b>The worker half</b>: step the solver and write the chain's bones into {@code local}.
     *
     * @return false when the rig has no such bone, so a caller can leave the pose alone
     */
    public boolean apply(float deltaSeconds, Skeleton skeleton, ModelPose model, LocalPose local,
                         String rootBone, String tipBone, AnimDynamicsSettings settings,
                         List<AnimPhysSphericalLimit> sphericalLimits,
                         List<AnimPhysPlanarLimit> planarLimits) {
        settings.copyScaledInto(inModelUnits, modelUnitsPerBlock);
        if (needsRebuild || !chain.isBuilt()) {
            needsRebuild = false;
            builtThickness = inModelUnits.sphereCollisionRadius;
            if (!chain.build(skeleton, model, rootBone, tipBone, inModelUnits)) {
                return false;   // said by the editor, not by a log every frame
            }
        }
        collectLimits(skeleton, model, sphericalLimits, planarLimits);
        // ⚠️ Unreal's ExternalForce is a momentum per second on every body, which is exactly what
        // the travel injection already is — one push, applied the same way, so the two are summed
        // rather than plumbed separately (FAnimPhys::PhysicsUpdate: LinearMomentum += Force * dt)
        scratchPush.set(externalAcceleration).add(externalForce);
        substepsRun += chain.step(deltaSeconds, model, inModelUnits, gravity, scratchPush,
                angularVelocity, angularAcceleration, colliders);
        chain.writeLocal(skeleton, model, local);
        posesApplied++;
        return true;
    }

    /**
     * Puts this frame's limit balls where their bones are.
     *
     * <p>⚠️ Done <b>here</b> rather than beside the measurement, which is the one place this deviates
     * from Unreal. Unreal's cloth colliders are gathered in {@code PreUpdate} and are therefore a
     * frame behind; ours are read out of the very pose the chain is about to be checked against, so
     * a sphere on the head is exactly where the head is this frame. It costs nothing extra and it is
     * safe: the pose belongs to this rig, and reading it is what this call is already doing.
     */
    private void collectLimits(Skeleton skeleton, ModelPose model,
                               List<AnimPhysSphericalLimit> limits, List<AnimPhysPlanarLimit> planes) {
        colliders.clear();
        for (int i = 0; i < planes.size(); i++) {
            AnimPhysPlanarLimit plane = planes.get(i);
            if (!(plane.normal.lengthSquared() > 1.0E-8f)) {
                continue;   // a plane with no facing is not a plane
            }
            // the point goes through the rig's scale like a length; the normal is a direction and
            // is only turned, then normalised — a bone's matrix may carry a scale of its own
            scratchLimit.set(plane.offset).mul(modelUnitsPerBlock);
            scratchNormal.set(plane.normal);
            String planeBone = plane.bone.name();
            if (!planeBone.isEmpty()) {
                int joint = skeleton.indexOf(planeBone);
                if (joint < 0 || joint >= model.size()) {
                    continue;
                }
                model.matrix(joint).transformPosition(scratchLimit);
                model.matrix(joint).transformDirection(scratchNormal);
            }
            float length = scratchNormal.length();
            if (!(length > 1.0E-6f)) {
                continue;
            }
            scratchNormal.div(length);
            colliders.addPlane(scratchLimit, scratchNormal);
        }
        for (int i = 0; i < limits.size(); i++) {
            AnimPhysSphericalLimit limit = limits.get(i);
            if (!(limit.radius > 0f)) {
                continue;
            }
            // ⚠️ Authored in blocks, like everything else an author types, and used in model space —
            // so both the radius and the offset go through the rig's scale. A quarter-block ball on a
            // fox's head is otherwise about the size of one of its whiskers.
            float radius = limit.radius * modelUnitsPerBlock;
            scratchLimit.set(limit.offset).mul(modelUnitsPerBlock);
            String bone = limit.bone.name();
            if (bone.isEmpty()) {
                colliders.addSphere(scratchLimit, radius, limit.inner);
                continue;
            }
            int joint = skeleton.indexOf(bone);
            if (joint < 0) {
                continue;
            }
            model.matrix(joint).transformPosition(scratchLimit);
            colliders.addSphere(scratchLimit, radius, limit.inner);
        }
    }

    /**
     * The angular velocity that takes {@code from} to {@code to} in one step.
     *
     * <p>{@code 2·(Δq).xyz / dt} for the shorter arc, which is the small-angle form Chaos uses
     * ({@code FRotation3::CalculateAngularVelocity}) and is exact enough for one frame of a turn.
     */
    private Vector3f angularVelocityBetween(Quaternionf from, Quaternionf to, float inverseDt,
                                            Vector3f dest) {
        scratchQB.set(from).conjugate().premul(to);
        if (scratchQB.w < 0f) {
            scratchQB.set(-scratchQB.x, -scratchQB.y, -scratchQB.z, -scratchQB.w);
        }
        return dest.set(scratchQB.x, scratchQB.y, scratchQB.z).mul(2f * inverseDt);
    }

    private static void clamp(Vector3f vector, float max) {
        float length = vector.length();
        if (length > max && length > 1.0E-6f) {
            vector.mul(max / length);
        }
    }

    private static float uniformScale(Matrix4f matrix) {
        float scale = (float) Math.sqrt(matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01()
                + matrix.m02() * matrix.m02());
        return Float.isFinite(scale) && scale > 1.0E-4f ? scale : 1f;
    }

    /** The chain, for the editor's gizmo and for tests. It may not be built yet. */
    public AnimDynamicsChain chain() {
        return chain;
    }

    /**
     * How many model units one block is on this rig — see {@code AnimDynamicsSettings.copyScaledInto}.
     *
     * <p>One until the first frame has measured the rig, which is what the editor's gizmo falls back
     * to before anything has been drawn.
     */
    public float modelUnitsPerBlock() {
        return modelUnitsPerBlock;
    }

    /**
     * How many times this has edited a pose, and how many solver substeps that took.
     *
     * <p>⚠️ Not diagnostics for their own sake. "Wired up but never called" is the failure this
     * feature is most exposed to — it depends on the node being reached by the graph, on that graph
     * evaluating, and on the frame not having been skipped — and every one of those failing looks
     * exactly like a tail that is not moving much. A counter tells the two apart in one reading.
     */
    public int posesApplied() {
        return posesApplied;
    }

    public int substepsRun() {
        return substepsRun;
    }

    /** How many render-thread halves have run — the other half of "is this wired up". */
    public int framesMeasured() {
        return framesMeasured;
    }
}
