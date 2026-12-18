package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Simulates now, and can be told it was wrong: client prediction minus the wire. Per tick it keeps the mover and
 * entity as they were before that tick ({@link MoveSnapshot}) and the input the tick was given, so it can put the mover
 * back to any held tick and re-run every input since — what a server correction does, testable on one machine.
 *
 * <p>Mover's equivalent is {@code MoverNetworkPredictionLiaison}, which delegates to Epic's Network Prediction plugin.
 * We own the buffers because the snapshot must include the entity's position.
 *
 * <p>Replay re-samples the world rather than replaying a recorded one: {@code MoveEnv} is re-read at each replayed
 * tick from the position the replay has reached. That is why the snapshot must restore the position; sampling from
 * the wrong place is the same bug as solving from the wrong velocity, only quieter.
 *
 * <p>Bounded: a fixed ring, oldest evicted, no allocation after construction. A correction older than the ring is one
 * no client could act on anyway.
 */
public final class ReplayBackend implements MoveBackend {

    /** Two seconds, longer than any round trip worth correcting. */
    public static final int DEFAULT_HISTORY = 40;

    private final Frame[] frames;
    private int stored;
    private int next;

    /**
     * The number a correction names: this backend's own, and the only one. Not {@code Entity.tickCount}, which the
     * level's entity loop advances (an entity driven by hand stamps every frame alike); the two ends must agree on a
     * count of inputs produced, which this is.
     *
     * <p>Whoever sends a move upstream must send this number, read back through {@link #latestTick()} after ticking,
     * not a counter of their own: a separate counter that was never reset stopped matching once a fresh backend was
     * made, and every correction degraded to a bare position snap.
     */
    private int sequence;

    /**
     * Which prediction this is, sent with every request ({@link MoveBatch#session}) so the server knows when the
     * numbers above start over. Random, not counted: the copy starting over may be a new object with nothing to count
     * from, while the server's copy is the one it always was.
     */
    private final int session = ThreadLocalRandom.current().nextInt();

    /** One tick's record: what it started from, and what it was asked to do. */
    private static final class Frame {
        final MoveSnapshot before = new MoveSnapshot();
        final MoveInput input = new MoveInput();
        int tick;
        /** For a physics character (doc 61 §3.9): the physics tick it went into, and its body's start. */
        long physicsTick = Long.MIN_VALUE;

        /** Made by the target the first time, then written over: one kind of target to a mover at a time. */
        @Nullable
        PhysicsBodyTarget.Memo memo;
        /** {@link #before} holds the server's state ({@link #serverStateAfter}), which a physics re-run starts from. */
        boolean fromServer;
    }

    public ReplayBackend() {
        this(DEFAULT_HISTORY);
    }

    public ReplayBackend(int history) {
        if (history < 1) {
            throw new IllegalArgumentException("history must be at least one tick, got " + history);
        }
        frames = new Frame[history];
        for (int i = 0; i < history; i++) {
            frames[i] = new Frame();
        }
    }

    @Override
    public String id() {
        return "es:replay";
    }

    @Override
    public void tick(MovementComponent mover, Entity entity) {
        IMovementTarget target = mover.target();
        if (target == null) {
            return;
        }
        Frame frame = push();
        // before consuming and solving: the state a correction naming this tick puts the mover back to
        frame.before.capture(mover, entity);
        frame.tick = sequence++;
        frame.fromServer = false;
        if (target instanceof PhysicsBodyTarget physical) {
            frame.physicsTick = physical.nextTick();
            frame.memo = physical.remember(frame.memo);
        } else {
            frame.physicsTick = Long.MIN_VALUE;
        }

        MoveInput input = mover.consumeInput();
        input.tick = frame.tick;
        frame.input.copyFrom(input);

        mover.sampleEnv(entity, false);
        mover.solve(input, target);
    }

    /** The physics tick a physics character's frame {@code tick} went into, or {@link Long#MIN_VALUE} (doc 61 §3.9). */
    public long physicsTickOf(int tick) {
        int index = indexOf(tick);
        return index < 0 ? Long.MIN_VALUE : frames[index].physicsTick;
    }

