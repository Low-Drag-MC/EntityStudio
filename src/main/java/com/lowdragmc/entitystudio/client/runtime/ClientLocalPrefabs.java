package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The client's two passes over the prefabs standing in its level by themselves ({@link LocalPrefabs}): each one's
 * frame, and drawing it where it stands. Making, ticking and taking them down is the level's, on either side.
 *
 * <p>Each is drawn the way a mounted tree is — its place and turn, then the models' half turn
 * ({@link PrefabInstance#MODEL_HALF_TURN}) — so a prefab looks the same standing here as worn by a body.
 */
public final class ClientLocalPrefabs {

    private ClientLocalPrefabs() {}

    /**
     * A frame: each tree's frame pass — its worker halves inline, as an editor's document runs them — and its end.
     * First, how big each is on screen, as an entity's update rate measures one: a placed tree has no entity, and what
     * runs after its pose (a cloth's size threshold) goes by it all the same.
     */
    public static void frame(float deltaSeconds) {
        for (PrefabInstance instance : List.copyOf(LocalPrefabs.in(Minecraft.getInstance().level))) {
            if (!instance.isDestroyed()) {
                instance.setPlacedSizeBracket(sizeBracket(instance));
                instance.updateFrame(deltaSeconds, true);
                instance.afterFrame(deltaSeconds);
            }
        }
    }

    /** A sphere half its height round the middle of where it stands (a block tall when it never said). */
    private static int sizeBracket(PrefabInstance instance) {
        float height = instance.unitHeight() > 1e-3f ? instance.unitHeight() : 1f;
        Vec3 at = instance.placedPosition();
        float measured = ESViewMetrics.screenRadiusSquaredAt(at.x, at.y + height * 0.5, at.z, height * 0.5f);
        // not measured yet (the frame's projection comes with its first stage): taken as close, as an entity's first is
        return measured > 0f ? instance.updateRate().bracketOf(measured) : 0;
    }

    /**
     * The level pass: each tree of this level drawn where it stands, culled as a prop is
     * ({@link RenderBounds#cullPlaced}). Before the entity pass's queue is flushed, so what it draws is batched and
     * deformed with the rest of the frame.
     */
    public static void render(
            PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera, @Nullable Frustum frustum) {
        watchShadowPass();
        draw(poseStack, bufferSource, camera, frustum);
    }

    /**
     * A shader pack's shadow pass, from Iris's own ({@code ShadowRendererMixin}): the trees drawn again from the sun,
     * as the entities were just before, when the pack draws entities into its shadow map at all — culled by the
     * frustum it culls them by, and each renderer's Cast Shadow heard as on a body. Iris fires no event a mod can draw
     * in there; it calls its one compatibility (Immersive Engineering's) by name from the same place.
     *
     * @param modelView the shadow's view, as the entities are handed it
     * @param camera    where the entities are drawn from in that view
     */
    public static void renderShadow(PoseStack modelView, MultiBufferSource bufferSource, Vec3 camera, Frustum frustum) {
        shadowFrame = ESFrameDriver.frame();
        if (IrisCompat.shadowRendersEntities()) {
            draw(modelView, bufferSource, camera, frustum);
        }
    }

    /** Frames on end a shadow pass ran with trees standing and never reached them, before it is said. */
    private static final int SHADOWLESS_FRAMES = 120;

    /** The frame {@link #renderShadow} last ran in. */
    private static int shadowFrame = Integer.MIN_VALUE;

    private static int shadowlessFrames;

    /**
     * Says once, as what the pack is not given (the degradations), when a pack's shadow pass drew its entities and the
     * trees were not with them: Iris changed where they are drawn from, and its hook was let go without failing the
     * game. A pass cut short before the entities (a shadow distance of 0) is not that.
     */
    private static void watchShadowPass() {
        if (shadowFrame == ESFrameDriver.frame()
                || !RenderBounds.shadowPassReachedEntities()
                || LocalPrefabs.in(Minecraft.getInstance().level).isEmpty()) {
            shadowlessFrames = 0;
        } else if (++shadowlessFrames == SHADOWLESS_FRAMES) {
            IrisCompat.degrade(
                    "placed_prefab_shadows",
                    "prefabs standing in the level with no entity cast no shadow: Iris's shadow pass never reached "
                            + "ShadowRendererMixin (did its renderShadows change?)");
        }
    }

    private static void draw(
            PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera, @Nullable Frustum frustum) {
        Level level = Minecraft.getInstance().level;
        for (PrefabInstance instance : LocalPrefabs.in(level)) {
            if (instance.isDestroyed()) {
                continue;
            }
            RenderBounds.Cull cull = RenderBounds.cullPlaced(instance, frustum, camera);
            if (cull == null) {
                continue;
            }
            Vec3 at = instance.placedPosition();
            poseStack.pushPose();
            poseStack.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
            poseStack.mulPose(instance.placedRotation());
            poseStack.mulPose(Axis.YP.rotationDegrees(PrefabInstance.MODEL_HALF_TURN));
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(at));
            PrefabRenderWalk.render(
                    instance.root(),
                    new PrefabRenderContext(
                            poseStack, bufferSource, light, true, null, cull, PerspectivePass.THIRD_PERSON));
            poseStack.popPose();
        }
    }

    /** How many stand in the client's level now — the leak reading. */
    public static int live() {
        return LocalPrefabs.in(Minecraft.getInstance().level).size();
    }
}
