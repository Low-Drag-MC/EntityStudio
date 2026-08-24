package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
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
import org.joml.Quaternionf;

/**
 * Draws whatever a living entity is carrying, on top of (or instead of) its own model.
 *
 * <p>{@code RenderLivingEvent} rather than a mixin: it is cancellable, which is exactly what
 * {@code ESMountFlags.HIDE_HOST_RENDER} needs, and it costs nothing for the entities that carry
 * nothing.
 *
 * <p><b>Its real boundary is "hosts whose renderer extends {@code LivingEntityRenderer}"</b>, which
 * is not the same as "living entities" and is the tempting way to get it wrong. An Ender Dragon is a
 * {@code LivingEntity} drawn by a plain {@code EntityRenderer}, so it fires no event. Mount on one
 * of those and the tree is built, ticked, and never drawn. {@code StudioEntity} was in that position
 * until its own renderer started calling {@link #drawMounts} — which is why that method is public,
 * and it is the same code either way. Covering the rest takes a mixin on the render dispatcher,
 * which would also supply the cancellable point {@code HIDE_HOST_RENDER} needs there.
 *
 * <p>The trees themselves are neither created nor freed here — that happens on the entity tick
 * ({@code ESEntityInstances}), so a mount added to something nobody is looking at still builds and
 * still runs. What does stay on the frame is <b>pose evaluation</b> (doc 16 §3.2), which is why
 * {@code PrefabAnimators.updateSubtree} is called from in here: an entity off screen keeps its tree,
 * its components and its movement, but not a moving playhead.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESMountRenderer {

    private ESMountRenderer() {
    }

    /**
     * Cancelled before the vanilla model when any mount asks for the host to be hidden.
     *
     * <p><b>Any</b> mount, deliberately: hiding the host is an effect on the <i>entity</i>, and one
     * prefab that wants to be the body is not overruled by another that only wants to hang off it.
     *
     * <p>Cancelling takes the entity's whole layer stack with it — name tag, armour, held items,
     * the red damage flash — which is why it is opt-in per mount rather than implied by carrying
     * anything at all.
     *
     * <p>⚠️ <b>Only when that mount's tree actually built.</b> A prefab this client does not have
     * resolves to nothing, and hiding the host for it would turn a missing asset into an invisible
     * entity — the same event with none of the evidence. Showing the vanilla model instead is the
     * degradation {@code es_mp_missing_prefab} pins.
     */
    @SubscribeEvent
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return;
        }
        for (ESMount mount : studio.esMounts()) {
            if (mount.hidesHostRender() && studio.esInstance(mount.id()) != null) {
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
     * Draws every prefab attached to an entity — including the one that <b>is</b> the entity
     * ({@link ESMount#BODY}).
     *
     * <p>Public because {@code StudioEntity} is not a {@code LivingEntity}, so the
     * {@code RenderLivingEvent} hooks above never fire for it and its own renderer has to call this.
     * One path either way: a prefab hanging off a pig and a prefab that is a boss are drawn by the
     * same code, which is the point.
     */
    public static void drawMounts(IESEntity studio, PoseStack poseStack,
                                  net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                  int packedLight, float partialTicks) {
        drawMounts(studio, poseStack, bufferSource, packedLight, partialTicks, false);
    }

    /**
     * @param allowInstancing true only in the world pass. The batcher is flushed once a frame at
     *                        AFTER_ENTITIES, and the living-entity hooks also fire outside that pass
     *                        — the inventory doll most obviously — where a queued instance is never
     *                        flushed and is then drawn on the next world flush against the GUI's
     *                        matrix. An {@code EntityRenderer} is only ever the world pass, and it
     *                        is where the instancing that makes 1510 entities one draw call lives.
     */
    public static void drawMounts(IESEntity studio, PoseStack poseStack,
                                  net.minecraft.client.renderer.MultiBufferSource bufferSource,
                                  int packedLight, float partialTicks, boolean allowInstancing) {
        ESEntityInstances.Handle handle = ESEntityInstances.handle(studio.esSelf());
        if (handle == null || handle.isEmpty()) {
            return;
        }
        Entity entity = studio.esSelf();
        // one per call rather than one per mount: an entity wearing four prefabs faces one way
        Quaternionf orientation = new Quaternionf();
        for (ESMount mount : studio.esMounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            // A hidden mount is skipped here and nowhere else: it keeps its tree, its components and
            // its control over the host, and only stops being drawn. ⚠️ Its playheads stop with it —
            // pose evaluation rides on the draw (doc 16 §3.2), exactly as it does for an entity that
            // walked off screen.
            if (instance == null || mount.hidesSelfRender()) {
                continue;
            }
            poseStack.pushPose();
            // The whole orientation, not just the yaw — a body that banks has to be drawn banked,
            // and there is no field on a Minecraft entity to read that from, which is why the answer
            // comes from the entity's mover when it has one (IESEntity.esOrientation) and falls back
            // to the vanilla body angle when it does not.
            //
            // BODY, not look: a living entity's head turns freely while its body follows at a
            // limited rate, so reading yRot made a mount swing a full quarter turn while the host it
            // hangs on barely moved. LivingEntityRenderer uses yBodyRot for the same reason.
            //
            // The extra half turn is the MODEL's convention rather than the orientation's: Minecraft
            // models face −Z, so a body facing yaw is drawn at 180 − yaw. Applied after the
            // orientation, in model space, exactly where LivingEntityRenderer.setupRotations puts it.
            poseStack.mulPose(studio.esOrientation(partialTicks, orientation));
            poseStack.mulPose(Axis.YP.rotationDegrees(180f));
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
            com.lowdragmc.entitystudio.client.prefab.PrefabAnimators.updateSubtree(instance.root(), partialTicks);
            // allowInstancing=false: the batcher is flushed once a frame at AFTER_ENTITIES, and this
            // hook also fires outside that pass — the inventory doll, most obviously. An instance
            // queued there is never flushed by the GUI, then gets drawn on the next frame's world
            // flush against the world camera using the GUI's 30x mirrored matrix. The editor's
            // preview passes false for exactly this reason.
            PrefabRenderWalk.render(instance.root(),
                    new PrefabRenderContext(poseStack, bufferSource, packedLight, allowInstancing));
            handle.noteDrawn();
            poseStack.popPose();
        }
    }
}
