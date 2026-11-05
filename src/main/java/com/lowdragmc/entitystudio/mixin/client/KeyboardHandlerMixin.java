package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.debug.DebugOverlay;
import com.lowdragmc.entitystudio.client.debug.NavDebugToggle;
import com.lowdragmc.entitystudio.client.input.ClientKeyEdges;
import com.lowdragmc.entitystudio.client.render.OutlineView;
import net.minecraft.Util;
import net.minecraft.client.KeyboardHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>{@code F3 + E} shows the debug overlay, {@code F3 + R} the navigation, {@code F3 + V} what F3+B draws of ours</b>
 * (doc 50 §5.6, doc 56 §20.13) — more of the combos a Minecraft player already knows to try.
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
 * {@code R} is used by neither ({@code P} is "pause on lost focus", {@code N} the spectator switch); {@code V} is
 * {@code handleChunkDebugKeys}'s too ({@code case 86}, the same caveat as {@code E}).
 *
 * <p>⚠️ <b>A held key repeats, and vanilla hands the repeats to {@code handleDebugKeys} as presses</b> — its own
 * toggles flicker for as long as the combo is held. Ours are a message to the server each, so a repeat is taken as
 * handled and does nothing (G3c review R4); which action this is comes from {@code keyPress}, which knows it.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Shadow
    private long debugCrashKeyTime;

    /** The action of the key event under way — press, repeat — or a press outside one. */
    @Unique
    private int entitystudio$keyAction = GLFW.GLFW_PRESS;

    @Inject(method = "keyPress", at = @At("HEAD"))
    private void entitystudio$keyActionStarts(long window, int key, int scanCode, int action, int modifiers,
                                              CallbackInfo ci) {
        entitystudio$keyAction = action;
        ClientKeyEdges.debugComboHandled(GLFW.GLFW_KEY_UNKNOWN);
    }

    /** Vanilla's own combos too: a key it handled clicks no key mapping, and must press no input action of ours. */
    @Inject(method = "handleDebugKeys", at = @At("RETURN"))
    private void entitystudio$debugKeyHandled(int key, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            ClientKeyEdges.debugComboHandled(key);
        }
    }

    @Inject(method = "keyPress", at = @At("RETURN"))
    private void entitystudio$keyActionEnds(long window, int key, int scanCode, int action, int modifiers,
                                            CallbackInfo ci) {
        entitystudio$keyAction = GLFW.GLFW_PRESS;
    }

    @Inject(method = "handleDebugKeys", at = @At("HEAD"), cancellable = true)
    private void entitystudio$debugOverlay(int key, CallbackInfoReturnable<Boolean> cir) {
        if (key != GLFW.GLFW_KEY_E && key != GLFW.GLFW_KEY_R && key != GLFW.GLFW_KEY_V) {
            return;
        }
        if (debugCrashKeyTime > 0L && debugCrashKeyTime < Util.getMillis() - 100L) {
            // vanilla's own first line: F3+C held is the crash countdown, and it takes every key — left to it
            return;
        }
        if (entitystudio$keyAction != GLFW.GLFW_REPEAT) {
            switch (key) {
                case GLFW.GLFW_KEY_E -> DebugOverlay.toggle();
                case GLFW.GLFW_KEY_R -> NavDebugToggle.cycle();
                default -> OutlineView.cycle();
            }
        }
        // ⚠️ the RETURN inject above does not run for a method cancelled here
        ClientKeyEdges.debugComboHandled(key);
        cir.setReturnValue(true);
    }
}
