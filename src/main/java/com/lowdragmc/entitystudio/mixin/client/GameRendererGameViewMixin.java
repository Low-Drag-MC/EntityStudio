package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** While the editor's Game view has the input, the screen is drawn with the pointer nowhere over it — see {@link MouseHandlerGameViewMixin}. */
@Mixin(GameRenderer.class)
public abstract class GameRendererGameViewMixin {

    private static final double NOWHERE = -1.0E6;

    @ModifyExpressionValue(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;xpos()D"))
    private double entitystudio$pointerXWhileTheGameViewPlays(double x) {
        return GameViewInput.captured() ? NOWHERE : x;
    }

    @ModifyExpressionValue(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;ypos()D"))
    private double entitystudio$pointerYWhileTheGameViewPlays(double y) {
        return GameViewInput.captured() ? NOWHERE : y;
    }
}
