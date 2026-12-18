package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * One Anim Dynamics node, running: the state and the two halves of a frame, with nothing in it that knows about
 * entities, components or graphs. {@link AnimDynamicsChain} is the solver over a run of bones; this is what has to be
 * remembered around it between frames — the chain, the limit shapes, the rig's motion turned into the simulation's
 * space, the rig's scale, and which space that is.
 *
 * <ul>
 *   <li>{@link #measure} takes the rig's matrix into the level and the world's gravity, and {@link #sampleMotion} how that
 *       matrix has moved. Everything they read comes from outside the rig, so they belong on the thread that owns
 *       those — the render thread here; Unreal's {@code FAnimNode_AnimDynamics::PreUpdate} does the same for the same
 *       reason.
 *       They are two calls because they run on two clocks: gravity is a per-frame fact, but a ticked entity's motion
 *       is only true once a tick (see {@code sampleMotion}).
 *   <li>{@link #apply} takes a pose and edits it, reading nothing but that pose and what the two above left behind,
 *       which is what makes it safe on a worker.
 * </ul>
 *
 * <p>The chain works in whatever space its pose is in. This class chooses it ({@link AnimPhysSimSpaceType}) by
 * left-multiplying the whole incoming pose into that space before the step and reading the answer back from there; a
 * local transform is the same in any common space of parent and child, so the write-back does not care. The rig's
 * motion is measured on that space's world transform, so a chain simulated relative to a head bone feels the head
 * turning only by what {@code SimSpaceAngularAlpha} lets through, and a chain simulated in the world feels nothing but
 * its nailed root being dragged along.
 *
 * <p>Not thread-safe and not meant to be: one belongs to one chain on one rig, and the calls are ordered by the frame
 * rather than by a lock.
 */
public final class AnimDynamicsSim {

    private final AnimDynamicsChain chain = new AnimDynamicsChain();
    private final AnimDynamicsColliders colliders = new AnimDynamicsColliders();
    /**
     * The settings with their lengths in the space's units (the rig's, or blocks in World space) — see
     * {@code copyScaledInto}.
     */
    private final AnimDynamicsSettings inModelUnits = new AnimDynamicsSettings();
    /** The node's definition list the chain was built from, compared by identity: a new list means a rebuild. */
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

    private final Matrix4f lastRigToAnchor = new Matrix4f();
    /** Where in the level the matrices {@link #measure} was last handed are measured from. */
    private final Vector3d measuredFrom = new Vector3d();
    /** World space's zero: its coordinates are the level's less this, kept within {@link #REBASE} of the anchor. */
    private final Vector3d worldZero = new Vector3d();

    private ModelPose simPose;
    private boolean identitySpace = true;

    // previous-sample state, all on whichever thread calls sampleMotion
    private final Vector3f previousPosition = new Vector3f();
    private final Quaternionf previousRotation = new Quaternionf();
    private final Vector3f previousVelocity = new Vector3f();
    private final Vector3f previousAngularVelocity = new Vector3f();
    /** What the previous sample's matrix was measured from. */
    private final Vector3d sampledFrom = new Vector3d();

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
     * The rig was teleported. The next {@link #apply} carries every body from where the space was to where it is,
     * keeping its place against the rig and its momentum, and the next {@link #sampleMotion} starts measuring travel
     * from there instead of reading the jump as a blow. A chain in Component space, or relative to one of the rig's
     * own bones, has nothing to carry, its space having jumped with the rig; its travel alone is forgotten.
     *
     * @implNote Unreal's {@code FAnimNode_AnimDynamics::InitPhysics} for {@code ETeleportType::TeleportPhysics}
     *     ({@code AnimNode_AnimDynamics.cpp:1164-1193}): each body through the component space it had to the one it
     *     has, {@code PreviousCompWorldSpaceTM} set to now.
     */
    public void teleport() {
        teleportAsked = true;
        hasPrevious = false;
    }

    /** {@link #teleport} was asked and {@link #apply} has not yet carried the bodies. */
    private boolean teleportAsked;

    private final Matrix4f spaceBefore = new Matrix4f();
    private final Matrix4f spaceUndone = new Matrix4f();
    private final Matrix4f spaceMove = new Matrix4f();
    private final Quaternionf spaceTurn = new Quaternionf();

    /** The bodies through the jump from {@code before} to {@link #modelToSim}. */
    private void carryBodies(Matrix4f before) {
        modelToSim.mul(AffineInverse.of(before, spaceUndone), spaceMove);
        Rotations.of(spaceMove, spaceTurn);
        normalise(spaceTurn);
        for (int i = 0, n = chain.bodyCount(); i < n; i++) {
            chain.body(i).carry(spaceMove, spaceTurn);
        }
    }

    /**
     * The render-thread half, per frame: the world's gravity and the rig's scale, turned into the simulation's space —
     * what the rig is this frame, as opposed to how it moves, which is {@link #sampleMotion}'s and arrives on its own
     * clock.
     *
     * @param rigToWorld   the rig root's full matrix into the level, entity and all
     * @param modelToActor the rig root's matrix into the prefab it sits in — the Actor space
     * @param worldGravity blocks per second squared, positive
     */
    public void measure(Matrix4f rigToWorld, Matrix4f modelToActor, float worldGravity, AnimDynamicsSettings settings) {
        measure(LEVEL_ZERO, rigToWorld, modelToActor, worldGravity, settings, null);
    }

    /**
     * {@link #measure(Matrix4f, Matrix4f, float, AnimDynamicsSettings)}, and the wind each body is blown by this frame
     * when the chain feels the wind ({@link AnimDynamicsSettings#enableWind}).
     *
     * @param wind the level's wind, or an editor preview's own; null for none
     */
    public void measure(
            Matrix4f rigToWorld,
            Matrix4f modelToActor,
            float worldGravity,
            AnimDynamicsSettings settings,
            @Nullable WindQuery wind) {
        measure(LEVEL_ZERO, rigToWorld, modelToActor, worldGravity, settings, wind);
    }

    /** The same, the rig's matrix measured from {@code anchor} instead of the level's zero: a whole block near the rig. */
    public void measure(
            Vector3dc anchor,
            Matrix4f rigToAnchor,
            Matrix4f modelToActor,
            float worldGravity,
            AnimDynamicsSettings settings,
            @Nullable WindQuery wind) {
        framesMeasured++;
        measuredFrom.set(anchor);
        // not in spaceToWorld: sampleMotion calls that with the tick's matrix, and apply steps in the frame's
        lastRigToAnchor.set(rigToAnchor);

        actorSpace.set(modelToActor);
        // The rig's scale is not a detail. The import bakes its fit into the asset, so this is 1 on a rig
        // nothing scales, but anything that scales the rig into the world changes it, and every length and
        // acceleration crossing between the world and the simulation goes through it. Missed, a rig eighty
        // units tall (the Khronos fox in its own units) gets a gravity eighty times too small and a reset
        // distance eighty times too short, and the chain decides it has been teleported every frame.
        float scale = uniformScale(rigToAnchor);
        modelUnitsPerBlock = scale > 1.0E-4f ? 1f / scale : 1f;
        // Whether the scale is a reason to rebuild is decided only in apply, on the units it actually scaled
        // into: the space's, which World space pins to 1 however the rig is scaled. A second check here
        // compared the rig's units instead, so a World-space chain on a rig not exactly one unit to the block
        // rebuilt every frame, and since a rebuild puts every body back on the animation it never hung.
        // the space's own place in the world, from the pose the previous frame stepped in
        spaceToWorld(rigToAnchor, modelToActor, settings, simToWorld);
        Rotations.of(simToWorld, scratchQ);
        normalise(scratchQ);
        float spaceScale = uniformScale(simToWorld);
        if (!(spaceScale > 1.0E-4f)) {
            spaceScale = 1f;
        }
        // ---- gravity, turned out of the world and into the space ----
        if (settings.useGravityOverride) {
            scratchB.set(settings.gravityOverride);
            if (settings.gravityOverrideInSimSpace) {
                // already along the space's axes; only the units change — the space's, which in World
                // space are blocks whatever the rig is scaled by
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
        blow(settings, wind, spaceScale);
    }

    /**
     * Unreal's per-frame wind of {@code FAnimNode_AnimDynamics::PreUpdate} ({@code AnimNode_AnimDynamics.cpp:1406-1441})
     * with the force {@code FAnimPhys::InitializeBodyVelocity} makes of it ({@code AnimPhysicsSolver.cpp:878-893}):
     * each body's wind where it hangs, turned into the simulation's axes and units, times {@code 250} (Unreal's
     * "arbitrary scale … similar appearance between cloth and anim dynamics", per cm; 2.5 per block) and the node's
     * {@code WindScale}, times a random {@code WindAdaption} in [0, 2) drawn per body per frame.
     *
     * <p>Where it hangs is the body's last-step position in the chain's own space. Unreal reads that simulation-space
     * position as a component-space one and turns the wind into component space whatever the chain's space, so its
     * World-space chains feel the wind turn with the body; ours match it in Component space and are right in the others.
     * Switched off, the wind stops at once (Unreal never sets {@code bWindWasEnabled}, so its bodies keep their last wind
     * until the chain is rebuilt).
     */
    private void blow(AnimDynamicsSettings settings, @Nullable WindQuery query, float spaceScale) {
        int count = chain.isBuilt() ? chain.bodyCount() : 0;
        boolean on = settings.enableWind && query != null;
        for (int i = 0; i < count; i++) {
            AnimPhysBody body = chain.body(i);
            body.windEnabled = on;
            if (!on) {
                continue;
            }
            if (settings.simulationSpace == AnimPhysSimSpaceType.World) {
                // not through simToWorld's float offset from the anchor: large until apply rebases, after a long trip
                query.windAt(
                        worldZero.x + body.position.x,
                        worldZero.y + body.position.y,
                        worldZero.z + body.position.z,
                        windSample);
            } else {
                simToWorld.transformPosition(body.position, scratchA);
                query.windAt(
                        measuredFrom.x + scratchA.x,
                        measuredFrom.y + scratchA.y,
                        measuredFrom.z + scratchA.z,
                        windSample);
            }
            scratchB.set(windSample.directionX, windSample.directionY, windSample.directionZ)
                    .div(spaceScale);
            scratchQ.transformInverse(scratchB, scratchB).mul(windSample.speed * WIND_UNIT_SCALE * settings.windScale);
            float adaption = nextWindAdaption();
            if (scratchB.lengthSquared() > SMALL_WIND) {
                body.wind.set(scratchB).mul(adaption);
            } else {
                body.wind.zero();
            }
        }
    }

    /** Unreal's {@code WindUnitScale} of 250, for centimetres, in blocks. */
    static final float WIND_UNIT_SCALE = 2.5f;

    /** Unreal's {@code UE_SMALL_NUMBER} on the wind's squared length, cm²/s², in blocks */
    private static final float SMALL_WIND = 1.0e-12f;

    private final WindSample windSample = new WindSample();

    private static final AtomicInteger WIND_SEEDS = new AtomicInteger();

    /**
     * Xorshift: Unreal's {@code FMath::FRandRange(0, 2)} for each body each frame, allocating nothing. Seeded once per
     * simulation, so two chains side by side — two braids, a skirt's strands, a crowd — do not flutter in step, and one
     * chain's sequence is the same however often it runs.
     */
    private int windSeed = windSeedOf(WIND_SEEDS.getAndIncrement());

    /** A count turned into a seed xorshift can start from: spread over the bits, and never 0, where it would stay. */
    private static int windSeedOf(int count) {
        int seed = (count + 1) * 0x9E3779B9;
        seed ^= seed >>> 16;
        return seed == 0 ? 0x2545F491 : seed;
    }

    /** Starts the gusting sequence over from {@code seed}: two simulations given one seed gust alike. */
    public void seedWind(int seed) {
        windSeed = windSeedOf(seed);
    }

    private float nextWindAdaption() {
        int x = windSeed;
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        windSeed = x;
        return (x >>> 8) * (2f / (1 << 24));
    }

    /**
     * The simulation space's transform into the world, measured from {@link #measuredFrom}: where the chain's
     * coordinates sit in the level. The bone-relative spaces use the pose the previous frame stepped in — a frame late,
     * because this runs before this frame's pose exists. Not Unreal's: its bone-relative spaces read the bone off the
     * pose being evaluated ({@code GetSimToWorldSpaceTransform}).
     */
    private void spaceToWorld(
            Matrix4f rigToAnchor, Matrix4f modelToActor, AnimDynamicsSettings settings, Matrix4f dest) {
        switch (settings.simulationSpace) {
            case World ->
                dest.translation((float) (worldZero.x - measuredFrom.x), (float) (worldZero.y - measuredFrom.y), (float)
                        (worldZero.z - measuredFrom.z));
            case Actor -> dest.set(rigToAnchor).mul(AffineInverse.of(modelToActor, scratchMatrixB));
            case Component -> dest.set(rigToAnchor);
            default -> dest.set(rigToAnchor).mul(simToModel); // RootRelative / BoneRelative
        }
    }

    private final Matrix4f scratchMatrix = new Matrix4f();
    private final Matrix4f scratchMatrixB = new Matrix4f();

    /**
     * How the rig moved since the last sample: the simulation space's velocity, acceleration, angular velocity and
     * angular acceleration in the world, turned into the space and kept until the next sample. The frames in between
     * run on these numbers.
     *
     * <p>Injected because the simulation runs in its own space, where a character walking or turning has not moved: a
     * chain would hang perfectly still while its owner sprinted past. Unreal does the same with
     * {@code ComponentLinearAccScale}, {@code ComponentLinearVelScale} and {@code SimSpaceAngularAlpha} (all three
     * shipping at zero there): measure the space's motion in the world, turn it round, and apply it as the
     * pseudo-force of an accelerating frame. In {@code World} space there is nothing to inject: the space is the level,
     * and only the nailed root drags the chain along.
     *
     * <p>Sample where the motion is made, not where it is drawn. Unreal measures per frame because its actors move per
     * frame. A Minecraft entity moves per tick and is interpolated between ticks, so its drawn position is a line with
     * a corner twenty times a second: differentiated per frame the velocity is a staircase, and the acceleration is
     * zero except at the corners, where it is a whole tick's change of speed over one frame — a hammer blow at 60 fps,
     * three times harder at 180. So a caller with a ticked host passes the host's tick transform once per tick with a
     * tick's worth of seconds; a caller whose rig moves smoothly (a preview playing root motion) samples per frame.
     *
     * @param rigToWorld   the rig root's full matrix into the level at the moment of the sample
     * @param modelToActor the rig root's matrix into its prefab at the same moment
     * @param deltaSeconds the time since the previous sample
     */
    public void sampleMotion(
            Matrix4f rigToWorld, Matrix4f modelToActor, float deltaSeconds, AnimDynamicsSettings settings) {
        sampleMotion(LEVEL_ZERO, rigToWorld, modelToActor, deltaSeconds, settings);
    }

    /** The same, the rig's matrix measured from {@code anchor}, as {@link #measure} takes one. */
    public void sampleMotion(
            Vector3dc anchor,
            Matrix4f rigToAnchor,
            Matrix4f modelToActor,
            float deltaSeconds,
            AnimDynamicsSettings settings) {
        if (!(deltaSeconds > 0f)) {
            return;
        }
        externalAcceleration.zero();
        angularVelocity.zero();
        angularAcceleration.zero();
        if (settings.simulationSpace == AnimPhysSimSpaceType.World) {
            // the space is the level and does not move; an authored spin is all there is
            if (settings.simSpaceAngularAlpha > 0f) {
                angularVelocity.set(settings.externalAngularVelocity);
            }
            hasPrevious = false;
            noteSample(deltaSeconds);
            return;
        }
        spaceToWorld(rigToAnchor, modelToActor, settings, scratchMatrix);
        scratchMatrix.getTranslation(scratchA);
        Rotations.of(scratchMatrix, scratchQ);
        normalise(scratchQ);
        float scale = uniformScale(scratchMatrix);
        if (!(scale > 1.0E-4f)) {
            scale = 1f;
        }
        if (!hasPrevious) {
            hasPrevious = true;
            previousPosition.set(scratchA);
            sampledFrom.set(anchor);
            previousRotation.set(scratchQ);
            previousVelocity.zero();
            previousAngularVelocity.zero();
            noteSample(deltaSeconds);
            return;
        }

        float inverseDt = 1f / deltaSeconds;
        // ---- travel: the pseudo-force of an accelerating frame is minus its acceleration ----
        // the two samples' anchors are whole blocks apart, which a float holds exactly
        scratchA.sub(previousPosition, scratchB)
                .add((float) (anchor.x() - sampledFrom.x), (float) (anchor.y() - sampledFrom.y), (float)
                        (anchor.z() - sampledFrom.z))
                .mul(inverseDt); // world velocity
        previousPosition.set(scratchA);
        sampledFrom.set(anchor);
        scratchB.sub(previousVelocity, scratchA).mul(inverseDt); // world acceleration
        previousVelocity.set(scratchB);
        if (settings.componentLinearAccScale > 0f || settings.componentLinearVelScale > 0f) {
            // ComponentLinearAcc = simSpace(-acc) * accScale + simSpace(-vel) * velScale
            scratchA.mul(-settings.componentLinearAccScale / scale);
            scratchQ.transformInverse(scratchA, externalAcceleration);
            scratchB.mul(-settings.componentLinearVelScale / scale);
            scratchQ.transformInverse(scratchB, scratchA);
            externalAcceleration.add(scratchA);
            // The ceiling is authored in blocks and goes into the space's units the same way the lines above
            // take the acceleration (divided by `scale`), or the clamp bites at a different physical
            // acceleration on every rig not one unit to the block. copyScaledInto scales this field only in
            // the worker's copy, which this half never reads.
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

    // ---- what the last samples looked like, for a test that wants to know why a tail moved ----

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
     * The worker half: put the pose into the simulation's space, step the solver there, and write the chain's bones
     * into {@code local}.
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
        // Lengths go into the space's units: the rig's model units everywhere except World space, whose
        // coordinates are the level's blocks whatever the rig is scaled by
        float unitsPerBlock = settings.simulationSpace == AnimPhysSimSpaceType.World ? 1f : modelUnitsPerBlock;
        spaceUnitsPerBlock = unitsPerBlock;
        settings.copyScaledInto(inModelUnits, unitsPerBlock);
        // only the spaces left behind in the level: the rig's own spaces jumped with it, and a carry there would
        // move the bodies by how the animation moved the root or bone since the last frame
        boolean carry = teleportAsked
                && chain.isBuilt()
                && !needsRebuild
                && (settings.simulationSpace == AnimPhysSimSpaceType.World
                        || settings.simulationSpace == AnimPhysSimSpaceType.Actor);
        teleportAsked = false;
        if (carry) {
            spaceBefore.set(modelToSim);
        }
        ModelPose pose = intoSimulationSpace(skeleton, model, settings, carry);
        if (carry) {
            carryBodies(spaceBefore);
        }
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
            // Counted only when a chain was made: a failed build (a bound bone the rig has not got, the
            // commonest authoring mistake) re-enters this block every frame, and counting attempts would make
            // builds() climb for ever and turn "built once" from an invariant into a statistic.
            builds++;
        }
        if (settings.doUpdate) {
            collectLimits(skeleton, pose, sphericalLimits, planarLimits);
            // Unreal's ExternalForce is a momentum per second on every body (FAnimPhys::PhysicsUpdate:
            // LinearMomentum += Force * dt), which is what the travel injection already is, so the two are
            // summed rather than plumbed separately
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
    private ModelPose intoSimulationSpace(
            Skeleton skeleton, ModelPose model, AnimDynamicsSettings settings, boolean carried) {
        switch (settings.simulationSpace) {
            case World -> {
                followRig(carried);
                modelToSim
                        .set(lastRigToAnchor)
                        .translateLocal(
                                (float) (measuredFrom.x - worldZero.x), (float) (measuredFrom.y - worldZero.y), (float)
                                        (measuredFrom.z - worldZero.z));
            }
            case Actor -> modelToSim.set(actorSpace);
            case RootRelative -> AffineInverse.of(model.matrix(0), modelToSim);
            case BoneRelative -> {
                int bone = skeleton.indexOf(settings.relativeSpaceBone.name());
                AffineInverse.of(model.matrix(bone < 0 ? 0 : bone), modelToSim);
            }
            default -> modelToSim.identity();
        }
        identitySpace = settings.simulationSpace == AnimPhysSimSpaceType.Component;
        if (identitySpace) {
            simToModel.identity();
            return model;
        }
        AffineInverse.of(modelToSim, simToModel);
        if (simPose == null || simPose.size() != model.size()) {
            simPose = new ModelPose(model.size());
        }
        for (int j = 0; j < model.size(); j++) {
            modelToSim.mulAffine(model.matrix(j), simPose.matrix(j));
        }
        return simPose;
    }

    /**
     * Moves World space's zero to where the rig's matrix is measured from, once that is over {@link #REBASE} from it or
     * the bodies are carried. A carry takes them over from the space before by itself; otherwise they are moved back
     * by as much, keeping their place in the level.
     */
    private void followRig(boolean carried) {
        double dx = measuredFrom.x - worldZero.x;
        double dy = measuredFrom.y - worldZero.y;
        double dz = measuredFrom.z - worldZero.z;
        if (!carried && Math.abs(dx) <= REBASE && Math.abs(dy) <= REBASE && Math.abs(dz) <= REBASE) {
            return;
        }
        worldZero.set(measuredFrom);
        if (carried || !chain.isBuilt()) {
            return;
        }
        spaceMove.translation((float) -dx, (float) -dy, (float) -dz);
        spaceTurn.identity();
        for (int i = 0, n = chain.bodyCount(); i < n; i++) {
            chain.body(i).carry(spaceMove, spaceTurn);
        }
    }

    private static final Vector3dc LEVEL_ZERO = new Vector3d();

    /** Blocks along any axis the anchor may get from World space's zero before it is moved: a float is good to 2e-6 there. */
    private static final double REBASE = 16.0;

    /** The rig root's matrix into its prefab, as {@link #measure} last saw it — the Actor space. */
    private final Matrix4f actorSpace = new Matrix4f();
    /** The units {@link #apply} last scaled into: the space's, not always the model's. */
    private float spaceUnitsPerBlock = 1f;

    /**
     * Puts this frame's limit shapes where their bones are, in the simulation's space.
     *
     * <p>Done here, in the worker half, rather than beside the measurement: the shapes are read out of the very pose
     * the chain is about to be checked against, so a sphere on the head is exactly where the head is this frame.
     * Unreal's {@code UpdateLimits} does the same ({@code GetBoneTransformInSimSpace} on the pose being evaluated). It
     * costs nothing extra and is safe: the pose belongs to this rig, and reading it is what this call already does.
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
            // Authored in blocks like everything an author types, so both go through a scale: the radius is a
            // length in the space and takes the space's units; the offset takes the rig's, then rides on its
            // bone through that bone's matrix.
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
     * How many times the chain has been built from scratch: one for the life of a chain whose rows nobody is editing,
     * an invariant rather than a statistic. Building puts every body back where the animation has it
     * ({@link AnimDynamicsChain#build}), so a rebuild is a visible snap; a build per frame looks like a chain that will
     * not hang, flickering between pose and animation, and reads as a broken solver rather than as something
     * rebuilding it.
     */
    public int builds() {
        return builds;
    }

    // ---- arithmetic ----

    /**
     * Whether the rig has really been resized, as opposed to turned. The tolerance is the whole of it: this number is
     * {@code 1 / |first row of the rig's matrix|}, mathematically constant for anything not being scaled, but in floats
     * 1.0 ± an ULP or two, because a rotation row is built from a sine and a cosine. Compared with {@code !=} it held
     * while the body faced one way and broke on the frames it turned, and every break rebuilt the chain onto the
     * animation: a ribbon that flickered, jumped and reset to vertical while the mouse moved, and behaved while the
     * player only walked.
     *
     * <p>A thousandth is far below anything an author can mean and far above the noise.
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
