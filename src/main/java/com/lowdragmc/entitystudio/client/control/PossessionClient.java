package com.lowdragmc.entitystudio.client.control;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.control.PossessionIntent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.lowdraglib2.networking.rpc.RPCPacketDistributor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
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

    private PossessionClient() {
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

        pending = new PossessionIntent(input.forwardImpulse, input.leftImpulse,
                player.getYRot(), player.getXRot(), flags);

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
            driving = target;
            pending = PossessionIntent.NONE;
            minecraft.setCameraEntity(target == null ? player : target);
        } else if (driving != null && minecraft.getCameraEntity() != driving) {
            minecraft.setCameraEntity(driving);   // something else took the camera; take it back
        }

        if (driving != null) {
            RPCPacketDistributor.rpcToServer(CHANNEL, driving.getId(),
                    pending.forward(), pending.strafe(), pending.yaw(), pending.pitch(),
                    pending.flags());
        }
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
        if (driving != null) {
            driving = null;
            pending = PossessionIntent.NONE;
            if (minecraft.player != null) {
                minecraft.setCameraEntity(minecraft.player);
            }
        }
    }
}
