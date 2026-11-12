package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>One Anim Dynamics node, running.</b> The state and the two halves of a frame, with nothing in
 * it that knows about entities, components or graphs.
 *
 * <p>{@link AnimDynamicsChain} is the solver over a run of bones; this is everything around it that
 * has to be remembered between frames — the chain, the limit shapes, the rig's motion turned into the
 * simulation's own space, the rig's scale, and <b>which space that is</b>.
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
 * <h2>The simulation space</h2>
 *
 * <p>The chain works in whatever space its pose is in. This class chooses it
 * ({@link AnimPhysSimSpaceType}) by left-multiplying the whole incoming pose into that space before
 * the step and reading the answer back from there — a local transform is the same in any common
 * space of parent and child, so the write-back does not care. The rig's motion is then measured on
 * <i>that space's</i> world transform, so a chain simulated relative to a head bone feels the head
 * turning only by the amount {@code SimSpaceAngularAlpha} lets through, and a chain simulated in the
 * world feels nothing at all except its nailed root being dragged along.
 *
 * <p>⚠️ Not thread-safe and not meant to be: one of these belongs to one chain on one rig, and the
 * calls are ordered by the frame rather than by a lock.
 */
public final class AnimDynamicsSim {

    private final AnimDynamicsChain chain = new AnimDynamicsChain();
    private final AnimDynamicsColliders colliders = new AnimDynamicsColliders();
    /** The settings with their lengths turned into the rig's own units — see {@code copyScaledInto}. */
    private final AnimDynamicsSettings inModelUnits = new AnimDynamicsSettings();
    /** The body definitions the chain was built from, scaled — rebuilt when the node's list changes. */
    private List<AnimPhysBodyDefinition> builtFrom;

    private final ArrayList<AnimPhysBodyDefinition> scaledDefinitions = new ArrayList<>();
    private float modelUnitsPerBlock = 1f;
    private float builtScale = Float.NaN;
    private boolean builtChain = true;
    private boolean needsRebuild = true;

    /** What {@link #measure} leaves for {@link #apply}. */
    private final Vector3f gravity = new Vector3f();
    /** The authored external force, turned into the simulation's space — Unreal's {@code OrientedExternalForce}. */
    private final Vector3f externalForce = new Vector3f();

    private final Vector3f externalAcceleration = new Vector3f();
    private final Vector3f angularVelocity = new Vector3f();
    private final Vector3f angularAcceleration = new Vector3f();
    private final Vector3f scratchPush = new Vector3f();
    private final Vector3f scratchNormal = new Vector3f();

    // ---- the space ----
    /** Model space → simulation space for the pose being stepped; identity in Component space. */
    private final Matrix4f modelToSim = new Matrix4f();
    /** Its inverse, kept for the next frame's measurement, which runs before the pose exists. */
    private final Matrix4f simToModel = new Matrix4f();
    /** The simulation space's transform into the world this frame — what gravity and motion are measured against. */
    private final Matrix4f simToWorld = new Matrix4f();

    private final Matrix4f lastRigToWorld = new Matrix4f();
    private ModelPose simPose;
    private boolean identitySpace = true;

    // previous-sample state, all on whichever thread calls sampleMotion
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
    private float secondsApplied;
    private int substepsRun;
    private int framesMeasured;
    private int builds;

    /** Asks for the bodies to be rebuilt — the chain changed, or the rig did. */
    public void rebuild() {
        needsRebuild = true;
    }

    /** Forgets where the rig was, so the next sample measures no travel. For a reattach. */
    public void reset() {
        hasPrevious = false;
        needsRebuild = true;
    }

