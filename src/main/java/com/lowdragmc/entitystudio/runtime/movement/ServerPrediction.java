package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The server's half of client prediction, for one mover: what arrived from the client and has not been simulated yet,
 * how fast it may be spent, where that client claims it ended up, and whether the two disagree enough to correct.
 *
 * <p>On the mover, not in a table keyed by driver: Unreal hangs {@code FNetworkPredictionData_Server_Character} off
 * {@code UCharacterMovementComponent}, not the {@code AController}. The static table keyed by player uuid that this
 * replaced mixed "who drives what" into movement, and had no notion of side: single-player runs client and
 * integrated server in one JVM with the same ids, so the client thread found the server's record and drained it,
 * halving the silence timeout, doubling the credit rate and racing the server for moves it had not run. A field only
 * the server ever creates cannot do that.
 *
 * <p>Every number here came from a measurement or a fault; see each one.
 */
public final class ServerPrediction {

    /**
     * Ticks of silence before the body is stopped once and left simulating with no intent (falling, sliding to a halt)
     * rather than frozen mid-air. The driver is not let go: a connection that dropped for a moment may come back.
     */
    private static final int SILENCE_TICKS = 10;

    /**
     * Requests held at once, as Unreal's: the fixed-tick input buffer Mover runs on by default holds 32 of a client's
     * frames and drops the oldest only past that; a server that fell behind runs them all as it catches up.
     *
     * <p>It was 4, and a server stall of a fifth of a second threw away moves it had received, leaving it steps behind
     * the client and pulling the player back. Keeping a backlog from standing after a client's own stall, which the
     * small queue also did, is now {@link #TARGET_BACKLOG}'s job, as it is Unreal's time dilation's.
     */
    private static final int MAX_PENDING = 32;

    /**
     * The requests a stream may leave waiting before the server catches up on them: Unreal's time dilation aims the
     * server's buffer at two ({@code LastConsumed - LastRecv + 2}).
     *
     * <p>A client that stalls longer than the server has credit banked bursts more moves than one tick spends, and with
     * moves arriving and spent one a tick the surplus would wait for ever: the body's path right but permanently late
     * for everybody watching. Unreal slows the client by up to a tenth ({@code np.TimeDilation.Max = 1.1}) until its
     * buffer is back to two; a Minecraft
     * client ticks twenty times a second whatever it is told, so here the server runs the stream up to a tenth faster
     * instead ({@link #CATCH_UP_EVERY}). The same moves, spent sooner; the driver's own prediction is untouched.
     */
    private static final int TARGET_BACKLOG = 2;

    /**
     * One move more every this many ticks while the backlog is above {@link #TARGET_BACKLOG}: Unreal's tenth. A physics
     * character's stream drops at once what stood above it all along as many ticks, and is read a tick later after as
     * many ticks of its requests coming late ({@link #tickPhysics}).
     */
    private static final int CATCH_UP_EVERY = 10;

    /**
     * Longer than this many of the server's ticks between two physics ticks, the server stalled: Minecraft runs the
     * ticks it missed back to back after (up to two seconds' worth), and the frames that came meanwhile drain by
     * themselves as it does. A shorter one leaves no more than the cushion over it, gone in as many ticks.
     */
    private static final int SERVER_STALL_TICKS = TARGET_BACKLOG + 1;

    /**
     * The most simulation one tick may spend, in moves.
     *
     * <p>Not one move per tick, a fault with no symptom: with moves arriving exactly as fast as they are consumed, a
     * queue that can shorten by only one a tick grows on every hiccup and never recovers. The path stays right but
     * happens permanently late; other players see it behind and the server resolves hits against that. A credit bounds
     * the rate instead, and the queue drains.
     */
    private static final int MAX_CREDIT = 4;

    /** Moves between corrections, so a disagreement is not answered four times over. */
    private static final int CORRECTION_COOLDOWN = 4;

    /** Claims held at once — see {@link #claims}. */
    private static final int MAX_CLAIMS = 8;

    /**
     * Requests that have arrived and not yet been simulated, oldest first. Keyed by sequence, so redundant resends of
     * one move land in one slot.
     */
    private final TreeMap<Integer, MoveIntent> pending = new TreeMap<>();

    /** The move the entity last simulated, which is the one a correction would be about. */
    private int lastAppliedSeq = -1;

