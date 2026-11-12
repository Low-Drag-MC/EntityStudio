package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * While the editor's Game view has the input, the grabbed mouse's movement turns the player and is not the editor's:
 * the screen hears no move or drag — the hidden cursor's position wanders without bound, and the editor would hover
 * and show tooltips wherever it went.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerGameViewMixin {

    @WrapWithCondition(
            method = "handleAccumulatedMovement",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/client/gui/screens/Screen;wrapScreenError(Ljava/lang/Runnable;Ljava/lang/String;Ljava/lang/String;)V"))
    private boolean entitystudio$noScreenMovesWhileTheGameViewPlays(Runnable action, String name, String screenName) {
        return !GameViewInput.captured();
    }
}
