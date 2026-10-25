package com.lowdragmc.entitystudio.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * <b>A riptide is the body's own shove</b>, worked out on both ends: {@code TridentItem.releaseUsing} pushes the player
 * outside its {@code isClientSide} check ({@code TridentItem.java:116}), so the client steering a driven body launches it
 * on the frame it lets go, as vanilla's does, and the server on the request that carries the release.
 *
 * <p>Handed to the mover as a world's shove is ({@code MovementComponent.absorbWorldPush}) — what every copy that simulates
 * takes for itself — because it is written between the body's ticks, where everything else that writes is another body's
 * or the server's, and the steering client takes none of those (doc 54 §9). Without it the client waited for the server's
 * copy of its own launch, put on one of its frames a tenth of a second later.
 */
@Mixin(TridentItem.class)
public abstract class TridentItemMixin {

    @WrapOperation(method = "releaseUsing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;push(DDD)V"))
    private void entitystudio$theRiptideIsTheBodysOwn(Player player, double x, double y, double z,
                                                      Operation<Void> original) {
        original.call(player, x, y, z);
        MovementComponent mover = DrivenEntities.drivingMover(player);
        if (mover != null) {
            mover.absorbWorldPush(new Vec3(x, y, z));
        }
    }
}
