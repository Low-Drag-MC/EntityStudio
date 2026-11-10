package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Portal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No portal works in a simulation's sandbox (doc 63 §5.2). ⚠️ Cancelling the trip is too late: {@code handlePortal}
 * works out the destination first, and a Nether portal's builds a portal in the real Nether when there is none.
 */
@Mixin(Entity.class)
public abstract class EntityPortalMixin {

    @Inject(method = "canUsePortal", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noPortalsInASandbox(boolean allowPassengers, CallbackInfoReturnable<Boolean> cir) {
        if (((Entity) (Object) this).level() instanceof SandboxLevel) {
            cir.setReturnValue(false);
        }
    }

    /** ⚠️ Overrides of {@code canUsePortal} need not ask the one above — a thrown projectile's answers yes outright. */
    @Inject(method = "setAsInsidePortal", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noPortalProcessInASandbox(Portal portal, BlockPos pos, CallbackInfo ci) {
        if (((Entity) (Object) this).level() instanceof SandboxLevel) {
            ci.cancel();
        }
    }
}