    /**
     * During a re-run of the level's physics, runs again the frame that went into physics tick {@code physicsTick}
     * (doc 61 §3.9) — Unreal's resimulation running each step's recorded input. The first frame of a run starts from
     * its own recorded start; a frame holding the server's state ({@link #serverStateAfter}) starts from that, as
     * Unreal applies the received state at every frame it resimulates; the rest from where the one before ended. Each
     * reads its body as the run has it, and its start is re-recorded as it goes, as in {@link #correctAfter}.
     *
     * @return whether a frame went into that tick
     */
    boolean rerunPhysicsTick(
            MovementComponent mover, Entity entity, PhysicsBodyTarget physical, long physicsTick, boolean first) {
        int index = -1;
        for (int i = 0; i < stored; i++) {
            int at = (oldest() + i) % frames.length;
            if (frames[at].physicsTick == physicsTick) {
                index = at;
            }
        }
        if (index < 0) {
            return false;
        }
        Frame frame = frames[index];
        if (first) {
            mover.rollBackTo(frame.before, entity, frame.tick);
            if (frame.memo != null) {
                physical.rewind(frame.memo);
            } else {
                physical.keepTheBody();
            }
        } else if (frame.fromServer) {
            mover.rollBackAgainTo(frame.before, entity, frame.tick);
            physical.keepTheBody();
        }
        mover.pullPhysics(physical);
        frame.memo = physical.remember(frame.memo);
        frame.before.capture(mover, entity);
        mover.sampleEnv(entity, true);
        mover.solve(frame.input, physical);
        return true;
    }

    /**
     * The server's state after a physics character's move {@code tick}, put in as the next frame's start (doc 61
     * §3.9.4) for whichever physics re-run comes through that frame. The body's place comes from the bodies' sync, so
     * only what the physics does not hold is taken from it; and only the state, since what the entity had walked then
     * is the frame's own.
     *
     * @return the physics tick of the frame it was put into, or {@link Long#MIN_VALUE} when there is no next frame held
     *         or the physics cannot re-run from it
     */
    long serverStateAfter(PhysicsBodyTarget physical, int tick, MoveSnapshot server) {
        int next = indexOf(tick + 1);
        if (next < 0
                || frames[next].physicsTick == Long.MIN_VALUE
                || !physical.physics().rewind().canResimulateFrom(frames[next].physicsTick)) {
            return Long.MIN_VALUE;
        }
        frames[next].before.state().copyFrom(server.state());
        frames[next].fromServer = true;
        return frames[next].physicsTick;
    }

    /**
     * A physics character's correction, sent only while the server was not yet running it in the physics (otherwise
     * its frame states are sent instead). Put in through {@link #serverStateAfter} for the physics to re-run from
     * there; with no frame to put it in, taken as this copy's state now, as {@link #correctAfter}'s caller takes one it
     * cannot replay onto.
     *
     * @return the physics tick to re-run from, or {@link Long#MIN_VALUE} when it was taken now
     */
    long correctPhysicsAfter(
            MovementComponent mover, Entity entity, PhysicsBodyTarget physical, int tick, MoveSnapshot authoritative) {
        long from = serverStateAfter(physical, tick, authoritative);
        if (from != Long.MIN_VALUE) {
            return from;
        }
        mover.rollBackTo(authoritative, entity, tick + 1);
        physical.keepTheBody();
        return Long.MIN_VALUE;
    }

    /**
     * Puts the mover back to the start of {@code tick} and re-runs every input from then on.
     *
     * <p>The recorded inputs are replayed as they were, not re-taken from the accumulator, which now belongs to the
     * next tick. No input is re-recorded (appending would grow the history and make a second correction replay the
     * first one's replay); what each replayed frame started from is ({@link #correctAfter} says why).
     *
     * @return false when that tick is no longer in the ring, in which case nothing was touched
     */
    public boolean replayFrom(MovementComponent mover, Entity entity, int tick) {
        int index = indexOf(tick);
        if (index < 0) {
            return false;
        }
        IMovementTarget target = mover.target();
        if (target == null) {
            return false;
        }
        // watchers are told after the restore and before the replay: earlier they would see the state about to be
        // thrown away, later they would have reacted to ticks of a correction in progress. `tick` is the first
        // frame run again
        mover.rollBackTo(frames[index].before, entity, tick);
        // muted, not skipped: replayed ticks warp as the originals did (the warp is simulation), but a script that
        // heard "warp began" must not hear it again for the same window; no notify fires during a replay either
        mover.replaying = true;
        try {
            for (int i = 0; i < stored; i++) {
                int at = (oldest() + i) % frames.length;
                if (!isAtOrAfter(at, index)) {
                    continue;
                }
                // re-captured as it goes, as in correctAfter: otherwise a second replay from a later frame
                // restores the snapshot from before this one and undoes it
                frames[at].before.capture(mover, entity);
                mover.sampleEnv(entity, true);
                mover.solve(frames[at].input, target);
            }
        } finally {
            mover.replaying = false;
        }
        mover.afterReplay(entity);
        return true;
    }

