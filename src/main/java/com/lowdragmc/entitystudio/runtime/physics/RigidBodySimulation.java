package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationTiming;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityProxies;
import com.lowdragmc.minebox3d.mc.terrain.TerrainStreamer;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Filter;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.Overlaps;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.ThreadMode;
import com.lowdragmc.minebox3d.physics.WorldDef;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A Rigid Body node's physics (doc 56 §18) — Unreal's {@code ImmediatePhysics::FSimulation} as
 * {@code FAnimNode_RigidBody::EvaluateSkeletalControl_AnyThread} drives it, on MineBox3D: a world of its own per node
 * per graph instance, used by whichever thread evaluates the pose ({@link ThreadMode#EXCLUSIVE}), the bodies made by
 * {@link PhysicsAssetInstance} as the editor's simulation makes them.
 *
 * <p>In the world, not in the simulation space. Unreal simulates in its simulation space — the component's, or a
 * bone's — and gives back as much of the space's own moving as the Sim Space Settings say, as forces
 * ({@code FPBDMinEvolution::Integrate}). Every space simulates in world coordinates here: over a frame's steps the
 * bodies are swept along with the space by velocity, from where it was to where it is ({@link #sweep}; a jump puts them
 * there at once), which is the same simulation seen from the world, and the same forces are added in the space's frame.
 * What the world puts in ({@link #gather}) then stands still and is met on the way, as Unreal's world objects moving
 * through its space are, and a long way from spawn stays exact (Box3D is double).
 *
 * <p>The space's moving, once a tick. Its speed and change of speed come from the rig's place sampled once a tick
 * ({@link Feed#sample}), not frame to frame as Unreal's: a host moves per tick and is drawn along a straight line
 * between, so per frame its change of speed is all in one frame and clipped by the maximums at a frame-rate's whim. A
 * Base Bone Space's bone adds its own moving, frame to frame, as the animation moves it.
 */
public final class RigidBodySimulation implements RigidBodySolver {

    /** RBAN's {@code MaxDeltaSeconds} and {@code p.RigidBodyNode.MaxSubSteps}: a frame simulates 4/30 s at most */
    private static final float MAX_STEP = 1 / 30f;
    /** A game tick, what a radial force lasts */
    private static final float TICK_SECONDS = 1 / 20f;
    /** Seconds a radial push waits for a step before it is let go */
    private static final double STALE_RADIAL = 0.1;

    private static final int MAX_STEPS = 4;
    /**
     * The longest Box3D sub-step, the level's (a 1/60 s step in four). Box3D softens joints, limits and contacts to what a
     * sub-step can hold — joints at most {@code 0.25 / h} Hz — so a frame's step cut into four at 30 fps made every
     * joint half as stiff and a hanging chain sag four times as far. Cut finer instead: the same work a second at any
     * frame rate, the same stiffness.
     */
    private static final float MAX_SUB_STEP = 1 / 240f;
    /** Box3D's sub-steps a step at the least, MineBox3D level physics's */
    private static final int SUB_STEPS = 4;
    /** {@code p.Chaos.ImmPhys.DeltaTimeCount}: the frames the step length is averaged over */
    private static final int ROLLING_STEPS = 100;
    /** {@code p.Chaos.ImmPhys.SimSpace*Alpha} */
    private static final double CORIOLIS = 0.5, CENTRIFUGAL = 1, EULER = 1;
    /**
     * A space moving faster than this, blocks a second, or turning further in a frame, is put there with its bodies rather
     * than sweeping them: Box3D caps a body's speed at 400 blocks a second and its turn at 45° a step
     */
    private static final double MAX_SWEEP_SPEED = 200, MAX_SWEEP_TURN = Math.PI / 4;

    @Nullable
    private PhysicsWorld world;

    @Nullable
    private PhysicsAssetInstance bodies;

    @Nullable
    private PhysicsAsset builtFrom;

    @Nullable
    private Skeleton builtOn;

    private boolean builtDefaultSimulated, builtCcd, builtJoinedApart;
    /** Box3D damps the bodies: in World Space, where nothing carries them, there is nothing of theirs to keep apart */
    private boolean builtSolverDamped;

    private boolean evaluated;
    private double lastEvalTime;
    private float rollingStep = -1;

    // by body
    private int[] parentBody = new int[0];
    private float[] refPoseLength = new float[0];
    private boolean[] linearLocked = new boolean[0];
    private float[] mass = new float[0];
    private Matrix3f[] inertia = new Matrix3f[0];
    private Vector3f[] transferLinear = new Vector3f[0];
    private Vector3f[] transferAngular = new Vector3f[0];
    private boolean transferPending;

    private final Matrix4d modelToWorld = new Matrix4d();
    private final Matrix4d lastModelToWorld = new Matrix4d();
    private final Matrix4d worldToModel = new Matrix4d();
    private final Matrix4d space = new Matrix4d();
    private final Matrix4d lastSpace = new Matrix4d();
    private final Matrix4d spaceMoved = new Matrix4d();

    private boolean hasLastSpace;
    private final Matrix4d base = new Matrix4d();
    /** The base bone in model space last evaluation, and its speeds — Unreal's previous simulation space, for the bone's part */
    private final Vector3d lastBasePosition = new Vector3d();

    private final Quaterniond lastBaseRotation = new Quaterniond();
    private final Vector3d lastBaseVelocity = new Vector3d();
    private final Vector3d lastBaseSpin = new Vector3d();
    private int baseSamples;

    private final Plan plan = new Plan();

    @Nullable
    private volatile CompletableFuture<Void> pending;

    private volatile boolean closeRequested;
    private volatile boolean closed;
    private boolean faultLogged;
    private volatile Stats stats = Stats.NONE;

    // scratch
    private final Matrix4d m = new Matrix4d();
    private final Matrix4d n = new Matrix4d();
    private final Vector3d p = new Vector3d();
    private final Vector3d q = new Vector3d();
    private final Quaterniond qd = new Quaterniond();
    private final Quaternionf qf = new Quaternionf();
    private final Vector3f vf = new Vector3f();
    private final Vector3f wf = new Vector3f();

    /** What a frame's steps do, kept so a deferred step can run them after the frame has gone on */
    private static final class Plan {
        float step;
        int steps;
        final Vector3f gravity = new Vector3f();
        final Vector3f externalForce = new Vector3f();
        /** The pose source's radial pushes this frame (Unreal's {@code PendingRadialForces}) */
        List<RadialForce> radial = List.of();
        /** RBAN's older component acceleration ({@code ComponentLinearAccScale}…), in the space, to be times each mass */
        final Vector3d legacyAcceleration = new Vector3d();

        boolean legacy;
        /** Sim Space Settings on: {@code WorldAlpha > 0} */
        boolean spaceForces;

        final Matrix3d spaceTurn = new Matrix3d();
        final Vector3d spaceOrigin = new Vector3d();
        /** The space's moving, in its own frame */
        final Vector3d linearVelocity = new Vector3d();

        final Vector3d angularVelocity = new Vector3d();
        final Vector3d linearAcceleration = new Vector3d();
        final Vector3d angularAcceleration = new Vector3d();
        final Vector3d drag = new Vector3d();
        double dampingAlpha;

        /** The space moved since the last frame, its bodies swept along over the steps ({@link #sweep}) */
        boolean carrying;

        final Vector3d carryFrom = new Vector3d();
        final Vector3d carryTo = new Vector3d();
        final Quaterniond carryFromTurn = new Quaterniond();
        final Quaterniond carryToTurn = new Quaterniond();
    }

    @Override
    public void evaluate(
            RigidBodySettings settings,
            Skeleton skeleton,
            int baseBone,
            ModelPose input,
            float dt,
            Feed feed,
            @Nullable ModelPose velocityPose,
            BoneTransforms out) {
        if (closed || closeRequested) {
            return;
        }
        join();
        if (!feed.fed || feed.asset == null) {
            // nothing to simulate (no asset, or it went): no world is held for it
            letWorldGo();
            return;
        }
        lastUsed = FrameTime.worldSeconds();
        PhysicsWorld held = world();
        if (held == null) {
            return;
        }
        boolean launch = false;
        try (PhysicsWorld.Use ignored = held.use()) {
            if (!closeRequested) {
                launch = evaluateHeld(settings, skeleton, baseBone, input, dt, feed, velocityPose, out);
            }
        } catch (RuntimeException e) {
            if (!closeRequested) { // a close that took the world first is not a failure
                fault(e);
            }
            launch = false;
        }
        if (closeRequested) {
            closeIfFree();
        } else if (launch) {
            // after letting the world go: the step takes it on another thread
            pending = CompletableFuture.runAsync(this::stepDeferred, Util.backgroundExecutor());
        }
    }

    /**
     * Worlds every Rigid Body node together may hold: Box3D has 1024 a process, and the levels' own physics and the editor's
     * need some. Past it a node passes its pose through until one is let go — which a node not evaluated for
     * {@link #IDLE_SECONDS} of the world's time does ({@link #sweepIdle}, every frame, seen or not), so the ones holding them
     * are the ones being drawn.
     */
    static final int MAX_WORLDS = 512;

    private static final double IDLE_SECONDS = 5;
    private static final AtomicInteger LIVE = new AtomicInteger();
    /** The simulations holding a world, for the sweep; weakly, as a dropped graph is let go by MineBox3D's cleaner too */
    private static final Set<RigidBodySimulation> HOLDING = Collections.newSetFromMap(new WeakHashMap<>());

    /** How many worlds Rigid Body nodes hold now. */
    public static int liveWorlds() {
        return LIVE.get();
    }

    /**
     * Every simulation not evaluated for {@link #IDLE_SECONDS} of the world's time lets its world go — the client's frame
     * driver, every frame, on the render thread with no pose being evaluated: an entity off screen is not updated at all,
     * so nothing of its own would ever notice. Made again, from the animation, when it is evaluated again.
     */
    public static void sweepIdle() {
        double now = FrameTime.worldSeconds();
        RigidBodySimulation[] holding;
        synchronized (HOLDING) {
            holding = HOLDING.toArray(new RigidBodySimulation[0]);
        }
        for (RigidBodySimulation sim : holding) {
            CompletableFuture<Void> task = sim.pending;
            if (now - sim.lastUsed > IDLE_SECONDS && (task == null || task.isDone())) {
                sim.letWorldGo();
            }
        }
    }

    @Nullable
    private PhysicsWorld world() {
        if (world == null) {
            if (closeRequested || LIVE.incrementAndGet() > MAX_WORLDS) {
                if (!closeRequested) {
                    LIVE.decrementAndGet();
                }
                return null;
            }
            try {
                world = PhysicsWorld.create(new WorldDef()
                        .gravity(0, -32, 0)
                        // Unreal's immediate physics never sleeps (PBDMinEvolution): hair asleep would hang
                        // where it was
                        .enableSleep(false)
                        .workerCount(1)
                        .threadMode(ThreadMode.EXCLUSIVE));
                synchronized (HOLDING) {
                    HOLDING.add(this);
                }
            } catch (RuntimeException e) {
                LIVE.decrementAndGet();
                fault(e);
                return null;
            }
        }
        return world;
    }

    /** The world's time this was last evaluated at, for {@link #sweepIdle} */
    private volatile double lastUsed;

    /** Unreal's {@code EvaluateSkeletalControl_AnyThread} with the world held; true when a deferred step is to start. */
    private boolean evaluateHeld(
            RigidBodySettings s,
            Skeleton skeleton,
            int baseBone,
            ModelPose input,
            float dt,
            Feed feed,
            @Nullable ModelPose velocityPose,
            BoneTransforms out) {
        PhysicsAsset asset = feed.asset;
        modelToWorld.translation(feed.anchor).mul(m.set(feed.rigToAnchor));
        if (keepInput) {
            ModelPose kept = keptInput;
            if (kept == null || kept.size() != input.size()) {
                keptInput = kept = new ModelPose(input.size());
            }
            for (int i = 0; i < input.size(); i++) {
                kept.matrix(i).set(input.matrix(i));
            }
        }
        boolean first = !evaluated;
        evaluated = true;
        boolean reset = first || feed.reset;
        boolean teleport = feed.teleport;
        feed.teleport = false;
        feed.reset = false;
        if (bodies == null
                || builtFrom != asset
                || builtOn != skeleton
                || builtDefaultSimulated != s.useDefaultAsSimulated
                || builtCcd != s.allowCCD
                || builtJoinedApart != s.forceDisableCollisionBetweenConstraintBodies
                || builtSolverDamped != (s.simulationSpace == RigidBodySimulationSpace.WorldSpace)) {
            build(s, skeleton, input, feed);
            reset = true;
        } else if (refreshAsked) {
            // the asset edited in place: what changed is changed where the bodies are, or they are made again from
            // the animation when a body or a joint came or went
            refreshAsked = false;
            int edits = bodies.edits();
            if (!bodies.refresh()) {
                build(s, skeleton, input, feed);
                reset = true;
            } else if (bodies.edits() != edits) {
                lockedToParents(asset);
                // a body's type may have changed: which simulate is worked out again
                appliedOnly = null;
            }
        }
        steer(s, bodies);
        // Unreal's time-based reset: not evaluated for a while (off screen, a state not entered), what it holds
        // is stale
        if (s.evaluationResetTime > 0 && !first && feed.time - (lastEvalTime + dt) > s.evaluationResetTime) {
            reset = true;
        }
        lastEvalTime = feed.time;
        boolean worldSpace = s.simulationSpace == RigidBodySimulationSpace.WorldSpace;
        if (worldSpace
                && modelToWorld.getScale(p).lengthSquared()
                        < (double) s.worldSpaceMinimumScale * s.worldSpaceMinimumScale) {
            return false;
        }
        base.set(input.matrix(baseBone));
        spaceOf(s.simulationSpace, modelToWorld, base, space);
        // a base bone scaled to nothing leaves no space to carry the bodies in: the last whole one holds until it is
        // back, as Unreal's bodies stay where they are in the simulation space
        if (hasLastSpace && !Rotations.whole(space)) {
            space.set(lastSpace);
        }
        PhysicsAssetInstance b = bodies;
        // Unreal does not step the frame it reset in (bSimulateAnimPhysicsAfterReset off)
        boolean tick = !reset && dt > 0;
        plan.carrying = false;
        if (reset) {
            if (s.transferBoneVelocities && velocityPose != null && dt > 0) {
                captureTransfer(b, input, velocityPose, dt);
            }
            resetBodies(b, input);
            forgetMotion(feed);
        } else {
            if (!worldSpace && hasLastSpace && Rotations.whole(lastSpace)) {
                spaceMoved.set(space).mul(AffineInverse.of(lastSpace, n));
                if (tick && !teleport && sweeps(lastSpace, space, Math.min(dt, MAX_STEP * MAX_STEPS))) {
                    plan.carrying = true;
                    lastSpace.getTranslation(plan.carryFrom);
                    Rotations.of(lastSpace, plan.carryFromTurn);
                    space.getTranslation(plan.carryTo);
                    Rotations.of(space, plan.carryToTurn);
                } else {
                    carry(b, spaceMoved, true);
                }
            } else if (worldSpace && teleport) {
                // Unreal's TeleportPhysics: where they are against the character, at its new place
                carry(b, m.set(modelToWorld).mul(AffineInverse.of(lastModelToWorld, n)), false);
            }
            if (teleport) {
                measureRefPoseLengths(b);
                forgetMotion(feed);
            }
        }
        boolean deferred = s.simulationTiming == RigidBodySimulationTiming.Deferred;
        // a deferred World Space step is a frame old: it is drawn where it was against the character then (Unreal)
        // — but not after a reset or a jump, which put the bodies where the character is now (Unreal resets
        // PreviousCompWorldSpaceTM then)
        Matrix4d drawnFrom = AffineInverse.of(
                deferred && worldSpace && hasLastSpace && !reset && !teleport ? lastModelToWorld : modelToWorld,
                worldToModel);
        if (deferred && plan.carrying) {
            // not swept yet: drawn where the space's move will take them, as a carry before the step drew them
            drawnFrom.mul(spaceMoved);
        }
        lastSpace.set(space);
        lastModelToWorld.set(modelToWorld);
        hasLastSpace = true;

        if (tick) {
            plan(s, feed, b, baseBone, input, dt);
            b.setKinematicTargets(input, modelToWorld, plan.step * plan.steps);
            b.fadeGravity(input, modelToWorld);
            if (!deferred) {
                runSteps(b);
            }
        } else {
            noteBase(input, baseBone, dt, reset);
        }
        writeBack(s, b, input, drawnFrom, out);
        return tick && deferred;
    }

    // ---- making and resetting -------------------------------------------------------------------------------------

    private void build(RigidBodySettings s, Skeleton skeleton, ModelPose input, Feed feed) {
        // the old bodies only: what of the world was gathered stays, and this is still the evaluation it was
        if (bodies != null) {
            bodies.close();
            bodies = null;
        }
        transferPending = false;
        PhysicsAssetInstance.Settings settings = new PhysicsAssetInstance.Settings();
        settings.simulate = s.useDefaultAsSimulated;
        settings.allowCcd = s.allowCCD;
        settings.disableJoinedCollision = s.forceDisableCollisionBetweenConstraintBodies;
        settings.solverDamping = s.simulationSpace == RigidBodySimulationSpace.WorldSpace;
        settings.constraintProfile = profile;
        // the feed's as it is when asked: an asset edited in place hands new ones over to its bodies' refresh
        settings.materials = ref -> feed.materials.get(ref);
        PhysicsAssetInstance b =
                PhysicsAssetInstance.create(world, feed.asset, skeleton, input, modelToWorld, settings);
        bodies = b;
        builtFrom = feed.asset;
        builtOn = skeleton;
        builtDefaultSimulated = s.useDefaultAsSimulated;
        builtCcd = s.allowCCD;
        builtJoinedApart = s.forceDisableCollisionBetweenConstraintBodies;
        builtSolverDamped = settings.solverDamping;
        appliedProfile = profile;
        appliedOnly = UNSET;
        refreshAsked = false;
        int count = b.bodyCount();
        parentBody = new int[count];
        refPoseLength = new float[count];
        linearLocked = new boolean[count];
        mass = new float[count];
        inertia = new Matrix3f[count];
        transferLinear = new Vector3f[count];
        transferAngular = new Vector3f[count];
        sweptLinear = new Vector3f[count];
        transferPending = false;
        int[] bodyOfJoint = new int[skeleton.jointCount()];
        Arrays.fill(bodyOfJoint, -1);
        for (int i = 0; i < count; i++) {
            bodyOfJoint[b.boneOf(i)] = i;
        }
        for (int i = 0; i < count; i++) {
            // Unreal's ParentBodyIndex: the nearest bone above with a body
            int parent = -1;
            for (int joint = skeleton.joint(b.boneOf(i)).parent();
                    joint >= 0 && parent < 0;
                    joint = skeleton.joint(joint).parent()) {
                parent = bodyOfJoint[joint];
            }
            parentBody[i] = parent;
            transferLinear[i] = new Vector3f();
            transferAngular[i] = new Vector3f();
            sweptLinear[i] = new Vector3f();
            inertia[i] = new Matrix3f();
        }
        lockedToParents(feed.asset);
        weigh(b);
        rollingStep = -1;
    }

    /**
     * Each body's mass and inertia, and what the world's streamers bring in around it — what its asset says it meets, if
     * it simulates. Again whenever which bodies simulate or what they are changes.
     */
    private void weigh(PhysicsAssetInstance b) {
        MassData data = new MassData();
        for (int i = 0; i < b.bodyCount(); i++) {
            PhysicsBody source = b.bodySource(i);
            boolean meets = b.isSimulating(i) && source.collisionEnabled;
            LevelBodies.setNeedsTerrain(b.body(i), meets && source.collideBlocks);
            LevelBodies.setPushedByEntities(b.body(i), meets && source.collideEntities);
            mass[i] = 0;
            inertia[i].zero();
            if (b.isSimulating(i)) {
                b.body(i).massData(data);
                mass[i] = data.mass;
                inertia[i].set(data.inertia);
            }
        }
    }

    private void lockedToParents(PhysicsAsset asset) {
        for (int i = 0; i < linearLocked.length; i++) {
            linearLocked[i] = lockedToParent(asset, bodies.bodySource(i));
        }
    }

    /** Unreal's {@code BodyAnimData.LinearXMotion…}: the constraint it hangs from holds it in place on all three axes. */
    private static boolean lockedToParent(PhysicsAsset asset, PhysicsBody body) {
        for (PhysicsConstraint constraint : asset.constraints) {
            if (constraint.childBone.equals(body.bone)) {
                ConstraintProfile p = constraint.profile;
                return p.linearXMotion == JointMotion.LOCKED
                        && p.linearYMotion == JointMotion.LOCKED
                        && p.linearZMotion == JointMotion.LOCKED;
            }
        }
        return false;
    }

    /** Unreal's {@code ResetPhysics}: every body at its bone in the pose coming in, still. */
    private void resetBodies(PhysicsAssetInstance b, ModelPose input) {
        for (int i = 0; i < b.bodyCount(); i++) {
            Body body = b.body(i);
            m.set(modelToWorld).mul(n.set(input.matrix(b.boneOf(i))));
            Rotations.of(m, qd);
            body.setTransform(m.m30(), m.m31(), m.m32(), qf.set(qd));
            if (body.type() != BodyType.STATIC) {
                body.setLinearVelocity(0, 0, 0);
                body.setAngularVelocity(0, 0, 0);
            }
        }
        measureRefPoseLengths(b);
    }

    /** Unreal's {@code RefPoseLength}: how far each body is from the one above it now. */
    private void measureRefPoseLengths(PhysicsAssetInstance b) {
        for (int i = 0; i < b.bodyCount(); i++) {
            int parent = parentBody[i];
            refPoseLength[i] = parent < 0
                    ? 0
                    : (float) b.body(i).position(p).distance(b.body(parent).position(q));
        }
    }

    /** Unreal's bone velocity transfer: each simulated body's speed from the pose kept to the one coming in. */
    private void captureTransfer(PhysicsAssetInstance b, ModelPose input, ModelPose before, float dt) {
        Quaterniond was = new Quaterniond(), now = new Quaterniond();
        for (int i = 0; i < b.bodyCount(); i++) {
            if (!b.isSimulating(i)) {
                continue;
            }
            int joint = b.boneOf(i);
            m.set(modelToWorld).mul(n.set(before.matrix(joint)));
            m.getTranslation(p);
            Rotations.of(m, was);
            m.set(modelToWorld).mul(n.set(input.matrix(joint)));
            m.getTranslation(q);
            Rotations.of(m, now);
            transferLinear[i].set(q.sub(p).div(dt));
            angularVelocity(was, now, dt, p);
            transferAngular[i].set(p);
        }
        transferPending = true;
    }

    /** The space's history let go: after a reset or a jump it starts again from here. */
    private void forgetMotion(Feed feed) {
        feed.samples = Math.min(feed.samples, 1);
        baseSamples = 0;
    }

    /** Whether a space that moved from {@code from} to {@code to} in a frame moved as a body does, not jumped. */
    private static boolean sweeps(Matrix4d from, Matrix4d to, float seconds) {
        Vector3d a = from.getTranslation(new Vector3d()), b = to.getTranslation(new Vector3d());
        Quaterniond turn = Rotations.of(to, new Quaterniond())
                .mul(Rotations.of(from, new Quaterniond()).conjugate());
        return a.distance(b) <= MAX_SWEEP_SPEED * seconds
                && 2 * Math.acos(Math.min(1, Math.abs(turn.w))) <= MAX_SWEEP_TURN;
    }

    /** Carries every body by {@code delta}: with their speeds turned, when they are speeds in the space. */
    private void carry(PhysicsAssetInstance b, Matrix4d delta, boolean turnSpeeds) {
        Quaterniond turn = Rotations.of(delta, new Quaterniond());
        Quaterniond rotation = new Quaterniond();
        for (int i = 0; i < b.bodyCount(); i++) {
            Body body = b.body(i);
            body.position(p);
            delta.transformPosition(p);
            body.rotation(qf);
            rotation.set(qf.x, qf.y, qf.z, qf.w).premul(turn);
            if (turnSpeeds && body.type() == BodyType.DYNAMIC) {
                body.linearVelocity(vf);
                body.angularVelocity(wf);
                q.set(vf.x, vf.y, vf.z);
                turn.transform(q);
                Vector3d spin = new Vector3d(wf.x, wf.y, wf.z);
                turn.transform(spin);
                body.setTransform(p.x, p.y, p.z, qf.set(rotation));
                body.setLinearVelocity((float) q.x, (float) q.y, (float) q.z);
                body.setAngularVelocity((float) spin.x, (float) spin.y, (float) spin.z);
            } else {
                body.setTransform(p.x, p.y, p.z, qf.set(rotation));
            }
        }
    }

    // ---- the world around (Enable World Geometry) -------------------------------------------------------------------

    /**
     * Unreal's {@code UpdateWorldGeometry} / {@code CollectWorldObjects}, on the game thread: what of the level the bodies
     * may meet, into this world, one way — it pushes them, they push nothing. Which kinds each body meets is its asset's
     * (blocks, rigid bodies, entities); gathered are the kinds some simulated body meets. The blocks come in through
     * MineBox3D's {@link TerrainStreamer} (a section at a time; a changed block changes its cell), the entities as
     * {@link EntityProxies} make them for the level's own physics (its shapes and its exclusions — and here the host, what
     * it rides and what rides it — once a tick as there), the level's rigid bodies as kinematic copies following them.
     * All of it within Unreal's cached bounds: the bodies' own grown by {@code CachedBoundsScale}, taken again only when
     * the bodies leave it.
     */
    @Override
    public void gather(RigidBodySettings s, Feed feed) {
        if (closed || closeRequested) {
            return;
        }
        boolean wanted = s.enableWorldGeometry && feed.level instanceof Level && bodies != null && world != null;
        if (!wanted && terrain == null && entities == null && copies.isEmpty()) {
            return;
        }
        join();
        PhysicsWorld held = world;
        if (held == null) {
            return;
        }
        try (PhysicsWorld.Use ignored = held.use()) {
            if (!wanted || feed.level != gatheredFrom) {
                dropWorld();
            }
            if (wanted && bodies != null) {
                gatheredFrom = feed.level;
                gatherHeld(s, feed, (Level) feed.level, bodies);
            }
        } catch (RuntimeException e) {
            if (!closeRequested) {
                fault(e);
            }
        }
    }

    private void gatherHeld(RigidBodySettings s, Feed feed, Level level, PhysicsAssetInstance b) {
        boolean blocks = false, entityKinds = false, rigid = false;
        float[] box = new float[6];
        float[] around = {
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        };
        for (int i = 0; i < b.bodyCount(); i++) {
            PhysicsBody source = b.bodySource(i);
            if (!b.isSimulating(i) || !source.collisionEnabled) {
                continue;
            }
            blocks |= source.collideBlocks;
            entityKinds |= source.collideEntities;
            rigid |= source.collideRigidBodies;
            b.body(i).bounds(box);
            for (int k = 0; k < 3; k++) {
                around[k] = Math.min(around[k], box[k]);
                around[k + 3] = Math.max(around[k + 3], box[k + 3]);
            }
        }
        if (!(around[0] <= around[3])) {
            dropWorld();
            return;
        }
        if (!cachedValid || !inside(around, cached)) {
            // Unreal's cache: the bodies' bounds grown about their centre, gathered again once they leave it
            float grow = Math.max(1f, Math.min(2f, s.cachedBoundsScale));
            for (int k = 0; k < 3; k++) {
                float centre = (around[k] + around[k + 3]) / 2, half = (around[k + 3] - around[k]) / 2 * grow + 0.25f;
                cached[k] = centre - half;
                cached[k + 3] = centre + half;
            }
            cachedValid = true;
        }
        AABB cachedBox = new AABB(cached[0], cached[1], cached[2], cached[3], cached[4], cached[5]);
        PhysicsWorld held = b.world();
        if (blocks) {
            if (terrain == null) {
                terrain = new TerrainStreamer(level, held);
            }
            terrain.request(cachedBox, 2);
            terrain.update();
        } else if (terrain != null) {
            terrain.close();
            terrain = null;
        }
        if (entityKinds) {
            if (entities == null) {
                entities = new EntityProxies(level, held);
                entities.settings().pushEntities(false);
                entitiesTick = Long.MIN_VALUE;
            }
            // once a tick, as the level's own physics reads them: a proxy is driven over a tick to where its entity is
            long tick = level.getGameTime();
            if (tick != entitiesTick) {
                entitiesTick = tick;
                entities.update(1 / 20f);
                ignoreOwn(feed.host instanceof Entity host ? host : null);
            }
        } else if (entities != null) {
            entities.close();
            entities = null;
        }
        if (rigid) {
            copyBodies(level, cachedBox, feed);
        } else {
            dropCopies();
        }
    }

    /** The host, what it rides and what rides it are never met: their proxies collide with nothing. */
    private void ignoreOwn(@Nullable Entity host) {
        if (host == null || entities == null) {
            return;
        }
        ignore(host);
        for (Entity vehicle = host.getVehicle(); vehicle != null; vehicle = vehicle.getVehicle()) {
            ignore(vehicle);
        }
        for (Entity rider : host.getIndirectPassengers()) {
            ignore(rider);
        }
    }

    private void ignore(Entity entity) {
        Body proxy = entities.proxyOf(entity);
        if (proxy == null || !proxy.isValid()) {
            return;
        }
        Filter filter = new Filter();
        for (Shape shape : proxy.shapes()) {
            shape.filter(filter);
            if (filter.maskBits != 0) {
                shape.setFilter(filter.categoryBits, 0, filter.groupIndex, false);
            }
        }
    }

    /** The level's rigid bodies in the cache, as kinematic copies driven to where theirs are drawn. */
    private void copyBodies(Level level, AABB box, Feed feed) {
        LevelPhysics levelPhysics = LevelPhysics.existing(level);
        if (levelPhysics == null || levelPhysics.world().owner() != Thread.currentThread()) {
            dropCopies();
            return;
        }
        PhysicsWorld from = levelPhysics.world();
        int found = from.overlapAABB(
                box.minX,
                box.minY,
                box.minZ,
                box.maxX,
                box.maxY,
                box.maxZ,
                new QueryFilter(-1L, ~(CollisionCategories.TERRAIN | CollisionCategories.ENTITY)),
                overlaps);
        Set<Body> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        Entity host = feed.host instanceof Entity entity ? entity : null;
        for (int i = 0; i < found; i++) {
            Shape shape = overlaps.shape(i);
            // a sensor is a region, nothing to collide with — and the level's world holds every hurt box as one: a
            // body was made for each and thrown away again, every frame
            Body source = shape == null || shape.isSensor() ? null : shape.body();
            // nor the host's own — a solid collider on it, its ragdoll — as its proxy is not: a skirt does not meet the
            // shield its own arm carries. Before `seen`, so a copy made of one is let go
            if (source == null
                    || !source.isValid()
                    || host != null && LevelBodies.ignores(source, host)
                    || !seen.add(source)
                    || EntityProxies.entityOf(source) != null) {
                continue;
            }
            source.renderPosition(feed.partialTick, at);
            source.renderRotation(feed.partialTick, turn);
            Body copy = copies.get(source);
            if (copy == null) {
                copy = copyOf(source, at, turn);
                if (copy == null) {
                    continue;
                }
                copies.put(source, copy);
            } else if (feed.frameSeconds > 0 && copy.position(q).distanceSquared(at) < 16) {
                copy.setTargetTransform(at.x, at.y, at.z, turn, feed.frameSeconds);
            } else {
                copy.setTransform(at.x, at.y, at.z, turn);
            }
        }
        for (var it = copies.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (!seen.contains(entry.getKey())) {
                if (entry.getValue().isValid()) {
                    entry.getValue().destroy();
                }
                it.remove();
            }
        }
    }

    /** A kinematic body of {@code source}'s shapes — those Box3D can make again from their numbers (not meshes). */
    @Nullable
    private Body copyOf(Body source, Vector3d at, Quaternionf turn) {
        Body copy = world.createBody(new BodyDef()
                .type(BodyType.KINEMATIC)
                .position(at.x, at.y, at.z)
                .rotation(turn)
                .name("level body"));
        Filter filter = new Filter();
        for (Shape shape : source.shapes()) {
            Geometry geometry = shape.geometry();
            if (shape.isSensor() || geometry instanceof Geometry.Mesh || geometry instanceof Geometry.HeightField) {
                continue;
            }
            shape.filter(filter);
            // a rigid body to the asset's bodies, whatever it is in the level
            long category = filter.categoryBits
                    & ~(CollisionCategories.TERRAIN | CollisionCategories.ENTITY | PhysicsAssetInstance.BODY_CATEGORY);
            ShapeDef def = new ShapeDef().filter(category == 0 ? 1L : category, PhysicsAssetInstance.BODY_CATEGORY, 0);
            def.enableContactEvents = false;
            copy.createShape(def, geometry);
        }
        if (copy.shapes().isEmpty()) {
            copy.destroy();
            return null;
        }
        return copy;
    }

    private void dropCopies() {
        for (Body copy : copies.values()) {
            if (copy.isValid()) {
                copy.destroy();
            }
        }
        copies.clear();
    }

    /** Everything gathered let go, the world held. */
    private void dropWorld() {
        if (terrain != null) {
            terrain.close();
            terrain = null;
        }
        if (entities != null) {
            entities.close();
            entities = null;
        }
        dropCopies();
        cachedValid = false;
        gatheredFrom = null;
    }

    private static boolean inside(float[] box, float[] cache) {
        return box[0] >= cache[0]
                && box[1] >= cache[1]
                && box[2] >= cache[2]
                && box[3] <= cache[3]
                && box[4] <= cache[4]
                && box[5] <= cache[5];
    }

    @Nullable
    private TerrainStreamer terrain;

    @Nullable
    private EntityProxies entities;

    private long entitiesTick = Long.MIN_VALUE;

    @Nullable
    private Object gatheredFrom;

    private final Map<Body, Body> copies = new IdentityHashMap<>();
    private final Overlaps overlaps = new Overlaps(64);
    private final float[] cached = new float[6];
    private boolean cachedValid;

    // ---- the space --------------------------------------------------------------------------------------------------

    /** Unreal's {@code SpaceToWorldTransform}. */
    private static void spaceOf(RigidBodySimulationSpace kind, Matrix4d modelToWorld, Matrix4d base, Matrix4d dest) {
        switch (kind) {
            case WorldSpace -> dest.identity();
            case ComponentSpace -> dest.set(modelToWorld);
            case BaseBoneSpace -> dest.set(modelToWorld).mul(base);
        }
    }

    /** What the frame's steps will do (Unreal's {@code EvaluateSkeletalControl_AnyThread}), into {@link #plan}. */
    private void plan(RigidBodySettings s, Feed feed, PhysicsAssetInstance b, int baseBone, ModelPose input, float dt) {
        Plan plan = this.plan;
        // Unreal's step: the frame's time, outliers cut, in steps near the average frame
        float simulated = Math.min(dt, MAX_STEP * MAX_STEPS);
        rollingStep = rollingStep < 0
                ? Math.min(simulated, MAX_STEP)
                : Math.min(rollingStep + (simulated - rollingStep) / ROLLING_STEPS, MAX_STEP);
        plan.steps = Math.max(1, Math.min(MAX_STEPS, Math.round(simulated / rollingStep)));
        plan.step = simulated / plan.steps;
        if (s.useOverrideWorldGravity) {
            plan.gravity.set(s.overrideWorldGravity);
        } else {
            plan.gravity.set(feed.gravity);
        }
        plan.externalForce.set(s.externalForce);
        // what came in since the last step, but no older than a couple of ticks: Unreal's last a tick, and a node not
        // stepped for a while (off screen, a state not entered) would otherwise take a blast long past
        List<RadialForce> radial = new ArrayList<>();
        for (RadialForce force : feed.radialForces) {
            if (feed.time - force.time() <= STALE_RADIAL) {
                radial.add(force);
            }
        }
        feed.radialForces.clear();
        plan.radial = radial;

        boolean worldSpace = s.simulationSpace == RigidBodySimulationSpace.WorldSpace;
        Quaterniond spaceTurn = Rotations.of(space, new Quaterniond());
        plan.spaceTurn.set(spaceTurn);
        space.getTranslation(plan.spaceOrigin);

        // the character's moving, once a tick
        Vector3d linear = new Vector3d(),
                angular = new Vector3d(),
                linearAcc = new Vector3d(),
                angularAcc = new Vector3d();
        hostMotion(feed, linear, angular, linearAcc, angularAcc);

        // transferred speeds go in on the first step after a reset, and the older component acceleration then
        // does not (Unreal's is the transfer's else)
        boolean transferred = transferPending;
        if (transferPending) {
            transferPending = false;
            for (int i = 0; i < b.bodyCount(); i++) {
                if (b.isSimulating(i)) {
                    Body body = b.body(i);
                    body.setLinearVelocity(transferLinear[i].x, transferLinear[i].y, transferLinear[i].z);
                    body.setAngularVelocity(transferAngular[i].x, transferAngular[i].y, transferAngular[i].z);
                }
            }
        }
        plan.legacy = false;
        if (!transferred && !worldSpace && (!isZero(s.componentLinearVelScale) || !isZero(s.componentLinearAccScale))) {
            // RBAN's older way: against the character's speed and change of speed, per axis of the space, clamped
            Vector3d a = plan.legacyAcceleration;
            Vector3d v = spaceTurn.transformInverse(new Vector3d(linear).negate());
            Vector3d acc = spaceTurn.transformInverse(new Vector3d(linearAcc).negate());
            a.set(
                    v.x * s.componentLinearVelScale.x + acc.x * s.componentLinearAccScale.x,
                    v.y * s.componentLinearVelScale.y + acc.y * s.componentLinearAccScale.y,
                    v.z * s.componentLinearVelScale.z + acc.z * s.componentLinearAccScale.z);
            Vector3f clamp = s.componentAppliedLinearAccClamp;
            if (!isZero(clamp)) {
                a.set(clampAxis(a.x, clamp.x), clampAxis(a.y, clamp.y), clampAxis(a.z, clamp.z));
            }
            plan.legacy = true;
        }

        // Unreal's CalculateSimulationSpaceMotion
        noteBase(input, baseBone, dt, false);
        plan.spaceForces = s.simSpaceWorldAlpha > 0;
        plan.linearVelocity.zero();
        plan.angularVelocity.zero();
        plan.linearAcceleration.zero();
        plan.angularAcceleration.zero();
        plan.drag.set(s.simSpaceExternalLinearDrag.x, s.simSpaceExternalLinearDrag.y, s.simSpaceExternalLinearDrag.z);
        plan.dampingAlpha = s.simSpaceDampingAlpha;
        if (!plan.spaceForces) {
            return;
        }
        if (worldSpace) {
            plan.linearVelocity.set(
                    s.simSpaceExternalLinearVelocity.x,
                    s.simSpaceExternalLinearVelocity.y,
                    s.simSpaceExternalLinearVelocity.z);
            plan.angularVelocity.set(
                    s.simSpaceExternalAngularVelocity.x,
                    s.simSpaceExternalAngularVelocity.y,
                    s.simSpaceExternalAngularVelocity.z);
            return;
        }
        if (s.simulationSpace == RigidBodySimulationSpace.BaseBoneSpace) {
            addBaseMotion(linear, angular, linearAcc, angularAcc);
        }
        linear.y *= s.simSpaceVelocityScaleZ;
        linearAcc.y *= s.simSpaceVelocityScaleZ;
        clampLength(linear, s.simSpaceMaxLinearVelocity)
                .add(
                        s.simSpaceExternalLinearVelocity.x,
                        s.simSpaceExternalLinearVelocity.y,
                        s.simSpaceExternalLinearVelocity.z);
        clampLength(angular, s.simSpaceMaxAngularVelocity)
                .add(
                        s.simSpaceExternalAngularVelocity.x,
                        s.simSpaceExternalAngularVelocity.y,
                        s.simSpaceExternalAngularVelocity.z);
        clampLength(linearAcc, s.simSpaceMaxLinearAcceleration);
        clampLength(angularAcc, s.simSpaceMaxAngularAcceleration);
        double alpha = s.simSpaceWorldAlpha;
        spaceTurn.transformInverse(linear, plan.linearVelocity).mul(alpha);
        spaceTurn.transformInverse(angular, plan.angularVelocity).mul(alpha);
        spaceTurn.transformInverse(linearAcc, plan.linearAcceleration).mul(alpha);
        spaceTurn.transformInverse(angularAcc, plan.angularAcceleration).mul(alpha);
    }

    /** The character's speed, spin and their changes, in the world, off the feed's tick samples (zero until it has them). */
    private void hostMotion(Feed feed, Vector3d linear, Vector3d angular, Vector3d linearAcc, Vector3d angularAcc) {
        int last = SAMPLES - 1;
        if (feed.samples < 2) {
            return;
        }
        double t = feed.sampleTimes[last] - feed.sampleTimes[last - 1];
        if (!(t > 1e-6)) {
            return;
        }
        sampleVelocity(feed, last - 1, last, t, linear, angular);
        if (feed.samples < 3) {
            return;
        }
        double before = feed.sampleTimes[last - 1] - feed.sampleTimes[last - 2];
        if (!(before > 1e-6)) {
            return;
        }
        Vector3d linearBefore = new Vector3d(), angularBefore = new Vector3d();
        sampleVelocity(feed, last - 2, last - 1, before, linearBefore, angularBefore);
        linearAcc.set(linear).sub(linearBefore).div(t);
        angularAcc.set(angular).sub(angularBefore).div(t);
    }

    private void sampleVelocity(Feed feed, int from, int to, double seconds, Vector3d linear, Vector3d angular) {
        Vector3f at = new Vector3f();
        feed.sampleRigs[from].getTranslation(at);
        Vector3d a = new Vector3d(feed.sampleAnchors[from]).add(at.x, at.y, at.z);
        feed.sampleRigs[to].getTranslation(at);
        Vector3d b = new Vector3d(feed.sampleAnchors[to]).add(at.x, at.y, at.z);
        linear.set(b).sub(a).div(seconds);
        Quaternionf turn = new Quaternionf();
        Quaterniond was = new Quaterniond(Rotations.of(feed.sampleRigs[from], turn));
        Quaterniond now = new Quaterniond(Rotations.of(feed.sampleRigs[to], turn));
        angularVelocity(was, now, seconds, angular);
    }

    /** Remembers the base bone's place this evaluation, its speeds worked out against the last. */
    private void noteBase(ModelPose input, int baseBone, float dt, boolean reset) {
        Vector3d position = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        m.set(input.matrix(baseBone));
        m.getTranslation(position);
        Rotations.of(m, rotation);
        if (reset || baseSamples == 0 || !(dt > 0)) {
            lastBaseVelocity.zero();
            lastBaseSpin.zero();
            baseVelocity.zero();
            baseSpin.zero();
            baseAcceleration.zero();
            baseSpinAcceleration.zero();
            baseSamples = 1;
        } else {
            baseVelocity.set(position).sub(lastBasePosition).div(dt);
            angularVelocity(lastBaseRotation, rotation, dt, baseSpin);
            if (baseSamples >= 2) {
                baseAcceleration.set(baseVelocity).sub(lastBaseVelocity).div(dt);
                baseSpinAcceleration.set(baseSpin).sub(lastBaseSpin).div(dt);
            } else {
                baseAcceleration.zero();
                baseSpinAcceleration.zero();
            }
            lastBaseVelocity.set(baseVelocity);
            lastBaseSpin.set(baseSpin);
            baseSamples = Math.min(baseSamples + 1, 2);
        }
        lastBasePosition.set(position);
        lastBaseRotation.set(rotation);
    }

    /** The base bone's own moving this evaluation, model space */
    private final Vector3d baseVelocity = new Vector3d();

    private final Vector3d baseSpin = new Vector3d();
    private final Vector3d baseAcceleration = new Vector3d();
    private final Vector3d baseSpinAcceleration = new Vector3d();

    /**
     * The base bone's moving added to the character's, as a point carried by a turning frame moves: its offset turned
     * with the character, its own speeds turned into the world.
     */
    private void addBaseMotion(Vector3d linear, Vector3d angular, Vector3d linearAcc, Vector3d angularAcc) {
        Vector3d offset = modelToWorld.transformDirection(new Vector3d(lastBasePosition));
        Vector3d v = modelToWorld.transformDirection(new Vector3d(baseVelocity));
        Vector3d a = modelToWorld.transformDirection(new Vector3d(baseAcceleration));
        Quaterniond turn = Rotations.of(modelToWorld, new Quaterniond());
        Vector3d spin = turn.transform(new Vector3d(baseSpin));
        Vector3d spinAcc = turn.transform(new Vector3d(baseSpinAcceleration));
        Vector3d omega = new Vector3d(angular);
        Vector3d alpha = new Vector3d(angularAcc);
        // a = a_c + α×r + ω×(ω×r) + 2ω×v_b + a_b
        linearAcc
                .add(alpha.cross(offset, new Vector3d()))
                .add(omega.cross(omega.cross(offset, new Vector3d()), new Vector3d()))
                .add(omega.cross(v, new Vector3d()).mul(2))
                .add(a);
        // v = v_c + ω×r + v_b
        linear.add(omega.cross(offset, new Vector3d())).add(v);
        // α = α_c + α_b + ω×ω_b, ω = ω_c + ω_b
        angularAcc.add(spinAcc).add(omega.cross(spin, new Vector3d()));
        angular.add(spin);
    }

    // ---- stepping ---------------------------------------------------------------------------------------------------

    private void stepDeferred() {
        PhysicsWorld held = world;
        if (held == null || closeRequested) {
            return;
        }
        try (PhysicsWorld.Use ignored = held.use()) {
            if (!closeRequested && bodies != null) {
                runSteps(bodies);
            }
        } catch (RuntimeException e) {
            fault(e);
        }
        if (closeRequested) {
            closeIfFree();
        }
    }

    static int subSteps(float step) {
        // less a little: in floats 1/60 over 1/240 is a hair over four, which would make five
        return Math.max(SUB_STEPS, (int) Math.ceil(step / MAX_SUB_STEP - 1e-3f));
    }

    private void runSteps(PhysicsAssetInstance b) {
        long started = System.nanoTime();
        PhysicsWorld held = b.world();
        held.setGravity(plan.gravity.x, plan.gravity.y, plan.gravity.z);
        held.beginInterpolationFrame();
        int subSteps = subSteps(plan.step);
        for (PhysicsScene.Participant participant : participants) {
            participant.beforeTick(plan.step * plan.steps);
        }
        for (int k = 0; k < plan.steps; k++) {
            if (k == 0) {
                applyRadial(b);
            }
            applyForces(b);
            boolean swept = sweep(b, k, subSteps);
            held.step(plan.step, subSteps);
            // put back on their joints while every speed is still the world's: a parent following the animation turns
            // with the space, and a child with the space's turn taken off would read it as going out
            b.afterStep(plan.step);
            if (swept) {
                unsweep(b);
            }
        }
        for (PhysicsScene.Participant participant : participants) {
            participant.afterTick();
        }
        int simulated = 0;
        for (int i = 0; i < b.bodyCount(); i++) {
            simulated += b.isSimulating(i) ? 1 : 0;
        }
        stats = new Stats(
                b.bodyCount(),
                simulated,
                plan.steps,
                (System.nanoTime() - started) / 1e6f,
                pending != null,
                terrain == null ? 0 : terrain.grid().sectionCount(),
                entities == null ? 0 : entities.proxyCount(),
                copies.size());
    }

    /**
     * Before step {@code k}, each simulated body's own speed — its speed in the space — damped as Box3D damps it over the
     * step's sub-steps (outside World Space the bodies are made undamped, {@link PhysicsAssetInstance.Settings#solverDamping})
     * and, while the space moves, turned with the space and the space's moving over the step added. The bodies are swept along through
     * the world, so a wall or a step on the way stops them, where a carry before the step put them inside it and left the
     * contacts to push them out, frame after frame. Unreal moves its world objects through its simulation space as
     * kinematic bodies to the same end. True when swept: {@link #unsweep} takes the space's moving off after the step,
     * leaving what is their own — with what they met in it.
     */
    private boolean sweep(PhysicsAssetInstance b, int k, int subSteps) {
        Plan plan = this.plan;
        boolean carrying = plan.carrying;
        if (!carrying && builtSolverDamped) {
            return false;
        }
        if (carrying) {
            spaceAt((double) k / plan.steps, sweepFrom, sweepFromTurn);
            spaceAt((double) (k + 1) / plan.steps, sweepTo, sweepToTurn);
            angularVelocity(sweepFromTurn, sweepToTurn, plan.step, sweepSpin);
            sweepTurn.set(sweepToTurn).mul(new Quaterniond(sweepFromTurn).conjugate());
        }
        float sub = plan.step / subSteps;
        for (int i = 0; i < b.bodyCount(); i++) {
            if (!b.isSimulating(i)) {
                continue;
            }
            PhysicsBody instance = b.bodyInstance(i);
            float linear = (float) Math.pow(1 + sub * instance.linearDamping, -subSteps);
            float angular = (float) Math.pow(1 + sub * instance.angularDamping, -subSteps);
            if (!carrying && linear == 1 && angular == 1) {
                continue;
            }
            Body body = b.body(i);
            body.linearVelocity(vf).mul(linear);
            body.angularVelocity(wf).mul(angular);
            if (carrying) {
                // the centre to where the step's move takes it, the speeds turned with the space
                body.worldCenter(p);
                q.set(p).sub(sweepFrom);
                sweepTurn.transform(q).add(sweepTo).sub(p).div(plan.step);
                sweptLinear[i].set((float) q.x, (float) q.y, (float) q.z);
                qf.set(sweepTurn);
                qf.transform(vf).add(sweptLinear[i]);
                qf.transform(wf).add((float) sweepSpin.x, (float) sweepSpin.y, (float) sweepSpin.z);
            }
            body.setLinearVelocity(vf.x, vf.y, vf.z);
            body.setAngularVelocity(wf.x, wf.y, wf.z);
        }
        return carrying;
    }

    /** The space's moving over the step taken off the bodies {@link #sweep} swept. */
    private void unsweep(PhysicsAssetInstance b) {
        for (int i = 0; i < b.bodyCount(); i++) {
            if (b.isSimulating(i)) {
                Body body = b.body(i);
                body.linearVelocity(vf).sub(sweptLinear[i]);
                body.angularVelocity(wf).sub((float) sweepSpin.x, (float) sweepSpin.y, (float) sweepSpin.z);
                body.setLinearVelocity(vf.x, vf.y, vf.z);
                body.setAngularVelocity(wf.x, wf.y, wf.z);
            }
        }
    }

    /** Where the space is {@code t} of the way through the frame's move: its origin along a line, its turn between. */
    private void spaceAt(double t, Vector3d origin, Quaterniond turn) {
        plan.carryFrom.lerp(plan.carryTo, t, origin);
        plan.carryFromTurn.slerp(plan.carryToTurn, t, turn);
    }

    private final Vector3d sweepFrom = new Vector3d();
    private final Vector3d sweepTo = new Vector3d();
    private final Quaterniond sweepFromTurn = new Quaterniond();
    private final Quaterniond sweepToTurn = new Quaterniond();
    private final Quaterniond sweepTurn = new Quaterniond();
    private final Vector3d sweepSpin = new Vector3d();
    private Vector3f[] sweptLinear = new Vector3f[0];

    /**
     * The pose source's radial pushes on the simulated bodies — Unreal's {@code UpdateWorldForces}, before the first
     * step that takes them: an impulse as it is; a force as the impulse of its tick (Unreal's lasts the tick, and
     * frames here are not ticks: per frame it would push as hard as the frame rate). The strength is shared out by mass
     * over the simulated bodies, or each one's whole with {@code ignoreMass}. Unreal's immediate physics divides a
     * force by the mass twice ({@code FActorHandle::AddRadialForce}); ours does not.
     */
    private void applyRadial(PhysicsAssetInstance b) {
        List<RadialForce> radial = plan.radial;
        if (radial.isEmpty()) {
            return;
        }
        double total = 0;
        for (int i = 0; i < b.bodyCount(); i++) {
            total += b.isSimulating(i) ? mass[i] : 0;
        }
        if (total <= 0) {
            return;
        }
        Vector3d centre = new Vector3d();
        Vector3f push = new Vector3f();
        for (RadialForce force : radial) {
            for (int i = 0; i < b.bodyCount(); i++) {
                if (!b.isSimulating(i)) {
                    continue;
                }
                Body body = b.body(i);
                float each = force.ignoreMass() ? force.strength() : (float) (force.strength() * mass[i] / total);
                if (!RadialPushes.push(
                        body.worldCenter(centre),
                        force.x(),
                        force.y(),
                        force.z(),
                        force.radius(),
                        each,
                        force.linear(),
                        push)) {
                    continue;
                }
                push.mul((force.ignoreMass() ? mass[i] : 1) * (force.impulse() ? 1 : TICK_SECONDS));
                body.applyLinearImpulseToCenter(push.x, push.y, push.z);
            }
        }
    }

    /**
     * A step's forces on each simulated body: the external force, RBAN's older acceleration, the space's (Unreal's
     * {@code FPBDMinEvolution::Integrate}).
     */
    private void applyForces(PhysicsAssetInstance b) {
        Plan plan = this.plan;
        Vector3d com = new Vector3d(), r = new Vector3d(), v = new Vector3d(), acc = new Vector3d(), t = new Vector3d();
        Vector3d force = new Vector3d(), torque = new Vector3d();
        for (int i = 0; i < b.bodyCount(); i++) {
            if (!b.isSimulating(i)) {
                continue;
            }
            Body body = b.body(i);
            double mass = this.mass[i];
            force.set(plan.externalForce.x, plan.externalForce.y, plan.externalForce.z);
            torque.zero();
            if (plan.legacy) {
                force.add(
                        plan.spaceTurn.transform(t.set(plan.legacyAcceleration).mul(mass)));
            }
            if (plan.spaceForces) {
                PhysicsBody source = b.bodySource(i);
                body.worldCenter(com);
                body.linearVelocity(vf);
                plan.spaceTurn.transformTranspose(r.set(com).sub(plan.spaceOrigin));
                plan.spaceTurn.transformTranspose(v.set(vf.x, vf.y, vf.z));
                Vector3d w = plan.angularVelocity;
                Vector3d wxr = w.cross(r, new Vector3d());
                acc.set(plan.linearAcceleration)
                        .add(
                                plan.drag.x * (v.x + plan.linearVelocity.x + wxr.x),
                                plan.drag.y * (v.y + plan.linearVelocity.y + wxr.y),
                                plan.drag.z * (v.z + plan.linearVelocity.z + wxr.z))
                        .add(w.cross(v, new Vector3d()).mul(2 * CORIOLIS))
                        .add(w.cross(wxr, new Vector3d()).mul(CENTRIFUGAL))
                        .add(plan.angularAcceleration.cross(r, new Vector3d()).mul(EULER));
                // and the body's own damping pulls towards the space's speed backwards, by DampingAlpha
                acc.negate().add(t.set(plan.linearVelocity).mul(-plan.dampingAlpha * source.linearDamping));
                force.add(plan.spaceTurn.transform(acc.mul(mass)));
                t.set(plan.angularAcceleration)
                        .negate()
                        .add(new Vector3d(plan.angularVelocity).mul(-plan.dampingAlpha * source.angularDamping));
                inertiaTimes(body, i, plan.spaceTurn.transform(t), torque);
            }
            if (force.lengthSquared() > 0) {
                body.applyForceToCenter((float) force.x, (float) force.y, (float) force.z);
            }
            if (torque.lengthSquared() > 0) {
                body.applyTorque((float) torque.x, (float) torque.y, (float) torque.z);
            }
        }
    }

    /** The torque that turns body {@code i} at {@code acceleration} (world): its inertia, turned as it is. */
    private void inertiaTimes(Body body, int i, Vector3d acceleration, Vector3d dest) {
        body.rotation(qf);
        Vector3f local = qf.transformInverse(
                new Vector3f((float) acceleration.x, (float) acceleration.y, (float) acceleration.z));
        inertia[i].transform(local);
        qf.transform(local);
        dest.add(local.x, local.y, local.z);
    }

    // ---- writing back -----------------------------------------------------------------------------------------------

    /**
     * The simulated bodies' bones into {@code out}, model space, at the scale the animation has them: Unreal's with
     * pose-scale propagation on, which is off by default there ({@code p.RigidBodyNode.EnablePoseScalePropagation}).
     */
    private void writeBack(
            RigidBodySettings s, PhysicsAssetInstance b, ModelPose input, Matrix4d worldToModel, BoneTransforms out) {
        Vector3d position = new Vector3d(), parentAt = new Vector3d();
        Vector3d scale = new Vector3d();
        for (int i = 0; i < b.bodyCount(); i++) {
            if (!b.isSimulating(i)) {
                continue;
            }
            Body body = b.body(i);
            body.position(position);
            body.rotation(qf);
            if (!position.isFinite() || !Float.isFinite(qf.w)) {
                continue;
            }
            int parent = parentBody[i];
            if (s.clampLinearTranslationLimitToRefPose && linearLocked[i] && parent >= 0) {
                // a body locked to the one above pulled back when it has got more than a ninth further than it was
                b.body(parent).position(parentAt);
                double length = position.distance(parentAt);
                if (length > refPoseLength[i] && length > 1e-6) {
                    double fraction = refPoseLength[i] / length;
                    if (fraction < 0.9) {
                        position.sub(parentAt).mul(fraction).add(parentAt);
                        body.setTransform(position.x, position.y, position.z, qf);
                    }
                }
            }
            int joint = b.boneOf(i);
            m.set(modelToWorld).mul(n.set(input.matrix(joint))).getScale(scale);
            m.translation(position).rotate(qd.set(qf.x, qf.y, qf.z, qf.w)).scale(scale);
            worldToModel.mul(m, m);
            out.add(joint).set(m);
        }
    }

    // ---- steered from outside: the physics asset editor's Simulate
    // ---------------------------------------------------

    /** No predicate set: each body simulates as its type says */
    private static final Predicate<String> UNSET = bone -> false;

    @Nullable
    private volatile Predicate<String> simulatingOnly;
    /** What the bodies simulate by now — as made, {@link #UNSET}; null when it is to be worked out again */
    @Nullable
    private Predicate<String> appliedOnly = UNSET;

    @Nullable
    private volatile String profile;

    @Nullable
    private String appliedProfile;

    private volatile boolean refreshAsked;
    private volatile float floorHeight = Float.NaN;

    @Nullable
    private Body floor;

    private final List<PhysicsScene.Participant> participants = new CopyOnWriteArrayList<>();
    private final PhysicsScene participantScene = new PhysicsScene() {
        @Override
        public PhysicsWorld world() {
            PhysicsWorld held = world;
            if (held == null) {
                throw new IllegalStateException("the Rigid Body node has no world now");
            }
            return held;
        }

        /** The node draws its bodies where its last step left them. */
        @Override
        public float partialTick() {
            return 1;
        }

        @Override
        public void add(Participant participant) {
            if (!participants.contains(participant)) {
                participants.add(participant);
            }
        }

        @Override
        public void remove(Participant participant) {
            participants.remove(participant);
        }
    };

    /**
     * Only the bodies on bones {@code bones} accepts simulate, whatever their types say — UE's Simulate Selected; null
     * for each as its type says again. Taken at the next evaluation.
     */
    public void setSimulatingOnly(@Nullable Predicate<String> bones) {
        simulatingOnly = bones;
    }

    /** The joints on a named constraint profile, or each one's default for null — the profile being edited. */
    public void setConstraintProfile(@Nullable String name) {
        profile = name;
    }

    /** The asset was edited in place: the bodies take it where they are at the next evaluation. */
    public void refresh() {
        refreshAsked = true;
    }

    /** A floor whose top is at {@code height}, or none for NaN — UE's simulation floor in its editor's preview. */
    public void setFloor(float height) {
        floorHeight = height;
    }

    private volatile boolean keepInput;

    @Nullable
    private ModelPose keptInput;

    /** Whether each evaluation's incoming pose is kept, for {@link #input}: what the editor pulls the bodies back to. */
    public void keepInput(boolean keep) {
        keepInput = keep;
        if (!keep) {
            keptInput = null;
        }
    }

    /** The pose the last evaluation came in with, model space, into {@code dest}; false while none is kept. */
    public boolean input(ModelPose dest) {
        ModelPose kept = keptInput;
        if (kept == null || kept.size() != dest.size()) {
            return false;
        }
        for (int i = 0; i < kept.size(); i++) {
            dest.matrix(i).set(kept.matrix(i));
        }
        return true;
    }

    /**
     * What steps along with the node, told before each frame's steps and after them as a scene's participants are — a
     * handle holding one of its bodies ({@link PhysicsHandle}). Used with the world held ({@link #inWorld}).
     */
    public PhysicsScene participants() {
        return participantScene;
    }

    /**
     * {@code action} on the bodies with their world held — between evaluations, on the evaluating thread, a deferred
     * step finished first. False, and nothing done, while there are no bodies.
     */
    public boolean inWorld(Consumer<PhysicsAssetInstance> action) {
        if (closed || closeRequested) {
            return false;
        }
        join();
        PhysicsWorld held = world;
        PhysicsAssetInstance b = bodies;
        if (held == null || b == null) {
            return false;
        }
        try (PhysicsWorld.Use ignored = held.use()) {
            action.accept(b);
        }
        return true;
    }

    /** What is asked from outside, onto the bodies: which simulate, on which profile, over which floor. */
    private void steer(RigidBodySettings s, PhysicsAssetInstance b) {
        Predicate<String> only = simulatingOnly;
        Predicate<String> wanted = only == null ? UNSET : only;
        if (wanted != appliedOnly) {
            appliedOnly = wanted;
            for (int i = 0; i < b.bodyCount(); i++) {
                PhysicsBody source = b.bodySource(i);
                b.setSimulating(
                        i,
                        only != null
                                ? only.test(source.bone)
                                : source.physicsType == PhysicsType.SIMULATED
                                        || source.physicsType == PhysicsType.DEFAULT && s.useDefaultAsSimulated);
            }
            weigh(b);
        }
        String named = profile;
        if (!Objects.equals(named, appliedProfile)) {
            appliedProfile = named;
            b.setProfile(named, true);
        }
        float height = floorHeight;
        boolean have = floor != null && floor.isValid();
        if (Float.isNaN(height)) {
            if (have) {
                floor.destroy();
            }
            floor = null;
            return;
        }
        // under the rig, made again where it is once it has walked half the floor away
        if (!have
                || Math.abs(floor.position(p).y - (height - 0.5)) > 1e-6
                || Math.max(Math.abs(p.x - modelToWorld.m30()), Math.abs(p.z - modelToWorld.m32())) > FLOOR_HALF / 2) {
            if (have) {
                floor.destroy();
            }
            floor = b.world()
                    .createBody(new BodyDef()
                            .type(BodyType.STATIC)
                            .position(modelToWorld.m30(), height - 0.5, modelToWorld.m32())
                            .name("floor"));
            floor.createShape(
                    new ShapeDef().filter(CollisionCategories.TERRAIN, ~0L, 0),
                    Geometry.Box.of(FLOOR_HALF, 0.5f, FLOOR_HALF));
        }
    }

    /** Half the floor's width: far past where a body falls */
    private static final float FLOOR_HALF = 50;

    // ---- reading ----------------------------------------------------------------------------------------------------

    @Override
    public Stats stats() {
        return stats;
    }

    /** Bodies made in a world, so evaluating now simulates them. */
    @Override
    public boolean isRunning() {
        return world != null && bodies != null && !closed;
    }

    /** The bodies as made, for drawing; null before the first evaluation. Read between evaluations. */
    @Nullable
    public PhysicsAssetInstance bodies() {
        return bodies;
    }

    /** Where the rig was in the world at the last evaluation. */
    public Matrix4d modelToWorld(Matrix4d dest) {
        return dest.set(lastModelToWorld);
    }

    // ---- letting go -------------------------------------------------------------------------------------------------

    /** Unreal's {@code FlushDeferredSimulationTask}. */
    private void join() {
        CompletableFuture<Void> task = pending;
        if (task != null) {
            task.join();
            pending = null;
        }
    }

    @Override
    public void close() {
        closeRequested = true;
        CompletableFuture<Void> task = pending;
        if (task != null) {
            task.join();
        }
        closeIfFree();
    }

    /** Closes the world unless another thread holds it — which then closes it on its way out. */
    private void closeIfFree() {
        PhysicsWorld held = world;
        if (held == null || closed) {
            closed = true;
            return;
        }
        PhysicsWorld.Use use = held.tryUse();
        if (use == null) {
            return;
        }
        try {
            if (!closed) {
                closed = true;
                // the streamer first: it is listed with the level's, and would hear its chunks for ever
                dropWorld();
                bodies = null;
                held.close();
                forgetWorld();
            }
        } finally {
            use.close();
        }
    }

    /** The world gone: no longer counted, no longer swept. */
    private void forgetWorld() {
        world = null;
        floor = null;
        LIVE.decrementAndGet();
        synchronized (HOLDING) {
            HOLDING.remove(this);
        }
    }

    /** The world closed and forgotten, to be made again — and the bodies with it — by the next evaluation. */
    private void letWorldGo() {
        PhysicsWorld held = world;
        if (held == null) {
            return;
        }
        PhysicsWorld.Use use = held.tryUse();
        if (use == null) {
            return;
        }
        try {
            dropWorld();
            bodies = null;
            builtFrom = null;
            builtOn = null;
            evaluated = false;
            hasLastSpace = false;
            transferPending = false;
            held.close();
            forgetWorld();
        } finally {
            use.close();
        }
    }

    private void fault(RuntimeException e) {
        if (!faultLogged) {
            faultLogged = true;
            EntityStudio.LOGGER.warn("rigid body node: the simulation failed and starts again from the animation", e);
        }
        // a faulted world steps no more: made again on the next evaluation, from the pose then
        PhysicsWorld broken = world;
        if (broken != null) {
            forgetWorld();
        }
        bodies = null;
        builtFrom = null;
        evaluated = false;
        hasLastSpace = false;
        if (broken != null) {
            PhysicsWorld.Use use = broken.tryUse();
            if (use != null) {
                try {
                    dropWorld();
                    broken.close();
                } catch (RuntimeException ignored) {
                    // already gone with the fault
                } finally {
                    use.close();
                }
            }
        }
    }

    // ---- maths ------------------------------------------------------------------------------------------------------

    /** Chaos's {@code CalculateAngularVelocity}: the turn from {@code from} to {@code to}, over {@code seconds}. */
    private static void angularVelocity(Quaterniond from, Quaterniond to, double seconds, Vector3d dest) {
        Quaterniond delta = new Quaterniond(to).mul(new Quaterniond(from).conjugate());
        if (delta.w < 0) {
            delta.set(-delta.x, -delta.y, -delta.z, -delta.w);
        }
        double sin = Math.sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z);
        if (sin < 1e-12 || !(seconds > 0)) {
            dest.zero();
            return;
        }
        double angle = 2 * Math.atan2(sin, delta.w);
        dest.set(delta.x, delta.y, delta.z).mul(angle / (sin * seconds));
    }

    private static Vector3d clampLength(Vector3d v, double max) {
        double length = v.length();
        if (length > max && length > 0) {
            v.mul(max / length);
        }
        return v;
    }

    private static double clampAxis(double value, float limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private static boolean isZero(Vector3f v) {
        return Math.abs(v.x) < 1e-6f && Math.abs(v.y) < 1e-6f && Math.abs(v.z) < 1e-6f;
    }
}
