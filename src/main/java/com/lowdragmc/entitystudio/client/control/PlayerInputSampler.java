package com.lowdragmc.entitystudio.client.control;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The one object in this project that touches a keyboard.
 *
 * <p>It reads {@code LocalPlayer.input} and writes the numbers onto the
 * {@link PlayerInputComponent} of whatever prefab is driving this player. The component then
 * produces a request when the mover asks, inside the mover's own tick — so the order of "read the
 * keys" and "simulate them" is a statement rather than a coincidence.
 *
 * <p><b>Where it reads matters.</b> {@code MovementInputUpdateEvent} fires from inside
 * {@code LocalPlayer.aiStep}, on the line after {@code input.tick()} — verified in the 21.1 sources,
 * {@code LocalPlayer.java:743-744}. Our mover runs at {@code EntityTickEvent.Post}, which
 * {@code ClientLevel.tickNonPassenger} fires after the whole of {@code entity.tick()}. So by the
 * time a request is produced, this tick's keys have been sampled and this tick's mouse has been
 * applied. Reading the keys from the mover instead would be reading them after the rest of
 * {@code aiStep} has had its way with them — sprint scaling, item-use damping, auto-jump.
 *
 * <p><b>What it does not do is suppress anything.</b> Nothing here zeroes the input, and that is a
 * deliberate change from the possession version, which did. The rest of {@code LocalPlayer.aiStep}
 * reads the same fields to decide sprinting, swimming and elytra flight, and those are states the
 * player still has — a driven player who cannot sprint has a mover that says "sprinting" while the
 * body reports otherwise, and everything downstream of {@code isSprinting()} (field of view, the
 * server's own speed attribute, particles) disagrees with the movement. Suppression is two mixins,
 * each of which turns off exactly one thing: {@code LivingEntityMixin} stops the vanilla integrator
 * and {@code LocalPlayerMixin} stops the position report.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class PlayerInputSampler {

    private PlayerInputSampler() {
    }

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        PlayerInputComponent keys = ESEntityInstances.find(player, PlayerInputComponent.class);
        if (keys == null) {
            return;
        }
        Input input = event.getInput();
        int flags = MoveFlags.NONE;
        flags = MoveFlags.with(flags, MoveFlags.JUMP, input.jumping);
        flags = MoveFlags.with(flags, MoveFlags.SNEAK, input.shiftKeyDown);
        // Sprint is not on Input: vanilla reads the key mapping directly further down aiStep, so we
        // have to as well. Asking player.isSprinting() instead would be a tick late and would also
        // be circular once our own movement is what decides whether sprinting is possible.
        flags = MoveFlags.with(flags, MoveFlags.SPRINT,
                Minecraft.getInstance().options.keySprint.isDown());
        // Descend is the same key as sneak on a keyboard, and they are still two different requests:
        // one asks the body to crouch, the other asks it to sink. A mode reads whichever it cares
        // about, so swimming can go down while walking crouches, from one key, with no branch here.
        flags = MoveFlags.with(flags, MoveFlags.DESCEND, input.shiftKeyDown);

        keys.sample(input.forwardImpulse, input.leftImpulse,
                player.getYRot(), player.getXRot(), flags);
    }

    /**
     * Makes the local player's mover the one predicting, and hands it back when the prefab goes.
     *
     * <p>Polled rather than driven by an event, because there is no event: a mount arrives as
     * replicated attachment data and its tree is built during a tick. Polling is two map lookups on
     * one entity, once a tick, and it is also what makes the reverse work — a prefab removed while
     * the player is walking hands the mover back to being an ordinary proxy rather than leaving it
     * predicting for a server that has stopped listening.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        LocalPlayer player = Minecraft.getInstance().player;
        MovementComponent driving = player == null ? null
                : ESEntityInstances.drivingMover(player);
        if (driving == predicting) {
            return;
        }
        if (predicting != null) {
            predicting.assumeRole(MovementRole.SIMULATED);
        }
        if (driving != null) {
            driving.assumeRole(MovementRole.AUTONOMOUS);
        }
        predicting = driving;
    }

    /**
     * The mover this client is predicting, so a change can be noticed.
     *
     * <p>Static because there is one keyboard and one local player. That is the same reasoning the
     * deleted possession tables used and it was wrong there for a reason that does not apply here:
     * those were keyed by <i>entity</i>, in a JVM that runs both a client and a server with matching
     * ids, so the server's records were reachable from the client thread. This holds a client-side
     * object and nothing looks anything up in it.
     */
    @Nullable
    private static MovementComponent predicting;

    /** Whether this client is driving its player through a mover — the gate the mixins ask. */
    public static boolean isDrivingLocalPlayer() {
        return predicting != null;
    }
}
