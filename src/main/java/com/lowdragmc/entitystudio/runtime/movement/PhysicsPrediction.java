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
 * <b>A client predicting its own physics character</b> (doc 61 §3.9), as MineBox3D asks of it: where round it the bodies
 * are simulated here, which of its physics ticks each of its frames went into, which synced body is its own — and its
 * frames run again, each on its recorded input, when the level's physics runs again from a tick the server disagreed
 * about (Unreal's resimulation of a physics character).
 */
final class PhysicsPrediction implements SyncedBodies.Predictor, LevelPhysics.TickListener {

    private final MovementComponent mover;
    private final PhysicsMovementTarget physical;
    private final LevelPhysics physics;
    private final long ownTag;
    /** The next frame run again is a run's first: it starts from its own start. */
    private boolean first = true;

    private boolean closed;

    PhysicsPrediction(MovementComponent mover, PhysicsMovementTarget physical) {
        this.mover = mover;
        this.physical = physical;
        this.physics = physical.physics();
        this.ownTag = EntityShapes.tagOf(physical.entity());
        physics.addTickListener(this);
        physics.sync().setPredictor(this);
    }

    boolean isFor(PhysicsMovementTarget target) {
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

    /** What the server's word asked run again, run now — before this tick's frame, which starts from where it ends. */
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
        return tag == ownTag && PhysicsMovementTarget.BODY_NAME.equals(name);
    }

    /** Another's character: followed, as Unreal leaves remote characters out of a client's run again. */
    @Override
    public boolean simulates(long tag, @Nullable String name) {
        return !PhysicsMovementTarget.BODY_NAME.equals(name);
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
        // muted as a correction's replay is: what it raised the first time it does not raise again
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
