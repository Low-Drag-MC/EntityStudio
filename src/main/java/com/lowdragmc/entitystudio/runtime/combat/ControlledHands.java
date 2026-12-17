package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * A player's hands under the standard rules ({@link VanillaActions}), on both sides — their own client when their
 * ability system tells it, and the server always, so a client that does not know (no ability system, another mod's
 * client) is refused there:
 *
 * <ul>
 *   <li>attacks blocked: they strike nothing — a living body, a boat, a frame, a crystal — and fire no loaded
 *       crossbow; drawing a bow is refused as it starts ({@link VanillaActions#onItemUseStart});</li>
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

    /** An item used in the air: refused held still, and for what it counts as — a loaded crossbow fires on use. */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!VanillaActions.mayUse(event.getEntity(), event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (VanillaActions.heldStill(event.getEntity())) {
            event.setCanceled(true);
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
