package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * One cloth, simulating — UE's skeletal-mesh cloth on the legacy {@code FPBDEvolution} path, copied step for step
 * (design doc 72 §4.4; {@code 72-research/ue-cloth-runtime.md} §2–§5): a {@code FClothingSimulation} with one
 * {@code FClothingSimulationCloth} in its own {@code FClothingSimulationSolver}.
 *
 * <p><b>Space.</b> The simulation runs in blocks along the level's axes, its origin where the caller puts it each frame —
 * the pose root — so it stays precise however far from the world origin the entity is (UE: world axes, origin at the
 * component). The origin moving only re-centres; inertia comes from the reference bone, as in UE.
 *
 * <p><b>Two halves</b>, as {@code AnimDynamicsSim}:
 * <ul>
 *   <li>{@link #prepare} on the thread that owns the world (the render thread): the frame's time, where the model is,
 *       gravity and wind; and requests ({@link #teleport}, {@link #teleportAndReset}, the setters).
 *   <li>{@link #simulate} on a worker, after the frame's final pose: skins the particles to it, places the colliders on
 *       it, steps, and leaves {@link #positions()} / {@link #normals()} in simulation space.
 * </ul>
 *
 * <p>Nothing in a frame allocates once the first frame has grown the collider arrays. Not thread-safe; one instance per
 * cloth per rig, the calls ordered by the frame.
 */
public final class ClothSimulation {

    /** UE's {@code EClothingTeleportMode}, ordered as UE compares it. */
    public enum TeleportMode {
        NONE,
        /** Carry the cloth rigidly with its reference bone this frame: no inertia, shape and local velocity kept */
        TELEPORT,
        /** Back to this frame's skinned pose at rest, then simulate the frame */
        TELEPORT_AND_RESET
    }

    /** Adds colliders beyond the physics asset's, each frame on the worker. */
    @FunctionalInterface
    public interface ColliderProvider {
        void collect(ClothBones bones, Matrix4fc modelToSim, ClothColliders out);
    }

    /** UE's {@code UPhysicsSettings::MaxPhysicsDeltaTime} default */
    static final float MAX_PHYSICS_DELTA = 1 / 30f;
    /** {@code p.Cloth.MaxDeltaTimeTeleportMultiplier}: a frame longer than 1.5 of the above teleports */
    static final float TELEPORT_DELTA_MULTIPLIER = 1.5f;
    /** UE's time step smoothing ({@code ChaosClothingSimulation.cpp:579-584}) */
    static final float DELTA_SMOOTHING = 0.1f;

    static final float SOLVER_FREQUENCY = 60;
    /** kg per cubic block: UE's fixed 1.225 kg/m³ */
    static final float FLUID_DENSITY = 1.225f;

    static final int MAX_SUBSTEPS = 100;

    private final ClothBuild build;
    private final ClothConfig config;
    private final int n;

    // ---- particles, simulation space (package-private so the tests can set up and inspect a state) ----
    final float[] x, p, v, a;
    final float[] m, invM;
    final float[] anim, oldAnim, interp, animNormal, oldAnimNormal, interpNormal, animVelocity;
    final float[] normals;
    /** What is shown while suspended: the last step's particles and normals, carried with the reference bone */
    private final float[] shownX, shownNormals;

    private boolean showingCarried;
    private final boolean[] buckled;

    private final ClothStiffness edgeStiffness = new ClothStiffness();
    private final ClothStiffness bendStiffness = new ClothStiffness();
    private final ClothStiffness bucklingStiffness = new ClothStiffness();
    private final ClothStiffness areaStiffness = new ClothStiffness();
    private final ClothStiffness tetherStiffness = new ClothStiffness();
    private final ClothStiffness tetherScale = new ClothStiffness();
    private final ClothStiffness animDriveStiffness = new ClothStiffness();
    private final ClothStiffness animDriveDamping = new ClothStiffness();

    // ---- the rig ----
    private final Matrix4f[] skin;
    private int[] jointBone = new int[0];
    private int referenceBone = -1;
    private ClothBones bound;

    private final ClothColliders colliders = new ClothColliders();
    private ClothColliderSource colliderSource;
    private ColliderProvider extraColliders;
    /** The level's blocks near the cloth, as the render thread found them this frame; empty while not asked for */
    private final ClothBlockBoxes blocks = new ClothBlockBoxes();

    /** Null when the cloth was built without self collision */
    @Nullable
    private final ClothSelfCollision self;

    // ---- what prepare left ----
    private float deltaSeconds;
    private final Matrix4f modelToSim = new Matrix4f();
    private double originX, originY, originZ;
    private final Vector3f worldGravity = new Vector3f(0, -9.80665f, 0);
    /** The level's wind and the cloth's own together, blocks/s, level axes */
    private final Vector3f wind = new Vector3f();
    /** UE's per-cloth {@code WindVelocity} property: blown on top of the level's, set by {@link #setAerodynamics} */
    private final Vector3f ownWind = new Vector3f();

    private TeleportMode requested = TeleportMode.NONE;
    /** The body moved by a teleport since the last stepped frame ({@link #movedByTeleport}) */
    private boolean movedByTeleport;

    // ---- kept between frames ----
    private float smoothedDelta = MAX_PHYSICS_DELTA;
    private boolean simulated;
    private double oldOriginX, oldOriginY, oldOriginZ;
    private final Vector3f referencePosition = new Vector3f();
    private final Quaternionf referenceRotation = new Quaternionf();
    private final Vector3f oldReferencePosition = new Vector3f();
    private final Quaternionf oldReferenceRotation = new Quaternionf();
    /** UE's {@code AppliedReferenceSpaceVelocity}: what the velocity scale let through last frame, level axes */
    private final Vector3f appliedVelocity = new Vector3f();

    private final Vector3f appliedAngularVelocity = new Vector3f();
    private final Vector3f fictitiousOmega = new Vector3f();
    private final Quaternionf carryRotation = new Quaternionf();
    private final Vector3f carryTranslation = new Vector3f();
    private final Vector3f deltaOrigin = new Vector3f();
    /**
     * A mesh unit in simulation space: {@link #skinScale} times {@link #hostScale}. What the lengths the cloth's own
     * shape gives it are kept at — its edges, its bending, its area, its tethers, its masses
     */
    private float meshScale = 1;
    /** A mesh unit in the bones' space, off the reference joint's skin matrix ({@link #skinScale()}) */
    private float skinScale = 1;
    /**
     * The bones' space's own scale in simulation space — the host's, its largest axis. What a distance typed into the
     * asset in blocks is kept at: the max distance, the backstop, the collision thickness
     */
    private float hostScale = 1;
    /** What the masses were last worked out from */
    private ClothConfig.MassMode massMode;

    private float massUniform, massTotal, massDensity, massMinimum, massScale;

    // ---- runtime overrides: the component's and UE's interactors' ----
    private float clothVelocityScale = 1;
    private float maxDistanceScale = 1;
    private boolean suspended;
    private boolean solverGravityOverride;
    private final Vector3f solverGravity = new Vector3f(0, -9.80665f, 0);
    private float teleportDistance = 3;
    private float teleportRotationDegrees;
    private boolean resetAfterTeleport = true;
    private boolean backstopEnabled = true;
    /** kg per cubic block: UE's {@code FluidDensity}, set by {@link #setWind} */
    private float airDensity = FLUID_DENSITY;

    private final int kinematicCount;

    // ---- readbacks ----
    private final float[] bounds = new float[6];
    /** The fastest particle after the last step, blocks per second */
    private float maxSpeed;

    private int lastIterations;
    private int lastSubsteps;
    private int framesSimulated;
    private TeleportMode lastMode = TeleportMode.NONE;

    // ---- scratch ----
    private final Matrix4f scratchMatrix = new Matrix4f();
    private final Matrix4f simToModel = new Matrix4f();
    private final Quaternionf q0 = new Quaternionf(), q1 = new Quaternionf(), q2 = new Quaternionf();
    /** The model's turn into the level: UE's {@code LocalSpaceRotation}, which only Component velocity space reads */
    private final Quaternionf componentRotation = new Quaternionf();

    private static final Vector3fc ALL = new Vector3f(1);
    private static final Vector3fc NONE = new Vector3f();
    private final Vector3f s0 = new Vector3f(), s1 = new Vector3f(), s2 = new Vector3f(), s3 = new Vector3f();
    private final Vector3f gravity = new Vector3f();
    private final float[] normal = new float[3];
    private final float[] contact = new float[3];
    private final float[] grad = new float[12];
    private final Vector3f localCenter = new Vector3f(), localVelocity = new Vector3f(), localOmega = new Vector3f();

    public ClothSimulation(ClothBuild build) {
        this.build = build;
        this.config = build.config().copy();
        n = build.particleCount;
        x = new float[3 * n];
        p = new float[3 * n];
        v = new float[3 * n];
        a = new float[3 * n];
        m = new float[n];
        invM = new float[n];
        anim = new float[3 * n];
        oldAnim = new float[3 * n];
        interp = new float[3 * n];
        animNormal = new float[3 * n];
        oldAnimNormal = new float[3 * n];
        interpNormal = new float[3 * n];
        animVelocity = new float[3 * n];
        normals = new float[3 * n];
        shownX = new float[3 * n];
        shownNormals = new float[3 * n];
        buckled = new boolean[build.elements.length / 4];
        Mesh mesh = build.mesh();
        skin = new Matrix4f[mesh.skinJointCount()];
        for (int j = 0; j < skin.length; j++) {
            skin[j] = new Matrix4f();
        }
        self = build.selfTriangles != null || build.sphereParticles != null ? new ClothSelfCollision(build) : null;
        int kinematic = 0;
        for (int i = 0; i < n; i++) {
            kinematic += build.kinematic[i] ? 1 : 0;
        }
        kinematicCount = kinematic;
    }

    // =====================================================================================================
    // The render thread's half
    // =====================================================================================================

    /**
     * The frame's inputs that come from the world.
     *
     * @param deltaSeconds the frame's time; 0 skips the frame (UE)
     * @param modelToSim   the bones' space into the simulation's: level axes, origin at {@code origin}
     * @param origin       where the simulation's origin is in the level this frame — the pose root
     * @param gravity      the world's, blocks/s², level axes
     * @param wind         the level's, blocks/s, level axes; the cloth's own ({@link #setAerodynamics}) is added to it,
     *                     as UE's solver adds each cloth's config wind to the scene's ({@code ChaosClothingSimulationCloth
     *                     .cpp:1201-1203})
     */
    public void prepare(
            float deltaSeconds,
            Matrix4fc modelToSim,
            double originX,
            double originY,
            double originZ,
            Vector3fc gravity,
            Vector3fc wind) {
        this.deltaSeconds = deltaSeconds;
        this.modelToSim.set(modelToSim);
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.worldGravity.set(gravity);
        this.wind.set(wind).add(ownWind);
    }

    /** UE's {@code ForceClothNextUpdateTeleport}. */
    public void teleport() {
        if (requested.ordinal() < TeleportMode.TELEPORT.ordinal()) {
            requested = TeleportMode.TELEPORT;
        }
    }

    /** UE's {@code ForceClothNextUpdateTeleportAndReset}: back to the skinned pose, at rest. */
    public void teleportAndReset() {
        requested = TeleportMode.TELEPORT_AND_RESET;
    }

    /**
     * The body was moved by a teleport rather than by walking there — a {@code /tp}, a pearl, a seat taken: the next
     * stepped frame is at least a teleport. Unlike {@link #teleport()} it does not stand in for the jump check, which
     * runs first: a move past the teleport distance resets the cloth as well, when it is to reset after a teleport.
     *
     * @implNote Unreal's pending {@code ETeleportType::TeleportPhysics} transform update, merged into
     *     {@code ClothTeleportMode} after {@code CheckClothTeleport} ({@code SkeletalMeshComponent.cpp:2704-2721}).
     */
    public void movedByTeleport() {
        movedByTeleport = true;
    }

    /** Colliders from this physics asset, or none. Built here, not per frame; they start without a past. */
    public void setPhysicsAsset(@Nullable PhysicsAsset asset) {
        colliderSource = asset == null ? null : new ClothColliderSource(asset);
        colliders.reset();
    }

    public void setExtraColliders(@Nullable ColliderProvider provider) {
        extraColliders = provider;
        colliders.reset();
    }

    /**
     * The level's blocks this frame's step collides with, simulation space: cleared and filled by whoever reads the
     * level, after {@link #prepare}, before {@link #simulate}; left empty, the cloth meets no blocks.
     */
    public ClothBlockBoxes blocks() {
        return blocks;
    }

    /**
     * Where to look for blocks this frame, in the level: the particles' box after the last step where they were, and
     * again moved as far as the origin has since — UE's component bounds — each side grown by UE's padding, by how far
     * a cloth stands off a block (the box's thickness and its own), and by how far the fastest particle went in
     * {@code seconds}. UE's padding alone is enough round a component's bounds, which take in the feet on the floor;
     * ours are the cloth's own, and a cloth lying on a block is further from the block than that padding. After
     * {@link #prepare}; false before the first step, when there is nothing to go by.
     *
     * @param out {@code [minX, minY, minZ, maxX, maxY, maxZ]}, level coordinates
     */
    public boolean blockReach(float seconds, double[] out) {
        if (!simulated) {
            return false;
        }
        float grow = ClothBlockBoxes.PADDING
                + ClothBlockBoxes.THICKNESS
                + collisionThickness()
                + maxSpeed * Math.max(seconds, 0);
        double moveX = originX - oldOriginX, moveY = originY - oldOriginY, moveZ = originZ - oldOriginZ;
        out[0] = oldOriginX + bounds[0] + Math.min(0, moveX) - grow;
        out[1] = oldOriginY + bounds[1] + Math.min(0, moveY) - grow;
        out[2] = oldOriginZ + bounds[2] + Math.min(0, moveZ) - grow;
        out[3] = oldOriginX + bounds[3] + Math.max(0, moveX) + grow;
        out[4] = oldOriginY + bounds[4] + Math.max(0, moveY) + grow;
        out[5] = oldOriginZ + bounds[5] + Math.max(0, moveZ) + grow;
        return Double.isFinite(out[0] + out[1] + out[2] + out[3] + out[4] + out[5]);
    }

    /** Where this frame's simulation space has its origin in the level, as {@link #prepare} was told. */
    public double originX() {
        return originX;
    }

    public double originY() {
        return originY;
    }

    public double originZ() {
        return originZ;
    }

    // =====================================================================================================
    // The worker's half
    // =====================================================================================================

    /**
     * Steps the frame {@link #prepare} described on the pose {@code bones} holds now.
     *
     * <p>Two kinds of frame step nothing. Suspended, the solver is left as it was and only what {@link #positions()}
     * shows is carried to where the reference bone is now; resuming teleports, carrying everything — particles,
     * velocities, the animation's last pose, the colliders — by the whole time away at once (UE: the suspended component
     * does not run the solver, {@code ChaosClothingSimulationSolver.cpp:1905-1916} carries the rest on the resuming
     * frame). A frame with no time is left unstepped as UE leaves it, requests and all, but a pose that changed in it
     * (a paused preview scrubbed) carries the cloth with it as a teleport would.
     *
     * @param bones the same object every frame: bones are looked up by name when it changes, which allocates
     * @return false when nothing was stepped (no time, or suspended)
     */
    public boolean simulate(ClothBones bones) {
        float rawDt = deltaSeconds;
        deltaSeconds = 0;
        if (!simulated && (suspended || !(rawDt > 0))) {
            return false; // nothing to carry yet
        }
        bind(bones);
        float host = largestScale(modelToSim);
        hostScale = host == NO_SCALE ? hostScale : host;
        meshScale = hostScale * skinScale(bones);
        referenceTransform(bones);
        deltaOrigin.set((float) (originX - oldOriginX), (float) (originY - oldOriginY), (float) (originZ - oldOriginZ));

        if (suspended) {
            showCarried();
            return false;
        }
        showingCarried = false;
        if (!(rawDt > 0)) {
            carryStill(bones);
            return false;
        }

        // ---- UE's UpdateClothSimulationContext: CheckClothTeleport on what was asked, the pending teleport after it,
        // then FillTeleportMode's long frame ----
        TeleportMode mode = requested;
        requested = TeleportMode.NONE;
        if (mode == TeleportMode.NONE && simulated && jumped()) {
            mode = resetAfterTeleport ? TeleportMode.TELEPORT_AND_RESET : TeleportMode.TELEPORT;
        }
        if (movedByTeleport && mode.ordinal() < TeleportMode.TELEPORT.ordinal()) {
            mode = TeleportMode.TELEPORT;
        }
        movedByTeleport = false;
        float clampedDt = Math.min(rawDt, MAX_PHYSICS_DELTA);
        if (mode.ordinal() < TeleportMode.TELEPORT.ordinal() && rawDt > MAX_PHYSICS_DELTA * TELEPORT_DELTA_MULTIPLIER) {
            mode = TeleportMode.TELEPORT;
        }
        lastMode = mode;
        boolean reset = mode == TeleportMode.TELEPORT_AND_RESET || !simulated;
        boolean teleport = mode != TeleportMode.NONE;

        // ---- UE's FClothingSimulation::Simulate ----
        float dt = smoothedDelta + (clampedDt - smoothedDelta) * DELTA_SMOOTHING;
        smoothedDelta = dt;
        float contextScale = teleport ? 0 : Math.clamp(clothVelocityScale, 0f, 1f) * clampedDt / rawDt;
        float solverVelocityScale = reset ? 1 : contextScale * dt / clampedDt;
        if (reset) {
            deltaOrigin.zero(); // SetLocalSpaceLocation(..., bReset)
            oldOriginX = originX;
            oldOriginY = originY;
            oldOriginZ = originZ;
        }

        // ---- UE's solver Update: swap, colliders, skinning ----
        System.arraycopy(anim, 0, oldAnim, 0, 3 * n);
        System.arraycopy(animNormal, 0, oldAnimNormal, 0, 3 * n);
        colliders.beginFrame();
        if (colliderSource != null) {
            colliderSource.place(bones, modelToSim, colliders);
        }
        if (extraColliders != null) {
            extraColliders.collect(bones, modelToSim, colliders);
        }
        blocks.addTo(colliders);
        skinParticles(bones);
        updateMasses();

        // ---- UE's cloth Update: reset / teleport, then the reference bone's motion ----
        boolean fictitious;
        if (reset) {
            oldReferencePosition.set(referencePosition);
            oldReferenceRotation.set(referenceRotation);
            appliedVelocity.zero();
            appliedAngularVelocity.zero();
            resetStartPose();
            colliders.resetOld();
            referenceVelocityScale(ALL, 1, solverVelocityScale, dt, false);
        } else if (teleport) {
            appliedVelocity.zero();
            appliedAngularVelocity.zero();
            referenceVelocityScale(NONE, 0, solverVelocityScale, dt, false);
        } else {
            fictitious = config.fictitiousForces != ClothConfig.FictitiousForces.NONE;
            referenceVelocityScale(
                    config.linearVelocityScale, config.angularVelocityScale, solverVelocityScale, dt, fictitious);
        }
        if (reset || teleport) {
            appliedVelocity.zero();
            appliedAngularVelocity.zero();
        }
        clothGravity();

        applyPreSimulationTransforms(dt);
        oldOriginX = originX;
        oldOriginY = originY;
        oldOriginZ = originZ;
        oldReferencePosition.set(referencePosition);
        oldReferenceRotation.set(referenceRotation);

        // ---- the substeps ----
        int substeps = Math.clamp(config.subdivisionCount, 1, MAX_SUBSTEPS);
        int iterations = iterations(dt, config.iterationCount, config.maxIterationCount);
        float substepDt = dt / substeps;
        updateTables(substepDt, iterations);
        for (int i = 0; i < substeps; i++) {
            float alpha = Math.clamp((i + 1) / (float) substeps, 0f, 1f);
            preSubstep(alpha);
            advance(substepDt, alpha, iterations);
        }
        lastIterations = iterations;
        lastSubsteps = substeps;

        // ---- after ----
        ClothGeometry.averagedNormals(x, build.triangles, n, normals);
        updateBounds(x);
        float fastest = 0;
        for (int i = 0; i < n; i++) {
            fastest =
                    Math.max(fastest, v[3 * i] * v[3 * i] + v[3 * i + 1] * v[3 * i + 1] + v[3 * i + 2] * v[3 * i + 2]);
        }
        maxSpeed = (float) Math.sqrt(fastest);
        simulated = true;
        framesSimulated++;
        return true;
    }

    /** UE's iteration count ({@code ChaosClothingSimulationSolver.cpp:2232-2248}): per 60 Hz frame, so it follows dt. */
    public static int iterations(float dt, int iterationCount, int maxIterationCount) {
        int max = Math.max(maxIterationCount, 1);
        int count = Math.clamp(iterationCount, 1, max);
        return Math.clamp(Math.round(SOLVER_FREQUENCY * dt * count), 1, max);
    }

    // ---- the rig ----

    private void bind(ClothBones bones) {
        if (bones == bound) {
            return;
        }
        bound = bones;
        Mesh mesh = build.mesh();
        jointBone = new int[mesh.skinJointCount()];
        for (int j = 0; j < jointBone.length; j++) {
            jointBone[j] = bones.indexOf(mesh.skinJointName(j));
        }
        String reference = build.referenceBone();
        referenceBone = reference.isEmpty() ? -1 : bones.indexOf(reference);
    }

    /**
     * How far a mesh unit reaches in the bones' space: the skin matrix of the joint the cloth hangs from, which carries
     * the drawn mesh's own scale — a bone scaled up, a rig built in other units — as {@link #hostScale} is the tree's.
     * The lengths the cloth's shape gives it are in mesh units times this and the host's, and the drawing rebuilds its
     * surface off the particles by this same number, so what is simulated and what is drawn are one size. A distance
     * typed in is not: it is in blocks, the host's alone. A joint scaled away keeps the last it had, as
     * {@link #referenceTransform} keeps its turn.
     *
     * @implNote Unreal's rest lengths come from the particles skinned at the start ({@code ResetStartPose} before the
     *     constraints are made, {@code ChaosClothingSimulationCloth.cpp:275-279}), so a scaled bone's cloth is that much
     *     longer, and its painted and typed distances are times the component's scale alone ({@code MeshScale},
     *     {@code ChaosClothingSimulationMesh.cpp:28-30}, used at {@code :355}, {@code :423}, {@code :1209-1215}). Its
     *     tethers are the asset's lengths times that scale alone ({@code PBDLongRangeConstraintsBase.cpp:47}), shorter
     *     than the edges they hold on a scaled bone; ours are the shape's, as the edges are.
     */
    private float skinScale(ClothBones bones) {
        int joint = build.referenceJoint();
        if (joint < 0 || joint >= jointBone.length || jointBone[joint] < 0) {
            skinScale = 1f;
            return skinScale;
        }
        bones.matrix(jointBone[joint]).mul(build.mesh().inverseBind(joint), scratchMatrix);
        float scale = largestScale(scratchMatrix);
        if (scale != NO_SCALE) {
            skinScale = scale;
        }
        return skinScale;
    }

    /**
     * The reference bone in simulation space this frame, its scale dropped (UE forces it to 1). A bone scaled away — a
     * part hidden by scaling it to 0 — has no direction left to read, so its last one stands, as UE's transform keeps
     * its rotation whatever its scale ({@code ChaosClothingSimulationCloth.cpp:1004-1006}): read as no turn, hiding
     * would be felt as a sudden turn of the body, and showing it again as another.
     */
    private void referenceTransform(ClothBones bones) {
        if (referenceBone >= 0) {
            modelToSim.mul(bones.matrix(referenceBone), scratchMatrix);
        } else {
            scratchMatrix.set(modelToSim);
        }
        scratchMatrix.getTranslation(referencePosition);
        if (Rotations.whole(scratchMatrix)) {
            Rotations.of(scratchMatrix, referenceRotation);
            normalise(referenceRotation);
        }
    }

    /**
     * UE's {@code CheckClothTeleport} (teleport helpers, {@code :38-63}), on the reference bone rather than UE's bone 0:
     * our mesh's first joint need not be its root, and the bone the cloth hangs from is the one whose jump flings it. A
     * threshold of 0 or less is no check at all, as UE's ({@code ClothingSimulationTeleportHelpers.h:18-22},
     * {@code .cpp:40}).
     */
    private boolean jumped() {
        float dx = referencePosition.x + deltaOrigin.x - oldReferencePosition.x;
        float dy = referencePosition.y + deltaOrigin.y - oldReferencePosition.y;
        float dz = referencePosition.z + deltaOrigin.z - oldReferencePosition.z;
        if (teleportDistance > 0 && dx * dx + dy * dy + dz * dz > teleportDistance * teleportDistance) {
            return true;
        }
        if (teleportRotationDegrees > 0) {
            oldReferenceRotation.conjugate(q0).premul(referenceRotation);
            float cos = 2 * q0.w * q0.w - 1; // cos of the turn's angle
            return cos < (float) Math.cos(Math.toRadians(teleportRotationDegrees));
        }
        return false;
    }

    /**
     * The reference bone's whole move since the last stepped frame, as one rigid carry from that frame's simulation space
     * into this one's: {@code R (x − old) + now}.
     */
    private void wholeCarry() {
        carryRotation.set(referenceRotation).mul(oldReferenceRotation.conjugate(q0));
        carryRotation.transform(oldReferencePosition, s0);
        carryTranslation.set(referencePosition).sub(s0);
    }

    /**
     * UE's suspended cloth: not stepped, but drawn where its reference bone has gone — UE writes the old result back in
     * the reference bone's space each frame. Carried rigidly here, into what {@link #positions()} shows; the solver's
     * own state stays as it was, for the resuming frame to carry over once.
     */
    private void showCarried() {
        wholeCarry();
        for (int i = 0; i < n; i++) {
            s0.set(x[3 * i], x[3 * i + 1], x[3 * i + 2]);
            carryRotation.transform(s0).add(carryTranslation);
            put(shownX, i, s0);
            s0.set(normals[3 * i], normals[3 * i + 1], normals[3 * i + 2]);
            carryRotation.transform(s0);
            put(shownNormals, i, s0);
        }
        showingCarried = true;
        updateBounds(shownX);
    }

    /**
     * A frame with no time: nothing stepped, but the cloth carried with its reference bone's move as a teleport carries
     * it — shape and velocities turned, no inertia — its pinned particles on their bones and the colliders where they
     * are now, so a paused preview scrubbed does not walk the body out of its cape. The next stepped frame goes on from
     * here as from any other.
     */
    private void carryStill(ClothBones bones) {
        wholeCarry();
        colliders.beginFrame();
        if (colliderSource != null) {
            colliderSource.place(bones, modelToSim, colliders);
        }
        if (extraColliders != null) {
            extraColliders.collect(bones, modelToSim, colliders);
        }
        blocks.addTo(colliders);
        colliders.resetOld();
        skinParticles(bones);
        System.arraycopy(anim, 0, oldAnim, 0, 3 * n);
        System.arraycopy(animNormal, 0, oldAnimNormal, 0, 3 * n);
        for (int i = 0; i < n; i++) {
            if (build.kinematic[i]) {
                s0.set(anim[3 * i], anim[3 * i + 1], anim[3 * i + 2]);
            } else {
                s0.set(x[3 * i], x[3 * i + 1], x[3 * i + 2]);
                carryRotation.transform(s0).add(carryTranslation);
            }
            put(x, i, s0);
            put(p, i, s0);
            s0.set(v[3 * i], v[3 * i + 1], v[3 * i + 2]);
            carryRotation.transform(s0);
            put(v, i, s0);
        }
        appliedVelocity.zero();
        appliedAngularVelocity.zero();
        oldReferencePosition.set(referencePosition);
        oldReferenceRotation.set(referenceRotation);
        oldOriginX = originX;
        oldOriginY = originY;
        oldOriginZ = originZ;
        ClothGeometry.averagedNormals(x, build.triangles, n, normals);
        updateBounds(x);
    }

    /**
     * UE skins the simulation mesh every frame for the animation's targets (UE's {@code Mesh->Update}): linear blend
     * skinning of the rest positions and normals, straight into simulation space.
     */
    private void skinParticles(ClothBones bones) {
        Mesh mesh = build.mesh();
        for (int j = 0; j < skin.length; j++) {
            int bone = jointBone[j];
            if (bone >= 0) {
                modelToSim.mul(bones.matrix(bone), skin[j]).mul(mesh.inverseBind(j));
            } else {
                skin[j].set(modelToSim); // a joint the rig has not got stays in the bind pose
            }
        }
        float[] rest = build.positions;
        float[] restNormal = build.normals;
        for (int i = 0; i < n; i++) {
            float px = 0, py = 0, pz = 0, nx = 0, ny = 0, nz = 0, total = 0;
            if (build.skinned) {
                for (int k = 0; k < 4; k++) {
                    float w = build.weights[4 * i + k];
                    int joint = build.joints[4 * i + k] & 0xFF;
                    if (w == 0 || joint >= skin.length) {
                        continue;
                    }
                    Matrix4f matrix = skin[joint];
                    matrix.transformPosition(rest[3 * i], rest[3 * i + 1], rest[3 * i + 2], s0);
                    px += s0.x * w;
                    py += s0.y * w;
                    pz += s0.z * w;
                    matrix.transformDirection(restNormal[3 * i], restNormal[3 * i + 1], restNormal[3 * i + 2], s0);
                    nx += s0.x * w;
                    ny += s0.y * w;
                    nz += s0.z * w;
                    total += w;
                }
            }
            if (total == 0) {
                modelToSim.transformPosition(rest[3 * i], rest[3 * i + 1], rest[3 * i + 2], s0);
                px = s0.x;
                py = s0.y;
                pz = s0.z;
                modelToSim.transformDirection(restNormal[3 * i], restNormal[3 * i + 1], restNormal[3 * i + 2], s0);
                nx = s0.x;
                ny = s0.y;
                nz = s0.z;
            }
            anim[3 * i] = px;
            anim[3 * i + 1] = py;
            anim[3 * i + 2] = pz;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1.0e-8f) {
                nx /= length;
                ny /= length;
                nz /= length;
            } else {
                nx = 1;
                ny = nz = 0;
            }
            animNormal[3 * i] = nx;
            animNormal[3 * i + 1] = ny;
            animNormal[3 * i + 2] = nz;
        }
    }

    /**
     * UE's mass modes ({@code ChaosClothingSimulationSolver.cpp:1025-1110, 1358-1405}): uniform, or a third of each
     * triangle's area times a density (the total mass over the total area, for Total). Areas are the rest pose's at the
     * rig's scale. Redone only when one of the inputs changes.
     */
    private void updateMasses() {
        if (massMode == config.massMode
                && massUniform == config.uniformMass
                && massTotal == config.totalMass
                && massDensity == config.density
                && massMinimum == config.minPerParticleMass
                && massScale == meshScale) {
            return;
        }
        massMode = config.massMode;
        massUniform = config.uniformMass;
        massTotal = config.totalMass;
        massDensity = config.density;
        massMinimum = config.minPerParticleMass;
        massScale = meshScale;
        float areaScale = meshScale * meshScale;
        float density = config.density;
        if (config.massMode == ClothConfig.MassMode.TOTAL) {
            float total = 0;
            for (int i = 0; i < n; i++) {
                total += build.areas[i] * areaScale;
            }
            density = total > 0 ? config.totalMass / total : 1;
        }
        float min = Math.max(config.minPerParticleMass, 1.0e-8f);
        for (int i = 0; i < n; i++) {
            float mass = config.massMode == ClothConfig.MassMode.UNIFORM
                    ? config.uniformMass
                    : build.areas[i] * areaScale * density;
            m[i] = Math.max(mass, min);
            invM[i] = build.kinematic[i] ? 0 : 1 / m[i];
        }
    }

    /** UE's {@code ResetStartPose}: everything on this frame's skinned pose, nothing moving. */
    private void resetStartPose() {
        System.arraycopy(anim, 0, x, 0, 3 * n);
        System.arraycopy(anim, 0, p, 0, 3 * n);
        System.arraycopy(anim, 0, oldAnim, 0, 3 * n);
        System.arraycopy(anim, 0, interp, 0, 3 * n);
        System.arraycopy(animNormal, 0, oldAnimNormal, 0, 3 * n);
        System.arraycopy(animNormal, 0, interpNormal, 0, 3 * n);
        java.util.Arrays.fill(v, 0);
        java.util.Arrays.fill(animVelocity, 0);
    }

    // ---- the reference bone's motion: inertia and the fictitious force ----

    /**
     * UE's {@code SetReferenceVelocityScale} ({@code ChaosClothingSimulationSolver.cpp:1129-1355}): the reference bone's
     * move since last frame split into what the cloth feels as inertia (the scale's share, optionally clamped) and what
     * it is carried through rigidly — the rest, which {@link #applyPreSimulationTransforms} then applies as one rigid
     * transform. And the angular velocity the centrifugal force is computed from.
     */
    private void referenceVelocityScale(
            Vector3fc linearScale, float angularScale, float solverScale, float dt, boolean fictitious) {
        // the move, level axes; the turn, as a rotation vector in the old bone's axes
        Vector3f worldDelta = s0.set(referencePosition).add(deltaOrigin).sub(oldReferencePosition);
        Quaternionf oldInverse = oldReferenceRotation.conjugate(q0);
        Quaternionf full = q1.set(oldInverse).mul(referenceRotation);
        float angle = 2 * (float) Math.acos(Math.clamp(full.w, -1f, 1f));
        if (angle > Math.PI) {
            angle -= (float) (2 * Math.PI);
        }
        Vector3f fullRotation = s1.set(full.x, full.y, full.z);
        float axisLength = fullRotation.length();
        if (axisLength > 1.0e-8f) {
            fullRotation.div(axisLength).mul(angle);
        } else {
            fullRotation.zero();
        }

        // the move in the space the scales are measured in, and that space's turn into the old bone's; a model scaled
        // away keeps its last turn, as the reference bone does
        if (Rotations.whole(modelToSim)) {
            Rotations.of(modelToSim, componentRotation);
            normalise(componentRotation);
        }
        Quaternionf toOldReference = q2;
        Vector3f scaleDelta = s2;
        switch (config.velocityScaleSpace) {
            case WORLD -> {
                toOldReference.set(oldInverse);
                scaleDelta.set(worldDelta);
            }
            case COMPONENT -> {
                componentRotation.transformInverse(worldDelta, scaleDelta);
                toOldReference.set(oldInverse).mul(componentRotation);
            }
            default -> {
                toOldReference.identity();
                oldInverse.transform(worldDelta, scaleDelta);
            }
        }
        float lx = clampedScale(solverScale, linearScale.x()),
                ly = clampedScale(solverScale, linearScale.y()),
                lz = clampedScale(solverScale, linearScale.z());
        float angularRatio = clampedScale(solverScale, angularScale);
        float appliedX = lx * scaleDelta.x, appliedY = ly * scaleDelta.y, appliedZ = lz * scaleDelta.z;
        Vector3f appliedRotation = s3.set(fullRotation).mul(angularRatio);

        if (dt > 0) {
            float vx = appliedX / dt, vy = appliedY / dt, vz = appliedZ / dt;
            if (config.enableLinearAccelerationClamping || config.enableLinearVelocityClamping) {
                Vector3f old = intoScaleSpace(appliedVelocity, localVelocity);
                if (config.enableLinearAccelerationClamping) {
                    Vector3fc max = config.maxLinearAcceleration;
                    vx = clampAcceleration(vx, old.x, max.x() * dt);
                    vy = clampAcceleration(vy, old.y, max.y() * dt);
                    vz = clampAcceleration(vz, old.z, max.z() * dt);
                }
                if (config.enableLinearVelocityClamping) {
                    Vector3fc max = config.maxLinearVelocity;
                    vx = Math.abs(vx) > max.x() && max.x() >= 0 ? Math.signum(vx) * max.x() : vx;
                    vy = Math.abs(vy) > max.y() && max.y() >= 0 ? Math.signum(vy) * max.y() : vy;
                    vz = Math.abs(vz) > max.z() && max.z() >= 0 ? Math.signum(vz) * max.z() : vz;
                }
            }
            outOfScaleSpace(localVelocity.set(vx, vy, vz), appliedVelocity);
            appliedX = vx * dt;
            appliedY = vy * dt;
            appliedZ = vz * dt;
            Vector3f omega = localOmega.set(appliedRotation).div(dt);
            if (config.enableAngularAccelerationClamping && config.maxAngularAcceleration >= 0) {
                Vector3f change = localCenter.set(omega).sub(appliedAngularVelocity);
                float limit = config.maxAngularAcceleration * dt;
                if (change.lengthSquared() > limit * limit) {
                    change.mul(limit / change.length());
                    omega.set(appliedAngularVelocity).add(change);
                }
            }
            if (config.enableAngularVelocityClamping && config.maxAngularVelocity >= 0) {
                float limit = config.maxAngularVelocity;
                if (omega.lengthSquared() > limit * limit) {
                    omega.mul(limit / omega.length());
                }
            }
            appliedAngularVelocity.set(omega);
            appliedRotation.set(omega).mul(dt);
        }

        // the rest is carried rigidly, about the old bone: T = Old * Delta * Old⁻¹
        Vector3f deltaPosition =
                localCenter.set(scaleDelta.x - appliedX, scaleDelta.y - appliedY, scaleDelta.z - appliedZ);
        toOldReference.transform(deltaPosition);
        Vector3f deltaRotation = localVelocity.set(fullRotation).sub(appliedRotation);
        float deltaAngle = deltaRotation.length();
        Quaternionf deltaQ = q2;
        if (deltaAngle > 1.0e-4f) {
            deltaQ.rotationAxis(
                    deltaAngle,
                    deltaRotation.x / deltaAngle,
                    deltaRotation.y / deltaAngle,
                    deltaRotation.z / deltaAngle);
        } else {
            deltaQ.identity();
        }
        carryRotation.set(oldReferenceRotation).mul(deltaQ).mul(q0); // q0 still holds the old inverse
        oldReferenceRotation.transform(deltaPosition, carryTranslation).add(oldReferencePosition);
        carryRotation.transform(oldReferencePosition, localOmega);
        carryTranslation.sub(localOmega);

        // the fictitious force's spin, level axes
        float scale = fictitious ? Math.min(2f, config.fictitiousAngularScale) : 0;
        if (!fictitious || !(dt > 0)) {
            fictitiousOmega.zero();
        } else {
            Vector3f displacement =
                    switch (config.fictitiousForces) {
                        case LEGACY -> localOmega.set(deltaRotation);
                        case APPLIED_SCALE -> localOmega.set(appliedRotation);
                        default -> localOmega.set(fullRotation);
                    };
            referenceRotation.transform(displacement).mul(scale / dt);
            fictitiousOmega.set(displacement);
        }
    }

    /** UE's {@code CalculateClampedVelocityScale}, with {@code MaxVelocityScale} at its default of 1. */
    private static float clampedScale(float solverScale, float scale) {
        float combined = solverScale * scale;
        if (combined <= 1) {
            return combined;
        }
        return Math.clamp(solverScale, 0f, 1f) * Math.clamp(scale, 0f, 1f);
    }

    private static float clampAcceleration(float velocity, float old, float maxChange) {
        float change = velocity - old;
        return maxChange >= 0 && Math.abs(change) > maxChange ? old + Math.signum(change) * maxChange : velocity;
    }

    private Vector3f intoScaleSpace(Vector3fc levelAxes, Vector3f dest) {
        switch (config.velocityScaleSpace) {
            case WORLD -> dest.set(levelAxes);
            case COMPONENT -> componentRotation.transformInverse(levelAxes, dest);
            default -> oldReferenceRotation.transformInverse(levelAxes, dest);
        }
        return dest;
    }

    private void outOfScaleSpace(Vector3fc scaleAxes, Vector3f dest) {
        switch (config.velocityScaleSpace) {
            case WORLD -> dest.set(scaleAxes);
            case COMPONENT -> componentRotation.transform(scaleAxes, dest);
            default -> oldReferenceRotation.transform(scaleAxes, dest);
        }
    }

    /**
     * UE's per-cloth gravity ({@code ChaosClothingSimulationCloth.cpp:808-812}): a runtime override replaces the world's
     * and turns the cloth's own override off; otherwise the cloth's override if it has one, else the world's times the
     * scale.
     */
    private void clothGravity() {
        Vector3fc solver = solverGravityOverride ? solverGravity : worldGravity;
        if (!solverGravityOverride && config.useGravityOverride) {
            gravity.set(config.gravity);
        } else {
            gravity.set(solver).mul(config.gravityScale);
        }
    }

    /**
     * UE's {@code ApplyPreSimulationTransforms} ({@code ChaosClothingSimulationSolver.cpp:1840-1916}): particles,
     * last frame's animation and colliders carried rigidly and re-centred; velocities turned, not scaled; the
     * animation's velocity from where it was to where it is.
     */
    private void applyPreSimulationTransforms(float dt) {
        float dx = deltaOrigin.x, dy = deltaOrigin.y, dz = deltaOrigin.z;
        for (int i = 0; i < n; i++) {
            s0.set(x[3 * i], x[3 * i + 1], x[3 * i + 2]);
            carryRotation.transform(s0).add(carryTranslation).sub(dx, dy, dz);
            put(x, i, s0);
            put(p, i, s0);
            s0.set(v[3 * i], v[3 * i + 1], v[3 * i + 2]);
            carryRotation.transform(s0);
            put(v, i, s0);
            s0.set(oldAnim[3 * i], oldAnim[3 * i + 1], oldAnim[3 * i + 2]);
            carryRotation.transform(s0).add(carryTranslation).sub(dx, dy, dz);
            put(oldAnim, i, s0);
            for (int axis = 0; axis < 3; axis++) {
                animVelocity[3 * i + axis] = dt > 0 ? (anim[3 * i + axis] - oldAnim[3 * i + axis]) / dt : 0;
            }
        }
        colliders.carryOld(
                carryRotation.x,
                carryRotation.y,
                carryRotation.z,
                carryRotation.w,
                carryTranslation.x,
                carryTranslation.y,
                carryTranslation.z,
                dx,
                dy,
                dz);
    }

    /** The stiffness tables for this frame's substep and iterations; the attachments always as one iteration (UE). */
    private void updateTables(float dt, int iterations) {
        edgeStiffness.update(config.edgeStiffness, dt, iterations);
        bendStiffness.update(config.bendingStiffness, dt, iterations);
        bucklingStiffness.update(config.bucklingStiffness, dt, iterations);
        areaStiffness.update(config.areaStiffness, dt, iterations);
        tetherStiffness.update(config.tetherStiffness, dt, 1);
        // UE: the scale clamped to [0.01, 10], then times the mesh's scale (its component's alone; ours is the shape's,
        // as the edges the tethers hold are: see skinScale)
        tetherScale.updateLinear(
                Math.clamp(config.tetherScale.low, 0.01f, 10f) * meshScale,
                Math.clamp(config.tetherScale.high, 0.01f, 10f) * meshScale);
        animDriveStiffness.update(config.animDriveStiffness, dt, iterations);
        animDriveDamping.update(config.animDriveDamping, dt, iterations);
    }

    /** UE's {@code PreSubstep}: the animation's targets at this substep, positions lerped, normals lerped and renormalised. */
    private void preSubstep(float alpha) {
        for (int i = 0; i < 3 * n; i++) {
            interp[i] = alpha * anim[i] + (1 - alpha) * oldAnim[i];
        }
        for (int i = 0; i < n; i++) {
            float nx = alpha * animNormal[3 * i] + (1 - alpha) * oldAnimNormal[3 * i];
            float ny = alpha * animNormal[3 * i + 1] + (1 - alpha) * oldAnimNormal[3 * i + 1];
            float nz = alpha * animNormal[3 * i + 2] + (1 - alpha) * oldAnimNormal[3 * i + 2];
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1.0e-8f) {
                nx /= length;
                ny /= length;
                nz /= length;
            }
            interpNormal[3 * i] = nx;
            interpNormal[3 * i + 1] = ny;
            interpNormal[3 * i + 2] = nz;
        }
    }

    // =====================================================================================================
    // One substep: UE's FPBDEvolution::AdvanceOneTimeStep
    // =====================================================================================================

    private void advance(float dt, float alpha, int iterations) {
        boolean aerodynamics = aerodynamicsActive();
        if (aerodynamics) {
            aerodynamicForces();
        }
        boolean localDamping = config.localDamping > 0;
        if (localDamping) {
            localDampingState();
        }
        integrate(dt, aerodynamics, localDamping);
        colliders.substep(alpha, dt);

        // the inits: buckling decided once on the substep's start, then self collision found (its intersections
        // analysed first), then the intersections' shrinking, then the attachments, once (UE's order of
        // ConstraintInits, ChaosClothConstraints.cpp:1742-1940)
        if (config.useBendingElements && build.elements.length > 0) {
            for (int c = 0; c < buckled.length; c++) {
                float angle = dihedral(x, build.elements, 4 * c);
                float rest = build.elementRestAngle[c];
                buckled[c] =
                        (float) Math.PI - Math.abs(angle) < config.bucklingRatio * ((float) Math.PI - Math.abs(rest));
            }
        }
        // UE scales neither the self collision thickness nor the spheres by the mesh's scale
        float selfThickness = Math.max(config.selfCollisionThickness, 0);
        float sphereRadius = Math.max(config.selfCollisionSphereRadius, 0);
        float sphereStiffness = Math.clamp(config.selfCollisionSphereStiffness, 0f, 1f);
        boolean selfContacts = self != null && config.useSelfCollisions && self.hasTriangles();
        boolean selfSpheres =
                self != null && !config.useSelfCollisions && config.useSelfCollisionSpheres && self.hasSpheres();
        if (selfContacts) {
            boolean intersections = config.useSelfIntersections;
            self.findContacts(x, invM, interp, selfThickness, intersections);
            if (intersections) {
                self.applyIntersections(p, invM);
            }
        } else if (selfSpheres) {
            self.findPairs(x, invM, interp, sphereRadius, sphereStiffness);
        }
        if (build.tethers.count() > 0 && !tetherStiffness.zero(build.tetherStiffness)) {
            applyTethers();
        }

        float thickness = collisionThickness();
        float selfFriction = Math.clamp(config.selfCollisionFriction, 0f, 1f);
        for (int it = 0; it < iterations; it++) {
            if (!edgeStiffness.zero(build.edgeStiffness)) {
                applySprings(build.edges, build.edgeRest, edgeStiffness, build.edgeStiffness);
            }
            if (build.bendPairs.length > 0 && !bendStiffness.zero(build.bendPairStiffness)) {
                applySprings(build.bendPairs, build.bendPairRest, bendStiffness, build.bendPairStiffness);
            }
            if (build.elements.length > 0) {
                applyBendingElements();
            }
            if (build.axial.length > 0 && !areaStiffness.zero(build.axialStiffness)) {
                applyAxialSprings();
            }
            applyMaxDistance();
            if (backstopEnabled) {
                applyBackstop();
            }
            if (!animDriveStiffness.zero(build.animDriveStiffness) || !animDriveDamping.zero(build.animDriveDamping)) {
                applyAnimDrive(dt);
            }
            if (colliders.count() > 0) {
                if (config.useCcd) {
                    collideContinuous(dt, thickness);
                } else {
                    collide(dt, thickness);
                }
            }
            // UE's post-collision rules
            if (selfContacts) {
                self.applyContacts(p, x, invM, selfThickness, selfFriction);
            } else if (selfSpheres) {
                self.applyPairs(p, invM, sphereRadius, sphereStiffness);
            }
        }

        for (int i = 0; i < 3 * n; i++) {
            v[i] = (p[i] - x[i]) / dt;
            x[i] = p[i];
        }
    }

    /**
     * UE's integration ({@code PBDEvolution.cpp:316-336, 385-457}): gravity, the centrifugal force and the air into the
     * velocity, local damping, then the position predicted with exponential damping — {@code (1 - d)} per 60 Hz frame,
     * integrated exactly over the substep. Pinned particles take the animation's position and velocity.
     */
    private void integrate(float dt, boolean aerodynamics, boolean localDamping) {
        float damping = Math.clamp(config.damping, 0f, 1f);
        float decay, integrated;
        if (damping > 1 - 1.0e-4f) {
            decay = integrated = 0;
        } else if (damping > 1.0e-8f) {
            double logByFrequency = Math.log(1 - damping) * SOLVER_FREQUENCY;
            decay = (float) Math.exp(logByFrequency * dt);
            integrated = (float) ((decay - 1) / logByFrequency);
        } else {
            decay = 1;
            integrated = dt;
        }
        float wx = fictitiousOmega.x, wy = fictitiousOmega.y, wz = fictitiousOmega.z;
        boolean centrifugal = wx * wx + wy * wy + wz * wz > 1.0e-8f;
        float rx0 = referencePosition.x, ry0 = referencePosition.y, rz0 = referencePosition.z;
        float c = config.localDamping;
        for (int i = 0; i < n; i++) {
            int k = 3 * i;
            if (invM[i] == 0) {
                p[k] = interp[k];
                p[k + 1] = interp[k + 1];
                p[k + 2] = interp[k + 2];
                v[k] = animVelocity[k];
                v[k + 1] = animVelocity[k + 1];
                v[k + 2] = animVelocity[k + 2];
                continue;
            }
            float ax = gravity.x, ay = gravity.y, az = gravity.z;
            if (centrifugal) {
                // F -= m ω × (ω × r): the centrifugal term only, UE leaves Coriolis out
                float rx = x[k] - rx0, ry = x[k + 1] - ry0, rz = x[k + 2] - rz0;
                float tx = wy * rz - wz * ry, ty = wz * rx - wx * rz, tz = wx * ry - wy * rx;
                ax -= wy * tz - wz * ty;
                ay -= wz * tx - wx * tz;
                az -= wx * ty - wy * tx;
            }
            if (aerodynamics) {
                ax += a[k];
                ay += a[k + 1];
                az += a[k + 2];
            }
            float vx = v[k] + ax * dt, vy = v[k + 1] + ay * dt, vz = v[k + 2] + az * dt;
            if (localDamping) {
                // V += c (Vcm - V) + c (ω × R). UE's PerParticleDampVelocity.h writes R × ω, which damps the cloth's
                // own rigid spin at twice the rate it damps everything else; Müller's local damping, which it cites,
                // is ω × R and leaves a rigid spin alone
                float rx = x[k] - localCenter.x, ry = x[k + 1] - localCenter.y, rz = x[k + 2] - localCenter.z;
                float ox = localOmega.x, oy = localOmega.y, oz = localOmega.z;
                vx += c * (localVelocity.x - vx) + c * (oy * rz - oz * ry);
                vy += c * (localVelocity.y - vy) + c * (oz * rx - ox * rz);
                vz += c * (localVelocity.z - vz) + c * (ox * ry - oy * rx);
            }
            p[k] = x[k] + vx * integrated;
            p[k + 1] = x[k + 1] + vy * integrated;
            p[k + 2] = x[k + 2] + vz * integrated;
            v[k] = vx * decay;
            v[k + 1] = vy * decay;
            v[k + 2] = vz * decay;
        }
    }

    /**
     * UE's {@code FPerParticleDampVelocity::UpdatePositionBasedState}: the free particles' centre of mass, its velocity,
     * and the angular velocity {@code I⁻¹ L} of the whole about it — before this substep's forces.
     */
    private void localDampingState() {
        double mx = 0, my = 0, mz = 0, vx = 0, vy = 0, vz = 0, total = 0;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            mx += x[3 * i] * m[i];
            my += x[3 * i + 1] * m[i];
            mz += x[3 * i + 2] * m[i];
            vx += v[3 * i] * m[i];
            vy += v[3 * i + 1] * m[i];
            vz += v[3 * i + 2] * m[i];
            total += m[i];
        }
        if (total != 0) {
            mx /= total;
            my /= total;
            mz /= total;
            vx /= total;
            vy /= total;
            vz /= total;
        }
        double lx = 0, ly = 0, lz = 0;
        double i00 = 0, i01 = 0, i02 = 0, i11 = 0, i12 = 0, i22 = 0;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            double rx = x[3 * i] - mx, ry = x[3 * i + 1] - my, rz = x[3 * i + 2] - mz;
            double px = m[i] * v[3 * i], py = m[i] * v[3 * i + 1], pz = m[i] * v[3 * i + 2];
            lx += ry * pz - rz * py;
            ly += rz * px - rx * pz;
            lz += rx * py - ry * px;
            // Mᵀ M m for M the cross-product matrix of r: m (|r|² I - r rᵀ)
            i00 += m[i] * (ry * ry + rz * rz);
            i11 += m[i] * (rx * rx + rz * rz);
            i22 += m[i] * (rx * rx + ry * ry);
            i01 -= m[i] * rx * ry;
            i02 -= m[i] * rx * rz;
            i12 -= m[i] * ry * rz;
        }
        double c00 = i11 * i22 - i12 * i12, c01 = i02 * i12 - i01 * i22, c02 = i01 * i12 - i02 * i11;
        double det = i00 * c00 + i01 * c01 + i02 * c02;
        localCenter.set((float) mx, (float) my, (float) mz);
        localVelocity.set((float) vx, (float) vy, (float) vz);
        // UE's SMALL_NUMBER on the determinant in kg³·cm⁶, here in kg³·blocks⁶
        if (!(det >= 1.0e-20) || !Double.isFinite(det)) {
            localOmega.zero();
            return;
        }
        double c11 = i00 * i22 - i02 * i02, c12 = i01 * i02 - i00 * i12, c22 = i00 * i11 - i01 * i01;
        localOmega.set(
                (float) ((c00 * lx + c01 * ly + c02 * lz) / det),
                (float) ((c01 * lx + c11 * ly + c12 * lz) / det),
                (float) ((c02 * lx + c12 * ly + c22 * lz) / det));
    }

    // ---- aerodynamics ----

    /** UE's {@code FVelocityAndPressureField::IsActive}. */
    private boolean aerodynamicsActive() {
        ClothWeightedValue drag = config.drag, lift = config.lift;
        ClothWeightedValue outerDrag = config.enableOuterDrag ? config.outerDrag : drag;
        ClothWeightedValue outerLift = config.enableOuterLift ? config.outerLift : lift;
        return config.pressure.low != 0
                || config.pressure.high != 0
                || coefficientLow(drag) > 0
                || coefficientRange(drag) != 0
                || coefficientLow(outerDrag) > 0
                || coefficientRange(outerDrag) != 0
                || coefficientLow(lift) > 0
                || coefficientRange(lift) != 0
                || coefficientLow(outerLift) > 0
                || coefficientRange(outerLift) != 0;
    }

    private static float coefficientLow(ClothWeightedValue value) {
        return Math.clamp(value.low, 0f, 10f);
    }

    private static float coefficientRange(ClothWeightedValue value) {
        return Math.clamp(value.high, 0f, 10f) - Math.clamp(value.low, 0f, 10f);
    }

    /**
     * UE's {@code FVelocityAndPressureField} ({@code VelocityField.h:228-262}): per triangle, drag along the air's
     * velocity relative to the triangle, lift across it, both from the side the air arrives on (the outer coefficients
     * when it comes from behind), plus pressure along the normal; the whole force to each of the three particles, not a
     * third of it (UE). Into {@link #a} as acceleration.
     *
     * <p>Our triangle normal is the front, {@code (x1 - x0) × (x2 - x0)}; UE writes the same normal the other way round
     * for its own handedness ({@link ClothGeometry#averagedNormals}).
     */
    private void aerodynamicForces() {
        java.util.Arrays.fill(a, 0, 3 * n, 0f);
        int[] t = build.triangles;
        float quarterRho = airDensity * 0.25f;
        float[] dragMask = build.masks.get(ClothTarget.DRAG), liftMask = build.masks.get(ClothTarget.LIFT);
        float[] outerDragMask = config.enableOuterDrag ? build.masks.get(ClothTarget.OUTER_DRAG) : dragMask;
        float[] outerLiftMask = config.enableOuterLift ? build.masks.get(ClothTarget.OUTER_LIFT) : liftMask;
        ClothWeightedValue outerDrag = config.enableOuterDrag ? config.outerDrag : config.drag;
        ClothWeightedValue outerLift = config.enableOuterLift ? config.outerLift : config.lift;
        float[] pressureMask = build.masks.get(ClothTarget.PRESSURE);
        for (int tri = 0; tri < t.length / 3; tri++) {
            int i0 = 3 * t[3 * tri], i1 = 3 * t[3 * tri + 1], i2 = 3 * t[3 * tri + 2];
            float ux = x[i1] - x[i0], uy = x[i1 + 1] - x[i0 + 1], uz = x[i1 + 2] - x[i0 + 2];
            float wx = x[i2] - x[i0], wy = x[i2 + 1] - x[i0 + 1], wz = x[i2 + 2] - x[i0 + 2];
            float nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
            float lengthSquared = nx * nx + ny * ny + nz * nz;
            float doubleArea;
            // SafeNormalize's 1e-4, in cm⁴
            if (lengthSquared < 1.0e-12f) {
                nx = 1;
                ny = nz = 0;
                doubleArea = 0;
            } else {
                doubleArea = (float) Math.sqrt(lengthSquared);
                nx /= doubleArea;
                ny /= doubleArea;
                nz /= doubleArea;
            }
            float vx = wind.x - (v[i0] + v[i1] + v[i2]) / 3;
            float vy = wind.y - (v[i0 + 1] + v[i1 + 1] + v[i2 + 1]) / 3;
            float vz = wind.z - (v[i0 + 2] + v[i1 + 2] + v[i2 + 2]) / 3;
            float vDotN = vx * nx + vy * ny + vz * nz;
            float vSquare = vx * vx + vy * vy + vz * vz;
            float cp = triangleValue(config.pressure, pressureMask, tri, false);
            float fx, fy, fz;
            if (vDotN >= 0) {
                float cd = triangleValue(config.drag, dragMask, tri, true),
                        cl = triangleValue(config.lift, liftMask, tri, true);
                float k = quarterRho * doubleArea;
                fx = k * ((cd - cl) * vDotN * vx + cl * vSquare * nx);
                fy = k * ((cd - cl) * vDotN * vy + cl * vSquare * ny);
                fz = k * ((cd - cl) * vDotN * vz + cl * vSquare * nz);
            } else {
                float cd = triangleValue(outerDrag, outerDragMask, tri, true),
                        cl = triangleValue(outerLift, outerLiftMask, tri, true);
                float k = quarterRho * doubleArea;
                fx = k * ((cl - cd) * vDotN * vx - cl * vSquare * nx);
                fy = k * ((cl - cd) * vDotN * vy - cl * vSquare * ny);
                fz = k * ((cl - cd) * vDotN * vz - cl * vSquare * nz);
            }
            float pressure = doubleArea * 0.5f * cp;
            fx += pressure * nx;
            fy += pressure * ny;
            fz += pressure * nz;
            for (int corner = 0; corner < 3; corner++) {
                int particle = t[3 * tri + corner];
                float inverse = invM[particle];
                a[3 * particle] += inverse * fx;
                a[3 * particle + 1] += inverse * fy;
                a[3 * particle + 2] += inverse * fz;
            }
        }
    }

    /** UE's {@code FPBDFlatWeightMap}: the triangle's three clamped weights averaged, then Low..High. */
    private float triangleValue(ClothWeightedValue value, float[] mask, int tri, boolean coefficient) {
        float low = coefficient ? Math.clamp(value.low, 0f, 10f) : value.low;
        float high = coefficient ? Math.clamp(value.high, 0f, 10f) : value.high;
        if (mask == null || !(Math.abs(high - low) > 1.0e-4f)) {
            return low;
        }
        int[] t = build.triangles;
        float w = (ClothStiffness.clamp01(mask[t[3 * tri]])
                        + ClothStiffness.clamp01(mask[t[3 * tri + 1]])
                        + ClothStiffness.clamp01(mask[t[3 * tri + 2]]))
                / 3;
        return low + (high - low) * w;
    }

    // ---- constraints ----

    /**
     * UE's long range attachments ({@code PBDLongRangeConstraintsBase.h:98-110}): each tie pulls its free end back to
     * within its rest length times the scale, never pushes; once per substep before the iterations.
     */
    private void applyTethers() {
        ClothTethers.Tethers tethers = build.tethers;
        int[] start = tethers.start(), end = tethers.end();
        float[] length = tethers.length();
        for (int t = 0; t < start.length; t++) {
            int e = end[t];
            if (invM[e] == 0) {
                continue;
            }
            int s = start[t];
            float k = tetherStiffness.get(build.tetherStiffness, e);
            float target = length[t] * tetherScale.get(build.tetherScale, e);
            float dx = p[3 * s] - p[3 * e], dy = p[3 * s + 1] - p[3 * e + 1], dz = p[3 * s + 2] - p[3 * e + 2];
            float distanceSquared = dx * dx + dy * dy + dz * dz;
            if (distanceSquared < 1.0e-8f) {
                continue; // SafeNormalize: no direction, and the tie is slack anyway
            }
            float distance = (float) Math.sqrt(distanceSquared);
            float offset = distance - target;
            if (offset <= 0) {
                continue;
            }
            float f = k * offset / distance;
            p[3 * e] += f * dx;
            p[3 * e + 1] += f * dy;
            p[3 * e + 2] += f * dz;
        }
    }

    /** UE's PBD spring ({@code PBDSpringConstraintsBase.h:98-117}): edges and bending springs alike. */
    private void applySprings(int[] pairs, float[] rest, ClothStiffness stiffness, byte[] indices) {
        for (int c = 0; c < rest.length; c++) {
            int i1 = pairs[2 * c], i2 = pairs[2 * c + 1];
            float w1 = invM[i1], w2 = invM[i2];
            if (w1 == 0 && w2 == 0) {
                continue;
            }
            float dx = p[3 * i1] - p[3 * i2], dy = p[3 * i1 + 1] - p[3 * i2 + 1], dz = p[3 * i1 + 2] - p[3 * i2 + 2];
            float distanceSquared = dx * dx + dy * dy + dz * dz;
            float distance;
            if (distanceSquared < 1.0e-8f) {
                dx = 1;
                dy = dz = 0;
                distance = 0;
            } else {
                distance = (float) Math.sqrt(distanceSquared);
                dx /= distance;
                dy /= distance;
                dz /= distance;
            }
            float f = stiffness.get(indices, c) * (distance - rest[c] * meshScale) / (w1 + w2);
            p[3 * i1] -= w1 * f * dx;
            p[3 * i1 + 1] -= w1 * f * dy;
            p[3 * i1 + 2] -= w1 * f * dz;
            p[3 * i2] += w2 * f * dx;
            p[3 * i2 + 1] += w2 * f * dy;
            p[3 * i2 + 2] += w2 * f * dz;
        }
    }

    /**
     * UE's bending elements ({@code PBDBendingConstraintsBase.h:243-345}): the dihedral angle across the shared edge
     * pulled towards its rest angle along its full analytic gradient, at most a quarter turn a step, with the buckling
     * stiffness once folded past the buckling ratio.
     */
    private void applyBendingElements() {
        int[] e = build.elements;
        float[] rest = build.elementRestAngle;
        for (int c = 0; c < rest.length; c++) {
            int i1 = e[4 * c], i2 = e[4 * c + 1], i3 = e[4 * c + 2], i4 = e[4 * c + 3];
            float angle = gradients(p, i1, i2, i3, i4, grad);
            float denominator = invM[i1] * lengthSquared(grad, 0)
                    + invM[i2] * lengthSquared(grad, 3)
                    + invM[i3] * lengthSquared(grad, 6)
                    + invM[i4] * lengthSquared(grad, 9);
            float k = buckled[c]
                    ? bucklingStiffness.get(build.elementBucklingStiffness, c)
                    : bendStiffness.get(build.elementStiffness, c);
            float delta = Math.clamp(k * (angle - rest[c]), (float) (-Math.PI / 4), (float) (Math.PI / 4));
            if (!(denominator > 1.0e-8f)) {
                continue;
            }
            float s = delta / denominator;
            move(i1, -s * invM[i1], grad, 0);
            move(i2, -s * invM[i2], grad, 3);
            move(i3, -s * invM[i3], grad, 6);
            move(i4, -s * invM[i4], grad, 9);
        }
    }

    private void move(int particle, float factor, float[] g, int offset) {
        p[3 * particle] += factor * g[offset];
        p[3 * particle + 1] += factor * g[offset + 1];
        p[3 * particle + 2] += factor * g[offset + 2];
    }

    private static float lengthSquared(float[] g, int offset) {
        return g[offset] * g[offset] + g[offset + 1] * g[offset + 1] + g[offset + 2] * g[offset + 2];
    }

    /** UE's {@code CalcAngle}: {@code atan2((n2 × n1)·ê, n1·n2)} across the edge from p1 to p2. */
    static float dihedral(float[] positions, int[] elements, int offset) {
        return dihedral(positions, elements[offset], elements[offset + 1], elements[offset + 2], elements[offset + 3]);
    }

    static float dihedral(float[] q, int i1, int i2, int i3, int i4) {
        float ax = q[3 * i1] - q[3 * i3], ay = q[3 * i1 + 1] - q[3 * i3 + 1], az = q[3 * i1 + 2] - q[3 * i3 + 2];
        float bx = q[3 * i2] - q[3 * i3], by = q[3 * i2 + 1] - q[3 * i3 + 1], bz = q[3 * i2 + 2] - q[3 * i3 + 2];
        float n1x = ay * bz - az * by, n1y = az * bx - ax * bz, n1z = ax * by - ay * bx;
        float l1 = safeLength(n1x, n1y, n1z);
        n1x = l1 > 0 ? n1x / l1 : 0;
        n1y = l1 > 0 ? n1y / l1 : 0;
        n1z = l1 > 0 ? n1z / l1 : 0;
        float cx = q[3 * i2] - q[3 * i4], cy = q[3 * i2 + 1] - q[3 * i4 + 1], cz = q[3 * i2 + 2] - q[3 * i4 + 2];
        float dx = q[3 * i1] - q[3 * i4], dy = q[3 * i1 + 1] - q[3 * i4 + 1], dz = q[3 * i1 + 2] - q[3 * i4 + 2];
        float n2x = cy * dz - cz * dy, n2y = cz * dx - cx * dz, n2z = cx * dy - cy * dx;
        float l2 = safeLength(n2x, n2y, n2z);
        n2x = l2 > 0 ? n2x / l2 : 0;
        n2y = l2 > 0 ? n2y / l2 : 0;
        n2z = l2 > 0 ? n2z / l2 : 0;
        float ex = q[3 * i2] - q[3 * i1], ey = q[3 * i2 + 1] - q[3 * i1 + 1], ez = q[3 * i2 + 2] - q[3 * i1 + 2];
        float le = safeLength(ex, ey, ez);
        ex = le > 0 ? ex / le : 0;
        ey = le > 0 ? ey / le : 0;
        ez = le > 0 ? ez / le : 0;
        float cos = Math.clamp(n1x * n2x + n1y * n2y + n1z * n2z, -1f, 1f);
        float sin = Math.clamp(
                (n2y * n1z - n2z * n1y) * ex + (n2z * n1x - n2x * n1z) * ey + (n2x * n1y - n2y * n1x) * ez, -1f, 1f);
        return (float) Math.atan2(sin, cos);
    }

    /** {@code GetSafeNormal}'s length: 0 below UE's SMALL_NUMBER on the square (in cm², here blocks²). */
    private static float safeLength(float x, float y, float z) {
        float squared = x * x + y * y + z * z;
        return squared > 1.0e-12f ? (float) Math.sqrt(squared) : 0;
    }

    /** UE's {@code CalcGradients}: the angle, and its gradient for each of the four points into {@code out}. */
    private static float gradients(float[] q, int i1, int i2, int i3, int i4, float[] out) {
        float p1x = q[3 * i1], p1y = q[3 * i1 + 1], p1z = q[3 * i1 + 2];
        float p2x = q[3 * i2], p2y = q[3 * i2 + 1], p2z = q[3 * i2 + 2];
        float p3x = q[3 * i3], p3y = q[3 * i3 + 1], p3z = q[3 * i3 + 2];
        float p4x = q[3 * i4], p4y = q[3 * i4 + 1], p4z = q[3 * i4 + 2];
        float ex = p2x - p1x, ey = p2y - p1y, ez = p2z - p1z;
        float le = safeLength(ex, ey, ez);
        ex = le > 0 ? ex / le : 0;
        ey = le > 0 ? ey / le : 0;
        ez = le > 0 ? ez / le : 0;
        float ax = p1x - p3x, ay = p1y - p3y, az = p1z - p3z, bx = p2x - p3x, by = p2y - p3y, bz = p2z - p3z;
        float c1x = ay * bz - az * by, c1y = az * bx - ax * bz, c1z = ax * by - ay * bx;
        float l1 = (float) Math.sqrt(c1x * c1x + c1y * c1y + c1z * c1z);
        float n1x = divide(c1x, l1), n1y = divide(c1y, l1), n1z = divide(c1z, l1);
        float cx = p2x - p4x, cy = p2y - p4y, cz = p2z - p4z, dx = p1x - p4x, dy = p1y - p4y, dz = p1z - p4z;
        float c2x = cy * dz - cz * dy, c2y = cz * dx - cx * dz, c2z = cx * dy - cy * dx;
        float l2 = (float) Math.sqrt(c2x * c2x + c2y * c2y + c2z * c2z);
        float n2x = divide(c2x, l2), n2y = divide(c2y, l2), n2z = divide(c2z, l2);
        float n21x = n2y * n1z - n2z * n1y, n21y = n2z * n1x - n2x * n1z, n21z = n2x * n1y - n2y * n1x;
        float cos = Math.clamp(n1x * n2x + n1y * n2y + n1z * n2z, -1f, 1f);
        float sin = Math.clamp(n21x * ex + n21y * ey + n21z * ez, -1f, 1f);
        // dφ/dN1 / |N1| = (cos (ê × n2) - sin n2) / |N1|, dφ/dN2 / |N2| = (cos (n1 × ê) - sin n1) / |N2|
        float g1x = divide(cos * (ey * n2z - ez * n2y) - sin * n2x, l1);
        float g1y = divide(cos * (ez * n2x - ex * n2z) - sin * n2y, l1);
        float g1z = divide(cos * (ex * n2y - ey * n2x) - sin * n2z, l1);
        float g2x = divide(cos * (n1y * ez - n1z * ey) - sin * n1x, l2);
        float g2y = divide(cos * (n1z * ex - n1x * ez) - sin * n1y, l2);
        float g2z = divide(cos * (n1x * ey - n1y * ex) - sin * n1z, l2);
        // dφ/dP13 = (P2 - P3) × g1, dφ/dP23 = g1 × (P1 - P3), dφ/dP24 = (P1 - P4) × g2, dφ/dP14 = g2 × (P2 - P4)
        float d13x = by * g1z - bz * g1y, d13y = bz * g1x - bx * g1z, d13z = bx * g1y - by * g1x;
        float d23x = g1y * az - g1z * ay, d23y = g1z * ax - g1x * az, d23z = g1x * ay - g1y * ax;
        float d24x = dy * g2z - dz * g2y, d24y = dz * g2x - dx * g2z, d24z = dx * g2y - dy * g2x;
        float d14x = g2y * cz - g2z * cy, d14y = g2z * cx - g2x * cz, d14z = g2x * cy - g2y * cx;
        out[0] = d13x + d14x;
        out[1] = d13y + d14y;
        out[2] = d13z + d14z;
        out[3] = d23x + d24x;
        out[4] = d23y + d24y;
        out[5] = d23z + d24z;
        out[6] = -d13x - d23x;
        out[7] = -d13y - d23y;
        out[8] = -d13z - d23z;
        out[9] = -d14x - d24x;
        out[10] = -d14y - d24y;
        out[11] = -d14z - d24z;
        return (float) Math.atan2(sin, cos);
    }

    /** UE's {@code SafeDivide}: 0 unless the denominator exceeds {@code SMALL_NUMBER}. */
    private static float divide(float numerator, float denominator) {
        return denominator > 1.0e-8f ? numerator / denominator : 0;
    }

    /**
     * UE's "area" constraint, which is an axial spring ({@code PBDAxialSpringConstraints.cpp:79-99}): one point of each
     * triangle held at its rest distance from a fixed point of the opposite edge.
     */
    private void applyAxialSprings() {
        int[] c3 = build.axial;
        float[] bary = build.axialBary, rest = build.axialRest;
        for (int c = 0; c < bary.length; c++) {
            int i1 = c3[3 * c], i2 = c3[3 * c + 1], i3 = c3[3 * c + 2];
            float b = bary[c];
            float pointInverseMass = invM[i3] * (1 - b) + invM[i2] * b;
            if (invM[i1] == 0 && pointInverseMass == 0) {
                continue;
            }
            float px = (p[3 * i2] - p[3 * i3]) * b + p[3 * i3];
            float py = (p[3 * i2 + 1] - p[3 * i3 + 1]) * b + p[3 * i3 + 1];
            float pz = (p[3 * i2 + 2] - p[3 * i3 + 2]) * b + p[3 * i3 + 2];
            float dx = p[3 * i1] - px, dy = p[3 * i1 + 1] - py, dz = p[3 * i1 + 2] - pz;
            float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance <= 1.0e-8f) {
                continue;
            }
            float f = areaStiffness.get(build.axialStiffness, c)
                    * (distance - rest[c] * meshScale)
                    / (distance * (pointInverseMass + invM[i1]));
            float multiplier = 2 / (Math.max(b, 1 - b) + 1);
            if (invM[i1] > 0) {
                float k = multiplier * invM[i1] * f;
                p[3 * i1] -= k * dx;
                p[3 * i1 + 1] -= k * dy;
                p[3 * i1 + 2] -= k * dz;
            }
            if (invM[i2] > 0) {
                float k = multiplier * invM[i2] * b * f;
                p[3 * i2] += k * dx;
                p[3 * i2 + 1] += k * dy;
                p[3 * i2 + 2] += k * dz;
            }
            if (invM[i3] > 0) {
                float k = multiplier * invM[i3] * (1 - b) * f;
                p[3 * i3] += k * dx;
                p[3 * i3 + 1] += k * dy;
                p[3 * i3 + 2] += k * dz;
            }
        }
    }

    /**
     * UE's max distance ({@code PBDSphericalConstraint.h:115-142}): a free particle kept within its distance of where
     * the animation has it this substep. The distance is in blocks, so it scales with the host, and with the runtime
     * {@link #setMaxDistanceScale}.
     */
    private void applyMaxDistance() {
        ClothWeightedValue value = config.maxDistance;
        float[] mask = build.masks.get(ClothTarget.MAX_DISTANCE);
        float low = Math.max(value.low, 0), high = Math.max(value.high, 0);
        boolean varies = mask != null && Math.abs(high - low) > 1.0e-4f;
        float scale = hostScale * maxDistanceScale;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            float radius = (varies ? low + (high - low) * mask[i] : low) * scale;
            float dx = p[3 * i] - interp[3 * i],
                    dy = p[3 * i + 1] - interp[3 * i + 1],
                    dz = p[3 * i + 2] - interp[3 * i + 2];
            float distanceSquared = dx * dx + dy * dy + dz * dz;
            // UE's dead zone, SMALL_NUMBER in cm²
            if (distanceSquared > radius * radius + 1.0e-12f) {
                float k = radius / (float) Math.sqrt(distanceSquared);
                p[3 * i] = interp[3 * i] + k * dx;
                p[3 * i + 1] = interp[3 * i + 1] + k * dy;
                p[3 * i + 2] = interp[3 * i + 2] + k * dz;
            }
        }
    }

    /**
     * UE's backstop ({@code PBDSphericalConstraint.h:347-417}): a sphere of the backstop radius behind the animated
     * surface, its near side the backstop distance behind it; a particle inside is pushed to its surface. On only where
     * some particle has a radius.
     */
    private void applyBackstop() {
        ClothWeightedValue distanceValue = config.backstopDistance, radiusValue = config.backstopRadius;
        float[] distanceMask = build.masks.get(ClothTarget.BACKSTOP_DISTANCE);
        float[] radiusMask = build.masks.get(ClothTarget.BACKSTOP_RADIUS);
        float radiusLow = Math.max(radiusValue.low, 0), radiusHigh = Math.max(radiusValue.high, 0);
        boolean radiusVaries = radiusMask != null && Math.abs(radiusHigh - radiusLow) > 1.0e-4f;
        if (!(radiusLow > 0 || (radiusVaries && radiusHigh > 0))) {
            return;
        }
        boolean distanceVaries = distanceMask != null && distanceValue.varies();
        boolean legacy = config.useLegacyBackstop;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            float d = (distanceVaries
                            ? distanceValue.low + (distanceValue.high - distanceValue.low) * distanceMask[i]
                            : distanceValue.low)
                    * hostScale;
            float radius =
                    (radiusVaries ? radiusLow + (radiusHigh - radiusLow) * radiusMask[i] : radiusLow) * hostScale;
            float ax = interp[3 * i], ay = interp[3 * i + 1], az = interp[3 * i + 2];
            float nx = interpNormal[3 * i], ny = interpNormal[3 * i + 1], nz = interpNormal[3 * i + 2];
            float offset = legacy ? d : radius + d;
            float cx = ax - offset * nx, cy = ay - offset * ny, cz = az - offset * nz;
            float dx = p[3 * i] - cx, dy = p[3 * i + 1] - cy, dz = p[3 * i + 2] - cz;
            float distanceSquared = dx * dx + dy * dy + dz * dz;
            if (distanceSquared < 1.0e-12f) {
                float surface = legacy ? d - radius : d;
                p[3 * i] = ax - surface * nx;
                p[3 * i + 1] = ay - surface * ny;
                p[3 * i + 2] = az - surface * nz;
            } else if (distanceSquared < radius * radius) {
                float k = radius / (float) Math.sqrt(distanceSquared);
                p[3 * i] = cx + k * dx;
                p[3 * i + 1] = cy + k * dy;
                p[3 * i + 2] = cz + k * dz;
            }
        }
    }

    /** UE's anim drive ({@code PBDAnimDriveConstraint.h:198-215}): towards the animation, and damped against its motion. */
    private void applyAnimDrive(float dt) {
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            float ks = animDriveStiffness.get(build.animDriveStiffness, i);
            float kd = animDriveDamping.get(build.animDriveDamping, i);
            int k = 3 * i;
            for (int axis = 0; axis < 3; axis++) {
                p[k + axis] -= ks * (p[k + axis] - interp[k + axis]);
                float relative = (p[k + axis] - x[k + axis]) - animVelocity[k + axis] * dt;
                p[k + axis] -= kd * relative;
            }
        }
    }

    /**
     * UE's {@code FPerParticlePBDCollisionConstraint} ({@code PerParticlePBDCollisionConstraint.cpp:158-301}): every
     * free particle against every collider, pushed out to the thickness along the shape's normal, then the fast
     * position-based friction against the collider's own motion. No broadphase, as UE.
     */
    private void collide(float dt, float thickness) {
        float mu = config.friction;
        boolean friction = mu > 1.0e-4f;
        int count = colliders.count();
        float[] cx = colliders.x, cv = colliders.v, cw = colliders.w;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            int k = 3 * i;
            for (int c = 0; c < count; c++) {
                if (!colliders.active(c)
                        || colliders.still(c) && colliders.clearOfStill(c, p[k], p[k + 1], p[k + 2], thickness)) {
                    continue;
                }
                float phi = colliders.phi(c, p[k], p[k + 1], p[k + 2], normal);
                float penetration = thickness - phi;
                if (!(penetration > 0)) {
                    continue;
                }
                if (colliders.oneSided(c)) {
                    // a one-sided tapered capsule always pushes out on its +X side (UE :195-201)
                    penetration = colliders.reflectOneSided(c, p[k], p[k + 1], p[k + 2], penetration, normal);
                }
                p[k] += penetration * normal[0];
                p[k + 1] += penetration * normal[1];
                p[k + 2] += penetration * normal[2];
                if (friction) {
                    friction(k, c, cx, cv, cw, penetration * mu, dt);
                }
            }
        }
    }

    /**
     * UE's fast position-based friction: the particle's motion this substep relative to the collider's surface at that
     * point, its tangential part removed up to the penetration times the coefficient.
     */
    private void friction(int k, int c, float[] cx, float[] cv, float[] cw, float limit, float dt) {
        float rx = p[k] - cx[3 * c], ry = p[k + 1] - cx[3 * c + 1], rz = p[k + 2] - cx[3 * c + 2];
        float wx = cw[3 * c], wy = cw[3 * c + 1], wz = cw[3 * c + 2];
        float svx = cv[3 * c] + (wy * rz - wz * ry),
                svy = cv[3 * c + 1] + (wz * rx - wx * rz),
                svz = cv[3 * c + 2] + (wx * ry - wy * rx);
        float dx = (p[k] - x[k]) - svx * dt,
                dy = (p[k + 1] - x[k + 1]) - svy * dt,
                dz = (p[k + 2] - x[k + 2]) - svz * dt;
        float along = dx * normal[0] + dy * normal[1] + dz * normal[2];
        float tx = dx - along * normal[0], ty = dy - along * normal[1], tz = dz - along * normal[2];
        float tangent = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (tangent >= 1.0e-8f) {
            float ratio = Math.min(limit, tangent) / tangent;
            p[k] -= ratio * tx;
            p[k + 1] -= ratio * ty;
            p[k + 2] -= ratio * tz;
        }
    }

    /**
     * UE's {@code FPerParticlePBDCCDCollisionConstraint} ({@code PerParticlePBDCCDCollisionConstraint.h:63-127}): the
     * particle's sweep from its substep start against the collider's sweep, stopped at the first contact. A block box the
     * move keeps clear of is not swept: the same answer, as {@link #collide} has it.
     */
    private void collideContinuous(float dt, float thickness) {
        float mu = config.friction;
        int count = colliders.count();
        float[] cx = colliders.x, cv = colliders.v, cw = colliders.w;
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            int k = 3 * i;
            for (int c = 0; c < count; c++) {
                if (!colliders.active(c)
                        || colliders.still(c)
                                && colliders.sweepClearOfStill(
                                        c, x[k], x[k + 1], x[k + 2], p[k], p[k + 1], p[k + 2], thickness)) {
                    continue;
                }
                if (!colliders.intersect(
                        c, x[k], x[k + 1], x[k + 2], p[k], p[k + 1], p[k + 2], thickness, contact, normal)) {
                    continue;
                }
                float penetration = Math.max(
                                0,
                                normal[0] * (contact[0] - p[k])
                                        + normal[1] * (contact[1] - p[k + 1])
                                        + normal[2] * (contact[2] - p[k + 2]))
                        + ClothColliders.POINT_ON_PLANE;
                p[k] += penetration * normal[0];
                p[k + 1] += penetration * normal[1];
                p[k + 2] += penetration * normal[2];
                friction(k, c, cx, cv, cw, penetration * mu, dt);
            }
        }
    }

    private void updateBounds(float[] x) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, x[3 * i]);
            minY = Math.min(minY, x[3 * i + 1]);
            minZ = Math.min(minZ, x[3 * i + 2]);
            maxX = Math.max(maxX, x[3 * i]);
            maxY = Math.max(maxY, x[3 * i + 1]);
            maxZ = Math.max(maxZ, x[3 * i + 2]);
        }
        bounds[0] = minX;
        bounds[1] = minY;
        bounds[2] = minZ;
        bounds[3] = maxX;
        bounds[4] = maxY;
        bounds[5] = maxZ;
    }

    private static void put(float[] array, int i, Vector3fc value) {
        array[3 * i] = value.x();
        array[3 * i + 1] = value.y();
        array[3 * i + 2] = value.z();
    }

    private static void normalise(Quaternionf q) {
        float lengthSquared = q.lengthSquared();
        if (lengthSquared > 1.0e-12f && Float.isFinite(lengthSquared)) {
            q.normalize();
        } else {
            q.identity();
        }
    }

    /** What {@link #largestScale} says of a matrix scaled away */
    private static final float NO_SCALE = 0;

    /**
     * The longest of a matrix's three axes, as Unreal takes a component's scale ({@code GetScale3D().GetMax()}); for
     * one scaled away, {@link #NO_SCALE}.
     */
    private static float largestScale(Matrix4fc matrix) {
        float x = matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01() + matrix.m02() * matrix.m02();
        float y = matrix.m10() * matrix.m10() + matrix.m11() * matrix.m11() + matrix.m12() * matrix.m12();
        float z = matrix.m20() * matrix.m20() + matrix.m21() * matrix.m21() + matrix.m22() * matrix.m22();
        float scale = (float) Math.sqrt(Math.max(x, Math.max(y, z)));
        return Float.isFinite(scale) && scale > 1.0e-5f ? scale : NO_SCALE;
    }

    // =====================================================================================================
    // Outputs
    // =====================================================================================================

    public ClothBuild build() {
        return build;
    }

    public int particleCount() {
        return n;
    }

    /**
     * The particles after the last step, simulation space, xyz each — while suspended, carried to where the reference
     * bone is now. Read between steps; do not write.
     */
    public float[] positions() {
        return showingCarried ? shownX : x;
    }

    /** Their unit normals, front side, simulation space. */
    public float[] normals() {
        return showingCarried ? shownNormals : normals;
    }

    /** Where the animation put each particle this frame, simulation space: the skinned simulation mesh. */
    public float[] animatedPositions() {
        return anim;
    }

    public float[] velocities() {
        return v;
    }

    /** {@code [minX, minY, minZ, maxX, maxY, maxZ]} of the particles, simulation space. Do not write. */
    public float[] bounds() {
        return bounds;
    }

    /** The model-to-simulation transform the last step used. */
    public Matrix4fc modelToSim() {
        return modelToSim;
    }

    /** Its inverse: what brings {@link #positions()} into the bones' space for drawing. */
    public Matrix4fc simToModel() {
        return AffineInverse.of(modelToSim, simToModel);
    }

    /**
     * A mesh unit in simulation space, as the last step saw it: what the lengths the cloth's shape gives it are kept at.
     */
    public float meshScale() {
        return meshScale;
    }

    /**
     * A mesh unit in the bones' space, as the last step saw it: the reference joint's skin matrix's scale, what the
     * drawing rebuilds the surface in that space by. {@link #meshScale()} is this times {@link #hostScale()}.
     */
    public float skinScale() {
        return skinScale;
    }

    /**
     * The host's scale in simulation space, its largest axis, as the last step saw it: what the distances typed into
     * the asset in blocks are kept at.
     */
    public float hostScale() {
        return hostScale;
    }

    public ClothColliders colliders() {
        return colliders;
    }

    /** Edges through the cloth's own triangles the last substep's intersection analysis found; 0 when it is off. */
    int selfIntersectionCount() {
        ClothSelfIntersection analysis = self == null ? null : self.intersections();
        return analysis == null ? 0 : analysis.intersectionCount();
    }

    public int lastIterations() {
        return lastIterations;
    }

    /** The smoothed time the last step took, which is what it simulated (UE's smoothed delta). */
    public float lastDeltaTime() {
        return smoothedDelta;
    }

    public int lastSubsteps() {
        return lastSubsteps;
    }

    public int framesSimulated() {
        return framesSimulated;
    }

    /** What the last stepped frame was: teleported, reset, or neither. */
    public TeleportMode lastTeleportMode() {
        return lastMode;
    }

    // ---- what an editor's debug drawing reads, between steps ----

    /** The animated surface's normals this frame, simulation space: the direction the distances are measured along. */
    public float[] animatedNormals() {
        return animNormal;
    }

    /** The wind the last frame was given, blocks per second, simulation space. */
    public Vector3fc wind() {
        return wind;
    }

    /** How far particle {@code i} may move from where the animation has it now, simulation space; 0 when pinned. */
    public float maxDistanceOf(int i) {
        if (invM[i] == 0) {
            return 0;
        }
        ClothWeightedValue value = config.maxDistance;
        float[] mask = build.masks.get(ClothTarget.MAX_DISTANCE);
        float low = Math.max(value.low, 0), high = Math.max(value.high, 0);
        boolean varies = mask != null && Math.abs(high - low) > 1.0e-4f;
        return (varies ? low + (high - low) * mask[i] : low) * hostScale * maxDistanceScale;
    }

    /**
     * Particle {@code i}'s backstop sphere, simulation space — its centre xyz and radius into {@code out} — or false when
     * it has none.
     */
    public boolean backstopOf(int i, float[] out) {
        ClothWeightedValue distanceValue = config.backstopDistance, radiusValue = config.backstopRadius;
        float[] radiusMask = build.masks.get(ClothTarget.BACKSTOP_RADIUS);
        float[] distanceMask = build.masks.get(ClothTarget.BACKSTOP_DISTANCE);
        float radiusLow = Math.max(radiusValue.low, 0), radiusHigh = Math.max(radiusValue.high, 0);
        boolean radiusVaries = radiusMask != null && Math.abs(radiusHigh - radiusLow) > 1.0e-4f;
        float radius = (radiusVaries ? radiusLow + (radiusHigh - radiusLow) * radiusMask[i] : radiusLow) * hostScale;
        if (invM[i] == 0 || !(radius > 0) || !backstopEnabled) {
            return false;
        }
        float d = (distanceMask != null && distanceValue.varies()
                        ? distanceValue.low + (distanceValue.high - distanceValue.low) * distanceMask[i]
                        : distanceValue.low)
                * hostScale;
        float offset = config.useLegacyBackstop ? d : radius + d;
        out[0] = anim[3 * i] - offset * animNormal[3 * i];
        out[1] = anim[3 * i + 1] - offset * animNormal[3 * i + 1];
        out[2] = anim[3 * i + 2] - offset * animNormal[3 * i + 2];
        out[3] = radius;
        return true;
    }

    /** How hard particle {@code i} is pulled back to the animation, 0..1 before the frame rate is taken in. */
    public float animDriveOf(int i) {
        return ClothStiffness.clamp01(
                config.animDriveStiffness.value(build.masks.get(ClothTarget.ANIM_DRIVE_STIFFNESS), i));
    }

    /** How thick the colliders are made for this cloth, simulation space: blocks, at the host's scale. */
    public float collisionThickness() {
        return config.collisionThickness * hostScale;
    }

    // =====================================================================================================
    // Runtime control: the component's properties and UE's interactors
    // =====================================================================================================

    /**
     * The live parameters, a copy of the cloth's own: anything set here lasts until the cloth is built again. The
     * fields {@link ClothConfig} names as built-in take a new {@link ClothBuild} to change.
     */
    public ClothConfig config() {
        return config;
    }

    /** UE's {@code SetAnimDrive}. */
    public void setAnimDrive(float stiffnessLow, float stiffnessHigh, float dampingLow, float dampingHigh) {
        config.animDriveStiffness.set(stiffnessLow, stiffnessHigh);
        config.animDriveDamping.set(dampingLow, dampingHigh);
    }

    /** UE's {@code SetDamping}. */
    public void setDamping(float damping, float localDamping) {
        config.damping = damping;
        config.localDamping = localDamping;
    }

    /** UE's per-cloth {@code SetGravity}: a scale on the world's, or a gravity of its own. */
    public void setGravity(float scale, boolean override, Vector3fc gravity) {
        config.gravityScale = scale;
        config.useGravityOverride = override;
        config.gravity.set(gravity);
    }

    /** UE's {@code EnableGravityOverride}: replaces the world's gravity, and the cloth's own override with it. */
    public void enableGravityOverride(Vector3fc gravity) {
        solverGravityOverride = true;
        solverGravity.set(gravity);
    }

    public void disableGravityOverride() {
        solverGravityOverride = false;
    }

    /** UE's {@code SetCollision}, the self collision thickness left as it is: thickness in blocks. */
    public void setCollision(float thickness, float friction, boolean useCcd) {
        config.collisionThickness = thickness;
        config.friction = friction;
        config.useCcd = useCcd;
    }

    /** UE's {@code SetCollision}: thicknesses in blocks (UE's defaults 1 cm and 2 cm). */
    public void setCollision(float thickness, float friction, boolean useCcd, float selfThickness) {
        setCollision(thickness, friction, useCcd);
        config.selfCollisionThickness = selfThickness;
    }

    /** UE's {@code SetVelocityScale}. */
    public void setVelocityScale(Vector3fc linear, float angular, float fictitiousAngularScale) {
        config.linearVelocityScale.set(linear);
        config.angularVelocityScale = angular;
        config.fictitiousAngularScale = fictitiousAngularScale;
    }

    /** {@link #setAerodynamics(float, float, Vector3fc)} with no wind of its own, as UE's defaults it. */
    public void setAerodynamics(float drag, float lift) {
        setAerodynamics(drag, lift, NO_WIND);
    }

    /**
     * UE's {@code SetAerodynamics}: drag and lift, the same painted or not, and a wind of the cloth's own blown on top
     * of the level's (blocks/s, level axes; UE's cm/s ÷ 100). The air's density stays UE's 1.225 kg/m³.
     */
    public void setAerodynamics(float drag, float lift, Vector3fc wind) {
        // UE sets FVector2f(Drag): Low and High alike, and the air's density back to 1.225
        // (ChaosClothingSimulationInteractor.cpp:135-146)
        config.drag.set(drag, drag);
        config.lift.set(lift, lift);
        airDensity = FLUID_DENSITY;
        ownWind.set(wind);
    }

    /** The cloth's own wind, blocks/s, level axes: blown on top of the level's. */
    public Vector3fc ownWind() {
        return ownWind;
    }

    private static final Vector3fc NO_WIND = new Vector3f();

    /** UE's component {@code ClothVelocityScale}: 0 to 1, how much of the reference bone's motion the cloth feels at all. */
    public void setClothVelocityScale(float scale) {
        clothVelocityScale = scale;
    }

    /** UE's {@code ClothMaxDistanceScale}: every max distance times this. */
    public void setMaxDistanceScale(float scale) {
        maxDistanceScale = scale;
    }

    public float maxDistanceScale() {
        return maxDistanceScale;
    }

    /** UE's {@code SuspendClothingSimulation}: no stepping; the last shape is carried with the reference bone. */
    public void suspend() {
        suspended = true;
    }

    /** UE's {@code ResumeClothingSimulation}, which teleports so the time away is not felt as one jerk. */
    public void resume() {
        if (suspended) {
            suspended = false;
            teleport();
        }
    }

    public boolean isSuspended() {
        return suspended;
    }

    /**
     * UE's {@code TeleportDistanceThreshold}, blocks (UE's 300 cm); the reference bone jumping further teleports. 0 or
     * less never.
     */
    public void setTeleportDistanceThreshold(float blocks) {
        teleportDistance = blocks;
    }

    /** UE's {@code TeleportRotationThreshold}, degrees; 0 (the default) or less never. */
    public void setTeleportRotationThreshold(float degrees) {
        teleportRotationDegrees = degrees;
    }

    /** UE's {@code bResetAfterTeleport}: whether a jump past the thresholds also resets the shape (default true). */
    public void setResetAfterTeleport(boolean reset) {
        resetAfterTeleport = reset;
    }

    public float teleportDistanceThreshold() {
        return teleportDistance;
    }

    public float teleportRotationThreshold() {
        return teleportRotationDegrees;
    }

    public boolean resetAfterTeleport() {
        return resetAfterTeleport;
    }

    public float clothVelocityScale() {
        return clothVelocityScale;
    }

    /** What the next stepped frame is asked to be: a teleport, a reset, or neither. */
    public TeleportMode requestedTeleportMode() {
        return requested;
    }

    /** UE's {@code ResetClothTeleportMode}: a teleport or reset asked for the next frame is not done after all. */
    public void resetTeleportMode() {
        requested = TeleportMode.NONE;
    }

    // ---- UE's interactors' remaining setters ----

    /**
     * UE's {@code SetMaterial}: the stiffness of the edges, the bending and the area, each a Low and a High (the High
     * where its layer is painted full), 0 to 1.
     */
    public void setMaterial(
            float edgeLow, float edgeHigh, float bendingLow, float bendingHigh, float areaLow, float areaHigh) {
        config.edgeStiffness.set(edgeLow, edgeHigh);
        config.bendingStiffness.set(bendingLow, bendingHigh);
        config.areaStiffness.set(areaLow, areaHigh);
    }

    /**
     * UE's {@code SetMaterialLinear}: the old linear stiffnesses, each turned into the exponential one as UE turns it
     * ({@link #fromLinearStiffness}) for Low, with High 1.
     */
    public void setMaterialLinear(float edge, float bending, float area) {
        setMaterial(fromLinearStiffness(edge), 1, fromLinearStiffness(bending), 1, fromLinearStiffness(area), 1);
    }

    /**
     * UE's linear-to-exponential stiffness of its old setters ({@code ChaosClothingSimulationInteractor.cpp:24,55-57}):
     * {@code clamp(ln(x) / ln(1000) + 1, 0, 1)}.
     */
    public static float fromLinearStiffness(float linear) {
        float value = (float) (Math.log(linear) / Math.log(1000) + 1);
        return Float.isNaN(value) ? 0 : Math.clamp(value, 0f, 1f);
    }

    /**
     * UE's {@code SetMaterialBuckling}: the fold past which the bending elements soften (only the ratio's first value
     * counts, as UE's), and how stiff they are once folded, Low and High.
     */
    public void setMaterialBuckling(float bucklingRatio, float stiffnessLow, float stiffnessHigh) {
        config.bucklingRatio = bucklingRatio;
        config.bucklingStiffness.set(stiffnessLow, stiffnessHigh);
    }

    /** UE's {@code SetLongRangeAttachment}: the tethers' stiffness and how far past their length they let out. */
    public void setLongRangeAttachment(float stiffnessLow, float stiffnessHigh, float scaleLow, float scaleHigh) {
        config.tetherStiffness.set(stiffnessLow, stiffnessHigh);
        config.tetherScale.set(scaleLow, scaleHigh);
    }

    /** UE's {@code SetLongRangeAttachmentLinear}: the stiffness as {@link #setMaterialLinear} turns one, the scale flat. */
    public void setLongRangeAttachmentLinear(float stiffness, float scale) {
        setLongRangeAttachment(fromLinearStiffness(stiffness), 1, scale, scale);
    }

    /** UE's {@code SetBackstop}: the backstop spheres on (as painted) or off. */
    public void setBackstop(boolean enabled) {
        backstopEnabled = enabled;
    }

    public boolean backstopEnabled() {
        return backstopEnabled;
    }

    /**
     * UE's {@code SetWind}: drag and lift on each side, Low and High, the air's density (kg per cubic block) and a wind
     * of the cloth's own blown on top of the level's (blocks/s, level axes). The outer pair is used where the cloth's own
     * Outer Drag / Outer Lift switches are on, as UE's.
     */
    public void setWind(
            float dragLow,
            float dragHigh,
            float liftLow,
            float liftHigh,
            float airDensity,
            Vector3fc wind,
            float outerDragLow,
            float outerDragHigh,
            float outerLiftLow,
            float outerLiftHigh) {
        config.drag.set(dragLow, dragHigh);
        config.lift.set(liftLow, liftHigh);
        config.outerDrag.set(outerDragLow, outerDragHigh);
        config.outerLift.set(outerLiftLow, outerLiftHigh);
        this.airDensity = airDensity;
        ownWind.set(wind);
    }

    /** The air's density the drag and lift are worked with, kg per cubic block: UE's 1.225 unless set. */
    public float airDensity() {
        return airDensity;
    }

    /** UE's {@code SetPressure}: the push along the facing, Low and High. */
    public void setPressure(float low, float high) {
        config.pressure.set(low, high);
    }

    /**
     * UE's {@code SetAnimDriveLinear}: the old linear pull, as High with Low 0 (UE keeps Low 0 for its old painted
     * masks), the damping 0 to 1.
     */
    public void setAnimDriveLinear(float stiffness) {
        setAnimDrive(0, fromLinearStiffness(stiffness), 0, 1);
    }

    /**
     * UE's {@code SetVelocityClamps}: each clamp on or off, and its limit — blocks per second, blocks per second squared,
     * radians per second, radians per second squared (UE's angular limits are in radians too).
     */
    public void setVelocityClamps(
            boolean linearVelocity,
            Vector3fc maxLinearVelocity,
            boolean linearAcceleration,
            Vector3fc maxLinearAcceleration,
            boolean angularVelocity,
            float maxAngularVelocity,
            boolean angularAcceleration,
            float maxAngularAcceleration) {
        config.enableLinearVelocityClamping = linearVelocity;
        config.maxLinearVelocity.set(maxLinearVelocity);
        config.enableLinearAccelerationClamping = linearAcceleration;
        config.maxLinearAcceleration.set(maxLinearAcceleration);
        config.enableAngularVelocityClamping = angularVelocity;
        config.maxAngularVelocity = maxAngularVelocity;
        config.enableAngularAccelerationClamping = angularAcceleration;
        config.maxAngularAcceleration = maxAngularAcceleration;
    }

    /** UE's {@code SetNumIterations}: iterations per sixtieth of a second ({@link #iterations}). */
    public void setIterations(int iterations) {
        config.iterationCount = iterations;
    }

    /** UE's {@code SetMaxNumIterations}. */
    public void setMaxIterations(int iterations) {
        config.maxIterationCount = iterations;
    }

    /** UE's {@code SetNumSubsteps}. */
    public void setSubsteps(int substeps) {
        config.subdivisionCount = substeps;
    }

    /** Particles held by the animation, as built: UE's {@code GetNumKinematicParticles}. */
    public int kinematicParticleCount() {
        return kinematicCount;
    }

    /** Particles the solver moves: UE's {@code GetNumDynamicParticles}. */
    public int dynamicParticleCount() {
        return n - kinematicCount;
    }

    /**
     * Takes the live parameters of {@code from} — the cloth's asset as it is now — in place of the ones running, without
     * starting over (UE's {@code RefreshClothConfig}); what a build bakes ({@link ClothConfig}) stays as it was built,
     * as only a new build changes it. Settings made since through a setter are replaced; apply them again after.
     */
    public void refreshConfig(ClothConfig from) {
        ClothConfig built = build.config();
        config.set(from);
        config.maxDistance.set(built.maxDistance);
        config.useGeodesicTethers = built.useGeodesicTethers;
        config.flatnessRatio.set(built.flatnessRatio);
        config.useBendingElements = built.useBendingElements;
        config.useSelfCollisions = built.useSelfCollisions;
        config.useSelfIntersections = built.useSelfIntersections;
        config.useSelfCollisionSpheres = built.useSelfCollisionSpheres;
        config.selfCollisionSphereRadius = built.selfCollisionSphereRadius;
        config.selfCollisionSphereRadiusCullMultiplier = built.selfCollisionSphereRadiusCullMultiplier;
    }

    /**
     * Whether collider {@code c} touches the cloth as the last step left it: some point the solver collides with it
     * within its thickness and {@code slack} — a moving one, as a point the animation holds is never pushed (UE's collided
     * flag skips them too, {@code PerParticlePBDCollisionConstraint.cpp:171-173}). A block's box a point is clear of
     * along some axis is ruled out without measuring. What a debug view colours a collider by; between steps.
     */
    public boolean touches(int c, float slack) {
        float reach = collisionThickness() + slack;
        float[] at = positions();
        boolean still = colliders.still(c);
        for (int i = 0; i < n; i++) {
            if (invM[i] == 0) {
                continue;
            }
            float px = at[3 * i], py = at[3 * i + 1], pz = at[3 * i + 2];
            if (still && colliders.clearOfStill(c, px, py, pz, reach)) {
                continue;
            }
            if (colliders.distance(c, px, py, pz) <= reach) {
                return true;
            }
        }
        return false;
    }
}
