package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.BodyPairRule;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.collision.PhysicsCategories;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.entity.StepUpOn;
import com.lowdragmc.minebox3d.physics.AngularDriveMode;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyBatch;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyPairTable;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintDrive;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointBatch;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.ConstraintLimitResponse;
import com.lowdragmc.minebox3d.physics.ConstraintMotion;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.SurfaceMaterial;
import com.lowdragmc.minebox3d.physics.SwingLimitShape;
import com.lowdragmc.minebox3d.physics.WorldEvents;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.IntConsumer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A physics asset made real in a MineBox3D world (doc 56 §17.4): a rigid body per asset body at its bone, a
 * constraint joint per constraint, the asset's collision rules in a body pair table. The editor's simulation, the Rigid
 * Body node and world ragdolls all build one; whoever owns the world steps it, on the world's thread.
 *
 * <p>Model space is the skeleton's, the bind pose's units (blocks); {@code modelToWorld} places it. A bone's scale (uniform,
 * its largest axis — Box3D has no scaled shapes) scales its shapes and joint frames when made, as UE scales by the
 * component's.
 */
public final class PhysicsAssetInstance implements AutoCloseable {

    /** The asset bodies' collision category (MineBox3D's registry); every instance's, so two ragdolls meet */
    public static final long BODY_CATEGORY = PhysicsCategories.PHYSICS_BODY;

    /** UE's sleep family "sensitive": a twentieth of the material's threshold */
    private static final float SENSITIVE_SLEEP = 1 / 20f;

    public static final class Settings {
        /** Bodies of {@link PhysicsType#DEFAULT} simulate (UE's component simulating); off, they follow the pose */
        public boolean simulate = true;
        /** The constraint profile the joints start in; null for each constraint's own */
        @Nullable
        public String constraintProfile;
        /** Physical materials by asset reference; null or unknown references get the default one */
        public Function<String, PhysicalMaterial> materials = ref -> null;
        /** A body set to Continuous Collision gets it (UE's Rigid Body node's {@code bAllowCCD}, off there) */
        public boolean allowCcd = true;
        /**
         * No two bodies a constraint joins meet, whatever its profile says — UE's Rigid Body node's
         * {@code bForceDisableCollisionBetweenConstraintBodies}, here for this instance and not written into the asset
         */
        public boolean disableJoinedCollision;
        /**
         * What the bodies are, as the physics has them — the pose source's collision profile's object type
         * ({@link PhysicsCategories}, doc 56 §21.7 #5)
         */
        public long category = PhysicsCategories.PHYSICS_BODY;
        /**
         * What they bump into — the profile's blocks, the physics of it; each body's asset says less still (its blocks,
         * entities and rigid bodies). Everything, by default: the Rigid Body node's bodies, which meet what the asset says
         */
        public long mask = ~0L;
        /**
         * The entity the bodies never meet, though they meet entities: the one they are the body of, whose box would push
         * them out of itself (doc 56 §20.9); null for none
         */
        @Nullable
        public Entity hostEntity;
        /** Whether an entity walking into a body may step up onto it (UE's skinned mesh's {@code CanCharacterStepUpOn}) */
        public StepUpOn stepUpOn = StepUpOn.YES;
        /**
         * Box3D damps the bodies; off, whoever steps them does — the Rigid Body node, which carries its bodies along with
         * its simulation space by velocity and damps only their speed in the space, as UE's damping is
         */
        public boolean solverDamping = true;
    }

    private final PhysicsWorld world;
    private final PhysicsAsset asset;
    private final Skeleton skeleton;
    private final Settings settings;
    private final List<Body> bodies = new ArrayList<>();
    /** By body: the asset's body, its skeleton joint, the bone's scale */
    private final List<PhysicsBody> bodySources = new ArrayList<>();
    /**
     * By body, what it runs on — UE's {@code FBodyInstance}: a copy of the asset's body that gameplay changes (gravity,
     * mass, damping, continuous collision) without touching the asset. An edit of the asset's body starts it again from the
     * asset.
     */
    private final List<PhysicsBody> bodyInstances = new ArrayList<>();
    /** By body: gone (UE's {@code TermBody}); its bone is the animation's from then on */
    private final boolean[] terminated;
    /** By body: out of the simulation where it is (UE's {@code SetPhysicsDisabled}) */
    private final boolean[] disabled;
    /**
     * By body: what its shapes weigh at density 1, body space — kept because Box3D weighs only a moving body, where UE's
     * bodies that follow the animation weigh what they would simulating ({@link #restMass})
     */
    private final List<MassData> shapeMass = new ArrayList<>();
    /** UE's {@code SetPhysMaterialOverride}: every body's material; null for each one's own */
    @Nullable
    private PhysicalMaterial materialOverride;

    private final int[] jointOf;
    private final float[] scaleOf;
    private final List<ConstraintJoint> joints = new ArrayList<>();
    /** By joint, its parent body and its child body */
    private final IntArrayList jointBodies = new IntArrayList();

    private final List<PhysicsConstraint> jointSources = new ArrayList<>();
    /** What each body and joint was made or last brought up to date from — what {@link #refresh} tells an edit by */
    private final List<PhysicsBody> builtBodies = new ArrayList<>();

    private final List<PhysicsConstraint> builtJoints = new ArrayList<>();
    /**
     * By joint, the settings it runs on now — UE's {@code ProfileInstance}, a copy of the profile applied that gameplay
     * changes (motors, limits). Not {@code source.profile(profile)}: a joint the named profile does not have keeps what
     * it had (UE's {@code SetConstraintProfileForAll(…, bDefaultIfNotFound = false)}), which may be another profile's, and a
     * joint is looked up by its source here, not asked of the asset again.
     */
    private final Map<PhysicsConstraint, ConstraintProfile> applied = new IdentityHashMap<>();

    @Nullable
    private final BodyPairTable pairs;

    private PairState pairsBuiltFrom;
    /** By body: whether it simulates now, or follows its bone (UE's per-body {@code bSimulatePhysics}) */
    private final boolean[] simulating;
    /**
     * By body: held where it lies by a level's limit on moving ragdolls ({@link #hold}) — a static body for now, simulating
     * as far as the pose and the API are concerned
     */
    private final boolean[] held;

    private boolean anyHeld;
    /** The bodies that follow their bones and where to, made again when one changes over */
    @Nullable
    private BodyBatch kinematic;

    private int[] kinematicBodies = new int[0];
    private double[] kinematicTargets = new double[0];
    private boolean kinematicChanged = true;

    @Nullable
    private String profile;

    private boolean closed;

