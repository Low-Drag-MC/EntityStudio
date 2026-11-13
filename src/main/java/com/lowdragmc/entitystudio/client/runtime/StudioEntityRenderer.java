package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

/**
 * Draws a studio entity: walks the prefabs attached to it and lets every renderer component queue itself.
 *
 * <p>It neither builds nor ticks anything. It used to do both, which left an entity nobody had looked at with no
 * tree, no components and no animation state. The trees belong to the entity tick ({@code ESEntityTicker}); this
 * reads them.
 *
 * <p>What gets drawn, how many meshes and which of them are skinned are properties of the tree, the same tree the
 * editor edits. This class exists only because {@code StudioEntity} is not a {@code LivingEntity}, so the
 * {@code RenderLivingEvent} hooks that draw everyone else's mounts never fire for it.
 *
 * <p>Generic over the two studio types on purpose (doc 33 §22).
 * {@link com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity} needs exactly this — every line below is about
 * the tree, not the superclass — so it gets this class rather than a copy. A living studio entity draws through here
 * and not through the {@code RenderLivingEvent} path: it has no vanilla model to hang layers on, and two mechanisms
 * drawing the same body is how it ends up drawn twice.
 */
public class StudioEntityRenderer<T extends Entity & IESEntity> extends EntityRenderer<T> {

    public StudioEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return MissingTextureAtlasSprite.getLocation(); // materials carry their own textures
    }

    @Override
    public void render(
            T entity,
            float entityYaw,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        poseStack.pushPose();
        // The correction offset must not be added here. It is applied once, to the position every
        // renderer is handed (EntityRenderDispatcherMixin); added again a body is offset twice,
        // overshoots and springs back, which reads as "the smoothing is broken". It used to be
        // applied only here, so only this entity type had it: a prefab on a player or a mover lent
        // to a mob lost vanilla's smoothing (EntityMixin cancels lerpTo) with nothing put back, and
        // every packet landed as a jump.
        ESMountRenderer.drawMounts(entity, poseStack, bufferSource, packedLight, partialTicks, true);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }
}
