package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.WrapWithCondition;
import com.lowdragmc.entitystudio.client.simulation.GameViewInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * While the editor's Game view has the input ({@link GameViewInput}), the editor's screen is no screen to the game's
 * key handling: vanilla runs {@code handleKeybinds} — the hotbar, attacking, using, the camera — only with none up, and
 * asks again inside it.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftGameViewMixin {

    @ModifyExpressionValue(
            method = "tick",
            at =
                    @At(
                            value = "FIELD",
                            opcode = Opcodes.GETFIELD,
                            target =
                                    "Lnet/minecraft/client/Minecraft;screen:Lnet/minecraft/client/gui/screens/Screen;"),
            slice =
                    @Slice(
                            from = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;clearCache()V"),
                            to = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;handleKeybinds()V")))
    private Screen entitystudio$keybindsWhileTheGameViewPlays(Screen screen) {
        return GameViewInput.captured() ? null : screen;
    }

    /** With a screen up the attack cooldown is set to 10000 every tick, so no left click would ever attack or mine. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "FIELD",
                            opcode = Opcodes.PUTFIELD,
                            ordinal = 0,
                            target = "Lnet/minecraft/client/Minecraft;missTime:I"))
    private boolean entitystudio$attackWhileTheGameViewPlays(Minecraft self, int missTime) {
        return !GameViewInput.captured();
    }

    @ModifyExpressionValue(
            method = "handleKeybinds",
            at =
                    @At(
                            value = "FIELD",
                            opcode = Opcodes.GETFIELD,
                            target =
                                    "Lnet/minecraft/client/Minecraft;screen:Lnet/minecraft/client/gui/screens/Screen;"))
    private Screen entitystudio$noScreenWhileTheGameViewPlays(Screen screen) {
        return GameViewInput.captured() ? null : screen;
    }
}
