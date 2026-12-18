package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.collision.PhysicsCategories;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsWake;
import com.lowdragmc.entitystudio.runtime.physics.RadialPushes;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.entity.StepUpOn;
import com.lowdragmc.minebox3d.physics.AngularDriveMode;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintDrive;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.ConstraintMotion;
import com.lowdragmc.minebox3d.physics.MassData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The physics half of a pose source — UE's skeletal mesh component's (doc 56 §7.1, §17.13): its physics asset made real
 * in a scene, which bodies simulate and how much of each the pose takes, the bodies that do not simulate moved to the
 * animation before each tick, and the ones that do blended back into the pose as a fixed step after the animation — UE's
 * {@code PerformBlendPhysicsBones}, not something another component hooks in (the user's ruling, doc 56 §12.1). The names
 * are UE's; a bone named null is the root body, as UE's {@code NAME_None} is. On the scene's thread.
 */
public final class PoseSourcePhysics implements PhysicsScene.Participant {

    /** UE's {@code EKinematicBonesUpdateToPhysics} */
    public enum KinematicBonesUpdate {
        /** The bodies that do not simulate follow the animation (UE's default) */
        SKIP_SIMULATING_BONES,
        /** None follows it: they stay where they are */
        SKIP_ALL_BONES
    }

    /** What a pose source answers: its rig, the animation's pose, the pose drawn and where it is. */
    public interface Host {

        @Nullable
        Skeleton poseSkeleton();

        /** The pose as the animation left it, each joint local to its parent; null before one is made. */
        @Nullable
        LocalPose animationPose();

        /** The pose drawn, in model space: what the blend writes. */
        @Nullable
        ModelPose modelPose();

        /**
         * Where model space is in the world, {@code partialTicks} between the last two ticks — 1 for the last tick's place,
         * what a tick's work asks; what a frame draws asks the frame's. In the world, not in the tree's frame: a tree
         * on an entity is posed relative to it.
         */
        void modelToWorld(Matrix4d dest, float partialTicks);

        /**
         * A joint broke by itself, pulled past its threshold — UE's {@code OnConstraintBroken}: the asset's constraint
         * index, and its joint name. After the tick's steps, on the scene's thread. Not for one broken on purpose.
         */
        default void constraintBroken(int constraintIndex, String jointName) {}

        /** A joint's plasticity moved its drive's target — UE's {@code OnPlasticDeformation}; after the tick's steps. */
        default void plasticDeformation(int constraintIndex, String jointName) {}

        /** Where the bodies' waking and sleeping is told ({@link PhysicsWake}); null for nowhere. */
        @Nullable
        default PhysicsWake.Watch wakeWatch() {
            return null;
        }

        /** The entity these bodies are the body of — never met by them (doc 56 §20.9) — or null, as in an editor. */
        @Nullable
        default Entity hostEntity() {
            return null;
        }
    }

    /** How far (blocks) the source may get from the world pulls' anchor before it is moved along */
    private static final double REANCHOR = 64;
    /** Further than this (blocks) between two ticks is a teleport, not a move (as the Rigid Body node's) */
    private static final double TELEPORT = 8;
    /** A target that moves less than this (squared speed, or a turn's cosine off 1) leaves a sleeping body asleep */
    private static final float MOVED = 1e-6f;

    /** A force for the next tick; a torque's amount turns, about the world's axes */
    private record Push(int body, Vector3f amount, @Nullable Vector3d at, boolean torque) {}

    /**
     * A body pulled toward where the animation has it (UE's physical animation, doc 56 §7.2), by a drive joint of its own —
     * one owner's: two owners on one body are two joints, both pulling, as two UE components' constraints are
     */
    private static final class Pull {
        final Object owner;
        final int body;
        final PhysicalAnimationSettings data;
        /** UE's {@code StrengthMultiplyer}, the owner's */
        final float strength;

        final ConstraintJoint joint;
        /** The body above it the pull is relative to (local); -1 for the world */
        final int above;
        /** Last tick's target, for how fast the target moves */
        final Vector3d lastAt = new Vector3d();

        final Quaternionf lastTurn = new Quaternionf();
        boolean aimed;

        Pull(Object owner, int body, PhysicalAnimationSettings data, float strength, ConstraintJoint joint, int above) {
            this.owner = owner;
            this.body = body;
            this.data = data;
            this.strength = strength;
            this.joint = joint;
            this.above = above;
        }
    }

    private final Host host;

    @Nullable
    private PhysicsScene scene;

    @Nullable
    private PhysicsAsset asset;

    private Function<String, PhysicalMaterial> materials = ref -> null;
    /** UE's component {@code BodyInstance.bSimulatePhysics}: whether its Default bodies simulate */
    private boolean simulatePhysics;
    /** UE's {@code bBlendPhysics}: a simulating body is taken whole, whatever its weight */
    private boolean blendPhysics;

    private KinematicBonesUpdate kinematicBonesUpdate = KinematicBonesUpdate.SKIP_SIMULATING_BONES;

    @Nullable
    private String constraintProfile;

    @Nullable
    private PhysicsAssetInstance instance;

    @Nullable
    private Skeleton builtOn;
    /** By body: how much of it the pose takes (UE's {@code PhysicsBlendWeight}) */
    private float[] blendWeights = new float[0];
    /** By joint: its body, -1 for none */
    private int[] bodyOfJoint = new int[0];
    /** The animation's pose in model space, what the bodies that follow it go to */
    @Nullable
    private ModelPose animation;
    /** Forces asked for, paid as impulses at the next tick's start (a force lasts a tick, as UE's lasts a frame) */
    private final List<Push> forces = new ArrayList<>();
    /** The pulls on the bodies as made: gone with them, put on again by their owners when the bodies are made again */
    private final List<Pull> pulls = new ArrayList<>();
    /** UE's {@code OnSkelMeshPhysicsCreated}: told each time the bodies are made */
    private final List<Runnable> onPhysicsCreated = new ArrayList<>();
    /** What a world-mode pull is anchored to: a static body where the source was when the first pull was made */
    @Nullable
    private Body anchor;

    private final Vector3d anchorAt = new Vector3d();
    /** UE's {@code bUpdateJointsFromAnimation}: joints with an angular position drive aim at the animation's angle */
    private boolean updateJointsFromAnimation;
    /** By joint, the turn last aimed at, so a new one can wake its bodies */
    private float[] jointAims = new float[0];
    /** Where the source was at the last tick, to tell a teleport by; unknown till a tick has seen it */
    private final Matrix4d lastPlace = new Matrix4d();

    private boolean placeKnown;
    /** UE's component {@code BodyInstance.bEnableGravity}: off, no body falls; kept while the bodies are made again */
    private boolean gravityEnabled = true;
    /** UE's {@code PhysMaterialOverride}, kept while the bodies are made again */
    @Nullable
    private PhysicalMaterial materialOverride;
    /**
     * What the bodies in the level are and bump into, as the physics has them — the pose source's collision profile
     * (doc 56 §21.7 #5); UE's {@code Ragdoll} to begin with: entities walk through them
     */
    private long collisionCategory = PhysicsCategories.PHYSICS_BODY;

    private long collisionMask = PhysicsCategories.mask(ragdollResponses());
    /** Whether entities step up onto the bodies — the pose source's answer, its owner's by default */
    private StepUpOn stepUpOn = StepUpOn.OWNER;

    private final Matrix4d modelToWorld = new Matrix4d();
    private final Matrix4d worldToModel = new Matrix4d();
    private final Matrix4f worldToModelF = new Matrix4f();
    private final Matrix4f parentInverse = new Matrix4f();
    private final Vector3d bodyAt = new Vector3d();
    private final Quaternionf bodyTurn = new Quaternionf();
    private final Quaternionf toModel = new Quaternionf();
    private final Quaternionf turn = new Quaternionf();
    private final Quaternionf parentTurn = new Quaternionf();
    private final Quaternionf modelTurn = new Quaternionf();
    private final Vector3f at = new Vector3f();
    private final Vector3f physicsAt = new Vector3f();
    private final Vector3f scale = new Vector3f();
    private final Vector3f boneScale = new Vector3f();
    /** By joint, where the physics has it in model space this blend (UE's {@code WorldBoneTMs}), and whether it is worked out */
    private Matrix4f[] places = new Matrix4f[0];

    private boolean[] placed = new boolean[0];
    /** By joint, where the animation alone has it in model space this blend — a switched-off body's bone, as UE leaves it */
    private Matrix4f[] animationPlaces = new Matrix4f[0];

    private boolean[] animationPlaced = new boolean[0];
    private final Vector3f placeAt = new Vector3f();
    private final Quaternionf placeTurn = new Quaternionf();
    private final Vector3f placeScale = new Vector3f();

    public PoseSourcePhysics(Host host) {
        this.host = host;
    }

    // ---- what it runs in and on ------------------------------------------------------------------------------------

    /** The scene its bodies are made in; null takes them out. */
    public void setScene(@Nullable PhysicsScene scene) {
        if (scene != this.scene) {
            term();
            this.scene = scene;
        }
    }

    @Nullable
    public PhysicsScene scene() {
        return scene;
    }

    /** UE's mesh / component physics asset; changing it makes the bodies again. */
    public void setPhysicsAsset(@Nullable PhysicsAsset asset) {
        if (asset != this.asset) {
            term();
            this.asset = asset;
        }
    }

    @Nullable
    public PhysicsAsset physicsAsset() {
        return asset;
    }

    public void setMaterials(Function<String, PhysicalMaterial> materials) {
        this.materials = materials;
    }

    /** What its physical material references are looked up by — its owner's, the editor's as they are edited. */
    public Function<String, PhysicalMaterial> materials() {
        return materials;
    }

    public KinematicBonesUpdate kinematicBonesUpdate() {
        return kinematicBonesUpdate;
    }

    public void setKinematicBonesUpdate(KinematicBonesUpdate update) {
        kinematicBonesUpdate = update;
    }

    /** The bodies as made, or null while there are none (no scene, asset, rig or pose yet). */
    @Nullable
    public PhysicsAssetInstance instance() {
        return instance;
    }

    /** UE's {@code TermArticulated}: the bodies gone; the next call that needs them makes them again, at the pose then. */
    public void term() {
        if (instance != null) {
            if (scene != null) {
                scene.remove(this);
            }
            for (Pull pull : pulls) {
                if (pull.joint.isValid()) {
                    pull.joint.destroy(false);
                }
            }
            if (anchor != null && anchor.isValid()) {
                anchor.destroy();
            }
            instance.close();
            instance = null;
        }
        pulls.clear();
        anchor = null;
        jointAims = new float[0];
        builtOn = null;
        animation = null;
        forces.clear();
        placeKnown = false;
        madeMoving = null;
    }

    /** Its level unloaded: the bodies went with it, and the next call that needs them asks for a scene again. */
    @Override
    public void sceneClosed() {
        term();
        scene = null;
    }

    /**
     * The asset was edited while the bodies run: they are brought up to it where they are, or — a body or joint came, went
     * or moved — made again at the pose drawn, from where they had got to.
     */
    public void refresh() {
        if (instance != null && !instance.refresh()) {
            term();
        }
    }

    /** The bodies, made now at the pose drawn if they are not yet and can be; null when they cannot. */
    @Nullable
    private PhysicsAssetInstance bodies() {
        Skeleton skeleton = host.poseSkeleton();
        if (instance != null && builtOn != skeleton) {
            term();
        }
        if (instance != null) {
            noticeDestroyed(instance);
        }
        ModelPose pose = host.modelPose();
        if (instance != null
                || scene == null
                || asset == null
                || skeleton == null
                || pose == null
                || pose.size() != skeleton.jointCount()) {
            return instance;
        }
        PhysicsAssetInstance.Settings settings = new PhysicsAssetInstance.Settings();
        settings.simulate = simulatePhysics;
        settings.constraintProfile = constraintProfile;
        settings.materials = materials;
        settings.category = collisionCategory;
        settings.mask = collisionMask;
        settings.stepUpOn = stepUpOn;
        settings.hostEntity = host.hostEntity();
        // at the pose drawn: where the frame drew it
        host.modelToWorld(modelToWorld, scene.partialTick());
        instance = PhysicsAssetInstance.create(scene.world(), asset, skeleton, pose, modelToWorld, settings);
        madeMoving = speedOf(settings.hostEntity);
        for (int i = 0; i < instance.bodyCount(); i++) {
            if (instance.isSimulating(i)) {
                carryMomentum(instance, i);
            }
        }
        builtOn = skeleton;
        blendWeights = new float[instance.bodyCount()];
        for (int i = 0; i < blendWeights.length; i++) {
            blendWeights[i] = instance.isSimulating(i) ? 1 : 0;
        }
        bodyOfJoint = new int[skeleton.jointCount()];
        Arrays.fill(bodyOfJoint, -1);
        for (int i = 0; i < instance.bodyCount(); i++) {
            bodyOfJoint[instance.boneOf(i)] = i;
            if (!gravityEnabled) {
                gravity(instance, i, false);
            }
        }
        if (materialOverride != null) {
            instance.setMaterialOverride(materialOverride);
        }
        scene.add(this);
        // told last: a listener asks for the bodies again (to pull them), and must find them made
        for (Runnable created : List.copyOf(onPhysicsCreated)) {
            created.run();
        }
        return instance;
    }

    /** Blocks a tick an entity may have moved and still be read as moving rather than put somewhere */
    private static final double TELEPORTED = 2;

    /**
     * The entity's speed when the bodies were made, until their first tick; null for none, standing or teleporting. Bodies
     * made simulating, or switched to it before they have moved, take it: in UE they are there from the start, following
     * the animation with the speed reaching it gives them, and keep it when they start simulating. Made only now, at rest,
     * a mob killed while running dropped where it stood — whichever call turned them on (Set Simulate Physics, Set All
     * Bodies Simulate Physics). The whole entity's speed, not each bone's: what was carried, not how the limbs swung.
     */
    @Nullable
    private Vector3f madeMoving;

    @Nullable
    private static Vector3f speedOf(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        double dx = entity.getX() - entity.xo, dy = entity.getY() - entity.yo, dz = entity.getZ() - entity.zo;
        if (dx * dx + dy * dy + dz * dz > TELEPORTED * TELEPORTED) {
            return null;
        }
        return new Vector3f((float) dx, (float) dy, (float) dz).mul(20);
    }

    private void carryMomentum(PhysicsAssetInstance bodies, int body) {
        Vector3f speed = madeMoving;
        if (speed != null) {
            bodies.body(body).setLinearVelocity(speed.x, speed.y, speed.z);
        }
    }

    /**
     * UE's {@code RegisterOnPhysicsCreatedDelegate}: {@code created} runs each time the bodies are made — the first time,
     * and again after {@link #term}, another asset, a level left and come back to — so what was asked of the old ones (a
     * pull) can be asked of the new.
     */
    public void registerOnPhysicsCreated(Runnable created) {
        onPhysicsCreated.add(created);
    }

    /** UE's {@code UnregisterOnPhysicsCreatedDelegate}. */
    public void unregisterOnPhysicsCreated(Runnable created) {
        onPhysicsCreated.remove(created);
    }

    // ---- which bodies simulate (UE's names) ------------------------------------------------------------------------

    /**
     * UE's {@code SetSimulatePhysics}: the asset's Default bodies simulate or not, each taken whole or not at all, and
     * simulating bodies are taken whole from now on ({@code bBlendPhysics}).
     */
    public void setSimulatePhysics(boolean simulate) {
        simulatePhysics = simulate;
        blendPhysics = simulate;
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.bodySource(i).physicsType == PhysicsType.DEFAULT) {
                setBody(running, i, simulate);
            }
        }
    }

    /** Whether the root body simulates (UE's {@code IsSimulatingPhysics()}), or the named bone's. */
    public boolean isSimulatingPhysics(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isSimulating(body);
    }

    /** UE's {@code SetAllBodiesSimulatePhysics}: every body, whatever its type; {@code bBlendPhysics} as it was. */
    public void setAllBodiesSimulatePhysics(boolean simulate) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                setBody(running, i, simulate);
            }
        }
    }

    /** UE's {@code SetAllBodiesBelowSimulatePhysics}: the bodies at and under a bone. */
    public void setAllBodiesBelowSimulatePhysics(@Nullable String bone, boolean simulate, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> setBody(running, i, simulate));
        }
    }

    /** UE's {@code SetBodySimulatePhysics}. */
    public void setBodySimulatePhysics(@Nullable String bone, boolean simulate) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            setBody(running, body, simulate);
        }
    }

    /** UE's {@code ResetAllBodiesSimulatePhysics}: the asset's Simulated and Kinematic bodies back to what their type says. */
    public void resetAllBodiesSimulatePhysics() {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            PhysicsType type = running.bodySource(i).physicsType;
            if (type != PhysicsType.DEFAULT) {
                setBody(running, i, type == PhysicsType.SIMULATED);
            }
        }
    }

    /** UE's {@code FBodyInstance::SetInstanceSimulatePhysics}: on, the pose takes it whole; off, not at all. */
    private void setBody(PhysicsAssetInstance running, int body, boolean simulate) {
        boolean was = running.isSimulating(body);
        running.setSimulating(body, simulate);
        blendWeights[body] = simulate ? 1 : 0;
        if (simulate && !was) {
            carryMomentum(running, body);
        }
    }

    // ---- how much of the physics the pose takes --------------------------------------------------------------------

    /**
     * UE's {@code SetPhysicsBlendWeight}: above 0 simulating, at 0 not; below 1 each Default body takes that much and no more
     * ({@code bBlendPhysics} off).
     */
    public void setPhysicsBlendWeight(float weight) {
        boolean simulate = weight > 0;
        if (simulate != isSimulatingPhysics(null)) {
            setSimulatePhysics(simulate);
        }
        if (weight < 1) {
            setAllBodiesPhysicsBlendWeight(weight, true);
        }
    }

    /** UE's {@code SetAllBodiesPhysicsBlendWeight}; {@code skipCustomPhysicsType} leaves the asset's Simulated and Kinematic bodies. */
    public void setAllBodiesPhysicsBlendWeight(float weight, boolean skipCustomPhysicsType) {
        blendPhysics = false;
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!skipCustomPhysicsType || running.bodySource(i).physicsType == PhysicsType.DEFAULT) {
                blendWeights[i] = clamp(weight);
            }
        }
    }

    /** UE's {@code SetAllBodiesBelowPhysicsBlendWeight}. */
    public void setAllBodiesBelowPhysicsBlendWeight(
            @Nullable String bone, float weight, boolean skipCustomPhysicsType, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null
                && forEachBodyBelow(
                                running, bone, includeSelf, skipCustomPhysicsType, i -> blendWeights[i] = clamp(weight))
                        > 0) {
            blendPhysics = false;
        }
    }

    /**
     * UE's {@code AccumulateAllBodiesBelowPhysicsBlendWeight}: each body at and under a bone takes {@code add} more of the
     * physics, up to all of it; a negative one less, with no floor (UE's — a weight below 0 takes none).
     */
    public void accumulateAllBodiesBelowPhysicsBlendWeight(
            @Nullable String bone, float add, boolean skipCustomPhysicsType) {
        PhysicsAssetInstance running = bodies();
        if (running != null
                && forEachBodyBelow(
                                running,
                                bone,
                                true,
                                skipCustomPhysicsType,
                                i -> blendWeights[i] = Math.min(blendWeights[i] + add, 1))
                        > 0) {
            blendPhysics = false;
        }
    }

    /** UE's {@code SetEnablePhysicsBlending}: simulating bodies taken whole (on), or each by its own weight (off). */
    public void setEnablePhysicsBlending(boolean blend) {
        blendPhysics = blend;
    }

    public boolean isPhysicsBlendingEnabled() {
        return blendPhysics;
    }

    /** How much of a bone's body the pose takes now (UE's {@code PhysicsBlendWeight}); 0 for none. */
    public float bodyBlendWeight(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body < 0 ? 0 : blendWeights[body];
    }

    /**
     * UE's {@code SetAllBodiesBelowPhysicsDisabled}: the bodies at and under a bone out of the simulation where they are —
     * not moving or touching, and drawn as the animation has them — or back in, each put where its bone is drawn now
     * (UE puts them there whenever it switches them on).
     */
    public void setAllBodiesBelowPhysicsDisabled(@Nullable String bone, boolean disabled, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> {
                running.setDisabled(i, disabled);
                if (!disabled) {
                    putAtBone(running, i);
                }
            });
        }
    }

    /** Whether a bone's body is out of the simulation (UE's {@code IsPhysicsDisabled}); false for none. */
    public boolean isPhysicsDisabled(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isDisabled(body);
    }

    /**
     * UE's {@code TermBodiesBelow}: the bodies at and under a bone gone, with the joints that hold them and the pulls on
     * them — their bones the animation's from then on, until the bodies are made again ({@link #term}).
     */
    public void termBodiesBelow(String parentBone) {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return;
        }
        forEachBodyBelow(running, parentBone, true, false, i -> {
            letGo(i);
            running.terminateBody(i);
        });
    }

    /** Bodies destroyed by other code terminated, as {@link #termBodiesBelow} terminates them. */
    private void noticeDestroyed(PhysicsAssetInstance running) {
        if (running.terminateDestroyed()) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (!running.isLive(i)) {
                    letGo(i);
                }
            }
        }
    }

    /** A terminated body's pulls let go, its bone the animation's. */
    private void letGo(int body) {
        pulls.removeIf(pull -> {
            if (pull.body != body) {
                return false;
            }
            if (pull.joint.isValid()) {
                pull.joint.destroy(true);
            }
            return true;
        });
        blendWeights[body] = 0;
    }

    /** A body put where its bone is drawn now, as UE puts one switched back on ({@code ETeleportType::TeleportPhysics}). */
    private void putAtBone(PhysicsAssetInstance running, int body) {
        ModelPose pose = host.modelPose();
        int joint = running.boneOf(body);
        if (pose == null || joint >= pose.size()) {
            return;
        }
        host.modelToWorld(modelToWorld, 1f);
        Matrix4d bone = modelToWorld.mul(new Matrix4d(pose.matrix(joint)), new Matrix4d());
        running.body(body).setTransform(bone.m30(), bone.m31(), bone.m32(), Rotations.of(bone, new Quaternionf()));
    }

    // ---- pushing ---------------------------------------------------------------------------------------------------

    /** UE's {@code AddImpulse}: through the body's centre; {@code velocityChange} takes it as a change of speed, its mass aside. */
    public void addImpulse(Vector3fc impulse, @Nullable String bone, boolean velocityChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            impulse(running, body, impulse, velocityChange);
        }
    }

    private void impulse(PhysicsAssetInstance running, int body, Vector3fc impulse, boolean velocityChange) {
        if (pushed(running, body)) {
            Body b = running.body(body);
            float scale = velocityChange ? b.mass() : 1;
            b.applyLinearImpulseToCenter(impulse.x() * scale, impulse.y() * scale, impulse.z() * scale);
        }
    }

    /** UE pushes only what simulates; a body gone or out of the simulation takes nothing. */
    private static boolean pushable(PhysicsAssetInstance running, int body) {
        return running.isSimulating(body) && !running.isDisabled(body);
    }

    /** {@link #pushable}, about to be pushed: a ragdoll held by the level's limit is let go first, to move as it is told. */
    private static boolean pushed(PhysicsAssetInstance running, int body) {
        if (!pushable(running, body)) {
            return false;
        }
        running.release();
        return true;
    }

    /** UE's {@code AddImpulseAtLocation}: at a point in the world, so it turns the body too. */
    public void addImpulseAtLocation(Vector3fc impulse, Vector3dc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && pushed(running, body)) {
            running.body(body)
                    .applyLinearImpulse(
                            impulse.x(), impulse.y(), impulse.z(), location.x(), location.y(), location.z());
        }
    }

    /** UE's {@code AddVelocityChangeImpulseAtLocation}: a change of speed at a point in the world, its mass aside. */
    public void addVelocityChangeImpulseAtLocation(Vector3fc impulse, Vector3dc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && pushed(running, body)) {
            float mass = running.body(body).mass();
            running.body(body)
                    .applyLinearImpulse(
                            impulse.x() * mass,
                            impulse.y() * mass,
                            impulse.z() * mass,
                            location.x(),
                            location.y(),
                            location.z());
        }
    }

    /** UE's {@code AddImpulseToAllBodiesBelow}; a bone named null with {@code includeSelf} is every body. */
    public void addImpulseToAllBodiesBelow(
            Vector3fc impulse, @Nullable String bone, boolean velocityChange, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> impulse(running, i, impulse, velocityChange));
        }
    }

    /**
     * UE's {@code AddAngularImpulseInRadians}: a turning impulse, N·m·s about the world's axes; {@code velocityChange} takes
     * it as a change of spin, radians a second, whatever turns it hard.
     */
    public void addAngularImpulseInRadians(Vector3fc impulse, @Nullable String bone, boolean velocityChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body < 0 || !pushed(running, body)) {
            return;
        }
        Body b = running.body(body);
        Vector3f amount =
                velocityChange ? worldInertia(running, body).transform(new Vector3f(impulse)) : new Vector3f(impulse);
        b.applyAngularImpulse(amount.x, amount.y, amount.z);
    }

    /** UE's {@code AddForce}: for the next tick; {@code accelerationChange} takes it as an acceleration, its mass aside. */
    public void addForce(Vector3fc force, @Nullable String bone, boolean accelerationChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            force(running, body, force, accelerationChange);
        }
    }

    private void force(PhysicsAssetInstance running, int body, Vector3fc force, boolean accelerationChange) {
        if (!running.isLive(body)) {
            return;
        }
        float scale = accelerationChange ? massOf(running, body) : 1;
        forces.add(new Push(body, new Vector3f(force).mul(scale), null, false));
    }

    /** UE's {@code AddForceAtLocation}: for the next tick, at a point in the world. */
    public void addForceAtLocation(Vector3fc force, Vector3dc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            forces.add(new Push(body, new Vector3f(force), new Vector3d(location), false));
        }
    }

    /** UE's {@code AddForceAtLocationLocal}: the force and the point both in the body's own frame, as it is now. */
    public void addForceAtLocationLocal(Vector3fc force, Vector3fc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            Body b = running.body(body);
            Vector3f worldForce = b.rotation(new Quaternionf()).transform(new Vector3f(force));
            Vector3d at = b.toWorld(location.x(), location.y(), location.z(), new Vector3d());
            forces.add(new Push(body, worldForce, at, false));
        }
    }

    /** UE's {@code AddForceToAllBodiesBelow}; a bone named null with {@code includeSelf} is every body. */
    public void addForceToAllBodiesBelow(
            Vector3fc force, @Nullable String bone, boolean accelerationChange, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> force(running, i, force, accelerationChange));
        }
    }

    /**
     * UE's {@code AddTorqueInRadians}: a turning force, N·m about the world's axes, for the next tick;
     * {@code accelerationChange} takes it as a change of spin a second, whatever turns it hard.
     */
    public void addTorqueInRadians(Vector3fc torque, @Nullable String bone, boolean accelerationChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            Vector3f amount = accelerationChange
                    ? worldInertia(running, body).transform(new Vector3f(torque))
                    : new Vector3f(torque);
            forces.add(new Push(body, amount, null, true));
        }
    }

    /**
     * UE's {@code AddRadialImpulse}: everything within {@code radius} of {@code origin} pushed away from it (pulled with a
     * negative strength), through each body's centre — {@code strength} shared out by mass, so all of it moves alike, or
     * with {@code velocityChange} a change of speed for each. Linear falloff fades to nothing at the edge.
     */
    public void addRadialImpulse(
            Vector3dc origin,
            float radius,
            float strength,
            RadialForceComponent.Falloff falloff,
            boolean velocityChange) {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        releaseIfReached(running, origin, radius);
        // UE: shared by the mass of every body, simulating or not — only what simulates is pushed
        float perMass = strength / Math.max(totalMass(running), 1e-4f);
        Vector3d centre = new Vector3d();
        Vector3f push = new Vector3f();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!pushable(running, i)) {
                continue;
            }
            Body b = running.body(i);
            float each = velocityChange ? strength : perMass * b.mass();
            if (radial(b.worldCenter(centre), origin, radius, each, falloff, push)) {
                float scale = velocityChange ? b.mass() : 1;
                b.applyLinearImpulseToCenter(push.x * scale, push.y * scale, push.z * scale);
            }
        }
    }

    /** UE's {@code AddRadialForce}: {@link #addRadialImpulse} as a force for the next tick. */
    public void addRadialForce(
            Vector3dc origin,
            float radius,
            float strength,
            RadialForceComponent.Falloff falloff,
            boolean accelerationChange) {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        releaseIfReached(running, origin, radius);
        float perMass = strength / Math.max(totalMass(running), 1e-4f);
        Vector3d centre = new Vector3d();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!running.isLive(i) || !running.isSimulating(i)) {
                continue;
            }
            Body b = running.body(i);
            float each = accelerationChange ? strength : perMass * b.mass();
            Vector3f push = new Vector3f();
            if (radial(b.worldCenter(centre), origin, radius, each, falloff, push)) {
                forces.add(new Push(i, push.mul(accelerationChange ? b.mass() : 1), null, false));
            }
        }
    }

    /**
     * A held ragdoll a blast reaches is let go before it is pushed: before, as a held body is static and Box3D weighs
     * it nothing, so its share would be none. One the blast does not reach stays held.
     */
    private static void releaseIfReached(PhysicsAssetInstance running, Vector3dc origin, float radius) {
        if (!running.isHeld()) {
            return;
        }
        Vector3d centre = new Vector3d();
        MassData data = new MassData();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!pushable(running, i)) {
                continue;
            }
            // its centre of mass from its rest mass: a static body's own is its origin to Box3D
            running.restMass(i, data);
            if (running.body(i)
                            .toWorld(data.centerX, data.centerY, data.centerZ, centre)
                            .distanceSquared(origin)
                    <= radius * radius) {
                running.release();
                return;
            }
        }
    }

    private static boolean radial(
            Vector3dc centre,
            Vector3dc origin,
            float radius,
            float strength,
            RadialForceComponent.Falloff falloff,
            Vector3f dest) {
        return RadialPushes.push(
                centre,
                origin.x(),
                origin.y(),
                origin.z(),
                radius,
                strength,
                falloff == RadialForceComponent.Falloff.LINEAR,
                dest);
    }

    /** The world's inertia of a body about its centre: its own, turned as the body is. */
    private static Matrix3f worldInertia(PhysicsAssetInstance running, int body) {
        MassData data = running.restMass(body, new MassData());
        Matrix3f turn = new Matrix3f().rotation(running.body(body).rotation(new Quaternionf()));
        return new Matrix3f(turn).mul(data.inertia).mul(new Matrix3f(turn).transpose());
    }

    /** A body's mass, kilograms — what it weighs simulating, which UE says of one that follows the animation too. */
    private static float massOf(PhysicsAssetInstance running, int body) {
        return running.restMass(body, new MassData()).mass;
    }

    /** UE's {@code GetMass}: every body there is, kilograms. */
    private static float totalMass(PhysicsAssetInstance running) {
        float mass = 0;
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isLive(i)) {
                mass += massOf(running, i);
            }
        }
        return mass;
    }

    /**
     * The source was teleported from {@code before} to where it is now — UE's {@code ETeleportType::TeleportPhysics}:
     * every body, simulated too, moved along by as much, keeping its speed, not dragged there over a tick and swung by
     * it. UE puts each where the pose has it; ours is interpolated between ticks, so the bodies are moved by the
     * source's move instead, staying exactly where they were relative to it. The pulls start their speed afresh.
     */
    public void teleport(Matrix4dc before) {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return;
        }
        noticeDestroyed(running);
        host.modelToWorld(modelToWorld, 1f);
        Matrix4d move = new Matrix4d(modelToWorld).mul(AffineInverse.of(before, new Matrix4d()));
        Quaternionf by = new Matrix4f(move).getNormalizedRotation(new Quaternionf());
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        for (int i = 0; i < running.bodyCount(); i++) {
            if (!running.isLive(i)) {
                continue;
            }
            Body body = running.body(i);
            move.transformPosition(body.position(at));
            body.setTransform(at.x, at.y, at.z, new Quaternionf(by).mul(body.rotation(turn)));
        }
        for (Pull pull : pulls) {
            pull.aimed = false;
        }
        if (anchor != null && anchor.isValid()) {
            move.transformPosition(anchorAt);
            anchor.setTransform(anchorAt.x, anchorAt.y, anchorAt.z, new Quaternionf());
        }
        lastPlace.set(modelToWorld);
        placeKnown = true;
    }

    /**
     * A source further from where the last tick saw it than a move goes ({@link #TELEPORT}) was teleported — a {@code /tp},
     * a portal, an ender pearl — and its bodies go with it ({@link #teleport}) rather than be dragged there over a tick.
     */
    private void noticeTeleport() {
        host.modelToWorld(modelToWorld, 1f);
        double dx = modelToWorld.m30() - lastPlace.m30(), dy = modelToWorld.m31() - lastPlace.m31();
        double dz = modelToWorld.m32() - lastPlace.m32();
        boolean told = teleportTold;
        teleportTold = false;
        if (placeKnown && (told || dx * dx + dy * dy + dz * dz > TELEPORT * TELEPORT)) {
            teleport(new Matrix4d(lastPlace));
        }
        lastPlace.set(modelToWorld);
        placeKnown = true;
    }

    /** The source's object was teleported since the last tick looked ({@link #teleported()}). */
    private boolean teleportTold;

    /**
     * The source's object, or one above it, was teleported however short the way: the next tick carries the bodies
     * from where that one saw the source to where it is then ({@link #teleport}), as one further than a move goes is.
     */
    public void teleported() {
        teleportTold = true;
    }

    /** UE's {@code WakeAllRigidBodies}. */
    public void wakeAllRigidBodies() {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            running.release();
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    running.body(i).setAwake(true);
                }
            }
        }
    }

    /** UE's {@code PutAllRigidBodiesToSleep}. */
    public void putAllRigidBodiesToSleep() {
        PhysicsAssetInstance running = instance;
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    running.body(i).setAwake(false);
                }
            }
        }
    }

    /** UE's {@code WakeRigidBody}: a bone's body, null for the root's. */
    public void wakeRigidBody(@Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            running.release();
            running.body(body).setAwake(true);
        }
    }

    /** UE's {@code PutRigidBodyToSleep}: a bone's body, null for the root's. */
    public void putRigidBodyToSleep(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            running.body(body).setAwake(false);
        }
    }

    /**
     * UE's {@code IsAnyRigidBodyAwake}: a simulating body moving, or able to — UE's following ones are never awake (Chaos
     * calls a body asleep unless it is dynamic); false while there are no bodies.
     */
    public boolean isAnyRigidBodyAwake() {
        PhysicsAssetInstance running = instance;
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (pushable(running, i) && running.body(i).isAwake()) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- how fast (UE's names; blocks and radians a second, the world's axes) --------------------------------------

    /** UE's {@code SetPhysicsLinearVelocity}: a bone's body, null for the root's; added to what it has with {@code addToCurrent}. */
    public void setPhysicsLinearVelocity(Vector3fc velocity, boolean addToCurrent, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            linearVelocity(running, body, velocity, addToCurrent);
        }
    }

    private static void linearVelocity(
            PhysicsAssetInstance running, int body, Vector3fc velocity, boolean addToCurrent) {
        if (!pushed(running, body)) {
            return;
        }
        Body b = running.body(body);
        Vector3f v = addToCurrent ? b.linearVelocity(new Vector3f()).add(velocity) : new Vector3f(velocity);
        b.setLinearVelocity(v.x, v.y, v.z);
    }

    /** UE's {@code SetAllPhysicsLinearVelocity}. */
    public void setAllPhysicsLinearVelocity(Vector3fc velocity, boolean addToCurrent) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    linearVelocity(running, i, velocity, addToCurrent);
                }
            }
        }
    }

    /** UE's {@code SetAllBodiesBelowLinearVelocity}: each body at and under a bone set to {@code velocity}. */
    public void setAllBodiesBelowLinearVelocity(@Nullable String bone, Vector3fc velocity, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null && (bone == null || running.indexOf(bone) >= 0)) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> linearVelocity(running, i, velocity, false));
        }
    }

    /** UE's {@code GetPhysicsLinearVelocity} / {@code GetBoneLinearVelocity}: a bone's body, null for the root's; zero for none. */
    public Vector3f physicsLinearVelocity(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isLive(body) ? running.body(body).linearVelocity(new Vector3f()) : new Vector3f();
    }

    /** UE's {@code GetPhysicsLinearVelocityAtPoint}: how fast the body's material moves at a point in the world. */
    public Vector3f physicsLinearVelocityAtPoint(Vector3dc point, @Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isLive(body)
                ? running.body(body).pointVelocity(point.x(), point.y(), point.z(), new Vector3f())
                : new Vector3f();
    }

    /** UE's {@code SetPhysicsAngularVelocityInRadians}: a bone's body, null for the root's. */
    public void setPhysicsAngularVelocityInRadians(Vector3fc velocity, boolean addToCurrent, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            angularVelocity(running, body, velocity, addToCurrent);
        }
    }

    private static void angularVelocity(
            PhysicsAssetInstance running, int body, Vector3fc velocity, boolean addToCurrent) {
        if (!pushed(running, body)) {
            return;
        }
        Body b = running.body(body);
        Vector3f w = addToCurrent ? b.angularVelocity(new Vector3f()).add(velocity) : new Vector3f(velocity);
        b.setAngularVelocity(w.x, w.y, w.z);
    }

    /** UE's {@code SetAllPhysicsAngularVelocityInRadians}: every body, each about its own centre. */
    public void setAllPhysicsAngularVelocityInRadians(Vector3fc velocity, boolean addToCurrent) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    angularVelocity(running, i, velocity, addToCurrent);
                }
            }
        }
    }

    /** UE's {@code GetPhysicsAngularVelocityInRadians}: a bone's body, null for the root's; zero for none. */
    public Vector3f physicsAngularVelocityInRadians(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isLive(body) ? running.body(body).angularVelocity(new Vector3f()) : new Vector3f();
    }

    // ---- gravity, mass and what the bodies are made of (UE's body instance) -----------------------------------------

    /**
     * UE's {@code SetEnableGravity} on a skeletal mesh: every body falls or not — but a body whose asset has gravity off
     * stays off — and {@link #isGravityEnabled} says so from then on.
     */
    public void setEnableGravity(boolean enable) {
        gravityEnabled = enable;
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                gravity(running, i, enable && running.bodySource(i).enableGravity);
            }
        }
    }

    /** UE's {@code IsGravityEnabled}: what {@link #setEnableGravity} last said, true to begin with. */
    public boolean isGravityEnabled() {
        return gravityEnabled;
    }

    /** UE's {@code SetEnableBodyGravity}: a bone's body, null for the root's. */
    public void setEnableBodyGravity(boolean enable, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            gravity(running, body, enable);
        }
    }

    /** UE's {@code IsBodyGravityEnabled}: a bone's body, null for the root's; false for none. */
    public boolean isBodyGravityEnabled(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 && running.isLive(body) && running.bodyInstance(body).enableGravity;
    }

    /** UE's {@code SetEnableGravityOnAllBodiesBelow}. */
    public void setEnableGravityOnAllBodiesBelow(boolean enable, @Nullable String bone, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> gravity(running, i, enable));
        }
    }

    private static void gravity(PhysicsAssetInstance running, int body, boolean enable) {
        if (running.isLive(body) && running.bodyInstance(body).enableGravity != enable) {
            running.bodyInstance(body).enableGravity = enable;
            running.applyBody(body);
        }
    }

    // What a body weighs and where it balances are the asset's whether it simulates or follows the animation (UE's
    // bodies keep their mass; Box3D's following ones weigh nothing), and the bodies are made to answer, as UE's are
    // there.

    /** UE's {@code GetMass}: every body's, kilograms; 0 while there can be none. */
    public float mass() {
        PhysicsAssetInstance running = bodies();
        return running == null ? 0 : totalMass(running);
    }

    /**
     * UE's {@code GetBoneMass}: a bone's body's, null for the root's — and with {@code scaleMass} times its mass scale
     * once more, as UE has it (its mass has the scale already); 0 for none.
     */
    public float boneMass(@Nullable String bone, boolean scaleMass) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body < 0 || !running.isLive(body)) {
            return 0;
        }
        return massOf(running, body) * (scaleMass ? running.bodyInstance(body).massScale : 1);
    }

    /**
     * UE's {@code GetSkeletalCenterOfMass}: where all of it balances in the world, each body's centre weighed by its mass
     * times its mass scale (UE's); zero while there can be no bodies.
     */
    public Vector3d skeletalCenterOfMass() {
        PhysicsAssetInstance running = bodies();
        Vector3d sum = new Vector3d(), centre = new Vector3d();
        MassData data = new MassData();
        double mass = 0;
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    running.restMass(i, data);
                    double weight = data.mass * running.bodyInstance(i).massScale;
                    sum.fma(weight, running.body(i).toWorld(data.centerX, data.centerY, data.centerZ, centre));
                    mass += weight;
                }
            }
        }
        return mass > 0 ? sum.div(mass) : sum;
    }

    /** UE's {@code GetCenterOfMass}: a bone's body's in the world, null for the root's; zero for none. */
    public Vector3d centerOfMass(@Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body < 0 || !running.isLive(body)) {
            return new Vector3d();
        }
        MassData data = running.restMass(body, new MassData());
        return running.body(body).toWorld(data.centerX, data.centerY, data.centerZ, new Vector3d());
    }

    /**
     * UE's {@code SetCenterOfMass}: a bone's body's centre of mass moved by {@code offset} in its own frame from where its
     * shapes put it (the asset's nudge, replaced); null for the root's.
     */
    public void setCenterOfMass(Vector3fc offset, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            running.bodyInstance(body).centerOfMassNudge.set(offset);
            running.applyBody(body);
        }
    }

    /** UE's {@code SetMassScale}: a bone's body, null for the root's — its mass from its shapes times {@code scale}. */
    public void setMassScale(@Nullable String bone, float scale) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            running.bodyInstance(body).massScale = scale;
            running.applyBody(body);
        }
    }

    /** UE's {@code GetMassScale}: a bone's body's, null for the root's; 0 for none. */
    public float massScale(@Nullable String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : bodyOf(running, bone);
        return body >= 0 ? running.bodyInstance(body).massScale : 0;
    }

    /** UE's {@code SetAllMassScale}. */
    public void setAllMassScale(float scale) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    running.bodyInstance(i).massScale = scale;
                    running.applyBody(i);
                }
            }
        }
    }

    /**
     * UE's {@code SetMassOverrideInKg}: a bone's body, null for the root's, weighs {@code kilograms} — or with
     * {@code overrideMass} off, what its shapes and material make it again.
     */
    public void setMassOverrideInKg(@Nullable String bone, float kilograms, boolean overrideMass) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            PhysicsBody instance = running.bodyInstance(body);
            instance.overrideMass = overrideMass;
            instance.massKg = kilograms;
            running.applyBody(body);
        }
    }

    /**
     * UE's {@code GetInertiaTensor}: how hard a bone's body (null for the root's) turns about each of its own axes,
     * kg·block²; zero for none. Ours is the body's own inertia's diagonal — UE's is about its principal axes.
     */
    public Vector3f inertiaTensor(@Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body < 0 || !running.isLive(body)) {
            return new Vector3f();
        }
        MassData data = running.restMass(body, new MassData());
        return new Vector3f(data.inertia.m00, data.inertia.m11, data.inertia.m22);
    }

    /**
     * UE's {@code ScaleByMomentOfInertia}: {@code vector} times a bone's body's inertia in the world (null for the root's)
     * — the torque that turns it that fast a second; zero for none.
     */
    public Vector3f scaleByMomentOfInertia(Vector3fc vector, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body < 0 || !running.isLive(body)) {
            return new Vector3f();
        }
        return worldInertia(running, body).transform(new Vector3f(vector));
    }

    /** UE's {@code SetUseCCD}: a bone's body swept when fast (Continuous Collision), null for the root's. */
    public void setUseCcd(boolean use, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isLive(body)) {
            running.bodyInstance(body).useCcd = use;
            running.applyBody(body);
        }
    }

    /** UE's {@code SetAllUseCCD}. */
    public void setAllUseCcd(boolean use) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                if (running.isLive(i)) {
                    running.bodyInstance(i).useCcd = use;
                    running.applyBody(i);
                }
            }
        }
    }

    /**
     * UE's {@code SetPhysMaterialOverride}: what every body touches with — friction and bounce — or each one's own again
     * for null; kept while the bodies are made again.
     */
    public void setPhysMaterialOverride(@Nullable PhysicalMaterial material) {
        materialOverride = material;
        PhysicsAssetInstance running = instance;
        if (running != null) {
            running.setMaterialOverride(material);
        }
    }

    /**
     * Whether the bodies meet entities — stop them, are stood on and pushed by them (doc 56 §20.9): their profile blocks
     * entities' bodies. Off by default, as UE's {@code Ragdoll} profile.
     */
    public boolean meetsEntities() {
        return (collisionMask & CollisionCategories.ENTITY) != 0L;
    }

    /**
     * What the bodies in the level bump into: a collision profile's physics — its object type and what it blocks — each
     * body then as its asset says (its blocks, entities, rigid bodies), all but the host's own entity, whose box would
     * push them out of itself. The running bodies too, where they are. UE's skeletal mesh collision profile, but not
     * its queries: a ragdoll is in no query until hits are talked over (doc 56 §20.4). A profile with no physics bumps
     * into nothing.
     */
    public void setCollisionProfile(CollisionProfile profile) {
        collisionCategory = PhysicsCategories.category(profile.objectType());
        collisionMask = profile.enabled().hasPhysics() ? PhysicsCategories.mask(profile.responses()) : 0L;
        PhysicsAssetInstance running = instance;
        if (running != null) {
            running.setCollision(collisionCategory, collisionMask);
        }
    }

    /** Whether an entity walking into the bodies may step up onto them; the running bodies too. */
    public void setStepUpOn(StepUpOn stepUpOn) {
        this.stepUpOn = stepUpOn;
        PhysicsAssetInstance running = instance;
        if (running != null) {
            running.setStepUpOn(stepUpOn);
        }
    }

    private static ResponseTable ragdollResponses() {
        CollisionProfile ragdoll = CollisionProfiles.get(CollisionProfiles.RAGDOLL);
        if (ragdoll == null) {
            // bootstrapped before any of this in the game; a bare unit test may reach here first
            CollisionProfiles.bootstrap();
            ragdoll = CollisionProfiles.get(CollisionProfiles.RAGDOLL);
        }
        return ragdoll == null ? ResponseTable.DEFAULTS : ragdoll.responses();
    }

    // ---- pulled toward the animation (UE's physical animation) ---------------------------------------------------

    /**
     * {@code owner}'s pull on a bone's body toward where the animation has it, {@code data} scaled by {@code strength} — the
     * drive UE's {@code UPhysicalAnimationComponent} puts on a body, made the way Physics Control makes it (doc 56 §7.2): a
     * drive joint on the body itself, to the world (world mode: position and orientation) or to the nearest body above it
     * (local mode: the orientation only, that body not pushed back — UE's target is kinematic). Null, or settings that pull
     * nothing, let it go. On the bodies as they are: made again, they are pulled only as their owners ask again
     * ({@link #registerOnPhysicsCreated}).
     */
    public void setPhysicalAnimation(
            Object owner, String bone, @Nullable PhysicalAnimationSettings data, float strength) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : running.indexOf(bone);
        if (body < 0) {
            return;
        }
        Pull old = pullOf(owner, body);
        boolean pulling = pulls(data) && running.isLive(body);
        if (old != null && pulling && old.data.equals(data) && old.strength == strength) {
            return;
        }
        if (old != null) {
            if (old.joint.isValid()) {
                // let go of where it was held, even asleep there
                old.joint.destroy(true);
            }
            pulls.remove(old);
        }
        if (!pulling) {
            return;
        }
        // pulled to the animation: alive again, not a ragdoll the level's limit holds
        running.release();
        int above = data.local ? bodyAbove(running, body) : -1;
        Body from = above >= 0 ? running.body(above) : anchor(running);
        ConstraintJointDef def =
                new ConstraintJointDef().bodies(from, running.body(body)).collideConnected(true);
        pullSettings(data, strength, def.settings);
        pulls.add(new Pull(owner, body, data.copy(), strength, running.world().createJoint(def), above));
        running.body(body).setAwake(true);
    }

    /** Every pull of {@code owner}'s let go — UE's {@code ReleasePhysicsEngine}. */
    public void releasePhysicalAnimation(Object owner) {
        pulls.removeIf(pull -> {
            if (pull.owner != owner) {
                return false;
            }
            if (pull.joint.isValid()) {
                pull.joint.destroy(true);
            }
            return true;
        });
    }

    /** How {@code owner} pulls a bone's body now; null for not at all, or no body. */
    @Nullable
    public PhysicalAnimationSettings physicalAnimation(Object owner, String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : running.indexOf(bone);
        Pull pull = body < 0 ? null : pullOf(owner, body);
        return pull == null ? null : pull.data;
    }

    /** A bone's body in one of the asset's physical animation profiles; null when the profile leaves it out. */
    @Nullable
    public PhysicalAnimationSettings physicalAnimationProfile(String bone, String profile) {
        PhysicsAsset of = asset;
        if (of == null) {
            return null;
        }
        for (PhysicsBody body : of.bodies) {
            if (body.bone.equals(bone)) {
                return body.physicalAnimation.get(profile);
            }
        }
        return null;
    }

    /** Whether the settings pull at all: none pulls nothing, nor do springs of no strength. */
    public static boolean pulls(@Nullable PhysicalAnimationSettings data) {
        return data != null
                && (data.orientation.springConstant() > 0
                        || data.orientation.damperConstant() > 0
                        || !data.local && (data.position.springConstant() > 0 || data.position.damperConstant() > 0));
    }

    /**
     * UE's {@code ForEachBodyBelow}: the bone of each body at and under {@code bone} — null, with {@code includeSelf}, every
     * body — made now if they can be; none while they cannot.
     */
    public void forEachBoneBelow(@Nullable String bone, boolean includeSelf, Consumer<String> action) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, false, i -> action.accept(running.bodySource(i).bone));
        }
    }

    public boolean updatesJointsFromAnimation() {
        return updateJointsFromAnimation;
    }

    /** UE's {@code bUpdateJointsFromAnimation}: a joint whose angular drive pulls to a position aims at the animation's angle. */
    public void setUpdateJointsFromAnimation(boolean update) {
        // UE just stops aiming: each joint keeps the target the animation last gave it, and what gameplay changed
        updateJointsFromAnimation = update;
    }

    /** Free on every axis; the orientation drive, and in world mode the position's, as the settings write them. */
    private static void pullSettings(PhysicalAnimationSettings data, float strength, ConstraintJointSettings s) {
        s.linearMotionX = s.linearMotionY = s.linearMotionZ = ConstraintMotion.FREE;
        s.swing1Motion = s.swing2Motion = s.twistMotion = ConstraintMotion.FREE;
        s.angularDriveMode = AngularDriveMode.SLERP;
        drive(s.slerpDrive, data.orientation, data.maxAngularForce, strength);
        for (ConstraintDrive linear : List.of(s.linearDriveX, s.linearDriveY, s.linearDriveZ)) {
            if (data.local) {
                linear.positionDrive = false;
                linear.velocityDrive = false;
            } else {
                drive(linear, data.position, data.maxLinearForce, strength);
            }
        }
        s.parentInverseMassScale = 0;
    }

    /** UE's {@code SetMotorStrength}: the strength scales the force limit too. */
    private static void drive(ConstraintDrive drive, SpringSetting spring, float maxForce, float strength) {
        drive.stiffness = Math.max(0, spring.springConstant()) * strength;
        drive.damping = Math.max(0, spring.damperConstant()) * strength;
        drive.positionDrive = drive.stiffness > 0;
        drive.velocityDrive = drive.damping > 0;
        drive.accelerationMode = spring.perUnitMass();
        drive.maxForce = Math.max(0, maxForce) * strength;
    }

    @Nullable
    private Pull pullOf(Object owner, int body) {
        for (Pull pull : pulls) {
            if (pull.owner == owner && pull.body == body) {
                return pull;
            }
        }
        return null;
    }

    /** The nearest body above in the rig (UE's local physical animation target), -1 for none. */
    private int bodyAbove(PhysicsAssetInstance running, int body) {
        Skeleton skeleton = builtOn;
        if (skeleton == null) {
            return -1;
        }
        for (int j = skeleton.joint(running.boneOf(body)).parent();
                j >= 0;
                j = skeleton.joint(j).parent()) {
            if (bodyOfJoint[j] >= 0) {
                return bodyOfJoint[j];
            }
        }
        return -1;
    }

    /** The static body world-mode pulls hang from, where the source is (a float target stays precise near it). */
    private Body anchor(PhysicsAssetInstance running) {
        if (anchor == null || !anchor.isValid()) {
            host.modelToWorld(modelToWorld, 1f);
            modelToWorld.getTranslation(anchorAt);
            anchor = running.world()
                    .createBody(new BodyDef()
                            .type(BodyType.STATIC)
                            .position(anchorAt)
                            .name("physical animation"));
        }
        return anchor;
    }

    /**
     * Each pull aimed at where the animation has its bone this tick — UE's target actor, put there by
     * {@code UpdateTargetActors} — and moving as fast as the target moves: UE's kinematic target carries that speed
     * into the drive's damping, and a static anchor has none of its own.
     */
    private void aimPulls(PhysicsAssetInstance running, ModelPose pose, float tickSeconds) {
        Vector3d source = modelToWorld.getTranslation(new Vector3d());
        if (anchor != null && anchor.isValid() && source.distanceSquared(anchorAt) > REANCHOR * REANCHOR) {
            anchorAt.set(source);
            anchor.setTransform(anchorAt.x, anchorAt.y, anchorAt.z, new Quaternionf());
        }
        Matrix4d bone = new Matrix4d();
        Vector3d at = new Vector3d();
        Quaternionf turnTo = new Quaternionf();
        Vector3f velocity = new Vector3f(), spin = new Vector3f();
        for (Pull pull : pulls) {
            if (!pull.joint.isValid()) {
                continue;
            }
            Matrix4f child = pose.matrix(running.boneOf(pull.body));
            if (pull.above >= 0) {
                Rotations.of(pose.matrix(running.boneOf(pull.above)), turnTo)
                        .conjugate()
                        .mul(Rotations.of(child, new Quaternionf()));
                at.zero();
            } else {
                bone.set(child).mulLocal(modelToWorld);
                bone.getTranslation(at);
                Rotations.of(bone, turnTo);
            }
            velocity.zero();
            spin.zero();
            if (pull.aimed) {
                velocity.set((float) (at.x - pull.lastAt.x), (float) (at.y - pull.lastAt.y), (float)
                                (at.z - pull.lastAt.z))
                        .div(tickSeconds);
                spin(pull.lastTurn, turnTo, tickSeconds, spin);
            }
            // a new target does not by itself wake a body asleep where the old one held it
            if (!pull.aimed || velocity.lengthSquared() > MOVED || spin.lengthSquared() > MOVED) {
                running.body(pull.body).setAwake(true);
            }
            pull.lastAt.set(at);
            pull.lastTurn.set(turnTo);
            pull.aimed = true;
            if (pull.above < 0) {
                at.sub(anchorAt);
            }
            pull.joint.setDriveTargets(
                    (float) at.x,
                    (float) at.y,
                    (float) at.z,
                    velocity.x,
                    velocity.y,
                    velocity.z,
                    turnTo,
                    spin.x,
                    spin.y,
                    spin.z);
        }
    }

    /** How fast a turn from {@code from} to {@code to} over {@code seconds} spins, in their frame, the short way round. */
    private static void spin(Quaternionfc from, Quaternionfc to, float seconds, Vector3f dest) {
        Quaternionf delta = new Quaternionf(to).mul(new Quaternionf(from).conjugate());
        if (delta.w < 0) {
            delta.set(-delta.x, -delta.y, -delta.z, -delta.w);
        }
        float sin = (float) Math.sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z);
        if (sin < 1e-7f) {
            dest.zero();
            return;
        }
        float angle = 2 * (float) Math.atan2(sin, delta.w);
        dest.set(delta.x, delta.y, delta.z).mul(angle / sin / seconds);
    }

    /**
     * UE's {@code UpdateRBJointMotors}: every joint whose angular drive pulls to a position,
     * on a child bone that is not the root and hangs below its parent's bone, aims at the turn the animation has between
     * the joint's two frames; its other targets stay the profile's.
     */
    private void aimJoints(PhysicsAssetInstance running, Skeleton skeleton, ModelPose pose) {
        Quaternionf a = new Quaternionf(), b = new Quaternionf();
        if (jointAims.length != running.jointCount() * 4) {
            jointAims = new float[running.jointCount() * 4];
        }
        for (int i = 0; i < running.jointCount(); i++) {
            ConstraintJoint joint = running.joint(i);
            ConstraintProfile p = running.runningProfile(i);
            if (joint == null || !joint.isValid() || !drivenToAnAngle(p)) {
                continue;
            }
            PhysicsConstraint source = running.jointSource(i);
            int child = skeleton.indexOf(source.childBone), parent = skeleton.indexOf(source.parentBone);
            if (child <= 0 || parent < 0 || !isBelow(skeleton, child, parent)) {
                continue;
            }
            Rotations.of(pose.matrix(parent), a).mul(source.parentRotation);
            Rotations.of(pose.matrix(child), b).mul(source.childRotation);
            a.conjugate().mul(b);
            int o = i * 4;
            float same = a.x * jointAims[o] + a.y * jointAims[o + 1] + a.z * jointAims[o + 2] + a.w * jointAims[o + 3];
            if (Math.abs(same) < 1 - MOVED) {
                joint.wakeBodies();
            }
            jointAims[o] = a.x;
            jointAims[o + 1] = a.y;
            jointAims[o + 2] = a.z;
            jointAims[o + 3] = a.w;
            // into what the joint runs on, as UE's ProfileInstance holds it: a motor changed later keeps this target
            p.orientationTarget.set(a);
            joint.setDriveTargets(
                    p.linearPositionTarget.x,
                    p.linearPositionTarget.y,
                    p.linearPositionTarget.z,
                    p.linearVelocityTarget.x,
                    p.linearVelocityTarget.y,
                    p.linearVelocityTarget.z,
                    a,
                    (float) Math.toRadians(p.angularVelocityTarget.x),
                    (float) Math.toRadians(p.angularVelocityTarget.y),
                    (float) Math.toRadians(p.angularVelocityTarget.z));
        }
    }

    /** UE's {@code SetConstraintProfileForAll}. */
    public void setConstraintProfileForAll(@Nullable String profile, boolean defaultIfNotFound) {
        constraintProfile = profile;
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            running.setProfile(profile, defaultIfNotFound);
        }
    }

    // ---- the joints (UE's names; a joint is known by UE's JointName, its child bone's unless renamed) --------------

    /** UE's {@code JointName}: the constraint's name, or its child bone's when it has none. */
    public static String jointName(PhysicsConstraint constraint) {
        return constraint.name.isEmpty() ? constraint.childBone : constraint.name;
    }

    /** UE's {@code SetConstraintProfile}: one joint, by name; null is its default profile. */
    public void setConstraintProfile(String joint, @Nullable String profile, boolean defaultIfNotFound) {
        PhysicsAssetInstance running = bodies();
        for (int i = 0; running != null && i < running.jointCount(); i++) {
            if (jointName(running.jointSource(i)).equals(joint)) {
                running.setJointProfile(i, profile, defaultIfNotFound);
            }
        }
    }

    /** UE's {@code FindConstraintBoneName}: the joint name of the asset's constraint {@code index}; null for none. */
    @Nullable
    public String findConstraintBoneName(int index) {
        PhysicsAsset of = asset;
        return of == null || index < 0 || index >= of.constraints.size() ? null : jointName(of.constraints.get(index));
    }

    /**
     * UE's {@code SetAllMotorsAngularPositionDrive}: every joint's angular drive pulls toward its target orientation or
     * not — twist and swing each, slerp when either is on; with {@code skipCustomPhysicsType} the joints whose child body is
     * the asset's Simulated or Kinematic are left alone.
     */
    public void setAllMotorsAngularPositionDrive(boolean swing, boolean twist, boolean skipCustomPhysicsType) {
        motors(skipCustomPhysicsType, null, false, (p, on) -> {
            p.twistDrive.positionDrive = on ? twist : !twist;
            p.swingDrive.positionDrive = on ? swing : !swing;
            p.slerpDrive.positionDrive = on ? twist || swing : !(twist || swing);
        });
    }

    /**
     * UE's {@code SetNamedMotorsAngularPositionDrive}: {@link #setAllMotorsAngularPositionDrive} for the joints whose child
     * bone is named; with {@code setOthersToComplement} the rest the other way round.
     */
    public void setNamedMotorsAngularPositionDrive(
            boolean swing, boolean twist, Collection<String> bones, boolean setOthersToComplement) {
        motors(false, bones, setOthersToComplement, (p, on) -> {
            p.twistDrive.positionDrive = on ? twist : !twist;
            p.swingDrive.positionDrive = on ? swing : !swing;
            p.slerpDrive.positionDrive = on ? twist || swing : !(twist || swing);
        });
    }

    /** UE's {@code SetAllMotorsAngularVelocityDrive}: as the position drive, toward the target spin. */
    public void setAllMotorsAngularVelocityDrive(boolean swing, boolean twist, boolean skipCustomPhysicsType) {
        motors(skipCustomPhysicsType, null, false, (p, on) -> {
            p.twistDrive.velocityDrive = on ? twist : !twist;
            p.swingDrive.velocityDrive = on ? swing : !swing;
            p.slerpDrive.velocityDrive = on ? twist || swing : !(twist || swing);
        });
    }

    /** UE's {@code SetNamedMotorsAngularVelocityDrive}. */
    public void setNamedMotorsAngularVelocityDrive(
            boolean swing, boolean twist, Collection<String> bones, boolean setOthersToComplement) {
        motors(false, bones, setOthersToComplement, (p, on) -> {
            p.twistDrive.velocityDrive = on ? twist : !twist;
            p.swingDrive.velocityDrive = on ? swing : !swing;
            p.slerpDrive.velocityDrive = on ? twist || swing : !(twist || swing);
        });
    }

    /**
     * UE's {@code SetAllMotorsAngularDriveParams}: every joint's angular drives — slerp, twist and swing — on
     * {@code spring}, the most force they use {@code forceLimit} (0 for no limit). UE's takes a stiffness and a
     * damping; ours the asset's spring, a frequency and damping ratio or a physical stiffness and damping (doc 56 §17.2).
     */
    public void setAllMotorsAngularDriveParams(SpringSetting spring, float forceLimit, boolean skipCustomPhysicsType) {
        motors(skipCustomPhysicsType, null, false, (p, on) -> {
            for (DriveSettings drive : List.of(p.slerpDrive, p.twistDrive, p.swingDrive)) {
                drive.spring.set(spring);
                drive.maxForce = Math.max(0, forceLimit);
            }
        });
    }

    @FunctionalInterface
    private interface MotorChange {
        /** {@code named}: the joint is one asked for (always, for all of them); off, the complement's */
        void apply(ConstraintProfile running, boolean named);
    }

    private void motors(
            boolean skipCustomPhysicsType, @Nullable Collection<String> bones, boolean complement, MotorChange change) {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        for (int i = 0; i < running.jointCount(); i++) {
            String child = running.jointSource(i).childBone;
            if (skipCustomPhysicsType) {
                int body = running.indexOf(child);
                if (body >= 0 && running.bodySource(body).physicsType != PhysicsType.DEFAULT) {
                    continue;
                }
            }
            boolean named = bones == null || bones.contains(child);
            if (!named && !complement) {
                continue;
            }
            change.apply(running.runningProfile(i), named);
            running.applyJoint(i);
        }
    }

    /**
     * UE's {@code BreakConstraint}: the joint named {@code bone} broken — its child body simulating first if it was not, and
     * every body under a broken joint let go into the physics with its own joint's drives off (UE's
     * {@code UpdateMeshForBrokenConstraints}) — then {@code impulse} at {@code hitLocation} on the bone's body. UE's
     * leaves a slerp drive on there (it turns off twist and swing only); ours turns every drive off.
     */
    public void breakConstraint(Vector3fc impulse, Vector3dc hitLocation, String bone) {
        PhysicsAssetInstance running = bodies();
        int joint = running == null ? -1 : running.jointIndexOf(bone);
        if (joint < 0 || running.joint(joint) == null) {
            return;
        }
        int child = running.indexOf(running.jointSource(joint).childBone);
        if (child >= 0 && !running.isSimulating(child)) {
            setBody(running, child, true);
        }
        running.breakJoint(joint);
        for (int j = 0; j < running.jointCount(); j++) {
            if (running.joint(j) == null) {
                forEachBodyBelow(running, running.jointSource(j).childBone, true, false, i -> {
                    if (!running.isSimulating(i)) {
                        setBody(running, i, true);
                    }
                    int own = running.jointIndexOf(running.bodySource(i).bone);
                    if (own >= 0 && running.joint(own) != null) {
                        ConstraintProfile p = running.runningProfile(own);
                        for (DriveSettings drive : List.of(
                                p.linearDriveX,
                                p.linearDriveY,
                                p.linearDriveZ,
                                p.slerpDrive,
                                p.twistDrive,
                                p.swingDrive)) {
                            drive.positionDrive = false;
                            drive.velocityDrive = false;
                        }
                        running.applyJoint(own);
                    }
                });
            }
        }
        addImpulseAtLocation(impulse, hitLocation, bone);
    }

    /**
     * UE's {@code SetAngularLimits}: the joint named {@code bone} held to {@code swing1}, {@code twist} (either way) and
     * {@code swing2} degrees — 0 locks that axis, 180 or more frees it.
     */
    public void setAngularLimits(String bone, float swing1, float twist, float swing2) {
        PhysicsAssetInstance running = bodies();
        int joint = running == null ? -1 : running.jointIndexOf(bone);
        if (joint < 0 || running.joint(joint) == null) {
            return;
        }
        ConstraintProfile p = running.runningProfile(joint);
        p.swing1Motion = limit(swing1);
        p.swing1Limit = swing1;
        p.twistMotion = limit(twist);
        p.lowerTwistLimit = -twist;
        p.upperTwistLimit = twist;
        p.swing2Motion = limit(swing2);
        p.swing2Limit = swing2;
        running.applyJoint(joint);
    }

    private static JointMotion limit(float degrees) {
        return degrees == 0 ? JointMotion.LOCKED : degrees >= 180 ? JointMotion.FREE : JointMotion.LIMITED;
    }

    /**
     * UE's {@code GetCurrentJointAngles}: the joint named {@code bone}'s angles now, radians into {@code out}, as its limits
     * measure them; false, and {@code out} as it was, for none or a broken one.
     */
    public boolean currentJointAngles(String bone, JointAngles out) {
        PhysicsAssetInstance running = instance;
        int joint = running == null ? -1 : running.jointIndexOf(bone);
        return joint >= 0 && running.jointAngles(joint, out);
    }

    /**
     * UE's {@code GetBodyTargetTransform}: where {@code owner}'s pull aims a bone's body, in the world — where the animation
     * has the bone as of the last tick — or, for a body it does not pull, where its bone is drawn; false, and {@code dest}
     * as it was, for no body.
     */
    public boolean bodyTargetTransform(Object owner, String bone, Matrix4d dest) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : running.indexOf(bone);
        if (body < 0) {
            return false;
        }
        Pull pull = pullOf(owner, body);
        ModelPose pose = pull != null && animation != null ? animation : host.modelPose();
        int joint = running.boneOf(body);
        if (pose == null || joint >= pose.size()) {
            return false;
        }
        host.modelToWorld(dest, pose == animation ? 1f : scene == null ? 1f : scene.partialTick());
        dest.mul(new Matrix4d(pose.matrix(joint)));
        return true;
    }

    // ---- each tick and each frame ----------------------------------------------------------------------------------

    /** Whether anything is simulated into the pose now. */
    public boolean isBlending() {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return false;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isSimulating(i) && !running.isDisabled(i) && (blendPhysics || blendWeights[i] > 0)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A ragdoll is the whole body down — its root body simulating — with nothing driving it to the animation: one pulled
     * there, or with its joints' motors aimed at it ({@code bUpdateJointsFromAnimation}), is alive (an active ragdoll, a
     * hit reaction), and one with only an arm or the hair simulating would leave them hanging in the air if held while it
     * walked on.
     */
    @Override
    public PhysicsScene.Ragdoll ragdoll() {
        PhysicsAssetInstance running = instance;
        // the scene asks this first each tick, before any body is held, let go or stepped
        if (running != null) {
            noticeDestroyed(running);
        }
        int root = running == null || !pulls.isEmpty() ? -1 : bodyOf(running, null);
        if (root < 0
                || !running.isSimulating(root)
                || running.isDisabled(root)
                || updateJointsFromAnimation && anyDrivenToAnAngle(running)) {
            return PhysicsScene.Ragdoll.NONE;
        }
        // the root's alone: its joints keep a ragdoll's bodies one island, and Box3D sleeps and wakes islands whole
        return running.isHeld() || !running.body(root).isAwake()
                ? PhysicsScene.Ragdoll.RESTING
                : PhysicsScene.Ragdoll.MOVING;
    }

    private static boolean anyDrivenToAnAngle(PhysicsAssetInstance running) {
        for (int i = 0; i < running.jointCount(); i++) {
            if (running.joint(i) != null && drivenToAnAngle(running.runningProfile(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a joint has an angular position drive — one {@code bUpdateJointsFromAnimation} aims. */
    private static boolean drivenToAnAngle(ConstraintProfile p) {
        return p.angularDriveMode == com.lowdragmc.entitystudio.core.physics.AngularDriveMode.SLERP
                ? p.slerpDrive.positionDrive
                : p.twistDrive.positionDrive || p.swingDrive.positionDrive;
    }

    @Override
    public float ragdollSpeed() {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return 0;
        }
        Vector3f velocity = new Vector3f();
        float fastest = 0;
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isLive(i) && running.isSimulating(i) && !running.isDisabled(i)) {
                fastest = Math.max(
                        fastest, running.body(i).linearVelocity(velocity).lengthSquared());
            }
        }
        return (float) Math.sqrt(fastest);
    }

    @Override
    public boolean holdRagdoll() {
        if (instance == null || !forces.isEmpty()) {
            return false;
        }
        instance.hold();
        return true;
    }

    @Override
    public void releaseRagdoll() {
        if (instance != null) {
            instance.release();
        }
    }

    /** Whether the level's limit on moving ragdolls holds its bodies where they lie (doc 56 §20.13). */
    public boolean isHeld() {
        return instance != null && instance.isHeld();
    }

    /** What pulls a body to the animation, as {@link #forEachPull} lists it. */
    public interface PullVisitor {
        void pull(Object owner, String bone, PhysicalAnimationSettings data, float strength);
    }

    /** Every pull on the bodies, each owner's on each body: for a debugger. */
    public void forEachPull(PullVisitor visitor) {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return;
        }
        for (Pull pull : pulls) {
            visitor.pull(pull.owner, running.bodySource(pull.body).bone, pull.data, pull.strength);
        }
    }

    /**
     * What the animation asks of the bodies before the tick, at its pose: the bodies that do not simulate to where it has
     * their bones, reached over the tick (UE's {@code UpdateKinematicBonesToAnim}); the pulls and, with
     * {@code bUpdateJointsFromAnimation}, the joints' drives aimed at it; and the forces asked for, as the tick's impulses.
     */
    @Override
    public void beforeTick(float tickSeconds) {
        PhysicsAssetInstance running = instance;
        Skeleton skeleton = builtOn;
        LocalPose local = host.animationPose();
        if (running == null || skeleton == null) {
            return;
        }
        noticeDestroyed(running);
        noticeTeleport();
        for (Push push : forces) {
            if (!pushed(running, push.body)) {
                continue;
            }
            Body body = running.body(push.body);
            Vector3f impulse = push.amount.mul(tickSeconds);
            if (push.torque) {
                body.applyAngularImpulse(impulse.x, impulse.y, impulse.z);
            } else if (push.at == null) {
                body.applyLinearImpulseToCenter(impulse.x, impulse.y, impulse.z);
            } else {
                body.applyLinearImpulse(impulse.x, impulse.y, impulse.z, push.at.x, push.at.y, push.at.z);
            }
        }
        forces.clear();
        boolean follow = kinematicBonesUpdate != KinematicBonesUpdate.SKIP_ALL_BONES;
        boolean fades = running.fadesGravity();
        if (local == null
                || local.size() != skeleton.jointCount()
                || !follow && pulls.isEmpty() && !updateJointsFromAnimation && !fades) {
            return;
        }
        if (animation == null || animation.size() != skeleton.jointCount()) {
            animation = new ModelPose(skeleton.jointCount());
        }
        animation.computeFrom(skeleton, local);
        host.modelToWorld(modelToWorld, 1f);
        if (follow) {
            running.setKinematicTargets(animation, modelToWorld, tickSeconds);
        }
        if (fades) {
            running.fadeGravity(animation, modelToWorld);
        }
        if (!pulls.isEmpty()) {
            aimPulls(running, animation, tickSeconds);
        }
        if (updateJointsFromAnimation) {
            aimJoints(running, skeleton, animation);
        }
    }

    @Override
    public void afterTick() {
        madeMoving = null;
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return;
        }
        running.afterStep(
                joint -> brokenJoints.add(running.jointSource(joint)),
                joint -> deformedJoints.add(running.jointSource(joint)));
        if (!brokenJoints.isEmpty() || !deformedJoints.isEmpty()) {
            // told once the step's work is done: a listener may take the bodies away (its entity removed)
            List<PhysicsConstraint> told = List.copyOf(brokenJoints);
            List<PhysicsConstraint> bent = List.copyOf(deformedJoints);
            brokenJoints.clear();
            deformedJoints.clear();
            for (PhysicsConstraint source : told) {
                host.constraintBroken(assetIndexOf(source), jointName(source));
            }
            for (PhysicsConstraint source : bent) {
                host.plasticDeformation(assetIndexOf(source), jointName(source));
            }
            if (instance != running) {
                return; // a listener took the bodies away: nothing left to look at
            }
        }
        PhysicsWake.Watch wakes = host.wakeWatch();
        if (wakes != null && wakes.wantsLook()) {
            wakes.look(
                    running.bodyCount(),
                    i -> running.isLive(i)
                                    && running.isSimulating(i)
                                    && !running.isDisabled(i)
                                    && PhysicsWake.counts(running.body(i))
                            ? running.body(i)
                            : null,
                    i -> running.bodySource(i).bone);
        }
    }

    private final List<PhysicsConstraint> brokenJoints = new ArrayList<>();
    private final List<PhysicsConstraint> deformedJoints = new ArrayList<>();

    /** The asset's index of one of its constraints — by identity: two alike are still two. */
    private int assetIndexOf(PhysicsConstraint source) {
        PhysicsAsset of = asset;
        for (int i = 0; of != null && i < of.constraints.size(); i++) {
            if (of.constraints.get(i) == source) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The simulated bodies blended into the pose drawn — UE's {@code PerformBlendPhysicsBones}: bone by bone, a body
     * that simulates is taken relative to its parent's place as the physics has it (UE's {@code WorldBoneTMs}: a body's
     * own transform, else the animation's local on its parent's place), mixed with the animation's local transform by
     * its weight (whole with {@code bBlendPhysics}), and model space worked out again from the mixed locals. So a
     * weight in between keeps every joint together, as UE notes. A kinematic body's place is its own too, where UE
     * chains the animation: ours are drawn a tick behind the animation, so a simulated child measured against where the
     * animation has its parent now would hang off its joint. The animation's own pose is only read, so this can run
     * again in the same frame once the scene has stepped. Nothing when nothing simulates.
     */
    public void blend() {
        PhysicsAssetInstance running = instance;
        Skeleton skeleton = builtOn;
        LocalPose local = host.animationPose();
        ModelPose pose = host.modelPose();
        if (running == null
                || skeleton == null
                || scene == null
                || local == null
                || pose == null
                || skeleton != host.poseSkeleton()
                || pose.size() != skeleton.jointCount()
                || local.size() != pose.size()
                || !isBlending()) {
            return;
        }
        float partial = scene.partialTick();
        host.modelToWorld(modelToWorld, partial);
        AffineInverse.of(modelToWorld, worldToModel);
        Rotations.of(worldToModelF.set(worldToModel), toModel);
        if (places.length != pose.size()) {
            places = new Matrix4f[pose.size()];
            animationPlaces = new Matrix4f[pose.size()];
            for (int i = 0; i < places.length; i++) {
                places[i] = new Matrix4f();
                animationPlaces[i] = new Matrix4f();
            }
            placed = new boolean[pose.size()];
            animationPlaced = new boolean[pose.size()];
        }
        Arrays.fill(placed, false);
        Arrays.fill(animationPlaced, false);
        for (int i = 0; i < pose.size(); i++) {
            int parent = skeleton.joint(i).parent();
            local.getTranslation(i, at);
            local.getRotation(i, turn);
            local.getScale(i, scale);
            int body = bodyOfJoint[i];
            if (body >= 0 && !running.isLive(body)) {
                body = -1;
            }
            if (body >= 0) {
                running.readBody(body, partial, bodyAt, bodyTurn);
                worldToModel.transformPosition(bodyAt);
                modelTurn.set(toModel).mul(bodyTurn);
                // the bone's own scale kept: a body has none, and what hangs from the bone hangs at it
                animationPlace(skeleton, local, i).getScale(boneScale);
                places[i].translationRotateScale(
                        (float) bodyAt.x,
                        (float) bodyAt.y,
                        (float) bodyAt.z,
                        modelTurn.x,
                        modelTurn.y,
                        modelTurn.z,
                        modelTurn.w,
                        boneScale.x,
                        boneScale.y,
                        boneScale.z);
                placed[i] = true;
            }
            boolean off = body >= 0 && running.isDisabled(body);
            float weight = body < 0 || !running.isSimulating(body) || off ? 0 : blendPhysics ? 1 : blendWeights[body];
            if (weight > 0) {
                physicsAt.set((float) bodyAt.x, (float) bodyAt.y, (float) bodyAt.z);
                if (parent >= 0) {
                    Matrix4f parentPlace = place(skeleton, local, parent);
                    AffineInverse.of(parentPlace, parentInverse).transformPosition(physicsAt);
                    Rotations.of(parentPlace, parentTurn).conjugate().mul(modelTurn, modelTurn);
                }
                at.lerp(physicsAt, weight);
                turn.nlerp(modelTurn, weight);
            }
            Matrix4f m = pose.matrix(i).translationRotateScale(at, turn, scale);
            if (off) {
                // as UE: a body switched off leaves its bone where the animation has it in the model, not hanging off a
                // parent the physics moved, though it is still the place its own children hang from
                m.set(animationPlace(skeleton, local, i));
            } else if (parent >= 0) {
                pose.matrix(parent).mulAffine(m, m);
            }
        }
    }

    /** Where the animation alone has a joint in model space; worked out once a blend, as {@link #place} is. */
    private Matrix4f animationPlace(Skeleton skeleton, LocalPose local, int joint) {
        if (!animationPlaced[joint]) {
            int parent = skeleton.joint(joint).parent();
            local.getTranslation(joint, placeAt);
            local.getRotation(joint, placeTurn);
            local.getScale(joint, placeScale);
            Matrix4f own = animationPlaces[joint].translationRotateScale(placeAt, placeTurn, placeScale);
            if (parent >= 0) {
                animationPlace(skeleton, local, parent).mulAffine(own, own);
            }
            animationPlaced[joint] = true;
        }
        return animationPlaces[joint];
    }

    /** UE's {@code UpdateWorldBoneTM}: a bone with no body placed by the animation on its parent's place, from the model's root. */
    private Matrix4f place(Skeleton skeleton, LocalPose local, int joint) {
        if (!placed[joint]) {
            int parent = skeleton.joint(joint).parent();
            local.getTranslation(joint, placeAt);
            local.getRotation(joint, placeTurn);
            local.getScale(joint, placeScale);
            Matrix4f own = places[joint].translationRotateScale(placeAt, placeTurn, placeScale);
            if (parent >= 0) {
                place(skeleton, local, parent).mulAffine(own, own);
            }
            placed[joint] = true;
        }
        return places[joint];
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /**
     * The body of {@code bone} — none or blank the root body, UE's None — the bodies made now if they are not; null when
     * they cannot be, or it is gone.
     */
    @Nullable
    public Body bodyOfBone(@Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int index = running == null ? -1 : bodyOf(running, bone == null || bone.isBlank() ? null : bone);
        return index >= 0 && running.isLive(index) ? running.body(index) : null;
    }

    private int bodyOf(PhysicsAssetInstance running, @Nullable String bone) {
        if (bone != null) {
            return running.indexOf(bone);
        }
        String root = rootBone(running);
        return root == null ? -1 : running.indexOf(root);
    }

    @Nullable
    private String rootBone(PhysicsAssetInstance running) {
        int first = -1;
        for (int i = 0; i < running.bodyCount(); i++) {
            if (first < 0 || running.boneOf(i) < running.boneOf(first)) {
                first = i;
            }
        }
        return first < 0 ? null : running.bodySource(first).bone;
    }

    /**
     * UE's {@code ForEachBodyBelow}: the bodies on the bone and every bone under it in the rig, the asset's Simulated and
     * Kinematic ones left out with {@code skipCustomPhysicsType}; a bone named null with {@code includeSelf} and nothing
     * skipped is every body, otherwise none (UE's {@code NAME_None} is no bone). Bodies gone are left out. How many it did.
     */
    private int forEachBodyBelow(
            PhysicsAssetInstance running,
            @Nullable String bone,
            boolean includeSelf,
            boolean skipCustomPhysicsType,
            IntConsumer action) {
        Skeleton skeleton = builtOn;
        boolean every = bone == null && includeSelf && !skipCustomPhysicsType;
        int top = bone == null || skeleton == null ? -1 : skeleton.indexOf(bone);
        if (!every && top < 0) {
            return 0;
        }
        int done = 0;
        for (int i = 0; i < running.bodyCount(); i++) {
            int joint = running.boneOf(i);
            if (!running.isLive(i)
                    || !every && !(joint == top ? includeSelf : isBelow(skeleton, joint, top))
                    || skipCustomPhysicsType && running.bodySource(i).physicsType != PhysicsType.DEFAULT) {
                continue;
            }
            action.accept(i);
            done++;
        }
        return done;
    }

    private static boolean isBelow(Skeleton skeleton, int joint, int above) {
        for (int j = skeleton.joint(joint).parent();
                j >= 0;
                j = skeleton.joint(j).parent()) {
            if (j == above) {
                return true;
            }
        }
        return false;
    }

    private static float clamp(float weight) {
        return Math.max(0, Math.min(1, weight));
    }
}
