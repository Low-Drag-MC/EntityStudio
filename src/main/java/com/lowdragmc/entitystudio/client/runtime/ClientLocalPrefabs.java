package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * <b>The client's two passes over the prefabs standing in its level by themselves</b> ({@link LocalPrefabs}):
 * each one's frame, and drawing it where it stands. Making, ticking and taking them down is the level's, on
 * either side.
 *
 * <p>Each is drawn the way a mounted tree is — its place and turn, then the models' half turn
 * ({@link PrefabInstance#MODEL_HALF_TURN}) — so a prefab looks the same standing here as worn by a body.
 */
public final class ClientLocalPrefabs {

    private ClientLocalPrefabs() {
    }

    /** A frame: each tree's frame pass — its worker halves inline, as an editor's document runs them — and its end. */
    public static void frame(float deltaSeconds) {
        for (PrefabInstance instance : List.copyOf(LocalPrefabs.in(Minecraft.getInstance().level))) {
            if (!instance.isDestroyed()) {
                instance.updateFrame(deltaSeconds, true);
                instance.afterFrame(deltaSeconds);
            }
        }
    }

    /**
     * The level pass: each tree of this level drawn where it stands. Before the entity pass's queue is flushed,
     * so what it draws is batched and deformed with the rest of the frame.
     */
    public static void render(PoseStack poseStack, MultiBufferSource bufferSource, Vec3 camera) {
        Level level = Minecraft.getInstance().level;
        for (PrefabInstance instance : LocalPrefabs.in(level)) {
            if (instance.isDestroyed()) {
                continue;
            }
            Vec3 at = instance.placedPosition();
            poseStack.pushPose();
            poseStack.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
            poseStack.mulPose(instance.placedRotation());
            poseStack.mulPose(Axis.YP.rotationDegrees(PrefabInstance.MODEL_HALF_TURN));
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(at));
            PrefabRenderWalk.render(instance.root(), new PrefabRenderContext(poseStack, bufferSource, light, true));
            poseStack.popPose();
        }
    }

    /** How many stand in the client's level now — the leak reading. */
    public static int live() {
        return LocalPrefabs.in(Minecraft.getInstance().level).size();
    }
}
