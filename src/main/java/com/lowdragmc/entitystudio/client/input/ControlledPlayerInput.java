package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.movement.VanillaMoveWindows;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * A player Minecraft moves, holding {@code state.movement_stopped}, does not walk, jump, crouch or sprint: their
 * movement keys are emptied on their own client, the side that moves them — after the keys are read and before
 * anything moves the body or decides to sprint. Pushes, launches and gravity still move them, as they move a character
 * whose mover holds the same tag. A body one of our movers drives is held there instead, and emptying the keys too
 * changes nothing for it.
 *
 * <p>Then the body's move windows ({@link VanillaMoveWindows}): an Input Lock Window's fields taken out of the keys, and
 * a push left over ends what waits for one, as a mover's gather does.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ControlledPlayerInput {

    private ControlledPlayerInput() {}

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        Input input = event.getInput();
        if (VanillaActions.movementStopped(event.getEntity())) {
            stopWalking(input);
            input.jumping = false;
            input.shiftKeyDown = false;
        }
        windows(event.getEntity(), input);
    }

    private static void windows(Player player, Input input) {
        VanillaMoveWindows windows = VanillaMoveWindows.existing(player);
        if (windows == null) {
            return;
        }
        // shift is the way down in flight, as a mover reads it
        int down = player.getAbilities().flying ? MoveFlags.DESCEND : MoveFlags.SNEAK;
        int held = (input.jumping ? MoveFlags.JUMP : 0) | (input.shiftKeyDown ? down : 0);
        if (!windows.keep(input.forwardImpulse, input.leftImpulse, held)) {
            stopWalking(input);
        }
        int kept = windows.keptButtons();
        input.jumping &= (kept & MoveFlags.JUMP) != 0;
        input.shiftKeyDown &= (kept & down) != 0;
        windows.asked(player, input.forwardImpulse != 0f || input.leftImpulse != 0f);
    }

    private static void stopWalking(Input input) {
        input.forwardImpulse = 0f;
        input.leftImpulse = 0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
    }
}