    private PhysicsAssetInstance(
            PhysicsWorld world,
            PhysicsAsset asset,
            Skeleton skeleton,
            ModelPose pose,
            Matrix4dc modelToWorld,
            Settings settings) {
        this.world = world;
        this.asset = asset;
        this.skeleton = skeleton;
        this.settings = settings;
        this.profile = settings.constraintProfile;

        List<Integer> joints = new ArrayList<>();
        List<Float> scales = new ArrayList<>();
        Matrix4d bone = new Matrix4d();
        Matrix4f bind = new Matrix4f(), scratch = new Matrix4f();
        float worldScale = scaleOf(modelToWorld);
        for (PhysicsBody source : asset.bodies) {
            int joint = skeleton.indexOf(source.bone);
            if (joint < 0 || source.shapes.isEmpty()) {
                continue;
            }
            boneToWorld(pose, joint, modelToWorld, bone);
            // the placement's scale and the bone's — the bind pose's for a body that ignores the animation's (UE)
            float scale = source.skipScaleFromAnimation
                    ? worldScale * scaleOf(skeleton.bindComponentTransform(joint, bind, scratch))
                    : scaleOf(bone);
            PhysicsBody instance = source.copy();
            bodies.add(createBody(instance, bone, scale, joint));
            bodySources.add(source);
            bodyInstances.add(instance);
            builtBodies.add(source.copy());
            joints.add(joint);
            scales.add(scale);
        }
        jointOf = joints.stream().mapToInt(Integer::intValue).toArray();
        scaleOf = new float[scales.size()];
        for (int i = 0; i < scaleOf.length; i++) {
            scaleOf[i] = scales.get(i);
        }

        for (PhysicsConstraint source : asset.constraints) {
            int child = indexOf(source.childBone), parent = indexOf(source.parentBone);
            if (child < 0 || parent < 0 || child == parent) {
                continue;
            }
            ConstraintProfile chosen = source.profile(profile);
            ConstraintJointDef def = new ConstraintJointDef()
                    .bodies(bodies.get(parent), bodies.get(child))
                    .localFrameA(
                            source.parentPosition.x * scaleOf[parent],
                            source.parentPosition.y * scaleOf[parent],
                            source.parentPosition.z * scaleOf[parent],
                            source.parentRotation)
                    .localFrameB(
                            source.childPosition.x * scaleOf[child],
                            source.childPosition.y * scaleOf[child],
                            source.childPosition.z * scaleOf[child],
                            source.childRotation)
                    .collideConnected(!chosen.disableCollision);
            breakThresholds(chosen, def);
            toJoint(chosen, def.settings, source.scaleLinearLimits ? scaleOf[parent] : 1);
            this.joints.add(world.createJoint(def));
            jointBodies.add(parent);
            jointBodies.add(child);
            jointSources.add(source);
            builtJoints.add(source.copy());
            applied.put(source, chosen.copy());
        }

        pairs = bodies.isEmpty() ? null : new BodyPairTable(bodies.toArray(Body[]::new));
        applyPairs();

        terminated = new boolean[bodies.size()];
        disabled = new boolean[bodies.size()];
        simulating = new boolean[bodies.size()];
        held = new boolean[bodies.size()];
        for (int i = 0; i < bodies.size(); i++) {
            simulating[i] = bodies.get(i).type() == BodyType.DYNAMIC;
            // its joints are made now: where they hold it decides how hard it turns
            condition(i);
        }
    }

    /**
     * The asset's bodies at the bones of {@code pose} (model space) placed by {@code modelToWorld}, at rest. On the world's
     * thread.
     */
    public static PhysicsAssetInstance create(
            PhysicsWorld world,
            PhysicsAsset asset,
            Skeleton skeleton,
            ModelPose pose,
            Matrix4dc modelToWorld,
            Settings settings) {
        return new PhysicsAssetInstance(world, asset, skeleton, pose, modelToWorld, settings);
    }

    // ---- bodies --------------------------------------------------------------------------------------------------

    private Body createBody(PhysicsBody source, Matrix4dc boneToWorld, float scale, int joint) {
        PhysicalMaterial material = material(source);
        boolean simulated = source.physicsType == PhysicsType.SIMULATED
                || source.physicsType == PhysicsType.DEFAULT && settings.simulate;
        Vector3d position = boneToWorld.getTranslation(new Vector3d());
        Quaternionf rotation = new Quaternionf();
        Rotations.of(boneToWorld, rotation);
        // made moving whatever it will be: Box3D weighs only a moving body's shapes, and what a following one weighs is
        // read off it too (UE's kinematic bodies keep their mass)
        BodyDef def = new BodyDef()
                .type(BodyType.DYNAMIC)
                .position(position.x, position.y, position.z)
                .rotation(rotation)
                .damping(
                        settings.solverDamping ? source.linearDamping : 0,
                        settings.solverDamping ? source.angularDamping : 0)
                .gravityScale(source.enableGravity ? source.gravityScale : 0)
                .bullet(source.useCcd && settings.allowCcd)
                .name(source.bone)
                .userData(bodies.size());
        def.sleepThreshold = sleep(source, material);
        Body body = world.createBody(def);
        createShapes(body, source, surface(source), scale);
        shapeMass.add(body.massData(new MassData()));
        if (simulated) {
            weigh(body, source, material, scale);
        } else {
            body.setType(BodyType.KINEMATIC);
            body.allowFastRotation(true); // as setSimulating says
        }
        return body;
    }

    /**
     * Body {@code index}'s mass, centre of mass (body space) and inertia — what it weighs simulating, which is what UE
     * says of a body that follows the animation too; a simulating one's as it runs (its inertia conditioned).
     */
    public MassData restMass(int index, MassData out) {
        // not a held one's: static, Box3D weighs it nothing and centres it on its origin
        if (simulating[index] && isLive(index) && !held[index]) {
            return bodies.get(index).massData(out);
        }
        MassData shapes = shapeMass.get(index);
        out.set(shapes.mass, shapes.centerX, shapes.centerY, shapes.centerZ);
        out.inertia.set(shapes.inertia);
        PhysicsBody instance = bodyInstances.get(index);
        weighed(out, instance, material(instance), scaleOf[index]);
        return out;
    }

    /**
     * What MineBox3D's level does around a body (it reads them in the level's own world; a private world's streamer and
     * proxies read them too, and the Rigid Body node sets its own over these): no blocks streamed in for a body that meets
     * none, no entity proxies made for one that meets none. Otherwise its type's default — a moving body's.
     */
    private void levelFlags(Body body, PhysicsBody source) {
        long mask = mask(source);
        LevelBodies.setNeedsTerrain(body, (mask & CollisionCategories.TERRAIN) != 0L ? null : Boolean.FALSE);
        boolean meets = (mask & CollisionCategories.ENTITY) != 0L;
        LevelBodies.setPushedByEntities(body, meets ? null : Boolean.FALSE);
        LevelBodies.setIgnoredEntity(body, meets ? settings.hostEntity : null);
    }

    private static float sleep(PhysicsBody source, PhysicalMaterial material) {
        return material.sleepLinearVelocity
                * switch (source.sleepFamily) {
                    case NORMAL -> 1;
                    case SENSITIVE -> SENSITIVE_SLEEP;
                    case CUSTOM -> source.sleepThresholdMultiplier;
                };
    }

    private void createShapes(Body body, PhysicsBody source, PhysicalMaterial material, float scale) {
        levelFlags(body, source);
        for (PhysicsShape shape : source.shapes) {
            ShapeDef shapeDef = new ShapeDef().density(shape.contributeToMass ? 1 : 0);
            shapeDef.baseMaterial.friction = material.friction;
            shapeDef.baseMaterial.restitution = material.restitution;
            shapeDef.baseMaterial.frictionCombine =
                    SurfaceMaterial.Combine.values()[material.frictionCombine.ordinal()];
            shapeDef.baseMaterial.restitutionCombine =
                    SurfaceMaterial.Combine.values()[material.restitutionCombine.ordinal()];
            boolean collides = source.collisionEnabled && shape.collisionEnabled;
            shapeDef.filter(settings.category, collides ? mask(source) : 0, collides ? ownGroup() : 0);
            shapeDef.enableCustomFiltering = true;
            EntityCollisions.setStepUpOn(body.createShape(shapeDef, geometry(shape, scale)), settings.stepUpOn);
        }
    }

    /** What a body's shapes touch with: the override when there is one (UE's {@code UpdatePhysicalMaterials}). */
    private PhysicalMaterial surface(PhysicsBody source) {
        return materialOverride != null ? materialOverride : material(source);
    }

    /** The body's own material — what it weighs and sleeps by, whatever touches with an override (UE's per-bone bodies). */
    private PhysicalMaterial material(PhysicsBody source) {
        PhysicalMaterial material =
                source.physicalMaterial == null ? null : settings.materials.apply(source.physicalMaterial);
        return material == null ? new PhysicalMaterial() : material;
    }

    /**
     * What of the world a body hits: what the pose source's profile blocks ({@link Settings#mask}), less what its asset
     * says it does not — blocks, MineBox3D's entity proxies, everything else ("rigid bodies": another ragdoll, a box,
     * whatever its category). Its own asset's bodies are met through {@link #ownGroup}, not the mask. A body made with
     * Box3D's default filter is in every category, so it meets these bodies whatever they say.
     */
    private long mask(PhysicsBody source) {
        long mask = settings.mask;
        if (!source.collideBlocks) {
            mask &= ~CollisionCategories.TERRAIN;
        }
        // entities' own moves meet a shape whose mask takes ENTITY in (MineBox3D EntityCollisions.FILTER), and so do
        // their proxies' contacts: out of the mask, an entity walks through and pushes nothing
        if (!source.collideEntities) {
            mask &= ~CollisionCategories.ENTITY;
        }
        if (!source.collideRigidBodies) {
            mask &= CollisionCategories.TERRAIN | CollisionCategories.ENTITY;
        }
        return mask;
    }