    /** What {@link #newestHeard()} answers before a request of this session has arrived. */
    public static final int NONE_HEARD = Integer.MIN_VALUE;

    /** The newest request this session has heard, simulated or not. */
    private int newestHeard = NONE_HEARD;

    /** Simulation earned and not yet spent, in ticks. Starts at zero: no spending time not yet taken. */
    private int credit;
    /** Ticks the backlog has stood above {@link #TARGET_BACKLOG} toward the next catch-up move. */
    private int behind;
    /** A physics stream's fewest waiting over the ticks {@link #behind} counts: what stood all along them. */
    private int standing;
    /** {@link #newestHeard} as the ticks {@link #behind} counts began. */
    private int heardFrom;
    /** When the last physics tick ran, by the server's clock; 0 before the first. */
    private long lastTickNanos;
    /** The server stalled since the ticks {@link #behind} counts began: they are counted again from after it. */
    private boolean serverStalled;

    /**
     * Where the client claims it ended up, by the move it claimed that for.
     *
     * <p>A map, not one latched pair. Comparing only when the newest claim named the move just applied held only while
     * the queue was empty: one dropped message left a standing backlog of one, and corrections switched off silently
     * for the rest of the session. Keyed by move, the comparison happens whenever the move it describes is simulated.
     */
    private final TreeMap<Integer, Claim> claims = new TreeMap<>();

    /**
     * Everything the client says it ended a move in, not just where.
     *
     * <p>The position only shows that the two sides disagree. The others are what movement is computed from, so a
     * mismatch in one of them is the cause ({@link MoveDebug} names which): the facing rotates a montage's travel, the
     * mode decides which physics ran, and the track position is where in the clip the travel was read. Unreal's
     * character movement sends the first two beside its location ({@code FCharacterNetworkMoveData}); the track
     * position travels the other way there, in the correction
     * ({@code FCharacterMoveResponseDataContainer::RootMotionTrackPosition}), and claiming it is ours. The modifiers
     * ({@link MoveBatch#modifiersOf}) are Mover's own {@code ShouldReconcile}: which rules the body was running under.
     */
    public record Claim(
            double x,
            double y,
            double z,
            float yaw,
            String mode,
            float track,
            int modifiers,
            MoveBatch.BaseClaim base) {

        /**
         * How far, squared, the server's body is from where the client says it is: in the frame of the base both are
         * measured against, standing on it or in the air off it (Unreal reconciles a based body's relative location);
         * in the world when they are on different things, or one on nothing.
         */
        public double distanceSquared(MovementComponent mover, Entity entity) {
            return end().distanceSquared(MoveEnd.of(mover, entity));
        }

        /** What is compared of it: all of it but the track position, which only says why they differ. */
        public MoveEnd end() {
            return new MoveEnd(x, y, z, yaw, mode, modifiers, base);
        }
    }

    /**
     * The move a correction was last sent about, and whether there has been one. The flag is not redundant: seeding
     * the sequence with {@code Integer.MIN_VALUE} instead made the first subtraction overflow into "a correction went
     * out moments ago", and the server never corrected anybody.
     */
    private boolean everCorrected;

    private int lastCorrectionSeq;

    /** Ticks since the last request. Reset by {@link #receive}, counted by {@link #tick}. */
    private int quiet;
    /** Whether the body has already been stopped for going quiet, so it is stopped once. */
    private boolean stopped;

    /** Whether the driver has gone quiet and the body was stopped for it — the stream is not live. */
    public boolean isStopped() {
        return stopped;
    }

