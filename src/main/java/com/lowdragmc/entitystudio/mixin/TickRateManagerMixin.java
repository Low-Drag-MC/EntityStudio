package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.simulation.HeldStill;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A scene's preview run for a sequence previewed in it holds still whatever the sequence does not move (doc 69 §31):
 * frozen as vanilla freezes, everywhere vanilla asks — ticks on both sides, the partial tick an entity is drawn at, the
 * pose a body's trees advance to.
 */
@Mixin(TickRateManager.class)
public abstract class TickRateManagerMixin {

    @Inject(method = "isEntityFrozen", at = @At("RETURN"), cancellable = true)
    private void entitystudio$heldStillForAPreview(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && HeldStill.test(entity)) {
            cir.setReturnValue(true);
        }
    }
}
