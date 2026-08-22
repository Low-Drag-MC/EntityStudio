package com.lowdragmc.entitystudio.client.control;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.control.ESControlHooks;
import com.lowdragmc.entitystudio.runtime.control.ESPossession;
import com.lowdragmc.entitystudio.runtime.control.MoveBatch;
import com.lowdragmc.entitystudio.runtime.control.PossessionIntent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Driving something else, from this end.
 *
 * <p><b>No mixin.</b> Vanilla already has the concept of a player whose camera is somewhere else —
 * {@code /spectate} uses it — and {@code LocalPlayer.isControlledCamera()} is the switch. Detaching
 * the camera makes {@code serverAiStep} stop copying the keyboard into {@code xxa/zza/jumping} and
 * makes {@code sendPosition} stop sending position and rotation, so the player's own body stands
 * still and stops reporting, without this mod touching either.
 *
 * <p>Three things vanilla does <i>not</i> do, and this class does:
 * <ul>
 *   <li><b>Stop the player's own body.</b> Detaching the camera stops vanilla <i>copying</i> the
 *       keyboard into {@code xxa}/{@code zza}/{@code jumping}; it does not clear what was already
 *       copied. Those decay at 0.98 a tick — about fifteen seconds of a body that keeps walking —
 *       and {@code jumping} never clears at all. Zeroing the {@code Input} does not reach them:
 *       they are a separate copy. Both have to be cleared, and only one of them is obvious.</li>
 *   <li><b>Aim the camera.</b> {@code Camera.setup} takes its angles from the camera entity, and the
 *       mouse still turns the <i>player</i>. Without an override the view would ignore the mouse and
 *       follow whatever the driven entity happened to be facing.</li>
 *   <li><b>Send the intent.</b> The server has no idea what keys are down: there is no vanilla
 *       client-to-server input packet for a player who is not riding something.</li>
 * </ul>
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class PossessionClient {

    /** The rpc id, spelled once. Must match {@code ESControlHooks.onPossessionInput}. */
    private static final String CHANNEL = "entitystudio:possession_input";

    /**
     * What the camera is pointed at because of us.
     *
     * <p>Tracked rather than inferred from {@code Minecraft.getCameraEntity()}, so a camera that
     * something else moved — {@code /spectate}, a respawn, a dimension change, all of which assign
     * it directly — is noticed and taken back rather than silently fought over.
     */
    @Nullable
    private static Entity driving;

    /**
     * The id the server says we are driving, which is not always something this client can find.
     *
     * <p>Kept separately from {@link #driving} because the two really are different questions. An
     * entity outside this client's tracking range does not exist here, and treating that as "not
     * driving anything" made possessing something far away do nothing at all, silently — no camera,
     * no keys, no message, and a server that thought the relationship was fine.
     */
    private static int pendingId = ESAttachments.NOBODY;

    /** So an unresolvable subject is reported once rather than every tick. */
    private static boolean warnedUnresolved;

    /** This tick's keys, read where they are settled and sent after the tick. */
    private static PossessionIntent pending = PossessionIntent.NONE;

    /**
     * Whether the keyboard was read this tick.
     *
     * <p>{@code MovementInputUpdateEvent} fires from inside {@code level.tickEntities()}, which does
     * not run while the game is paused; {@code ClientTickEvent.Post} fires regardless. Without this,
     * a paused client keeps re-applying the last intent and re-ticking its mover ~20 times a second
     * against a server that is frozen — ten seconds in the pause menu is forty blocks of predicted
     * walking that never happened, and the body teleports back on unpause.
     *
     * <p>It is also the honest signal for "the world ticked", which is exactly when a prediction is
     * allowed to advance.
     */
    private static boolean freshInput;

    /** The last few requests, repeated in every message so one dropped packet costs nothing. */
    private static final Deque<PossessionIntent> RECENT = new ArrayDeque<>();

    /** A correction that arrived on the network thread, applied on the next client tick. */
    private static volatile CompoundTag incomingCorrection;

    /** Reused, because a correction hands the backend a snapshot and there is one at a time. */
    private static final MoveSnapshot CORRECTION_SNAPSHOT = new MoveSnapshot();

    private PossessionClient() {
    }

    /**
     * Wires the correction channel up. Called from client setup.
     *
     * <p>The handler only remembers; the work happens on the client tick. Unreal defers the same way
     * — {@code ClientAdjustPosition} sets {@code bUpdatePosition} and the replay happens in
     * {@code ClientUpdatePositionAfterServerUpdate} on the next tick — because a correction applied
     * mid-frame would move an entity that something else is already part-way through drawing.
     */
    public static void install() {
        ESControlHooks.onCorrectionReceived(tag -> incomingCorrection = tag);
    }

    /** What this client is driving, if anything. Null on a client that never possessed. */
    @Nullable
    public static Entity driving() {
        return driving;
    }

    /**
     * Reads the keys, and takes them away from the player's own body.
     *
     * <p>This fires from {@code LocalPlayer.aiStep}, above every camera check, so it keeps firing
     * while possessing — which is the fact the whole approach rests on. The values are taken first
     * and zeroed second: what is being redirected, not suppressed.
     *
     * <p>Zeroing here also stops the side effects further down {@code aiStep} that read the input
     * directly and send packets of their own — auto-sprint and starting elytra flight — which would
     * otherwise be triggered by keys the player meant for something else entirely.
     */
    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (driving == null || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        Input input = event.getInput();
        Minecraft minecraft = Minecraft.getInstance();

        int flags = MoveFlags.NONE;
        flags = MoveFlags.with(flags, MoveFlags.JUMP, input.jumping);
        flags = MoveFlags.with(flags, MoveFlags.SNEAK, input.shiftKeyDown);
        // sprint is not on Input — vanilla reads the mapping directly in aiStep, and so must we
        flags = MoveFlags.with(flags, MoveFlags.SPRINT, minecraft.options.keySprint.isDown());

        // unnumbered here on purpose: the sequence is the backend's frame number and does not
        // exist until the mover has ticked. See predictAndSend.
        pending = new PossessionIntent(-1, input.forwardImpulse, input.leftImpulse,
                player.getYRot(), player.getXRot(), flags).sanitised();
        freshInput = true;

        input.forwardImpulse = 0f;
        input.leftImpulse = 0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;

        // And the body's own movement fields, which are a SEPARATE copy. A detached camera stops
        // vanilla writing the input into xxa/zza/jumping — it does not clear what is already there,
        // and nothing else does either: xxa and zza only decay, at 0.98 a tick, which is about
        // fifteen seconds of a player who keeps walking after handing over the controls, and
        // `jumping` is never cleared at all, so a player holding space at that moment hops for as
        // long as the possession lasts. Zeroing the Input above cannot reach any of it.
        player.xxa = 0f;
        player.zza = 0f;
        player.setJumping(false);
    }

    /**
     * Sends what was read, once per tick.
     *
     * <p>Post, because it runs after {@code level.tickEntities()} — which is where the input was
     * sampled — so the value being sent is this tick's, not last tick's.
     *
     * <p>Also where the camera is reconciled with the server's answer. Polling rather than reacting
     * to a change, because the attachment is not the only thing that can move the camera: a respawn
     * or a dimension change assigns it back to the player, and a possession that survived that would
     * otherwise be a black screen with no way out.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            forget(minecraft);
            return;
        }

        Integer possessed = player.getExistingDataOrNull(ESAttachments.POSSESSED.get());
        int id = possessed == null ? ESAttachments.NOBODY : possessed;
        if (id != pendingId) {
            pendingId = id;
            warnedUnresolved = false;
        }
        Entity target = id == ESAttachments.NOBODY ? null : minecraft.level.getEntity(id);
        if (id != ESAttachments.NOBODY && target == null && !warnedUnresolved) {
            warnedUnresolved = true;
            EntityStudio.LOGGER.warn("possessing entity {}, which this client cannot see — "
                    + "it is outside tracking range, so nothing will be driven until it comes back", id);
        }

        if (target != driving) {
            handOver(driving, target);
            driving = target;
            pending = PossessionIntent.NONE;
            freshInput = false;
            RECENT.clear();
            // and drop anything the server said about the entity we just let go of. It names a move
            // in the previous possession's numbering, and the new one starts again from zero — so it
            // would resolve against a frame belonging to a different body and teleport this one.
            incomingCorrection = null;
            minecraft.setCameraEntity(target == null ? player : target);
        } else if (driving != null && minecraft.getCameraEntity() != driving) {
            minecraft.setCameraEntity(driving);   // something else took the camera; take it back
        }

        if (driving == null) {
            incomingCorrection = null;   // nothing left for it to correct
            return;
        }

        applyPendingCorrection();
        predictAndSend();
    }

    /**
     * Marks the two ends of a possession.
     *
     * <p>The entity being taken becomes autonomous — it starts computing its own position from local
     * input — and the one being handed back becomes an ordinary proxy again. Both are the same object
     * doing the same simulation; only who decides the answer changes.
     */
    private static void handOver(@Nullable Entity previous, @Nullable Entity next) {
        MovementComponent was = moverOf(previous);
        if (was != null) {
            was.assumeRole(MovementRole.SIMULATED);
        }
        MovementComponent now = moverOf(next);
        if (now != null) {
            now.assumeRole(MovementRole.AUTONOMOUS);
        }
    }

    /**
     * <b>Simulate here, now, and tell the server afterwards.</b>
     *
     * <p>The entity moves on this machine on the tick the key was pressed, rather than a round trip
     * later. Everything that reads the mover — the animation graph first — therefore reads a real
     * velocity computed this tick, not a position difference measured after the fact.
     *
     * <p>The order matters, and it is the server's. Intent in, then simulate, then measure: the
     * message carries where this client <i>ended up</i>, which is the number the server compares
     * against, and the server reaches its own by doing the same three things in the same order
     * ({@code EntityTickEvent.Pre} → {@code tickMovement}).
     *
     * <p>The mover is ticked <b>here</b> rather than from the entity's own tick, and that is what
     * makes the order fixed: reading the keys happens inside {@code level.tickEntities()}, and so
     * would the entity's tick, in whichever order the two happened to be iterated.
     */
    private static void predictAndSend() {
        MovementComponent mover = moverOf(driving);
        if (freshInput && mover != null) {
            freshInput = false;
            // the server's own method, not a copy of it — see ESPossession.applyTo
            ESPossession.applyTo(mover, pending);
            mover.tickMovement();
            // and only now is there a number to send. The frame the mover just recorded IS the move
            // the server will be asked to confirm, so its id is the one that has to travel; a
            // counter kept here would be a second numbering that only coincides by luck.
            if (mover.backend() instanceof ReplayBackend replay && replay.latestTick() >= 0) {
                remember(pending.withSeq(replay.latestTick()));
            }
        }

        // sent every tick even when nothing new was read: the message is redundant by design, and
        // silence is what the server reads as "the driver has gone" after SILENCE_TICKS
        List<PossessionIntent> moves = new ArrayList<>(RECENT);
        RPCPacketDistributor.rpcToServer(CHANNEL, driving.getId(),
                new MoveBatch(moves, driving.getX(), driving.getY(), driving.getZ()).write());
    }

    private static void remember(PossessionIntent move) {
        RECENT.addLast(move);
        while (RECENT.size() > MoveBatch.REDUNDANCY) {
            RECENT.removeFirst();
        }
    }

    /**
     * Puts this client back where the server says it was, and re-runs everything since.
     *
     * <p>The visual offset is taken before the move and not after: it is the distance the drawn body
     * has to travel to catch up with a simulation that has already jumped.
     */
    private static void applyPendingCorrection() {
        CompoundTag tag = incomingCorrection;
        if (tag == null) {
            return;
        }
        incomingCorrection = null;

        MovementComponent mover = moverOf(driving);
        if (mover == null || !(mover.backend() instanceof ReplayBackend replay)) {
            return;
        }
        Entity subject = driving;
        MoveCorrection correction = MoveCorrection.read(tag);
        double wasX = subject.getX();
        double wasY = subject.getY();
        double wasZ = subject.getZ();

        if (!correction.into(CORRECTION_SNAPSHOT, mover, subject)) {
            // the state was written against a shape this side does not share, so there is nothing
            // safe to roll back to. Already logged by MoveStateCodec; the entity keeps predicting
            return;
        }
        if (!replay.correctAfter(mover, subject, correction.seq(), CORRECTION_SNAPSHOT)) {
            // the move it names has aged out of the ring, so there is nothing to replay onto it.
            // Taking the position anyway is still right — it is newer than anything here — but every
            // input since is lost, which is what a connection that stalled for two seconds costs.
            EntityStudio.LOGGER.debug("correction for move {} arrived after its history expired",
                    correction.seq());
        }
        mover.noteVisualDisplacement(subject, wasX, wasY, wasZ);
    }

    /**
     * The mover of whatever is being driven — <b>any entity</b>.
     *
     * <p>It was {@code entity instanceof StudioEntity}, which made possession's client half work for
     * exactly one class. A mover is a component on a prefab and there is one route to it.
     */
    @Nullable
    private static MovementComponent moverOf(@Nullable Entity entity) {
        return entity == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.mover(entity);
    }

    /**
     * Points the view where the mouse points, not where the driven body faces.
     *
     * <p>The mouse still turns the player while possessing — {@code MouseHandler} always turns
     * {@code minecraft.player} — so the player's own rotation is already the control rotation, and
     * it is the same pair of numbers being sent upstream. Taking it from the driven entity instead
     * would mean the view lagged a network round trip behind the mouse.
     */
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (driving == null || player == null) {
            return;
        }
        event.setYaw(player.getViewYRot((float) event.getPartialTick()));
        event.setPitch(player.getViewXRot((float) event.getPartialTick()));
    }

    /** Leaving the world ends any possession this client thought it had. */
    private static void forget(Minecraft minecraft) {
        pendingId = ESAttachments.NOBODY;
        warnedUnresolved = false;
        incomingCorrection = null;
        freshInput = false;
        RECENT.clear();
        if (driving != null) {
            handOver(driving, null);
            driving = null;
            pending = PossessionIntent.NONE;
            if (minecraft.player != null) {
                minecraft.setCameraEntity(minecraft.player);
            }
        }
    }
}
