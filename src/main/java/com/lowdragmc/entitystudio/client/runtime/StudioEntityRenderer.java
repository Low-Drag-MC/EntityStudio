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
 * Draws a studio entity — which means walking the prefabs attached to it and letting every renderer
 * component queue itself.
 *
 * <p><b>It neither builds nor ticks anything.</b> It used to do both, and that is what made an
 * entity nobody had looked at have no tree, no components and no animation state at all. The trees
 * belong to the entity tick ({@code ESLevelRuntime}); this reads them.
 *
 * <p>What gets drawn, how many meshes, and which of them are skinned are properties of the tree, not
 * of this class — and it is the same tree the editor edits. It exists at all only because
 * {@code StudioEntity} is not a {@code LivingEntity}, so the {@code RenderLivingEvent} hooks that
 * draw everyone else's mounts never fire for it.
 *
 * <p>⚠️ <b>Generic over the two studio types on purpose</b> (doc 33 §22).
 * {@link com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity} needs exactly this and
 * nothing else — every line below is about the tree, not about the superclass — so it gets this
 * class rather than a copy of it. A living studio entity draws through here too and <b>not</b>
 * through the {@code RenderLivingEvent} path: it has no vanilla model to hang layers on, and letting
 * two mechanisms draw the same body is how it ends up drawn twice.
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
        // ⚠️⚠️ The correction offset used to be applied HERE, and that was the bug: it made a
        // smoothing mechanism that every driven body needs into something one entity type had. A
        // prefab on a player and a mover lent to a mob got vanilla's own smoothing removed
        // (EntityMixin cancels lerpTo) and nothing put back, so every packet landed as a jump.
        //
        // It is now applied once, to the position every renderer is handed —
        // EntityRenderDispatcherMixin. Nothing must add it again here or a body would be offset
        // twice, which overshoots and springs back: it reads as "the smoothing is broken" rather
        // than as "something is doing this twice".
        ESMountRenderer.drawMounts(entity, poseStack, bufferSource, packedLight, partialTicks, true);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }
}