    /**
     * Records what a client asked for. Sanitised here and only here: every request crosses this boundary however it
     * was assembled, where a check in the wire decoder would cover only the network. Who may send it is the caller's
     * question.
     */
    public void receive(MoveBatch batch) {
        synchronized (this) {
            // a message with no moves in it is a rejected read, and says nothing about sessions
            if (!batch.moves().isEmpty() && (!inSession || batch.session() != session)) {
                if (inSession) {
                    startOver();
                }
                session = batch.session();
                inSession = true;
            }
            int heardBefore = newestHeard;
            int newest = Integer.MIN_VALUE;
            for (MoveIntent move : batch.moves()) {
                newest = Math.max(newest, move.seq());
                newestHeard = Math.max(newestHeard, move.seq());
                if (move.seq() <= lastAppliedSeq) {
                    cameAfterItsFrame(move);
                    continue;
                }
                if (pending.containsKey(move.seq())) {
                    continue; // a redundant copy of one waiting
                }
                // in place, on the decoded object nothing else has seen: returning a sanitised copy let a caller that
                // dropped the result queue the hostile one
                move.sanitise();
                pending.put(move.seq(), move);
            }
            if (!batch.moves().isEmpty()) {
                idle = newest <= heardBefore;
            }
            // past Unreal's buffer the oldest are passed, what they asked once going on with the next run: a client a
            // second and a half ahead of the server is corrected, as Unreal's is. Passed, not only dropped: their
            // frames
            // are not run on a guess after
            if (pending.size() > MAX_PENDING) {
                int over = pending.size() - MAX_PENDING;
                int to = lastAppliedSeq;
                for (int frame : pending.keySet()) {
                    to = frame;
                    if (--over == 0) {
                        break;
                    }
                }
                passTo(to);
            }
            // the claim belongs to the newest move in the message: the one the client had applied when it measured
            // itself
            if (newest > Integer.MIN_VALUE) {
                claims.put(
                        newest,
                        new Claim(
                                batch.clientX(),
                                batch.clientY(),
                                batch.clientZ(),
                                batch.clientYaw(),
                                batch.clientMode(),
                                batch.clientTrack(),
                                batch.clientModifiers(),
                                batch.clientBase()));
                while (claims.size() > MAX_CLAIMS) {
                    claims.pollFirstEntry();
                }
            }
        }
        quiet = 0;
        stopped = false;
    }

    /**
     * Requests waiting to be simulated. A standing backlog is the fault {@link #MAX_CREDIT} and {@link #TARGET_BACKLOG}
     * prevent, and nothing else shows it: the server runs the right moves late, so the correction check agrees with the
     * client while every other player watches the past.
     */
    public int backlog() {
        synchronized (this) {
            return pending.size();
        }
    }

    /**
     * The request at the head of {@link #backlog()}, the next to be simulated. Package-private: the only way from
     * outside to see which requests are kept rather than how many.
     */
    @Nullable
    MoveIntent oldestPending() {
        synchronized (this) {
            Map.Entry<Integer, MoveIntent> first = pending.firstEntry();
            return first == null ? null : first.getValue();
        }
    }

    /** The move last simulated — what a correction refers to. */
    public int lastAppliedSeq() {
        return lastAppliedSeq;
    }

    /**
     * The newest request heard from the client, simulated or not: the frame it had run when it last said anything, which
     * a frame it has not run yet is counted from ({@code MovementComponent.soonestFrameItsDriverHasNotRun}).
     *
     * @return {@link #NONE_HEARD} before this session's first request
     */
    public int newestHeard() {
        synchronized (this) {
            return newestHeard;
        }
    }

    /**
     * Which of the client's predictions the requests belong to ({@link MoveBatch#session}); the numbers mean something
     * only within one.
     */
    private int session;

    private boolean inSession;

    /**
     * A new prediction on the client: everything numbered by the last one goes. The requests and claims waiting, the
     * move last run, when a correction last went out, and the frames, which the next tick starts again from the new
     * session's numbers ({@link MovementComponent#startNumberingByRequests}). What has been simulated stays: the body
     * is where it is, and the new session goes on from there.
     */
    private void startOver() {
        pending.clear();
        claims.clear();
        lastAppliedSeq = -1;
        newestHeard = NONE_HEARD;
        serverStalled = false;
        everCorrected = false;
        lastCorrectionSeq = 0;
        credit = 0;
        behind = 0;
        numbering = false;
        heardHeld = null;
        heardHeldSeq = NONE_HEARD;
        held = null;
        fault = true;
        notRun = 0;
        askedOnce = null;
        cameLate = false;
        late = 0;
        onTime = 0;
        idle = false;
        ranAt = Long.MIN_VALUE;
        ranFrame = NONE_HEARD;
    }

