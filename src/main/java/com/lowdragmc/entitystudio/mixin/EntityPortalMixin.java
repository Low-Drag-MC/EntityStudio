package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No portal works in a simulation's sandbox (doc 63 §5.2). Cancelling the trip is too late: {@code handlePortal} works
 * out the destination first, and a Nether portal's builds a portal in the real Nether when there is none. On the client
 * too: a portal the client player stands in closes whatever screen is up, which is the editor showing the simulation.
 */
@Mixin(Entity.class)
public abstract class EntityPortalMixin {

    @Inject(method = "canUsePortal", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noPortalsInASandbox(boolean allowPassengers, CallbackInfoReturnable<Boolean> cir) {
        if (entitystudio$inASandbox()) {
            cir.setReturnValue(false);
        }
    }

    /** Overrides of {@code canUsePortal} need not ask the one above: a thrown projectile's answers yes outright. */
    @Inject(method = "setAsInsidePortal", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noPortalProcessInASandbox(Portal portal, BlockPos pos, CallbackInfo ci) {
        if (entitystudio$inASandbox()) {
            ci.cancel();
        }
    }

    @Unique
    private boolean entitystudio$inASandbox() {
        Level level = ((Entity) (Object) this).level();
        return level instanceof SandboxLevel || level.isClientSide() && Sandboxes.isSandbox(level.dimension());
    }
}