    /**
     * <b>The render-thread half, per frame</b>: the world's gravity and the rig's scale, turned into
     * the simulation's space — what the rig <i>is</i> this frame, as opposed to how it is moving,
     * which is {@link #sampleMotion}'s and arrives on its own clock.
     *
     * @param rigToWorld   the rig root's <b>full</b> matrix into the level, entity and all
     * @param modelToActor the rig root's matrix into the prefab it sits in — the Actor space
     * @param worldGravity blocks per second squared, positive
     */
    public void measure(Matrix4f rigToWorld, Matrix4f modelToActor, float worldGravity, AnimDynamicsSettings settings) {
        framesMeasured++;
        lastRigToWorld.set(rigToWorld);
        // ⚠️⚠️ The rig's scale is not a detail. glTF carries no unit convention, so a model's own
        // space can be anything — the Khronos fox is about eighty units tall where a Mixamo rig is
        // about one — and the import bakes "how many blocks is one of those" onto the rig's root
        // joint. Every length and every acceleration crossing between the world and the simulation
        // has to go through it, or a fox's tail gets a gravity eighty times too small and a reset
        // distance eighty times too short, and the chain decides it has been teleported every frame.
        float scale = uniformScale(rigToWorld);
        modelUnitsPerBlock = scale > 1.0E-4f ? 1f / scale : 1f;
        // ⚠️⚠️⚠️ Whether that scale is a reason to rebuild is decided in ONE place, and it is not this
        // one — {@link #apply} makes the same comparison against the same field, on the quantity it
        // actually recorded. There were two, and they did not agree: this one compared the RIG's units
        // per block, while apply records the SPACE's, which World space pins to 1 however the rig is
        // scaled. A World-space chain on a rig that was not exactly one unit to the block therefore
        // asked to be rebuilt every frame for ever — and a rebuild puts every body back on the
        // animation, so that chain simply never hung.
        // the space's own place in the world, from the pose the previous frame stepped in
        spaceToWorld(rigToWorld, modelToActor, settings, simToWorld);
        simToWorld.getUnnormalizedRotation(scratchQ);
        normalise(scratchQ);
        float spaceScale = uniformScale(simToWorld);
        if (!(spaceScale > 1.0E-4f)) {
            spaceScale = 1f;
        }
        // ---- gravity, turned out of the world and into the space ----
        if (settings.useGravityOverride) {
            scratchB.set(settings.gravityOverride);
            if (settings.gravityOverrideInSimSpace) {
                // already along the space's axes; only the units change — the SPACE's, which in
                // World space are blocks whatever the rig is scaled by
                gravity.set(scratchB).div(spaceScale);
            } else {
                scratchB.div(spaceScale);
                scratchQ.transformInverse(scratchB, gravity);
            }
        } else {
            scratchB.set(0f, -worldGravity / spaceScale, 0f);
            scratchQ.transformInverse(scratchB, gravity);
        }
        // and the authored push the same way — Unreal's TransformWorldVectorToSimSpace(ExternalForce)
        scratchB.set(settings.externalForce).div(spaceScale);
        scratchQ.transformInverse(scratchB, externalForce);
    }

    /**
     * The simulation space's transform into the world: where the chain's coordinates sit in the level.
     *
     * <p>Uses the pose the previous frame stepped in for the bone-relative spaces — a frame late, as
     * Unreal's {@code PreUpdate} is with its component transform, and for the same reason: this runs
     * before this frame's pose exists.
     */
    private void spaceToWorld(
            Matrix4f rigToWorld, Matrix4f modelToActor, AnimDynamicsSettings settings, Matrix4f dest) {
        switch (settings.simulationSpace) {
            case World -> dest.identity();
            case Actor -> {
                actorSpace.set(modelToActor);
                dest.set(rigToWorld).mul(scratchMatrixB.set(modelToActor).invertAffine());
            }
            case Component -> dest.set(rigToWorld);
            default -> dest.set(rigToWorld).mul(simToModel); // RootRelative / BoneRelative
        }
    }

    private final Matrix4f scratchMatrix = new Matrix4f();
    private final Matrix4f scratchMatrixB = new Matrix4f();