    /**
     * Simulates {@code mover} for one server tick: once for every request due ({@link #dueThisTick}), and not at all
     * when none is — until the driver has been quiet for {@link #SILENCE_TICKS}, after which the body is stepped with
     * no intent every tick so it does not hang in the air.
     *
     * <p>A gap does not repeat the last request. That is tempting, on the reasoning that a lost packet should not look
     * like a released key — true of how it should feel, false of what it should do: a repeated request is a step the
     * client never took, so the server ends a step ahead of the client per gap and the driver is pulled back. A gap costs nothing: the entity stands still
     * that tick and covers the ground when the moves arrive, the same ground the client covered. Not Unreal's way, whose
     * fixed tick runs a starved frame on the previous input and corrects the client after: a known difference (doc 54
     * §11). A physics character, whose body steps every tick anyway, does run it so ({@link #tickPhysics}).
     */
    public void tick(MovementComponent mover) {
        boolean renumber;
        synchronized (this) {
            // under the lock: a new session arriving asks for it again
            renumber = !numbering;
            numbering = true;
        }
        if (renumber) {
            mover.startNumberingByRequests();
        }
        // quiet and nothing left to run: moves received are run first, as Unreal spends its buffer before it starves;
        // with thirty-two waiting, a driver gone quiet would otherwise leave most of them never run
        if (++quiet > SILENCE_TICKS && nothingToRun(mover)) {
            if (!stopped) {
                stopped = true;
                mover.state().stop();
                mover.consumeInput();
                credit = 0; // these ticks are being spent below, not banked
                synchronized (this) {
                    // a physics character waits for its cushion again, and runs nothing on a guess before: the body
                    // stopped, not the last request again
                    heardHeld = null;
                    heardHeldSeq = NONE_HEARD;
                    held = null;
                    fault = true;
                }
            }
            // no request, so no new number: the body is simulated as the last request again, which
            // keeps what is scheduled for the client's frames waiting for the client
            mover.simulateAsFrame(lastAppliedSeq);
            mover.tickMovement();
            return;
        }

        if (mover.movesInThePhysics()) {
            tickPhysics(mover);
            return;
        }
        // drained under the lock and simulated outside it: requests are handled on the main thread now, but running the
        // solver (which moves an entity through the world) inside a lock a packet handler takes would deadlock the day
        // one is not
        List<MoveIntent> due = dueThisTick();
        MoveDebug.drained(due);
        for (MoveIntent move : due) {
            move.applyTo(mover);
            // numbered as the client numbered it, so a frame means the same move on both ends: an effect scheduled for
            // "frame N" lands on the same tick on each
            mover.simulateAsFrame(move.seq());
            mover.tickMovement();
        }
    }

    /** Nothing waiting, or a physics stream's too few to start it from its cushion. */
    private synchronized boolean nothingToRun(MovementComponent mover) {
        return pending.isEmpty() || (fault && pending.size() < TARGET_BACKLOG && mover.movesInThePhysics());
    }

    /**
     * The requests this tick spends, oldest first, taken off the queue: one a tick, and what was banked while none
     * came ({@link #MAX_CREDIT}) — and one more every {@link #CATCH_UP_EVERY} ticks while a backlog stands above
     * {@link #TARGET_BACKLOG}.
     */
    List<MoveIntent> dueThisTick() {
        List<MoveIntent> due = new ArrayList<>(MAX_CREDIT);
        synchronized (this) {
            credit = Math.min(MAX_CREDIT, credit + 1);
            if (pending.size() > TARGET_BACKLOG) {
                if (++behind >= CATCH_UP_EVERY) {
                    behind = 0;
                    credit++;
                }
            } else {
                behind = 0;
            }
            while (credit > 0 && !pending.isEmpty()) {
                Map.Entry<Integer, MoveIntent> next = pending.pollFirstEntry();
                credit--;
                moveOnTo(next.getKey());
                due.add(next.getValue());
            }
            // a mover just off the physics backend: what its frames passed there asked once
            if (askedOnce != null && !due.isEmpty()) {
                due.getFirst().takeOnceFrom(askedOnce);
                askedOnce = null;
            }
            // back on the physics backend later, the stream starts again from its cushion, on nothing held from before
            fault = true;
            heardHeld = null;
            heardHeldSeq = NONE_HEARD;
            held = null;
            cameLate = false;
            late = 0;
            onTime = 0;
        }
        return due;
    }

    /** Whether the mover has been told its frames are this stream's request numbers. */
    private boolean numbering;

    // ---- a physics character: one frame a tick (doc 61 §3.9, §3.17) ----

    /**
     * The newest request heard that has run, was passed, or came too late to run, and its number: a frame whose request
     * has not come runs on what it held ({@link #held}).
     */
    @Nullable
    private MoveIntent heardHeld;

