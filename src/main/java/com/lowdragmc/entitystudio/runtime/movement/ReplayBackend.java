package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInput;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Simulates now, and can be told it was wrong — <b>the whole of client prediction, minus the wire.</b>
 *
 * <p>It keeps, per tick: the mover and entity as they were <i>before</i> that tick
 * ({@link MoveSnapshot}), and the input that tick was given. Given a tick number it can put the
 * mover back to how it was then and re-run every input since. That is what a correction from a
 * server does, and it is a complete, testable thing on its own — no packets, no client, no
 * reconciliation policy. Building it now rather than alongside the networking is deliberate: the
 * two known holes in replay are both reachable from here, on a single machine, with a GameTest.
 *
 * <p>Mover's equivalent is {@code MoverNetworkPredictionLiaison}, which delegates the same job to
 * Epic's Network Prediction plugin. We own the buffers instead, because the thing being buffered
 * ({@link MoveSnapshot}) has to include a position, and Minecraft's entity is where that lives.
 *
 * <p><b>Replay re-samples the world; it does not replay a recorded world.</b> {@code MoveEnv} is
 * re-read at each replayed tick, from the position the replay has reached. That is correct — the
 * mover really is at that position — and it is why the snapshot must restore the position: sampling
 * the world from the wrong place is the same bug as solving from the wrong velocity, and it is
 * quieter.
 *
 * <p><b>Bounded.</b> A fixed ring, oldest evicted, no allocation after construction. A history that
 * grew with uptime would be a leak on every entity in the world, and a correction older than the
 * ring is one no client would still be able to act on anyway.
 */
public final class ReplayBackend implements MoveBackend {

    /** Two seconds at twenty ticks — comfortably longer than any round trip worth correcting. */
    public static final int DEFAULT_HISTORY = 40;

    private final Frame[] frames;
    private int stored;
    private int next;

    /**
     * The number a correction names — <b>this backend's own, and the only one.</b>
     *
     * <p>{@code Entity.tickCount} is not it: it is advanced by the level's entity loop, so anything
     * driving an entity by hand (every GameTest here) would stamp every frame with the same number
     * and a correction would find the wrong one. More fundamentally, the sequence has to be
     * something the two ends of a connection agree on, and that is a count of inputs produced, which
     * is exactly what this is.
     *
     * <p><b>Whoever sends a move upstream must send this number</b>, which is why
     * {@link #latestTick()} exists and why the client reads it back after ticking rather than
     * keeping a counter of its own. It kept one, briefly: a static that was never reset, while a
     * fresh backend is minted on every entry into autonomous control. The two agreed only during the
     * very first possession of a client session, and after that every correction named a frame this
     * ring had never heard of — so reconciliation silently degraded to a bare position snap with
     * every input since discarded, behind one debug log.
     */
    private int sequence;

    /**
     * <b>Which prediction this is</b> — sent with every request ({@link MoveBatch#session}) so the
     * server knows when the numbers above start over. Chosen at random rather than counted: the copy
     * that starts over may be a new object on a new player, with nothing to count from, while the
     * server's copy is the one it always was.
     */
    private final int session = java.util.concurrent.ThreadLocalRandom.current().nextInt();

    /** One tick's record: what it started from, and what it was asked to do. */
    private static final class Frame {
        final MoveSnapshot before = new MoveSnapshot();
        final MoveInput input = new MoveInput();
        int tick;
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
        // before consuming, and before solving: this is the state a correction naming this tick
        // would want the mover put back to
        frame.before.capture(mover, entity);
        frame.tick = sequence++;

        MoveInput input = mover.consumeInput();
        input.tick = frame.tick;
        frame.input.copyFrom(input);

        mover.sampleEnv(entity, false);
        mover.solve(input, target);
    }