    /**
     * Box3D's group for the bodies of this instance that collide at all: one of their own, so two of them meet whatever
     * their masks say — a body that meets no rigid body still meets its siblings, by the asset's collision rules (the pair
     * table) — and none when the profile does not have its own kind meet, as before.
     */
    private int ownGroup() {
        return (settings.mask & settings.category) != 0 ? group : 0;
    }

    private static final AtomicInteger GROUPS = new AtomicInteger();
    /** Positive, and no other instance's in this process */
    private final int group = 1 + Math.floorMod(GROUPS.getAndIncrement(), Integer.MAX_VALUE);

    /**
     * UE 5.8's {@code BodyUtils::ApplyMassPropertiesModifiers}: the mass, the shapes' inertia at that mass, the inertia scale
     * as a stretch of the shapes ({@code Chaos::Utilities::ScaleInertia}, the mass left alone), the centre nudged and the
     * inertia grown for it as UE grows it.
     */
    private static void weigh(Body body, PhysicsBody source, PhysicalMaterial material, float scale) {
        body.setMassData(weighed(body.massData(new MassData()), source, material, scale));
    }

    /** {@link #weigh}'s sums on what a body's shapes weigh, {@code data}, which it changes. */
    private static MassData weighed(MassData data, PhysicsBody source, PhysicalMaterial material, float scale) {
        float mass = source.mass(material.density, material.raiseMassToPower, scale);
        if (data.mass > 0) {
            data.inertia.scale(mass / data.mass);
        } else {
            data.set(mass, 0, 0, 0).inertiaOf(0.4f * mass * 0.01f);
        }
        data.mass = mass;
        scaleInertia(data.inertia, source.inertiaScale);
        Vector3f nudge = new Vector3f(source.centerOfMassNudge).mul(scale);
        data.centerX += nudge.x;
        data.centerY += nudge.y;
        data.centerZ += nudge.z;
        // UE's p.ComNudgeAffectsInertia (on): each axis's inertia up by the mass at the nudge along it
        data.inertia.m00 += mass * nudge.x * nudge.x;
        data.inertia.m11 += mass * nudge.y * nudge.y;
        data.inertia.m22 += mass * nudge.z * nudge.z;
        return data;
    }

    /**
     * UE's inertia scale ({@code Chaos::Utilities::ScaleInertia}, the mass left alone): the inertia read as a box's, the box
     * stretched by the scale — a body scaled (1, 2, 1) along its length turns harder about the other two axes, not its own.
     */
    public static void scaleInertia(Matrix3f inertia, Vector3f scale) {
        if (Math.abs(scale.x - 1) <= 1e-3f && Math.abs(scale.y - 1) <= 1e-3f && Math.abs(scale.z - 1) <= 1e-3f) {
            return;
        }
        Matrix3f i = inertia;
        float ax = Math.abs(scale.x), ay = Math.abs(scale.y), az = Math.abs(scale.z);
        float half = 0.5f * (i.m00 + i.m11 + i.m22);
        // the box's half-widths' squares, each stretched
        float xx = (half - i.m00) * ax * ax, yy = (half - i.m11) * ay * ay, zz = (half - i.m22) * az * az;
        float xy = i.m01 * ax * ay, xz = i.m02 * ax * az, yz = i.m12 * ay * az;
        i.set(yy + zz, xy, xz, xy, xx + zz, yz, xz, yz, xx + yy);
    }

    /** A shape in its body's space: the bone's, scaled. Our capsule runs along its local Y. */
    static Geometry geometry(PhysicsShape shape, float scale) {
        Vector3f c = new Vector3f(shape.center).mul(scale);
        Quaternionf q = shape.rotation;
        return switch (shape.kind) {
            case SPHERE -> new Geometry.Sphere(c.x, c.y, c.z, shape.radius * scale);
            case BOX ->
                new Geometry.Box(
                        shape.halfExtents.x * scale,
                        shape.halfExtents.y * scale,
                        shape.halfExtents.z * scale,
                        c.x,
                        c.y,
                        c.z,
                        q.x,
                        q.y,
                        q.z,
                        q.w);
            case CAPSULE -> {
                Vector3f half = q.transform(new Vector3f(0, shape.halfHeight * scale, 0));
                yield new Geometry.Capsule(
                        c.x - half.x,
                        c.y - half.y,
                        c.z - half.z,
                        c.x + half.x,
                        c.y + half.y,
                        c.z + half.z,
                        shape.radius * scale);
            }
            case CONVEX -> {
                float[] local = shape.convexPoints;
                float[] points = new float[local.length];
                Vector3f p = new Vector3f();
                for (int i = 0; i + 2 < local.length; i += 3) {
                    q.transform(local[i] * scale, local[i + 1] * scale, local[i + 2] * scale, p)
                            .add(c);
                    points[i] = p.x;
                    points[i + 1] = p.y;
                    points[i + 2] = p.z;
                }
                yield Geometry.Hull.of(points);
            }
            case TAPERED_CAPSULE -> {
                // UE 5.8's rigid body: a straight capsule of the mean radius (ChaosInterfaceUtils.cpp:196-218)
                float radius = shape.rigidRadius() * scale;
                if (!(shape.rigidHalfHeight() > 0)) {
                    yield new Geometry.Sphere(c.x, c.y, c.z, radius);
                }
                Vector3f half = q.transform(new Vector3f(0, shape.rigidHalfHeight() * scale, 0));
                yield new Geometry.Capsule(
                        c.x - half.x, c.y - half.y, c.z - half.z, c.x + half.x, c.y + half.y, c.z + half.z, radius);
            }
        };
    }

    // ---- constraints ---------------------------------------------------------------------------------------------

    /** A profile as the joint takes it: degrees to radians, the author's springs to (k, c), parent dominates to a scale. */
    public static void toJoint(ConstraintProfile p, ConstraintJointSettings s) {
        toJoint(p, s, 1);
    }

    /** @param linearScale what the linear limit is scaled by: UE's {@code bScaleLinearLimits}, the scale it is placed at */
    public static void toJoint(ConstraintProfile p, ConstraintJointSettings s, float linearScale) {
        s.linearMotionX = motion(p.linearXMotion);
        s.linearMotionY = motion(p.linearYMotion);
        s.linearMotionZ = motion(p.linearZMotion);
        s.linearLimit = p.linearLimit * linearScale;
        response(p.linearLimitSettings, s.linearLimitResponse);
        s.twistMotion = motion(p.twistMotion);
        s.swing1Motion = motion(p.swing1Motion);
        s.swing2Motion = motion(p.swing2Motion);
        s.lowerTwistLimit = (float) Math.toRadians(Math.min(p.lowerTwistLimit, p.upperTwistLimit));
        s.upperTwistLimit = (float) Math.toRadians(Math.max(p.lowerTwistLimit, p.upperTwistLimit));
        s.swing1Limit = (float) Math.toRadians(Math.abs(p.swing1Limit));
        s.swing2Limit = (float) Math.toRadians(Math.abs(p.swing2Limit));
        s.swingLimitShape = p.swingShape == SwingShape.PYRAMID ? SwingLimitShape.PYRAMID : SwingLimitShape.ELLIPSE;
        response(p.twistLimitSettings, s.twistLimitResponse);
        response(p.swingLimitSettings, s.swingLimitResponse);
        drive(p.linearDriveX, s.linearDriveX);
        drive(p.linearDriveY, s.linearDriveY);
        drive(p.linearDriveZ, s.linearDriveZ);
        s.linearPositionTargetX = p.linearPositionTarget.x;
        s.linearPositionTargetY = p.linearPositionTarget.y;
        s.linearPositionTargetZ = p.linearPositionTarget.z;
        s.linearVelocityTargetX = p.linearVelocityTarget.x;
        s.linearVelocityTargetY = p.linearVelocityTarget.y;
        s.linearVelocityTargetZ = p.linearVelocityTarget.z;
        s.angularDriveMode = p.angularDriveMode == com.lowdragmc.entitystudio.core.physics.AngularDriveMode.SLERP
                ? AngularDriveMode.SLERP
                : AngularDriveMode.TWIST_SWING;
        drive(p.slerpDrive, s.slerpDrive);
        drive(p.twistDrive, s.twistDrive);
        drive(p.swingDrive, s.swingDrive);
        Quaternionf target = new Quaternionf(p.orientationTarget).normalize();
        s.angularOrientationTargetX = target.x;
        s.angularOrientationTargetY = target.y;
        s.angularOrientationTargetZ = target.z;
        s.angularOrientationTargetW = target.w;
        s.angularVelocityTargetX = (float) Math.toRadians(p.angularVelocityTarget.x);
        s.angularVelocityTargetY = (float) Math.toRadians(p.angularVelocityTarget.y);
        s.angularVelocityTargetZ = (float) Math.toRadians(p.angularVelocityTarget.z);
        s.parentInverseMassScale = p.parentDominates ? 0 : 1;
        s.massConditioning = p.massConditioning;
    }