    private int heardHeldSeq = NONE_HEARD;
    /** What {@link #heardHeld} held, not what it asked once: a START run again would start the move over. */
    @Nullable
    private MoveIntent held;
    /**
     * Waiting for {@link #TARGET_BACKLOG} requests before running the next: as a stream starts, after it went quiet or
     * {@link #idle}, and back on the physics backend.
     */
    private boolean fault = true;
    /**
     * Whether the client's last message said nothing newer than it had: it ticks without making frames (held while the
     * world round it arrives).
     */
    private boolean idle;
    /** Bit {@code n}: the frame {@code n} before {@link #lastAppliedSeq} was not run on its own request, which has not come. */
    private long notRun;
    /** What requests that were not run asked once, for the next frame run: a frame late rather than never. */
    @Nullable
    private MoveIntent askedOnce;
    /** Whether a request came after its frame since the last tick. */
    private boolean cameLate;
    /** Ticks requests came after their frames since {@link #CATCH_UP_EVERY} ticks in a row had none come late. */
    private int late;
    /** Ticks in a row no request came after its frame. */
    private int onTime;
    /** The game time a request of the client's last ran at, and its number: the frame a tick ran, to the bodies' sync. */
    private long ranAt = Long.MIN_VALUE;

    private int ranFrame = NONE_HEARD;

    /**
     * One of the client's frames a tick, and a tick with none still steps. The physics steps every tick whatever came,
     * so on the server as on the client each of the client's frames is one step, which the client's record of each tick
     * is held against.
     *
     * <p>Unreal's networked physics (doc 61 §3.17): every tick runs the client's next frame, on its request if it has
     * come and otherwise on what the last one held ({@code np2.Resim.AllowInputExtrapolation}), its state sent as that
     * frame's; a request that comes after its frame ran is not run, and what it asked once goes on with the next frame
     * run, as Unreal merges an important input it missed into the frame that simulates
     * ({@code NetworkPhysicsComponent.cpp:3273-3311}). A client that stalls has its frames run on what it held while it
     * is silent and drops what it sends late; with its keys as they were, it is not put right at all. Waiting for its
     * requests instead, as this did, ran its frames late, a backlog stood, and each one dropped to drain it pulled the
     * driver back.
     *
     * <p>The cushion is Unreal's: a stream starts once {@link #TARGET_BACKLOG} are waiting, from that far behind the
     * newest. Unreal keeps it there by slowing or speeding the client a little (time dilation); a Minecraft client ticks
     * at its own rate, so the cushion moves whole ticks at a time, the client put right once for each move: a backlog
     * standing above it for {@link #CATCH_UP_EVERY} ticks with the client's frames coming as fast as they ran loses its
     * oldest at once, as many as stood above it all along those ticks, and requests coming late on as many ticks,
     * without as many in a row none did, hold the stream one tick, a step run on what was held as no frame of the
     * client's.
     * Without that, a client whose requests came to arrive late for good (a longer route) would have every frame run on
     * a guess, ChaosMover's fault.
     *
     * <p>Guessing is for a client making frames the server has not heard. One that says it makes none ({@link #idle})
     * is waited for instead, its body held, as before the stream's first frame.
     */
    private void tickPhysics(MovementComponent mover) {
        Entity host = mover.hostEntity();
        long now = host == null ? Long.MIN_VALUE : host.level().getGameTime();
        MoveIntent move = null;
        int seq = NONE_HEARD;
        boolean real = false;
        synchronized (this) {
            // by the server's clock, not by how many came at once: a client making few frames a second sends
            // several together all along
            long clock = Util.getNanos();
            long perTick =
                    host == null ? 50_000_000L : host.level().tickRateManager().nanosecondsPerTick();
            if (lastTickNanos != 0 && clock - lastTickNanos > SERVER_STALL_TICKS * perTick) {
                serverStalled = true;
            }
            lastTickNanos = clock;
            if (fault && pending.size() >= TARGET_BACKLOG) {
                fault = false;
                late = 0;
                onTime = 0;
                behind = 0;
                cameLate = false;
                // a burst waiting as the stream starts: read from the cushion behind the newest, not from the oldest
                // with a backlog to drop one at a time
                passTo(Math.max(pending.firstKey() - 1, pending.lastKey() - TARGET_BACKLOG));
            }
            if (!fault) {
                // not reset by a cushion standing for a moment: a client sending a few frames at a time has one
                // late every few ticks with two waiting in between
                boolean hold = false;
                if (cameLate) {
                    onTime = 0;
                    if (++late >= CATCH_UP_EVERY) {
                        late = 0;
                        hold = true;
                    }
                } else if (++onTime >= CATCH_UP_EVERY) {
                    onTime = 0;
                    late = 0;
                }
                cameLate = false;
                if (hold) {
                    move = held();
                    seq = lastAppliedSeq;
                } else {
                    if (pending.size() > TARGET_BACKLOG) {
                        // what stands is counted from after the server's stall: ticks before it, with fewer waiting,
                        // would have what came meanwhile read as the client keeping pace
                        if (behind == 0 || serverStalled) {
                            behind = 0;
                            serverStalled = false;
                            standing = pending.size();
                            heardFrom = newestHeard;
                        }
                        standing = Math.min(standing, pending.size());
                        if (++behind >= CATCH_UP_EVERY) {
                            behind = 0;
                            // each frame dropped puts the client right: all of it in one, not one every so often.
                            // None while fewer came than the ticks ran, give or take the cushion: a server catching
                            // up after its own stall runs ticks back to back, and drains what waits by itself
                            if ((long) newestHeard - heardFrom >= CATCH_UP_EVERY - 1 - TARGET_BACKLOG) {
                                passTo(lastAppliedSeq + standing - TARGET_BACKLOG);
                            }
                        }
                    } else {
                        behind = 0;
                    }
                    seq = lastAppliedSeq + 1;
                    Map.Entry<Integer, MoveIntent> next = pending.firstEntry();
                    real = next != null && next.getKey() == seq;
                    if (real) {
                        move = pending.pollFirstEntry().getValue();
                        heard(move);
                    } else if (idle) {
                        // a client ticking without making frames (held while the world round it arrives) has none
                        // to guess: one run for it would be a frame it never makes, and its numbers would stay behind
                        // the server's for good. It is waited for as a stream starting
                        fault = true;
                    } else {
                        move = held();
                    }
                    if (move != null) {
                        moveOnTo(seq);
                        if (!real) {
                            notRun |= 1;
                        }
                        if (askedOnce != null) {
                            if (!real) {
                                move = move.copy();
                            }
                            move.takeOnceFrom(askedOnce);
                            askedOnce = null;
                        }
                        ranAt = now;
                        ranFrame = seq;
                    }
                }
            }
        }
        if (move == null) {
            // nothing of the stream's to run: the body held where it is, as the clients running it are told
            // (MoveRelay) and as a client held for its world holds its own
            mover.holdBodyStill();
            return;
        }
        if (real) {
            MoveDebug.drained(List.of(move));
        }
        move.applyTo(mover);
        mover.simulateAsFrame(seq);
        mover.tickMovement();
    }

