package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.EntityStudio;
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
    /**
     * By joint, the settings it runs on now. ⚠️ Not {@code source.profile(profile)}: a joint the named profile does not have
     * keeps what it had (UE's {@code SetConstraintProfileForAll(…, bDefaultIfNotFound = false)}), which may be another
     * profile's, and a joint is looked up by its source here, not asked of the asset again.
     */
    private final Map<PhysicsConstraint, ConstraintProfile> applied = new IdentityHashMap<>();
    @Nullable
    private final BodyPairTable pairs;
    @Nullable
    private final BodyBatch kinematic;
    private final int[] kinematicBodies;
    private final double[] kinematicTargets;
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
            applied.put(source, chosen);
        }

        pairs = bodies.isEmpty() ? null : new BodyPairTable(bodies.toArray(Body[]::new));
        applyPairs();

        List<Integer> moved = new ArrayList<>();
        for (int i = 0; i < bodies.size(); i++) {
            if (bodies.get(i).type() == BodyType.KINEMATIC) {
                moved.add(i);
            }
        }
        kinematicBodies = moved.stream().mapToInt(Integer::intValue).toArray();
        kinematicTargets = new double[BodyBatch.TRANSFORM * kinematicBodies.length];
        kinematic = kinematicBodies.length == 0 ? null
                : new BodyBatch(moved.stream().map(bodies::get).toArray(Body[]::new));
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
        float sleep = material.sleepLinearVelocity * switch (source.sleepFamily) {
            case NORMAL -> 1;
            case SENSITIVE -> SENSITIVE_SLEEP;
            case CUSTOM -> source.sleepThresholdMultiplier;
        };
        BodyDef def = new BodyDef().type(simulated ? BodyType.DYNAMIC : BodyType.KINEMATIC)
                .position(position.x, position.y, position.z).rotation(rotation)
                .damping(source.linearDamping, source.angularDamping)
                .gravityScale(source.enableGravity ? source.gravityScale : 0)
                .bullet(source.useCcd).name(source.bone).userData(bodies.size());
        def.sleepThreshold = sleep;
        Body body = world.createBody(def);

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
        if (simulated) {
            weigh(body, source, material, scale);
        }
        return body;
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

    /** Hands the asset's collision rules under the current profile to the pair table. */
    public void applyPairs() {
        if (pairs == null) {
            return;
        }
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                pairs.setCollides(i, j, asset.collidesUnder(bodySources.get(i).bone, bodySources.get(j).bone, this::appliedTo));
            }
        }
        pairs.apply();
    }

    // ---- each frame ------------------------------------------------------------------------------------------------

    /** The kinematic bodies to where {@code pose} puts their bones this step, reached over {@code timeStep} by velocity. */
    public void setKinematicTargets(ModelPose pose, Matrix4dc modelToWorld, float timeStep) {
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
