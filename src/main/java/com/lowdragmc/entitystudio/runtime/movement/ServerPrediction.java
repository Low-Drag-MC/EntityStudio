package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The server's half of client prediction, for one mover.</b>
 *
 * <p>What arrived from the client that has not been simulated yet, how fast it may be spent, where
 * that client claims it ended up, and whether the two disagree enough to correct.
 *
 * <p><b>On the mover, not in a table keyed by driver.</b> That is Unreal's placement —
 * {@code FNetworkPredictionData_Server_Character} hangs off {@code UCharacterMovementComponent}, not
 * off the {@code AController} — and it is what this replaced. The table version was keyed by player
 * uuid, which had two costs. One is that "who is driving what" and "what has been simulated" are
 * different questions and only the second belongs to movement. The other is that a static table has
 * no notion of <b>side</b>: single-player runs the client and the integrated server in one JVM, and
 * entity ids and player uuids match across them, so the client thread found the server's record and
 * drained it — measured at 119 client claims against 119 server ones over one possession, halving
 * the silence timeout, doubling the credit rate and racing the server for moves it had not yet run.
 * A field on the component that only the server ever creates cannot do that at all.
 *
 * <p>Every number here was arrived at by measurement or by a fault; see each one.
 */
public final class ServerPrediction {

    /**
     * Ticks of silence before the body is stopped once and left to the world.
     *
     * <p>A driver that has gone quiet gets its body stopped and then left simulating with no intent
     * — falling, sliding to a halt — rather than frozen mid-air. The relationship is not dissolved:
     * they may come back, and a connection that dropped for a moment should not read as letting go.
     */
    private static final int SILENCE_TICKS = 10;

    /**
     * Requests held at once — Unreal's: the fixed-tick input buffer Mover runs on by default holds 32 of a client's frames
     * and drops the oldest only past that ({@code NetworkPredictionInstanceData.h:126-127},
     * {@code NetworkPredictionService_Input.inl:134-139}); a server that fell behind runs them all as it catches up.
     *
     * <p>⚠️ It was 4, dropping the oldest — and a server that stalls for a fifth of a second (the boss fight's first
     * seconds, measured: 214 ms between two server ticks) threw away two of the driver's moves it had received, so it
     * ended two steps behind the client and pulled the player back by 0.86 blocks. Nothing is lost for that here. What
     * the small queue also did — keep a backlog from standing after a client's own stall — is {@link #TARGET_BACKLOG}'s
     * now, as it is Unreal's time dilation's.
     */
    private static final int MAX_PENDING = 32;

    /**
     * The requests a stream is let lie waiting before the server catches up on them — Unreal's time dilation aims the
     * server's buffer at two ({@code NetworkPredictionSerialization.h:504-538}: {@code LastConsumed - LastRecv + 2}).
     *
     * <p>⚠️ A client that stalls for longer than the server has credit banked bursts more moves than one tick spends,
     * and with moves arriving one a tick and spent one a tick, what is left over would wait for ever: the body's path
     * right and permanently late for everybody watching it. Unreal slows the client by up to a tenth until its buffer is
     * back to two ({@code np.TimeDilation.Max = 1.1}); a Minecraft client ticks twenty times a second whatever it is
     * told, so here the server runs the stream up to a tenth faster instead ({@link #CATCH_UP_EVERY}) — the moves the
     * same, only spent sooner, and the driver's own prediction untouched.
     */
    private static final int TARGET_BACKLOG = 2;

    /** One move more every this many ticks while the backlog is above {@link #TARGET_BACKLOG}: Unreal's tenth. */
    private static final int CATCH_UP_EVERY = 10;

