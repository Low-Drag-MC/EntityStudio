package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.PhysicsCategories;
import com.lowdragmc.entitystudio.runtime.collision.ShapeGeometry;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.MovedBetweenTicks;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.ConstraintJointDef;
import com.lowdragmc.minebox3d.physics.ConstraintJointSettings;
import com.lowdragmc.minebox3d.physics.ConstraintMotion;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import com.lowdragmc.minebox3d.physics.SurfaceMaterial;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A rigid body made of the colliders under its object (doc 56 §21.7 #1–#2, #6–#9): Unreal's simulating primitive with
 * what is attached under it welded in, as Unity's {@code Rigidbody} — the colliders with physics on, on its object and
 * those below, up to one with a rigid body of its own. Its settings are Unreal's body instance's.
 *
 * <p>Simulating, the physics moves it and its object follows — and on the tree's root object, the entity follows it
 * (Unreal's root component simulating moves the actor). Not simulating, it follows its object — the animation, a
 * script, a bone — and pushes what it meets.
 *
 * <p>Where it runs: the server's is the one; its root body is a MineBox3D synced body, and a client's entity and root
 * object follow the copy MineBox3D keeps there ({@link SyncedRigidBodies}). A body on any other object is the side's
 * own on each side, not synced (Unreal replicates only the root body): what must be the same everywhere is an entity
 * of its own. Saved with the entity: the root body's place and motion.
 *
 * <p>On a living host a root body does not move the entity: vanilla moves it, and taking that over is game code, as in
 * Unreal (doc 56 §22). It follows the entity there, as a body that does not simulate, unless a mover has taken it as
 * its own (below): a car worn as a player's body.
 *
 * <p>Nor does a root body a mover names as its own ({@link MovementComponent#physicsBodyName} giving {@link #BODY_NAME},
 * doc 80 §11.11): a car whose body is its prefab's colliders. This makes it, remakes its shapes, weighs it and saves
 * it; on the physics backend ({@link #isMoversBody}), where the mover runs it in the physics — the server, the client
 * driving it — the mover takes it ({@link #takeForMover}), pushes it and puts the entity where it is; elsewhere the
 * entity is where the mover's frames say, and the body is the server's copy. Off that backend the body follows the
 * entity, as a body that does not simulate.
 */
@ScriptClass(category = "es_physics")
public class RigidBodyComponent extends ESComponent implements PhysicsScene.Participant, PhysicsWake.Source {

    public static final String TYPE = "rigid_body";
    /** What a synced root body is named: how a client tells ours apart ({@link SyncedRigidBodies}) */
    public static final String BODY_NAME = "es:rigid_body";

    private static final float TICK_SECONDS = 1 / 20f;
    /** Further than this in a tick is a teleport, not a sweep (doc 56 §20.7) */
    private static final double TELEPORT_DISTANCE = 8;

    // ---- Unreal's body instance, a primitive's Physics section ----

    @Configurable(name = "es.rigid_body.simulate_physics", tips = "es.rigid_body.simulate_physics.tips")
    private boolean simulatePhysics = true;

    @Configurable(name = "es.rigid_body.override_mass", tips = "es.rigid_body.override_mass.tips")
    private boolean overrideMass;

    @Configurable(name = "es.rigid_body.mass", tips = "es.rigid_body.mass.tips")
    @ConfigNumber(
            range = {0.001, 100000},
            wheel = 0.5)
    private float massKg = 100;

    @Configurable(name = "es.rigid_body.mass_scale", tips = "es.rigid_body.mass_scale.tips")
    @ConfigNumber(
            range = {0.001, 100},
            wheel = 0.05)
    private float massScale = 1;

    @Configurable(name = "es.rigid_body.com_nudge", tips = "es.rigid_body.com_nudge.tips")
    @ConfigNumber(
            range = {-16, 16},
            wheel = 0.01)
    private final Vector3f centerOfMassNudge = new Vector3f();

    @Configurable(name = "es.rigid_body.inertia_tensor_scale", tips = "es.rigid_body.inertia_tensor_scale.tips")
    @ConfigNumber(
            range = {0.001, 1000},
            wheel = 0.05)
    private final Vector3f inertiaTensorScale = new Vector3f(1, 1, 1);

    @Configurable(name = "es.rigid_body.linear_damping", tips = "es.rigid_body.linear_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    private float linearDamping = 0.01f;

    @Configurable(name = "es.rigid_body.angular_damping", tips = "es.rigid_body.angular_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    private float angularDamping;

    @Configurable(name = "es.rigid_body.enable_gravity", tips = "es.rigid_body.enable_gravity.tips")
    private boolean enableGravity = true;

    @Configurable(name = "es.rigid_body.use_ccd", tips = "es.rigid_body.use_ccd.tips")
    private boolean useCcd;

    @Configurable(name = "es.rigid_body.start_awake", tips = "es.rigid_body.start_awake.tips")
    private boolean startAwake = true;

    @Configurable(name = "es.rigid_body.physical_material", tips = "es.rigid_body.physical_material.tips")
    @ESAssetRef(ESAssetKinds.PHYSICAL_MATERIAL_ID)
    private AssetRef physicalMaterial = AssetRef.EMPTY;

    /** Unreal's Lock Position / Lock Rotation, on the level's axes */
    @Configurable(
            name = "es.rigid_body.lock_position",
            tips = "es.rigid_body.lock_position.tips",
            subConfigurable = true)
    private final Lock lockPosition = new Lock();

    @Configurable(
            name = "es.rigid_body.lock_rotation",
            tips = "es.rigid_body.lock_rotation.tips",
            subConfigurable = true)
    private final Lock lockRotation = new Lock();

    /** Three axes locked or not. */
    public static final class Lock implements IConfigurable {
        @Configurable(name = "es.rigid_body.axis.x")
        public boolean x;

        @Configurable(name = "es.rigid_body.axis.y")
        public boolean y;

        @Configurable(name = "es.rigid_body.axis.z")
        public boolean z;
    }

    // ---- what is running ----

    @Nullable
    private transient LevelPhysicsScene scene;
    /** This side's body; null for a client's root body, which is MineBox3D's copy of the server's */
    @Nullable
    private transient Body body;
    /** What the colliders under it were when its shapes were made */
    private transient Recipe builtFrom = new Recipe();
    /** What they are now, asked each tick */
    private transient Recipe wanted = new Recipe();
    /** The locks its body was last given, as {@link #locks} reads them */
    private transient int lockedWith;
    /** The static body its lock joint holds it to; null with none */
    @Nullable
    private transient Body lockAnchor;
    /** What it weighs as last weighed, in its own frame: what it weighs not simulating too */
    private final transient MassData weighed = new MassData();
    /** What its shapes weigh at a density of 1: their volume, centre and inertia, as they were made */
    private final transient MassData shapeMass = new MassData();
    /** The mover that has taken it on this side ({@link #takeForMover}); null with none */
    @Nullable
    private transient MoverHold heldBy;
    /** Driven to its object since the level's last steps */
    private transient boolean driven;
    /** Where it was last driven to, in the level; NaN before */
    private final transient Vector3d drivenAt = new Vector3d(Double.NaN, Double.NaN, Double.NaN);
    /** The root body's state read from the entity's save, put on the body when it is made */
    @Nullable
    private transient SavedState saved;
    /** A saved state was put on the body: a read of the same save again is not */
    private transient boolean restored;
    /**
     * Where this put the entity last, the root's while it simulates; NaN before. The entity elsewhere is a move from
     * outside — a teleport — and the body goes with it
     */
    private final transient Vector3d placedHost = new Vector3d(Double.NaN, Double.NaN, Double.NaN);
    /** On a client: the root's copy has come, or there is none to wait for ({@link #waitsForTheRoot}) */
    private transient boolean rootCame;

    private record SavedState(
            Vector3d position, Quaternionf rotation, Vector3f velocity, Vector3f spin, boolean awake) {

        boolean hasTurn() {
            return rotation.lengthSquared() > 1.0E-6f;
        }
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- which body ----

    /** Whether this is the tree's root object's: the entity's body. */
    public boolean isRoot() {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        return owner != null && tree != null && tree.root() == owner;
    }

    /**
     * Whether it moves the entity itself now: the root's, simulating, on a host neither vanilla nor a mover moves by it.
     */
    public boolean drivesEntity() {
        return hostEntity() != null && isRoot() && simulates() && heldBy == null;
    }

    /**
     * Whether a mover moves the entity by this body, on every side: the root's, on an entity whose mover is on the
     * physics backend and names its body as this one is named ({@link MovementComponent#physicsBodyName} giving
     * {@link #BODY_NAME}).
     *
     * @implNote Unreal's movement component whose updated primitive is this one, simulating: a car's
     *     ({@code UChaosVehicleMovementComponent::GetBodyInstance}, ChaosVehicleMovementComponent.cpp:1504).
     */
    public boolean isMoversBody() {
        MovementComponent mover = namingMover();
        return mover != null && mover.isPhysicsBackend();
    }

    /**
     * The mover that names this root's body as its own, on any backend: it moves the entity, and this body never does.
     * Off the physics backend the mover moves the entity without the physics, and this follows it there.
     */
    @Nullable
    private MovementComponent namingMover() {
        Entity host = hostEntity();
        if (host == null || !isRoot()) {
            return null;
        }
        MovementComponent mover = ESEntityRuntime.drivingMover(host);
        return mover != null
                        && mover.owner() != null
                        && mover.owner().tree() == tree()
                        && BODY_NAME.equals(mover.physicsBodyName())
                ? mover
                : null;
    }

    /** The rigid body on the root of {@code mover}'s tree, running: the one it may move its entity by; or null. */
    @Nullable
    public static RigidBodyComponent rootOf(MovementComponent mover) {
        ESObject at = mover.owner();
        RigidBodyComponent root = at == null ? null : at.root().getComponent(RigidBodyComponent.class);
        return root != null && root.isActive() ? root : null;
    }

    /**
     * Whether the root's body follows the entity rather than moves it: vanilla moves a living one, and a mover that
     * names it its own moves the entity unless it has taken the body here (off the physics backend, riding, or not
     * yet). Taken, it moves the entity, a living one too: a car worn as a player's body.
     */
    private boolean followsHost() {
        return isRoot() && heldBy == null && (hostEntity() instanceof LivingEntity || namingMover() != null);
    }

    /** Whether its body is one the physics moves, on this side. */
    private boolean simulates() {
        return simulatePhysics && !followsHost();
    }

    /**
     * Whether the entity is where this body is, as this side sees it: the server's simulating, which on a client is its
     * copy's say. A mover's body its mover has taken is one: the mover puts the entity where the body is, so a push on
     * the body is a push on the entity, and the mover is not pushed again.
     */
    public boolean movesEntityNow() {
        Body current = currentBody();
        return current != null && isRoot() && (heldBy != null || !livingRoot()) && simulatingOnItsSide(current);
    }

    /**
     * The body that stands for this one on this side, or null: the side's own, or on a client a root's copy of the
     * server's.
     */
    @Nullable
    public Body currentBody() {
        if (body != null && body.isValid()) {
            return body;
        }
        Level level = level();
        Entity host = hostEntity();
        if (level != null && level.isClientSide() && host != null && isRoot()) {
            return SyncedRigidBodies.replicaOf(level, host.getId());
        }
        return null;
    }

    /**
     * The body a script pushes and reads; null with none.
     *
     * @implNote Where Unreal's primitive's physics functions are.
     */
    @Nullable
    @ScriptCallable(pure = true)
    public PhysicsBody getPhysicsBody() {
        Body current = currentBody();
        return current == null ? null : PhysicsBody.of(current, level());
    }

    /** The rigid body {@code collider} is part of: the nearest above it, on its object or one up, running; or null. */
    @Nullable
    public static RigidBodyComponent holding(ColliderComponent collider) {
        for (ESObject at = collider.owner(); at != null; at = at.parent()) {
            RigidBodyComponent found = at.getComponent(RigidBodyComponent.class);
            if (found != null) {
                return found.isActive() ? found : null;
            }
        }
        return null;
    }

    // ---- each tick ----

    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null || !isActive()) {
            release();
            return;
        }
        Entity host = hostEntity();
        if (level.isClientSide() && isRoot() && host != null && heldBy == null) {
            if (body != null) {
                // given back, or made afresh since it was taken: the server's copy stands for it again
                release();
            }
            if (namingMover() == null) {
                followCopy(host, false);
            }
            return;
        }
        if (body == null && waitsForTheRoot(level)) {
            return;
        }
        if (!ensureBody(level)) {
            return;
        }
        if (heldBy != null) {
            return; // its mover moves it, and the entity by it
        }
        if (retype()) {
            weigh();
        }
        if (simulates()) {
            if (isRoot() && host != null) {
                carryOnTeleport(host);
            }
            follow(body, 1f, false);
        } else {
            drive();
        }
    }

    /**
     * Its body made as it begins play, where the tick would make it, so a Begin Play that pushes or weighs it finds it
     * — Unreal's primitive has its physics state from the moment it is registered, before the actor begins play.
     */
    @Override
    public void onBeginPlay() {
        Level level = level();
        if (level == null || body != null) {
            return;
        }
        if (level.isClientSide() && isRoot() && hostEntity() != null && heldBy == null) {
            return; // the server's copy stands for it
        }
        if (!waitsForTheRoot(level)) {
            ensureBody(level);
        }
    }

    /**
     * The entity moved by something else since this last put it where its body is — {@code /tp}, a teleport, a portal:
     * the body goes along, keeping its turn and its motion, as Unreal's {@code SetActorLocation} with a teleport moves a
     * simulating root's body. A passenger's is put on its seat every tick moving as what it rides does: carried, its
     * motion would gather a tick's fall each tick and leave with it all on getting off.
     */
    private void carryOnTeleport(Entity host) {
        if (!movedElsewhere(host)) {
            return;
        }
        Vector3d at = body.position(new Vector3d())
                .add(host.getX() - placedHost.x, host.getY() - placedHost.y, host.getZ() - placedHost.z);
        Entity vehicle = host.getVehicle();
        Vector3f velocity, spin;
        if (vehicle != null) {
            Vec3 seat = vehicle.getDeltaMovement();
            velocity = new Vector3f((float) seat.x, (float) seat.y, (float) seat.z).div(TICK_SECONDS);
            spin = new Vector3f();
        } else {
            velocity = body.linearVelocity(new Vector3f());
            spin = body.angularVelocity(new Vector3f());
        }
        body.setTransform(at.x, at.y, at.z, body.rotation(new Quaternionf()), true);
        body.setLinearVelocity(velocity.x, velocity.y, velocity.z);
        body.setAngularVelocity(spin.x, spin.y, spin.z);
        relock();
    }

    /** Whether the entity is not where this last put it. */
    private boolean movedElsewhere(Entity host) {
        return !Double.isNaN(placedHost.x)
                && placedHost.distanceSquared(host.getX(), host.getY(), host.getZ()) >= 1.0E-8;
    }

    /**
     * A kinematic body is put where its object went at its next drive, as it is past the teleport distance: still, and
     * not driven through what lay between.
     *
     * @implNote Unreal's {@code SetBodyTransform} with {@code TeleportPhysics}: a global pose rather than a kinematic
     *     target. A simulating body is its object's driver here, not driven by it, and is left as it is.
     */
    @Override
    public void onTeleported() {
        drivenAt.set(Double.NaN);
    }

    /** Between ticks a simulating body is drawn where the physics has it then. */
    @Override
    public void updateFrame(float deltaSeconds) {
        Body current = currentBody();
        if (current != null
                && isActive()
                && simulatingOnItsSide(current)
                && !livingRoot()
                && heldBy == null
                && namingMover() == null) {
            follow(current, FrameTime.partialTicks(), true);
        }
    }

    private boolean livingRoot() {
        return isRoot() && hostEntity() instanceof LivingEntity;
    }

    private boolean simulatingOnItsSide(Body current) {
        return SyncedBodies.isReplica(current)
                ? SyncedBodies.isDynamicOnServer(current)
                : current.type() == BodyType.DYNAMIC;
    }

    /**
     * On a client, a body of its own is not made before the copy of the server's root body is here: Unreal makes an
     * actor's bodies and constraints together as it spawns, before any step ({@code AActor::PostSpawnInitialize}), while
     * the copy comes once the server's entity first ticks — which an entity sent with its chunk may not have yet. Made
     * before it, a lid hung on the root fell through where the root was to be. Only until the copy first comes: a root
     * body taken away later leaves the others as they are.
     */
    private boolean waitsForTheRoot(Level level) {
        if (rootCame || !level.isClientSide()) {
            return false;
        }
        PrefabInstance tree = tree();
        RigidBodyComponent root = tree == null ? null : tree.root().getComponent(RigidBodyComponent.class);
        if (root == null
                || root == this
                || !root.isActive()
                || root.hostEntity() == null
                || root.currentBody() != null
                || !root.anyShape(root.colliders())) {
            rootCame = true;
            return false;
        }
        return true;
    }

    /**
     * A client's root: the entity and the object go where MineBox3D's copy of the server's body is, in the entity's tick
     * and again once the steps have moved the copy. For the second it is in the level's scene with no body of its own
     * ({@link #afterTick}), while the copy simulates.
     *
     * @param betweenTicks after the steps, out of the entity's tick ({@link MovedBetweenTicks})
     */
    private void followCopy(Entity host, boolean betweenTicks) {
        Body copy = currentBody();
        if (copy == null || !simulatingOnItsSide(copy) || host instanceof LivingEntity) {
            if (scene != null) {
                scene.remove(this);
                scene = null;
            }
            return;
        }
        if (betweenTicks) {
            MovedBetweenTicks.begin(host);
        }
        follow(copy, 1f, false);
        if (betweenTicks) {
            MovedBetweenTicks.end(host);
        }
        LevelPhysicsScene now = LevelPhysicsScene.of(host.level());
        if (now != null && scene != now) {
            if (scene != null) {
                scene.remove(this);
            }
            now.add(this);
            scene = now;
        }
    }

    /**
     * How the body that moves the entity of {@code trees} is turned, for those who see it from afar, to whom MineBox3D
     * sends no copy of it; null when none does.
     */
    @Nullable
    public static Quaternionf turnOf(ESEntityRuntime trees) {
        RigidBodyComponent root = drivingRoot(trees);
        if (root == null) {
            return null;
        }
        if (root.body != null && root.body.isValid()) {
            return root.body.rotation(new Quaternionf());
        }
        return root.saved == null || !root.saved.hasTurn() ? null : new Quaternionf(root.saved.rotation);
    }

    /** Turns that body's object as told of from afar: {@link #turnOf} there. */
    public static void turn(ESEntityRuntime trees, Quaternionf turn) {
        RigidBodyComponent root = drivingRoot(trees);
        Entity host = root == null ? null : root.hostEntity();
        if (host != null) {
            root.placeObject(new Vector3d(host.getX(), host.getY(), host.getZ()), turn, 1f);
        }
    }

    @Nullable
    private static RigidBodyComponent drivingRoot(ESEntityRuntime trees) {
        List<RigidBodyComponent> all = trees.findAllCached(RigidBodyComponent.class);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).isActive() && all.get(i).drivesEntity()) {
                return all.get(i);
            }
        }
        return null;
    }

    /** Its object — and the entity, for the root's — to where {@code from} is: at the tick, or drawn between ticks. */
    private void follow(Body from, float partialTicks, boolean drawn) {
        if (owner() == null || tree() == null || !from.isValid()) {
            return;
        }
        Vector3d at = drawn ? from.renderPosition(partialTicks, new Vector3d()) : from.position(new Vector3d());
        Quaternionf turn =
                drawn ? from.renderRotation(partialTicks, new Quaternionf()) : from.rotation(new Quaternionf());
        Entity host = hostEntity();
        if (!drawn && isRoot() && host != null && !(host instanceof LivingEntity)) {
            host.setPos(at.x, at.y, at.z);
            placedHost.set(at);
        }
        placeObject(at, turn, partialTicks);
    }

    /** Measured from the tree's place in the level, in doubles: a float of a level position is a block out far away. */
    private void placeObject(Vector3d at, Quaternionf turn, float partialTicks) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null) {
            return;
        }
        Vec3 origin = tree.levelOrigin(partialTicks);
        Matrix4f levelToTree =
                AffineInverse.invert(tree.hostToWorld(new Matrix4f(), partialTicks, origin.x, origin.y, origin.z));
        Matrix4f inTree = levelToTree.mul(new Matrix4f()
                .translationRotate(
                        (float) (at.x - origin.x), (float) (at.y - origin.y), (float) (at.z - origin.z), turn));
        Matrix4f local = AffineInverse.invert(owner.transform().parentSpace(new Matrix4f()))
                .mul(inTree);
        owner.transform().localPosition(local.getTranslation(new Vector3f()));
        owner.transform().localRotation(Rotations.of(local, new Quaternionf()));
    }

    /** Not simulating: to its object, by velocity, so what it meets is pushed. */
    private void drive() {
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        if (body == null || !objectPlace(at, turn)) {
            return;
        }
        if (!(drivenAt.distanceSquared(at) <= TELEPORT_DISTANCE * TELEPORT_DISTANCE)) {
            body.setTransform(at.x, at.y, at.z, turn, false);
            body.setLinearVelocity(0, 0, 0);
            body.setAngularVelocity(0, 0, 0);
        } else {
            body.setTargetTransform(at.x, at.y, at.z, turn, TICK_SECONDS);
        }
        drivenAt.set(at);
        driven = true;
    }

    /** Where its object is in the level, unscaled — where its body is made; false where it has nowhere honest to be. */
    boolean objectPlace(Vector3d at, Quaternionf turn) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null) {
            return false;
        }
        if (owner.transform().isBoundToJoint() && !owner.transform().isDrivenByPose()) {
            return false; // a reference pose is a matrix, not a place
        }
        Vec3 origin = tree.levelOrigin(1f);
        Matrix4f place = owner.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Vector3f t = place.getTranslation(new Vector3f());
        // scaled to nothing it has no turn to put the body at: left where it is, as one that read NaN was
        if (!Rotations.whole(place)) {
            return false;
        }
        Rotations.of(place, turn);
        if (!(turn.lengthSquared() > 1.0E-12f) || !t.isFinite()) {
            return false;
        }
        turn.normalize();
        at.set(origin.x + t.x, origin.y + t.y, origin.z + t.z);
        return true;
    }

    // ---- the level's physics around each tick's steps ----

    /** A body not driven since the last steps stops where it is, rather than carry on at the last tick's velocity. */
    @Override
    public void beforeTick(float tickSeconds) {
        if (body != null && body.isValid() && body.type() == BodyType.KINEMATIC && !driven) {
            body.setLinearVelocity(0, 0, 0);
            body.setAngularVelocity(0, 0, 0);
        }
        driven = false;
    }

    /**
     * After the steps the server's entity is where its root body is, for the tick's packets and its chunk; a client's,
     * where the copy of it is. A server's entity moved by something else since its tick put it there (a piston's push
     * comes after the entities' ticks) stays where it was moved, and its next tick takes the body along
     * ({@link #carryOnTeleport}), as a mover's body is ({@code PhysicsMovementTarget.followBody}).
     */
    @Override
    public void afterTick() {
        Entity host = hostEntity();
        if (host != null
                && host.level().isClientSide()
                && body == null
                && isActive()
                && isRoot()
                && heldBy == null
                && namingMover() == null) {
            followCopy(host, true);
        } else if (body != null
                && body.isValid()
                && drivesEntity()
                && host != null
                && !host.level().isClientSide()
                && !movedElsewhere(host)) {
            Vector3d at = body.position(new Vector3d());
            MovedBetweenTicks.begin(host);
            host.setPos(at.x, at.y, at.z);
            MovedBetweenTicks.end(host);
            placedHost.set(at);
        }
        // after the entity is put where its body is: a listener reading where it is reads this tick's
        if (wakeWatch.wantsLook()) {
            wakeWatch.look(1, slot -> PhysicsWake.counts(currentBody()) ? currentBody() : null, slot -> "");
        }
    }

    @Override
    public void sceneClosed() {
        // taken out alone after it threw, its world still open: the body goes too, or it is left synced for nobody
        releaseLocks();
        if (body != null && body.isValid()) {
            body.destroy();
        }
        body = null;
        scene = null;
        builtFrom.forget();
        heldBy = null;
        placedHost.set(Double.NaN);
    }

    // ---- making it ----

    /** Its body, made or made again from what the colliders under it are; false with none. */
    private boolean ensureBody(Level level) {
        List<ColliderComponent> colliders = colliders();
        Recipe from = recipe(colliders);
        LevelPhysicsScene now = LevelPhysicsScene.of(this);
        if (now == null) {
            release();
            return false;
        }
        if (body != null && body.isValid() && scene == now && from.isAs(builtFrom)) {
            // the Inspector writes the lock rows' axes straight into them, which no setter hears
            refreshLocks();
            return true;
        }
        if (!anyShape(colliders)) {
            // no collider with physics, or none with a place: no body — a shapeless one would fall through the world,
            // and Unreal does not simulate a primitive without physics collision
            release();
            return false;
        }
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        boolean fresh = body == null || !body.isValid() || scene != now;
        if (fresh) {
            release();
            if (!objectPlace(at, turn)) {
                return false;
            }
            scene = now;
            Entity host = hostEntity();
            body = now.world()
                    .createBody(new BodyDef()
                            .type(BodyType.DYNAMIC)
                            .position(at.x, at.y, at.z)
                            .rotation(turn)
                            .damping(linearDamping, angularDamping)
                            .gravityScale(enableGravity ? 1 : 0)
                            .bullet(useCcd)
                            .awake(startAwake)
                            .name(BODY_NAME)
                            .userData(host == null ? -1 : host.getId()));
            LevelBodies.setIgnoredEntity(body, host);
            if (isRoot() && !level.isClientSide()) {
                LevelBodies.setSynced(body, true);
            }
            now.add(this);
            drivenAt.set(Double.NaN);
        } else {
            for (Shape shape : List.copyOf(body.shapes())) {
                shape.destroy(false);
            }
        }
        if (makeShapes(colliders) == 0) {
            release();
            return false;
        }
        wanted = builtFrom;
        builtFrom = from;
        BodyType was = body.type();
        // Box3D weighs only a moving body's shapes, and weighs them afresh whenever it turns moving: what they weigh
        // at a density of 1 — their volume — is read once here, and what Unreal makes of it put on after the last turn
        body.setType(BodyType.DYNAMIC);
        body.massData(shapeMass);
        body.setType(simulates() ? BodyType.DYNAMIC : BodyType.KINEMATIC);
        weigh();
        if (fresh && saved != null && isRoot()) {
            restore(saved);
            saved = null;
        }
        if (fresh || body.type() != was) {
            lockedWith = locks();
            applyLocks();
        } else {
            // the joint outlives the shapes: put on again where the body sagged to, a collider on a bone, remaking them
            // every tick, sank it a tick at a time
            refreshLocks();
        }
        return true;
    }

    /**
     * Whether any of them makes a shape: one that is something to the physics, bumps into something, and has a place to
     * be now — not a bone with no pose this tick.
     */
    private boolean anyShape(List<ColliderComponent> colliders) {
        Matrix4f relative = new Matrix4f();
        for (ColliderComponent collider : colliders) {
            if (PhysicsCategories.category(collider.objectType()) != 0L
                    && PhysicsCategories.mask(collider.responses()) != 0L
                    && relativePlace(collider, relative)) {
                return true;
            }
        }
        return false;
    }

    /** The colliders it is made of: physics on, on its object and those below, up to one with a body of its own. */
    private List<ColliderComponent> colliders() {
        List<ColliderComponent> out = new ArrayList<>();
        ESObject owner = owner();
        if (owner != null) {
            gather(owner, out, true);
        }
        return out;
    }

    private void gather(ESObject at, List<ColliderComponent> out, boolean own) {
        if (!own && at.getComponent(RigidBodyComponent.class) != null) {
            return;
        }
        for (ESComponent component : at.components()) {
            if (component instanceof ColliderComponent collider
                    && collider.isActive()
                    && collider.isPhysicsCollisionEnabled()) {
                if (collider.shape().kind == EsShape.Kind.MESH) {
                    // a mesh has no inside to weigh or turn about: Unity refuses a concave MeshCollider on a
                    // non-kinematic Rigidbody, and Unreal's complex collision does not simulate
                    WarnOnce.warn(
                            "rigid-body-mesh-collider:" + at.name(),
                            "'{}' has a mesh collider under a rigid body: a mesh is never part of one, so it does"
                                    + " nothing there — use convex or simple shapes for a body that moves",
                            at.name());
                    continue;
                }
                out.add(collider);
            }
        }
        for (ESObject child : at.childObjects()) {
            gather(child, out, false);
        }
    }

    /**
     * What shapes are made from: change any of it and they are made again. The places are compared as numbers, not
     * hashed: worked out through where the body is, they differ in their last bits as it goes about.
     */
    private static final class Recipe {
        /** Nearer than this is the same, by the block the collider is from the body's middle; no less than at four. */
        private static final float SAME = 1.25e-5f;
        /** Of each collider: how it is stretched, and its place */
        private static final int EACH = 3 + 16;

        /** Hash of what is compared exactly */
        private long kinds;

        private float[] numbers = new float[0];
        private int count = -1;

        private boolean isAs(Recipe other) {
            if (count < 0 || count != other.count || kinds != other.kinds) {
                return false;
            }
            for (int from = 0; from < count * EACH; from += EACH) {
                float largest = 4f;
                for (int i = from; i < from + EACH; i++) {
                    largest = Math.max(largest, Math.abs(numbers[i]));
                }
                for (int i = from; i < from + EACH; i++) {
                    if (!(Math.abs(numbers[i] - other.numbers[i]) <= largest * SAME)) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** Equal to nothing from now on, itself included. */
        private void forget() {
            count = -1;
        }

        private void begin(int colliders) {
            kinds = 17;
            count = 0;
            if (numbers.length < colliders * EACH) {
                numbers = new float[colliders * EACH];
            }
        }

        private void kind(long value) {
            kinds = kinds * 31 + value;
        }
    }

    /** What the shapes would be made from now, in {@link #wanted}. */
    private Recipe recipe(List<ColliderComponent> colliders) {
        Recipe out = wanted;
        out.begin(colliders.size());
        Matrix4f relative = new Matrix4f();
        Vector3f stretch = new Vector3f();
        for (ColliderComponent collider : colliders) {
            EsShape shape = collider.shape(); // as authored; its stretch is worked out anew each time, so it is below
            collider.resolveHull();
            out.kind(System.identityHashCode(collider));
            out.kind(collider.objectType().hashCode());
            out.kind(collider.responses().hashCode());
            out.kind(shape.kind.ordinal());
            out.kind(Float.floatToIntBits(shape.radius));
            out.kind(Float.floatToIntBits(shape.halfHeight));
            out.kind(Float.floatToIntBits(shape.halfExtents.x));
            out.kind(Float.floatToIntBits(shape.halfExtents.y));
            out.kind(Float.floatToIntBits(shape.halfExtents.z));
            out.kind(Arrays.hashCode(shape.hullPoints()));
            out.kind(collider.contributesToMass() ? 1 : 0);
            out.kind(collider.canCharacterStepUpOn().ordinal());
            boolean placed = relativePlace(collider, relative);
            out.kind(placed ? 1 : 0);
            // by how far it puts the furthest corner a shape has
            collider.worldScale(stretch).mul((float) EsShape.MAX_SIZE);
            int at = out.count++ * Recipe.EACH;
            out.numbers[at++] = stretch.x;
            out.numbers[at++] = stretch.y;
            out.numbers[at++] = stretch.z;
            for (int i = 0; i < 16; i++) {
                out.numbers[at++] = placed ? relative.get(i / 4, i % 4) : 0f;
            }
        }
        return out;
    }

    /** Where {@code collider} is in this body's frame — the body's place unscaled; false with nowhere to be. */
    private boolean relativePlace(ColliderComponent collider, Matrix4f dest) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null) {
            return false;
        }
        Vector3d origin = new Vector3d();
        Matrix4f place = new Matrix4f();
        if (!collider.levelPlace(place, origin)) {
            return false;
        }
        Matrix4f self = owner.levelMatrix(new Matrix4f(), 1f, origin.x, origin.y, origin.z);
        Matrix4f unscaled = new Matrix4f()
                .translationRotate(self.getTranslation(new Vector3f()), Rotations.of(self, new Quaternionf()));
        dest.set(unscaled.invert()).mul(place);
        return true;
    }

    /** Its shapes made of {@code colliders}; how many. */
    private int makeShapes(List<ColliderComponent> colliders) {
        PhysicalMaterial material = material();
        Matrix4f relative = new Matrix4f();
        EsShape shape = new EsShape();
        int made = 0;
        for (ColliderComponent collider : colliders) {
            long category = PhysicsCategories.category(collider.objectType());
            long mask = PhysicsCategories.mask(collider.responses());
            if (category == 0L || mask == 0L || !relativePlace(collider, relative)) {
                continue;
            }
            ShapeDef def = new ShapeDef().density(collider.contributesToMass() ? 1 : 0);
            def.filter.categoryBits = category;
            def.filter.maskBits = mask;
            // what the level's bridge asks of a body that ignores an entity
            def.enableCustomFiltering = true;
            def.baseMaterial.friction = material.friction;
            def.baseMaterial.restitution = material.restitution;
            def.baseMaterial.frictionCombine = SurfaceMaterial.Combine.values()[material.frictionCombine.ordinal()];
            def.baseMaterial.restitutionCombine =
                    SurfaceMaterial.Combine.values()[material.restitutionCombine.ordinal()];
            Geometry geometry = ShapeGeometry.of(collider.worldShape(shape), relative);
            if (geometry == null) {
                continue;
            }
            EntityCollisions.setStepUpOn(
                    body.createShape(def, geometry),
                    collider.canCharacterStepUpOn().stepUpOn());
            made++;
        }
        return made;
    }

    private int locks() {
        return (lockPosition.x ? 1 : 0)
                | (lockPosition.y ? 2 : 0)
                | (lockPosition.z ? 4 : 0)
                | (lockRotation.x ? 8 : 0)
                | (lockRotation.y ? 16 : 0)
                | (lockRotation.z ? 32 : 0);
    }

    private void refreshLocks() {
        int locks = locks();
        if (locks != lockedWith && body != null && body.isValid()) {
            lockedWith = locks;
            applyLocks();
            body.setAwake(true);
        }
    }

    /**
     * Unreal's Lock Position / Lock Rotation ({@code FBodyInstance::CreateDOFLock}), only while it simulates: a body
     * following its object follows it whole, and Box3D turns no fixed-rotation body to its target. All three turns
     * locked is Box3D's fixed rotation: exact, and a client still predicts it. The rest — positions, fewer turns — is
     * Unreal's constraint to the level, on the level's axes from where the body is now: X its twist, Y swing 2, Z
     * swing 1.
     *
     * @implNote A joint is a solver row: pushed hard, a locked axis gives a little; and a client's copy has no joint, so
     *     it only follows the server's.
     */
    private void applyLocks() {
        releaseLocks();
        if (body == null || !body.isValid() || scene == null) {
            return;
        }
        boolean simulating = body.type() == BodyType.DYNAMIC;
        boolean allTurns = lockRotation.x && lockRotation.y && lockRotation.z;
        body.setFixedRotation(simulating && allTurns);
        boolean turns = !allTurns && (lockRotation.x || lockRotation.y || lockRotation.z);
        if (!simulating || !(turns || lockPosition.x || lockPosition.y || lockPosition.z)) {
            return;
        }
        ConstraintJointSettings settings = new ConstraintJointSettings();
        settings.linearMotionX = held(lockPosition.x);
        settings.linearMotionY = held(lockPosition.y);
        settings.linearMotionZ = held(lockPosition.z);
        settings.twistMotion = held(turns && lockRotation.x);
        settings.swing2Motion = held(turns && lockRotation.y);
        settings.swing1Motion = held(turns && lockRotation.z);
        // what steadies a chain of bodies only bends the lock's push against the level
        settings.massConditioning = false;
        Vector3d at = body.position(new Vector3d());
        lockAnchor = scene.world()
                .createBody(new BodyDef().position(at.x, at.y, at.z).name(BODY_NAME + "_lock"));
        scene.world()
                .createJoint(new ConstraintJointDef()
                        .settings(settings)
                        .bodies(lockAnchor, body)
                        .localFrameA(0, 0, 0, new Quaternionf())
                        .localFrameB(0, 0, 0, body.rotation(new Quaternionf()).conjugate()));
    }

    private static ConstraintMotion held(boolean locked) {
        return locked ? ConstraintMotion.LOCKED : ConstraintMotion.FREE;
    }

    /** Moved by other than the physics: a lock joint holds it where it is now, not where it was. */
    private void relock() {
        if (lockAnchor != null) {
            applyLocks();
        }
    }

    /** The anchor destroyed, which takes the joint with it. */
    private void releaseLocks() {
        if (lockAnchor != null && lockAnchor.isValid()) {
            lockAnchor.destroy();
        }
        lockAnchor = null;
    }

    /**
     * Weighs its body: as its settings make of its shapes ({@link #modify}), then as whoever holds it says
     * ({@link MoverHold#onWeighed}).
     */
    private void weigh() {
        modify(shapeMass, weighed);
        if (heldBy != null) {
            heldBy.onWeighed(weighed);
        }
        if (body.type() == BodyType.DYNAMIC) {
            body.setMassData(weighed);
        }
    }

    /**
     * Unreal's mass ({@code BodyUtils::ApplyMassPropertiesModifiers}), {@code shapes} weighed at a density of 1 into
     * {@code out}: their volume at the material's density, to its power, times the scale — or the kilograms given;
     * their inertia scaled to it, the centre nudged, the inertia scaled about each axis.
     */
    private void modify(MassData shapes, MassData out) {
        out.set(shapes.mass, shapes.centerX, shapes.centerY, shapes.centerZ);
        out.inertia.set(shapes.inertia);
        PhysicalMaterial material = material();
        float volume = Math.max(out.mass, 0f);
        float mass = overrideMass
                ? Math.max(massKg, 0.001f)
                : com.lowdragmc.entitystudio.core.physics.PhysicsBody.ueMass(
                        volume, material.density, material.raiseMassToPower, massScale);
        if (out.mass > 0) {
            out.inertia.scale(mass / out.mass);
        } else {
            out.set(mass, 0, 0, 0).inertiaOf(0.4f * mass * 0.01f);
        }
        out.mass = mass;
        out.centerX += centerOfMassNudge.x;
        out.centerY += centerOfMassNudge.y;
        out.centerZ += centerOfMassNudge.z;
        scaleInertia(out.inertia, inertiaTensorScale);
    }

    /**
     * {@code inertia} as a shape's would be stretched by {@code scale} along its own axes, its mass left as it is.
     *
     * @implNote Chaos's {@code Utilities::ScaleInertia} with {@code bScaleMass} off, as Unreal's body instance applies
     *     its {@code InertiaTensorScale} (BodyUtils.cpp:90-96), and only where the scale is not 1 to within a
     *     thousandth.
     */
    static void scaleInertia(Matrix3f inertia, Vector3fc scale) {
        if (Math.abs(scale.x() - 1) <= 1.0E-3f
                && Math.abs(scale.y() - 1) <= 1.0E-3f
                && Math.abs(scale.z() - 1) <= 1.0E-3f) {
            return;
        }
        float sx = Math.abs(scale.x());
        float sy = Math.abs(scale.y());
        float sz = Math.abs(scale.z());
        float half = 0.5f * (inertia.m00 + inertia.m11 + inertia.m22);
        float xx = (half - inertia.m00) * sx * sx;
        float yy = (half - inertia.m11) * sy * sy;
        float zz = (half - inertia.m22) * sz * sz;
        float xy = inertia.m01 * sx * sy;
        float xz = inertia.m02 * sx * sz;
        float yz = inertia.m12 * sy * sz;
        inertia.set(yy + zz, xy, xz, xy, xx + zz, yz, xz, yz, xx + yy);
    }

    private PhysicalMaterial material() {
        PhysicalMaterial found = physicalMaterial.isEmpty()
                ? null
                : assets().get(ESAssetKinds.PHYSICAL_MATERIAL, physicalMaterial.ref());
        return found == null ? new PhysicalMaterial() : found;
    }

    private void release() {
        if (scene != null) {
            scene.remove(this);
        }
        releaseLocks();
        if (body != null && body.isValid()) {
            body.destroy();
        }
        body = null;
        scene = null;
        builtFrom.forget();
        // a body made afresh is nobody's: its mover's target, holding the one that went, takes the new one again
        heldBy = null;
        drivenAt.set(Double.NaN);
        placedHost.set(Double.NaN);
    }

    @Override
    public void onDisable() {
        super.onDisable();
        release();
    }

    // ---- a mover's body (doc 80 §11.11) ----

    /** A mover's physics backend that has taken this body to move its entity by ({@link #takeForMover}). */
    public interface MoverHold {
        /**
         * Its body weighed afresh — made, its shapes made again, a mass setting changed: {@code data}, in its own frame,
         * is what its settings make of its shapes; change it to weigh the body otherwise.
         *
         * @implNote Unreal's {@code FBodyInstance::OnRecalculatedMassProperties}, which a car's movement weighs its
         *     body over in ({@code UChaosVehicleMovementComponent::UpdateMassProperties},
         *     ChaosVehicleMovementComponent.cpp:1613-1648).
         */
        default void onWeighed(MassData data) {}
    }

    /**
     * Takes this body for its mover ({@link #isMoversBody}) on this side, and gives it: made here if it is not yet — on a
     * client too, which predicts it from then on in place of following the server's copy — simulating as its settings
     * say, tagged as its entity is ({@code EntityShapes.tagOf}: how a client tells its own synced body), weighed as
     * {@code hold} says. From then on it moves neither the entity nor its object: the mover does. Null with no body to
     * give: not the mover's, no shape, no physics in the level.
     */
    @Nullable
    public Body takeForMover(MoverHold hold) {
        Level level = level();
        if (level == null || !isActive() || !isMoversBody() || !ensureBody(level)) {
            return null;
        }
        heldBy = hold;
        applyHold();
        return body;
    }

    /**
     * Given back by {@code hold}, which took it: on a client its own body goes and the server's copy stands for it
     * again; on the server it follows the entity until its mover takes it again.
     */
    public void giveBack(MoverHold hold) {
        if (heldBy != hold) {
            return;
        }
        heldBy = null;
        Level level = level();
        if (level != null && level.isClientSide()) {
            release();
            return;
        }
        applyHold();
    }

    /** Whether {@code hold} has it on this side. */
    public boolean isHeldBy(MoverHold hold) {
        return heldBy == hold && body != null && body.isValid();
    }

    /** Its body as whoever holds it — or nobody — has it: simulating or following, tagged or not, and weighed. */
    private void applyHold() {
        Entity host = hostEntity();
        if (body == null || !body.isValid() || host == null) {
            return;
        }
        body.setTag(heldBy != null ? EntityShapes.tagOf(host) : 0);
        retype();
        weigh();
    }

    /**
     * Its body simulating or not as it should be now. Besides a hold taken or given back, that changes with the mover
     * that names it: switched off, the body is the entity's driver; switched on, it follows the entity.
     *
     * @return whether it changed
     */
    private boolean retype() {
        BodyType type = simulates() ? BodyType.DYNAMIC : BodyType.KINEMATIC;
        if (body.type() == type) {
            return false;
        }
        body.setType(type);
        body.setAwake(true);
        // a holder may have taken its gravity off (a car held still)
        body.setGravityScale(enableGravity ? 1 : 0);
        applyLocks();
        drivenAt.set(Double.NaN);
        placedHost.set(Double.NaN);
        return true;
    }

    /**
     * Weighs its body again, whoever holds it having their say: for a holder whose own settings for it changed.
     *
     * @implNote Unreal's {@code FBodyInstance::UpdateMassProperties}.
     */
    public void reweigh() {
        if (body != null && body.isValid()) {
            weigh();
        }
    }

    /** One of the shapes it is made of: its collider's, its sizes scale and all, where it is in the body's frame. */
    public record PlacedShape(ColliderComponent collider, EsShape shape, Vector3f centre, Quaternionf turn) {}

    /**
     * The shapes it is made of as its colliders stand now, each where it is in its own frame — its object's place,
     * unscaled: what its body is made of, worked out whether this side has a body or not.
     */
    public List<PlacedShape> shapes() {
        List<PlacedShape> out = new ArrayList<>();
        Matrix4f relative = new Matrix4f();
        for (ColliderComponent collider : colliders()) {
            if (PhysicsCategories.category(collider.objectType()) != 0L
                    && PhysicsCategories.mask(collider.responses()) != 0L
                    && relativePlace(collider, relative)) {
                out.add(new PlacedShape(
                        collider,
                        collider.worldShape(new EsShape()),
                        relative.getTranslation(new Vector3f()),
                        Rotations.of(relative, new Quaternionf())));
            }
        }
        return out;
    }

    /**
     * What it weighs as its settings and colliders stand now, into {@code out}, in its own frame — mass, centre, inertia
     * about the centre — whether this side has a body or not (a client's root, whose body is the server's copy): its
     * shapes weighed as Box3D weighs them ({@link ShapeMass}), to their rounding. Whoever holds it has not had a say.
     */
    public MassData massProperties(MassData out) {
        MassData shapes = ShapeMass.begin();
        for (PlacedShape placed : shapes()) {
            if (placed.collider().contributesToMass()) {
                ShapeMass.add(placed.shape(), placed.centre(), placed.turn(), shapes);
            }
        }
        ShapeMass.finish(shapes);
        modify(shapes, out);
        return out;
    }

    // ---- saved with the entity: the root body's place and motion ----

    @Override
    protected void defineState(ESStateSchema.Builder<ESComponent> builder) {
        super.defineState(builder);
        builder.as(RigidBodyComponent.class)
                .custom("body", ESStateField.SAVE, RigidBodyComponent::writeBody, RigidBodyComponent::readBody);
    }

    /**
     * Its place from the entity's, not the level's: vanilla moves an entity it loads — through a portal into another
     * dimension, a structure placed somewhere else — and a level place put the body, and the entity after it, back where
     * it was saved.
     */
    private void writeBody(ESStateOut out) {
        Body current = isRoot() && body != null && body.isValid() ? body : null;
        Entity host = hostEntity();
        out.bool(current != null && host != null);
        if (current == null || host == null) {
            return;
        }
        Vector3d at = current.position(new Vector3d()).sub(host.getX(), host.getY(), host.getZ());
        Quaternionf turn = current.rotation(new Quaternionf());
        Vector3f velocity = current.linearVelocity(new Vector3f());
        Vector3f spin = current.angularVelocity(new Vector3f());
        out.f64(at.x);
        out.f64(at.y);
        out.f64(at.z);
        out.f32(turn.x);
        out.f32(turn.y);
        out.f32(turn.z);
        out.f32(turn.w);
        out.f32(velocity.x);
        out.f32(velocity.y);
        out.f32(velocity.z);
        out.f32(spin.x);
        out.f32(spin.y);
        out.f32(spin.z);
        out.bool(current.isAwake());
    }

    /**
     * Once: a load whose every slot could not be read (a prefab re-authored since) is read again every tick, and the
     * body was put back where it was saved each time — held there.
     */
    private void readBody(ESStateIn in) {
        if (!in.bool()) {
            return;
        }
        SavedState state = new SavedState(
                new Vector3d(in.f64(), in.f64(), in.f64()),
                new Quaternionf(in.f32(), in.f32(), in.f32(), in.f32()),
                new Vector3f(in.f32(), in.f32(), in.f32()),
                new Vector3f(in.f32(), in.f32(), in.f32()),
                in.bool());
        if (restored) {
            return;
        }
        if (body != null && body.isValid() && isRoot()) {
            restore(state);
        } else {
            saved = state;
        }
    }

    private void restore(SavedState state) {
        restored = true;
        Entity host = hostEntity();
        if (!state.hasTurn() || !Double.isFinite(state.position.x) || host == null) {
            WarnOnce.warn(
                    "rigid-body-saved",
                    "a rigid body's saved state was not a place; it starts where its " + "object is");
            return;
        }
        Vector3d at = new Vector3d(state.position).add(host.getX(), host.getY(), host.getZ());
        body.setTransform(at.x, at.y, at.z, state.rotation.normalize(), false);
        // before its sleep is put back: the old anchor going wakes it
        relock();
        if (body.type() == BodyType.DYNAMIC) {
            body.setLinearVelocity(state.velocity.x, state.velocity.y, state.velocity.z);
            body.setAngularVelocity(state.spin.x, state.spin.y, state.spin.z);
            body.setAwake(state.awake);
        }
        drivenAt.set(at);
        placedHost.set(host.getX(), host.getY(), host.getZ());
    }

    // ---- from a script: Unreal's primitive's ----

    /** Whether the physics moves it. */
    @ScriptCallable(pure = true)
    public boolean isSimulatingPhysics() {
        return simulatePhysics;
    }

    /**
     * Hands it to the physics, or takes it back. Taken back, it stays where it is and follows its object from there; on
     * the root, the entity stays where the body was.
     *
     * @param simulate the physics moves it
     */
    @ScriptCallable
    @ConfigSetter(field = "simulatePhysics")
    public void setSimulatePhysics(boolean simulate) {
        if (simulatePhysics == simulate) {
            return;
        }
        simulatePhysics = simulate;
        // where it put the entity last is not where the entity is now: carried while it did not simulate, that carry
        // read as a teleport would move the body by it a second time
        placedHost.set(Double.NaN);
        if (body != null && body.isValid()) {
            boolean dynamic = simulates();
            body.setType(dynamic ? BodyType.DYNAMIC : BodyType.KINEMATIC);
            if (dynamic) {
                weigh();
                body.setAwake(true);
            }
            applyLocks();
            drivenAt.set(Double.NaN);
        }
    }

    /** The Inspector's Lock Position: which of the level's axes it does not move along. */
    public void setLockPosition(boolean x, boolean y, boolean z) {
        lockPosition.x = x;
        lockPosition.y = y;
        lockPosition.z = z;
        refreshLocks();
    }

    /** The Inspector's Lock Rotation: which of the level's axes it does not turn about. */
    public void setLockRotation(boolean x, boolean y, boolean z) {
        lockRotation.x = x;
        lockRotation.y = y;
        lockRotation.z = z;
        refreshLocks();
    }

    /**
     * What it weighs, in kilograms — not simulating too; 0 before it is made.
     *
     * @implNote Unreal's {@code GetMass}, in the kilograms Unreal's mass formula gives ({@code weigh}).
     */
    @ScriptCallable(pure = true)
    public float getMass() {
        return body == null ? 0 : weighed.mass;
    }

    /**
     * Gives it a mass of its own, or its shapes' again.
     *
     * @param massInKg       what it weighs
     * @param overrideMass   weigh it so; off, its shapes and material weigh it
     */
    @ScriptCallable
    public void setMassOverrideInKg(float massInKg, boolean overrideMass) {
        this.massKg = massInKg;
        this.overrideMass = overrideMass;
        if (body != null && body.isValid()) {
            weigh();
        }
    }

    /** The Inspector's Override Mass row, on a running body too. */
    @ConfigSetter(field = "overrideMass")
    public void setOverrideMass(boolean overrideMass) {
        setMassOverrideInKg(massKg, overrideMass);
    }

    /** The Inspector's Mass row, on a running body too. */
    @ConfigSetter(field = "massKg")
    public void setMassKg(float massInKg) {
        setMassOverrideInKg(massInKg, overrideMass);
    }

    /** Whether gravity pulls it. */
    @ScriptCallable(pure = true)
    public boolean isGravityEnabled() {
        return enableGravity;
    }

    /**
     * Sets whether gravity pulls it.
     *
     * @param enable gravity pulls it
     */
    @ScriptCallable
    @ConfigSetter(field = "enableGravity")
    public void setEnableGravity(boolean enable) {
        enableGravity = enable;
        if (body != null && body.isValid()) {
            body.setGravityScale(enable ? 1 : 0);
            body.setAwake(true);
        }
    }

    /**
     * Sets how fast its motion fades by itself.
     *
     * @param damping how fast its motion fades
     */
    @ScriptCallable
    @ConfigSetter(field = "linearDamping")
    public void setLinearDamping(float damping) {
        linearDamping = damping;
        if (body != null && body.isValid()) {
            body.setLinearDamping(damping);
        }
    }

    /**
     * Sets how fast its spin fades by itself.
     *
     * @param damping how fast its spin fades
     */
    @ScriptCallable
    @ConfigSetter(field = "angularDamping")
    public void setAngularDamping(float damping) {
        angularDamping = damping;
        if (body != null && body.isValid()) {
            body.setAngularDamping(damping);
        }
    }

    /**
     * Pushes it through its centre of mass.
     *
     * @param impulse   mass times blocks per second; blocks per second with {@code velChange}
     * @param velChange the impulse is a change of velocity, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addImpulse(Vector3fc impulse, boolean velChange) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addImpulse(impulse, velChange);
        }
    }

    /**
     * Pushes it at a point, which turns it too.
     *
     * @param impulse  mass times blocks per second
     * @param location where, in the level
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addImpulseAtLocation(Vector3fc impulse, Vector3d location) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addImpulseAtLocation(impulse, location);
        }
    }

    /**
     * Pushes it for the next tick.
     *
     * @param force       mass times blocks per second per second; an acceleration with {@code accelChange}
     * @param accelChange the force is an acceleration, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addForce(Vector3fc force, boolean accelChange) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addForce(force, accelChange);
        }
    }

    /**
     * Turns it for the next tick.
     *
     * @param torque      about each axis, in the level
     * @param accelChange the torque is an angular acceleration, its inertia left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addTorqueInRadians(Vector3fc torque, boolean accelChange) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addTorqueInRadians(torque, accelChange);
        }
    }

    /**
     * Sets how fast it moves.
     *
     * @param velocity     blocks per second, in the level
     * @param addToCurrent added to what it has
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void setPhysicsLinearVelocity(Vector3fc velocity, boolean addToCurrent) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.setPhysicsLinearVelocity(velocity, addToCurrent);
        }
    }

    /** How fast it moves, blocks per second; a client's, the server's. */
    @ScriptCallable(pure = true)
    public Vector3f getPhysicsLinearVelocity() {
        PhysicsBody read = getPhysicsBody();
        return read == null ? new Vector3f() : read.getPhysicsLinearVelocity();
    }

    /**
     * Pushes it at a point for the next tick.
     *
     * @param force    mass times blocks per second per second
     * @param location where, in the level
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addForceAtLocation(Vector3fc force, Vector3d location) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addForceAtLocation(force, location);
        }
    }

    /**
     * Spins it at once.
     *
     * @param impulse   about each axis, in the level; radians per second with {@code velChange}
     * @param velChange the impulse is a change of angular velocity, its inertia left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addAngularImpulseInRadians(Vector3fc impulse, boolean velChange) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.addAngularImpulseInRadians(impulse, velChange);
        }
    }

    /**
     * Sets how fast it turns.
     *
     * @param angVel       degrees a second about each axis, in the level
     * @param addToCurrent added to what it has
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void setPhysicsAngularVelocityInDegrees(Vector3fc angVel, boolean addToCurrent) {
        PhysicsBody pushed = getPhysicsBody();
        if (pushed != null) {
            pushed.setPhysicsAngularVelocityInRadians(
                    new Vector3f(angVel).mul((float) Math.toRadians(1)), addToCurrent);
        }
    }

    /** How fast it turns, degrees a second. */
    @ScriptCallable(pure = true)
    public Vector3f getPhysicsAngularVelocityInDegrees() {
        PhysicsBody read = getPhysicsBody();
        return read == null
                ? new Vector3f()
                : read.getPhysicsAngularVelocityInRadians().mul((float) Math.toDegrees(1));
    }

    /**
     * How fast a point of it moves, blocks a second.
     *
     * @param point where, in the level
     */
    @ScriptCallable(pure = true)
    public Vector3f getPhysicsLinearVelocityAtPoint(Vector3d point) {
        Body current = currentBody();
        return current == null ? new Vector3f() : current.pointVelocity(point.x, point.y, point.z, new Vector3f());
    }

    /** Where its centre of mass is, in the level. */
    @ScriptCallable(pure = true)
    public Vector3d getCenterOfMass() {
        PhysicsBody read = getPhysicsBody();
        return read == null ? new Vector3d() : read.getCenterOfMass();
    }

    /**
     * Moves its centre of mass from its shapes' middle.
     *
     * @param centerOfMassOffset in its own frame, blocks
     */
    @ScriptCallable
    @ConfigSetter(field = "centerOfMassNudge")
    public void setCenterOfMass(Vector3fc centerOfMassOffset) {
        centerOfMassNudge.set(centerOfMassOffset);
        if (body != null && body.isValid()) {
            weigh();
        }
    }

    /** How far its centre of mass is moved from its shapes' middle, in its own frame. */
    public Vector3fc centerOfMassNudge() {
        return centerOfMassNudge;
    }

    /**
     * The Inspector's Inertia Tensor Scale, on a running body too: turned as if its shapes were that many times as long
     * along each of its own axes ({@link #scaleInertia}), its mass as it is.
     */
    @ConfigSetter(field = "inertiaTensorScale")
    public void setInertiaTensorScale(Vector3fc scale) {
        inertiaTensorScale.set(scale);
        if (body != null && body.isValid()) {
            weigh();
        }
    }

    /** What the mass its shapes give it is multiplied by. */
    @ScriptCallable(pure = true)
    public float getMassScale() {
        return massScale;
    }

    /**
     * Multiplies the mass its shapes give it.
     *
     * @param inMassScale the multiplier
     */
    @ScriptCallable
    @ConfigSetter(field = "massScale")
    public void setMassScale(float inMassScale) {
        massScale = inMassScale;
        if (body != null && body.isValid()) {
            weigh();
        }
    }

    /**
     * Sweeps it, so a fast one does not pass through thin things.
     *
     * @param inUseCCD swept
     */
    @ScriptCallable
    @ConfigSetter(field = "useCcd")
    public void setUseCCD(boolean inUseCCD) {
        useCcd = inUseCCD;
        if (body != null && body.isValid()) {
            body.setBullet(inUseCCD);
        }
    }

    /**
     * Makes it touch as a physical material does, and weigh as it says, in place of the one it had. Its shapes are made
     * again.
     *
     * @param newPhysMaterial the physical material; none for the default one
     */
    @ScriptCallable
    public void setPhysMaterialOverride(
            @ScriptPin(kind = "asset:" + ESAssetKinds.PHYSICAL_MATERIAL_ID) String newPhysMaterial) {
        setPhysicalMaterial(
                newPhysMaterial == null || newPhysMaterial.isBlank() ? AssetRef.EMPTY : AssetRef.of(newPhysMaterial));
    }

    /** The Inspector's Physical Material row: its shapes are made again with it. */
    @ConfigSetter(field = "physicalMaterial")
    public void setPhysicalMaterial(AssetRef material) {
        physicalMaterial = material == null ? AssetRef.EMPTY : material;
        builtFrom.forget();
    }

    /**
     * Pushes it away from a point: nothing past the radius, and with a Linear falloff harder the nearer.
     *
     * @param origin    where from, in the level
     * @param radius    how far it reaches, blocks
     * @param strength  the impulse at the middle; a velocity change with {@code velChange}
     * @param falloff   as strong everywhere, or fading to nothing at the edge
     * @param velChange the strength is a change of velocity, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addRadialImpulse(
            Vector3d origin, float radius, float strength, RadialForceComponent.Falloff falloff, boolean velChange) {
        addRadialImpulseAt(origin.x, origin.y, origin.z, radius, 0, strength, falloff, velChange);
    }

    /**
     * {@link #addRadialImpulse} from a point in doubles, which a float cannot hold far out, and none nearer than
     * {@code innerRadius} (the Radial Force component's). Whether it was pushed.
     */
    public boolean addRadialImpulseAt(
            double ox,
            double oy,
            double oz,
            float radius,
            float innerRadius,
            float strength,
            RadialForceComponent.Falloff falloff,
            boolean velChange) {
        Vector3f toward = radially(ox, oy, oz, radius, innerRadius, strength, falloff);
        if (toward == null) {
            return false;
        }
        addImpulse(toward, velChange);
        return true;
    }

    /**
     * Pushes it away from a point for the next tick.
     *
     * @param origin      where from, in the level
     * @param radius      how far it reaches, blocks
     * @param strength    the force at the middle; an acceleration with {@code accelChange}
     * @param falloff     as strong everywhere, or fading to nothing at the edge
     * @param accelChange the strength is an acceleration, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addRadialForce(
            Vector3d origin, float radius, float strength, RadialForceComponent.Falloff falloff, boolean accelChange) {
        Vector3f toward = radially(origin.x, origin.y, origin.z, radius, 0, strength, falloff);
        if (toward != null) {
            addForce(toward, accelChange);
        }
    }

    /** The push from the origin to its centre of mass at {@code strength}, faded; null out of range or with no body. */
    @Nullable
    private Vector3f radially(
            double ox,
            double oy,
            double oz,
            float radius,
            float innerRadius,
            float strength,
            RadialForceComponent.Falloff falloff) {
        Body current = currentBody();
        if (current == null) {
            return null;
        }
        MassData mass = current.massData(new MassData());
        Vector3d centre = current.toWorld(mass.centerX, mass.centerY, mass.centerZ, new Vector3d());
        Vector3f toward = new Vector3f((float) (centre.x - ox), (float) (centre.y - oy), (float) (centre.z - oz));
        float distance = toward.length();
        if (!(distance <= radius) || distance < innerRadius || distance < 1e-4f) {
            return null;
        }
        float scale = falloff == RadialForceComponent.Falloff.LINEAR ? 1f - distance / radius : 1f;
        return toward.mul(strength * scale / distance);
    }

    /** Wakes it. Woken on purpose, so On Component Wake does not fire for it. */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void wakeRigidBody() {
        PhysicsBody woken = getPhysicsBody();
        if (woken != null) {
            woken.wakeRigidBody();
            wakeWatch.quiet();
        }
    }

    /**
     * Puts it to sleep, still until something wakes it. Put to sleep on purpose, so On Component Sleep does not fire.
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void putRigidBodyToSleep() {
        PhysicsBody slept = getPhysicsBody();
        if (slept != null) {
            slept.putRigidBodyToSleep();
            wakeWatch.quiet();
        }
    }

    private final transient PhysicsWake.Watch wakeWatch = new PhysicsWake.Watch(this);

    @Override
    public PhysicsWake.Watch wakeWatch() {
        return wakeWatch;
    }

    /** Whether it is awake. A sleeping body moves only when something wakes it. */
    @ScriptCallable(pure = true)
    public boolean isAnyRigidBodyAwake() {
        PhysicsBody read = getPhysicsBody();
        return read != null && read.isAnyRigidBodyAwake();
    }
}