    private static ConstraintMotion motion(JointMotion motion) {
        return switch (motion) {
            case FREE -> ConstraintMotion.FREE;
            case LIMITED -> ConstraintMotion.LIMITED;
            case LOCKED -> ConstraintMotion.LOCKED;
        };
    }

    private static void response(LimitSettings from, ConstraintLimitResponse to) {
        to.soft = from.soft;
        spring(from.spring, k -> to.stiffness = k, c -> to.damping = c, a -> to.accelerationMode = a);
        to.restitution = from.restitution;
    }

    private static void drive(DriveSettings from, ConstraintDrive to) {
        to.positionDrive = from.positionDrive;
        to.velocityDrive = from.velocityDrive;
        spring(from.spring, k -> to.stiffness = k, c -> to.damping = c, a -> to.accelerationMode = a);
        to.maxForce = from.maxForce;
    }

    private static void spring(SpringSetting spring, FloatSink stiffness, FloatSink damping, BoolSink acceleration) {
        stiffness.accept(Math.max(0, spring.springConstant()));
        damping.accept(Math.max(0, spring.damperConstant()));
        acceleration.accept(spring.perUnitMass());
    }

    @FunctionalInterface
    private interface FloatSink {
        void accept(float value);
    }

    @FunctionalInterface
    private interface BoolSink {
        void accept(boolean value);
    }

    /** UE's thresholds are a breaking force and torque; Box3D's report them, and {@link #afterStep} breaks the joint. */
    private static void breakThresholds(ConstraintProfile p, ConstraintJointDef def) {
        def.thresholds(
                p.linearBreakable ? p.linearBreakThreshold : Float.MAX_VALUE,
                p.angularBreakable ? p.angularBreakThreshold : Float.MAX_VALUE);
    }

    /** {@link #setProfile(String, boolean)} as gameplay calls it: a joint the profile does not have keeps what it runs on now. */
    public void setProfile(@Nullable String name) {
        setProfile(name, false);
    }

    /**
     * Swaps every joint to a named profile, or to its default for null — UE's {@code SetConstraintProfileForAll}. A joint
     * the profile does not have keeps what it runs on now, or with {@code defaultIfNotFound} goes back to its default (UE's
     * editor preview passes true).
     */
    public void setProfile(@Nullable String name, boolean defaultIfNotFound) {
        release();
        profile = name;
        ConstraintJointSettings settings = new ConstraintJointSettings();
        for (int i = 0; i < joints.size(); i++) {
            ConstraintJoint joint = joints.get(i);
            PhysicsConstraint source = jointSources.get(i);
            ConstraintProfile chosen = name == null ? source.profile : source.profiles.get(name);
            if (chosen == null && defaultIfNotFound) {
                chosen = source.profile;
            }
            if (joint == null || !joint.isValid() || chosen == null) {
                continue;
            }
            // a copy: what runs is changed by gameplay (motors, limits), and the asset is every body's
            applied.put(source, chosen.copy());
            toJoint(chosen, settings, linearScale(i));
            joint.setSettings(settings);
            joint.setCollideConnected(!chosen.disableCollision);
            joint.setForceThreshold(chosen.linearBreakable ? chosen.linearBreakThreshold : Float.MAX_VALUE);
            joint.setTorqueThreshold(chosen.angularBreakable ? chosen.angularBreakThreshold : Float.MAX_VALUE);
        }
        applyPairs();
    }

    /** What joint {@code index}'s linear limit is scaled by: its parent body's scale, as its frame on that body is (UE). */
    private float linearScale(int index) {
        return jointSources.get(index).scaleLinearLimits ? scaleOf[jointParent(index)] : 1;
    }

    // ---- the asset edited while it runs -----------------------------------------------------------------------------

    /**
     * The asset was edited while this runs (doc 56 §17.13, editing while simulating): what changed is changed where the
     * bodies and joints are — shapes, collision, material, mass, damping, gravity, joint frames and settings, which pairs
     * collide — so nothing jumps or stops. False, with nothing done, when a body or a joint came or went or now joins other
     * bones, or a body's scale rule changed: those are made again by whoever owns this, from the pose then.
     */
    public boolean refresh() {
        release();
        for (boolean gone : terminated) {
            if (gone) {
                return false;
            }
        }
        List<PhysicsBody> nowBodies = new ArrayList<>();
        for (PhysicsBody source : asset.bodies) {
            if (skeleton.indexOf(source.bone) >= 0 && !source.shapes.isEmpty()) {
                nowBodies.add(source);
            }
        }
        if (nowBodies.size() != bodies.size()) {
            return false;
        }
        for (int i = 0; i < nowBodies.size(); i++) {
            PhysicsBody now = nowBodies.get(i), was = builtBodies.get(i);
            if (!now.bone.equals(was.bone) || now.skipScaleFromAnimation != was.skipScaleFromAnimation) {
                return false;
            }
        }
        List<PhysicsConstraint> nowJoints = new ArrayList<>();
        for (PhysicsConstraint source : asset.constraints) {
            int child = indexOf(source.childBone), parent = indexOf(source.parentBone);
            if (child >= 0 && parent >= 0 && child != parent) {
                nowJoints.add(source);
            }
        }
        if (nowJoints.size() != joints.size()) {
            return false;
        }
        for (int i = 0; i < nowJoints.size(); i++) {
            PhysicsConstraint now = nowJoints.get(i), was = builtJoints.get(i);
            if (!now.childBone.equals(was.childBone) || !now.parentBone.equals(was.parentBone)) {
                return false;
            }
        }
        for (int i = 0; i < nowBodies.size(); i++) {
            refreshBody(i, nowBodies.get(i));
        }
        // refreshed every frame a drag lasts: the pair table is all pairs of bodies, filled again only when what
        // it says can have changed
        boolean pairsChanged = !pairsBuiltFrom.matches(asset);
        for (int i = 0; i < nowJoints.size(); i++) {
            pairsChanged |= refreshJoint(i, nowJoints.get(i));
        }
        if (pairsChanged) {
            applyPairs();
        }
        return true;
    }

    /**
     * How many bodies and joints {@link #refresh} has changed in all: what is worked out from them needs working out again
     * only when it moved, and a drag refreshes every frame.
     */
    public int edits() {
        return edits;
    }

    private int edits;