    /**
     * Applies an authoritative state for the moment after move {@code tick}, and replays every move since.
     *
     * <p>After, not before: a correction says "at the end of move N you were here", while {@code frames[N].before} is
     * the state before N. Restoring the post-N state there and replaying from N inclusive applies N twice, a tick of
     * movement ahead of the server (twelve times the tolerance at walking pace) — a permanent stutter on a perfect
     * connection. So the replay starts strictly after {@code tick}; when {@code tick} is the newest move, the restore
     * is the whole correction.
     *
     * <p>Each replayed frame's {@code before} is re-captured, so the ring holds the corrected history; otherwise a
     * second correction naming a later move would restore a snapshot from a discarded timeline.
     *
     * @return false when the moves after {@code tick} are not all still held, and nothing was touched: replaying the
     *         survivors would silently skip the rest
     */
    public boolean correctAfter(MovementComponent mover, Entity entity, int tick, MoveSnapshot authoritative) {
        IMovementTarget target = mover.target();
        if (target == null || stored == 0) {
            return false;
        }
        // tick == earliestTick() - 1 still works: every move held is after it. Older means inputs were lost
        if (tick < earliestTick() - 1 || tick > latestTick()) {
            return false;
        }

        // On a base, put the server's place on it where this end saw the base at that frame: the ends see a moving
        // deck apart, and the server's capture would put the body off the deck this client draws, in the air where
        // nothing carries it back (doc 58 §11). What this end saw is the state after `tick`: the next frame's start,
        // or the live state when `tick` is the newest
        int after = indexOf(tick + 1);
        authoritative.state().measureAgainstCaptureOf(after >= 0 ? frames[after].before.state() : mover.state());
        // the state is after `tick`: the next is run again
        mover.rollBackTo(authoritative, entity, tick + 1);
        // muted, not skipped: see replayFrom
        mover.replaying = true;
        try {
            for (int i = 0; i < stored; i++) {
                int at = (oldest() + i) % frames.length;
                if (frames[at].tick <= tick) {
                    continue;
                }
                frames[at].before.capture(mover, entity);
                mover.sampleEnv(entity, true);
                mover.solve(frames[at].input, target);
            }
        } finally {
            mover.replaying = false;
        }
        mover.afterReplay(entity);
        return true;
    }

    /** The state and position recorded at the start of {@code tick}, or null if it has aged out. */
    @Nullable
    public MoveSnapshot snapshotAt(int tick) {
        int index = indexOf(tick);
        return index < 0 ? null : frames[index].before;
    }

    /** How many ticks are currently remembered. Never more than the ring. */
    public int recorded() {
        return stored;
    }

    /** The oldest tick still correctable, or -1 when nothing has been recorded. */
    public int earliestTick() {
        return stored == 0 ? -1 : frames[oldest()].tick;
    }

    /** See {@link #session}. */
    public int session() {
        return session;
    }

    /** The tick most recently simulated, or -1 when nothing has been. */
    public int latestTick() {
        return stored == 0 ? -1 : frames[(next - 1 + frames.length) % frames.length].tick;
    }

    /**
     * Drops the history without resetting the sequence: a correction naming a tick from before the forget must miss,
     * and reused numbers would make it hit the wrong frame.
     *
     * <p>Each time a copy becomes autonomous it gets a fresh backend, starting at zero under a new {@link #session},
     * and the server starts its record over with the session, so the two agree from the first move. A correction must
     * not cross between backends: the client drops any in flight when it stops predicting
     * ({@code MovementComponent.assumeRole}).
     */
    public void forget() {
        stored = 0;
        next = 0;
    }

    private Frame push() {
        Frame frame = frames[next];
        next = (next + 1) % frames.length;
        if (stored < frames.length) {
            stored++;
        }
        return frame;
    }

    private int oldest() {
        return (next - stored + frames.length) % frames.length;
    }

    /** Ring position holding {@code tick}, or -1. */
    private int indexOf(int tick) {
        for (int i = 0; i < stored; i++) {
            int at = (oldest() + i) % frames.length;
            if (frames[at].tick == tick) {
                return at;
            }
        }
        return -1;
    }

    /** Whether ring position {@code at} is at or after {@code from} in recording order. */
    private boolean isAtOrAfter(int at, int from) {
        int start = oldest();
        int offsetAt = (at - start + frames.length) % frames.length;
        int offsetFrom = (from - start + frames.length) % frames.length;
        return offsetAt >= offsetFrom;
    }
}