    /**
     * The most simulation one tick may spend, in moves.
     *
     * <p><b>Not one move per tick.</b> That was the shape until it was measured, and it has a fault
     * with no symptom: with moves arriving at exactly the rate they are consumed, a queue that can
     * only shorten by one per tick is a random walk with a floor — it grows on every hiccup and
     * never recovers. The entity's path stays perfectly right and happens permanently late, every
     * other player sees it a fifth of a second behind, and every hit the server resolves is against
     * that. A credit bounds the rate instead, and the queue drains.
     */
    private static final int MAX_CREDIT = 4;

    /** Moves between corrections, so a disagreement is not answered four times over. */
    private static final int CORRECTION_COOLDOWN = 4;

    /** Claims held at once — see {@link #claims}. */
    private static final int MAX_CLAIMS = 8;

    /**
     * Requests that have arrived and not yet been simulated, oldest first.
     *
     * <p>Keyed by sequence, which is what makes redundant resends free: the same move arriving three
     * times lands in the same slot three times.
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

    /**
     * Where the client claims it ended up, by the move it was claiming that for.
     *
     * <p>A map rather than one latched pair, and that is a fix rather than a flourish. The gate used
     * to be "compare only when the newest claim names the move just applied", which holds only while
     * the queue is empty. One dropped message leaves a standing backlog of one for ever, so the
     * newest claim sat permanently one ahead of the newest applied move and <b>corrections switched
     * off entirely, silently, for the rest of the session</b>. Keyed by move, the comparison happens
     * whenever the move it describes is simulated, backlog or no backlog.
     */
    private final TreeMap<Integer, Claim> claims = new TreeMap<>();