    /** What the newest request heard held, made once per request. Null before any. */
    @Nullable
    private MoveIntent held() {
        if (held == null && heardHeld != null) {
            held = heardHeld.heldOnly();
        }
        return held;
    }

    /** {@code move} the word of what the client holds, if no later one has been heard. */
    private void heard(MoveIntent move) {
        if (move.seq() > heardHeldSeq) {
            heardHeld = move;
            heardHeldSeq = move.seq();
            held = null;
        }
    }

    /** {@link #lastAppliedSeq} on to {@code frame}, and what is remembered of the frames passed with it. */
    private void moveOnTo(int frame) {
        // long: the numbers are the client's, any two of them
        long by = (long) frame - lastAppliedSeq;
        notRun = by < 0 || by >= Long.SIZE ? 0 : notRun << by;
        lastAppliedSeq = frame;
    }

    /**
     * The frames up to {@code frame} passed without running them, in one step however many: what their requests asked
     * once goes on with the next frame run, and those whose requests have not come are remembered as not run.
     */
    private void passTo(int frame) {
        long by = (long) frame - lastAppliedSeq;
        if (by <= 0) {
            return;
        }
        moveOnTo(frame);
        notRun |= by >= Long.SIZE ? -1L : (1L << by) - 1;
        Map<Integer, MoveIntent> passed = pending.headMap(frame, true);
        for (MoveIntent move : passed.values()) {
            long back = (long) frame - move.seq();
            if (back < Long.SIZE) {
                notRun &= ~(1L << back);
            }
            takeOnce(move);
            heard(move);
        }
        passed.clear();
    }

