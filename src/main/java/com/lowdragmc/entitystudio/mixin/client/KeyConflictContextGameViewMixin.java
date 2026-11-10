package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NeoForge's GUI key context ("a screen is up") is not active while the editor's Game view has the input
 * ({@link GameViewInput}). The in-game context is its negation, and both the key lookup ({@code KeyMappingLookup}) and
 * {@code KeyMapping.isDown} ask it: with the editor's screen up, no movement, attack or use key would ever be pressed.
 *
 * <p>⚠️ {@code $2} is GUI, the second constant with a body; checked again at run time, so a reordered enum patches
 * nothing rather than the wrong context.
 */
@Mixin(targets = "net.neoforged.neoforge.client.settings.KeyConflictContext$2")
public abstract class KeyConflictContextGameViewMixin {

    @Inject(method = "isActive", at = @At("HEAD"), cancellable = true)
    private void entitystudio$noScreenWhileTheGameViewPlays(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this == KeyConflictContext.GUI && GameViewInput.captured()) {
            cir.setReturnValue(false);
        }
    }
}