    /**
     * <b>How the rig moved</b> since the last sample: the simulation space's velocity, acceleration,
     * angular velocity and angular acceleration in the world, turned into the space and kept until
     * the next sample. The frames in between run on these numbers.
     *
     * <h2>⚠️ Why the rig's motion has to be injected at all</h2>
     *
     * <p>The simulation runs in its own space, so a character walking or turning has not moved as
     * far as the solver can see — a chain would hang perfectly still while its owner sprinted past.
     * Unreal solves it the same way and calls the knobs {@code ComponentLinearAccScale},
     * {@code ComponentLinearVelScale} and {@code SimSpaceAngularAlpha}: measure the space's motion
     * in the world, turn it round, and apply it as the pseudo-force of an accelerating frame. (⚠️
     * Unreal ships all three at <b>zero</b>.) In {@code World} space there is nothing to inject: the
     * space is the level, and only the nailed root drags the chain along.
     *
     * <h2>⚠️⚠️ Sample it where the motion is MADE, not where it is drawn</h2>
     *
     * <p>Unreal measures per frame because its actors move per frame. A Minecraft entity moves
     * <b>per tick</b> and is drawn between ticks by interpolation, so its rendered position is a
     * line with a corner in it twenty times a second. Differentiate that per frame and the velocity
     * is a staircase; differentiate twice and the acceleration is <i>zero everywhere except at the
     * corners</i>, where it is the whole tick's change of speed divided by one frame's sixteen
     * milliseconds — a hammer blow at 60 fps, three times harder at 180. A caller with a ticked host
     * therefore hands this the host's <b>tick</b> transform once per tick, with a tick's worth of
     * seconds; a caller whose rig moves smoothly (a preview playing root motion) samples per frame.
     *
     * @param rigToWorld   the rig root's full matrix into the level at the moment of the sample
     * @param modelToActor the rig root's matrix into its prefab at the same moment
     * @param deltaSeconds the time since the previous sample
     */
    public void sampleMotion(
            Matrix4f rigToWorld, Matrix4f modelToActor, float deltaSeconds, AnimDynamicsSettings settings) {
        if (!(deltaSeconds > 0f)) {
            return;
        }
        externalAcceleration.zero();
        angularVelocity.zero();
        angularAcceleration.zero();
        spaceToWorld(rigToWorld, modelToActor, settings, scratchMatrix);
        scratchMatrix.getTranslation(scratchA);
        scratchMatrix.getUnnormalizedRotation(scratchQ);
        normalise(scratchQ);
        float scale = uniformScale(scratchMatrix);
        if (!(scale > 1.0E-4f)) {
            scale = 1f;
        }
        if (settings.simulationSpace == AnimPhysSimSpaceType.World) {
            // the space is the level and does not move; an authored spin is all there is
            if (settings.simSpaceAngularAlpha > 0f) {
                angularVelocity.set(settings.externalAngularVelocity);
            }
            hasPrevious = false;
            noteSample(deltaSeconds);
            return;
        }
        if (!hasPrevious) {
            hasPrevious = true;
            previousPosition.set(scratchA);
            previousRotation.set(scratchQ);
            previousVelocity.zero();
            previousAngularVelocity.zero();
            noteSample(deltaSeconds);
            return;
        }

        float inverseDt = 1f / deltaSeconds;
        // ---- travel: the pseudo-force of an accelerating frame is minus its acceleration ----
        scratchA.sub(previousPosition, scratchB).mul(inverseDt); // world velocity
        previousPosition.set(scratchA);
        scratchB.sub(previousVelocity, scratchA).mul(inverseDt); // world acceleration
        previousVelocity.set(scratchB);
        if (settings.componentLinearAccScale > 0f || settings.componentLinearVelScale > 0f) {
            // ComponentLinearAcc = simSpace(-acc) * accScale + simSpace(-vel) * velScale
            scratchA.mul(-settings.componentLinearAccScale / scale);
            scratchQ.transformInverse(scratchA, externalAcceleration);
            scratchB.mul(-settings.componentLinearVelScale / scale);
            scratchQ.transformInverse(scratchB, scratchA);
            externalAcceleration.add(scratchA);
            // ⚠️⚠️ Into the SPACE's units, like everything else that crosses this boundary. The two
            // lines above divide the world acceleration by `scale` to get there, so a ceiling written
            // in blocks has to make the same trip — comparing a space-unit vector against an authored
            // number in blocks means the clamp bites at a different physical acceleration on every rig
            // that is not one unit to the block, which is the one thing an authored limit must not do.
            // (`copyScaledInto` already scales this field for the worker's copy; the game-thread half
            // never reached that copy, so it used the raw number.)
            clamp(externalAcceleration, settings.componentAppliedLinearAccClamp / scale);
        }

        // ---- turn: the angular velocity of the space, and its derivative ----
        if (settings.simSpaceAngularAlpha > 0f) {
            angularVelocityBetween(previousRotation, scratchQ, inverseDt, scratchA);
            clamp(scratchA, settings.maxAngularVelocity);
            scratchA.sub(previousAngularVelocity, scratchB).mul(inverseDt);
            previousAngularVelocity.set(scratchA);
            scratchA.add(settings.externalAngularVelocity); // a spin the author adds, in world space
            scratchA.mul(settings.simSpaceAngularAlpha);
            scratchB.mul(settings.simSpaceAngularAlpha);
            // into the space's own axes, which is where the solver's positions are
            scratchQ.transformInverse(scratchA, angularVelocity);
            scratchQ.transformInverse(scratchB, angularAcceleration);
            clamp(angularAcceleration, settings.maxAngularAcceleration);
        } else {
            previousAngularVelocity.zero();
        }
        previousRotation.set(scratchQ);
        noteSample(deltaSeconds);
    }