    /** What {@code from} asked once, for the next frame run; of two asks of one kind the later wins, as the frame's own does. */
    private void takeOnce(MoveIntent from) {
        if (!from.asksOnce()) {
            return;
        }
        boolean later = askedOnce == null || from.seq() > askedOnce.seq();
        MoveIntent into = later ? new MoveIntent(from.seq()) : askedOnce;
        into.takeOnceFrom(from);
        if (later && askedOnce != null) {
            into.takeOnceFrom(askedOnce);
        }
        askedOnce = into;
    }

    /**
     * A request for a frame already passed: a redundant copy, or one whose frame ran without it ({@link #notRun}), which
     * is not run but asks once with the next one run, and is a later word of what is held than the last one heard.
     */
    private void cameAfterItsFrame(MoveIntent move) {
        long back = (long) lastAppliedSeq - move.seq();
        if (back >= Long.SIZE || (notRun & (1L << back)) == 0) {
            return;
        }
        notRun &= ~(1L << back);
        cameLate = true;
        move.sanitise();
        takeOnce(move);
        heard(move);
    }

    /** The client's frame a physics character ran in the server tick at {@code gameTime} (doc 61 §3.9), or {@code NONE_HEARD}. */
    public synchronized int frameRanAt(long gameTime) {
        return ranAt == gameTime ? ranFrame : NONE_HEARD;
    }

    /**
     * A physics character's state after the client's frame that the server tick at {@code gameTime} ran, sent to that
     * client every frame (doc 61 §3.9.4). Unreal's networked physics replicates the character's whole state, and a
     * client running its frames again puts it in at every frame it has one for: the mode, the layered moves, the
     * facing, not only where the body is. Null on a tick that ran none.
     */
    @Nullable
    public MoveCorrection frameStateFor(MovementComponent mover, long gameTime) {
        int frame = frameRanAt(gameTime);
        return frame == NONE_HEARD || !mover.movesInThePhysics() ? null : MoveCorrection.of(frame, mover);
    }

    /**
     * The body was put somewhere by the server after the move last run: what the client is told, so it runs the moves
     * since again from there ({@link MoveCorrection#teleport}). Null before any move has run, when there is nothing to
     * run again.
     *
     * <p>Every claim already heard for a later move was measured before the client knew, and goes; ones still on their
     * way wait out the cooldown a correction would, as a correction's own echo does.
     */
    @Nullable
    public MoveCorrection teleported(MovementComponent mover) {
        synchronized (this) {
            if (lastAppliedSeq < 0 || mover.movesInThePhysics()) {
                return null;
            }
            claims.clear();
            everCorrected = true;
            lastCorrectionSeq = lastAppliedSeq;
            return MoveCorrection.teleportOf(lastAppliedSeq, mover);
        }
    }

    /**
     * Whether the server and the client disagree about where {@code entity} ended up, and the correction to send if they
     * do. Called after the entity has simulated. Compares only the client's claim for the move just applied: any other
     * describes a different moment, and the difference would be the network, not an error.
     *
     * @return null when they agree, when there is nothing to compare, or while one is already in
     *         flight
     */
    @Nullable
    public MoveCorrection correctionFor(MovementComponent mover, Entity entity) {
        synchronized (this) {
            Claim claim = claims.remove(lastAppliedSeq);
            // everything older describes a moment that has passed and will never be compared
            claims.headMap(lastAppliedSeq, true).clear();
            // a physics character is not corrected: its state goes to its client every frame instead, and the client
            // runs its frames again from it where its body is off. Unreal's networked physics, which does not hold the
            // mover's state against the client's (doc 61 §3.9.4)
            if (claim == null || mover.movesInThePhysics()) {
                return null;
            }
            if (everCorrected && lastAppliedSeq - lastCorrectionSeq < CORRECTION_COOLDOWN) {
                return null;
            }
            // the mover's, the same question its client asks of a correction before taking it
            if (mover.endedAlike(claim.end(), MoveEnd.of(mover, entity))) {
                return null;
            }
            everCorrected = true;
            lastCorrectionSeq = lastAppliedSeq;
            MoveDebug.serverCorrecting(lastAppliedSeq, claim, entity, mover);
            // no position argument: the mover's state holds where the body is, relative to what it stands on, and the
            // correction is made of that
            return MoveCorrection.of(lastAppliedSeq, mover);
        }
    }
}
