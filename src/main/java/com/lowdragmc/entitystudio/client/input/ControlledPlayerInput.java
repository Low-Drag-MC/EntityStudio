package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import net.minecraft.client.player.Input;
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
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ControlledPlayerInput {

    private ControlledPlayerInput() {}

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!VanillaActions.movementStopped(event.getEntity())) {
            return;
        }
        Input input = event.getInput();
        input.forwardImpulse = 0f;
        input.leftImpulse = 0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }
}
