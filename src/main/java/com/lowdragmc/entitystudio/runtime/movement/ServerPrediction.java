package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
     * Requests held at once. Older than this and the client is too far ahead to be worth catching.
     *
     * <p>⚠️⚠️⚠️ <b>Do not tune this to chase a correction.</b> It was tried, with numbers:
     * {@code es_mp_withered_combo} costs one correction a chain because a burst overruns this and
     * {@link #carryDecisionForward} can rescue the montage decision but not the <i>tick</i> it was
     * made on. Raising it looks like the fix and is not — measured over single runs, 4 gave one
     * correction, <b>8 gave two</b>, and 16 gave none. A dial whose effect is not monotonic is not
     * the mechanism.
     *
     * <p>⭐ What the mechanism is, from the same logs: the correction lands on the <b>first</b>
     * montage of the session and never on the later ones, which is the first play decoding its clip
     * on the spot (~190 ms — {@link #carryDecisionForward} measured the same stall). The client
     * misses ticks, bursts them, and the burst is what overruns this. The cure is warming the clip,
     * not widening the queue; widening it only trades a correction for a standing backlog, which is
     * the fault {@link #MAX_CREDIT} exists to prevent — and anything past {@link #SILENCE_TICKS}
     * cannot even drain, because the prediction stops before it gets there.
     */
    private static final int MAX_PENDING = 4;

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
    public record Claim(double x, double y, double z, float yaw, String mode, float track, int modifiers) {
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
     * <b>Hands a trimmed request's montage decision to the oldest one that survived.</b>
     *
     * <p>⚠️⚠️⚠️ <b>Trimming is right for intent and wrong for a decision, and the queue holds both.</b>
     * Dropping a stale stick position costs nothing — the next request carries a newer one, and
     * simulating four ticks of where the stick <i>was</i> is work nobody wants. A montage START is
     * not that: it is said <b>once</b>, and nothing downstream ever says it again. Position has a
     * correction to repair it; this has nothing.
     *
     * <p>Measured: a client that stalls (the first play of a montage decodes its clip on the spot,
     * 190 ms) sends nothing, then bursts the ticks it missed. The burst overran {@link #MAX_PENDING}
     * and {@code pollFirstEntry} discarded the oldest — which is exactly the one carrying the START.
     * The server then had no montage and no travel at all, so the body was driven by the walking
     * mode with the movement key held: the montage played on the spot while the player walked
     * through it, and the server corrected the client back by 0.87 blocks. ⚠️ The packet was never
     * lost — Minecraft's channel is TCP and {@code MoveBatch.REDUNDANCY} repeats each request three
     * times over. <b>We threw it away ourselves, after receiving it.</b>
     *
     * <p>⚠️ <b>The survivor's own decision wins</b>, and only an empty slot inherits. That is the
     * rule {@code MovementComponent.requestMontageMove} already applies within one tick — a START
     * replaces whatever is running, so an older one it subsumes is not worth keeping — and applying
     * it here keeps the two from disagreeing. Dropping several in a row chains: each hands forward
     * to the new oldest, so the newest decision in the trimmed window is the one that lands.
     *
     * <p>⚠️ What this does <b>not</b> fix: the decision is applied on the surviving request's tick
     * rather than the one it was made on, so the server's travel still starts late by however much
     * was trimmed. It is anchored at the montage position the client sent, so it starts in the right
     * <i>place</i> — it is the tick that slips, and the correction machinery absorbs that. Late is a
     * different thing from never.
     */
    private void carryDecisionForward(@Nullable MoveIntent dropped) {
        MontageMoveIntentBlock decision = dropped == null
                ? null : dropped.peek(MontageMoveIntentBlock.TYPE);
        if (decision == null || decision.isEmpty()) {
            return;
        }
        var survivor = pending.firstEntry();
        if (survivor == null) {
            // nothing left to hand it to: the trim emptied the queue, which MAX_PENDING >= 1
            // makes unreachable, and a silent loss here would be the very fault this exists for
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn(
                    "[es] a montage decision was trimmed with no request left to carry it: op={} ref={}",
                    decision.op, decision.montageRef);
            return;
        }
        MontageMoveIntentBlock onto = survivor.getValue().block(MontageMoveIntentBlock.TYPE);
        if (!onto.isEmpty()) {
            return;   // the survivor said something of its own, and it is the newer word
        }
        // the whole decision, prediction key included: a START without its key is one the server refuses
        onto.copyFrom(decision);
        if (MoveDebug.logCorrections) {
            MoveDebug.montageEvent("server carried forward", survivor.getKey(),
                    decision.op, decision.montageRef, decision.startPosition);
        }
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
                if (move.seq() <= lastAppliedSeq) {
                    continue;   // already simulated; one of the redundant copies
                }
                // in place, on the decoded object nothing else has seen. The old form returned a
                // sanitised copy, which reads as safer and is not: a caller that dropped the result
                // queued the hostile one and nothing said so
                move.sanitise();
                pending.put(move.seq(), move);
            }
            while (pending.size() > MAX_PENDING) {
                var dropped = pending.pollFirstEntry();
                carryDecisionForward(dropped == null ? null : dropped.getValue());
            }
            // the claim belongs to the newest move in the message, because that is the one the
            // client had applied when it measured itself
            if (newest > Integer.MIN_VALUE) {
                claims.put(newest, new Claim(batch.clientX(), batch.clientY(), batch.clientZ(),
                        batch.clientYaw(), batch.clientMode(), batch.clientTrack(),
                        batch.clientModifiers()));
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
     * <p>A standing backlog is the fault {@link #MAX_CREDIT} exists to prevent, and it is invisible
     * from anywhere else — the server runs the right moves at the wrong time, so the correction check
     * agrees with the client perfectly while every other player watches the past.
     */
    public int backlog() {
        synchronized (this) {
            return pending.size();
        }
    }

    /**
     * The request at the head of {@link #backlog()} — the next one that will be simulated, and the
     * one {@link #carryDecisionForward} hands a trimmed decision to.
     *
     * <p>Package-private: it is the only way from outside to see <b>which</b> requests survived a
     * trim rather than how many, and that is what the test guarding the carry-forward has to ask.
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
        numbering = false;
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
     * covered.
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
        if (++quiet > SILENCE_TICKS) {
            if (!stopped) {
                stopped = true;
                mover.state().stop();
                mover.consumeInput();
                credit = 0;   // these ticks are being spent below, not banked
            }
            // no request, so no new number: the body is simulated as the last request again, which
            // keeps what is scheduled for the client's frames waiting for the client
            mover.simulateAsFrame(lastAppliedSeq);
            mover.tickMovement();
            return;
        }

        // drained under the lock and simulated outside it: a request arrives on the network thread,
        // and running the solver — which moves an entity through the world — inside a lock a packet
        // handler takes is how a deadlock gets built
        List<MoveIntent> due = new ArrayList<>(MAX_CREDIT);
        synchronized (this) {
            credit = Math.min(MAX_CREDIT, credit + 1);
            while (credit > 0 && !pending.isEmpty()) {
                Map.Entry<Integer, MoveIntent> next = pending.pollFirstEntry();
                credit--;
                lastAppliedSeq = next.getKey();
                due.add(next.getValue());
            }
        }
        MoveDebug.drained(due);
        for (MoveIntent move : due) {
            move.applyTo(mover);
            // ⭐ numbered as the client numbered it, so a frame means the same move on both ends —
            // what an effect scheduled for "frame N" needs to land on the same tick on each
            mover.simulateAsFrame(move.seq());
            mover.tickMovement();
        }
    }

    /** Whether the mover has been told its frames are this stream's request numbers. */
    private boolean numbering;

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
            if (claim == null) {
                return null;
            }
            if (everCorrected && lastAppliedSeq - lastCorrectionSeq < CORRECTION_COOLDOWN) {
                return null;
            }
            double dx = entity.getX() - claim.x();
            double dy = entity.getY() - claim.y();
            double dz = entity.getZ() - claim.z();
            // ⭐ Unreal's FMoverSyncState::ShouldReconcile: the position, AND the mode, AND which
            // modifiers are on the body (MoverSimulationTypes.h:290-295). The last two do not show in
            // the position until they have already moved it wrongly — or ever, for a modifier that
            // only slows a turn — so the client would predict a body the server is not running
            boolean agrees = dx * dx + dy * dy + dz * dz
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
