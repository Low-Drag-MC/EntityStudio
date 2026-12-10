package com.lowdragmc.entitystudio.client.render.iris.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.lowdragmc.entitystudio.client.runtime.ClientLocalPrefabs;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The prefabs standing in the level with no entity, into a shader pack's shadow map (doc 79 §6.8). Iris draws its
 * shadow pass itself and fires no event a mod can draw in; these are drawn where its entities and block entities have
 * just been, before what they queued goes out, with what the entities were handed.
 *
 * <p>Loaded only with Iris ({@code requiredMods} in {@code neoforge.mods.toml}), named by string so nothing of Iris is
 * imported outside {@code IrisBridgeImpl}. Its config is not required and the injection requires nothing: an Iris
 * whose {@code renderShadows} has moved on leaves these without a shadow, said once in the log
 * ({@code ClientLocalPrefabs.watchShadowPass}) and failed by {@code es_iris_shadow_culling}, and never stops the game.
 */
@Mixin(targets = "net.irisshaders.iris.shadows.ShadowRenderer")
public abstract class ShadowRendererMixin {

    @Inject(
            method = "renderShadows",
            at =
                    @At(
                            value = "INVOKE_STRING",
                            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
                            args = "ldc=draw entities"),
            require = 0)
    private void entitystudio$drawPlacedPrefabs(
            CallbackInfo callback,
            @Local PoseStack modelView,
            @Local MultiBufferSource.BufferSource bufferSource,
            @Local Frustum entityShadowFrustum,
            @Local(ordinal = 0) double cameraX,
            @Local(ordinal = 1) double cameraY,
            @Local(ordinal = 2) double cameraZ) {
        ClientLocalPrefabs.renderShadow(
                modelView, bufferSource, new Vec3(cameraX, cameraY, cameraZ), entityShadowFrustum);
    }
}