    private void refreshBody(int index, PhysicsBody now) {
        PhysicsBody was = builtBodies.get(index);
        bodySources.set(index, now);
        if (now.equals(was)) {
            return;
        }
        edits++;
        // what gameplay changed of it starts again from the asset's
        bodyInstances.set(index, now.copy());
        Body body = bodies.get(index);
        PhysicalMaterial material = material(now);
        if (!now.shapes.equals(was.shapes)
                || !Objects.equals(now.physicalMaterial, was.physicalMaterial)
                || now.collisionEnabled != was.collisionEnabled
                || now.collideBlocks != was.collideBlocks
                || now.collideEntities != was.collideEntities
                || now.collideRigidBodies != was.collideRigidBodies) {
            for (Shape shape : List.copyOf(body.shapes())) {
                shape.destroy(false);
            }
            createShapes(body, now, surface(now), scaleOf[index]);
            if (!now.shapes.equals(was.shapes)) {
                weighShapes(index);
            }
        }
        damp(body, now);
        body.setGravityScale(now.enableGravity ? now.gravityScale : 0);
        body.setBullet(now.useCcd && settings.allowCcd);
        body.setSleepThreshold(sleep(now, material));
        reweigh(index);
        body.setAwake(true);
        builtBodies.set(index, now.copy());
    }

    private void damp(Body body, PhysicsBody instance) {
        body.setLinearDamping(settings.solverDamping ? instance.linearDamping : 0);
        body.setAngularDamping(settings.solverDamping ? instance.angularDamping : 0);
    }

    /** What body {@code index}'s shapes weigh now, kept; a following body is made moving for a moment to be weighed. */
    private void weighShapes(int index) {
        Body body = bodies.get(index);
        BodyType was = body.type();
        if (was != BodyType.DYNAMIC) {
            body.setType(BodyType.DYNAMIC);
        }
        body.applyMassFromShapes();
        shapeMass.set(index, body.massData(new MassData()));
        if (was != BodyType.DYNAMIC) {
            body.setType(was);
        }
    }

    /** Whether which pairs it keeps apart changed. */
    private boolean refreshJoint(int index, PhysicsConstraint now) {
        PhysicsConstraint was = builtJoints.get(index);
        ConstraintProfile had = applied.remove(jointSources.get(index));
        jointSources.set(index, now);
        if (now.equals(was)) {
            applied.put(now, had != null ? had : now.profile(profile).copy());
            return false;
        }
        edits++;
        ConstraintProfile chosen = now.profile(profile);
        // what gameplay changed of it starts again from the asset's
        applied.put(now, chosen.copy());
        ConstraintProfile before = had != null ? had : was.profile(profile);
        ConstraintJoint joint = joints.get(index);
        if (joint != null && joint.isValid()) {
            int child = indexOf(now.childBone), parent = indexOf(now.parentBone);
            if (!now.parentPosition.equals(was.parentPosition) || !now.parentRotation.equals(was.parentRotation)) {
                joint.setLocalFrameA(
                        now.parentPosition.x * scaleOf[parent],
                        now.parentPosition.y * scaleOf[parent],
                        now.parentPosition.z * scaleOf[parent],
                        now.parentRotation);
            }
            if (!now.childPosition.equals(was.childPosition) || !now.childRotation.equals(was.childRotation)) {
                joint.setLocalFrameB(
                        now.childPosition.x * scaleOf[child],
                        now.childPosition.y * scaleOf[child],
                        now.childPosition.z * scaleOf[child],
                        now.childRotation);
            }
            if (!chosen.equals(before) || now.scaleLinearLimits != was.scaleLinearLimits) {
                ConstraintJointSettings settings = new ConstraintJointSettings();
                toJoint(chosen, settings, linearScale(index));
                joint.setSettings(settings);
                joint.setCollideConnected(!chosen.disableCollision);
                joint.setForceThreshold(chosen.linearBreakable ? chosen.linearBreakThreshold : Float.MAX_VALUE);
                joint.setTorqueThreshold(chosen.angularBreakable ? chosen.angularBreakThreshold : Float.MAX_VALUE);
            }
            // where it holds them, or whether it holds them in place at all, is part of how hard they turn
            if (!now.parentPosition.equals(was.parentPosition)
                    || !now.childPosition.equals(was.childPosition)
                    || linearlyFree(chosen) != linearlyFree(before)) {
                reweigh(parent);
                reweigh(child);
            }
        }
        builtJoints.set(index, now.copy());
        return chosen.disableCollision != before.disableCollision;
    }

    /** UE's {@code GetLinearIsFree}: its anchor held nowhere — a joint like that does not count toward inertia conditioning. */
    private static boolean linearlyFree(ConstraintProfile p) {
        return p.linearXMotion == JointMotion.FREE
                && p.linearYMotion == JointMotion.FREE
                && p.linearZMotion == JointMotion.FREE;
    }

    /** Body {@code index}'s mass worked out again from its shapes, if it simulates, and its inertia conditioned. */
    private void reweigh(int index) {
        // a held body is static and weighs nothing to Box3D: weighed when it is let go
        if (index < 0 || !simulating[index] || !isLive(index) || held[index]) {
            return;
        }
        Body body = bodies.get(index);
        PhysicsBody source = bodyInstances.get(index);
        // from the shapes again: weighing what was weighed adds the nudge and the inertia stretch a second time
        body.applyMassFromShapes();
        weigh(body, source, material(source), scaleOf[index]);
        condition(index);
    }

    /**
     * UE's inertia conditioning of a simulating body ({@link InertiaConditioning}), on what it was weighed to: its shapes'
     * bounds and the anchors of the joints that hold it in place.
     */
    private void condition(int index) {
        PhysicsBody source = bodyInstances.get(index);
        Body body = bodies.get(index);
        if (!simulating[index] || !source.inertiaConditioning) {
            return;
        }
        Vector3f min = new Vector3f(Float.MAX_VALUE), max = new Vector3f(-Float.MAX_VALUE);
        for (PhysicsShape shape : source.shapes) {
            bound(shape, scaleOf[index], min, max);
        }
        List<Vector3f> anchors = new ArrayList<>();
        for (int j = 0; j < joints.size(); j++) {
            ConstraintJoint joint = joints.get(j);
            if (joint == null || !joint.isValid() || linearlyFree(appliedTo(jointSources.get(j)))) {
                continue;
            }
            if (joint.bodyA() == body) {
                anchors.add(joint.localPositionA(new Vector3f()));
            } else if (joint.bodyB() == body) {
                anchors.add(joint.localPositionB(new Vector3f()));
            }
        }
        MassData data = body.massData(new MassData());
        InertiaConditioning.apply(data, min, max, anchors);
        body.setMassData(data);
    }

    /** {@code min} and {@code max} grown to take in {@code shape}, body space, as {@link #geometry} places it. */
    private static void bound(PhysicsShape shape, float scale, Vector3f min, Vector3f max) {
        Vector3f c = new Vector3f(shape.center).mul(scale);
        Quaternionf q = shape.rotation;
        Vector3f p = new Vector3f();
        switch (shape.kind) {
            case SPHERE -> grow(c, shape.radius * scale, min, max);
            case CAPSULE, TAPERED_CAPSULE -> {
                Vector3f half = q.transform(new Vector3f(0, shape.rigidHalfHeight() * scale, 0));
                grow(p.set(c).sub(half), shape.rigidRadius() * scale, min, max);
                grow(p.set(c).add(half), shape.rigidRadius() * scale, min, max);
            }
            case BOX -> {
                for (int corner = 0; corner < 8; corner++) {
                    p.set(
                            (corner & 1) == 0 ? -shape.halfExtents.x : shape.halfExtents.x,
                            (corner & 2) == 0 ? -shape.halfExtents.y : shape.halfExtents.y,
                            (corner & 4) == 0 ? -shape.halfExtents.z : shape.halfExtents.z);
                    grow(q.transform(p.mul(scale)).add(c), 0, min, max);
                }
            }
            case CONVEX -> {
                float[] points = shape.convexPoints;
                for (int i = 0; i + 2 < points.length; i += 3) {
                    grow(
                            q.transform(p.set(points[i], points[i + 1], points[i + 2])
                                            .mul(scale))
                                    .add(c),
                            0,
                            min,
                            max);
                }
            }
        }
    }

    private static void grow(Vector3f at, float radius, Vector3f min, Vector3f max) {
        min.min(new Vector3f(at).sub(radius, radius, radius));
        max.max(new Vector3f(at).add(radius, radius, radius));
    }

