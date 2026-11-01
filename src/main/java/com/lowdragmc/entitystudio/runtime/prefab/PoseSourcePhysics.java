package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsScene;
import com.lowdragmc.minebox3d.physics.AngularDriveMode;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintDrive;
import com.lowdragmc.minebox3d.physics.ConstraintJoint;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.ConstraintMotion;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * <b>The physics half of a pose source</b> — UE's skeletal mesh component's (doc 56 §7.1, §17.13): its physics asset made
 * real in a scene, which bodies simulate and how much of each the pose takes, the bodies that do not simulate moved to the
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

        /** Where model space is in the world. */
        void modelToWorld(Matrix4d dest);
    }

    /** How far (blocks) the source may get from the world pulls' anchor before it is moved along */
    private static final double REANCHOR = 64;
    /** A target that moves less than this (squared speed, or a turn's cosine off 1) leaves a sleeping body asleep */
    private static final float MOVED = 1e-6f;

    private record Push(int body, Vector3f amount, @Nullable Vector3d at) {
    }

    /** A body pulled toward where the animation has it (UE's physical animation, doc 56 §7.2), by a drive joint of its own */
    private static final class Pull {
        final int body;
        final PhysicalAnimationSettings data;
        final ConstraintJoint joint;
        /** The body above it the pull is relative to (local); -1 for the world */
        final int above;
        /** Last tick's target, for how fast the target moves */
        final Vector3d lastAt = new Vector3d();
        final Quaternionf lastTurn = new Quaternionf();
        boolean aimed;

        Pull(int body, PhysicalAnimationSettings data, ConstraintJoint joint, int above) {
            this.body = body;
            this.data = data;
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
    private final List<Pull> pulls = new ArrayList<>();
    /** What a world-mode pull is anchored to: a static body where the source was when the first pull was made */
    @Nullable
    private Body anchor;
    private final Vector3d anchorAt = new Vector3d();
    /** UE's {@code SetStrengthMultiplyer} */
    private float pullStrength = 1;
    /** UE's {@code bUpdateJointsFromAnimation}: joints with an angular position drive aim at the animation's angle */
    private boolean updateJointsFromAnimation;
    /** By joint, the turn last aimed at, so a new one can wake its bodies */
    private float[] jointAims = new float[0];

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
    /** By joint, where the physics has it in model space this blend (UE's {@code WorldBoneTMs}), and whether it is worked out */
    private Matrix4f[] places = new Matrix4f[0];
    private boolean[] placed = new boolean[0];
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
        ModelPose pose = host.modelPose();
        if (instance != null || scene == null || asset == null || skeleton == null || pose == null
                || pose.size() != skeleton.jointCount()) {
            return instance;
        }
        PhysicsAssetInstance.Settings settings = new PhysicsAssetInstance.Settings();
        settings.simulate = simulatePhysics;
        settings.constraintProfile = constraintProfile;
        settings.materials = materials;
        host.modelToWorld(modelToWorld);
        instance = PhysicsAssetInstance.create(scene.world(), asset, skeleton, pose, modelToWorld, settings);
        builtOn = skeleton;
        blendWeights = new float[instance.bodyCount()];
        for (int i = 0; i < blendWeights.length; i++) {
            blendWeights[i] = instance.isSimulating(i) ? 1 : 0;
        }
        bodyOfJoint = new int[skeleton.jointCount()];
        Arrays.fill(bodyOfJoint, -1);
        for (int i = 0; i < instance.bodyCount(); i++) {
            bodyOfJoint[instance.boneOf(i)] = i;
        }
        scene.add(this);
        return instance;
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
    public void setAllBodiesBelowSimulatePhysics(String bone, boolean simulate, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBelow(running, bone, includeSelf, i -> setBody(running, i, simulate));
        }
    }

    /** UE's {@code SetBodySimulatePhysics}. */
    public void setBodySimulatePhysics(String bone, boolean simulate) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : running.indexOf(bone);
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
        running.setSimulating(body, simulate);
        blendWeights[body] = simulate ? 1 : 0;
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
    public void setAllBodiesBelowPhysicsBlendWeight(String bone, float weight, boolean skipCustomPhysicsType,
                                                    boolean includeSelf) {
        blendPhysics = false;
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBelow(running, bone, includeSelf, i -> {
                if (!skipCustomPhysicsType || running.bodySource(i).physicsType == PhysicsType.DEFAULT) {
                    blendWeights[i] = clamp(weight);
                }
            });
        }
    }

    public float bodyBlendWeight(String bone) {
        PhysicsAssetInstance running = instance;
        int body = running == null ? -1 : running.indexOf(bone);
        return body < 0 ? 0 : blendWeights[body];
    }

    // ---- pushing ---------------------------------------------------------------------------------------------------

    /** UE's {@code AddImpulse}: through the body's centre; {@code velocityChange} takes it as a change of speed, its mass aside. */
    public void addImpulse(Vector3fc impulse, @Nullable String bone, boolean velocityChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isSimulating(body)) {
            Body b = running.body(body);
            float scale = velocityChange ? b.mass() : 1;
            b.applyLinearImpulseToCenter(impulse.x() * scale, impulse.y() * scale, impulse.z() * scale);
        }
    }

    /** UE's {@code AddImpulseAtLocation}: at a point in the world, so it turns the body too. */
    public void addImpulseAtLocation(Vector3fc impulse, Vector3dc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0 && running.isSimulating(body)) {
            running.body(body).applyLinearImpulse(impulse.x(), impulse.y(), impulse.z(), location.x(), location.y(), location.z());
        }
    }

    /** UE's {@code AddImpulseToAllBodiesBelow}. */
    public void addImpulseToAllBodiesBelow(Vector3fc impulse, @Nullable String bone, boolean velocityChange, boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        String from = bone != null ? bone : rootBone(running);
        if (from != null) {
            forEachBelow(running, from, includeSelf, i -> addImpulse(impulse, running.bodySource(i).bone, velocityChange));
        }
    }

    /** UE's {@code AddForce}: for the next tick; {@code accelerationChange} takes it as an acceleration, its mass aside. */
    public void addForce(Vector3fc force, @Nullable String bone, boolean accelerationChange) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            float scale = accelerationChange ? running.body(body).mass() : 1;
            forces.add(new Push(body, new Vector3f(force).mul(scale), null));
        }
    }

    /** UE's {@code AddForceAtLocation}. */
    public void addForceAtLocation(Vector3fc force, Vector3dc location, @Nullable String bone) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : bodyOf(running, bone);
        if (body >= 0) {
            forces.add(new Push(body, new Vector3f(force), new Vector3d(location)));
        }
    }

    /**
     * The source was teleported from {@code before} to where it is now — UE's {@code ETeleportType::TeleportPhysics}
     * ({@code PhysAnim.cpp:555-700}): every body, simulated too, moved along by as much, keeping its speed — not dragged
     * there over a tick and swung by it. UE puts each where the pose has it; that pose is ours interpolated between ticks, so
     * the bodies are moved by the source's move instead, exactly where they were relative to it. The pulls start their
     * speed afresh.
     */
    public void teleport(Matrix4dc before) {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return;
        }
        host.modelToWorld(modelToWorld);
        Matrix4d move = new Matrix4d(modelToWorld).mul(new Matrix4d(before).invertAffine());
        Quaternionf by = new Matrix4f(move).getNormalizedRotation(new Quaternionf());
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        for (int i = 0; i < running.bodyCount(); i++) {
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
    }

    /** UE's {@code WakeAllRigidBodies}. */
    public void wakeAllRigidBodies() {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            for (int i = 0; i < running.bodyCount(); i++) {
                running.body(i).setAwake(true);
            }
        }
    }

    // ---- pulled toward the animation (UE's physical animation) ---------------------------------------------------

    /**
     * A body pulled toward where the animation has it, by {@code data} — what UE's {@code UPhysicalAnimationComponent::
     * ApplyPhysicalAnimationSettings} does, the way Physics Control does it (doc 56 §7.2): a drive joint on the body itself,
     * to the world (world mode: position and orientation) or to the nearest body above it (local mode: the orientation
     * only, that body not pushed back — UE's target is kinematic). Null, or settings that pull nothing, take the pull away.
     */
    public void setPhysicalAnimation(String bone, @Nullable PhysicalAnimationSettings data) {
        PhysicsAssetInstance running = bodies();
        int body = running == null ? -1 : running.indexOf(bone);
        if (body < 0) {
            return;
        }
        Pull old = pullOf(body);
        if (old != null && old.data.equals(data)) {
            return;
        }
        if (old != null) {
            if (old.joint.isValid()) {
                // let go of where it was held, even asleep there
                old.joint.destroy(true);
            }
            pulls.remove(old);
        }
        if (data == null || !pulls(data)) {
            return;
        }
        int above = data.local ? bodyAbove(running, body) : -1;
        Body from = above >= 0 ? running.body(above) : anchor(running);
        ConstraintJointDef def = new ConstraintJointDef().bodies(from, running.body(body)).collideConnected(true);
        pullSettings(data, def.settings);
        Pull pull = new Pull(body, data.copy(), running.world().createJoint(def), above);
        pulls.add(pull);
        running.body(body).setAwake(true);
    }

    /** UE's {@code ApplyPhysicalAnimationSettingsBelow}; a bone named null with {@code includeSelf} is every body. */
    public void applyPhysicalAnimationSettingsBelow(@Nullable String bone, @Nullable PhysicalAnimationSettings data,
                                                    boolean includeSelf) {
        PhysicsAssetInstance running = bodies();
        if (running != null) {
            forEachBodyBelow(running, bone, includeSelf, i -> setPhysicalAnimation(running.bodySource(i).bone, data));
        }
    }

    /**
     * UE's {@code ApplyPhysicalAnimationProfileBelow}: each body at and under a bone (null: every one) pulled as the asset's
     * profile has it; one the profile leaves out let go with {@code clearNotFound}, else left as it is.
     */
    public void applyPhysicalAnimationProfileBelow(@Nullable String bone, @Nullable String profile, boolean includeSelf,
                                                   boolean clearNotFound) {
        PhysicsAssetInstance running = bodies();
        if (running == null) {
            return;
        }
        forEachBodyBelow(running, bone, includeSelf, i -> {
            PhysicalAnimationSettings data = profile == null ? null : running.bodySource(i).physicalAnimation.get(profile);
            if (data != null || clearNotFound) {
                setPhysicalAnimation(running.bodySource(i).bone, data);
            }
        });
    }

    @Nullable
    public PhysicalAnimationSettings physicalAnimation(String bone) {
        PhysicsAssetInstance running = instance;
        Pull pull = running == null ? null : pullOf(running.indexOf(bone));
        return pull == null ? null : pull.data;
    }

    /** UE's {@code SetStrengthMultiplyer}: every pull's springs scaled by it. */
    public void setPhysicalAnimationStrength(float multiplier) {
        if (multiplier == pullStrength) {
            return;
        }
        pullStrength = Math.max(0, multiplier);
        ConstraintJointSettings settings = new ConstraintJointSettings();
        for (Pull pull : pulls) {
            if (pull.joint.isValid()) {
                pullSettings(pull.data, settings);
                pull.joint.setSettings(settings);
                pull.joint.wakeBodies();
            }
        }
    }

    /** UE's {@code bUpdateJointsFromAnimation}: a joint whose angular drive pulls to a position aims at the animation's angle. */
    public void setUpdateJointsFromAnimation(boolean update) {
        if (update == updateJointsFromAnimation) {
            return;
        }
        updateJointsFromAnimation = update;
        if (!update && instance != null) {
            // the profiles' own targets back
            instance.setProfile(constraintProfile, true);
        }
    }

    private boolean pulls(PhysicalAnimationSettings data) {
        return data.orientation.springConstant() > 0 || data.orientation.damperConstant() > 0
                || !data.local && (data.position.springConstant() > 0 || data.position.damperConstant() > 0);
    }

    /** Free on every axis; the orientation drive, and in world mode the position's, as the settings write them. */
    private void pullSettings(PhysicalAnimationSettings data, ConstraintJointSettings s) {
        s.linearMotionX = s.linearMotionY = s.linearMotionZ = ConstraintMotion.FREE;
        s.swing1Motion = s.swing2Motion = s.twistMotion = ConstraintMotion.FREE;
        s.angularDriveMode = AngularDriveMode.SLERP;
        drive(s.slerpDrive, data.orientation, data.maxAngularForce);
        for (ConstraintDrive linear : List.of(s.linearDriveX, s.linearDriveY, s.linearDriveZ)) {
            if (data.local) {
                linear.positionDrive = false;
                linear.velocityDrive = false;
            } else {
                drive(linear, data.position, data.maxLinearForce);
            }
        }
        s.parentInverseMassScale = 0;
    }

    /** UE's {@code SetMotorStrength}: the strength scales the force limit too. */
    private void drive(ConstraintDrive drive, SpringSetting spring, float maxForce) {
        drive.stiffness = Math.max(0, spring.springConstant()) * pullStrength;
        drive.damping = Math.max(0, spring.damperConstant()) * pullStrength;
        drive.positionDrive = drive.stiffness > 0;
        drive.velocityDrive = drive.damping > 0;
        drive.accelerationMode = spring.perUnitMass();
        drive.maxForce = Math.max(0, maxForce) * pullStrength;
    }

    @Nullable
    private Pull pullOf(int body) {
        for (Pull pull : pulls) {
            if (pull.body == body) {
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
        for (int j = skeleton.joint(running.boneOf(body)).parent(); j >= 0; j = skeleton.joint(j).parent()) {
            if (bodyOfJoint[j] >= 0) {
                return bodyOfJoint[j];
            }
        }
        return -1;
    }

    /** The static body world-mode pulls hang from, where the source is (a float target stays precise near it). */
    private Body anchor(PhysicsAssetInstance running) {
        if (anchor == null || !anchor.isValid()) {
            host.modelToWorld(modelToWorld);
            modelToWorld.getTranslation(anchorAt);
            anchor = running.world().createBody(new BodyDef().type(BodyType.STATIC).position(anchorAt).name("physical animation"));
        }
        return anchor;
    }

    /**
     * Each pull aimed at where the animation has its bone this tick — UE's target actor, there by {@code UpdateTargetActors}
     * ({@code PhysicalAnimationComponent.cpp:213-330}) — and moving as fast as the target moves: UE's kinematic target
     * carries that speed into the drive's damping, a static anchor has none of its own.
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
                pose.matrix(running.boneOf(pull.above)).getNormalizedRotation(turnTo).conjugate()
                        .mul(child.getNormalizedRotation(new Quaternionf()));
                at.zero();
            } else {
                modelToWorld.mul(new Matrix4d(child), bone);
                bone.getTranslation(at);
                new Matrix4f(bone).getNormalizedRotation(turnTo);
            }
            velocity.zero();
            spin.zero();
            if (pull.aimed) {
                velocity.set((float) (at.x - pull.lastAt.x), (float) (at.y - pull.lastAt.y), (float) (at.z - pull.lastAt.z))
                        .div(tickSeconds);
                spin(pull.lastTurn, turnTo, tickSeconds, spin);
            }
            // ⚠️ a new target does not wake a body asleep where the old one held it
            if (!pull.aimed || velocity.lengthSquared() > MOVED || spin.lengthSquared() > MOVED) {
                running.body(pull.body).setAwake(true);
            }
            pull.lastAt.set(at);
            pull.lastTurn.set(turnTo);
            pull.aimed = true;
            if (pull.above < 0) {
                at.sub(anchorAt);
            }
            pull.joint.setDriveTargets((float) at.x, (float) at.y, (float) at.z, velocity.x, velocity.y, velocity.z, turnTo,
                    spin.x, spin.y, spin.z);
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
     * UE's {@code UpdateRBJointMotors} ({@code PhysAnim.cpp:787-888}): every joint whose angular drive pulls to a position,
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
            ConstraintProfile p = running.appliedProfile(i);
            boolean driven = p.angularDriveMode == com.lowdragmc.entitystudio.core.physics.AngularDriveMode.SLERP
                    ? p.slerpDrive.positionDrive : p.twistDrive.positionDrive || p.swingDrive.positionDrive;
            if (joint == null || !joint.isValid() || !driven) {
                continue;
            }
            PhysicsConstraint source = running.jointSource(i);
            int child = skeleton.indexOf(source.childBone), parent = skeleton.indexOf(source.parentBone);
            if (child <= 0 || parent < 0 || !isBelow(skeleton, child, parent)) {
                continue;
            }
            pose.matrix(parent).getNormalizedRotation(a).mul(source.parentRotation);
            pose.matrix(child).getNormalizedRotation(b).mul(source.childRotation);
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
            joint.setDriveTargets(p.linearPositionTarget.x, p.linearPositionTarget.y, p.linearPositionTarget.z,
                    p.linearVelocityTarget.x, p.linearVelocityTarget.y, p.linearVelocityTarget.z, a,
                    (float) Math.toRadians(p.angularVelocityTarget.x), (float) Math.toRadians(p.angularVelocityTarget.y),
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

    // ---- each tick and each frame ----------------------------------------------------------------------------------

    /** Whether anything is simulated into the pose now. */
    public boolean isBlending() {
        PhysicsAssetInstance running = instance;
        if (running == null) {
            return false;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            if (running.isSimulating(i) && (blendPhysics || blendWeights[i] > 0)) {
                return true;
            }
        }
        return false;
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
        for (Push push : forces) {
            Body body = running.body(push.body);
            Vector3f impulse = push.amount.mul(tickSeconds);
            if (!running.isSimulating(push.body)) {
                continue;
            }
            if (push.at == null) {
                body.applyLinearImpulseToCenter(impulse.x, impulse.y, impulse.z);
            } else {
                body.applyLinearImpulse(impulse.x, impulse.y, impulse.z, push.at.x, push.at.y, push.at.z);
            }
        }
        forces.clear();
        boolean follow = kinematicBonesUpdate != KinematicBonesUpdate.SKIP_ALL_BONES;
        if (local == null || local.size() != skeleton.jointCount() || !follow && pulls.isEmpty() && !updateJointsFromAnimation) {
            return;
        }
        if (animation == null || animation.size() != skeleton.jointCount()) {
            animation = new ModelPose(skeleton.jointCount());
        }
        animation.computeFrom(skeleton, local);
        host.modelToWorld(modelToWorld);
        if (follow) {
            running.setKinematicTargets(animation, modelToWorld, tickSeconds);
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
        if (instance != null) {
            instance.afterStep();
        }
    }

    /**
     * The simulated bodies blended into the pose drawn — UE's {@code PerformBlendPhysicsBones} ({@code PhysAnim.cpp:145-394}):
     * bone by bone, a body that simulates is taken relative to its parent's place as the physics has it (UE's
     * {@code WorldBoneTMs}: a body's own transform, else the animation's local on its parent's place, {@code :110-140, 266,
     * 332-336}), mixed with the animation's local transform by its weight (whole with {@code bBlendPhysics}), and model space
     * worked out again from the mixed locals. So a weight between keeps every joint together (UE's note at {@code :215}). A
     * kinematic body's place is its own too, where UE chains the animation: ours are drawn a tick behind the animation, so a
     * simulated child measured against where the animation has its parent now would hang off its joint. The animation's own
     * pose is only read, so this can run again in the same frame once the scene has stepped. Nothing when nothing simulates.
     */
    public void blend() {
        PhysicsAssetInstance running = instance;
        Skeleton skeleton = builtOn;
        LocalPose local = host.animationPose();
        ModelPose pose = host.modelPose();
        if (running == null || skeleton == null || scene == null || local == null || pose == null
                || skeleton != host.poseSkeleton() || pose.size() != skeleton.jointCount() || local.size() != pose.size()
                || !isBlending()) {
            return;
        }
        host.modelToWorld(modelToWorld);
        modelToWorld.invertAffine(worldToModel);
        worldToModelF.set(worldToModel).getNormalizedRotation(toModel);
        float partial = scene.partialTick();
        if (places.length != pose.size()) {
            places = new Matrix4f[pose.size()];
            for (int i = 0; i < places.length; i++) {
                places[i] = new Matrix4f();
            }
            placed = new boolean[pose.size()];
        }
        Arrays.fill(placed, false);
        for (int i = 0; i < pose.size(); i++) {
            int parent = skeleton.joint(i).parent();
            local.getTranslation(i, at);
            local.getRotation(i, turn);
            local.getScale(i, scale);
            int body = bodyOfJoint[i];
            if (body >= 0) {
                running.readBody(body, partial, bodyAt, bodyTurn);
                worldToModel.transformPosition(bodyAt);
                modelTurn.set(toModel).mul(bodyTurn);
                places[i].translationRotate((float) bodyAt.x, (float) bodyAt.y, (float) bodyAt.z, modelTurn);
                placed[i] = true;
            }
            float weight = body < 0 || !running.isSimulating(body) ? 0 : blendPhysics ? 1 : blendWeights[body];
            if (weight > 0) {
                physicsAt.set((float) bodyAt.x, (float) bodyAt.y, (float) bodyAt.z);
                if (parent >= 0) {
                    Matrix4f parentPlace = place(skeleton, local, parent);
                    parentPlace.invertAffine(parentInverse).transformPosition(physicsAt);
                    parentPlace.getNormalizedRotation(parentTurn).conjugate().mul(modelTurn, modelTurn);
                }
                at.lerp(physicsAt, weight);
                turn.nlerp(modelTurn, weight);
            }
            Matrix4f m = pose.matrix(i).translationRotateScale(at, turn, scale);
            if (parent >= 0) {
                pose.matrix(parent).mulAffine(m, m);
            }
        }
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

    /** UE: a bone named None is the root body — the first in the rig's order. */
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

    /** {@link #forEachBelow}, with UE's {@code NAME_None} and {@code bIncludeSelf}: every body. */
    private void forEachBodyBelow(PhysicsAssetInstance running, @Nullable String bone, boolean includeSelf, IntConsumer action) {
        if (bone != null) {
            forEachBelow(running, bone, includeSelf, action);
        } else if (includeSelf) {
            for (int i = 0; i < running.bodyCount(); i++) {
                action.accept(i);
            }
        }
    }

    /** UE's {@code ForEachBodyBelow}: the bodies on the bone and every bone under it in the rig. */
    private void forEachBelow(PhysicsAssetInstance running, String bone, boolean includeSelf, IntConsumer action) {
        Skeleton skeleton = builtOn;
        int top = skeleton == null ? -1 : skeleton.indexOf(bone);
        if (top < 0) {
            return;
        }
        for (int i = 0; i < running.bodyCount(); i++) {
            int joint = running.boneOf(i);
            if (joint == top ? includeSelf : isBelow(skeleton, joint, top)) {
                action.accept(i);
            }
        }
    }

    private static boolean isBelow(Skeleton skeleton, int joint, int above) {
        for (int j = skeleton.joint(joint).parent(); j >= 0; j = skeleton.joint(j).parent()) {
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
