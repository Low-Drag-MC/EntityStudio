package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountPolicy;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * Draws whatever a living entity is carrying, on top of (or instead of) its own model.
 *
 * <p>{@code RenderLivingEvent} rather than a mixin: it is cancellable, which is exactly what
 * {@link ESMountPolicy#REPLACE_RENDER} needs, and it costs nothing for the entities that carry
 * nothing. Its limit is in its name — it does not see item frames, boats or display entities. When
 * something needs a prefab on one of those, this grows a mixin on the render dispatcher; until
 * then, paying for one is not worth it.
 *
 * <p>The trees themselves are neither created nor freed here — that happens on the entity tick
 * ({@code ESEntityInstances}), so a mount added to something nobody is looking at still builds.
 * Pose evaluation does stay on the frame (doc 16 §3.2), which is why {@code updateFrame} is called
 * from in here: an entity off screen keeps its tree and its state, but not a moving playhead.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESMountRenderer {

    private ESMountRenderer() {
    }

    /**
     * Cancelled before the vanilla model when any mount asks to replace it.
     *
     * <p>Cancelling takes the entity's whole layer stack with it — name tag, armour, held items,
     * the red damage flash — which is why it is opt-in per mount rather than implied by carrying
     * anything at all.
     */
    @SubscribeEvent
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return;
        }
        for (ESMount mount : studio.esMounts()) {
            if (mount.policy() == ESMountPolicy.REPLACE_RENDER
                    && studio.esInstance(mount.id()) != null) {
                event.setCanceled(true);
                drawMounts(studio, event.getPoseStack(), event.getMultiBufferSource(),
                        event.getPackedLight(), event.getPartialTick());
                return;
            }
        }
    }

    /** The additive case: the entity drew itself, and its mounts go on top. */
    @SubscribeEvent
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return;
        }
        for (ESMount mount : studio.esMounts()) {
            if (mount.policy() == ESMountPolicy.REPLACE_RENDER
                    && studio.esInstance(mount.id()) != null) {
                return;   // already drawn in the Pre handler, in place of the model
            }
        }
        drawMounts(studio, event.getPoseStack(), event.getMultiBufferSource(),
                event.getPackedLight(), event.getPartialTick());
    }

    private static void drawMounts(IESEntity studio, PoseStack poseStack,
                                   net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                   int packedLight, float partialTicks) {
        ESEntityInstances.Handle handle = ESEntityInstances.handle(studio.esSelf());
        if (handle == null || handle.isEmpty()) {
            return;
        }
        Entity entity = studio.esSelf();
        for (ESMount mount : studio.esMounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance == null) {
                continue;
            }
            poseStack.pushPose();
            // the model is authored +Z forward in a Y-up frame; the entity's yaw is a compass
            // bearing, so the mesh is turned to face it before anything else applies
            poseStack.mulPose(Axis.YP.rotationDegrees(180f - Mth.rotLerp(partialTicks,
                    entity.yRotO, entity.getYRot())));
            // glTF carries no unit convention, so normalise against the extent measured at import
            float unitHeight = instance.unitHeight();
            if (unitHeight > 1e-3f) {
                float scale = entity.getBbHeight() / unitHeight;
                poseStack.scale(scale, scale, scale);
            }
            instance.updateFrame(partialTicks);
            PrefabRenderWalk.render(instance.root(),
                    new PrefabRenderContext(poseStack, bufferSource, packedLight, true));
            poseStack.popPose();
        }
    }
}
