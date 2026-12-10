package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.asset.PhysicsAssetCodec;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.WorldEvents;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Two rigid bodies held together (doc 56 §21.7 #8) — Unreal's {@code UPhysicsConstraintComponent}: a joint between
 * Component 1 and Component 2 — a rigid body, or a ragdoll's body by its bone — or the world for one left empty, at
 * where this component's object is as it starts ({@link #frame}), held as its profile says: the constraint settings a physics
 * asset's joints have (limits, drives, breaking). A joint pulled past its breaking force breaks, and stays broken until
 * it is given its components again.
 *
 * <p>Made on each side, as its bodies are: a root body's is MineBox3D's copy on a client, so a lid hinged to a crate swings
 * there on the client's own lid, held to the crate as the server has it.
 */
@ScriptClass(category = "es_physics")
public class PhysicsConstraintComponent extends ESComponent implements PhysicsScene.Participant {

    public static final String TYPE = "physics_constraint";

    /** What an end takes — Unreal's: a component with one body, or one with a body per bone and the bone */
    private static final List<Class<? extends ESComponent>> ENDS =
            List.of(RigidBodyComponent.class, PoseSourceComponent.class);

    // the four drawn by endRows, each bone row under its component's
    /** Unreal's Component Name 1 */
    @Persisted
    private ESComponentRef component1 = new ESComponentRef();
    /** Unreal's Constraint Bone 1: which of a pose source's bodies; empty its root body, and for a rigid body */
    @Persisted
    private String boneName1 = "";

    @Persisted
    private ESComponentRef component2 = new ESComponentRef();

    @Persisted
    private String boneName2 = "";

    @Configurable(
            name = "es.physics_constraint.profile",
            tips = "es.physics_constraint.profile.tips",
            subConfigurable = true)
    private final ConstraintProfile profile = new ConstraintProfile();
    /**
     * Unreal's {@code AngularRotationOffset}: Frame 2, Component 2's, turned from the component's own frame by these degrees
     * about X, Y and Z — the limits and the drives' targets read from there, so a swing goes further one way than the other
     */
    @Configurable(
            name = "es.physics_constraint.angular_rotation_offset",
            tips = "es.physics_constraint.angular_rotation_offset.tips")
    @ConfigNumber(
            range = {-180, 180},
            wheel = 1)
    private final Vector3f angularRotationOffset = new Vector3f();
    /** Unreal's {@code bScaleLinearLimits}: the linear limit times the component's scale, its smallest axis's */
    @Configurable(
            name = "es.physics_constraint.scale_linear_limits",
            tips = "es.physics_constraint.scale_linear_limits.tips")
    private boolean scaleLinearLimits = true;

    /** What a broken joint hands over — Unreal's {@code FConstraintBrokenSignature}: a component's is always 0. */
    public record ConstraintBroken(int constraintIndex) {}

    /**
     * The joint broke — Unreal's {@code OnConstraintBroken}: pulled past its breaking force or torque, it let its
     * two bodies go. Not for one broken on purpose ({@code Break Constraint}). Where its bodies run.
     */
    public static final ESEvent<PhysicsConstraintComponent, ConstraintBroken> ON_CONSTRAINT_BROKEN = ESEvent.builder(
                    "es:physics_constraint/constraint_broken",
                    "es.event.physics_constraint.constraint_broken",
                    PhysicsConstraintComponent.class,
                    ConstraintBroken.class)
            .docs("es.event.physics_constraint.constraint_broken")
            .category("es.event.category.physics")
            .providedBy("es.event.provider.physics_constraint")
            .side(ESEvent.Side.BOTH)
            .delegate(constraint -> constraint.broken)
            .locator(ESEventLocators.inTree(PhysicsConstraintComponent.class))
            .param(
                    "constraintIndex",
                    Integer.class,
                    "es.event.param.constraint_index",
                    ConstraintBroken::constraintIndex)
            .build();

    private final transient MulticastDelegate<ConstraintBroken> broken = new MulticastDelegate<>();

    /** What a joint that stays bent hands over — Unreal's {@code FPlasticDeformationEventSignature}: a component's is 0. */
    public record PlasticDeformation(int constraintIndex) {}

    /**
     * The joint stayed bent — Unreal's {@code OnPlasticDeformation}: bent past its plasticity threshold, its drive
     * now pulls toward where it is. Where its bodies run.
     */
    public static final ESEvent<PhysicsConstraintComponent, PlasticDeformation> ON_PLASTIC_DEFORMATION =
            ESEvent.builder(
                            "es:physics_constraint/plastic_deformation",
                            "es.event.physics_constraint.plastic_deformation",
                            PhysicsConstraintComponent.class,
                            PlasticDeformation.class)
                    .docs("es.event.physics_constraint.plastic_deformation")
                    .category("es.event.category.physics")
                    .providedBy("es.event.provider.physics_constraint")
                    .side(ESEvent.Side.BOTH)
                    .delegate(constraint -> constraint.deformed)
                    .locator(ESEventLocators.inTree(PhysicsConstraintComponent.class))
                    .param(
                            "constraintIndex",
                            Integer.class,
                            "es.event.param.constraint_index",
                            PlasticDeformation::constraintIndex)
                    .build();

    private final transient MulticastDelegate<PlasticDeformation> deformed = new MulticastDelegate<>();
    /** What its linear plasticity's threshold is a share of, measured when its joint was made; NaN before */
    private transient float arm = Float.NaN;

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
    private transient Body held1;

    @Nullable
    private transient Body held2;

    private transient boolean isBroken;
    /** The ends the frames below were worked out for; null before */
    @Nullable
    private transient Object framedFor;
    /** Unreal's Frame 1 and Frame 2: Component 1's — the child's — and Component 2's, the parent's */
    private final transient EndFrame frame1 = new EndFrame();

    private final transient EndFrame frame2 = new EndFrame();

    /** Which end's frame — Unreal's {@code EConstraintFrame}: Frame 1 is Component 1's, the child; Frame 2 the parent's. */
    public enum ConstraintFrame {
        FRAME1,
        FRAME2
    }

    /**
     * Where the joint is on one end: in its body's frame — or, for an end that is the world, in the level, made relative to
     * the world's body each time the joint is (that body is made again where the component is then).
     */
    private static final class EndFrame {
        final Vector3d at = new Vector3d();
        final Quaternionf turn = new Quaternionf();

        @Nullable
        Matrix4d inLevel;

        boolean known;
        /** A script's place and turn for it (Set Constraint Reference Frame), laid over what the component's place gives */
        @Nullable
        Vector3d givenAt;

        @Nullable
        Quaternionf givenTurn;

        void forget() {
            known = false;
            inLevel = null;
            givenAt = null;
            givenTurn = null;
        }

        /** What a script gave, over what is known */
        void lay() {
            if (inLevel != null) {
                Vector3d place = givenAt != null ? givenAt : inLevel.getTranslation(new Vector3d());
                Quaterniond rotation = givenTurn != null
                        ? new Quaterniond(givenTurn)
                        : inLevel.getNormalizedRotation(new Quaterniond());
                inLevel.translationRotate(place.x, place.y, place.z, rotation);
            } else {
                if (givenAt != null) {
                    at.set(givenAt);
                }
                if (givenTurn != null) {
                    turn.set(givenTurn);
                }
            }
        }
    }

    @Override
    public String type() {
        return TYPE;
    }

    /**
     * Its two references, as an author sets them in the Inspector: a rigid body each, or none for the world — the child
     * first, the parent second (Unreal's).
     */
    public void setComponents(@Nullable RigidBodyComponent first, @Nullable RigidBodyComponent second) {
        setEnds(first, "", second, "");
    }

    /**
     * Its two references and bones, as an author sets them in the Inspector: a rigid body, or a pose source and the bone
     * whose body it is — empty its root body; none for the world. The child first, the parent second (Unreal's).
     */
    public void setEnds(
            @Nullable ESComponent first, String firstBone, @Nullable ESComponent second, String secondBone) {
        component1 = new ESComponentRef(first);
        boneName1 = first instanceof PoseSourceComponent && firstBone != null ? firstBone : "";
        component2 = new ESComponentRef(second);
        boneName2 = second instanceof PoseSourceComponent && secondBone != null ? secondBone : "";
        given = false;
        rejoined();
    }

    /** What it runs on — a live copy, as Unreal's {@code ConstraintInstance}: changed through the functions below. */
    public ConstraintProfile profile() {
        return profile;
    }

    /**
     * Unreal's {@code AngularRotationOffset}, degrees about X, Y and Z: read when its frames are worked out — set before
     * that (Unreal gives no Blueprint setter; C++ joins again after).
     */
    public Vector3f angularRotationOffset() {
        return angularRotationOffset;
    }

    public boolean scaleLinearLimits() {
        return scaleLinearLimits;
    }

    /** Unreal's {@code bScaleLinearLimits}, the running joint's limit too. */
    public void setScaleLinearLimits(boolean scale) {
        scaleLinearLimits = scale;
        apply();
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
        frame(a, b);
        if (wantA && a == null || wantB && b == null || a == null && b == null) {
            dropJoint();
            return;
        }
        if (joint != null && joint.isValid() && held1 == a && held2 == b) {
            return;
        }
        make(level, a, b);
    }

    /**
     * The joint made between {@code a}, Component 1's body, and {@code b}, Component 2's — null for the world. Unreal's
     * order: Component 1 is the child, the joint's body B; Component 2 the parent, its body A — which one Parent Dominates
     * leaves alone, and which frame the limits and the drives' targets are read in.
     */
    private void make(Level level, @Nullable Body a, @Nullable Body b) {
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
        // refused, not thrown: MineBox3D throws for one body at both ends or two worlds, which crashed the entity's
        // tick on every load of the world
        if (a != null && a == b || a != null && a.world() != now.world() || b != null && b.world() != now.world()) {
            WarnOnce.warn(
                    "physics-constraint-ends-" + System.identityHashCode(this),
                    "a physics constraint " + "joins one body to itself, or a body of another world: it holds nothing");
            return;
        }
        Matrix4d frame = framePlace();
        if (frame == null) {
            return;
        }
        Body child = a != null ? a : ground(frame);
        Body parent = b != null ? b : ground(frame);
        // made again — a body made again, a client's copy sent anew — it holds them as it first did, not as they
        // happen to lie now
        if (!frame(a, b)) {
            return;
        }
        ConstraintJointDef def =
                new ConstraintJointDef().bodies(parent, child).collideConnected(!profile.disableCollision);
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        local(frame2, parent, at, turn);
        def.localFrameA((float) at.x, (float) at.y, (float) at.z, turn);
        local(frame1, child, at, turn);
        def.localFrameB((float) at.x, (float) at.y, (float) at.z, turn);
        def.thresholds(
                threshold(profile.linearBreakable, profile.linearBreakThreshold),
                threshold(profile.angularBreakable, profile.angularBreakThreshold));
        PhysicsAssetInstance.toJoint(safe(profile), def.settings, linearScale());
        try {
            joint = now.world().createJoint(def);
        } catch (RuntimeException refused) {
            WarnOnce.warn(
                    "physics-constraint-" + System.identityHashCode(this),
                    "a physics constraint could " + "not be made: {}",
                    refused.getMessage());
            joint = null;
            return;
        }
        held1 = a;
        held2 = b;
    }

    /**
     * The frames, worked out once for the ends it joins, the first tick both can say where they are — Unreal's {@code
     * UpdateConstraintFrames} as the component starts: from each end's body, or where its object is while it has none
     * yet (Unreal's component transform for a body not there). A body that comes later — a client's copy of the server's
     * root, sent once the server's entity first ticks — is joined where the two were placed, not where the other has got
     * to by then. False while an end cannot say: a bone whose body is not made.
     */
    private boolean frame(@Nullable Body a, @Nullable Body b) {
        Object ends = endsNow();
        if (!ends.equals(framedFor)) {
            framedFor = ends;
            frame1.forget();
            frame2.forget();
        }
        if (frame1.known && frame2.known) {
            return true;
        }
        Matrix4d frame = framePlace();
        Matrix4d pose1 = wants(true) ? poseOf(true, a) : null;
        Matrix4d pose2 = wants(false) ? poseOf(false, b) : null;
        if (frame == null || wants(true) && pose1 == null || wants(false) && pose2 == null) {
            return false;
        }
        place(frame1, pose1, frame);
        place(
                frame2,
                pose2,
                new Matrix4d(frame)
                        .rotate(new Quaterniond()
                                .rotateXYZ(
                                        Math.toRadians(angularRotationOffset.x),
                                        Math.toRadians(angularRotationOffset.y),
                                        Math.toRadians(angularRotationOffset.z))));
        return true;
    }

    /** Where an end's body is in the level, or would be made: its rigid body's object's place; null where unknown. */
    @Nullable
    private Matrix4d poseOf(boolean first, @Nullable Body body) {
        if (body != null) {
            return pose(body);
        }
        ESComponent named = given ? (first ? given1 : given2) : resolve(first ? component1 : component2);
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        if (named instanceof RigidBodyComponent rigid && rigid.isActive() && rigid.objectPlace(at, turn)) {
            return new Matrix4d().translationRotate(at.x, at.y, at.z, new Quaterniond(turn));
        }
        return null;
    }

    private static Matrix4d pose(Body body) {
        Vector3d at = body.position(new Vector3d());
        return new Matrix4d().translationRotate(at.x, at.y, at.z, new Quaterniond(body.rotation(new Quaternionf())));
    }

    /** An end's frame worked out where it is not known: where this component is now — in the level for the world's. */
    private static void place(EndFrame end, @Nullable Matrix4d pose, Matrix4d frame) {
        if (end.known) {
            return;
        }
        if (pose == null) {
            end.inLevel = new Matrix4d(frame);
        } else {
            end.at.set(frameIn(pose, frame, end.turn));
        }
        end.lay();
        end.known = true;
    }

    /** An end's frame in {@code body}'s, as the joint takes it: a world end's made relative to the world's body. */
    private static void local(EndFrame end, Body body, Vector3d at, Quaternionf turn) {
        if (end.inLevel != null) {
            at.set(frameIn(pose(body), end.inLevel, turn));
        } else {
            at.set(end.at);
            turn.set(end.turn);
        }
    }

    /**
     * A breaking threshold as the joint takes it: none unless breakable, never below nothing — and none on a client,
     * whose joint breaks when the server says: a copy snapping to the server's place could break the client's alone.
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
        return given
                ? List.of(given1 == null ? "" : given1, givenBone1, given2 == null ? "" : given2, givenBone2)
                : List.of(component1, boneName1, component2, boneName2);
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
            // its bodies made if they are not: Unreal's skeletal mesh has them whenever it has a physics asset, so a
            // joint to a walking character's hand holds without its ragdoll or anything else having made them first.
            // Only on a side with a pose — a server has none of its own (doc 56 §20) — and the joint waits elsewhere
            PoseSourcePhysics physics = source.isActive() ? source.physicsInLevel() : null;
            return physics == null ? null : physics.bodyOfBone(boneOf(first));
        }
        return null;
    }

    /** An end's bone: given by a script, or set in the Inspector. */
    private String boneOf(boolean first) {
        return given ? (first ? givenBone1 : givenBone2) : (first ? boneName1 : boneName2);
    }

    @Nullable
    private ESComponent resolve(ESComponentRef ref) {
        ESObject owner = owner();
        return ref.isSet() && owner != null ? ref.resolve(owner.root()) : null;
    }

    /** Unreal's {@code GetConstraintScale}: the component's scale, its smallest axis's — 1 when not scaling linear limits */
    private float linearScale() {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (!scaleLinearLimits || owner == null || tree == null) {
            return 1;
        }
        Vec3 origin = tree.levelOrigin(1f);
        Vector3f scale = owner.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z)
                .getScale(new Vector3f())
                .absolute();
        float smallest = Math.min(scale.x, Math.min(scale.y, scale.z));
        return Float.isFinite(smallest) && smallest > 0 ? smallest : 1;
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
        // JOML's "normalized" one takes the axes as unit length already: on a scaled object, not a unit quaternion
        Quaternionf turn = Rotations.of(place, new Quaternionf());
        if (!t.isFinite() || !turn.isFinite()) {
            return null;
        }
        return new Matrix4d().translationRotate(origin.x + t.x, origin.y + t.y, origin.z + t.z, new Quaterniond(turn));
    }

    /** The joint's frame in that of a body posed at {@code pose}: its turn into {@code turnOut}; its place returned. */
    private static Vector3d frameIn(Matrix4d pose, Matrix4d frame, Quaternionf turnOut) {
        Matrix4d local = new Matrix4d(pose).invert().mul(frame);
        turnOut.set(new Quaternionf(local.getNormalizedRotation(new Quaterniond())));
        return local.getTranslation(new Vector3d());
    }

    private Body ground(Matrix4d frame) {
        if (ground == null || !ground.isValid()) {
            Vector3d at = frame.getTranslation(new Vector3d());
            ground = scene.world()
                    .createBody(new BodyDef()
                            .type(BodyType.STATIC)
                            .position(at.x, at.y, at.z)
                            .name("es:constraint_ground"));
        }
        return ground;
    }

    // ---- after the level's steps: broken by itself ----

    @Override
    public void beforeTick(float tickSeconds) {}

    @Override
    public void afterTick() {
        if (joint == null || scene == null) {
            return;
        }
        for (WorldEvents.JointEvent event : scene.world().events().jointEvents()) {
            if (event.joint() == joint) {
                dropJoint();
                setBroken(true, true);
                broken.broadcast(new ConstraintBroken(0));
                return;
            }
        }
        if (!joint.isValid()) {
            return;
        }
        // the server's to say, as breaking is: a client's own child body never feels the server's pushes
        Level level = level();
        boolean bent = false;
        if (level != null && !level.isClientSide() && JointPlasticity.applies(joint, profile)) {
            if (Float.isNaN(arm)) {
                arm = JointPlasticity.arm(joint);
            }
            bent = JointPlasticity.apply(joint, profile, arm);
        }
        PhysicsAssetInstance.project(joint, profile);
        if (bent) {
            plasticCount++;
            markStateDirty();
            // last: a listener may let the joint go (Break Constraint, its entity removed)
            deformed.broadcast(new PlasticDeformation(0));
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

    // ---- broken, bent and joined again are the server's to say; with the entity are saved its profile and broken ----

    /** How many times the server's joint stayed bent — a client hears it by this going up */
    private transient int plasticCount;
    /** How many times it was given its components — a client works its frames out again when the server's changes */
    private transient int joins;

    private transient int heardJoins;
    /**
     * A client has had the server's state once: what that first state says happened before it was here — a client joining
     * late hears no Constraint Broken or Plastic Deformation for it
     */
    private transient boolean stateHeard;
    /** Broken by being pulled apart, not let go by a script: only that is heard as Constraint Broken */
    private transient boolean brokenByForce;
    /** Its saved state was put back: a read of the same save again is not */
    private transient boolean restored;

    private void setBroken(boolean now, boolean byForce) {
        if (isBroken != now) {
            isBroken = now;
            brokenByForce = now && byForce;
            markStateDirty();
        }
    }

    /** Given its components: whole, and its frames worked out where it is when it is next made. */
    private void rejoined() {
        setBroken(false, false);
        dropJoint();
        forgetFrames();
        joins++;
        markStateDirty();
    }

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        // "targets" after "broken": the first state a client has is marked heard when both are read
        builder.as(PhysicsConstraintComponent.class)
                .custom(
                        "broken",
                        ESStateField.NET,
                        PhysicsConstraintComponent::writeBroken,
                        PhysicsConstraintComponent::readBroken);
        builder.as(PhysicsConstraintComponent.class)
                .custom(
                        "targets",
                        ESStateField.NET,
                        PhysicsConstraintComponent::writeTargets,
                        PhysicsConstraintComponent::readTargetsThenHeard);
        builder.as(PhysicsConstraintComponent.class)
                .custom(
                        "saved",
                        ESStateField.SAVE,
                        PhysicsConstraintComponent::writeSaved,
                        PhysicsConstraintComponent::readSaved);
    }

    private void writeBroken(ESStateOut out) {
        out.bool(isBroken);
        out.bool(brokenByForce);
        out.varInt(joins);
    }

    /**
     * A client told: the server's joint broke — its own breaks with it — or was given its components again. Constraint
     * Broken only for one pulled apart, as on the server: Break Constraint says nothing.
     */
    private void readBroken(ESStateIn in) {
        boolean now = in.bool();
        boolean byForce = in.bool();
        int serverJoins = in.varInt();
        if (stateHeard && serverJoins != heardJoins) {
            // joined again there, its frames worked out where its bodies were: here too, where they are now — with
            // this side's own components, which ones a script gave the server's is not sent
            dropJoint();
            forgetFrames();
        }
        heardJoins = serverJoins;
        if (now && !isBroken) {
            dropJoint();
            isBroken = true;
            brokenByForce = byForce;
            if (byForce && stateHeard) {
                broken.broadcast(new ConstraintBroken(0));
            }
        } else if (!now && isBroken) {
            isBroken = false;
            brokenByForce = false;
        }
    }

    /** The drives' targets — what plasticity moves, and what a script sets — and how many times it stayed bent. */
    private void writeTargets(ESStateOut out) {
        out.varInt(plasticCount);
        Quaternionf turn = profile.orientationTarget;
        out.f32(turn.x);
        out.f32(turn.y);
        out.f32(turn.z);
        out.f32(turn.w);
        out.f32(profile.linearPositionTarget.x);
        out.f32(profile.linearPositionTarget.y);
        out.f32(profile.linearPositionTarget.z);
    }

    /** A client's joint takes the server's targets; Plastic Deformation when the server's stayed bent again. */
    private void readTargetsThenHeard(ESStateIn in) {
        int count = in.varInt();
        Quaternionf turn = new Quaternionf(in.f32(), in.f32(), in.f32(), in.f32());
        Vector3f at = new Vector3f(in.f32(), in.f32(), in.f32());
        boolean bent = count > plasticCount;
        plasticCount = count;
        boolean changed = false;
        if (turn.isFinite() && turn.lengthSquared() > 1e-6f && !turn.normalize().equals(profile.orientationTarget)) {
            profile.orientationTarget.set(turn);
            changed = true;
        }
        if (at.isFinite() && !at.equals(profile.linearPositionTarget)) {
            profile.linearPositionTarget.set(at);
            changed = true;
        }
        if (changed) {
            apply();
        }
        if (bent && stateHeard) {
            deformed.broadcast(new PlasticDeformation(0));
        }
        stateHeard = true;
    }

    private void writeSaved(ESStateOut out) {
        out.bool(isBroken);
        out.bool(brokenByForce);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(bytes)) {
            NbtIo.write(PhysicsAssetCodec.writeProfile(profile), data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] written = bytes.toByteArray();
        out.bytes(written, 0, written.length);
    }

    /**
     * Back from the entity's save: broken or not, and the profile as it ran — what a script set, where plasticity left
     * its targets. Once: a load whose every slot could not be read is read again every tick.
     */
    private void readSaved(ESStateIn in) {
        boolean wasBroken = in.bool();
        boolean byForce = in.bool();
        byte[] bytes = in.bytes();
        if (restored) {
            return;
        }
        restored = true;
        try (DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes))) {
            PhysicsAssetCodec.readProfile(NbtIo.read(data), profile);
        } catch (IOException | RuntimeException unreadable) {
            WarnOnce.warn(
                    "physics-constraint-saved",
                    "a physics constraint's saved settings could not be read; " + "it runs on its prefab's");
        }
        dropJoint();
        isBroken = wasBroken;
        brokenByForce = wasBroken && byForce;
        markStateDirty();
    }

    // ---- in the prefab: the profile's drives and limit springs are not fields the Inspector has ----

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
        held1 = null;
        held2 = null;
        arm = Float.NaN;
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

    /** How many times it stayed bent — on a client, the server's joint's count it was last told. */
    public int plasticDeformations() {
        return plasticCount;
    }

    /** The joint running now, or null: not made yet, or broken. */
    @Nullable
    public ConstraintJoint joint() {
        return joint != null && joint.isValid() ? joint : null;
    }

    // ---- from a script: Unreal's ----

    /**
     * Which two it holds together, in place of the two references: a rigid body, or a pose source and the bone whose
     * body it is; none for the world. Made again where it is now, broken or not. Component 1 is the child, Component 2
     * the parent.
     *
     * @param component1 the child: a rigid body or a pose source; none for the world
     * @param boneName1  the pose source's bone; ignored for a rigid body
     * @param component2 the parent: a rigid body or a pose source; none for the world
     * @param boneName2  the pose source's bone; ignored for a rigid body
     * @implNote Child and parent are Unreal's way round.
     */
    @ScriptCallable
    public void setConstrainedComponents(
            @Nullable ESComponent component1, String boneName1, @Nullable ESComponent component2, String boneName2) {
        given = true;
        given1 = component1;
        given2 = component2;
        givenBone1 = boneName1 == null ? "" : boneName1;
        givenBone2 = boneName2 == null ? "" : boneName2;
        rejoined();
    }

    /**
     * The frames worked out again where the component and the two are at the next tick — Unreal's
     * {@code SetConstrainedComponents} → {@code UpdateConstraintFrames}, even given the same two: a lid broken off and
     * joined again is not pulled back onto where it first was.
     */
    private void forgetFrames() {
        framedFor = null;
        frame1.forget();
        frame2.forget();
    }

    /**
     * What Get Constrained Components hands back: each end's component and bone; none for the world.
     *
     * @param component1 the child: a rigid body or a pose source; none for the world
     * @param boneName1  the pose source's bone; empty for a rigid body
     * @param component2 the parent: a rigid body or a pose source; none for the world
     * @param boneName2  the pose source's bone; empty for a rigid body
     */
    @ScriptStruct
    public record ConstrainedComponents(
            @ScriptProperty @Nullable ESComponent component1,
            @ScriptProperty String boneName1,
            @ScriptProperty @Nullable ESComponent component2,
            @ScriptProperty String boneName2) {}

    /** Which two it holds together: what a script gave it, or its references. */
    @ScriptCallable
    @ScriptPin(split = true)
    public ConstrainedComponents getConstrainedComponents() {
        if (given) {
            return new ConstrainedComponents(given1, givenBone1, given2, givenBone2);
        }
        return new ConstrainedComponents(resolve(component1), boneName1, resolve(component2), boneName2);
    }

    /** Lets the two go; no Constraint Broken for it. */
    @ScriptCallable
    public void breakConstraint() {
        dropJoint();
        setBroken(true, false);
    }

    /** Whether it broke, or was broken. */
    @ScriptCallable
    public boolean isBroken() {
        return isBroken;
    }

    /**
     * Whether the two bodies it holds pass through each other.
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
     * Whether the child may slide along the X axis of the parent's frame: free, within the limit, or not at all.
     *
     * @param motion free, limited or locked along X
     * @param limit  how far it may move when limited, blocks — one distance for X, Y and Z, so this sets theirs too
     */
    @ScriptCallable
    public void setLinearXLimit(JointMotion motion, float limit) {
        profile.linearXMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Whether the child may slide along the Y axis of the parent's frame: free, within the limit, or not at all.
     *
     * @param motion free, limited or locked along Y
     * @param limit  how far it may move when limited, blocks — one distance for X, Y and Z, so this sets theirs too
     */
    @ScriptCallable
    public void setLinearYLimit(JointMotion motion, float limit) {
        profile.linearYMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Whether the child may slide along the Z axis of the parent's frame: free, within the limit, or not at all.
     *
     * @param motion free, limited or locked along Z
     * @param limit  how far it may move when limited, blocks — one distance for X, Y and Z, so this sets theirs too
     */
    @ScriptCallable
    public void setLinearZLimit(JointMotion motion, float limit) {
        profile.linearZMotion = motion;
        profile.linearLimit = limit;
        apply();
    }

    /**
     * Whether the joint may swing about the parent frame's Z axis — its X axis moving toward Y: free, within the limit,
     * or not at all.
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
     * Whether the joint may swing about the parent frame's Y axis — its X axis moving toward Z: free, within the limit,
     * or not at all.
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
     * Whether the joint may turn about its X axis — a forearm turning about its length: free, within the limit, or not
     * at all.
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
     * Whether the joint breaks when pulled harder than a threshold, and the threshold.
     *
     * @param linearBreakable          it breaks when pulled hard enough
     * @param linearBreakThreshold     the force that breaks it, N
     */
    @ScriptCallable
    public void setLinearBreakable(boolean linearBreakable, float linearBreakThreshold) {
        profile.linearBreakable = linearBreakable;
        profile.linearBreakThreshold = linearBreakThreshold;
        apply();
    }

    /**
     * Whether the joint breaks when twisted harder than a threshold, and the threshold.
     *
     * @param angularBreakable      it breaks when twisted hard enough
     * @param angularBreakThreshold the torque that breaks it, N·m
     */
    @ScriptCallable
    public void setAngularBreakable(boolean angularBreakable, float angularBreakThreshold) {
        profile.angularBreakable = angularBreakable;
        profile.angularBreakThreshold = angularBreakThreshold;
        apply();
    }

    /**
     * Whether the joint can stay bent: bent further than the threshold from where the linear position drive pulls, the
     * drive pulls toward where it is.
     *
     * @param linearPlasticity          it can stay bent
     * @param linearPlasticityThreshold a share of how far the joint is from the child body's origin (else the parent's);
     *                                  above 1 too
     * @param plasticityType            whenever, or only when the child came nearer, or went further
     */
    @ScriptCallable
    public void setLinearPlasticity(
            boolean linearPlasticity,
            float linearPlasticityThreshold,
            ConstraintProfile.PlasticityType plasticityType) {
        profile.linearPlasticity = linearPlasticity;
        profile.linearPlasticityThreshold = Math.max(0, linearPlasticityThreshold);
        if (plasticityType != null) {
            profile.linearPlasticityType = plasticityType;
        }
    }

    /**
     * Whether the joint can stay turned: turned further than the threshold from where the angular position drive pulls,
     * the drive pulls toward where it is.
     *
     * @param angularPlasticity          it can stay bent
     * @param angularPlasticityThreshold degrees
     */
    @ScriptCallable
    public void setAngularPlasticity(boolean angularPlasticity, float angularPlasticityThreshold) {
        profile.angularPlasticity = angularPlasticity;
        profile.angularPlasticityThreshold = Math.max(0, angularPlasticityThreshold);
    }

    /**
     * The SLERP drive toward the orientation target, on or off: one spring along the shortest turn. It drives only
     * while the drive mode is SLERP.
     *
     * @param enableSLERP the drive pulls toward the target
     */
    @ScriptCallable
    public void setOrientationDriveSLERP(boolean enableSLERP) {
        // the drive mode left as it is: Unreal's switches only the drive (Set Angular Drive Mode picks the mode)
        profile.slerpDrive.positionDrive = enableSLERP;
        apply();
    }

    /**
     * The SLERP drive toward the angular velocity target, on or off. It drives only while the drive mode is SLERP.
     *
     * @param enableSLERP the drive pulls toward the angular velocity target
     */
    @ScriptCallable
    public void setAngularVelocityDriveSLERP(boolean enableSLERP) {
        profile.slerpDrive.velocityDrive = enableSLERP;
        apply();
    }

    /**
     * The twist and swing drives toward the orientation target, each on or off. They drive only while the drive mode is
     * Twist and Swing.
     *
     * @param enableTwistDrive the twist drive pulls toward the target
     * @param enableSwingDrive the swing drive pulls toward the target
     */
    @ScriptCallable
    public void setOrientationDriveTwistAndSwing(boolean enableTwistDrive, boolean enableSwingDrive) {
        profile.twistDrive.positionDrive = enableTwistDrive;
        profile.swingDrive.positionDrive = enableSwingDrive;
        apply();
    }

    /**
     * The twist and swing drives toward the angular velocity target, each on or off. They drive only while the drive
     * mode is Twist and Swing.
     *
     * @param enableTwistDrive the twist drive pulls toward the angular velocity target
     * @param enableSwingDrive the swing drive pulls toward the angular velocity target
     */
    @ScriptCallable
    public void setAngularVelocityDriveTwistAndSwing(boolean enableTwistDrive, boolean enableSwingDrive) {
        profile.twistDrive.velocityDrive = enableTwistDrive;
        profile.swingDrive.velocityDrive = enableSwingDrive;
        apply();
    }

    /**
     * Which angular drives drive: SLERP's one along the shortest turn (nothing while any angle is locked), or Twist and
     * Swing's two.
     *
     * @param driveMode SLERP, or Twist and Swing
     */
    @ScriptCallable
    public void setAngularDriveMode(AngularDriveMode driveMode) {
        if (driveMode != null) {
            profile.angularDriveMode = driveMode;
            apply();
        }
    }

    /**
     * How strong the angular drives are, on all three (twist, swing, SLERP); their stiffness and damping written as the
     * physics asset writes them: a Spring Setting.
     *
     * @param spring     how hard they pull and how they settle
     * @param forceLimit the most torque they use, N·m; 0 for no limit
     * @implNote Unreal's {@code SetAngularDriveParams}, with a Spring Setting rather than Unreal's two strengths.
     */
    @ScriptCallable
    public void setAngularDriveParams(SpringSetting spring, float forceLimit) {
        if (spring == null) {
            return;
        }
        for (DriveSettings drive : List.of(profile.twistDrive, profile.swingDrive, profile.slerpDrive)) {
            drive.spring.set(spring);
            drive.maxForce = Math.max(0, forceLimit);
        }
        apply();
    }

    /**
     * How strong the linear drives are, on all three axes; a spring, as Set Angular Drive Params takes.
     *
     * @param spring     how hard they pull and how they settle
     * @param forceLimit the most force they use, N; 0 for no limit
     */
    @ScriptCallable
    public void setLinearDriveParams(SpringSetting spring, float forceLimit) {
        if (spring == null) {
            return;
        }
        for (DriveSettings drive : List.of(profile.linearDriveX, profile.linearDriveY, profile.linearDriveZ)) {
            drive.spring.set(spring);
            drive.maxForce = Math.max(0, forceLimit);
        }
        apply();
    }

    /**
     * Whether the angular drives leave the bodies' inertia out: on, the drives move a light body and a heavy one alike;
     * off, the heavier follows more slowly. Their spring and damper numbers kept — the spring rewritten in frequency or
     * physical units to say so.
     *
     * @param accelerationMode leave the bodies' inertia out
     */
    @ScriptCallable
    public void setAngularDriveAccelerationMode(boolean accelerationMode) {
        for (DriveSettings drive : List.of(profile.twistDrive, profile.swingDrive, profile.slerpDrive)) {
            perUnitMass(drive, accelerationMode);
        }
        apply();
    }

    private void perUnitMass(DriveSettings drive, boolean accelerationMode) {
        if (!drive.spring.setPerUnitMass(accelerationMode)) {
            WarnOnce.warn(
                    "physics-constraint-acceleration-" + System.identityHashCode(this),
                    "a physics "
                            + "constraint's drive is a damper with no spring: it stays in physical units, its mass not left out");
        }
    }

    /**
     * Whether the linear drives leave the bodies' mass out — as Set Angular Drive Acceleration Mode, for the linear
     * drives.
     *
     * @param accelerationMode leave the bodies' mass out
     */
    @ScriptCallable
    public void setLinearDriveAccelerationMode(boolean accelerationMode) {
        for (DriveSettings drive : List.of(profile.linearDriveX, profile.linearDriveY, profile.linearDriveZ)) {
            perUnitMass(drive, accelerationMode);
        }
        apply();
    }

    /**
     * How the child (Component 1) is to be turned from the parent (Component 2), at the joint: what the angular drives
     * pull toward.
     *
     * @param posTarget pitch, yaw and roll, degrees
     */
    @ScriptCallable
    public void setAngularOrientationTarget(Vector3fc posTarget) {
        profile.orientationTarget
                .identity()
                .rotateY((float) Math.toRadians(posTarget.y()))
                .rotateX((float) Math.toRadians(posTarget.x()))
                .rotateZ((float) Math.toRadians(posTarget.z()));
        markStateDirty();
        apply();
    }

    /**
     * How fast the child is to turn from the parent: what the angular velocity drives aim for.
     *
     * @param velTarget revolutions a second about each axis
     */
    @ScriptCallable
    public void setAngularVelocityTarget(Vector3fc velTarget) {
        // Unreal's revolutions a second, the profile's degrees
        profile.angularVelocityTarget.set(velTarget).mul(360f);
        apply();
    }

    /**
     * Where the linear position drives pull the joint.
     *
     * @param posTarget where the child's end of the joint is to be from the parent's, in the parent's frame, blocks
     */
    @ScriptCallable
    public void setLinearPositionTarget(Vector3fc posTarget) {
        profile.linearPositionTarget.set(posTarget);
        markStateDirty();
        apply();
    }

    /**
     * The speed the linear velocity drives aim for.
     *
     * @param velTarget how fast the child's end is to move from the parent's, in the parent's frame, blocks a second
     */
    @ScriptCallable
    public void setLinearVelocityTarget(Vector3fc velTarget) {
        profile.linearVelocityTarget.set(velTarget);
        apply();
    }

    /**
     * The linear position drives — springs pulling toward the linear position target — each axis on or off.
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
     * The linear velocity drives — dampers pulling toward the linear velocity target — each axis on or off.
     *
     * @param enableDriveX along X
     * @param enableDriveY along Y
     * @param enableDriveZ along Z
     */
    @ScriptCallable
    public void setLinearVelocityDrive(boolean enableDriveX, boolean enableDriveY, boolean enableDriveZ) {
        profile.linearDriveX.velocityDrive = enableDriveX;
        profile.linearDriveY.velocityDrive = enableDriveY;
        profile.linearDriveZ.velocityDrive = enableDriveZ;
        apply();
    }

    /**
     * What Get Constraint Force hands back: the force and the torque, in the level.
     *
     * @param linearForce  the force, N
     * @param angularForce the torque, N·m
     */
    @ScriptStruct
    public record ConstraintForces(@ScriptProperty Vector3f linearForce, @ScriptProperty Vector3f angularForce) {}

    /**
     * How hard it pulls now: the force and the torque it holds the two with, in the level; zero with no joint.
     */
    @ScriptCallable
    @ScriptPin(split = true)
    public ConstraintForces getConstraintForce() {
        if (joint() == null) {
            return new ConstraintForces(new Vector3f(), new Vector3f());
        }
        return new ConstraintForces(joint.constraintForce(new Vector3f()), joint.constraintTorque(new Vector3f()));
    }

    /**
     * How far the child is turned about the twist axis from the parent, degrees — as the limits are written.
     *
     * @implNote Degrees as Unreal's component gives them: it turns its constraint instance's radians into degrees.
     */
    @ScriptCallable
    public float getCurrentTwist() {
        return (float) Math.toDegrees(currentAngle(0));
    }

    /** How far the child is turned about the joint's Z from the parent, degrees. */
    @ScriptCallable
    public float getCurrentSwing1() {
        return (float) Math.toDegrees(currentAngle(2));
    }

    /** How far the child is turned about the joint's Y from the parent, degrees. */
    @ScriptCallable
    public float getCurrentSwing2() {
        return (float) Math.toDegrees(currentAngle(1));
    }

    /**
     * Unreal's: the child's frame relative to the parent's ({@code GetConstraintBodiesRelativeTransform}), its turn about
     * one axis — {@code FQuat::GetTwistAngle}, so each angle on its own, not the limits' swing split. 0 with no joint.
     */
    private float currentAngle(int axis) {
        if (joint() == null) {
            return 0;
        }
        Quaternionf parent = joint.bodyA().rotation(new Quaternionf()).mul(joint.localRotationA(new Quaternionf()));
        Quaternionf child = joint.bodyB().rotation(new Quaternionf()).mul(joint.localRotationB(new Quaternionf()));
        Quaternionf relative = parent.conjugate().mul(child);
        float along = axis == 0 ? relative.x : axis == 1 ? relative.y : relative.z;
        double angle = 2 * Math.atan2(along, relative.w);
        // FMath::UnwindRadians: into -π..π
        while (angle > Math.PI) {
            angle -= 2 * Math.PI;
        }
        while (angle < -Math.PI) {
            angle += 2 * Math.PI;
        }
        return (float) angle;
    }

    /**
     * Where the joint is on one end: in that end's body's frame, or in the level for the world's. Held from then on,
     * until it is given other components.
     *
     * @param frame       Frame 1, Component 1's; or Frame 2, Component 2's
     * @param refPosition where, blocks
     * @param refRotation how it is turned: its X the twist axis
     */
    @ScriptCallable
    public void setConstraintReferenceFrame(ConstraintFrame frame, Vector3d refPosition, Quaternionfc refRotation) {
        setReference(frame, refPosition, refRotation);
    }

    /**
     * Where the joint is on one end, its turn kept: Set Constraint Reference Frame's place alone.
     *
     * @param frame       Frame 1, Component 1's; or Frame 2, Component 2's
     * @param refPosition where, blocks
     */
    @ScriptCallable
    public void setConstraintReferencePosition(ConstraintFrame frame, Vector3d refPosition) {
        setReference(frame, refPosition, null);
    }

    /**
     * How the joint is turned on one end, its place kept: Set Constraint Reference Frame's turn alone, written as two
     * axes.
     *
     * @param frame   Frame 1, Component 1's; or Frame 2, Component 2's
     * @param priAxis the frame's X: the twist axis
     * @param secAxis the frame's Y
     */
    @ScriptCallable
    public void setConstraintReferenceOrientation(ConstraintFrame frame, Vector3fc priAxis, Vector3fc secAxis) {
        Vector3f x = new Vector3f(priAxis);
        Vector3f y = new Vector3f(secAxis);
        Vector3f z = new Vector3f(x).cross(y);
        if (x.lengthSquared() < 1e-12f || z.lengthSquared() < 1e-12f) {
            return;
        }
        // Unreal's FTransform(Pri, Sec, Pri ^ Sec): the axes taken as given, made square
        x.normalize();
        z.normalize();
        y.set(z).cross(x);
        Quaternionf turn = new Quaternionf().setFromNormalized(new Matrix3f(x, y, z));
        setReference(frame, null, turn);
    }

    private void setReference(ConstraintFrame which, @Nullable Vector3d position, @Nullable Quaternionfc rotation) {
        if (which == null) {
            return;
        }
        boolean first = which == ConstraintFrame.FRAME1;
        EndFrame end = first ? frame1 : frame2;
        Object ends = endsNow();
        if (!ends.equals(framedFor)) {
            // the other end still comes from where the component is, as the frames are next worked out
            framedFor = ends;
            frame1.forget();
            frame2.forget();
        }
        if (position != null) {
            end.givenAt = new Vector3d(position);
        }
        if (rotation != null) {
            end.givenTurn = new Quaternionf(rotation).normalize();
        }
        if (!end.known) {
            // laid over the component's place as the frames are worked out
            return;
        }
        end.lay();
        // the running joint moved there now (Unreal's SetLocalPose)
        if (joint() != null) {
            Vector3d at = new Vector3d();
            Quaternionf turn = new Quaternionf();
            if (first) {
                local(end, joint.bodyB(), at, turn);
                joint.setLocalFrameB((float) at.x, (float) at.y, (float) at.z, turn);
            } else {
                local(end, joint.bodyA(), at, turn);
                joint.setLocalFrameA((float) at.x, (float) at.y, (float) at.z, turn);
            }
            joint.wakeBodies();
        }
    }

    /**
     * Whether a child pulled off a joint locked in place further than the profile's linear tolerance is put back on it
     * after each step.
     *
     * @param projectionEnabled put it back
     */
    @ScriptCallable
    public void setProjectionEnabled(boolean projectionEnabled) {
        profile.projection = projectionEnabled;
    }

    /**
     * How much of what is left of the joint's error after the solve the child is moved by each tick — linear, and past
     * a locked or limited angle — and how far off it is put back at once.
     *
     * @param projectionLinearAlpha      0 to 1; 0 by default — the joints are soft, and at 1 it takes back what
     *                                   contacts push
     * @param projectionAngularAlpha     0 to 1; 0 by default
     * @param projectionLinearTolerance  blocks: further than this off a joint locked in place, put back whole
     * @param projectionAngularTolerance degrees; kept, not used — an angle is never put back whole
     * @implNote Unreal's {@code SetProjectionParams}. Unreal's linear alpha defaults to 1, its angular to 0. The
     *           angular tolerance is unused because Chaos's joint solver does not teleport angles either.
     */
    @ScriptCallable
    public void setProjectionParams(
            float projectionLinearAlpha,
            float projectionAngularAlpha,
            float projectionLinearTolerance,
            float projectionAngularTolerance) {
        profile.projectionLinearAlpha = Math.max(0, Math.min(1, projectionLinearAlpha));
        profile.projectionAngularAlpha = Math.max(0, Math.min(1, projectionAngularAlpha));
        profile.projectionLinearTolerance = Math.max(0, projectionLinearTolerance);
        profile.projectionAngularTolerance = Math.max(0, projectionAngularTolerance);
    }

    /** Whether a child pulled too far off the joint is put back on it after each step (Set Projection Enabled). */
    @ScriptCallable
    public boolean isProjectionEnabled() {
        return profile.projection;
    }

    // ---- the Inspector: the profile's parts the annotation walk does not reach, laid out as the physics asset's ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        endRows(
                father,
                true,
                "es.physics_constraint.component1",
                "es.physics_constraint.component1.tips",
                "es.physics_constraint.bone1",
                "es.physics_constraint.bone1.tips");
        endRows(
                father,
                false,
                "es.physics_constraint.component2",
                "es.physics_constraint.component2.tips",
                "es.physics_constraint.bone2",
                "es.physics_constraint.bone2.tips");
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(limitGroup("swing", profile.swingLimitSettings));
        father.addConfigurator(limitGroup("twist", profile.twistLimitSettings));
        father.addConfigurator(limitGroup("linear", profile.linearLimitSettings));

        ConfiguratorGroup angular = new ConfiguratorGroup("es.physics.group.angular_motor", true);
        angular.addConfigurator(orientationTargetRow());
        angular.addConfigurator(driveGroup("slerp", profile.slerpDrive));
        angular.addConfigurator(driveGroup("twist", profile.twistDrive));
        angular.addConfigurator(driveGroup("swing", profile.swingDrive));
        father.addConfigurator(angular);

        ConfiguratorGroup linear = new ConfiguratorGroup("es.physics.group.linear_motor", true);
        linear.addConfigurator(driveGroup("linear_x", profile.linearDriveX));
        linear.addConfigurator(driveGroup("linear_y", profile.linearDriveY));
        linear.addConfigurator(driveGroup("linear_z", profile.linearDriveZ));
        father.addConfigurator(linear);
    }

    /**
     * An end's rows, Unreal's Component Name and Constraint Bone: the component, a rigid body or a pose source; under it,
     * only while it is a pose source, which of its physics asset's bodies. A component that is not one leaves no bone.
     */
    private void endRows(
            ConfiguratorGroup father,
            boolean first,
            String componentName,
            String componentTips,
            String boneName,
            String boneTips) {
        Configurator component = InspectorFields.componentRef(
                componentName,
                ENDS,
                () -> first ? component1 : component2,
                picked -> {
                    String bone = picked instanceof PoseSourceComponent ? (first ? boneName1 : boneName2) : "";
                    if (first) {
                        component1 = new ESComponentRef(picked);
                        boneName1 = bone;
                    } else {
                        component2 = new ESComponentRef(picked);
                        boneName2 = bone;
                    }
                },
                () -> owner() == null ? null : owner().root());
        component.setTips(componentTips);
        PoseSourceComponent source = poseSourceAt(first);
        var bone = new SelectorConfigurator<>(
                boneName,
                () -> first ? boneName1 : boneName2,
                name -> {
                    if (first) {
                        boneName1 = name == null ? "" : name;
                    } else {
                        boneName2 = name == null ? "" : name;
                    }
                },
                "",
                true,
                bonesOf(source),
                name -> name.isEmpty() ? "es.physics_constraint.bone.root" : name);
        bone.setTips(boneTips);
        bone.setId(first ? "es_physics_constraint_bone1" : "es_physics_constraint_bone2");
        bone.setDisplay(source != null);
        Object[] listed = {source == null ? null : List.of(source, source.physicsAssetRef())};
        // the component row's tick, not the bone row's: a hidden element is not ticked, so it would never come back
        component.addEventListener(UIEvents.TICK, e -> {
            PoseSourceComponent now = poseSourceAt(first);
            bone.setDisplay(now != null);
            Object key = now == null ? null : List.of(now, now.physicsAssetRef());
            if (!Objects.equals(key, listed[0])) {
                listed[0] = key;
                bone.selector.setCandidates(bonesOf(now));
            }
        });
        father.addConfigurators(component, bone);
    }

    @Nullable
    private PoseSourceComponent poseSourceAt(boolean first) {
        return resolve(first ? component1 : component2) instanceof PoseSourceComponent source ? source : null;
    }

    /** The bones a pose source's physics asset has a body for, its root body (none) first. */
    private List<String> bonesOf(@Nullable PoseSourceComponent source) {
        List<String> bones = new ArrayList<>();
        bones.add("");
        PhysicsAsset asset = source == null || source.physicsAssetRef().isEmpty()
                ? null
                : assets().get(
                                ESAssetKinds.PHYSICS_ASSET,
                                source.physicsAssetRef().ref());
        if (asset != null) {
            for (PhysicsBody body : asset.bodies) {
                if (!bones.contains(body.bone)) {
                    bones.add(body.bone);
                }
            }
        }
        return bones;
    }

    private static ConfiguratorGroup limitGroup(String which, LimitSettings limit) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.physics.group." + which + "_limit_softness", true);
        group.setId("es_physics_constraint_" + which + "_limit");
        ConfiguratorParser.createConfigurators(group, limit);
        springRows(group, limit.spring);
        return group;
    }

    private static ConfiguratorGroup driveGroup(String which, DriveSettings drive) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.physics.group." + which + "_drive", true);
        group.setId("es_physics_constraint_" + which + "_drive");
        ConfiguratorParser.createConfigurators(group, drive);
        springRows(group, drive.spring);
        return group;
    }

    /** A spring as the physics asset writes one (doc 56 §17.2): Hz and a damping ratio, or in physical units. */
    private static void springRows(ConfiguratorGroup group, SpringSetting spring) {
        var mode = new ConfiguratorSelectorConfigurator<>(
                "es.physics.spring.mode",
                () -> spring.mode,
                chosen -> spring.mode = chosen,
                SpringSetting.Mode.FREQUENCY,
                true,
                List.of(SpringSetting.Mode.values()),
                EnumAccessor::getEnumDisplayKey,
                (chosen, rows) -> {
                    if (chosen == SpringSetting.Mode.FREQUENCY) {
                        rows.addConfigurator(
                                number("frequency", () -> spring.frequency, v -> spring.frequency = v, 100, 0.1f));
                        rows.addConfigurator(number(
                                "damping_ratio", () -> spring.dampingRatio, v -> spring.dampingRatio = v, 10, 0.05f));
                    } else {
                        rows.addConfigurator(
                                number("stiffness", () -> spring.stiffness, v -> spring.stiffness = v, 10000000, 1));
                        rows.addConfigurator(
                                number("damping", () -> spring.damping, v -> spring.damping = v, 1000000, 0.1f));
                    }
                });
        mode.setTips("es.physics.spring.mode.tips");
        group.addConfigurator(mode);
    }

    private static NumberConfigurator number(
            String name, Supplier<Float> get, Consumer<Float> set, float max, float wheel) {
        String key = "es.physics.spring." + name;
        NumberConfigurator row = new NumberConfigurator(
                key, get::get, value -> set.accept(Math.max(0, Math.min(max, value.floatValue()))), 0f, true);
        row.setRange(0f, max).setWheel(wheel);
        row.setTips(key + ".tips");
        return row;
    }

    /** The orientation target as the physics asset's editor shows it: X, Y, Z degrees. */
    private Configurator orientationTargetRow() {
        @SuppressWarnings("unchecked")
        var accessor = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        Configurator row = accessor.create(
                "es.physics.constraint.orientation_target",
                () -> {
                    Vector3f radians = profile.orientationTarget.getEulerAnglesXYZ(new Vector3f());
                    return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y), (float)
                            Math.toDegrees(radians.z));
                },
                degrees -> profile.orientationTarget
                        .identity()
                        .rotateXYZ((float) Math.toRadians(degrees.x), (float) Math.toRadians(degrees.y), (float)
                                Math.toRadians(degrees.z)),
                true,
                null,
                null);
        row.setTips("es.physics.constraint.orientation_target.tips");
        return row;
    }

    /** The running joint to what {@link #profile} says now, its bodies woken. */
    private void apply() {
        if (joint() == null) {
            return;
        }
        ConstraintJointSettings settings = new ConstraintJointSettings();
        PhysicsAssetInstance.toJoint(safe(profile), settings, linearScale());
        try {
            joint.setSettings(settings);
            joint.setCollideConnected(!profile.disableCollision);
            joint.setForceThreshold(threshold(profile.linearBreakable, profile.linearBreakThreshold));
            joint.setTorqueThreshold(threshold(profile.angularBreakable, profile.angularBreakThreshold));
            joint.wakeBodies();
        } catch (RuntimeException refused) {
            WarnOnce.warn(
                    "physics-constraint-settings-" + System.identityHashCode(this),
                    "a physics constraint's settings were refused: {}",
                    refused.getMessage());
        }
    }
}
