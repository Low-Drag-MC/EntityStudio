package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.animation.ESScreenProjection;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * <b>The one thing about the view that the animation runtime needs: how big things are on it.</b>
 *
 * <p>The scale factor comes from the world's projection matrix, and the only place that is honestly
 * available is inside the level render. So it is captured there — once a frame, at whichever stage
 * runs first — and the per-entity arithmetic happens at draw time, where the camera is set up and
 * the entity is in hand.
 *
 * <p>⚠️ <b>Not read from {@code RenderSystem.getProjectionMatrix()} at the point of use.</b> The
 * entity render hooks also fire for the inventory doll, under the GUI's orthographic matrix — which
 * would measure a character filling the screen as a distant one and animate the player's own doll at
 * a third rate. Capturing during the level render means the value is always a world projection.
 *
 * <p>Being one frame stale is harmless and is the reason this is a capture rather than a lookup: the
 * scale only moves when the field of view or the window does, and a frame of lag in a tier boundary
 * is invisible where a frame of lag in the camera <i>position</i> would not be.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESViewMetrics {

    /** Unreal's {@code ScreenMultiple}; 0 until the first level render, which reads as "unmeasured". */
    private static float screenMultiple;
    /** Which frame the value above was captured on, so the first stage of a frame is the one that wins. */
    private static int capturedFrame = -1;

    private ESViewMetrics() {}

    /**
     * The last measured world projection scale, or 0 before the first level render.
     *
     * <p>⚠️ <b>The only honest reading of the world's field of view from outside the render.</b>
     * {@code GameRenderer.getFov} is private and {@code RenderSystem.getProjectionMatrix()} is
     * whatever was set last, which after a frame is the GUI's. {@code CameraScenario} asserts on the
     * ratio of two of these, which is independent of the window's aspect ratio because both terms
     * scale with {@code 1 / tan(fov/2)} alike.
     */
    public static float screenMultiple() {
        return screenMultiple;
    }

    /**
     * Captured on the first stage of each frame rather than on a named one.
     *
     * <p>Stage order is not something to depend on: it differs between versions, and a shader mod may
     * skip stages entirely. Taking whichever comes first means the value is from this frame when the
     * level renders before the entities and from the previous frame otherwise — and both are fine.
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (capturedFrame == ESFrameDriver.frame()) {
            return;
        }
        capturedFrame = ESFrameDriver.frame();
        Matrix4f projection = event.getProjectionMatrix();
        if (projection != null) {
            screenMultiple = ESScreenProjection.screenMultiple(projection.m00(), projection.m11());
        }
    }

    /**
     * How big {@code entity} is on screen right now, as a squared screen radius.
     *
     * <p>The sphere radius is <b>half the entity's standing height</b>, because that is what the
     * prefab is drawn at: {@code ESMountRenderer} scales every tree by {@code hostHeight / unitHeight},
     * so whatever the asset was authored at, what a player sees is an entity-sized thing. Which also
     * means this needs no new data on the asset — a bounding sphere per prefab would be more precise
     * and would have to be imported, saved and kept correct.
     *
     * <p>{@code getDimensions(STANDING)} rather than {@code getBbHeight()}, for the same reason the
     * renderer uses it: the latter is whatever pose the entity is in, so a crouching player would
     * measure as 83% of themselves and a sleeping one as 11%.
     */
    public static float screenRadiusSquaredOf(Entity entity) {
        float multiple = screenMultiple;
        if (multiple <= 0f) {
            return 0f;
        }
        float height = entity instanceof LivingEntity living
                ? living.getDimensions(Pose.STANDING).height()
                : entity.getBbHeight();
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var eye = camera.getPosition();
        // the middle of the entity, not its feet: measuring from the feet of something tall standing
        // next to the camera makes it a quarter of the size it looks
        return ESScreenProjection.radiusSquared(
                entity.getX() - eye.x,
                entity.getY() + height * 0.5 - eye.y,
                entity.getZ() - eye.z,
                height * 0.5f,
                multiple);
    }
}
