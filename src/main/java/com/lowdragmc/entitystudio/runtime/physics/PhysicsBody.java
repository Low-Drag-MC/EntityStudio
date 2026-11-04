package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.MassData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A rigid body of the level's physics, as a hit names it and a script pushes it</b> (doc 56 §19) — a crate, someday a
 * ragdoll: the physics half of Unreal's simulating {@code UPrimitiveComponent}, its force, impulse and velocity functions.
 * MineBox3D's own body is {@link #body()}.
 *
 * <p>One per body, kept on it, so a crate is the same object tick after tick — an attack's ledger counts it once.
 *
 * <p>⚠️ <b>Pushed where the level's physics is simulated: the server.</b> A client's crate is a copy MineBox3D keeps where
 * the server says, so a push there would be undone by the next update — Unreal's client pushes its own copy and is
 * corrected the same way. The calls that push are authority-only for a script and do nothing on a client from Java;
 * the ones that read answer on a client with the server's numbers. Units are blocks, seconds and MineBox3D's masses.
 */
@ScriptClass(category = "es_physics")
public final class PhysicsBody {

    /** One tick of the level's physics, what a force acts over. */
    private static final float TICK = 1f / 20f;

    private final Body body;
    @Nullable
    private final Level level;

    private PhysicsBody(Body body, @Nullable Level level) {
        this.body = body;
        this.level = level;
    }

    /** The handle of {@code body}, the same one every time; {@code level} is where it is simulated, if a level. */
    public static PhysicsBody of(Body body, @Nullable Level level) {
        PhysicsBody held = body.attachment(PhysicsBody.class);
        if (held == null) {
            held = new PhysicsBody(body, level);
            body.attach(PhysicsBody.class, held);
        }
        return held;
    }

    /**
     * The body {@code networkId} names on this side — a synced body on the server, its copy on a client — or null: what a
     * hit read off the network finds.
     */
    @Nullable
    public static PhysicsBody byNetworkId(Level level, int networkId) {
        LevelPhysics physics = networkId < 0 ? null : LevelPhysics.existing(level);
        if (physics == null) {
            return null;
        }
        Body found = level.isClientSide() ? physics.sync().replica(networkId) : physics.sync().serverBody(networkId);
        return found == null ? null : of(found, level);
    }

    /** Its number on the network — a synced body's on the server, a copy's on a client; -1 for one only this side has. */
    public int networkId() {
        return SyncedBodies.networkId(body);
    }

    public Body body() {
        return body;
    }

    @Nullable
    public Level level() {
        return level;
    }

    /** Whether the body is still there — Unreal's {@code IsValid}: a crate broken, or its level gone, is not. */
    @ScriptCallable(pure = true)
    public boolean isValid() {
        return body.isValid();
    }

    /** Whether the physics moves it rather than something placing it — Unreal's {@code IsSimulatingPhysics}. */
    @ScriptCallable(pure = true)
    public boolean isSimulatingPhysics() {
        if (!body.isValid()) {
            return false;
        }
        return SyncedBodies.isReplica(body) ? SyncedBodies.isDynamicOnServer(body) : body.type() == BodyType.DYNAMIC;
    }

    /** How heavy it is — Unreal's {@code GetMass}. */
    @ScriptCallable(pure = true)
    public float getMass() {
        if (!body.isValid()) {
            return 0f;
        }
        MassData mass = new MassData();
        if (!SyncedBodies.isReplica(body) || !SyncedBodies.serverMass(body, mass)) {
            body.massData(mass);
        }
        return mass.mass;
    }

    /** Where its centre of mass is — Unreal's {@code GetCenterOfMass}. */
    @ScriptCallable(pure = true)
    public Vector3f getCenterOfMass() {
        if (!body.isValid()) {
            return new Vector3f();
        }
        Vector3d centre = body.worldCenter(new Vector3d());
        return new Vector3f((float) centre.x, (float) centre.y, (float) centre.z);
    }

