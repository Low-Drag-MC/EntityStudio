package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * A player's hands under the standard rules ({@link VanillaActions}), on both sides — their own client when their
 * ability system tells it, and the server always, so a client that does not know is refused there. One with no ability
 * system does not: it is told the tags held, and so stops walking, but not what the effects block.
 *
 * <ul>
 *   <li>attacks blocked: they strike nothing — a living body, a boat, a frame, a crystal — and use no item listed as
 *       an attack ({@link VanillaActions#ATTACK_ITEMS}): no bow drawn, no loaded crossbow fired, no snowball thrown,
 *       nothing spent;</li>
 *   <li>held still, neither moving nor attacking: their hands do nothing — no block broken, no item used, no block
 *       used or placed, nothing interacted with — and what they were using is put down, the bow without its arrow.</li>
 * </ul>
 *
 * <p>The client that knows holds the click back before anything is sent or swung ({@code ESClientInput}); these are
 * what decides, and what a client that did not hold back runs into.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class ControlledHands {

    private ControlledHands() {}

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (VanillaActions.attackBlocked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /**
     * An item used in the air: refused held still, and for what it counts as — a loaded crossbow fires on use, a
     * snowball is thrown on it. Refused, the other hand is tried.
     */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!VanillaActions.mayUse(event.getEntity(), event.getItemStack())) {
            event.setCanceled(true);
            sendHandAgain(event.getEntity(), event.getHand());
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (VanillaActions.heldStill(event.getEntity())) {
            event.setCanceled(true);
            sendHandAgain(event.getEntity(), event.getHand());
        }
    }

    /**
     * Refused on the server, the hand's slot is sent again: a client that did not know — no ability system, the tags
     * not there yet — spent the snowball or the block it predicted, and nothing else would tell it the server did not.
     */
    private static void sendHandAgain(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer server) {
            int slot = hand == InteractionHand.MAIN_HAND ? server.getInventory().selected : Inventory.SLOT_OFFHAND;
            server.connection.send(new ClientboundContainerSetSlotPacket(
                    ClientboundContainerSetSlotPacket.PLAYER_INVENTORY,
                    0,
                    slot,
                    server.getInventory().getItem(slot).copy()));
        }
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (VanillaActions.heldStill(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (VanillaActions.heldStill(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Breaking started or finished; giving up on one is never refused. */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.ABORT
                && VanillaActions.heldStill(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /**
     * Held still, whatever they were using is put down — eating stops, the bow is lowered without loosing. A mob held
     * still needs none of this: the AI that would carry its use on does not run. On the server, whose word the
     * player's client follows; on that player's own client too, for one that knows, so it does not wait for the word.
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.isUsingItem()
                && (!player.level().isClientSide() || player.isLocalPlayer())
                && VanillaActions.heldStill(player)) {
            player.stopUsingItem();
        }
    }
}
