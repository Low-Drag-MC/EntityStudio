package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * A client predicting the body it steers on the physics backend (doc 61 §3.9) — its character's capsule, or the car it
 * drives — answering what MineBox3D asks: around where the bodies are simulated here, which physics tick each of its
 * frames went into, which synced body is its own. When the level's physics runs again from a tick the server disagreed
 * about, its frames run again, each on its recorded input (Unreal's resimulation of a physics character).
 */
final class PhysicsPrediction implements SyncedBodies.Predictor, LevelPhysics.TickListener {

    private final MovementComponent mover;
    private final PhysicsBodyTarget physical;
    private final LevelPhysics physics;
    private final long ownTag;
    private final String ownName;
    /** The next frame run again is a run's first, which starts from its own recorded start. */
    private boolean first = true;

    private boolean closed;

    PhysicsPrediction(MovementComponent mover, PhysicsBodyTarget physical) {
        this.mover = mover;
        this.physical = physical;
        this.physics = physical.physics();
        this.ownTag = EntityShapes.tagOf(physical.entity());
        this.ownName = mover.physicsBodyName();
        physics.addTickListener(this);
        physics.sync().setPredictor(this);
    }

    boolean isFor(PhysicsBodyTarget target) {
        return !closed && target == physical;
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        physics.removeTickListener(this);
        if (physics.sync().predictor() == this) {
            physics.sync().setPredictor(null);
        }
    }

    /** Runs again what the server's word asked for, now: before this tick's frame, which starts where it ends. */
    boolean resimulateIfAsked() {
        return !closed && physics.rewind().resimulateIfAsked();
    }

    @Nullable
    @Override
    public Vec3 centre() {
        Body body = physical.body();
        if (!body.isValid()) {
            return null;
        }
        Vector3d at = body.position(new Vector3d());
        return new Vec3(at.x, at.y, at.z);
    }

    @Override
    public long localTickOf(int frame) {
        ReplayBackend replay = mover.replayBackend();
        return replay == null ? Long.MIN_VALUE : replay.physicsTickOf(frame);
    }

    @Override
    public boolean isOwn(long tag, @Nullable String name) {
        return tag == ownTag && ownName.equals(name);
    }

    /**
     * The body another mover moves in the physics is followed, not simulated, as Unreal leaves remote characters out of
     * a resimulation: the server runs it on input this client does not have.
     */
    @Override
    public boolean simulates(long tag, @Nullable String name) {
        if (name == null) {
            return true;
        }
        Entity entity = EntityShapes.entityOf(physics.level(), tag);
        MovementComponent other = entity == null ? null : DrivenEntities.drivingMover(entity);
        return other == null || !other.isPhysicsBackend() || !name.equals(other.physicsBodyName());
    }

    @Nullable
    @Override
    public Body ownBody() {
        return physical.body().isValid() ? physical.body() : null;
    }

    @Override
    public void beforeResimTick(LevelPhysics physics, long tick) {
        ReplayBackend replay = mover.replayBackend();
        Entity entity = physical.entity();
        if (closed || replay == null || !physical.isFor(entity)) {
            return;
        }
        // muted as a correction's replay is: events raised the first time are not raised again
        mover.replaying = true;
        try {
            if (replay.rerunPhysicsTick(mover, entity, physical, tick, first)) {
                first = false;
            }
        } finally {
            mover.replaying = false;
        }
    }

    @Override
    public void afterResimTick(LevelPhysics physics, long tick) {
        if (tick < physics.rewind().recordedTick()) {
            return;
        }
        // the run's last tick
        if (!first) {
            mover.afterReplay(physical.entity());
        }
        first = true;
    }
}
