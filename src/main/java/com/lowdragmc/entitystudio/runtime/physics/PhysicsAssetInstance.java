package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.BodyPairRule;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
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
import com.lowdragmc.minebox3d.mc.CollisionCategories;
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
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * <b>A physics asset made real in a MineBox3D world</b> (doc 56 §17.4): a rigid body per asset body at its bone, a
 * constraint joint per constraint, the asset's collision rules in a body pair table. The editor's simulation, the Rigid
 * Body node and world ragdolls all build one; whoever owns the world steps it, on the world's thread.
 *
 * <p>Model space is the skeleton's, the bind pose's units (blocks); {@code modelToWorld} places it. A bone's scale (uniform,
 * its largest axis — Box3D has no scaled shapes) scales its shapes and joint frames when made, as UE scales by the
 * component's.
 */
public final class PhysicsAssetInstance implements AutoCloseable {

    /** The asset bodies' collision category (MineBox3D's registry); every instance's, so two ragdolls meet */
    public static final long BODY_CATEGORY =
            CollisionCategories.register(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "physics_body"));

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
    }

    private final PhysicsWorld world;
    private final PhysicsAsset asset;
    private final Skeleton skeleton;
    private final Settings settings;
    private final List<Body> bodies = new ArrayList<>();
    /** By body: the asset's body, its skeleton joint, the bone's scale */
    private final List<PhysicsBody> bodySources = new ArrayList<>();
    private final int[] jointOf;
    private final float[] scaleOf;
    private final List<ConstraintJoint> joints = new ArrayList<>();
    private final List<PhysicsConstraint> jointSources = new ArrayList<>();
    /** What each body and joint was made or last brought up to date from — what {@link #refresh} tells an edit by */
    private final List<PhysicsBody> builtBodies = new ArrayList<>();
    private final List<PhysicsConstraint> builtJoints = new ArrayList<>();
    /**
     * By joint, the settings it runs on now. ⚠️ Not {@code source.profile(profile)}: a joint the named profile does not have
     * keeps what it had (UE's {@code SetConstraintProfileForAll(…, bDefaultIfNotFound = false)}), which may be another
     * profile's, and a joint is looked up by its source here, not asked of the asset again.
     */
    private final Map<PhysicsConstraint, ConstraintProfile> applied = new IdentityHashMap<>();
    @Nullable
    private final BodyPairTable pairs;
    private PairState pairsBuiltFrom;
    /** By body: whether it simulates now, or follows its bone (UE's per-body {@code bSimulatePhysics}) */
    private final boolean[] simulating;
    /** The bodies that follow their bones and where to, made again when one changes over */
    @Nullable
    private BodyBatch kinematic;
    private int[] kinematicBodies = new int[0];
    private double[] kinematicTargets = new double[0];
    private boolean kinematicChanged = true;
    @Nullable
    private String profile;
    private boolean closed;

    private PhysicsAssetInstance(PhysicsWorld world, PhysicsAsset asset, Skeleton skeleton, ModelPose pose, Matrix4dc modelToWorld,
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
            bodies.add(createBody(source, bone, scale, joint));
            bodySources.add(source);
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
            ConstraintJointDef def = new ConstraintJointDef().bodies(bodies.get(parent), bodies.get(child))
                    .localFrameA(source.parentPosition.x * scaleOf[parent], source.parentPosition.y * scaleOf[parent],
                            source.parentPosition.z * scaleOf[parent], source.parentRotation)
                    .localFrameB(source.childPosition.x * scaleOf[child], source.childPosition.y * scaleOf[child],
                            source.childPosition.z * scaleOf[child], source.childRotation)
                    .collideConnected(!chosen.disableCollision);
            breakThresholds(chosen, def);
            toJoint(chosen, def.settings);
            this.joints.add(world.createJoint(def));
            jointSources.add(source);
            builtJoints.add(source.copy());
            applied.put(source, chosen);
        }

        pairs = bodies.isEmpty() ? null : new BodyPairTable(bodies.toArray(Body[]::new));
        applyPairs();

        simulating = new boolean[bodies.size()];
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
    public static PhysicsAssetInstance create(PhysicsWorld world, PhysicsAsset asset, Skeleton skeleton, ModelPose pose,
                                              Matrix4dc modelToWorld, Settings settings) {
        return new PhysicsAssetInstance(world, asset, skeleton, pose, modelToWorld, settings);
    }

    // ---- bodies --------------------------------------------------------------------------------------------------

    private Body createBody(PhysicsBody source, Matrix4dc boneToWorld, float scale, int joint) {
        PhysicalMaterial material = material(source);
        boolean simulated = source.physicsType == PhysicsType.SIMULATED
                || source.physicsType == PhysicsType.DEFAULT && settings.simulate;
        Vector3d position = boneToWorld.getTranslation(new Vector3d());
        Quaternionf rotation = new Quaternionf();
        new Matrix4f(boneToWorld).getNormalizedRotation(rotation);
        BodyDef def = new BodyDef().type(simulated ? BodyType.DYNAMIC : BodyType.KINEMATIC)
                .position(position.x, position.y, position.z).rotation(rotation)
                .damping(source.linearDamping, source.angularDamping)
                .gravityScale(source.enableGravity ? source.gravityScale : 0)
                .bullet(source.useCcd).name(source.bone).userData(bodies.size());
        def.sleepThreshold = sleep(source, material);
        Body body = world.createBody(def);
        createShapes(body, source, material, scale);
        if (simulated) {
            weigh(body, source, material, scale);
        }
        return body;
    }

    private static float sleep(PhysicsBody source, PhysicalMaterial material) {
        return material.sleepLinearVelocity * switch (source.sleepFamily) {
            case NORMAL -> 1;
            case SENSITIVE -> SENSITIVE_SLEEP;
            case CUSTOM -> source.sleepThresholdMultiplier;
        };
    }

    private static void createShapes(Body body, PhysicsBody source, PhysicalMaterial material, float scale) {
        for (PhysicsShape shape : source.shapes) {
            ShapeDef shapeDef = new ShapeDef().density(shape.contributeToMass ? 1 : 0);
            shapeDef.baseMaterial.friction = material.friction;
            shapeDef.baseMaterial.restitution = material.restitution;
            shapeDef.baseMaterial.frictionCombine = SurfaceMaterial.Combine.values()[material.frictionCombine.ordinal()];
            shapeDef.baseMaterial.restitutionCombine = SurfaceMaterial.Combine.values()[material.restitutionCombine.ordinal()];
            boolean collides = source.collisionEnabled && shape.collisionEnabled;
            shapeDef.filter(BODY_CATEGORY, collides ? mask(source) : 0, 0);
            shapeDef.enableCustomFiltering = true;
            body.createShape(shapeDef, geometry(shape, scale));
        }
    }

    private PhysicalMaterial material(PhysicsBody source) {
        PhysicalMaterial material = source.physicalMaterial == null ? null : settings.materials.apply(source.physicalMaterial);
        return material == null ? new PhysicalMaterial() : material;
    }

    /**
     * What of the world a body hits: blocks, MineBox3D's entity proxies, and everything else ("rigid bodies"). ⚠️ A body
     * made with Box3D's default filter is in every category, so it meets these bodies whatever they say; the level's rigid
     * bodies are told apart only once they have a category of their own.
     */
    private static long mask(PhysicsBody source) {
        long mask = BODY_CATEGORY;
        if (source.collideBlocks) {
            mask |= CollisionCategories.TERRAIN;
        }
        if (source.collideEntities) {
            mask |= CollisionCategories.ENTITY;
        }
        if (source.collideRigidBodies) {
            mask |= ~(CollisionCategories.TERRAIN | CollisionCategories.ENTITY | BODY_CATEGORY);
        }
        return mask;
    }

    /**
     * UE 5.8's {@code BodyUtils::ApplyMassPropertiesModifiers}: the mass, the shapes' inertia at that mass, the inertia scale
     * as a stretch of the shapes ({@code Chaos::Utilities::ScaleInertia}, the mass left alone), the centre nudged and the
     * inertia grown for it as UE grows it.
     */
    private static void weigh(Body body, PhysicsBody source, PhysicalMaterial material, float scale) {
        float mass = source.mass(material.density, material.raiseMassToPower, scale);
        MassData data = body.massData(new MassData());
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
        body.setMassData(data);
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
            case BOX -> new Geometry.Box(shape.halfExtents.x * scale, shape.halfExtents.y * scale, shape.halfExtents.z * scale,
                    c.x, c.y, c.z, q.x, q.y, q.z, q.w);
            case CAPSULE -> {
                Vector3f half = q.transform(new Vector3f(0, shape.halfHeight * scale, 0));
                yield new Geometry.Capsule(c.x - half.x, c.y - half.y, c.z - half.z, c.x + half.x, c.y + half.y, c.z + half.z,
                        shape.radius * scale);
            }
            case CONVEX -> {
                float[] local = shape.convexPoints;
                float[] points = new float[local.length];
                Vector3f p = new Vector3f();
                for (int i = 0; i + 2 < local.length; i += 3) {
                    q.transform(local[i] * scale, local[i + 1] * scale, local[i + 2] * scale, p).add(c);
                    points[i] = p.x;
                    points[i + 1] = p.y;
                    points[i + 2] = p.z;
                }
                yield Geometry.Hull.of(points);
            }
        };
    }

    // ---- constraints ---------------------------------------------------------------------------------------------

    /** A profile as the joint takes it: degrees to radians, the author's springs to (k, c), parent dominates to a scale. */
    public static void toJoint(ConstraintProfile p, ConstraintJointSettings s) {
        s.linearMotionX = motion(p.linearXMotion);
        s.linearMotionY = motion(p.linearYMotion);
        s.linearMotionZ = motion(p.linearZMotion);
        s.linearLimit = p.linearLimit;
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
                ? AngularDriveMode.SLERP : AngularDriveMode.TWIST_SWING;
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
        def.thresholds(p.linearBreakable ? p.linearBreakThreshold : Float.MAX_VALUE,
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
            applied.put(source, chosen);
            toJoint(chosen, settings);
            joint.setSettings(settings);
            joint.setCollideConnected(!chosen.disableCollision);
            joint.setForceThreshold(chosen.linearBreakable ? chosen.linearBreakThreshold : Float.MAX_VALUE);
            joint.setTorqueThreshold(chosen.angularBreakable ? chosen.angularBreakThreshold : Float.MAX_VALUE);
        }
        applyPairs();
    }

    // ---- the asset edited while it runs --------------------------------------------------------------------------------

    /**
     * The asset was edited while this runs (doc 56 §17.13, editing while simulating): what changed is changed where the
     * bodies and joints are — shapes, collision, material, mass, damping, gravity, joint frames and settings, which pairs
     * collide — so nothing jumps or stops. False, with nothing done, when a body or a joint came or went or now joins other
     * bones, or a body's scale rule changed: those are made again by whoever owns this, from the pose then.
     */
    public boolean refresh() {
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
        // ⚠️ refreshed every frame a drag lasts: the pair table is all pairs of bodies, filled again only when what it says
        // can have changed
        boolean pairsChanged = !pairsBuiltFrom.matches(asset);
        for (int i = 0; i < nowJoints.size(); i++) {
            pairsChanged |= refreshJoint(i, nowJoints.get(i));
        }
        if (pairsChanged) {
            applyPairs();
        }
        return true;
    }

    private void refreshBody(int index, PhysicsBody now) {
        PhysicsBody was = builtBodies.get(index);
        bodySources.set(index, now);
        if (now.equals(was)) {
            return;
        }
        Body body = bodies.get(index);
        PhysicalMaterial material = material(now);
        if (!now.shapes.equals(was.shapes) || !Objects.equals(now.physicalMaterial, was.physicalMaterial)
                || now.collisionEnabled != was.collisionEnabled || now.collideBlocks != was.collideBlocks
                || now.collideEntities != was.collideEntities || now.collideRigidBodies != was.collideRigidBodies) {
            for (Shape shape : List.copyOf(body.shapes())) {
                shape.destroy(false);
            }
            createShapes(body, now, material, scaleOf[index]);
        }
        body.setLinearDamping(now.linearDamping);
        body.setAngularDamping(now.angularDamping);
        body.setGravityScale(now.enableGravity ? now.gravityScale : 0);
        body.setBullet(now.useCcd);
        body.setSleepThreshold(sleep(now, material));
        reweigh(index);
        body.setAwake(true);
        builtBodies.set(index, now.copy());
    }

    /** Whether which pairs it keeps apart changed. */
    private boolean refreshJoint(int index, PhysicsConstraint now) {
        PhysicsConstraint was = builtJoints.get(index);
        applied.remove(jointSources.get(index));
        jointSources.set(index, now);
        ConstraintProfile chosen = now.profile(profile);
        applied.put(now, chosen);
        if (now.equals(was)) {
            return false;
        }
        ConstraintProfile before = was.profile(profile);
        ConstraintJoint joint = joints.get(index);
        if (joint != null && joint.isValid()) {
            int child = indexOf(now.childBone), parent = indexOf(now.parentBone);
            if (!now.parentPosition.equals(was.parentPosition) || !now.parentRotation.equals(was.parentRotation)) {
                joint.setLocalFrameA(now.parentPosition.x * scaleOf[parent], now.parentPosition.y * scaleOf[parent],
                        now.parentPosition.z * scaleOf[parent], now.parentRotation);
            }
            if (!now.childPosition.equals(was.childPosition) || !now.childRotation.equals(was.childRotation)) {
                joint.setLocalFrameB(now.childPosition.x * scaleOf[child], now.childPosition.y * scaleOf[child],
                        now.childPosition.z * scaleOf[child], now.childRotation);
            }
            if (!chosen.equals(before)) {
                ConstraintJointSettings settings = new ConstraintJointSettings();
                toJoint(chosen, settings);
                joint.setSettings(settings);
                joint.setCollideConnected(!chosen.disableCollision);
                joint.setForceThreshold(chosen.linearBreakable ? chosen.linearBreakThreshold : Float.MAX_VALUE);
                joint.setTorqueThreshold(chosen.angularBreakable ? chosen.angularBreakThreshold : Float.MAX_VALUE);
            }
            // where it holds them, or whether it holds them in place at all, is part of how hard they turn
            if (!now.parentPosition.equals(was.parentPosition) || !now.childPosition.equals(was.childPosition)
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
        return p.linearXMotion == JointMotion.FREE && p.linearYMotion == JointMotion.FREE && p.linearZMotion == JointMotion.FREE;
    }

    /** Body {@code index}'s mass worked out again from its shapes, if it simulates, and its inertia conditioned. */
    private void reweigh(int index) {
        if (index < 0 || !simulating[index]) {
            return;
        }
        Body body = bodies.get(index);
        PhysicsBody source = bodySources.get(index);
        // ⚠️ from the shapes again: weighing what was weighed adds the nudge and the inertia stretch a second time
        body.applyMassFromShapes();
        weigh(body, source, material(source), scaleOf[index]);
        condition(index);
    }

    /**
     * UE's inertia conditioning of a simulating body ({@link InertiaConditioning}), on what it was weighed to: its shapes'
     * bounds and the anchors of the joints that hold it in place.
     */
    private void condition(int index) {
        PhysicsBody source = bodySources.get(index);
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
            case CAPSULE -> {
                Vector3f half = q.transform(new Vector3f(0, shape.halfHeight * scale, 0));
                grow(p.set(c).sub(half), shape.radius * scale, min, max);
                grow(p.set(c).add(half), shape.radius * scale, min, max);
            }
            case BOX -> {
                for (int corner = 0; corner < 8; corner++) {
                    p.set((corner & 1) == 0 ? -shape.halfExtents.x : shape.halfExtents.x,
                            (corner & 2) == 0 ? -shape.halfExtents.y : shape.halfExtents.y,
                            (corner & 4) == 0 ? -shape.halfExtents.z : shape.halfExtents.z);
                    grow(q.transform(p.mul(scale)).add(c), 0, min, max);
                }
            }
            case CONVEX -> {
                float[] points = shape.convexPoints;
                for (int i = 0; i + 2 < points.length; i += 3) {
                    grow(q.transform(p.set(points[i], points[i + 1], points[i + 2]).mul(scale)).add(c), 0, min, max);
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
        pairsBuiltFrom = new PairState(List.copyOf(asset.pairRules), asset.collisionGroups.stream().map(CollisionGroup::copy).toList());
        if (pairs == null) {
            return;
        }
        BiPredicate<String, String> collide = asset.collisionsUnder(this::appliedTo);
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                pairs.setCollides(i, j, collide.test(bodySources.get(i).bone, bodySources.get(j).bone));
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
     * Body {@code index} simulates, or follows its bone from now on — UE's {@code SetInstanceSimulatePhysics}. ⚠️ Box3D works
     * a body's mass out of its shapes again when its type changes, so one that starts simulating is weighed again; one that
     * stops is held still until its bone moves it.
     */
    public void setSimulating(int index, boolean simulate) {
        if (simulating[index] == simulate) {
            return;
        }
        simulating[index] = simulate;
        Body body = bodies.get(index);
        body.setType(simulate ? BodyType.DYNAMIC : BodyType.KINEMATIC);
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
        if (kinematicChanged) {
            kinematicChanged = false;
            List<Integer> following = new ArrayList<>();
            for (int i = 0; i < bodies.size(); i++) {
                if (!simulating[i]) {
                    following.add(i);
                }
            }
            kinematicBodies = following.stream().mapToInt(Integer::intValue).toArray();
            kinematicTargets = new double[BodyBatch.TRANSFORM * kinematicBodies.length];
            kinematic = kinematicBodies.length == 0 ? null : new BodyBatch(following.stream().map(bodies::get).toArray(Body[]::new));
        }
        if (kinematic == null) {
            return;
        }
        Matrix4d bone = new Matrix4d();
        Quaternionf rotation = new Quaternionf();
        for (int k = 0; k < kinematicBodies.length; k++) {
            boneToWorld(pose, jointOf[kinematicBodies[k]], modelToWorld, bone);
            new Matrix4f(bone).getNormalizedRotation(rotation);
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

    /**
     * After the world stepped: joints whose constraint is breakable and that passed their threshold break (UE); a child
     * pulled further from its parent than its profile's projection tolerance is put back on its joint (UE's teleport
     * projection). Returns how many joints broke.
     */
    public int afterStep() {
        int broken = 0;
        for (WorldEvents.JointEvent event : world.events().jointEvents()) {
            int i = joints.indexOf(event.joint());
            if (i >= 0) {
                // the two keep the inertia conditioning it gave them: UE works it out again only when joints are made
                joints.get(i).destroy(true);
                joints.set(i, null);
                broken++;
            }
        }
        Vector3d a = new Vector3d(), b = new Vector3d();
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < joints.size(); i++) {
            ConstraintJoint joint = joints.get(i);
            if (joint == null) {
                continue;
            }
            ConstraintProfile chosen = appliedTo(jointSources.get(i));
            // the anchors put together: right for a joint locked in place, which is what a ragdoll's are
            boolean locked = chosen.linearXMotion == JointMotion.LOCKED && chosen.linearYMotion == JointMotion.LOCKED
                    && chosen.linearZMotion == JointMotion.LOCKED;
            if (!chosen.projection || !locked || joint.linearSeparation() <= chosen.projectionLinearTolerance
                    || joint.bodyB().type() != BodyType.DYNAMIC) {
                continue;
            }
            Body child = joint.bodyB();
            Vector3f anchorA = joint.localPositionA(new Vector3f());
            Vector3f anchorB = joint.localPositionB(new Vector3f());
            joint.bodyA().toWorld(anchorA.x, anchorA.y, anchorA.z, a);
            child.toWorld(anchorB.x, anchorB.y, anchorB.z, b);
            Vector3d at = child.position(new Vector3d()).add(a).sub(b);
            child.setTransform(at.x, at.y, at.z, child.rotation(q));
        }
        return broken;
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
        return new ConstraintJointBatch(joints.stream().filter(j -> j != null && j.isValid()).toArray(ConstraintJoint[]::new));
    }

    public PhysicsWorld world() {
        return world;
    }

    public Skeleton skeleton() {
        return skeleton;
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------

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
