package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is driving what — <b>the whole of possession's server state</b>.
 *
 * <p>Unreal's {@code AController::Possess}, at the scale this project needs it. What makes a
 * controller worth separating from a body there is that it outlives the body: the same controller
 * drives a pawn, the pawn dies, and the controller takes another one. That is also why this is not
 * an {@code ESComponent} — a component lives on a prefab instance, and a prefab instance is exactly
 * the thing possession has to survive.
 *
 * <p><b>Runtime, never authored.</b> The relationship is a synced attachment on the player
 * ({@link ESAttachments#POSSESSED}) plus this table of what each driver last asked for. Neither is
 * written to disk. A {@code .esprefab} that remembered somebody was driving it would be a save file
 * with a player in it.
 *
 * <p><b>The intent is latched, not accumulated.</b> {@link MovementComponent#addInputVector} adds,
 * because several systems may push in one tick; a network client is not one of those systems. Two
 * packets in one tick must mean the later one, not twice the shove — otherwise a client that sends
 * at frame rate moves faster than one that sends at tick rate, which is the oldest cheat in
 * multiplayer movement. So the packet writes here and the tick reads here, exactly once.
 */
public final class ESPossession {

    /** By driver, not by driven: a player drives at most one thing, an entity may be driven by none. */
    private static final Map<UUID, Driving> DRIVING = new ConcurrentHashMap<>();

    private ESPossession() {
    }

    /**
     * How many ticks of silence mean the driver has stopped driving.
     *
     * <p>The client sends every tick while it is driving, so silence is information. It is what a
     * driver who died, changed dimension, walked out of the entity's tracking range or simply had
     * their connection stall looks like from here — and without a limit the last request keeps
     * being applied for ever, so an entity a player briefly drove sprints off in a straight line
     * with nobody at the controls and no event to notice. Half a second is long enough to survive a
     * dropped packet and short enough that nothing runs away.
     */
    private static final int SILENCE_TICKS = 10;

    /**
     * How many unapplied requests a driver may have queued.
     *
     * <p>A ceiling on memory and on how far behind the server may run, not the rate limit — that is
     * {@link #MAX_CREDIT}. Beyond this the <b>oldest</b> are dropped: the newest request is the one
     * that reflects what the player is doing now, and the moves that were thrown away become a
     * position disagreement, which the correction path already knows how to resolve.
     */
    private static final int MAX_PENDING = 4;

    /**
     * How much simulation a driver may bank by not using it, in ticks.
     *
     * <p><b>This is the rate limit</b>, and the shape of it is the whole of why the server is allowed
     * to run more than one of a driver's moves in a tick. A tick grants one unit; a move spends one;
     * a driver who had nothing waiting keeps the unit and may spend it later. So over any stretch of
     * time the entity simulates at most as many ticks as really passed — a client sending three moves
     * a tick gets one a tick and no more — while a client whose packets arrived late is allowed to
     * catch up the moment they land.
     *
     * <p>Without it the queue only ever shortens by one per tick, which sounds sufficient and is not:
     * moves arrive at exactly the rate they are consumed, so the backlog is a random walk that can
     * grow and cannot shrink. Measured, it reached this cap and stayed there — a fifth of a second of
     * <b>permanent</b> lag, invisible to every check, because the server was running the right moves
     * in the right order and only ever at the wrong time. See {@link #backlogOf}.
     *
     * <p>The cap is what stops a driver banking a long stall and spending it as one enormous jump.
     * Four ticks is the same allowance as {@link #MAX_PENDING}, which is not a coincidence: there is
     * no point being able to pay for more moves than may be waiting.
     */
    private static final int MAX_CREDIT = 4;

    /**
     * Ticks between corrections for one driver.
     *
     * <p>A correction takes a round trip to have any effect, so sending a second before the first
     * could possibly have arrived means the client rolls back twice for one disagreement — and the
     * second rollback is computed from a history the first one already replaced. Unreal throttles the
     * same thing by time ({@code AGameNetworkManager::WithinUpdateDelayBounds}); four ticks is about
     * one round trip on a connection worth playing on.
     */
    private static final int CORRECTION_COOLDOWN = 4;

    /**
     * How many unconfirmed position claims to keep per driver.
     *
     * <p>One per message in flight, so a handful. Bounded because a client chooses how many arrive:
     * an unbounded map here would be a memory cost a client could dial up at will.
     */
    private static final int MAX_CLAIMS = 8;

    /**
     * What one driver is doing.
     *
     * <p>Concurrent because more than one thread reaches it: the rpc arrives on the server thread,
     * but this table is static and shared with tests that drive it directly. {@code intent} is
     * volatile for the same reason rather than because the network is asynchronous — LDLib2's rpc
     * handler runs on the main thread.
     */
    private static final class Driving {
        final int entityId;

        /**
         * Requests that have arrived and not yet been simulated, oldest first.
         *
         * <p>Sorted by sequence and keyed by it, which is what makes the redundant resends free: the
         * same move arriving three times in three messages lands in the same slot twice over.
         */
        final TreeMap<Integer, PossessionIntent> pending = new TreeMap<>();

        /** The move the entity last simulated, which is the one a correction would be about. */
        int lastAppliedSeq = -1;

        /**
         * Simulation earned and not yet spent, in ticks. See {@link #MAX_CREDIT}.
         *
         * <p>Starts at zero, so a driver cannot spend the time before they took the controls.
         */
        int credit;

        /**
         * Where the client claims it ended up, by the move it was claiming that for.
         *
         * <p>A map rather than one latched pair, and that is a fix rather than a flourish. The gate
         * used to be "compare only when the newest claim names the move just applied", which is true
         * only while the pending queue is empty. One dropped message is enough to leave a standing
         * backlog of one for ever — the idle tick is wasted, the next message brings two new moves
         * and only one is popped — so the newest claim sat permanently one ahead of the newest
         * applied move and <b>corrections switched off entirely, silently, for the rest of the
         * possession</b>. Keyed by move, the comparison happens whenever the move it describes is
         * simulated, backlog or no backlog.
         */
        final TreeMap<Integer, double[]> claims = new TreeMap<>();

        /**
         * The move a correction was last sent about, and whether there has been one.
         *
         * <p>The flag is not redundant. Seeding the sequence with {@code Integer.MIN_VALUE} and
         * subtracting made the very first comparison overflow to a negative number, which read as
         * "a correction went out moments ago" — so the first correction was suppressed, and so was
         * every one after it, for ever. Nothing threw; the server simply never corrected anybody.
         */
        boolean everCorrected;
        int lastCorrectionSeq;

        /** Ticks since the last request. Reset by {@link #request}, counted by {@link #driveTick}. */
        int quiet;
        /** Whether the body has already been stopped for going quiet, so it is stopped once. */
        boolean stopped;

        Driving(int entityId) {
            this.entityId = entityId;
        }
    }

    // ---- the relationship ----

    /**
     * Hands {@code target} to {@code driver}, replacing whatever they were driving.
     *
     * @return false when the target cannot be driven, having already told the caller nothing
     */
    public static boolean possess(ServerPlayer driver, Entity target) {
        if (target == driver || moverOf(target) == null) {
            return false;
        }
        release(driver);
        DRIVING.put(driver.getUUID(), new Driving(target.getId()));
        tell(driver, target.getId());
        return true;
    }

    /**
     * Gives back whatever {@code driver} was driving.
     *
     * <p>Stops the body as it leaves. A mover abandoned at full speed keeps its velocity — the
     * solver has no opinion about whether anyone is steering — so the entity would coast off with
     * nothing left to stop it.
     */
    public static boolean release(ServerPlayer driver) {
        Driving driving = DRIVING.remove(driver.getUUID());
        tell(driver, ESAttachments.NOBODY);
        if (driving == null) {
            return false;
        }
        Entity was = driver.level().getEntity(driving.entityId);
        MovementComponent mover = was == null ? null : moverOf(was);
        if (mover != null) {
            stop(mover);
        }
        return true;
    }

    /**
     * Everything a driver was holding down, let go.
     *
     * <p>Velocity as well as flags, because the solver has no opinion about whether anyone is
     * steering: an abandoned mover keeps what it had and coasts away with nothing left to stop it.
     * The flags matter for the same reason in a shape that is easier to miss — {@code SPRINT} is
     * held state, so a released entity would keep sprinting on an intent of zero.
     */
    private static void stop(MovementComponent mover) {
        mover.stopMovementImmediately();
        // and forget where the driver was looking. It is latched while steering, so leaving it set
        // would have the body report a look direction nobody is looking along for the rest of its
        // life — see MovementComponent.clearControlRotation
        mover.clearControlRotation();
        mover.setIntentFlag(MoveFlags.JUMP, false);
        mover.setIntentFlag(MoveFlags.SPRINT, false);
        mover.setIntentFlag(MoveFlags.SNEAK, false);
    }

    /**
     * Tells a driver's client what it is driving, when there is a client able to hear it.
     *
     * <p>The table above is the authority; this attachment is its copy on the other side. Writing it
     * is therefore best-effort, and the check is not defensive padding: a connection that has not
     * finished negotiating payloads — during login, while disconnecting, or in a test server whose
     * player was conjured over an embedded channel — <b>throws</b> when one is sent, and taking a
     * possession down because its notification failed would be the wrong half to sacrifice.
     *
     * <p>Also skipped when nothing changed. {@code setData} sends a packet every time it is called,
     * so an unconditional write on a path that runs per release would be a packet per command.
     */
    private static void tell(ServerPlayer driver, int entityId) {
        Integer current = driver.getExistingDataOrNull(ESAttachments.POSSESSED);
        if (current != null && current == entityId) {
            return;
        }
        if (current == null && entityId == ESAttachments.NOBODY) {
            return;
        }
        if (driver.connection == null
                || !driver.connection.hasChannel(SyncAttachmentsPayload.TYPE)) {
            return;
        }
        driver.setData(ESAttachments.POSSESSED, entityId);
    }

    /** What this player is driving, or null. Server side; the client reads the attachment instead. */
    @Nullable
    public static Entity possessedBy(Player driver) {
        Driving driving = DRIVING.get(driver.getUUID());
        return driving == null ? null : driver.level().getEntity(driving.entityId);
    }

    public static boolean isDriving(Player driver) {
        return DRIVING.containsKey(driver.getUUID());
    }

    /**
     * The player driving {@code entity}, or null.
     *
     * <p>The reverse of the table's own direction, so it is a scan — deliberately, because the table
     * is keyed by driver and a second index would be a second thing to keep correct. It is only
     * reached for entities that are actually being driven, and there is one of those per player.
     */
    @Nullable
    public static ServerPlayer driverOf(Entity entity) {
        for (Map.Entry<UUID, Driving> entry : DRIVING.entrySet()) {
            if (entry.getValue().entityId == entity.getId()
                    && entity.level().getPlayerByUUID(entry.getKey()) instanceof ServerPlayer driver) {
                return driver;
            }
        }
        return null;
    }

    /** Whether anything at all is being driven — the guard that keeps the tick hook free. */
    public static boolean idle() {
        return DRIVING.isEmpty();
    }

    /**
     * How many of a driver's requests have arrived and are still waiting to be simulated.
     *
     * <p>Worth being able to ask, because a standing backlog is a fault with no symptom. Every move
     * is still applied, in order, exactly once, so the entity's path is right — it simply happens
     * later than the driver did it, permanently, and nothing notices: the correction check compares
     * the client's claim against the server's answer <i>for the same move</i>, so a server running
     * the right moves at the wrong time agrees with the client perfectly. What it costs is real all
     * the same — every other player sees the entity where it was a fifth of a second ago, and every
     * hit, trigger and interaction the server resolves is against that.
     *
     * @return 0 for a player who is not driving anything
     */
    public static int backlogOf(Player driver) {
        Driving driving = DRIVING.get(driver.getUUID());
        if (driving == null) {
            return 0;
        }
        synchronized (driving) {
            return driving.pending.size();
        }
    }

    // ---- what the driver asked for ----

    /**
     * Records a request, if the sender really is driving that entity.
     *
     * <p>The id is checked rather than trusted: a client that keeps sending after being released, or
     * that names somebody else's entity, must be ignored rather than obeyed. This is the only place
     * network data enters, so it is the only place that check can live.
     */
    public static void request(ServerPlayer driver, int entityId, MoveBatch batch) {
        Driving driving = DRIVING.get(driver.getUUID());
        if (driving == null || driving.entityId != entityId) {
            return;
        }
        synchronized (driving) {
            int newest = Integer.MIN_VALUE;
            for (PossessionIntent move : batch.moves()) {
                newest = Math.max(newest, move.seq());
                if (move.seq() <= driving.lastAppliedSeq) {
                    continue;   // already simulated; this is one of the redundant copies
                }
                // sanitised here and only here: this is the boundary every request crosses, however
                // it was assembled, and a check that lives in the wire decoder instead covers the
                // network and nothing else
                driving.pending.put(move.seq(), move.sanitised());
            }
            while (driving.pending.size() > MAX_PENDING) {
                driving.pending.pollFirstEntry();
            }
            // the claim belongs to the newest move in the message, because that is the one the
            // client had applied when it measured itself
            if (newest > Integer.MIN_VALUE) {
                driving.claims.put(newest,
                        new double[]{batch.clientX(), batch.clientY(), batch.clientZ()});
                while (driving.claims.size() > MAX_CLAIMS) {
                    driving.claims.pollFirstEntry();
                }
            }
        }
        driving.quiet = 0;
        driving.stopped = false;
    }

    /**
     * Whether the server and the driving client disagree about where {@code entity} ended up, and
     * the correction to send if they do.
     *
     * <p>Called after the entity has simulated. Only compares when the client's claim is for the move
     * the server just applied — otherwise the two are describing different moments and any difference
     * between them is the network, not an error.
     *
     * @return null when they agree, when there is nothing to compare, or while a correction is
     *         already in flight
     */
    @Nullable
    public static MoveCorrection checkForCorrection(Player driver, Entity entity) {
        Driving driving = DRIVING.get(driver.getUUID());
        if (driving == null || driving.entityId != entity.getId()) {
            return null;
        }
        MovementComponent mover = moverOf(entity);
        if (mover == null) {
            return null;
        }
        synchronized (driving) {
            double[] claim = driving.claims.remove(driving.lastAppliedSeq);
            // everything older than the move just applied describes a moment that has passed and
            // will never be compared, so it goes with it
            driving.claims.headMap(driving.lastAppliedSeq, true).clear();
            if (claim == null) {
                return null;   // nothing was claimed for this move; there is nothing to compare
            }
            if (driving.everCorrected
                    && driving.lastAppliedSeq - driving.lastCorrectionSeq < CORRECTION_COOLDOWN) {
                return null;
            }
            double dx = entity.getX() - claim[0];
            double dy = entity.getY() - claim[1];
            double dz = entity.getZ() - claim[2];
            if (dx * dx + dy * dy + dz * dz
                    <= MoveCorrection.POSITION_TOLERANCE * MoveCorrection.POSITION_TOLERANCE) {
                return null;
            }
            driving.everCorrected = true;
            driving.lastCorrectionSeq = driving.lastAppliedSeq;
            return MoveCorrection.of(driving.lastAppliedSeq, entity.getX(), entity.getY(),
                    entity.getZ(), mover.state());
        }
    }

    /**
     * Simulates a driven entity for one server tick: <b>once for every request its driver has
     * waiting, and not at all when it has none.</b>
     *
     * <p>Called from the entity's own tick, at the point it would otherwise have run its mover, so
     * that a driven entity and an undriven one simulate at the same moment relative to everything
     * else the tick does.
     *
     * <p><b>Not one move per tick.</b> That was the shape until it was measured, and it has a fault
     * with no symptom: with moves arriving at exactly the rate they are consumed, a queue that can
     * only ever shorten by one per tick is a random walk with a floor — it grows on every hiccup and
     * never recovers. The entity's path stays perfectly right and happens permanently late. What
     * bounds the rate instead is {@link #MAX_CREDIT}, and the queue drains.
     *
     * <p><b>Nor does a gap repeat the last request.</b> It used to, on the reasoning that a lost
     * packet should not look like a released key — which is true about how it should <i>feel</i> and
     * false about what it should <i>do</i>. A repeated request is a simulation step the client never
     * took, so the server ends up further along than the client that is predicting it, by one step
     * for every gap, and the driver is yanked backwards to pay for the smoothness somebody else saw.
     * A gap costs the entity nothing here: it stands still for that tick and covers the ground when
     * the moves arrive, which is exactly the ground the client covered.
     *
     * <p>A driver that has gone quiet for {@link #SILENCE_TICKS} stops the body once and then leaves
     * it simulating with no intent — falling, sliding to a halt, still subject to the world — rather
     * than frozen mid-air. The relationship is kept rather than released: the driver may come back,
     * and a possession that dissolved on a hiccup would be worse than one that pauses.
     *
     * @return whether this entity is being driven at all — false means the caller should tick its
     *         mover the ordinary way
     */
    public static boolean driveTick(Entity entity, MovementComponent mover) {
        if (DRIVING.isEmpty() || entity.level().isClientSide) {
            // Everything in this class is the SERVER's, and this is the one entry point that can be
            // reached from the other side — the rest take a ServerPlayer, which cannot be anything
            // else. The table is static and single-player runs the client and the integrated server
            // in one JVM, so without this the client thread looks up the server's record by entity
            // id and player uuid — both of which match across sides — and finds it. Measured: 119
            // client claims against 119 server ones over one possession. What it did there was not
            // harmless: `quiet` was incremented twice a tick, halving the silence timeout from ten
            // ticks to five; `credit` accrued at two a tick, so the rate limit stopped meaning "one
            // tick grants one move"; and it drained `pending` in a race with the server, taking
            // moves the server had not simulated and marking them applied.
            //
            // The other table in this project that both threads reach — ESEntityInstances — is keyed
            // per level for exactly this reason. This one is keyed by driver, so it says so instead.
            return false;
        }

        Driving driving = null;
        for (Map.Entry<UUID, Driving> entry : DRIVING.entrySet()) {
            if (entry.getValue().entityId == entity.getId()
                    && entity.level().getPlayerByUUID(entry.getKey()) != null) {
                driving = entry.getValue();
                break;
            }
        }
        if (driving == null) {
            // either nobody is driving this, or the driver logged out between the packet and the
            // tick and the logout hook has not run yet. Both mean nobody is steering it right now
            return false;
        }
        if (++driving.quiet > SILENCE_TICKS) {
            if (!driving.stopped) {
                driving.stopped = true;
                stop(mover);
                driving.credit = 0;   // these ticks are being spent below, not banked
            }
            mover.tickMovement();
            return true;
        }

        // drained under the lock and simulated outside it: a request arrives on the network thread,
        // and running the solver — which moves an entity through the world — inside a lock that a
        // packet handler takes is how a deadlock gets built
        List<PossessionIntent> due = new ArrayList<>(MAX_CREDIT);
        synchronized (driving) {
            driving.credit = Math.min(MAX_CREDIT, driving.credit + 1);
            while (driving.credit > 0 && !driving.pending.isEmpty()) {
                Map.Entry<Integer, PossessionIntent> next = driving.pending.pollFirstEntry();
                driving.credit--;
                driving.lastAppliedSeq = next.getKey();
                due.add(next.getValue());
            }
        }
        for (PossessionIntent move : due) {
            applyTo(mover, move);
            mover.tickMovement();
        }
        return true;
    }

    /**
     * Turns one request into intent on a mover. <b>Both ends of the connection call this.</b>
     *
     * <p>Prediction is the client computing what the server is about to compute, so the two have to
     * agree exactly — and the cheapest way to guarantee that is for there to be one implementation
     * rather than two that look alike. A client that set the flags in a different order, or skipped
     * the control rotation, or converted the push itself, would diverge every tick and be corrected
     * every tick, and the code would read as correct on both sides.
     *
     * <p><b>No shared buffer.</b> There was one, on the argument that "the server calls this on the
     * server thread and a client on the client thread, and no process is both" — which is false for
     * every single-player world, where an integrated server runs in the same JVM as the client that
     * is now also calling this to predict. Two threads writing one {@code Vector3f} produces a push
     * that is neither request's, intermittently, and only under possession. One small allocation per
     * driven entity per tick is not worth reasoning about.
     */
    public static void applyTo(MovementComponent mover, PossessionIntent intent) {
        mover.setControlRotation(intent.yaw(), intent.pitch());
        mover.setIntentFlag(MoveFlags.JUMP, intent.has(MoveFlags.JUMP));
        mover.setIntentFlag(MoveFlags.SPRINT, intent.has(MoveFlags.SPRINT));
        mover.setIntentFlag(MoveFlags.SNEAK, intent.has(MoveFlags.SNEAK));

        if (!intent.isIdle()) {
            mover.addInputVector(intent.worldPush(new Vector3f()));
        }
    }

    // ---- lifecycle ----

    /**
     * A driver who left is no longer driving.
     *
     * <p>Deliberately not {@link #release}: a player who is disconnecting has no client left to
     * tell, and the body they abandoned is about to be ticked by nobody. What matters is that the
     * table does not keep a dead UUID that a reconnecting player would inherit.
     */
    public static void onDriverGone(ServerPlayer driver) {
        Driving driving = DRIVING.remove(driver.getUUID());
        if (driving == null) {
            return;
        }
        Entity was = driver.level().getEntity(driving.entityId);
        MovementComponent mover = was == null ? null : moverOf(was);
        if (mover != null) {
            stop(mover);
        }
    }

    /**
     * Releases every driver of an entity that is leaving.
     *
     * <p>Death, despawn, a chunk unloading with it — from possession's point of view they are the
     * same event, and the alternative is a driver whose keystrokes vanish with no explanation and no
     * way to take anything else.
     */
    public static void onDrivenGone(Entity entity) {
        if (DRIVING.isEmpty()) {
            return;
        }
        DRIVING.entrySet().removeIf(entry -> {
            if (entry.getValue().entityId != entity.getId()) {
                return false;
            }
            if (entity.level().getPlayerByUUID(entry.getKey()) instanceof ServerPlayer driver) {
                tell(driver, ESAttachments.NOBODY);
                MovementComponent mover = moverOf(entity);
                if (mover != null) {
                    stop(mover);
                }
            }
            return true;
        });
    }

    /** Forgets everything. For a server shutting down, and for tests that must not leak into each other. */
    public static void clear() {
        DRIVING.clear();
    }

    /**
     * The mover of an arbitrary entity, or null when it has none.
     *
     * <p>One route today, and it is deliberately the only one: {@code StudioEntity} is the only
     * thing that holds a mover the server can write to. {@link
     * com.lowdragmc.entitystudio.runtime.entity.IESEntity#esMovement()} returns a read-only view,
     * and a prefab tree does not exist server-side at all — the server never parses assets, so
     * there are no components there to find.
     */
    @Nullable
    public static MovementComponent moverOf(Entity entity) {
        return com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.mover(entity);
    }
}
