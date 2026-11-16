package com.lowdragmc.entitystudio.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lets Minecraft draw the body the player is looking out of, when that body has something to show from inside (doc 67
 * §6.3). Vanilla skips the camera's own entity in first person with one test in the entity loop:
 *
 * <pre>
 * entity != camera.getEntity() || camera.isDetached() || sleeping
 * </pre>
 *
 * <p>{@code isDetached()} is only reached for the camera's own entity, so answering true for it here draws that one
 * entity and nothing else changes. It is then drawn the ordinary way — the render event, a shader pack's entity
 * programs — and {@code ESMountRenderer} draws only what is set to show in first person, without the vanilla model.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    @ModifyExpressionValue(
            method = "renderLevel",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
    private boolean entitystudio$drawTheBodyLookedOutOf(boolean detached) {
        return detached || FirstPersonBody.drawsInLevel();
    }
}