    /**
     * Puts the mover back to the start of {@code tick} and re-runs every input from then on.
     *
     * <p>The recorded inputs are replayed as they were — <b>not</b> re-taken from the accumulator,
     * which by now holds whatever has been pushed in since and belongs to the next tick. No input is
     * re-recorded either: a replay that appended to the history would grow it without bound and
     * would make the second correction replay the first correction's replay. What each replayed
     * frame started from is, though — see {@link #correctAfter}, which says why.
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
        // watchers are told after the restore and before the replay: one told earlier would be
        // looking at the state that is about to be thrown away, and one told later would have spent
        // the replay reacting to ticks that were, from its point of view, a correction in progress.
        // `tick` is the first frame run again
        mover.rollBackTo(frames[index].before, entity, tick);
        // ⚠️ Muted, not skipped: the replayed ticks warp exactly as the originals did (the warp is
        // part of the simulation), but a script that already heard "warp began" must not hear it
        // again for the same window — no notify fires during a replay either.
        mover.replaying = true;
        try {
            for (int i = 0; i < stored; i++) {
                int at = (oldest() + i) % frames.length;
                if (!isAtOrAfter(at, index)) {
                    continue;
                }
                // re-captured as it goes, as correctAfter does: a second late arrival replaying from a
                // later frame restored the snapshot from before this replay, and undid what it put in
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
     * Applies an authoritative state for the moment <b>after</b> move {@code tick}, and replays every
     * move since.
     *
     * <p><b>After, not before, and the distinction is the whole method.</b> A correction says "at the
     * end of move N you were here" — the server builds it once it has simulated N. A frame in this
     * ring says the opposite: {@code frames[N].before} is the state captured <i>before</i> N was
     * consumed. Restoring the server's post-N state into the pre-N slot and replaying from N
     * inclusive applies N a second time, which lands the client exactly one tick of movement ahead
     * of the server — 0.216 blocks at walking pace, twelve times the tolerance that triggered the
     * correction. The next comparison disagrees again and the whole thing becomes a permanent
     * stutter on a perfect connection.
     *
     * <p>So the replay starts at the first move strictly after {@code tick}. When {@code tick} is the
     * newest move recorded there is nothing to replay and the restore is the entire correction.
     *
     * <p>Each replayed frame's {@code before} is re-captured as it goes, so the ring describes the
     * corrected history rather than the guess it replaced — otherwise a second correction naming a
     * later move would restore a snapshot from a timeline that has already been thrown away.
     *
     * @return false when the moves after {@code tick} are not all still held, in which case nothing
     *         was touched: replaying the ones that survive would silently skip the ones that did not
     */
    public boolean correctAfter(MovementComponent mover, Entity entity, int tick,
                                MoveSnapshot authoritative) {
        IMovementTarget target = mover.target();
        if (target == null || stored == 0) {
            return false;
        }
        // tick == earliestTick() - 1 is the boundary case that still works: every move we hold is
        // after it. Anything older means we have lost inputs in between.
        if (tick < earliestTick() - 1 || tick > latestTick()) {
            return false;
        }

        // ⭐ On a base, put the server's place on it where THIS end saw the base at that frame: the two see a moving
        // deck apart, and the server's capture of it would put the body off the deck this client draws — in the air,
        // where nothing carries it back (doc 58 §11). What this end saw is the state after `tick`: the next frame's
        // start, or the live state when `tick` is the newest
        int after = indexOf(tick + 1);
        authoritative.state().measureAgainstCaptureOf(after >= 0 ? frames[after].before.state() : mover.state());
        // the state is AFTER `tick`: the next is run again
        mover.rollBackTo(authoritative, entity, tick + 1);
        // ⚠️ Muted, not skipped — see replayFrom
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
     * Drops the history without resetting the sequence.
     *
     * <p>The numbering keeps going on purpose: a correction naming a tick from before the forget
     * must miss, and reusing the numbers would make it hit the wrong frame instead.
     *
     * <p>Across a whole possession the pairing is maintained differently and deliberately: a fresh
     * backend starts at zero, and so does the server's record of that driver, so the two agree from
     * the first move. What must not happen is a correction crossing between them — the client drops
     * any in flight when the subject changes.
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

    /** Ring position holding {@code tick}, or -1. Linear over a small fixed array. */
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
