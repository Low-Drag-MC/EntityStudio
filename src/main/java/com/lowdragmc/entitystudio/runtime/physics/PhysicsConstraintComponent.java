package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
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
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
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
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.List;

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

    @Configurable(name = "es.physics_constraint.component1", tips = "es.physics_constraint.component1.tips")
    @ESComponentRefType(RigidBodyComponent.class)
    private ESComponentRef component1 = new ESComponentRef();

    @Configurable(name = "es.physics_constraint.component2", tips = "es.physics_constraint.component2.tips")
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
                org.joml.Quaterniond rotation = givenTurn != null ? new org.joml.Quaterniond(givenTurn)
                        : inLevel.getNormalizedRotation(new org.joml.Quaterniond());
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
        component1 = new ESComponentRef(first);
        component2 = new ESComponentRef(second);
        // the references again, not what a script gave it last, and whole again
        given = false;
        setBroken(false);
        dropJoint();
        forgetFrames();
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
        if (joint != null && joint.isValid() && held1 == a && held2 == b) {
            return;
        }
        make(level, a, b);
    }

    /**
     * The joint made between {@code a}, Component 1's body, and {@code b}, Component 2's — null for the world. ⚠️ Unreal's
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
        Body child = a != null ? a : ground(frame);
        Body parent = b != null ? b : ground(frame);
        ConstraintJointDef def = new ConstraintJointDef().bodies(parent, child)
                .collideConnected(!profile.disableCollision);
        // made again — a body made again, a client's copy sent anew — it holds them as it first did, not as they
        // happen to lie now (review M1)
        Object ends = endsNow();
        if (!ends.equals(framedFor)) {
            framedFor = ends;
            frame1.forget();
            frame2.forget();
        }
        place(frame1, a, frame);
        place(frame2, b, frame);
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        local(frame2, parent, at, turn);
        def.localFrameA((float) at.x, (float) at.y, (float) at.z, turn);
        local(frame1, child, at, turn);
        def.localFrameB((float) at.x, (float) at.y, (float) at.z, turn);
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
        held1 = a;
        held2 = b;
    }

    /** An end's frame worked out where it is not known: where this component is now — in the level for the world's. */
    private static void place(EndFrame end, @Nullable Body body, Matrix4d frame) {
        if (end.known) {
            return;
        }
        if (body == null) {
            end.inLevel = new Matrix4d(frame);
        } else {
            end.at.set(frameIn(body, frame, end.turn));
        }
        end.lay();
        end.known = true;
    }

    /** An end's frame in {@code body}'s, as the joint takes it: a world end's made relative to the world's body. */
    private static void local(EndFrame end, Body body, Vector3d at, Quaternionf turn) {
        if (end.inLevel != null) {
            at.set(frameIn(body, end.inLevel, turn));
        } else {
            at.set(end.at);
            turn.set(end.turn);
        }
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
        if (joint.isValid()) {
            PhysicsAssetInstance.project(joint, profile);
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
        held1 = null;
        held2 = null;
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
     * Component 1 is the child, Component 2 the parent (Unreal's).
     *
     * @param component1 the child: a rigid body or a pose source; none for the world
     * @param boneName1  the pose source's bone; ignored for a rigid body
     * @param component2 the parent: a rigid body or a pose source; none for the world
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
        forgetFrames();
    }

    /**
     * The frames worked out again where the component and the two are when the joint is next made — Unreal's
     * {@code SetConstrainedComponents} → {@code UpdateConstraintFrames}, even given the same two (review: a lid broken off
     * and joined again was pulled back onto where it first was).
     */
    private void forgetFrames() {
        framedFor = null;
        frame1.forget();
        frame2.forget();
    }

    /**
     * What {@link #getConstrainedComponents} hands back: each end's component and bone; none for the world.
     *
     * @param component1 the child: a rigid body or a pose source; none for the world
     * @param boneName1  the pose source's bone; empty for a rigid body
     * @param component2 the parent: a rigid body or a pose source; none for the world
     * @param boneName2  the pose source's bone; empty for a rigid body
     */
    @ScriptStruct
    public record ConstrainedComponents(@ScriptProperty @Nullable ESComponent component1, @ScriptProperty String boneName1,
                                        @ScriptProperty @Nullable ESComponent component2, @ScriptProperty String boneName2) {
    }

    /** Which two it holds together — Unreal's {@code GetConstrainedComponents}: what a script gave it, or its references. */
    @ScriptCallable
    @ScriptPin(split = true)
    public ConstrainedComponents getConstrainedComponents() {
        if (given) {
            return new ConstrainedComponents(given1, givenBone1, given2, givenBone2);
        }
        return new ConstrainedComponents(resolve(component1), "", resolve(component2), "");
    }

    /** Lets the two go — Unreal's {@code BreakConstraint}; no Constraint Broken for it. */
    @ScriptCallable
    public void breakConstraint() {
        dropJoint();
        setBroken(true);
    }

    /** Whether it broke, or was broken — Unreal's {@code IsBroken}. */
    @ScriptCallable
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
        // the drive mode left as it is: Unreal's switches only the drive (Set Angular Drive Mode picks the mode)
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
        profile.slerpDrive.velocityDrive = enableSLERP;
        apply();
    }

    /**
     * Unreal's {@code SetOrientationDriveTwistAndSwing}: the twist and swing drives toward the orientation target, each
     * on or off. They drive only while the drive mode is Twist and Swing.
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
     * Unreal's {@code SetAngularVelocityDriveTwistAndSwing}.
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
     * Which angular drives drive — Unreal's {@code SetAngularDriveMode}: SLERP's one along the shortest turn (nothing while
     * any angle is locked), or Twist and Swing's two.
     *
     * @param driveMode SLERP, or Twist and Swing
     */
    @ScriptCallable
    public void setAngularDriveMode(com.lowdragmc.entitystudio.core.physics.AngularDriveMode driveMode) {
        if (driveMode != null) {
            profile.angularDriveMode = driveMode;
            apply();
        }
    }

    /**
     * How strong the angular drives are — Unreal's {@code SetAngularDriveParams}, on its three (twist, swing, SLERP); its
     * stiffness and damping written as the physics asset writes them: a spring, as the pose source's motors take theirs.
     *
     * @param spring     how hard they pull and how they settle
     * @param forceLimit the most torque they use, N·m; 0 for no limit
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
     * How strong the linear drives are — Unreal's {@code SetLinearDriveParams}, on all three axes; a spring, as
     * {@link #setAngularDriveParams}.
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
     * Unreal's {@code SetAngularDriveAccelerationMode}: on, the drives move a light body and a heavy one alike; off, the
     * heavier follows more slowly. Their spring and damper numbers kept — the spring rewritten in frequency or physical
     * units to say so.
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
            WarnOnce.warn("physics-constraint-acceleration-" + System.identityHashCode(this), "[es] a physics "
                    + "constraint's drive is a damper with no spring: it stays in physical units, its mass not left out");
        }
    }

    /**
     * Unreal's {@code SetLinearDriveAccelerationMode}, as {@link #setAngularDriveAccelerationMode} for the linear drives.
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
     * @param posTarget where the child's end of the joint is to be from the parent's, in the parent's frame, blocks
     */
    @ScriptCallable
    public void setLinearPositionTarget(Vector3fc posTarget) {
        profile.linearPositionTarget.set(posTarget);
        apply();
    }

    /**
     * Unreal's {@code SetLinearVelocityTarget}.
     *
     * @param velTarget how fast the child's end is to move from the parent's, in the parent's frame, blocks a second
     */
    @ScriptCallable
    public void setLinearVelocityTarget(Vector3fc velTarget) {
        profile.linearVelocityTarget.set(velTarget);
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
     * Unreal's {@code SetLinearVelocityDrive}.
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
     * What {@link #getConstraintForce} hands back: the force and the torque, in the level.
     *
     * @param linearForce  the force, N
     * @param angularForce the torque, N·m
     */
    @ScriptStruct
    public record ConstraintForces(@ScriptProperty Vector3f linearForce, @ScriptProperty Vector3f angularForce) {
    }

    /**
     * How hard it pulls now — Unreal's {@code GetConstraintForce}: the force and the torque it holds the two with, in the
     * level; zero with no joint.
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
     * Unreal's {@code GetCurrentTwist}: how far the child is turned about the twist axis from the parent, degrees — as the
     * limits are written (Unreal's component turns its instance's radians into degrees).
     */
    @ScriptCallable
    public float getCurrentTwist() {
        return (float) Math.toDegrees(currentAngle(0));
    }

    /** Unreal's {@code GetCurrentSwing1}: about the joint's Z, degrees. */
    @ScriptCallable
    public float getCurrentSwing1() {
        return (float) Math.toDegrees(currentAngle(2));
    }

    /** Unreal's {@code GetCurrentSwing2}: about the joint's Y, degrees. */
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
     * Where the joint is on one end — Unreal's {@code SetConstraintReferenceFrame}: in that end's body's frame, or in the
     * level for the world's. Held from then on, until it is given other components.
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
     * Unreal's {@code SetConstraintReferencePosition}: {@link #setConstraintReferenceFrame}'s place alone, its turn kept.
     *
     * @param frame       Frame 1, Component 1's; or Frame 2, Component 2's
     * @param refPosition where, blocks
     */
    @ScriptCallable
    public void setConstraintReferencePosition(ConstraintFrame frame, Vector3d refPosition) {
        setReference(frame, refPosition, null);
    }

    /**
     * Unreal's {@code SetConstraintReferenceOrientation}: {@link #setConstraintReferenceFrame}'s turn alone, its place
     * kept — written as two axes.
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
        Quaternionf turn = new Quaternionf().setFromNormalized(new org.joml.Matrix3f(x, y, z));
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
            // the other end still comes from where the component is, when the joint is made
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
            // laid over the component's place when the joint is made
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
     * Unreal's {@code SetProjectionEnabled}: a child pulled off a joint locked in place further than the profile's linear
     * tolerance is put back on it after each step.
     *
     * @param projectionEnabled put it back
     */
    @ScriptCallable
    public void setProjectionEnabled(boolean projectionEnabled) {
        profile.projection = projectionEnabled;
    }

    /** Unreal's {@code IsProjectionEnabled}. */
    @ScriptCallable
    public boolean isProjectionEnabled() {
        return profile.projection;
    }

    // ---- the Inspector: the profile's parts the annotation walk does not reach, laid out as the physics asset's ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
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
        var mode = new ConfiguratorSelectorConfigurator<>("es.physics.spring.mode", () -> spring.mode,
                chosen -> spring.mode = chosen, SpringSetting.Mode.FREQUENCY, true,
                List.of(SpringSetting.Mode.values()), EnumAccessor::getEnumDisplayKey, (chosen, rows) -> {
            if (chosen == SpringSetting.Mode.FREQUENCY) {
                rows.addConfigurator(number("frequency", () -> spring.frequency, v -> spring.frequency = v, 100, 0.1f));
                rows.addConfigurator(number("damping_ratio", () -> spring.dampingRatio, v -> spring.dampingRatio = v,
                        10, 0.05f));
            } else {
                rows.addConfigurator(number("stiffness", () -> spring.stiffness, v -> spring.stiffness = v, 10000000,
                        1));
                rows.addConfigurator(number("damping", () -> spring.damping, v -> spring.damping = v, 1000000, 0.1f));
            }
        });
        mode.setTips("es.physics.spring.mode.tips");
        group.addConfigurator(mode);
    }

    private static NumberConfigurator number(String name, java.util.function.Supplier<Float> get,
                                             java.util.function.Consumer<Float> set, float max, float wheel) {
        String key = "es.physics.spring." + name;
        NumberConfigurator row = new NumberConfigurator(key, get::get,
                value -> set.accept(Math.max(0, Math.min(max, value.floatValue()))), 0f, true);
        row.setRange(0f, max).setWheel(wheel);
        row.setTips(key + ".tips");
        return row;
    }

    /** The orientation target as the physics asset's editor shows it: X, Y, Z degrees. */
    private Configurator orientationTargetRow() {
        @SuppressWarnings("unchecked")
        var accessor = (IConfiguratorAccessor<Vector3f>) ConfiguratorAccessors.findByType(Vector3f.class);
        Configurator row = accessor.create("es.physics.constraint.orientation_target", () -> {
            Vector3f radians = profile.orientationTarget.getEulerAnglesXYZ(new Vector3f());
            return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y),
                    (float) Math.toDegrees(radians.z));
        }, degrees -> profile.orientationTarget.identity().rotateXYZ((float) Math.toRadians(degrees.x),
                (float) Math.toRadians(degrees.y), (float) Math.toRadians(degrees.z)), true, null, null);
        row.setTips("es.physics.constraint.orientation_target.tips");
        return row;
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
