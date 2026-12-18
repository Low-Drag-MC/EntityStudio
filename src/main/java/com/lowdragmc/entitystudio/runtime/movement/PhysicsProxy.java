package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Client: another's mover on the physics backend — a car somebody drives or left parked, another player's physics
 * character, any mod's — as the server relays it to this client ({@link MoveRelay}), and run here in this client's own
 * timeline while it is near what this client predicts (doc 61 §3.16). Unreal's resimulated simulated proxy: each frame
 * runs on what the server ran it on where that has been heard, else on the newest heard with what it asked once taken
 * out; a run of the physics again ({@code LevelRewind}) runs its frames again, starting from the server's state where
 * one has come, each on what has been heard of it by then. An input heard after its frame ran on a guess does not ask
 * for a run by itself, as Unreal's does not by default ({@code np2.Resim.CompareInputToTriggerRewind}): its body
 * further off the server's word than the physics allows does ({@code LevelRewind.know}).
 *
 * <p>Its body is one of this client's own, made as the server's is ({@link MovementComponent#createPhysicsTarget}),
 * standing in for the synced body (MineBox3D's {@code SyncedBodies.standIn}), which starts it where the server last
 * said and runs it on to now with the rest of the bubble.
 *
 * <p>Who runs one and when is the prediction of this client's own body's to say ({@link PhysicsPrediction}); the mover
 * stays a simulated proxy throughout: it schedules nothing and is steered by nothing here.
 */
public final class PhysicsProxy implements MoveBackend, LevelPhysics.TickListener {

    /** As many frames as the prediction of a client's own body keeps. */
    private static final int HISTORY = ReplayBackend.DEFAULT_HISTORY;

    private final MovementComponent mover;
    private final Heard[] heard = new Heard[HISTORY];
    private final Frame[] frames = new Frame[HISTORY];
    private long newestHeard = Long.MIN_VALUE;

    /** The body it runs, while it runs here. */
    @Nullable
    private PhysicsBodyTarget running;

    /** The next frame run again is a run's first, which starts from its own recorded start. */
    private boolean first = true;

    /** The run has put the mover back once, which is all its watchers are told of it. */
    private boolean rolledBack;

    /** Reused: a frame's input as the solver gets it, which may write into it. */
    private final MoveInput solving = new MoveInput();
    /** Reused: the server's state decoded on its way into a frame. */
    private final MoveSnapshot decoded = new MoveSnapshot();
    /** Where the newest heard state had the body and how fast it went, for {@link #distanceTo}. */
    @Nullable
    private MoveState lastHeardState;

    /** The bytes {@link #lastHeardState} was read from: one relayed as unchanged is not read again. */
    @Nullable
    private byte[] lastHeardStateBytes;

    /** One tick of the server's, as heard: what the frame then ran on, and the state the steps left it in. */
    private static final class Heard {
        long tick = Long.MIN_VALUE;
        /** Whether the server ran a frame then; one it did not held the body as it was. */
        boolean ran;

        final MoveInput input = new MoveInput();

        byte[] state;
    }

    /** One frame run here, by the physics tick it went into. */
    private static final class Frame {
        long tick = Long.MIN_VALUE;
        final MoveSnapshot before = new MoveSnapshot();

        @Nullable
        PhysicsBodyTarget.Memo memo;
        /** {@link #before} holds the server's state, which a run again starts the frame from. */
        boolean fromServer;
    }

    PhysicsProxy(MovementComponent mover) {
        this.mover = mover;
        for (int i = 0; i < HISTORY; i++) {
            heard[i] = new Heard();
            frames[i] = new Frame();
        }
    }

    @Override
    public String id() {
        return "es:physics_proxy";
    }

    /**
     * Whether {@code mover} is one a client may run here: running, on the physics backend, moving its own body, which
     * rides nothing, and nobody's to steer from this client.
     */
    static boolean mayRun(MovementComponent mover, Entity entity) {
        return entity.level().isClientSide
                && !entity.isRemoved()
                && mover.isActive()
                && mover.role() == MovementRole.SIMULATED
                && mover.isPhysicsBackend()
                && mover.ownsTarget()
                && !entity.isPassenger();
    }

    boolean isRunning() {
        return running != null;
    }

    @Nullable
    PhysicsBodyTarget running() {
        return running;
    }

    /** The newest tick heard of, or {@link Long#MIN_VALUE}. */
    long newestHeard() {
        return newestHeard;
    }

    // ---- what the server relays ----

    /**
     * The server's tick this client's own tick {@code tick} is, as relayed: what the frame ran on ({@code input}, null
     * where none ran) and the state the steps left it in. Held against what was run here, while it runs here.
     *
     * @return false where it was not taken: older than what is held, or its input could not be read
     */
    boolean heard(long tick, @Nullable byte[] input, byte[] state) {
        if (newestHeard != Long.MIN_VALUE && tick <= newestHeard - HISTORY) {
            return false;
        }
        Heard h = heard[slot(tick)];
        if (input != null) {
            try {
                h.input.read(ESStateBytes.reading(input));
            } catch (RuntimeException e) {
                h.tick = Long.MIN_VALUE;
                WarnOnce.warn("physics-proxy-input", e, "a relayed move input could not be read; skipping it");
                return false;
            }
        }
        h.tick = tick;
        h.ran = input != null;
        h.state = state;
        newestHeard = Math.max(newestHeard, tick);
        if (running != null) {
            startNextFromTheServers(tick, h);
        }
        return true;
    }

    /**
     * The state the server's steps left {@code tick} in, the start of the frame run after it for when the physics runs
     * again (as {@code ReplayBackend.serverStateAfter} for a client's own body).
     */
    private void startNextFromTheServers(long tick, Heard h) {
        PhysicsBodyTarget physical = running;
        Entity entity = mover.hostEntity();
        if (physical == null || entity == null) {
            return;
        }
        Frame next = frameAt(tick + 1);
        if (next != null
                && physical.physics().rewind().canResimulateFrom(tick + 1)
                && new MoveCorrection(0, h.state).into(decoded, mover, entity)) {
            next.before.state().copyFrom(decoded.state());
            next.fromServer = true;
        }
    }

    // ---- running here ----

    /**
     * Runs {@code physical}, made for this mover here, from now on: its body stands in for the synced one, started where
     * the server last said and run on to now.
     */
    void start(PhysicsBodyTarget physical) {
        running = physical;
        first = true;
        rolledBack = false;
        for (Frame frame : frames) {
            frame.tick = Long.MIN_VALUE;
            frame.memo = null;
        }
        LevelPhysics physics = physical.physics();
        physics.addTickListener(this);
        physics.sync().standIn(EntityShapes.tagOf(physical.entity()), mover.physicsBodyName(), physical.body());
    }

    /** Runs it here no more: the synced body back where the server last said. Before the body goes. */
    void stop() {
        PhysicsBodyTarget physical = running;
        if (physical == null) {
            return;
        }
        running = null;
        LevelPhysics physics = physical.physics();
        physics.removeTickListener(this);
        physics.sync().stopStandingIn(physical.body());
    }

    /** One frame of it, into the physics tick about to be stepped. */
    @Override
    public void tick(MovementComponent mover, Entity entity) {
        PhysicsBodyTarget physical = running;
        if (physical == null || mover.target() != physical) {
            SimulatedBackend.INSTANCE.tick(mover, entity);
            return;
        }
        long tick = physical.nextTick();
        Frame frame = frames[slot(tick)];
        frame.tick = tick;
        frame.fromServer = false;
        frame.before.capture(mover, entity);
        frame.memo = physical.remember(frame.memo);
        // nothing here steers it: whatever was pushed into this copy is not its input
        mover.consumeInput();
        run(entity, physical, frame, false);
    }

    private void run(Entity entity, PhysicsBodyTarget physical, Frame frame, boolean resimulating) {
        Heard h = heardAt(frame.tick);
        if (h != null ? !h.ran : !guess(frame.tick, solving)) {
            physical.holdStill();
            return;
        }
        if (h != null) {
            solving.copyFrom(h.input);
        }
        solving.tick = (int) frame.tick;
        mover.sampleEnv(entity, resimulating);
        mover.solve(solving, physical);
    }

    /**
     * For a frame not heard of: the newest heard before it, without what it asked once; nothing with none heard.
     *
     * @return false where the newest heard ran nothing, the server holding the body still (its stream waiting for the
     *     client): held still here too, not walked on what ran before it
     */
    private boolean guess(long tick, MoveInput into) {
        Heard newest = null;
        for (Heard h : heard) {
            if (h.tick < tick && h.tick > tick - HISTORY && (newest == null || h.tick > newest.tick)) {
                newest = h;
            }
        }
        if (newest == null) {
            into.clear();
            into.copyIntentBlocksFrom(MoveIntent.NONE);
            return true;
        }
        if (!newest.ran) {
            return false;
        }
        into.copyFrom(newest.input);
        into.forgetAskedOnce();
        return true;
    }

    @Override
    public void beforeResimTick(LevelPhysics physics, long tick) {
        PhysicsBodyTarget physical = running;
        Entity entity = mover.hostEntity();
        // a body out of the run is left as it is (LevelRewind.resimulate)
        if (physical == null
                || entity == null
                || !physical.isFor(entity)
                || !physical.body().isEnabled()) {
            return;
        }
        mover.noteResimulationStart(entity);
        Frame frame = frames[slot(tick)];
        boolean ran = frame.tick == tick;
        if (!ran) {
            // a frame from before it ran here, run now for the first time: from the server's state, which the bubble
            // started its body from
            frame.tick = tick;
            frame.fromServer = false;
        }
        mover.replaying = true;
        try {
            if (first) {
                if (ran) {
                    putBack(frame.before, entity, tick);
                    if (frame.memo != null && !frame.fromServer) {
                        physical.rewind(frame.memo);
                    } else {
                        physical.keepTheBody();
                    }
                } else {
                    if (serverStateBefore(tick, entity)) {
                        putBack(decoded, entity, tick);
                    }
                    physical.keepTheBody();
                }
                first = false;
            } else if (ran && frame.fromServer) {
                putBack(frame.before, entity, tick);
                physical.keepTheBody();
            }
            mover.pullPhysics(physical);
            frame.memo = physical.remember(frame.memo);
            frame.before.capture(mover, entity);
            run(entity, physical, frame, true);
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
        Entity entity = mover.hostEntity();
        if (!first && entity != null) {
            mover.afterReplay(entity);
        }
        first = true;
        rolledBack = false;
    }

    private void putBack(MoveSnapshot snapshot, Entity entity, long tick) {
        if (rolledBack) {
            mover.rollBackAgainTo(snapshot, entity, (int) tick);
        } else {
            mover.rollBackTo(snapshot, entity, (int) tick);
            rolledBack = true;
        }
    }

    /** The newest state the server said it ended a tick before {@code tick} in, into {@link #decoded}. */
    private boolean serverStateBefore(long tick, Entity entity) {
        Heard newest = null;
        for (Heard h : heard) {
            if (h.tick < tick && h.tick >= tick - HISTORY && (newest == null || h.tick > newest.tick)) {
                newest = h;
            }
        }
        return newest != null && new MoveCorrection(0, newest.state).into(decoded, mover, entity);
    }

    // ---- where it is, for who runs it ----

    /**
     * How far {@code centre} is from the body, squared: where it is while it runs here, else where the newest state heard
     * puts it, carried on at its speed then to the frame about to run — a body heard a round trip ago is further on.
     */
    double distanceTo(Vec3 centre, Entity entity, long now) {
        AABB box = entity.getBoundingBox();
        if (running == null && newestHeard != Long.MIN_VALUE) {
            Heard h = heard[slot(newestHeard)];
            if (lastHeardStateBytes != h.state) {
                MoveState read = lastHeardState == null ? new MoveState() : lastHeardState;
                read.copyFrom(mover.state());
                lastHeardState = MoveStateCodec.read(h.state, mover, read) ? read : null;
                lastHeardStateBytes = h.state;
            }
            if (lastHeardState != null) {
                double ahead = (now + 1 - h.tick) / 20.0;
                MoveState s = lastHeardState;
                box = box.move(
                        s.locationX() + s.velocity.x * ahead - entity.getX(),
                        s.locationY() + s.velocity.y * ahead - entity.getY(),
                        s.locationZ() + s.velocity.z * ahead - entity.getZ());
            }
        }
        double dx = Math.max(0, Math.max(box.minX - centre.x, centre.x - box.maxX));
        double dy = Math.max(0, Math.max(box.minY - centre.y, centre.y - box.maxY));
        double dz = Math.max(0, Math.max(box.minZ - centre.z, centre.z - box.maxZ));
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Before the entities tick, on the client: the prediction of the client's own body takes the server's word, takes
     * others' in and lets them go, and runs again what all that asked for (doc 61 §3.16).
     */
    public static void beforeTheEntitiesTick(Level level) {
        PhysicsPrediction prediction = PhysicsPrediction.of(level);
        if (prediction != null) {
            prediction.beforeTheEntitiesTick();
        }
    }

    @Nullable
    private Heard heardAt(long tick) {
        Heard h = heard[slot(tick)];
        return h.tick == tick ? h : null;
    }

    @Nullable
    private Frame frameAt(long tick) {
        Frame frame = frames[slot(tick)];
        return frame.tick == tick ? frame : null;
    }

    private static int slot(long tick) {
        return (int) Math.floorMod(tick, (long) HISTORY);
    }
}
