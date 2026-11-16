package com.lowdragmc.entitystudio.mixin.client;

import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws a body's first-person layer where Minecraft draws its hands (doc 67 §6.4): the pass after the level, over a
 * cleared depth buffer, with the hands' own projection and the view bob already on the pose stack.
 *
 * <p>At the head of the method rather than on {@code RenderHandEvent}: that event is fired per hand, only for the hands
 * this frame draws (one alone while the other draws a bow), and after the hands' lag behind the view has been turned
 * in. That lag is for something held in front of the screen; a body drawn there would swing round the eyes with it.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererMixin {

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
    private void entitystudio$firstPersonLayer(
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource.BufferSource buffer,
            LocalPlayer player,
            int combinedLight,
            CallbackInfo callback) {
        FirstPersonBody.drawLayer(poseStack, buffer, partialTicks);
    }
}