    private void noteSample(float deltaSeconds) {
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
     * <b>The worker half</b>: put the pose into the simulation's space, step the solver there, and
     * write the chain's bones into {@code local}.
     *
     * @param definitions the node's per-body setup, in blocks; the chain is rebuilt when the list changes
     * @return false when the rig has no such bone, so a caller can leave the pose alone
     */
    public boolean apply(
            float deltaSeconds,
            Skeleton skeleton,
            ModelPose model,
            LocalPose local,
            String rootBone,
            String tipBone,
            AnimDynamicsSettings settings,
            List<AnimPhysBodyDefinition> definitions,
            List<AnimPhysSphericalLimit> sphericalLimits,
            List<AnimPhysPlanarLimit> planarLimits) {
        // ⚠️ Lengths go into the SPACE's units: the rig's model units everywhere except World space,
        // whose coordinates are the level's blocks whatever the rig is scaled by
        float unitsPerBlock = settings.simulationSpace == AnimPhysSimSpaceType.World ? 1f : modelUnitsPerBlock;
        spaceUnitsPerBlock = unitsPerBlock;
        settings.copyScaledInto(inModelUnits, unitsPerBlock);
        ModelPose pose = intoSimulationSpace(skeleton, model, settings);
        if (definitions != builtFrom || settings.chain != builtChain || scaleChanged(unitsPerBlock)) {
            needsRebuild = true;
        }
        if (needsRebuild || !chain.isBuilt()) {
            needsRebuild = false;
            builtScale = unitsPerBlock;
            builtFrom = definitions;
            builtChain = settings.chain;
            scaledDefinitions.clear();
            for (int i = 0; i < definitions.size(); i++) {
                scaledDefinitions.add(definitions.get(i).scaled(unitsPerBlock));
            }
            if (!chain.build(skeleton, pose, rootBone, tipBone, settings.chain, inModelUnits, scaledDefinitions)) {
                return false; // said by the editor, not by a log every frame
            }
            // ⚠️ Counted only when one was actually made. A build that fails — a bound bone the rig has
            // not got, which is the commonest authoring mistake there is — leaves the chain unbuilt, so
            // the block above is re-entered every frame; counting the attempts would make {@link #builds}
            // climb for ever and turn "built once" from an invariant into a statistic.
            builds++;
        }
        if (settings.doUpdate) {
            collectLimits(skeleton, pose, sphericalLimits, planarLimits);
            // ⚠️ Unreal's ExternalForce is a momentum per second on every body, which is exactly what
            // the travel injection already is — one push, applied the same way, so the two are summed
            // rather than plumbed separately (FAnimPhys::PhysicsUpdate: LinearMomentum += Force * dt)
            scratchPush.set(externalAcceleration).add(externalForce);
            substepsRun += chain.step(
                    deltaSeconds,
                    pose,
                    inModelUnits,
                    gravity,
                    scratchPush,
                    angularVelocity,
                    angularAcceleration,
                    colliders);
        }
        chain.writeLocal(skeleton, pose, local);
        posesApplied++;
        secondsApplied += deltaSeconds;
        return true;
    }

    /**
     * The incoming pose, expressed in the simulation's space — the pose itself when that is the
     * rig's own space, a transformed copy otherwise. Also records {@link #modelToSim} and its
     * inverse for the next frame's measurement.
     */
    private ModelPose intoSimulationSpace(Skeleton skeleton, ModelPose model, AnimDynamicsSettings settings) {
        switch (settings.simulationSpace) {
            case World -> modelToSim.set(lastRigToWorld);
            case Actor -> modelToSim.set(actorSpace);
            case RootRelative -> modelToSim.set(model.matrix(0)).invertAffine();
            case BoneRelative -> {
                int bone = skeleton.indexOf(settings.relativeSpaceBone.name());
                modelToSim.set(model.matrix(bone < 0 ? 0 : bone)).invertAffine();
            }
            default -> modelToSim.identity();
        }
        identitySpace = settings.simulationSpace == AnimPhysSimSpaceType.Component;
        if (identitySpace) {
            simToModel.identity();
            return model;
        }
        simToModel.set(modelToSim).invertAffine();
        if (simPose == null || simPose.size() != model.size()) {
            simPose = new ModelPose(model.size());
        }
        for (int j = 0; j < model.size(); j++) {
            modelToSim.mulAffine(model.matrix(j), simPose.matrix(j));
        }
        return simPose;
    }

    /** The rig root's matrix into its prefab, as {@link #measure} last saw it — the Actor space. */
    private final Matrix4f actorSpace = new Matrix4f();
    /** The units {@link #apply} last scaled into: the space's, not always the model's. */
    private float spaceUnitsPerBlock = 1f;

    /**
     * Puts this frame's limit shapes where their bones are, in the simulation's space.
     *
     * <p>⚠️ Done <b>here</b> rather than beside the measurement, which is the one place this deviates
     * from Unreal. Unreal's cloth colliders are gathered in {@code PreUpdate} and are therefore a
     * frame behind; ours are read out of the very pose the chain is about to be checked against, so
     * a sphere on the head is exactly where the head is this frame. It costs nothing extra and it is
     * safe: the pose belongs to this rig, and reading it is what this call is already doing.
     */
    private void collectLimits(
            Skeleton skeleton, ModelPose model, List<AnimPhysSphericalLimit> limits, List<AnimPhysPlanarLimit> planes) {
        colliders.clear();
        for (int i = 0; i < planes.size(); i++) {
            AnimPhysPlanarLimit plane = planes.get(i);
            if (!(plane.normal.lengthSquared() > 1.0E-8f)) {
                continue; // a plane with no facing is not a plane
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
            } else if (!identitySpace) {
                modelToSim.transformPosition(scratchLimit);
                modelToSim.transformDirection(scratchNormal);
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
            // the radius is a length IN the space; the offset rides on a bone and goes through that bone's matrix
            float radius = limit.radius * spaceUnitsPerBlock;
            scratchLimit.set(limit.offset).mul(modelUnitsPerBlock);
            String bone = limit.bone.name();
            if (!bone.isEmpty()) {
                int joint = skeleton.indexOf(bone);
                if (joint < 0 || joint >= model.size()) {
                    continue; // a ball on a bone this rig has not got: not an error, just not there
                }
                model.matrix(joint).transformPosition(scratchLimit);
            } else if (!identitySpace) {
                modelToSim.transformPosition(scratchLimit);
            }
            colliders.addSphere(scratchLimit, radius, limit.inner);
        }
    }

    // ---- readbacks ----

    public AnimDynamicsChain chain() {
        return chain;
    }

    /**
     * How many model units one block is on this rig — see {@code AnimDynamicsSettings.copyScaledInto}.
     * 1 on any rig the importer fitted.
     */
    public float modelUnitsPerBlock() {
        return modelUnitsPerBlock;
    }

    /** The transform from the simulation's space back into the rig's — identity in Component space. For the gizmo. */
    public Matrix4f simToModel() {
        return simToModel;
    }

    public int posesApplied() {
        return posesApplied;
    }

    /** The time the applied poses were handed, summed — the same span of animation, however many frames it took. */
    public float secondsApplied() {
        return secondsApplied;
    }

    public int substepsRun() {
        return substepsRun;
    }

    public int framesMeasured() {
        return framesMeasured;
    }

    /**
     * <b>How many times the chain has been built from scratch.</b>
     *
     * <p>⚠️ One, for the life of a chain whose rows nobody is editing — and that is an <i>invariant</i>,
     * not a statistic. Building puts every body back exactly where the animation has it
     * ({@link AnimDynamicsChain#build}), so a rebuild is a visible snap: whatever the chain had swung
     * out to is gone that frame. A build per frame therefore looks like a chain that will not hang at
     * all, flickering between the pose and the animation, and it reads as the solver being broken
     * rather than as something rebuilding it.
     */
    public int builds() {
        return builds;
    }

    // ---- arithmetic ----

    /**
     * <b>Whether the rig has really been resized</b>, as opposed to having been turned.
     *
     * <p>⚠️⚠️⚠️ Compared with a tolerance, and the tolerance is the whole of it. This number is
     * {@code 1 / |first row of the rig's matrix|}, which is <i>mathematically</i> constant for anything
     * that is not being scaled — and in floats it is 1.0 ± an ULP or two, because a rotation matrix's
     * row is built from a sine and a cosine. Compared with {@code !=} it therefore held while the body
     * faced one way and broke on the frames it turned, and every break rebuilt the chain, which puts
     * every body back exactly where the animation has it.
     *
     * <p>What that looked like, from the session that found it: a ribbon that would not stay on the
     * body while the mouse moved, that flickered and jumped, that sometimes began to trail and then
     * <i>reset to vertical</i>, and that behaved perfectly as long as the player walked with the keys
     * and did not turn. One in about seven frames of turning was enough to produce all of it.
     *
     * <p>A thousandth is far below anything an author can mean — a rig resized by that much is the same
     * rig — and far above the noise.
     */
    private boolean scaleChanged(float unitsPerBlock) {
        return Math.abs(unitsPerBlock - builtScale) > Math.max(1.0E-4f, Math.abs(builtScale) * 1.0E-3f);
    }

    private static float uniformScale(Matrix4f matrix) {
        float x = matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01() + matrix.m02() * matrix.m02();
        float scale = (float) Math.sqrt(x);
        return Float.isFinite(scale) && scale > 1.0E-5f ? scale : 1f;
    }

    /** The angular velocity that takes {@code from} to {@code to} over the sample, in the axes both are in. */
    private Vector3f angularVelocityBetween(Quaternionf from, Quaternionf to, float inverseDt, Vector3f dest) {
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
}
