package com.lowdragmc.entitystudio.runtime.control;

import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.PawnMovementComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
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
 * <p><b>The intent is latched, not accumulated.</b> {@link PawnMovementComponent#addInputVector} adds,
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
     * What one driver is doing.
     *
     * <p>Concurrent because more than one thread reaches it: the rpc arrives on the server thread,
     * but this table is static and shared with tests that drive it directly. {@code intent} is
     * volatile for the same reason rather than because the network is asynchronous — LDLib2's rpc
     * handler runs on the main thread.
     */
    private static final class Driving {
        final int entityId;
        volatile PossessionIntent intent = PossessionIntent.NONE;
        /** Ticks since the last request. Reset by {@link #request}, counted by {@link #driveBeforeTick}. */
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
        PawnMovementComponent mover = was == null ? null : moverOf(was);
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
    private static void stop(PawnMovementComponent mover) {
        mover.stopMovementImmediately();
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

    /** Whether anything at all is being driven — the guard that keeps the tick hook free. */
    public static boolean idle() {
        return DRIVING.isEmpty();
    }

    // ---- what the driver asked for ----

    /**
     * Records a request, if the sender really is driving that entity.
     *
     * <p>The id is checked rather than trusted: a client that keeps sending after being released, or
     * that names somebody else's entity, must be ignored rather than obeyed. This is the only place
     * network data enters, so it is the only place that check can live.
     */
    public static void request(ServerPlayer driver, int entityId, PossessionIntent intent) {
        Driving driving = DRIVING.get(driver.getUUID());
        if (driving == null || driving.entityId != entityId) {
            return;
        }
        driving.intent = intent.sanitised();
        driving.quiet = 0;
        driving.stopped = false;
    }

    /**
     * Pushes the latest request into the entity about to tick.
     *
     * <p>Called for the driven entity immediately before it simulates, so the intent it consumes is
     * the newest one that arrived and the one after it is a fresh decision rather than an addition
     * to this one.
     *
     * <p>A driver that has gone quiet for {@link #SILENCE_TICKS} stops the body once and then leaves
     * it alone. Keeping the relationship rather than releasing it is the point: the driver may come
     * back — a stalled connection, an entity that briefly left tracking range — and a possession
     * that dissolved on a hiccup would be worse than one that pauses.
     */
    public static void driveBeforeTick(Entity entity) {
        if (DRIVING.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Driving> entry : DRIVING.entrySet()) {
            Driving driving = entry.getValue();
            if (driving.entityId != entity.getId()) {
                continue;
            }
            Player driver = entity.level().getPlayerByUUID(entry.getKey());
            if (driver == null) {
                continue;   // logged out between the packet and the tick; the logout hook clears it
            }
            if (++driving.quiet > SILENCE_TICKS) {
                if (!driving.stopped) {
                    driving.stopped = true;
                    PawnMovementComponent mover = moverOf(entity);
                    if (mover != null) {
                        stop(mover);
                    }
                }
                return;
            }
            apply(entity, driving.intent);
            return;
        }
    }

    /**
     * Hands one request to a mover.
     *
     * <p>The world-space conversion happens here, not on the client, so the direction and the
     * control rotation come from one yaw. Sending a pre-rotated vector would let a client walk north
     * while claiming to look east — not a cheat worth much, but a disagreement the animation graph
     * would faithfully render as a character sliding sideways.
     */
    private static void apply(Entity entity, PossessionIntent intent) {
        PawnMovementComponent mover = moverOf(entity);
        if (mover == null) {
            return;
        }
        mover.setControlRotation(intent.yaw(), intent.pitch());
        mover.setIntentFlag(MoveFlags.JUMP, intent.has(MoveFlags.JUMP));
        mover.setIntentFlag(MoveFlags.SPRINT, intent.has(MoveFlags.SPRINT));
        mover.setIntentFlag(MoveFlags.SNEAK, intent.has(MoveFlags.SNEAK));

        if (!intent.isIdle()) {
            mover.addInputVector(intent.worldPush(PUSH));
        }
    }

    /** One buffer: this runs on the server thread, once per driven entity per tick. */
    private static final Vector3f PUSH = new Vector3f();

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
        PawnMovementComponent mover = was == null ? null : moverOf(was);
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
                PawnMovementComponent mover = moverOf(entity);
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
    public static PawnMovementComponent moverOf(Entity entity) {
        return entity instanceof StudioEntity studio ? studio.movement() : null;
    }
}