    /** Hands the asset's collision rules under the current profile to the pair table. */
    public void applyPairs() {
        pairsBuiltFrom = new PairState(
                List.copyOf(asset.pairRules),
                asset.collisionGroups.stream().map(CollisionGroup::copy).toList());
        if (pairs == null) {
            return;
        }
        BiPredicate<String, String> collide = asset.collisionsUnder(this::appliedTo);
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                pairs.setCollides(i, j, collide.test(bodySources.get(i).bone, bodySources.get(j).bone));
            }
        }
        if (settings.disableJoinedCollision) {
            for (PhysicsConstraint source : jointSources) {
                int child = indexOf(source.childBone), parent = indexOf(source.parentBone);
                if (child >= 0 && parent >= 0 && child != parent) {
                    pairs.setCollides(Math.min(child, parent), Math.max(child, parent), false);
                }
            }
        }
        pairs.apply();
    }

    /** The rules and groups the pair table was last filled from: an asset edited elsewhere leaves them be */
    private record PairState(List<BodyPairRule> rules, List<CollisionGroup> groups) {
        boolean matches(PhysicsAsset asset) {
            return rules.equals(asset.pairRules) && groups.equals(asset.collisionGroups);
        }
    }

    // ---- each frame ------------------------------------------------------------------------------------------------

    /** Whether body {@code index} simulates now, or follows its bone. */
    public boolean isSimulating(int index) {
        return simulating[index];
    }

    /**
     * Body {@code index} simulates, or follows its bone from now on — UE's {@code SetInstanceSimulatePhysics}. Box3D
     * works a body's mass out of its shapes again when its type changes, so one that starts simulating is weighed
     * again; one that stops is held still until its bone moves it.
     */
    public void setSimulating(int index, boolean simulate) {
        if (simulating[index] == simulate || !isLive(index)) {
            return;
        }
        // a change: the ragdoll moves again, the whole of it. Not on a call that changes nothing — a script that
        // says "simulate" every tick would keep a ragdoll the limit holds moving for ever
        release();
        simulating[index] = simulate;
        Body body = bodies.get(index);
        body.setType(simulate ? BodyType.DYNAMIC : BodyType.KINEMATIC);
        // Box3D caps every body's turn at 45° a step: a forearm swung faster at 30 fps fell behind its bone, and what
        // hangs off it was simulated against the lagging body
        body.allowFastRotation(!simulate);
        if (simulate) {
            reweigh(index);
        } else {
            body.setLinearVelocity(0, 0, 0);
            body.setAngularVelocity(0, 0, 0);
        }
        body.setAwake(true);
        kinematicChanged = true;
    }

    /** Where body {@code index} is drawn: {@code partial} of the way from the last tick's start to its end. */
    public void readBody(int index, float partial, Vector3d position, Quaternionf rotation) {
        Body body = bodies.get(index);
        body.renderPosition(partial, position);
        body.renderRotation(partial, rotation);
    }

    /** The kinematic bodies to where {@code pose} puts their bones this step, reached over {@code timeStep} by velocity. */
    public void setKinematicTargets(ModelPose pose, Matrix4dc modelToWorld, float timeStep) {
        terminateDestroyed();
        if (kinematicChanged) {
            kinematicChanged = false;
            List<Integer> following = new ArrayList<>();
            for (int i = 0; i < bodies.size(); i++) {
                if (!simulating[i] && !terminated[i] && !disabled[i]) {
                    following.add(i);
                }
            }
            kinematicBodies = following.stream().mapToInt(Integer::intValue).toArray();
            kinematicTargets = new double[BodyBatch.TRANSFORM * kinematicBodies.length];
            kinematic = kinematicBodies.length == 0
                    ? null
                    : new BodyBatch(following.stream().map(bodies::get).toArray(Body[]::new));
        }
        if (kinematic == null) {
            return;
        }
        Matrix4d bone = new Matrix4d();
        Quaternionf rotation = new Quaternionf();
        for (int k = 0; k < kinematicBodies.length; k++) {
            boneToWorld(pose, jointOf[kinematicBodies[k]], modelToWorld, bone);
            Rotations.of(bone, rotation);
            int o = k * BodyBatch.TRANSFORM;
            kinematicTargets[o] = bone.m30();
            kinematicTargets[o + 1] = bone.m31();
            kinematicTargets[o + 2] = bone.m32();
            kinematicTargets[o + 3] = rotation.x;
            kinematicTargets[o + 4] = rotation.y;
            kinematicTargets[o + 5] = rotation.z;
            kinematicTargets[o + 6] = rotation.w;
        }
        kinematic.setTargetTransforms(kinematicTargets, timeStep);
    }

    /** Whether some simulating body has a {@link PhysicsBody#gravityFalloff}, for {@link #fadeGravity}. */
    public boolean fadesGravity() {
        for (int i = 0; i < bodies.size(); i++) {
            if (fades(i)) {
                return true;
            }
        }
        return false;
    }

    private boolean fades(int index) {
        PhysicsBody instance = bodyInstances.get(index);
        return instance.gravityFalloff > 0
                && instance.enableGravity
                && instance.gravityScale != 0
                && simulating[index]
                && !terminated[index]
                && !disabled[index]
                && !held[index];
    }

    /**
     * Gravity Falloff (VRChat PhysBones'): a simulating body with one feels its gravity less the nearer it is to where
     * {@code pose} has its bone — times {@code 1 - falloff × closeness}, the closeness the cosine of the angle between
     * where the body points (its bone to its shapes' centre) and where the bone points, nothing past a right angle. Styled
     * hair holds its shape where the animation has it and still falls once swung away. Before the steps that follow
     * {@code pose}, as the kinematic targets are set.
     */
    public void fadeGravity(ModelPose pose, Matrix4dc modelToWorld) {
        Matrix4d bone = null;
        Quaternionf animated = null, now = null;
        Vector3f there = null, here = null;
        for (int i = 0; i < bodies.size(); i++) {
            if (!fades(i)) {
                continue;
            }
            if (bone == null) {
                bone = new Matrix4d();
                animated = new Quaternionf();
                now = new Quaternionf();
                there = new Vector3f();
                here = new Vector3f();
            }
            boneToWorld(pose, jointOf[i], modelToWorld, bone);
            Rotations.of(bone, animated);
            Body body = bodies.get(i);
            body.rotation(now);
            MassData shapes = shapeMass.get(i);
            here.set(shapes.centerX, shapes.centerY, shapes.centerZ);
            float closeness;
            if (here.lengthSquared() > 1e-8f) {
                here.normalize();
                closeness = animated.transform(here, there).dot(now.transform(here));
            } else {
                // its shapes centred on the bone point nowhere: the cosine of the whole turn between the two instead
                float dot = Math.abs(animated.dot(now));
                closeness = 2 * dot * dot - 1;
            }
            PhysicsBody instance = bodyInstances.get(i);
            float kept = 1 - instance.gravityFalloff * Math.max(0, Math.min(1, closeness));
            body.setGravityScale(instance.gravityScale * kept);
        }
    }

    /**
     * After the world stepped: joints whose constraint is breakable and that passed their threshold break (UE); on the
     * rest, plasticity moves the drive targets ({@link JointPlasticity}) and the child is put back on its joint as the
     * profile's projection says ({@link JointProjection}). Returns how many joints broke.
     */
    public int afterStep() {
        return afterStep(null);
    }

    /** {@link #afterStep()}, each joint that broke handed to {@code onBroken} by its index. */
    public int afterStep(@Nullable IntConsumer onBroken) {
        return afterStep(onBroken, null);
    }

    /**
     * {@link #afterStep(IntConsumer)}, and each joint whose drive target its plasticity moved handed to {@code onDeformed}
     * by its index (UE's {@code OnPlasticDeformation}).
     */
    public int afterStep(@Nullable IntConsumer onBroken, @Nullable IntConsumer onDeformed) {
        return afterStep(JointProjection.LEVEL_STEP, onBroken, onDeformed);
    }

    /** {@link #afterStep()} after one step of {@code stepSeconds} — a Rigid Body node's, which steps at the frame rate. */
    public int afterStep(float stepSeconds) {
        return afterStep(stepSeconds, null, null);
    }

    private int afterStep(float stepSeconds, @Nullable IntConsumer onBroken, @Nullable IntConsumer onDeformed) {
        terminateDestroyed();
        int broken = 0;
        for (WorldEvents.JointEvent event : world.events().jointEvents()) {
            int i = joints.indexOf(event.joint());
            if (i >= 0) {
                // the two keep the inertia conditioning it gave them: UE works it out again only when joints are made
                joints.get(i).destroy(true);
                joints.set(i, null);
                broken++;
                if (onBroken != null) {
                    onBroken.accept(i);
                }
            }
        }
        int[] above = bodiesAbove();
        for (int i = 0; i < joints.size(); i++) {
            ConstraintJoint joint = joints.get(i);
            if (joint == null) {
                continue;
            }
            ConstraintProfile chosen = appliedTo(jointSources.get(i));
            // the running copy, only once there is plasticity to move it: the profile chosen may be the asset's own
            if (JointPlasticity.applies(joint, chosen)) {
                float arm = arms.computeIfAbsent(joint, JointPlasticity::arm);
                if (JointPlasticity.apply(joint, runningProfile(i), arm) && onDeformed != null) {
                    onDeformed.accept(i);
                }
            }
            JointProjection.project(
                    joint, appliedTo(jointSources.get(i)), stepSeconds, hangsOffAnimation(jointParent(i), above));
        }
        if (arms.size() > joints.size()) {
            arms.keySet().removeIf(joint -> !joint.isValid());
        }
        return broken;
    }

    /** By body, the body its joint hangs it from, -1 for none or a broken joint. */
    private int[] bodiesAbove() {
        if (above.length != bodies.size()) {
            above = new int[bodies.size()];
        }
        Arrays.fill(above, -1);
        for (int j = 0; j < joints.size(); j++) {
            if (joints.get(j) != null) {
                above[jointChild(j)] = jointParent(j);
            }
        }
        return above;
    }

    private int[] above = new int[0];

    /**
     * Whether body {@code body}, or one it hangs from, follows the animation — moved by it, as a body that does not
     * simulate is ({@link #setKinematicTargets}).
     */
    private boolean hangsOffAnimation(int body, int[] above) {
        // at most a walk through every body: joints made by hand can close a loop
        for (int b = body, steps = 0; b >= 0 && steps < above.length; b = above[b], steps++) {
            if (!simulating[b] && !terminated[b] && !disabled[b]) {
                return true;
            }
        }
        return false;
    }

    /** By joint, what its linear plasticity's threshold is a share of — measured once, as Chaos does */
    private final Map<ConstraintJoint, Float> arms = new IdentityHashMap<>();

    /** UE's projection: the child (the joint's body B) put back on its joint — {@link JointProjection}. */
    static void project(ConstraintJoint joint, ConstraintProfile chosen) {
        JointProjection.project(joint, chosen, JointProjection.LEVEL_STEP, true);
    }

    // ---- what gameplay changes as it runs (UE's body and constraint instances) --------------------------------------

    /**
     * Bodies destroyed by other code ({@link #body} hands them out) terminated as {@link #terminateBody} would: Box3D
     * took their joints with them, and touching one throws, which takes the whole ragdoll out of its scene. Whether any
     * was.
     */
    public boolean terminateDestroyed() {
        boolean any = false;
        for (int i = 0; world.isOpen() && i < bodies.size(); i++) {
            if (!terminated[i] && !bodies.get(i).isValid()) {
                terminateBody(i);
                any = true;
            }
        }
        return any;
    }

    /** Whether body {@code index} is still there: not gone by {@link #terminateBody}, nor destroyed by other code. */
    public boolean isLive(int index) {
        return !terminated[index] && bodies.get(index).isValid();
    }

    /**
     * Body {@code index} gone, with every joint that holds it — UE's {@code TermBody} as {@code TermBodiesBelow} does it:
     * its bone is the animation's from then on, until the bodies are made again.
     */
    public void terminateBody(int index) {
        if (terminated[index]) {
            return;
        }
        Body body = bodies.get(index);
        for (int j = 0; j < joints.size(); j++) {
            ConstraintJoint joint = joints.get(j);
            if (joint != null && (!joint.isValid() || joint.bodyA() == body || joint.bodyB() == body)) {
                if (joint.isValid()) {
                    joint.destroy(true);
                }
                joints.set(j, null);
            }
        }
        if (body.isValid()) {
            body.destroy();
        }
        terminated[index] = true;
        simulating[index] = false;
        held[index] = false;
        kinematicChanged = true;
    }

    /** Whether body {@code index} is out of the simulation (UE's {@code IsPhysicsDisabled}). */
    public boolean isDisabled(int index) {
        return disabled[index];
    }

    /**
     * Body {@code index} out of the simulation where it is — no moving, no touching, not followed to the animation — or
     * back in: UE's {@code SetPhysicsDisabled}. Whoever owns the bodies puts one let back where its bone is.
     */
    public void setDisabled(int index, boolean off) {
        if (disabled[index] == off || terminated[index]) {
            return;
        }
        release();
        disabled[index] = off;
        bodies.get(index).setEnabled(!off);
        kinematicChanged = true;
    }

    // ---- held by a level's limit on moving ragdolls (doc 56 §20.13) -------------------------------------------------

    /**
     * Every simulating body held where it lies, until {@link #release}: static — nothing moves it, a step pays nothing for
     * it, and what falls on it still lands on it. Simulating still, as the pose and the API see it ({@link #isSimulating}),
     * so the pose stays where the bodies lie. Ours: UE has no such limit, a game makes its own.
     */
    public void hold() {
        for (int i = 0; i < bodies.size(); i++) {
            if (simulating[i] && isLive(i) && !held[i]) {
                held[i] = true;
                anyHeld = true;
                bodies.get(i).setType(BodyType.STATIC);
            }
        }
    }

    /**
     * The held bodies simulating again, from rest. Anything that changes the ragdoll does this first — which bodies
     * simulate, a push, a speed, a wake, a pull — so a script never finds one that does not answer.
     */
    public void release() {
        if (!anyHeld) {
            return;
        }
        anyHeld = false;
        for (int i = 0; i < bodies.size(); i++) {
            if (held[i]) {
                held[i] = false;
                if (!isLive(i)) {
                    continue;
                }
                Body body = bodies.get(i);
                body.setType(BodyType.DYNAMIC);
                reweigh(i);
                body.setLinearVelocity(0, 0, 0);
                body.setAngularVelocity(0, 0, 0);
                body.setAwake(true);
            }
        }
    }

    /** Whether its bodies are held by a level's limit ({@link #hold}). */
    public boolean isHeld() {
        return anyHeld;
    }

    /** What body {@code index} runs on — UE's {@code FBodyInstance}; {@link #applyBody} hands a change of it over. */
    public PhysicsBody bodyInstance(int index) {
        return bodyInstances.get(index);
    }

    /**
     * Body {@code index} takes its {@link #bodyInstance} now: damping, gravity, continuous collision, and its mass weighed
     * again if it simulates. Woken when it falls now (UE wakes a body whose gravity is switched on).
     */
    public void applyBody(int index) {
        if (terminated[index]) {
            return;
        }
        // a held body takes none of it — static, nothing it would do with it shows — so the ragdoll moves again
        release();
        PhysicsBody instance = bodyInstances.get(index);
        Body body = bodies.get(index);
        float gravity = instance.enableGravity ? instance.gravityScale : 0;
        boolean falls = gravity != 0 && body.gravityScale() == 0;
        damp(body, instance);
        body.setGravityScale(gravity);
        body.setBullet(instance.useCcd && settings.allowCcd);
        reweigh(index);
        if (falls) {
            body.setAwake(true);
        }
    }

    /**
     * UE's {@code SetPhysMaterialOverride} on a skeletal mesh: what every body touches with — friction and bounce — is
     * {@code material}, or each one's own again for null; what they weigh is their own material's still, as UE leaves the
     * bones' bodies' mass.
     */
    public void setMaterialOverride(@Nullable PhysicalMaterial material) {
        if (material == materialOverride) {
            return;
        }
        materialOverride = material;
        remakeShapes();
    }

    @Nullable
    public PhysicalMaterial materialOverride() {
        return materialOverride;
    }

    /** {@link Settings#category} and {@link Settings#mask} from now on, each body's shapes made again where it is. */
    public void setCollision(long category, long mask) {
        if (settings.category == category && settings.mask == mask) {
            return;
        }
        settings.category = category;
        settings.mask = mask;
        remakeShapes();
    }

    /** Whether an entity walking into a body may step up onto it, on every body's shapes. */
    public void setStepUpOn(StepUpOn stepUpOn) {
        settings.stepUpOn = stepUpOn;
        for (int i = 0; i < bodies.size(); i++) {
            if (isLive(i)) {
                for (Shape shape : bodies.get(i).shapes()) {
                    EntityCollisions.setStepUpOn(shape, stepUpOn);
                }
            }
        }
    }

    private void remakeShapes() {
        for (int i = 0; i < bodies.size(); i++) {
            if (!isLive(i)) {
                continue;
            }
            Body body = bodies.get(i);
            PhysicsBody instance = bodyInstances.get(i);
            for (Shape shape : List.copyOf(body.shapes())) {
                shape.destroy(false);
            }
            createShapes(body, instance, surface(instance), scaleOf[i]);
            reweigh(i);
        }
    }

    /**
     * The joint UE knows as {@code name} — its {@code JointName}, the child bone's unless renamed — or -1 for none
     * (UE's {@code FindConstraintIndex}).
     */
    public int jointIndexOf(String name) {
        for (int i = 0; i < jointSources.size(); i++) {
            PhysicsConstraint source = jointSources.get(i);
            if (name.equals(source.name.isEmpty() ? source.childBone : source.name)) {
                return i;
            }
        }
        return -1;
    }

    /** Joint {@code index} broken now — UE's {@code TermConstraint}; false when it already was. Its bodies are woken. */
    public boolean breakJoint(int index) {
        ConstraintJoint joint = joints.get(index);
        if (joint == null) {
            return false;
        }
        if (joint.isValid()) {
            joint.destroy(true);
        }
        joints.set(index, null);
        return true;
    }

    /**
     * The settings joint {@code index} runs on, to change as gameplay does — UE's {@code ProfileInstance}, which its motor
     * and limit functions change; {@link #applyJoint} hands a change over. Another profile applied replaces it.
     */
    public ConstraintProfile runningProfile(int index) {
        return applied.computeIfAbsent(
                jointSources.get(index), source -> source.profile(profile).copy());
    }

    /** Joint {@code index} runs on its {@link #runningProfile} now, its bodies woken; nothing for a broken one. */
    public void applyJoint(int index) {
        ConstraintJoint joint = joints.get(index);
        if (joint == null || !joint.isValid()) {
            return;
        }
        release();
        ConstraintProfile p = runningProfile(index);
        ConstraintJointSettings s = new ConstraintJointSettings();
        toJoint(p, s, linearScale(index));
        joint.setSettings(s);
        joint.setCollideConnected(!p.disableCollision);
        joint.setForceThreshold(p.linearBreakable ? p.linearBreakThreshold : Float.MAX_VALUE);
        joint.setTorqueThreshold(p.angularBreakable ? p.angularBreakThreshold : Float.MAX_VALUE);
        joint.wakeBodies();
    }

    /**
     * UE's {@code SetConstraintProfile} for one joint: the named profile, or its default for null; a profile the joint
     * does not have leaves it as it runs, or with {@code defaultIfNotFound} puts it back to its default.
     */
    public void setJointProfile(int index, @Nullable String name, boolean defaultIfNotFound) {
        release();
        PhysicsConstraint source = jointSources.get(index);
        ConstraintProfile chosen = name == null ? source.profile : source.profiles.get(name);
        if (chosen == null && defaultIfNotFound) {
            chosen = source.profile;
        }
        if (chosen == null) {
            return;
        }
        boolean pairsChange = chosen.disableCollision != runningProfile(index).disableCollision;
        applied.put(source, chosen.copy());
        applyJoint(index);
        if (pairsChange) {
            applyPairs();
        }
    }

    /**
     * Joint {@code index}'s angles now, as its limits measure them — UE's {@code GetCurrentTwist} / {@code Swing1} /
     * {@code Swing2}, radians; false, and {@code out} as it was, for a broken joint.
     */
    public boolean jointAngles(int index, JointAngles out) {
        ConstraintJoint joint = joints.get(index);
        if (joint == null || !joint.isValid()) {
            return false;
        }
        PhysicsConstraint source = jointSources.get(index);
        Quaternionf parent = joint.bodyA().rotation(new Quaternionf()).mul(source.parentRotation);
        Quaternionf child = joint.bodyB().rotation(new Quaternionf()).mul(source.childRotation);
        out.set(parent, child);
        return true;
    }

    // ---- reading ---------------------------------------------------------------------------------------------------

    public int bodyCount() {
        return bodies.size();
    }

    public Body body(int index) {
        return bodies.get(index);
    }

    public PhysicsBody bodySource(int index) {
        return bodySources.get(index);
    }

    /** The skeleton joint body {@code index} is on. */
    public int boneOf(int index) {
        return jointOf[index];
    }

    /** The scale body {@code index}'s shapes and joint frames were made at. */
    public float bodyScale(int index) {
        return scaleOf[index];
    }

    public int jointParent(int index) {
        return jointBodies.getInt(index * 2);
    }

    public int jointChild(int index) {
        return jointBodies.getInt(index * 2 + 1);
    }

    /** The body on a bone, -1 for none. */
    public int indexOf(String bone) {
        for (int i = 0; i < bodySources.size(); i++) {
            if (bodySources.get(i).bone.equals(bone)) {
                return i;
            }
        }
        return -1;
    }

    public int jointCount() {
        return joints.size();
    }

    /** Null once broken. */
    @Nullable
    public ConstraintJoint joint(int index) {
        return joints.get(index);
    }

    public PhysicsConstraint jointSource(int index) {
        return jointSources.get(index);
    }

    /** The settings a joint runs on now — its default, or the profile last applied that it has. */
    public ConstraintProfile appliedProfile(int index) {
        return appliedTo(jointSources.get(index));
    }

    /** A joint's settings as they run, for any constraint of the asset; one not built (a bone off the rig) as named. */
    private ConstraintProfile appliedTo(PhysicsConstraint source) {
        ConstraintProfile running = applied.get(source);
        return running != null ? running : source.profile(profile);
    }

    /** The joints still whole, for reading them all at once (their angles, how far off). */
    public ConstraintJointBatch jointBatch() {
        return new ConstraintJointBatch(
                joints.stream().filter(j -> j != null && j.isValid()).toArray(ConstraintJoint[]::new));
    }

    public PhysicsWorld world() {
        return world;
    }

    public Skeleton skeleton() {
        return skeleton;
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------

    private static void boneToWorld(ModelPose pose, int joint, Matrix4dc modelToWorld, Matrix4d dest) {
        modelToWorld.mul(new Matrix4d(pose.matrix(joint)), dest);
    }

    /** Box3D has no scaled shapes: a scale is its largest axis (as ES colliders take one). */
    private static float scaleOf(Matrix4f matrix) {
        Vector3f s = matrix.getScale(new Vector3f());
        float scale = Math.max(Math.abs(s.x), Math.max(Math.abs(s.y), Math.abs(s.z)));
        return scale > 0 ? scale : 1;
    }

    private static float scaleOf(Matrix4dc matrix) {
        Vector3d s = matrix.getScale(new Vector3d());
        double scale = Math.max(Math.abs(s.x), Math.max(Math.abs(s.y), Math.abs(s.z)));
        return scale > 0 ? (float) scale : 1;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (pairs != null && pairs.isValid()) {
            pairs.destroy();
        }
        for (ConstraintJoint joint : joints) {
            if (joint != null && joint.isValid()) {
                joint.destroy(false);
            }
        }
        for (Body body : bodies) {
            if (body.isValid()) {
                body.destroy();
            }
        }
    }
}
