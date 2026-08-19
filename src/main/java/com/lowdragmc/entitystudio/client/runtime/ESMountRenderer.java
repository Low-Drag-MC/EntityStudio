package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimHost;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountPolicy;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * Draws whatever a living entity is carrying, on top of (or instead of) its own model.
 *
 * <p>{@code RenderLivingEvent} rather than a mixin: it is cancellable, which is exactly what
 * {@link ESMountPolicy#REPLACE_RENDER} needs, and it costs nothing for the entities that carry
 * nothing.
 *
 * <p><b>Its real boundary is "hosts whose renderer extends {@code LivingEntityRenderer}"</b>, which
 * is not the same as "living entities" and is the tempting way to get it wrong. An Ender Dragon is a
 * {@code LivingEntity} drawn by a plain {@code EntityRenderer}, so it fires no event; so is this
 * mod's own {@code StudioEntity}. Mount on one of those and the tree is built, ticked, and never
 * drawn. Covering them takes a mixin on the render dispatcher, which would also supply the
 * cancellable point {@code REPLACE_RENDER} needs there.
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

    /**
     * The additive case: the entity drew itself, and its mounts go on top.
     *
     * <p>No check for a replacing mount is needed. {@code LivingEntityRenderer.render} returns the
     * moment {@code Pre} is cancelled, so this never runs for a host that took that branch — an
     * earlier version guarded against a double draw that cannot happen.
     */
    @SubscribeEvent
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return;
        }
        drawMounts(studio, event.getPoseStack(), event.getMultiBufferSource(),
                event.getPackedLight(), event.getPartialTick());
    }

    /**
     * Gives one mounted tree its animation inputs.
     *
     * <p>Per mount, not per entity: each carries its own blueprint with its own variable table, and
     * the observed-velocity fallback needs its own window. The host is cached on the handle so the
     * window survives between frames — rebuilt every frame it would never accumulate anything and
     * would report a speed of zero for ever.
     */
    private static void feedAnimation(IESEntity studio, PrefabInstance instance, float partialTicks) {
        AnimationBlueprintComponent blueprint =
                instance.root().getComponentInParent(AnimationBlueprintComponent.class);
        if (blueprint == null) {
            return;   // a mount with no graph — a static prop — needs none of this
        }
        EntityAnimHost host = ESEntityInstances.animHost(studio.esSelf(), instance);
        host.update(frameDelta());
        if (blueprint.instance() != null) {
            blueprint.instance().setHost(host);
        }
        AnimContext context = blueprint.animContext();
        if (context != null) {
            host.derive(context);
        }
    }

    private static long lastFrameNanos;

    /**
     * Seconds since the previous frame, for the observed-velocity window.
     *
     * <p>Wall clock rather than {@code partialTicks}, for the reason the entity path already
     * records: animation runs on the render frame while gameplay runs on the tick, and a value that
     * wraps 0 to 1 twenty times a second is not a duration.
     */
    private static float frameDelta() {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0f : (now - lastFrameNanos) / 1_000_000_000f;
        lastFrameNanos = now;
        return Math.min(dt, 0.25f);   // a stalled frame must not teleport anything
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
            // The model is authored +Z forward in a Y-up frame, so it is turned to face the host.
            // BODY yaw, not look yaw: a living entity's head turns freely while yBodyRot follows at
            // a limited rate, so the plain yaw made a mount swing a full 90 degrees while the host
            // it hangs on barely moved. LivingEntityRenderer uses yBodyRot for the same reason.
            // Non-living hosts have no body rotation and keep the plain yaw.
            float yaw = entity instanceof LivingEntity living
                    ? Mth.rotLerp(partialTicks, living.yBodyRotO, living.yBodyRot)
                    : Mth.rotLerp(partialTicks, entity.yRotO, entity.getYRot());
            poseStack.mulPose(Axis.YP.rotationDegrees(180f - yaw));
            // glTF carries no unit convention, so normalise against the extent measured at import.
            // The STANDING height, not getBbHeight(): the latter is whatever the current pose is,
            // so a mount shrank to 83% when its host crouched, 33% swimming, 11% asleep.
            // getDimensions still folds in the baby and scale-attribute factors, which do apply.
            float unitHeight = instance.unitHeight();
            if (unitHeight > 1e-3f) {
                float hostHeight = entity instanceof LivingEntity living
                        ? living.getDimensions(Pose.STANDING).height()
                        : entity.getBbHeight();
                float scale = hostHeight / unitHeight;
                poseStack.scale(scale, scale, scale);
            }
            // Feed the graph before evaluating it. Without this a mounted blueprint ran against an
            // empty AnimContext and a null host for ever: Speed never left its authored default,
            // Grounded never changed, and every es_movement node returned zero — a locomotion
            // blueprint on a mount played idle, permanently, with nothing logged.
            feedAnimation(studio, instance, partialTicks);
            com.lowdragmc.entitystudio.client.prefab.PrefabAnimators.updateSubtree(instance.root(), partialTicks);
            // allowInstancing=false: the batcher is flushed once a frame at AFTER_ENTITIES, and this
            // hook also fires outside that pass — the inventory doll, most obviously. An instance
            // queued there is never flushed by the GUI, then gets drawn on the next frame's world
            // flush against the world camera using the GUI's 30x mirrored matrix. The editor's
            // preview passes false for exactly this reason.
            PrefabRenderWalk.render(instance.root(),
                    new PrefabRenderContext(poseStack, bufferSource, packedLight, false));
            poseStack.popPose();
        }
    }
}
