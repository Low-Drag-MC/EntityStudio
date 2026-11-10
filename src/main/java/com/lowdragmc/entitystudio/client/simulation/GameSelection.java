package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Optional;

/**
 * What the Game view's Select picks and how it shows it (doc 63 §11.8): a ray from the camera of the frame last drawn,
 * through a point of the picture, to the first body the debugger can show — as a click in Unreal's ejected viewport
 * selects — and a box round the body selected in the on-screen editor's Runtime pane, drawn into the world.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class GameSelection {

    private static final Matrix4f INVERSE_VIEW_PROJECTION = new Matrix4f();
    private static Vec3 cameraAt = Vec3.ZERO;
    private static boolean seen;

    private GameSelection() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        // the game's own camera: not a shader pack's shadow pass, nor a preview drawn to a target of its own
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || event.getCamera() != minecraft.gameRenderer.getMainCamera()) {
            return;
        }
        INVERSE_VIEW_PROJECTION.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        cameraAt = event.getCamera().getPosition();
        seen = true;
        ESEditor editor = ESEditor.current();
        Entity selected = editor == null ? null : editor.runtime.selectedEntity();
        if (selected != null) {
            box(event, minecraft.renderBuffers().bufferSource(), selected);
        }
    }

    /** Unreal's selection colour. */
    private static void box(RenderLevelStageEvent event, MultiBufferSource.BufferSource buffers, Entity entity) {
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 at = entity.getPosition(partialTick).subtract(entity.position());
        AABB box = entity.getBoundingBox().move(at).move(cameraAt.reverse());
        // vanilla's own pending lines go out first, as they would have without us
        buffers.endBatch(RenderType.lines());
        LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(RenderType.lines()), box,
                1f, 0.6f, 0.1f, 1f);
        buffers.endBatch(RenderType.lines());
    }

    /**
     * The body at a point of the picture, {@code u} and {@code v} each 0..1 from its top left: the nearest whose box
     * the ray meets before a block does. Null for none, or before anything was drawn.
     */
    @Nullable
    public static Entity at(double u, double v) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!seen || level == null) {
            return null;
        }
        float x = (float) (u * 2 - 1);
        float y = (float) (1 - v * 2);
        Vec3 from = unproject(x, y, -1);
        Vec3 to = unproject(x, y, 1);
        var wall = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        if (wall.getType() != HitResult.Type.MISS) {
            to = wall.getLocation();
        }
        // in first person the ray starts inside the viewer's own box
        Entity viewer = minecraft.options.getCameraType().isFirstPerson() ? minecraft.getCameraEntity() : null;
        Entity nearest = null;
        double best = Double.MAX_VALUE;
        for (ESEntityRuntime handle : ESLevelRuntime.tracked(level)) {
            Entity entity = handle.entity();
            // only what the Runtime pane lists: anything else could be picked and never shown there
            if (entity == null || entity == viewer || !entity.isAlive() || !DebugHierarchyNode.hasDebugger(entity)) {
                continue;
            }
            Optional<Vec3> hit = entity.getBoundingBox().inflate(entity.getPickRadius()).clip(from, to);
            if (hit.isPresent() && from.distanceToSqr(hit.get()) < best) {
                best = from.distanceToSqr(hit.get());
                nearest = entity;
            }
        }
        return nearest;
    }

    private static Vec3 unproject(float x, float y, float depth) {
        Vector4f point = INVERSE_VIEW_PROJECTION.transform(new Vector4f(x, y, depth, 1));
        return cameraAt.add(point.x / point.w, point.y / point.w, point.z / point.w);
    }
}