    /** Where it is — Unreal's {@code GetComponentLocation}. */
    @ScriptCallable(pure = true)
    public Vector3f getWorldLocation() {
        if (!body.isValid()) {
            return new Vector3f();
        }
        Vector3d at = body.position(new Vector3d());
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    /** How fast it moves, blocks per second — Unreal's {@code GetPhysicsLinearVelocity}. */
    @ScriptCallable(pure = true)
    public Vector3f getPhysicsLinearVelocity() {
        Vector3f out = new Vector3f();
        if (body.isValid()) {
            if (SyncedBodies.isReplica(body)) {
                SyncedBodies.serverVelocity(body, out);
            } else {
                body.linearVelocity(out);
            }
        }
        return out;
    }

    /** How fast it turns, radians per second about each axis — Unreal's {@code GetPhysicsAngularVelocityInRadians}. */
    @ScriptCallable(pure = true)
    public Vector3f getPhysicsAngularVelocityInRadians() {
        Vector3f out = new Vector3f();
        if (body.isValid()) {
            if (SyncedBodies.isReplica(body)) {
                SyncedBodies.serverAngularVelocity(body, out);
            } else {
                body.angularVelocity(out);
            }
        }
        return out;
    }

    /** Whether it is awake — Unreal's {@code IsAnyRigidBodyAwake}. A sleeping body moves only when something wakes it. */
    @ScriptCallable(pure = true)
    public boolean isAnyRigidBodyAwake() {
        return body.isValid() && body.isAwake();
    }

    /**
     * Pushes it through its centre of mass — Unreal's {@code AddImpulse}: a change of momentum at once, or with
     * {@code velChange} a change of velocity whatever it weighs.
     *
     * @param impulse   mass times blocks per second; blocks per second with {@code velChange}
     * @param velChange the impulse is a change of velocity, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addImpulse(Vector3fc impulse, boolean velChange) {
        if (!pushes()) {
            return;
        }
        if (velChange) {
            Vector3f velocity = body.linearVelocity(new Vector3f()).add(impulse);
            body.setLinearVelocity(velocity.x, velocity.y, velocity.z);
        } else {
            body.applyLinearImpulseToCenter(impulse.x(), impulse.y(), impulse.z());
        }
    }

    /**
     * Pushes it at a point, which turns it too — Unreal's {@code AddImpulseAtLocation}: where a blow lands.
     *
     * @param impulse  mass times blocks per second
     * @param location where, in the level
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addImpulseAtLocation(Vector3fc impulse, Vector3fc location) {
        addImpulseAt(impulse, location.x(), location.y(), location.z());
    }

    /** {@link #addImpulseAtLocation} at a place in doubles, which a float cannot hold far out. */
    public void addImpulseAt(Vector3fc impulse, double x, double y, double z) {
        if (pushes()) {
            body.applyLinearImpulse(impulse.x(), impulse.y(), impulse.z(), x, y, z);
        }
    }

    /**
     * Pushes it through its centre of mass for the next tick — Unreal's {@code AddForce}: asked every tick, a steady
     * push; once, a tick's worth.
     *
     * @param force       mass times blocks per second per second; blocks per second per second with {@code accelChange}
     * @param accelChange the force is an acceleration, its mass left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addForce(@ScriptPin(name = "Force") Vector3fc force, boolean accelChange) {
        addImpulse(new Vector3f(force).mul(TICK), accelChange);
    }

    /**
     * Pushes it at a point for the next tick — Unreal's {@code AddForceAtLocation}.
     *
     * @param force    mass times blocks per second per second
     * @param location where, in the level
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addForceAtLocation(@ScriptPin(name = "Force") Vector3fc force, Vector3fc location) {
        addImpulseAt(new Vector3f(force).mul(TICK), location.x(), location.y(), location.z());
    }

    /**
     * Turns it for the next tick — Unreal's {@code AddTorqueInRadians}.
     *
     * @param torque      about each axis, in the level; radians per second per second with {@code accelChange}
     * @param accelChange the torque is an angular acceleration, its inertia left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addTorqueInRadians(Vector3fc torque, boolean accelChange) {
        addAngularImpulseInRadians(new Vector3f(torque).mul(TICK), accelChange);
    }

    /**
     * Turns it at once — Unreal's {@code AddAngularImpulseInRadians}.
     *
     * @param impulse   about each axis, in the level; radians per second with {@code velChange}
     * @param velChange the impulse is a change of angular velocity, its inertia left out
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void addAngularImpulseInRadians(Vector3fc impulse, boolean velChange) {
        if (!pushes()) {
            return;
        }
        if (velChange) {
            Vector3f turning = body.angularVelocity(new Vector3f()).add(impulse);
            body.setAngularVelocity(turning.x, turning.y, turning.z);
        } else {
            body.applyAngularImpulse(impulse.x(), impulse.y(), impulse.z());
        }
    }

    /**
     * Sets how fast it moves — Unreal's {@code SetPhysicsLinearVelocity}.
     *
     * @param velocity     blocks per second
     * @param addToCurrent added to how fast it moves now
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void setPhysicsLinearVelocity(Vector3fc velocity, boolean addToCurrent) {
        if (!acts()) {
            return;
        }
        Vector3f to = addToCurrent ? body.linearVelocity(new Vector3f()).add(velocity) : new Vector3f(velocity);
        body.setLinearVelocity(to.x, to.y, to.z);
    }

    /**
     * Sets how fast it turns — Unreal's {@code SetPhysicsAngularVelocityInRadians}.
     *
     * @param velocity     radians per second about each axis
     * @param addToCurrent added to how fast it turns now
     */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void setPhysicsAngularVelocityInRadians(Vector3fc velocity, boolean addToCurrent) {
        if (!acts()) {
            return;
        }
        Vector3f to = addToCurrent ? body.angularVelocity(new Vector3f()).add(velocity) : new Vector3f(velocity);
        body.setAngularVelocity(to.x, to.y, to.z);
    }

    /** Wakes it — Unreal's {@code WakeRigidBody}. */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void wakeRigidBody() {
        if (pushes()) {
            body.setAwake(true);
        }
    }

    /** Puts it to sleep, still until something wakes it — Unreal's {@code PutRigidBodyToSleep}. */
    @ScriptCallable(side = ScriptSide.AUTHORITY_ONLY)
    public void putRigidBodyToSleep() {
        if (pushes()) {
            body.setAwake(false);
        }
    }

    /** Where it is, in doubles. */
    public Vec3 position() {
        Vector3d at = body.position(new Vector3d());
        return new Vec3(at.x, at.y, at.z);
    }

    /**
     * Whether a velocity set here is the body's own: there is a body, it is not a client's copy of the server's, and it
     * moves at all — Unreal's {@code IsRigidBody}: a kinematic body may be given a velocity, a static one may not.
     */
    private boolean acts() {
        return body.isValid() && (level == null || !level.isClientSide()) && !SyncedBodies.isReplica(body)
                && body.type() != BodyType.STATIC;
    }

    /**
     * Whether a push here is the body's own: {@link #acts}, and the physics moves it — Unreal's {@code IsBodyDynamic}
     * ({@code BodyInstance.cpp:3769-3907}): a kinematic body pushed by a velocity change drifted at it for good.
     */
    private boolean pushes() {
        return acts() && body.type() == BodyType.DYNAMIC;
    }

    @Override
    public String toString() {
        return "PhysicsBody[" + (body.name() != null ? body.name() : Long.toString(body.id())) + "]";
    }
}