    /**
     * Everything the client says it ended a move in — not just where it ended up.
     *
     * <p>⚠️ The position alone can only report <i>that</i> the two sides disagree. Every one of the
     * others is something movement is computed <b>from</b>, so a mismatch in one of them is the
     * <i>cause</i> and the position is merely the symptom: the facing is what a montage's travel is
     * rotated by, the mode decides which physics ran at all, and the track position is where in the
     * clip the travel was read from. Unreal's character movement sends the first two beside its
     * location ({@code FCharacterNetworkMoveData}); the track position travels the other way there,
     * in the correction ({@code FCharacterMoveResponseDataContainer::RootMotionTrackPosition}), and
     * claiming it is ours. The modifiers ({@link MoveBatch#modifiersOf}) are Mover's own
     * {@code ShouldReconcile}: which rules the body was running under.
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
         * How far, squared, the server's body is from where the client says it is: <b>on the base both are measured
         * against — standing on it, or in the air off it — in its frame</b> (Unreal reconciles a based body's relative
         * location), and in the world when they are on different things, or one on nothing.
         */
        public double distanceSquared(MovementComponent mover, Entity entity) {
            double dx, dy, dz;
            var state = mover.state();
            if (!base.isNone()
                    && state.hasMovementBase()
                    && state.movementBaseKind() == base.kind()
                    && state.movementBaseKey() == base.key()
                    && state.movementBasePart() == base.part()) {
                dx = state.relativeX() - base.x();
                dy = state.relativeY() - base.y();
                dz = state.relativeZ() - base.z();
            } else {
                dx = entity.getX() - x;
                dy = entity.getY() - y;
                dz = entity.getZ() - z;
            }
            return dx * dx + dy * dy + dz * dz;
        }
    }

    /**
     * The move a correction was last sent about, and whether there has been one.
     *
     * <p>The flag is not redundant. Seeding the sequence with {@code Integer.MIN_VALUE} and
     * subtracting made the first comparison overflow negative, which read as "a correction went out
     * moments ago" — so the first was suppressed and so was every one after it, for ever. Nothing
     * threw; the server simply never corrected anybody.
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
     * Records what a client asked for.
     *
     * <p>Sanitised here and only here: this is the boundary every request crosses however it was
     * assembled, and a check that lives in the wire decoder instead covers the network and nothing
     * else. <b>Who is allowed to send this is the caller's question</b> — this class only knows what
     * arrived.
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
            int newest = Integer.MIN_VALUE;
            for (MoveIntent move : batch.moves()) {
                newest = Math.max(newest, move.seq());
                newestHeard = Math.max(newestHeard, move.seq());
                if (move.seq() <= lastAppliedSeq || pending.containsKey(move.seq())) {
                    // already simulated, or already waiting: one of the redundant copies. ⚠️ The one waiting is kept,
                    // not
                    // replaced — what a dropped frame asked once may have been handed on to it (tickPhysics)
                    continue;
                }
                // in place, on the decoded object nothing else has seen. The old form returned a
                // sanitised copy, which reads as safer and is not: a caller that dropped the result
                // queued the hostile one and nothing said so
                move.sanitise();
                pending.put(move.seq(), move);
            }
            // past Unreal's buffer the oldest go, and what they decided with them — a client a second and a half ahead
            // of the server is corrected, as Unreal's is
            while (pending.size() > MAX_PENDING) {
                pending.pollFirstEntry();
            }
            // the claim belongs to the newest move in the message, because that is the one the
            // client had applied when it measured itself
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
     * Requests waiting to be simulated.
     *
     * <p>A standing backlog is the fault {@link #MAX_CREDIT} and {@link #TARGET_BACKLOG} exist to prevent, and it is
     * invisible from anywhere else — the server runs the right moves at the wrong time, so the correction check agrees
     * with the client perfectly while every other player watches the past.
     */
    public int backlog() {
        synchronized (this) {
            return pending.size();
        }
    }

    /**
     * The request at the head of {@link #backlog()} — the next one that will be simulated.
     *
     * <p>Package-private: the only way from outside to see <b>which</b> requests are kept rather than how many.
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
     * The newest request heard from the client, simulated or not — the frame it had run when it last said anything,
     * which is what a frame it has not run yet is counted from ({@code MovementComponent.soonestFrameItsDriverHasNotRun}).
     *
     * @return {@link #NONE_HEARD} before this session's first request
     */
    public int newestHeard() {
        synchronized (this) {
            return newestHeard;
        }
    }

    /**
     * Which of the client's predictions the requests belong to — see {@link MoveBatch#session}. The
     * numbers mean something only within one.
     */
    private int session;

    private boolean inSession;

    /**
     * <b>A new prediction on the client: everything numbered by the last one goes.</b> The requests
     * and claims waiting, the move last run, when a correction last went out, and the frames — which
     * the next tick starts again from the new session's numbers, as the first session's were started
     * ({@link MovementComponent#startNumberingByRequests}). What has already been simulated stays
     * simulated: the body is where it is, and the new session goes on from there.
     */
    private void startOver() {
        pending.clear();
        claims.clear();
        lastAppliedSeq = -1;
        newestHeard = NONE_HEARD;
        everCorrected = false;
        lastCorrectionSeq = 0;
        credit = 0;
        behind = 0;
        numbering = false;
        lastRun = null;
        lastHeld = null;
        fault = true;
        ranAt = Long.MIN_VALUE;
        ranFrame = NONE_HEARD;
    }

    /**
     * Simulates {@code mover} for one server tick: <b>once for every request waiting, and not at all
     * when there are none.</b>
     *
     * <p><b>A gap does not repeat the last request.</b> It used to, on the reasoning that a lost
     * packet should not look like a released key — true about how it should feel, false about what it
     * should do. A repeated request is a step the client never took, so the server ends up further
     * along than the client predicting it, by one step per gap, and the driver is yanked backwards to
     * pay for smoothness somebody else saw. A gap costs nothing: the entity stands still for that
     * tick and covers the ground when the moves arrive, which is exactly the ground the client
     * covered. ⚠️ Not Unreal's: its fixed tick runs a starved frame on the previous input and corrects the client after
     * ({@code NetworkPredictionService_Input.inl:141-165}) — a known difference (doc 54 §11). A physics character, whose
     * body steps every tick anyway, does run it so ({@link #tickPhysics}).
     */
    public void tick(MovementComponent mover) {
        boolean renumber;
        synchronized (this) {
            // under the lock: a new session arriving on the network thread asks for it again
            renumber = !numbering;
            numbering = true;
        }
        if (renumber) {
            mover.startNumberingByRequests();
        }
        // ⚠️ quiet AND nothing left to run: moves received are run first, as Unreal's buffer is spent before it starves
        // —
        // with Unreal's thirty-two waiting, a driver gone quiet would otherwise leave most of them never run
        if (++quiet > SILENCE_TICKS && backlog() == 0) {
            if (!stopped) {
                stopped = true;
                mover.state().stop();
                mover.consumeInput();
                credit = 0; // these ticks are being spent below, not banked
                synchronized (this) {
                    // a physics character's fault, after: the body stopped, not the last request again
                    lastRun = null;
                    lastHeld = null;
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
        // drained under the lock and simulated outside it: a request arrives on the network thread,
        // and running the solver — which moves an entity through the world — inside a lock a packet
        // handler takes is how a deadlock gets built
        List<MoveIntent> due = dueThisTick();
        MoveDebug.drained(due);
        for (MoveIntent move : due) {
            move.applyTo(mover);
            // ⭐ numbered as the client numbered it, so a frame means the same move on both ends —
            // what an effect scheduled for "frame N" needs to land on the same tick on each
            mover.simulateAsFrame(move.seq());
            mover.tickMovement();
        }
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
                lastAppliedSeq = next.getKey();
                due.add(next.getValue());
            }
        }
        return due;
    }

    /** Whether the mover has been told its frames are this stream's request numbers. */
    private boolean numbering;

    // ---- a physics character: one frame a tick (doc 61 §3.9) ----

    /** The request last run, and what of it is run again while the stream is in fault ({@link MoveIntent#heldOnly}). */
    @Nullable
    private MoveIntent lastRun, lastHeld;
    /** Waiting for {@link #TARGET_BACKLOG} requests before running the next — as a stream starts, and after it starved. */
    private boolean fault = true;
    /** The game time a request of the client's last ran at, and its number: the frame a tick ran, to the bodies' sync. */
    private long ranAt = Long.MIN_VALUE;

    private int ranFrame = NONE_HEARD;

    /**
     * <b>One of the client's frames a tick, and a tick with none still steps.</b> The physics steps every tick whatever
     * came, so on the server as on the client each of the client's frames is one step — what the client's record of each
     * tick is held against. Unreal's fixed-tick input service, rule for rule ({@code NetworkPredictionService_Input.inl:
     * 141-166}): a stream starts in fault and runs nothing new until {@link #TARGET_BACKLOG} are waiting; a tick with none
     * waiting is in fault again; a tick in fault runs the last request again as no frame of the client's, its states sent
     * unnumbered, and the client is put right by the next one compared.
     *
     * <p>⚠️ Not ChaosMover's way of running the last one as the next frame and dropping that frame when it comes: with
     * nothing slowing the client (Unreal's time dilation), a client whose frames have come to arrive just late — a longer
     * route — has every frame of it guessed and dropped, the server running one stale request for good. Waiting for the
     * cushion again moves the server's reading of the stream later instead. A backlog standing above the cushion for
     * {@link #CATCH_UP_EVERY} ticks loses its oldest, the client unable to be slowed for it to drain either.
     */
    private void tickPhysics(MovementComponent mover) {
        Entity host = mover.hostEntity();
        long now = host == null ? Long.MIN_VALUE : host.level().getGameTime();
        MoveIntent move;
        int seq;
        boolean real;
        synchronized (this) {
            if (fault && pending.size() >= TARGET_BACKLOG) {
                fault = false;
            } else if (!fault && pending.isEmpty()) {
                fault = true;
            }
            real = !fault;
            if (fault) {
                // what it held, not what it asked once: a START run again would start the move over
                if (lastRun != null && lastHeld == null) {
                    lastHeld = lastRun.heldOnly();
                }
                move = lastHeld;
                seq = lastAppliedSeq;
            } else {
                if (pending.size() > TARGET_BACKLOG) {
                    if (++behind >= CATCH_UP_EVERY) {
                        behind = 0;
                        // what it asked once goes on with the next, a frame late rather than never
                        MoveIntent dropped = pending.pollFirstEntry().getValue();
                        pending.firstEntry().getValue().takeOnceFrom(dropped);
                    }
                } else {
                    behind = 0;
                }
                Map.Entry<Integer, MoveIntent> next = pending.pollFirstEntry();
                move = lastRun = next.getValue();
                lastHeld = null;
                seq = lastAppliedSeq = next.getKey();
                ranAt = now;
                ranFrame = seq;
            }
        }
        if (move == null) {
            return; // nothing heard of this stream yet: nothing to run again
        }
        if (real) {
            MoveDebug.drained(List.of(move));
        }
        move.applyTo(mover);
        mover.simulateAsFrame(seq);
        mover.tickMovement();
    }

    /** The client's frame a physics character ran in the server tick at {@code gameTime} (doc 61 §3.9), or {@code NONE_HEARD}. */
    public synchronized int frameRanAt(long gameTime) {
        return ranAt == gameTime ? ranFrame : NONE_HEARD;
    }

    /**
     * <b>A physics character's state after the frame of its client's the server tick at {@code gameTime} ran</b>, to send
     * that client every frame (doc 61 §3.9.4): Unreal's networked physics replicates the character's whole state and a
     * client running its frames again puts it in at every frame it has one for ({@code NetworkPhysicsComponent.cpp:
     * 3199-3230}) — the mode, the layered moves, the facing, what a body off only shows. Null on a tick that ran none.
     */
    @Nullable
    public MoveCorrection frameStateFor(MovementComponent mover, long gameTime) {
        int frame = frameRanAt(gameTime);
        return frame == NONE_HEARD || !mover.movesInThePhysics() ? null : MoveCorrection.of(frame, mover);
    }

    /**
     * Whether the server and the client disagree about where {@code entity} ended up, and the
     * correction to send if they do.
     *
     * <p>Called after the entity has simulated. Only compares when the client's claim is for the move
     * the server just applied — otherwise the two describe different moments and any difference
     * between them is the network rather than an error.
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
            // ⚠️ a physics character is not corrected: its state goes to its client every frame instead, and its
            // client runs its frames again from it where its body is off — Unreal's networked physics, which does not
            // hold the mover's state against the client's (doc 61 §3.9.4)
            if (claim == null || mover.movesInThePhysics()) {
                return null;
            }
            if (everCorrected && lastAppliedSeq - lastCorrectionSeq < CORRECTION_COOLDOWN) {
                return null;
            }
            // ⭐ Unreal's FMoverSyncState::ShouldReconcile: the position, AND the mode, AND which
            // modifiers are on the body (MoverSimulationTypes.h:290-295). The last two do not show in
            // the position until they have already moved it wrongly — or ever, for a modifier that
            // only slows a turn — so the client would predict a body the server is not running.
            boolean agrees = claim.distanceSquared(mover, entity)
                            <= MoveCorrection.POSITION_TOLERANCE * MoveCorrection.POSITION_TOLERANCE
                    && claim.mode().equals(mover.state().modeId)
                    && claim.modifiers() == MoveBatch.modifiersOf(mover.state());
            if (agrees) {
                return null;
            }
            everCorrected = true;
            lastCorrectionSeq = lastAppliedSeq;
            MoveDebug.serverCorrecting(lastAppliedSeq, claim, entity, mover);
            // ⚠️ No position argument: the mover's state holds where the body is, measured against
            // whatever it is standing on, and that is what a correction is made of now.
            return MoveCorrection.of(lastAppliedSeq, mover);
        }
    }
}
