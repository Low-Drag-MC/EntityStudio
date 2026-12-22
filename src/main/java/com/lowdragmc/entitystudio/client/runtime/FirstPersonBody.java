package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.mixin.client.EntityRenderDispatcherAccessor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.VanillaHands;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;

/**
 * The body the player looks out of, in first person (doc 67 §6.3–§6.4). Minecraft draws none of it; this draws what
 * its prefab asks to be seen from inside, in the two places that can be:
 *
 * <ul>
 *   <li>in the level, by letting Minecraft draw that one entity after all ({@code LevelRendererMixin}) — the ordinary
 *       entity path, so a shader pack draws it with its entity programs like any other body;
 *   <li>in the pass Minecraft draws its hands in, by drawing the entity there through the dispatcher
 *       ({@link #drawLayer}), so it is placed exactly as the level would place it, then seen at the hands' projection
 *       over their cleared depth.
 * </ul>
 *
 * <p>Which renderers each pass draws is the renderers' own setting ({@link PerspectivePass}); everything here decides only
 * which pass an entity is being drawn in ({@link #passFor}). And what Minecraft still draws of its own hands is the
 * camera's ({@link VanillaHands}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class FirstPersonBody {

    private FirstPersonBody() {}

    /** Set while {@link #drawLayer} has the dispatcher draw the body into the hands' pass. */
    private static boolean drawingLayer;

    /** The body looked out of: what the camera is on, in first person; null in third person. */
    @Nullable
    private static Entity lookedOutOf() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.options.getCameraType().isFirstPerson() ? minecraft.getCameraEntity() : null;
    }

    /**
     * Whether {@code entity} is seen from inside: it is what the camera is on, in first person, and awake. Asleep,
     * Minecraft draws the body it looks out of as anybody's ({@code LevelRenderer}'s third clause), and so do we.
     */
    public static boolean isLookedOutOf(@Nullable Entity entity) {
        return entity != null
                && entity == lookedOutOf()
                && !(entity instanceof LivingEntity living && living.isSleeping());
    }

    /**
     * The pass {@code entity} is being drawn in right now. First-person only for the body looked out of: in the hands'
     * pass while {@link #drawLayer} draws it, and in the level's own entity pass — not a shader pack's shadow pass,
     * which shows the body as everybody else sees it, nor a doll in a screen, which turns the dispatcher's shadows off
     * around its draw.
     */
    public static PerspectivePass passFor(Entity entity) {
        if (!isLookedOutOf(entity)) {
            return PerspectivePass.THIRD_PERSON;
        }
        if (drawingLayer) {
            return PerspectivePass.FIRST_PERSON_LAYER;
        }
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        boolean inLevel = ((EntityRenderDispatcherAccessor) dispatcher).entitystudio$shouldRenderShadow();
        return inLevel && !IrisCompat.isShadowPass()
                ? PerspectivePass.FIRST_PERSON_WORLD
                : PerspectivePass.THIRD_PERSON;
    }

    /**
     * Whether Minecraft should draw the body looked out of into the level this frame: only when something on it is set
     * to be drawn in the world in first person. Asked by {@code LevelRendererMixin}, which only reaches it for the
     * camera's own entity.
     */
    public static boolean drawsInLevel() {
        return lookedOutOf() instanceof IESEntity studio
                && studio.hasESContent()
                && ESMountRenderer.drawsAnyIn(studio, PerspectivePass.FIRST_PERSON_WORLD);
    }

    /**
     * Draws the body looked out of into the hands' pass, if anything on it is set to be drawn there. Called at the top
     * of {@code ItemInHandRenderer.renderHandsWithItems}, so after Minecraft has decided to draw hands at all (first
     * person, the HUD up, not sleeping or spectating) and before its own. Once a frame: not when Iris calls it again
     * for a see-through block in a hand.
     *
     * @param handStack the hands' pose stack: the view's space with the view bob on it
     */
    public static void drawLayer(PoseStack handStack, MultiBufferSource.BufferSource buffers, float partialTicks) {
        if (IrisCompat.drawsHandsAgain()) {
            return;
        }
        Entity body = lookedOutOf();
        if (!(body instanceof IESEntity studio)
                || !studio.hasESContent()
                || !ESMountRenderer.drawsAnyIn(studio, PerspectivePass.FIRST_PERSON_LAYER)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = minecraft.gameRenderer.getMainCamera();
        EntityRenderDispatcher dispatcher = minecraft.getEntityRenderDispatcher();
        Vec3 eye = camera.getPosition();
        // where LevelRenderer.renderEntity puts an entity, relative to the camera
        double x = Mth.lerp(partialTicks, body.xOld, body.getX()) - eye.x;
        double y = Mth.lerp(partialTicks, body.yOld, body.getY()) - eye.y;
        double z = Mth.lerp(partialTicks, body.zOld, body.getZ()) - eye.z;
        float yaw = Mth.lerp(partialTicks, body.yRotO, body.getYRot());
        handStack.pushPose();
        // The hands' stack holds the view's space: the model-view matrix of their pass is the camera's rotation, and
        // the stack starts with its inverse, so the level's space is the camera's rotation away. The view bob the
        // level was drawn with is on the stack already, so the body bobs with the level it stands in.
        handStack.mulPose(camera.rotation().conjugate(new Quaternionf()));
        drawingLayer = true;
        try {
            dispatcher.render(
                    body,
                    x,
                    y,
                    z,
                    yaw,
                    partialTicks,
                    handStack,
                    buffers,
                    dispatcher.getPackedLightCoords(body, partialTicks));
        } finally {
            drawingLayer = false;
            handStack.popPose();
        }
        // Minecraft's hands and items come next and go over the body, as they go over everything: they are placed on
        // the screen, not in the body's hands, and its chest is nearer the eyes than they are.
        // Not under a shader pack: Iris draws the hands halfway through the level, into the level's own depth
        // (squeezed toward the eye rather than cleared), so a clear there would take the depth of everything drawn
        if (vanillaHands() != VanillaHands.NONE && !IrisCompat.isUsingShaderPack()) {
            buffers.endBatch();
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        }
    }

    // ---- Minecraft's own hands ----

    /** None at all: the body draws what is seen of its hands. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (vanillaHands() == VanillaHands.NONE) {
            event.setCanceled(true);
        }
    }

    /** The items, without Minecraft's arm: the empty hand, and the arms that hold a map. */
    @SubscribeEvent
    public static void onRenderArm(RenderArmEvent event) {
        if (vanillaHands() != VanillaHands.HANDS_AND_ITEMS) {
            event.setCanceled(true);
        }
    }

    /** What the camera the frame was placed from says; Minecraft's whole with none of ours. */
    private static VanillaHands vanillaHands() {
        CameraComponent camera = ESCameraDriver.placedCamera();
        return camera == null ? VanillaHands.HANDS_AND_ITEMS : camera.vanillaHands;
    }
}
