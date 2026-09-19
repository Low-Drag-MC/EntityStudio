package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.debug.AttributeOverlay;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.lwjgl.glfw.GLFW;

/**
 * <b>{@code F3 + E} shows the attribute overlay</b> — one more of the combos a Minecraft player
 * already knows to try.
 *
 * <p>⚠️ <b>Here and not on {@code InputEvent.Key}</b>, which is where this project handles every
 * other key. The reason is the last line of {@code handleDebugKeys}: returning true is what makes
 * vanilla set {@code handledDebugKey}, and that flag is what stops the debug <i>screen</i> from
 * opening when F3 is let go ({@code KeyboardHandler:447-448}). Handling the combo outside this
 * method means the overlay and the F3 screen both appear, every time.
 *
 * <p>⚠️ <b>{@code E} is free in 1.21.1, and only just.</b> {@code handleDebugKeys} does not use it;
 * {@code handleChunkDebugKeys} does — {@code case 69} toggles {@code sectionPath} — but that method
 * has <b>no callers at all</b> in this version, so nothing reaches it. Worth re-checking on a
 * version bump rather than assuming: if Mojang wires that method back up, this steals a key.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "handleDebugKeys", at = @At("HEAD"), cancellable = true)
    private void entitystudio$attributeOverlay(int key, CallbackInfoReturnable<Boolean> cir) {
        if (key == GLFW.GLFW_KEY_E) {
            AttributeOverlay.toggle();
            cir.setReturnValue(true);
        }
    }
}
