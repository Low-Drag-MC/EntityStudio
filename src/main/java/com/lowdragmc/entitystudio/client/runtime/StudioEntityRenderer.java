package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws a {@link StudioEntity} — which means walking the prefabs attached to it and letting every
 * renderer component queue itself.
 *
 * <p><b>It neither builds nor ticks anything.</b> It used to do both, and that is what made an
 * entity nobody had looked at have no tree, no components and no animation state at all. The trees
 * belong to the entity tick ({@code ESEntityInstances}); this reads them.
 *
 * <p>What gets drawn, how many meshes, and which of them are skinned are properties of the tree, not
 * of this class — and it is the same tree the editor edits. It exists at all only because
 * {@code StudioEntity} is not a {@code LivingEntity}, so the {@code RenderLivingEvent} hooks that
 * draw everyone else's mounts never fire for it.
 */
public class StudioEntityRenderer extends EntityRenderer<StudioEntity> {

    public StudioEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(StudioEntity entity) {
        return MissingTextureAtlasSprite.getLocation();   // materials carry their own textures
    }

    @Override
    public void render(StudioEntity entity, float entityYaw, float partialTicks, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight) {
        poseStack.pushPose();
        // What a correction cost, spent slowly. The entity itself is already where the server said;
        // this is the distance the drawn body still has to travel to agree with it, and it decays to
        // nothing over a few ticks. Unreal offsets the mesh for the same reason and leaves the
        // capsule corrected — smoothing the simulation instead would have collision and the next
        // prediction both reading a position that is a lie.
        //
        // The only thing this renderer still does itself. Everything else — which prefabs, the
        // facing, the fit to the entity's height — is the same for a prefab that IS this entity and
        // a prefab hung on a pig, so it is the same code.
        var mover = com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances.mover(entity);
        var offset = mover == null ? net.minecraft.world.phys.Vec3.ZERO
                : mover.visualOffset(partialTicks);
        if (offset.lengthSqr() > 1e-12) {
            poseStack.translate(offset.x, offset.y, offset.z);
        }
        ESMountRenderer.drawMounts(entity, poseStack, bufferSource, packedLight, partialTicks, true);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }
}
