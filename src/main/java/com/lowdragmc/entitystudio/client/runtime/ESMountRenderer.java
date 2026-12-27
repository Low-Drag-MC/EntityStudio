package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.mixin.client.EntityRendererInvoker;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaternionf;

/**
 * Draws whatever an entity is carrying, on top of (or instead of) its own model.
 *
 * <p>A {@code LivingEntityRenderer} fires {@code RenderLivingEvent}, inside its own turns. Any other renderer (a boat's,
 * an item's, the Ender Dragon's) fires nothing and is wrapped by {@code EntityRenderDispatcherMixin}; our own bodies'
 * ({@link StudioEntityRenderer}) calls {@link #drawMounts}.
 *
 * <p>The trees are neither created nor freed here (the entity tick does that, {@code ESEntityTicker}), and poses are
 * not evaluated here: that is {@code ESFrameDriver}'s, once per frame. What is left is
 * {@link ESEntityRuntime#noteDrawn(float)} — "was anyone looking", and "how big was it", which the update rate is
 * chosen from — and a catch-up for the entity about to be drawn: on the frame something comes into view the driver ran
 * it unseen, and the catch-up runs what that skipped before it is drawn.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESMountRenderer {

    private ESMountRenderer() {}

    /**
     * Cancelled before the vanilla model when any mount asks for the host to be hidden.
     *
     * <p>Any mount, deliberately: hiding the host is an effect on the entity, and one prefab that wants to be the body
     * is not overruled by another that only wants to hang off it. Unless it is a default one another body replaces
     * ({@link ESMounts#isReplaced}).
     *
     * <p>Cancelling takes the entity's whole layer stack with it — armour, held items, the red damage flash — which is
     * why it is opt-in per mount rather than implied by carrying anything at all. The name tag is drawn back
     * ({@link #drawNameTag}): it is not part of how a body looks, and a player without one is a stranger.
     *
     * <p>Only when that mount's tree actually built. A prefab this client does not have resolves to nothing, and
     * hiding the host for it would turn a missing asset into an invisible entity with none of the evidence. Showing
     * the vanilla model instead is the degradation {@code es_mp_missing_prefab} pins.
     *
     * <p>Or is still to be built, for one that has just come in ({@link #isAwaitingFirstTick}).
     */
    @SubscribeEvent
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        if (drawInstead(
                event.getRenderer(),
                event.getEntity(),
                event.getPartialTick(),
                event.getPoseStack(),
                event.getMultiBufferSource(),
                event.getPackedLight())) {
            event.setCanceled(true);
        }
    }

    /** Whether nothing says when this renderer draws, so that its draw has to be wrapped. */
    public static boolean isPlain(EntityRenderer<?> renderer) {
        return !(renderer instanceof LivingEntityRenderer) && !(renderer instanceof StudioEntityRenderer);
    }

    /** Draws the mounts that take the place of the host's own model; false when there are none and it is to be drawn. */
    public static boolean drawInstead(
            EntityRenderer<?> renderer,
            Entity entity,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return false;
        }
        boolean replaced = false;
        ESMounts mounts = ESMounts.of(entity);
        for (ESMount mount : mounts.mounts()) {
            if (mounts.hidesHostRender(mount)
                    && (studio.esInstance(mount.id()) != null || isAwaitingFirstTick(entity, mounts))) {
                replaced = true;
                break;
            }
        }
        // The body looked out of (doc 67): only what it shows from inside, and never the vanilla model, which would be
        // the inside of its own head. Past its distance only its never-distance-culled renderers are drawn, not its own
        // model (bNeverDistanceCull)
        boolean unseen = FirstPersonBody.passFor(entity).isFirstPerson() || RenderBounds.drawnBeyondReach(entity);
        if (!unseen && !replaced) {
            return false;
        }
        drawInsteadOfModel(renderer, studio, replaced, partialTicks, poseStack, bufferSource, packedLight);
        if (!unseen) {
            drawNameTag(renderer, entity, partialTicks, poseStack, bufferSource, packedLight);
        }
        return true;
    }

    /**
     * Whether {@code entity} came in since the last tick and its trees are built in the next: nothing is drawn of it
     * till then, rather than the mob it is not. One in no level (in a spawner's cage) is never ticked, so it is drawn.
     */
    private static boolean isAwaitingFirstTick(Entity entity, ESMounts mounts) {
        if (entity.tickCount > 0 || !entity.isAddedToLevel()) {
            return false;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        return runtime == null || runtime.waitsToBeBuilt(mounts);
    }

    /**
     * The mounts, where the vanilla model would have been. A prefab that replaces the body is drawn less the renderer's
     * own offset: that offset belongs to the vanilla model (a crouching player's renderer sinks it 0.125 because its
     * crouch bends no knees), and a body posing itself sunk as well would put its feet into the floor (doc 71 §11).
     * Mounts worn over the vanilla body keep it, as they do where that body is drawn ({@link #onRenderPost}).
     */
    private static void drawInsteadOfModel(
            EntityRenderer<?> renderer,
            IESEntity studio,
            boolean replaced,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        poseStack.pushPose();
        if (replaced) {
            @SuppressWarnings("unchecked")
            var any = (EntityRenderer<Entity>) renderer;
            Vec3 offset = any.getRenderOffset(studio.esSelf(), partialTicks);
            poseStack.translate(-offset.x, -offset.y, -offset.z);
        }
        drawMounts(studio, poseStack, bufferSource, packedLight, partialTicks);
        poseStack.popPose();
    }

    /**
     * The name tag {@code EntityRenderer.render} would have drawn, which cancelling the vanilla model skips with it:
     * the same event and the same test, so a mod that hides or rewrites name tags sees this one too (doc 71 §11).
     */
    private static void drawNameTag(
            EntityRenderer<?> of,
            Entity entity,
            float partialTicks,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight) {
        var renderer = (EntityRendererInvoker) (Object) of;
        var nameTag = new RenderNameTagEvent(
                entity, entity.getDisplayName(), of, poseStack, bufferSource, packedLight, partialTicks);
        NeoForge.EVENT_BUS.post(nameTag);
        if (nameTag.canRender().isTrue()
                || nameTag.canRender().isDefault() && renderer.entitystudio$shouldShowName(entity)) {
            renderer.entitystudio$renderNameTag(
                    entity, nameTag.getContent(), poseStack, bufferSource, packedLight, partialTicks);
        }
    }

    /** {@link #onRenderPost} for a renderer that fires no event ({@link #isPlain}). */
    public static void drawOnTop(
            Entity entity, float partialTicks, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        if (entity instanceof IESEntity studio && studio.hasESContent()) {
            drawMounts(studio, poseStack, bufferSource, packedLight, partialTicks);
        }
    }

    /**
     * The additive case: the entity drew itself, and its mounts go on top.
     *
     * <p>No check for a replacing mount is needed: {@code LivingEntityRenderer.render} returns the moment {@code Pre}
     * is cancelled, so this never runs for a host that took that branch.
     */
    @SubscribeEvent
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return;
        }
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        VanillaHitReactions.applyTo(event.getEntity(), poseStack);
        drawMounts(studio, poseStack, event.getMultiBufferSource(), event.getPackedLight(), event.getPartialTick());
        poseStack.popPose();
    }

    /**
     * Draws every prefab attached to an entity, including the one that is the entity ({@link ESMount#BODY}).
     *
     * <p>One path for all: a prefab hanging off a pig and a prefab that is a boss are drawn by the same code.
     */
    public static void drawMounts(
            IESEntity studio,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            float partialTicks) {
        drawMounts(studio, poseStack, bufferSource, packedLight, partialTicks, false);
    }

    /**
     * @param allowInstancing true only in the world pass. The batcher is flushed once a frame at
     *                        AFTER_ENTITIES, and the living-entity hooks also fire outside that pass
     *                        — the inventory doll most obviously — where a queued instance is never
     *                        flushed and is then drawn on the next frame's world flush against the
     *                        world camera with the GUI's 30x mirrored matrix. An {@code EntityRenderer}
     *                        is the world pass, and it is where the instancing that makes 1510
     *                        entities one draw call lives. (The editor's viewport batches too: it
     *                        flushes what it queued itself.)
     */
    public static void drawMounts(
            IESEntity studio,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            float partialTicks,
            boolean allowInstancing) {
        ESEntityRuntime handle = ESEntityRuntime.of(studio.esSelf());
        if (handle == null || handle.isEmpty()) {
            return;
        }
        // First, before the catch-up below touches a tree and before anything reads a pose. The
        // frame pass starts its workers and walks away, so this is where the frame finally waits for
        // them — normally a null check, because the terrain drawn in between took longer than they did.
        ESAnimParallel.await();
        // A catch-up, not a driver. The frame pass ran before this frame with "seen" from the last
        // 200 ms, so whatever is coming into view now had its WHEN_DRAWN components skipped: drawn
        // as is, it would show the pose it froze at, or the bind pose if never drawn. This runs just
        // those, inline (the await above joined the workers), once per frame. Normally it does
        // nothing, because the driver already advanced this frame seen. Only when a mount will be
        // drawn: an entity whose every mount is hidden is never noted drawn, so it would otherwise
        // be caught up every frame, outside the update rate.
        Entity entity = studio.esSelf();
        if (drawsAnyMount(studio, handle)
                && handle.updateFrame(ESFrameDriver.frame(), ESFrameDriver.deltaFor(entity), true) > 0) {
            // culled before this ran: what the culling found still may have moved since (doc 79 §6.12)
            for (ESMount mount : studio.esMounts()) {
                PrefabInstance instance = handle.instance(mount.id());
                if (instance != null) {
                    RenderBounds.unsettle(instance);
                }
            }
        }
        // How big this is on screen, for the next frame's update rate. Measured here rather than in
        // the driver because here the camera is set up and the entity is in hand — see ESViewMetrics.
        float screenRadiusSquared = ESViewMetrics.screenRadiusSquaredOf(entity);
        // one per call rather than one per mount: an entity wearing four prefabs faces one way
        Quaternionf orientation = new Quaternionf();
        // third person, or the body looked out of, in the level or in the hands' pass (doc 67): the renderers' own
        // settings say which of them that draws
        PerspectivePass pass = FirstPersonBody.passFor(entity);
        // in the world a renderer out of view or out of its draw distances is skipped, in a shader pack's shadow pass
        // one whose shadow cannot fall in view or out of its draw distances — the same world, seen from the sun. Not
        // in the hands' pass: it is drawn at a field of view of its own, which the level's frustum says nothing about,
        // and it is only one body.
        RenderBounds.Cull cull = pass == PerspectivePass.FIRST_PERSON_LAYER
                ? null
                : RenderBounds.cullFor(entity, IrisCompat.isShadowPass());
        if (cull != null && VanillaHitReactions.isTilted(entity)) {
            // measured where it would be on a body that stands
            cull = new RenderBounds.Cull(null, cull.beyondReach());
        }
        ESMounts mounts = ESMounts.of(entity);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            // A hidden mount is skipped here and nowhere else: it keeps its tree, its components and
            // its control over the host, and only stops being drawn. Its playhead keeps moving,
            // unlike an entity that walked off screen: "was anyone looking" is answered per entity
            // (noteDrawn below), and a hidden mount belongs to an entity that is being drawn.
            if (instance == null || !mounts.draws(mount)) {
                continue;
            }
            poseStack.pushPose();
            // The whole orientation, not just the yaw: a body that banks has to be drawn banked, and
            // no field on a Minecraft entity holds that, so the answer comes from the mover that is
            // driving the entity (IESEntity.esOrientation), falling back to the vanilla body angle
            // when nothing is. Driving, not merely present: a mover on a mount without CONTROL only
            // watches, and its yaw follows where it is going rather than where the host faces, so
            // anything worn additively used to swim against the body.
            //
            // Body, not look: a living entity's head turns freely while its body follows at a
            // limited rate, so reading yRot made a mount swing a quarter turn while the host barely
            // moved. LivingEntityRenderer uses yBodyRot for the same reason.
            //
            // The extra half turn is the model's convention rather than the orientation's: Minecraft
            // models face −Z, so a body facing yaw is drawn at 180 − yaw. Applied after the
            // orientation, in model space, where LivingEntityRenderer.setupRotations puts it.
            //
            // The local orientation, the angles against the body's own up (doc 43). A body whose up
            // is not the world's has already been turned into its frame by the time anything draws
            // it (EntityRenderDispatcherMixin), vanilla model and all; the world orientation here
            // would turn it twice. A doll in a screen is drawn outside that frame, and upright.
            poseStack.mulPose(studio.esLocalOrientation(partialTicks, orientation));
            // The half turn and the scale below are shared with PrefabInstance.toHostSpace, which is
            // how the camera layer finds where a mounted object ended up without drawing it: the
            // scale as a method, the half turn as a constant (see MODEL_HALF_TURN for why).
            poseStack.mulPose(Axis.YP.rotationDegrees(PrefabInstance.MODEL_HALF_TURN));
            //
            // poseStack.scale rather than folding it into a matrix: it deliberately leaves the
            // normal matrix alone for a uniform positive scale, and multiplying one in would light
            // every mounted mesh differently.
            float scale = instance.hostScale();
            if (scale != 1f) {
                poseStack.scale(scale, scale, scale);
            }
            // allowInstancing: see the @param above
            PrefabRenderWalk.render(
                    instance.root(),
                    new PrefabRenderContext(
                            poseStack,
                            bufferSource,
                            packedLight,
                            // the hands' pass is past the batcher's flush, as the doll is (see the @param above)
                            allowInstancing && pass != PerspectivePass.FIRST_PERSON_LAYER,
                            null,
                            cull,
                            pass));
            handle.noteDrawn(screenRadiusSquared);
            poseStack.popPose();
        }
    }

    /** Whether the loop above draws any mount — the same test it skips a mount by. */
    private static boolean drawsAnyMount(IESEntity studio, ESEntityRuntime handle) {
        ESMounts mounts = ESMounts.of(studio.esSelf());
        for (ESMount mount : mounts.mounts()) {
            if (handle.instance(mount.id()) != null && mounts.draws(mount)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether any mount the loop above would draw has a renderer set to be drawn in {@code pass}, hidden or not: what
     * decides whether the body looked out of is drawn in first person at all ({@link FirstPersonBody}). Most bodies
     * show nothing from inside, and they cost this walk and no more.
     */
    public static boolean drawsAnyIn(IESEntity studio, PerspectivePass pass) {
        ESEntityRuntime handle = ESEntityRuntime.of(studio.esSelf());
        if (handle == null || handle.isEmpty()) {
            return false;
        }
        ESMounts mounts = ESMounts.of(studio.esSelf());
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance != null && mounts.draws(mount) && PrefabRenderWalk.anyIn(instance.root(), pass)) {
                return true;
            }
        }
        return false;
    }
}
