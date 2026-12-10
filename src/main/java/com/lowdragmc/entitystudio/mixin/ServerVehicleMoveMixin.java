package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A vehicle a mover drives is not placed where its driver's client says (doc 80 §4.1.5). Vanilla takes a ridden
 * vehicle's position from the client steering it ({@code handleMoveVehicle}: the client's move, then
 * {@code absMoveTo} onto the spot it sent), which beside a mover simulating the vehicle on the server is a second
 * authority that would win every tick — {@code LocalPlayerMixin}'s problem for the player's own body. The driver's
 * client does not send it ({@code LocalPlayerMixin}); this ignores one that does.
 *
 * <p>By answering "nobody steers it from here" to the one question the handler gates on, so the whole branch is
 * skipped and nothing else in the handler changes. Vanilla's boats, horses and pigs are untouched.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerVehicleMoveMixin {

    @WrapOperation(
            method = "handleMoveVehicle",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;getControllingPassenger()Lnet/minecraft/world/entity/LivingEntity;"))
    private LivingEntity entitystudio$aMoverPlacesTheVehicle(Entity vehicle, Operation<LivingEntity> original) {
        return DrivenEntities.isDriven(vehicle) ? null : original.call(vehicle);
    }
}
