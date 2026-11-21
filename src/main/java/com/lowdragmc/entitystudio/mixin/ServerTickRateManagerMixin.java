package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A frozen sandbox keeps its own tick state (doc 65 §10.3), but vanilla broadcasts the server's to every player, those
 * in one too, so theirs is sent again straight after ({@link Sandboxes#resendFrozenTicks}). Both broadcasts: the state
 * (frozen, rate) and the steps to run.
 */
@Mixin(ServerTickRateManager.class)
public abstract class ServerTickRateManagerMixin {

    @Shadow
    @Final
    private MinecraftServer server;

    @Inject(
            method = {"updateStateToClients", "updateStepTicks"},
            at = @At("TAIL"))
    private void entitystudio$frozenSandboxesStayFrozen(CallbackInfo ci) {
        Sandboxes.resendFrozenTicks(server);
    }
}
