package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.LevelRewind;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * A client predicting the body it steers on the physics backend (doc 61 §3.9) — its character's capsule, or the car it
 * drives — answering what MineBox3D asks: around where the bodies are simulated here, which physics tick each of its
 * frames went into, which synced body is its own. When the level's physics runs again from a tick the server disagreed
 * about, its frames run again, each on its recorded input (Unreal's resimulation of a physics character).
 *
 * <p>Others' movers on the physics backend that come near it are run here too, in its timeline, from what the server
 * relays of them ({@link PhysicsProxy}, doc 61 §3.16).
 */
final class PhysicsPrediction implements SyncedBodies.Predictor, LevelPhysics.TickListener {

    /**
     * How near the body another's is taken in to run here, a block inside the bubble: the bubble's edge
     * ({@link LevelRewind#BUBBLE_RADIUS}) is where it is let go, and a body on the line is not taken and let go by turns.
     */
    static final double TAKE_IN_RADIUS = LevelRewind.BUBBLE_RADIUS - 1;

    /**
     * Ticks the newest word of another's may be behind this client's before it is let go: the server stopped relaying
     * it, or the way there and back is too long to run it again from (the rewind holds a second).
     */
    static final int SILENCE_TICKS = 20;

    /** ... and before it is taken in: a few short of letting go, so one on the line is not taken and let go by turns. */
    static final int TAKE_IN_TICKS = SILENCE_TICKS - 5;

    private final MovementComponent mover;
    private final PhysicsBodyTarget physical;
    private final LevelPhysics physics;
    private final long ownTag;
    private final String ownName;
    /** The next frame run again is a run's first, which starts from its own recorded start. */
    private boolean first = true;

    /** Others' movers the server has relayed, which may be run here. */
    private final Set<MovementComponent> relayed = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * The last state the server relayed in full of each mover, by entity, and when: what one relayed as unchanged is
     * ({@link MoveRelay}). Let go of after {@link #SILENCE_TICKS} without a word, as the server, no longer sending it,
     * sends it in full when it starts again.
     */
    private final Int2ObjectOpenHashMap<FullState> fullStates = new Int2ObjectOpenHashMap<>();

    private int unchangedStatesHeard;

    private static final class FullState {
        byte[] bytes;
        long heardAt;
    }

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

    /** The prediction of this client's own body in {@code level}'s physics, if one runs. */
    @Nullable
    static PhysicsPrediction of(Level level) {
        LevelPhysics physics = level.isClientSide ? LevelPhysics.existing(level) : null;
        return physics != null
                        && physics.sync().predictor() instanceof PhysicsPrediction prediction
                        && !prediction.closed
                ? prediction
                : null;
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
        for (MovementComponent other : new ArrayList<>(relayed)) {
            other.stopRunningHere();
        }
        relayed.clear();
    }

    /**
     * Before the entities tick, on the client, where nothing is in the middle of a frame: the server's word of this
     * client's own body taken in, others' movers taken in to run here or let go, then the run of the physics all that
     * asked for. Here rather than in the own body's frame because another's run here may tick first: its frame would be
     * run and then undone, and the run would start before the server's states were in.
     */
    void beforeTheEntitiesTick() {
        if (closed) {
            return;
        }
        if (mover.role() == MovementRole.AUTONOMOUS && mover.target() == physical) {
            mover.takeTheServersWord();
        }
        settleProxies();
        physics.rewind().resimulateIfAsked();
    }

    // ---- others' movers (doc 61 §3.16) ----

    /**
     * One of the server's relay messages ({@link MoveRelay}): each mover in it heard of at this client's tick for the
     * frame of its own it names.
     */
    void heard(ESStateIn in) {
        if (closed) {
            return;
        }
        long tick = localTickOf(in.i32());
        ESStateSchema<MoveIntent> schema = MoveIntent.schema();
        int fields = in.varInt();
        short digest = (short) in.i16();
        if (fields != schema.size() || schema.digest(fields) != digest) {
            WarnOnce.warn(
                    "move-relay-shape",
                    "[es] a movement relay was written against {} request fields whose shape this side does not "
                            + "share — others' bodies are followed rather than run here",
                    fields);
            return;
        }
        Level level = physics.level();
        long now = physics.ticks();
        int count = in.varInt();
        for (int i = 0; i < count; i++) {
            int id = in.varInt();
            byte[] input = in.bool() ? in.bytes() : null;
            // a state in full remembered whatever becomes of the rest: the next sent as unchanged is this one
            FullState full = fullStates.get(id);
            if (in.bool()) {
                if (full == null) {
                    fullStates.put(id, full = new FullState());
                }
                full.bytes = in.bytes();
            } else if (full == null) {
                continue; // unchanged from one sent before this was predicting: in full again within a second
            } else {
                unchangedStatesHeard++;
            }
            full.heardAt = now;
            if (tick == Long.MIN_VALUE) {
                continue; // a frame no longer held here: nothing to put it against
            }
            byte[] state = full.bytes;
            Entity entity = level.getEntity(id);
            MovementComponent other = entity == null ? null : DrivenEntities.drivingMover(entity);
            if (other == null || other == mover || !PhysicsProxy.mayRun(other, entity)) {
                continue;
            }
            if (other.physicsProxy().heard(tick, input, state)) {
                relayed.add(other);
            }
        }
    }

    /**
     * Others' movers near enough taken in to run here, and those gone past the bubble, or no longer relayed, or no
     * longer to be run here, let go. A body taken in is run on to now by the run that follows ({@link LevelRewind#enter}).
     */
    private void settleProxies() {
        long now = physics.ticks();
        if (!fullStates.isEmpty()) {
            fullStates.values().removeIf(full -> now - full.heardAt > SILENCE_TICKS);
        }
        if (relayed.isEmpty()) {
            return;
        }
        Vec3 centre = centre();
        for (Iterator<MovementComponent> it = relayed.iterator(); it.hasNext(); ) {
            MovementComponent other = it.next();
            Entity entity = other.hostEntity();
            PhysicsProxy proxy = other.peekPhysicsProxy();
            if (proxy == null
                    || entity == null
                    || entity.level() != physics.level()
                    || !PhysicsProxy.mayRun(other, entity)
                    || now - proxy.newestHeard() > SILENCE_TICKS) {
                other.stopRunningHere();
                it.remove();
                continue;
            }
            if (centre == null) {
                continue; // its own body not there for a moment: nothing to measure from
            }
            double distance = proxy.distanceTo(centre, entity, now);
            if (other.runsHere()) {
                if (distance > LevelRewind.BUBBLE_RADIUS * LevelRewind.BUBBLE_RADIUS) {
                    other.stopRunningHere();
                }
            } else if (distance <= TAKE_IN_RADIUS * TAKE_IN_RADIUS && now - proxy.newestHeard() <= TAKE_IN_TICKS) {
                other.startRunningHere();
            }
        }
    }

    /** How many states relayed as unchanged were taken: tests', and the debugger's. */
    int unchangedStatesHeard() {
        return unchangedStatesHeard;
    }

    /** Others' movers run here now: tests', and the debugger's. */
    List<MovementComponent> running() {
        List<MovementComponent> found = new ArrayList<>();
        for (MovementComponent other : relayed) {
            if (other.runsHere()) {
                found.add(other);
            }
        }
        return found;
    }

    // ---- what MineBox3D asks ----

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
     * a resimulation: the server runs it on input this client does not have. Asked of the synced body's replica only:
     * while the mover is run here ({@link PhysicsProxy}), a body of this client's own stands in for that replica.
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
        mover.noteResimulationStart(entity);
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
