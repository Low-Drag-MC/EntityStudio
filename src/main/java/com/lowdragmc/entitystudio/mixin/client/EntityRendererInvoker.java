package com.lowdragmc.entitystudio.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The name tag of an entity whose vanilla model a mount hides: cancelling {@code RenderLivingEvent.Pre} skips the
 * whole of {@code LivingEntityRenderer.render}, the name tag with it, so {@code ESMountRenderer} draws it the way
 * {@code EntityRenderer.render} does (doc 71 §11). And how bright a kind is by itself, for what stands in for one.
 */
@Mixin(EntityRenderer.class)
public interface EntityRendererInvoker {

    @Invoker("getBlockLightLevel")
    int entitystudio$blockLightLevel(Entity entity, BlockPos pos);

    @Invoker("shouldShowName")
    boolean entitystudio$shouldShowName(Entity entity);

    @Invoker("renderNameTag")
    void entitystudio$renderNameTag(
            Entity entity,
            Component displayName,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            float partialTick);
}
