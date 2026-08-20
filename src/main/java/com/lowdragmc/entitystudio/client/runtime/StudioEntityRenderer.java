package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Draws a {@link StudioEntity} — which, since design doc 17 D1, means: instantiate its prefab, tick
 * it, walk it, and let every renderer component queue itself.
 *
 * <p>That is the whole renderer: what gets drawn, how many meshes, and which of them are skinned
 * are properties of the tree, not of this class — and it is the same tree the editor edits.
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
        StudioPrefabInstances.Handle handle = StudioPrefabInstances.of(entity);
        if (handle == null) {
            super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
            return;
        }
        handle.updateForFrame(entity, partialTicks);

        poseStack.pushPose();
        // What a correction cost, spent slowly. The entity itself is already where the server said;
        // this is the distance the drawn body still has to travel to agree with it, and it decays to
        // nothing over a few ticks. Unreal offsets the mesh for the same reason and leaves the
        // capsule corrected — smoothing the simulation instead would have collision and the next
        // prediction both reading a position that is a lie.
        var offset = entity.visualOffset(partialTicks);
        if (offset.lengthSqr() > 1e-12) {
            poseStack.translate(offset.x, offset.y, offset.z);
        }
        // the model is authored +Z forward in a Y-up frame; the entity's yaw is a compass bearing,
        // so the mesh has to be turned to face it before anything else is applied
        poseStack.mulPose(Axis.YP.rotationDegrees(180f - Mth.rotLerp(partialTicks,
                entity.yRotO, entity.getYRot())));
        // glTF has no unit convention, so normalise the model against the entity's own height using
        // the extent measured at import (doc 17 §4) rather than requiring every asset to be
        // exported at Minecraft's scale
        float unitHeight = handle.instance().unitHeight();
        if (unitHeight > 1e-3f) {
            float scale = entity.getBbHeight() / unitHeight;
            poseStack.scale(scale, scale, scale);
        }
        PrefabRenderWalk.render(handle.root(), new PrefabRenderContext(poseStack, bufferSource, packedLight, true));
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, bufferSource, packedLight);
    }
}
