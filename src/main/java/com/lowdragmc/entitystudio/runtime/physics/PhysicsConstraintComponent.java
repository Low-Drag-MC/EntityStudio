package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRefType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.WorldEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>Two rigid bodies held together</b> (doc 56 §21.7 #8) — Unreal's {@code UPhysicsConstraintComponent}: a joint between
 * Component 1 and Component 2 — a rigid body, or a ragdoll's body by its bone — or the world for one left empty, at
 * where this component's object is when the joint is made, held as its profile says: the constraint settings a physics
 * asset's joints have (limits, drives, breaking). A joint pulled past its breaking force breaks, and stays broken until
 * it is given its components again.
 *
 * <p>Made on each side, as its bodies are: a root body's is MineBox3D's copy on a client, so a lid hinged to a crate swings
 * there on the client's own lid, held to the crate as the server has it.
 */
@ScriptClass(category = "es_physics")
public class PhysicsConstraintComponent extends ESComponent implements PhysicsScene.Participant {

    public static final String TYPE = "physics_constraint";

    @Configurable(name = "es.physics_constraint.component1", tips = "es.physics_constraint.component.tips")
    @ESComponentRefType(RigidBodyComponent.class)
    private ESComponentRef component1 = new ESComponentRef();

    @Configurable(name = "es.physics_constraint.component2", tips = "es.physics_constraint.component.tips")
    @ESComponentRefType(RigidBodyComponent.class)
    private ESComponentRef component2 = new ESComponentRef();

    @Configurable(name = "es.physics_constraint.profile", tips = "es.physics_constraint.profile.tips", subConfigurable = true)
    private final ConstraintProfile profile = new ConstraintProfile();

    /** What a broken joint hands over — Unreal's {@code FConstraintBrokenSignature}: a component's is always 0. */
    public record ConstraintBroken(int constraintIndex) {
    }

    /**
     * <b>The joint broke</b> — Unreal's {@code OnConstraintBroken}: pulled past its breaking force or torque, it let its
     * two bodies go. Not for one broken on purpose ({@code Break Constraint}). Where its bodies run.
     */
    public static final ESEvent<PhysicsConstraintComponent, ConstraintBroken> ON_CONSTRAINT_BROKEN = ESEvent
            .builder("entitystudio:physics_constraint/constraint_broken", "es.event.physics_constraint.constraint_broken",
                    PhysicsConstraintComponent.class, ConstraintBroken.class)
            .docs("es.event.physics_constraint.constraint_broken")
            .category("es.event.category.physics")
            .providedBy("es.event.provider.physics_constraint")
            .side(ESEvent.Side.BOTH)
            .delegate(constraint -> constraint.broken)
            .locator(ESEventLocators.inTree(PhysicsConstraintComponent.class))
            .param("constraintIndex", Integer.class, "es.event.param.constraint_index", ConstraintBroken::constraintIndex)
            .build();

    private final transient MulticastDelegate<ConstraintBroken> broken = new MulticastDelegate<>();

    /** Given by a script, in place of the two references: a rigid body or a pose source, and a pose source's bone */
    @Nullable
    private transient ESComponent given1;
    @Nullable
    private transient ESComponent given2;
    private transient String givenBone1 = "";
    private transient String givenBone2 = "";
    private transient boolean given;

    @Nullable
    private transient LevelPhysicsScene scene;
    @Nullable
    private transient ConstraintJoint joint;
    /** The world end's: a static body where the joint is, for a component left empty */
    @Nullable
    private transient Body ground;
    @Nullable
    private transient Body heldA;
    @Nullable
    private transient Body heldB;
    private transient boolean isBroken;
    /** The ends the frames below were worked out for; null before */
    @Nullable
    private transient Object framedFor;
    private transient Vector3d frameA = new Vector3d();
    private transient Vector3d frameB = new Vector3d();
    private final transient Quaternionf frameTurnA = new Quaternionf();
    private final transient Quaternionf frameTurnB = new Quaternionf();

    @Override
    public String type() {
        return TYPE;
    }

    /** Its two references, as an author sets them in the Inspector: a rigid body each, or none for the world. */
    public void setComponents(@Nullable RigidBodyComponent first, @Nullable RigidBodyComponent second) {
        component1 = new ESComponentRef(first);
        component2 = new ESComponentRef(second);
        // the references again, not what a script gave it last, and whole again
        given = false;
        setBroken(false);
        dropJoint();
    }

    /** What it runs on — a live copy, as Unreal's {@code ConstraintInstance}: changed through the functions below. */
    public ConstraintProfile profile() {
        return profile;
    }

    // ---- each tick: made once its bodies are, made again if one is made again ----

    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null || !isActive()) {
            release();
            return;
        }
        if (isBroken) {
            return;
        }
        Body a = end(true);
        Body b = end(false);
        boolean wantA = wants(true);
        boolean wantB = wants(false);
        if (wantA && a == null || wantB && b == null || a == null && b == null) {
            dropJoint();
            return;
        }
        if (joint != null && joint.isValid() && heldA == a && heldB == b) {
            return;
        }
        LevelPhysicsScene now = LevelPhysicsScene.of(level);
        if (now == null) {
            release();
            return;
        }
        dropJoint();
        if (scene != now) {
            release();
            scene = now;
            now.add(this);
        }
        // ⚠️ refused, not thrown: a joint MineBox3D will not make — both ends one body, two worlds — threw out of the
        // entity's tick and crashed the game on every load of the world (review H1)
        if (a != null && a == b || a != null && a.world() != now.world() || b != null && b.world() != now.world()) {
            WarnOnce.warn("physics-constraint-ends-" + System.identityHashCode(this), "[es] a physics constraint "
                    + "joins one body to itself, or a body of another world: it holds nothing");
            return;
        }
        Matrix4d frame = framePlace();
        if (frame == null) {
            return;
        }
        Body bodyA = a != null ? a : ground(frame);
        Body bodyB = b != null ? b : ground(frame);
        ConstraintJointDef def = new ConstraintJointDef().bodies(bodyA, bodyB)
                .collideConnected(!profile.disableCollision);
        // made again — a body made again, a client's copy sent anew — it holds them as it first did, not as they
        // happen to lie now (review M1)
        Object ends = endsNow();
        if (!ends.equals(framedFor)) {
            framedFor = ends;
            frameA = frameIn(bodyA, frame, frameTurnA);
            frameB = frameIn(bodyB, frame, frameTurnB);
        }
        def.localFrameA((float) frameA.x, (float) frameA.y, (float) frameA.z, frameTurnA);
        def.localFrameB((float) frameB.x, (float) frameB.y, (float) frameB.z, frameTurnB);
        def.thresholds(threshold(profile.linearBreakable, profile.linearBreakThreshold),
                threshold(profile.angularBreakable, profile.angularBreakThreshold));
        PhysicsAssetInstance.toJoint(safe(profile), def.settings);
        try {
            joint = now.world().createJoint(def);
        } catch (RuntimeException refused) {
            WarnOnce.warn("physics-constraint-" + System.identityHashCode(this), "[es] a physics constraint could "
                    + "not be made: {}", refused.getMessage());
            joint = null;
            return;
        }
        heldA = a;
        heldB = b;
    }

    /**
     * A breaking threshold as the joint takes it: none unless breakable, never below nothing — and ⚠️ none on a client,
     * whose joint breaks when the server says (review M2): a copy snapping to the server's place could break the
     * client's alone.
     */
    private float threshold(boolean breakable, float threshold) {
        Level level = level();
        return breakable && (level == null || !level.isClientSide()) ? Math.max(0f, threshold) : Float.MAX_VALUE;
    }

    /** The profile with nothing in it MineBox3D refuses: no limit below nothing. */
    private static ConstraintProfile safe(ConstraintProfile profile) {
        ConstraintProfile copy = profile.copy();
        copy.linearLimit = Math.max(0f, copy.linearLimit);
        return copy;
    }

    /** Which two ends the frames were worked out for: given ones, or the references. */
    private Object endsNow() {
        return given ? java.util.List.of(given1 == null ? "" : given1, givenBone1, given2 == null ? "" : given2,
                givenBone2) : java.util.List.of(component1, component2);
    }

    /** Whether an end names a body — empty is the world. */
    private boolean wants(boolean first) {
        if (given) {
            return (first ? given1 : given2) != null;
        }
        return (first ? component1 : component2).isSet();
    }

    /** The body an end names now, or null: none named, or not made yet. */
    @Nullable
    private Body end(boolean first) {
        ESComponent named = given ? (first ? given1 : given2) : resolve(first ? component1 : component2);
        if (named instanceof RigidBodyComponent rigid) {
            return rigid.isActive() ? rigid.currentBody() : null;
        }
        if (named instanceof PoseSourceComponent source) {
            PhysicsAssetInstance bodies = source.physics().instance();
            String bone = first ? givenBone1 : givenBone2;
            int index = bodies == null ? -1 : bodies.indexOf(bone);
            return index >= 0 && bodies.isLive(index) ? bodies.body(index) : null;
        }
        return null;
    }

    @Nullable
    private ESComponent resolve(ESComponentRef ref) {
        ESObject owner = owner();
        return ref.isSet() && owner != null ? ref.resolve(owner.root()) : null;
    }

    /** Where this component's object is, in the level, unscaled; null with nowhere to be. */
    @Nullable
    private Matrix4d framePlace() {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null) {
            return null;
        }
        Vec3 origin = tree.levelOrigin(1f);
        Matrix4f place = owner.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Vector3f t = place.getTranslation(new Vector3f());
        Quaternionf turn = place.getNormalizedRotation(new Quaternionf());
        if (!t.isFinite() || !turn.isFinite()) {
            return null;
        }
        return new Matrix4d().translationRotate(origin.x + t.x, origin.y + t.y, origin.z + t.z,
                new org.joml.Quaterniond(turn));
    }

    /**
     * The joint's frame in {@code body}'s: Unreal's frames, from the component's place when the joint is first made.
     * Its turn into {@code turnOut}; its place returned.
     */
    private static Vector3d frameIn(Body body, Matrix4d frame, Quaternionf turnOut) {
        Vector3d at = body.position(new Vector3d());
        Quaternionf turn = body.rotation(new Quaternionf());
        Matrix4d local = new Matrix4d().translationRotate(at.x, at.y, at.z, new org.joml.Quaterniond(turn)).invert()
                .mul(frame);
        turnOut.set(new Quaternionf(local.getNormalizedRotation(new org.joml.Quaterniond())));
        return local.getTranslation(new Vector3d());
    }

    private Body ground(Matrix4d frame) {
        if (ground == null || !ground.isValid()) {
            Vector3d at = frame.getTranslation(new Vector3d());
            ground = scene.world().createBody(new BodyDef().type(BodyType.STATIC).position(at.x, at.y, at.z)
                    .name("entitystudio:constraint_ground"));
        }
        return ground;
    }

    // ---- after the level's steps: broken by itself ----

    @Override
    public void beforeTick(float tickSeconds) {
    }

    @Override
    public void afterTick() {
        if (joint == null || scene == null) {
            return;
        }
        for (WorldEvents.JointEvent event : scene.world().events().jointEvents()) {
            if (event.joint() == joint) {
                dropJoint();
                setBroken(true);
                broken.broadcast(new ConstraintBroken(0));
                return;
            }
        }
    }

    @Override
    public void sceneClosed() {
        // taken out alone after it threw, its world still open: the joint and the world's end go too
        dropJoint();
        if (ground != null && ground.isValid()) {
            ground.destroy();
        }
        ground = null;
        scene = null;
    }

    // ---- broken is the server's to say (review M2) ----

    private void setBroken(boolean now) {
        if (isBroken != now) {
            isBroken = now;
            markStateDirty();
        }
    }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(PhysicsConstraintComponent.class).custom("broken", ESStateField.NET,
                PhysicsConstraintComponent::writeBroken, PhysicsConstraintComponent::readBroken);
    }

    private void writeBroken(ESStateOut out) {
        out.bool(isBroken);
    }

    /** A client told: the server's joint broke — its own breaks with it — or was given its components again. */
    private void readBroken(ESStateIn in) {
        boolean now = in.bool();
        if (now && !isBroken) {
            dropJoint();
            isBroken = true;
            broken.broadcast(new ConstraintBroken(0));
        } else if (!now && isBroken) {
            isBroken = false;
        }
    }

    // ---- saved whole: the profile's drives and limit springs are not fields the Inspector has (review M3) ----

    private static final String PROFILE_KEY = "constraint";

    @Override
    public CompoundTag serialize() {
        CompoundTag tag = super.serialize();
        tag.put(PROFILE_KEY, PhysicsAssetCodec.writeProfile(profile));
        return tag;
    }

    @Override
    public void deserialize(CompoundTag tag) {
        super.deserialize(tag);
        if (tag.contains(PROFILE_KEY)) {
            PhysicsAssetCodec.readProfile(tag.getCompound(PROFILE_KEY), profile);
        }
    }

    private void dropJoint() {
        if (joint != null && joint.isValid()) {
            joint.destroy(true);
        }
        joint = null;
        heldA = null;
        heldB = null;
    }

    private void release() {
        dropJoint();
        if (ground != null && ground.isValid()) {
            ground.destroy();
        }
        ground = null;
        if (scene != null) {
            scene.remove(this);
        }
        scene = null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        release();
    }

    /** The joint running now, or null: not made yet, or broken. */
    @Nullable
    public ConstraintJoint joint() {
        return joint != null && joint.isValid() ? joint : null;
    }

    // ---- from a script: Unreal's ----

    /**
     * Which two it holds together — Unreal's {@code SetConstrainedComponents}, in place of the two references: a rigid
     * body, or a pose source and the bone whose body it is; none for the world. Made again where it is now, broken or not.
     *
     * @param component1 a rigid body or a pose source; none for the world
     * @param boneName1  the pose source's bone; ignored for a rigid body
     * @param component2 a rigid body or a pose source; none for the world
     * @param boneName2  the pose source's bone; ignored for a rigid body
     */
    @ScriptCallable
    public void setConstrainedComponents(@Nullable ESComponent component1, String boneName1,
                                         @Nullable ESComponent component2, String boneName2) {
        given = true;
        given1 = component1;
        given2 = component2;
        givenBone1 = boneName1 == null ? "" : boneName1;
        givenBone2 = boneName2 == null ? "" : boneName2;
        setBroken(false);
        dropJoint();
    }

    /** Lets the two go — Unreal's {@code BreakConstraint}; no Constraint Broken for it. */
    @ScriptCallable
    public void breakConstraint() {
        dropJoint();
        setBroken(true);
    }

    /** Whether it broke, or was broken — Unreal's {@code IsBroken}. */
    @ScriptCallable(pure = true)
    public boolean isBroken() {
        return isBroken;
    }

    /**
     * Whether the two bodies it holds pass through each other — Unreal's {@code SetDisableCollision}.
     *
     * @param disableCollision they do not meet
     */
    @ScriptCallable
    public void setDisableCollision(boolean disableCollision) {
        profile.disableCollision = disableCollision;
        if (joint() != null) {
            joint.setCollideConnected(!disableCollision);
        }
    }

    /**
     * Unreal's {@code SetLinearXLimit}.
     *
     * @param motion free, limited or locked along X
     * @param limit  how far it may move when limited, blocks
     */
    @ScriptCallable
    public void setLinearXLimit(JointMotion motion, float limit) {
        profile.linearXMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Unreal's {@code SetLinearYLimit}.
     *
     * @param motion free, limited or locked along Y
     * @param limit  how far it may move when limited, blocks
     */
    @ScriptCallable
    public void setLinearYLimit(JointMotion motion, float limit) {
        profile.linearYMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Unreal's {@code SetLinearZLimit}.
     *
     * @param motion free, limited or locked along Z
     * @param limit  how far it may move when limited, blocks
     */
    @ScriptCallable
    public void setLinearZLimit(JointMotion motion, float limit) {
        profile.linearZMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Unreal's {@code SetAngularSwing1Limit}.
     *
     * @param motion     free, limited or locked
     * @param swing1Limit degrees either way when limited
     */
    @ScriptCallable
    public void setAngularSwing1Limit(JointMotion motion, float swing1Limit) {
        profile.swing1Motion = motion;
        profile.swing1Limit = swing1Limit;
        apply();
    }

    /**
     * Unreal's {@code SetAngularSwing2Limit}.
     *
     * @param motion      free, limited or locked
     * @param swing2Limit degrees either way when limited
     */
    @ScriptCallable
    public void setAngularSwing2Limit(JointMotion motion, float swing2Limit) {
        profile.swing2Motion = motion;
        profile.swing2Limit = swing2Limit;
        apply();
    }

    /**
     * Unreal's {@code SetAngularTwistLimit}.
     *
     * @param motion     free, limited or locked
     * @param twistLimit degrees either way when limited
     */
    @ScriptCallable
    public void setAngularTwistLimit(JointMotion motion, float twistLimit) {
        profile.twistMotion = motion;
        profile.lowerTwistLimit = -twistLimit;
        profile.upperTwistLimit = twistLimit;
        apply();
    }

    /**
     * Unreal's {@code SetLinearBreakable}.
     *
     * @param linearBreakable          it breaks when pulled hard enough
     * @param linearBreakThreshold     the force that breaks it
     */
    @ScriptCallable
    public void setLinearBreakable(boolean linearBreakable, float linearBreakThreshold) {
        profile.linearBreakable = linearBreakable;
        profile.linearBreakThreshold = linearBreakThreshold;
        apply();
    }

    /**
     * Unreal's {@code SetAngularBreakable}.
     *
     * @param angularBreakable      it breaks when twisted hard enough
     * @param angularBreakThreshold the torque that breaks it
     */
    @ScriptCallable
    public void setAngularBreakable(boolean angularBreakable, float angularBreakThreshold) {
        profile.angularBreakable = angularBreakable;
        profile.angularBreakThreshold = angularBreakThreshold;
        apply();
    }

    /**
     * Unreal's {@code SetOrientationDriveSLERP}: the turn drive toward the orientation target, as one spring.
     *
     * @param enableSLERP the drive pulls toward the target
     */
    @ScriptCallable
    public void setOrientationDriveSLERP(boolean enableSLERP) {
        profile.angularDriveMode = com.lowdragmc.entitystudio.core.physics.AngularDriveMode.SLERP;
        profile.slerpDrive.positionDrive = enableSLERP;
        apply();
    }

    /**
     * Unreal's {@code SetAngularVelocityDriveSLERP}.
     *
     * @param enableSLERP the drive pulls toward the angular velocity target
     */
    @ScriptCallable
    public void setAngularVelocityDriveSLERP(boolean enableSLERP) {
        profile.angularDriveMode = com.lowdragmc.entitystudio.core.physics.AngularDriveMode.SLERP;
        profile.slerpDrive.velocityDrive = enableSLERP;
        apply();
    }

    /**
     * Unreal's {@code SetAngularOrientationTarget}: how the second body is to be turned from the first, at the joint.
     *
     * @param posTarget pitch, yaw and roll, degrees
     */
    @ScriptCallable
    public void setAngularOrientationTarget(Vector3fc posTarget) {
        profile.orientationTarget.identity()
                .rotateY((float) Math.toRadians(posTarget.y()))
                .rotateX((float) Math.toRadians(posTarget.x()))
                .rotateZ((float) Math.toRadians(posTarget.z()));
        apply();
    }

    /**
     * Unreal's {@code SetAngularVelocityTarget}.
     *
     * @param velTarget revolutions a second about each axis
     */
    @ScriptCallable
    public void setAngularVelocityTarget(Vector3fc velTarget) {
        // Unreal's revolutions a second, the profile's degrees (review M4)
        profile.angularVelocityTarget.set(velTarget).mul(360f);
        apply();
    }

    /**
     * Unreal's {@code SetLinearPositionTarget}.
     *
     * @param posTarget where the second body is to be from the first, at the joint, blocks
     */
    @ScriptCallable
    public void setLinearPositionTarget(Vector3fc posTarget) {
        profile.linearPositionTarget.set(posTarget);
        apply();
    }

    /**
     * Unreal's {@code SetLinearPositionDrive}.
     *
     * @param enableDriveX along X
     * @param enableDriveY along Y
     * @param enableDriveZ along Z
     */
    @ScriptCallable
    public void setLinearPositionDrive(boolean enableDriveX, boolean enableDriveY, boolean enableDriveZ) {
        profile.linearDriveX.positionDrive = enableDriveX;
        profile.linearDriveY.positionDrive = enableDriveY;
        profile.linearDriveZ.positionDrive = enableDriveZ;
        apply();
    }

    /**
     * How hard it pulls now — Unreal's {@code GetConstraintForce}: the force it holds the two with, in the level; zero
     * with no joint.
     */
    @ScriptCallable(pure = true)
    public Vector3f getConstraintForce() {
        return joint() == null ? new Vector3f() : joint.constraintForce(new Vector3f());
    }

    /** And the torque — Unreal's {@code GetConstraintForce}'s angular half. */
    @ScriptCallable(pure = true)
    public Vector3f getConstraintTorque() {
        return joint() == null ? new Vector3f() : joint.constraintTorque(new Vector3f());
    }

    /** The running joint to what {@link #profile} says now, its bodies woken. */
    private void apply() {
        if (joint() == null) {
            return;
        }
        ConstraintJointSettings settings = new ConstraintJointSettings();
        PhysicsAssetInstance.toJoint(safe(profile), settings);
        try {
            joint.setSettings(settings);
            joint.setCollideConnected(!profile.disableCollision);
            joint.setForceThreshold(threshold(profile.linearBreakable, profile.linearBreakThreshold));
            joint.setTorqueThreshold(threshold(profile.angularBreakable, profile.angularBreakThreshold));
            joint.wakeBodies();
        } catch (RuntimeException refused) {
            WarnOnce.warn("physics-constraint-settings-" + System.identityHashCode(this),
                    "[es] a physics constraint's settings were refused: {}", refused.getMessage());
        }
    }
}
