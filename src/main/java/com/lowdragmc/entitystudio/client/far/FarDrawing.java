package com.lowdragmc.entitystudio.client.far;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.DrawFog;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.runtime.ESViewMetrics;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the bodies seen from afar ({@link FarVisibilityComponent}), right after the level's entities: the stand-ins of
 * those the server does not send ({@link FarCopies}), and those it does send that the level's own fog would hide, or
 * whose piece of terrain is not there to be drawn with ({@link #takes}). Through a fog of their own ({@link DrawFog}),
 * which ends where each is seen no longer.
 *
 * <p>Under water, in the Nether, blinded: a fog nearer than the render distance is what one sees through there, and
 * holds for these too.
 */
public final class FarDrawing {

    /** How much of the way out a body is seen clearly. */
    private static final float CLEAR = 0.6f;

    /** A body smaller than this many pixels across the screen's height is not drawn. */
    private static final float SMALLEST_PIXELS = 1f;

    /** Behind one that cannot say how far it draws, an effect for one: still not cut off by the far plane. */
    private static final double UNKNOWN_REACH = 64;

    /**
     * @param range    how far it is seen
     * @param away     how far it is
     * @param reach    how far what it draws goes from where it is; 0 when it cannot say
     * @param copy     what it stands in with, or null for the body itself
     */
    private record Seen(Entity entity, double range, double away, double reach, @Nullable FarCopy copy) {}

    /** The bodies the level's entity pass left for this one. */
    private static final List<Seen> TAKEN = new ArrayList<>();

    /** From the sky to the entities' end: what is asked in between is asked by the level's own pass. */
    private static boolean levelOpen;

    private static boolean drawingCopy;

    /** How far away the furthest of them ended last frame. */
    private static float furthest;

    @Nullable
    private static MultiBufferSource.BufferSource buffers;

    private FarDrawing() {}

    public static void openLevel() {
        TAKEN.clear();
        levelOpen = true;
    }

    static void forget() {
        TAKEN.clear();
        furthest = 0f;
    }

    /** How far the projection has to reach for them, in blocks; 0 for no further than it does. */
    public static float depthFar() {
        return furthest;
    }

    /** Whether a stand-in is being drawn, whose chunk may not be here: the level has no light to give for it. */
    public static boolean isDrawingCopy() {
        return drawingCopy;
    }

    /** Whether {@code entity} is seen from as far as this camera is by its Far Visibility, however small it is. */
    public static boolean reaches(Entity entity, double camX, double camY, double camZ) {
        double range = rangeOf(entity);
        return range > 0 && entity.distanceToSqr(camX, camY, camZ) <= range * range;
    }

    /** Whether {@code entity}, which this camera {@link #reaches}, is drawn here and not by the level's entity pass. */
    public static boolean takes(Entity entity, double camX, double camY, double camZ) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!levelOpen || level == null || entity == minecraft.getCameraEntity()) {
            return false;
        }
        double away = Math.sqrt(entity.distanceToSqr(camX, camY, camZ));
        double reach = reachOf(entity);
        BlockPos at = entity.blockPosition();
        if (away + reach < RenderSystem.getShaderFogStart()
                && (level.isOutsideBuildHeight(at.getY()) || minecraft.levelRenderer.isSectionCompiled(at))) {
            return false;
        }
        for (int i = 0; i < TAKEN.size(); i++) {
            if (TAKEN.get(i).entity == entity) {
                return true;
            }
        }
        TAKEN.add(new Seen(entity, rangeOf(entity), away, reach, null));
        return true;
    }

    /** As its components say, and no further than the player has bodies drawn (Entity Distance). */
    private static double rangeOf(Entity entity) {
        double range = FarVisibilityComponent.distanceOf(entity);
        return range <= 0
                ? 0
                : range
                        * Math.min(
                                1.0,
                                Minecraft.getInstance()
                                        .options
                                        .entityDistanceScaling()
                                        .get());
    }

    private static double reachOf(Entity entity) {
        AABB box = RenderBounds.cullingBox(entity);
        if (box.getSize() == 0) {
            return 0; // it cannot say
        }
        double x = box.getXsize(), y = box.getYsize(), z = box.getZsize();
        return box.getCenter().distanceTo(entity.position()) + Math.sqrt(x * x + y * y + z * z) / 2;
    }

    public static void draw(RenderLevelStageEvent event) {
        levelOpen = false;
        Vec3 eye = event.getCamera().getPosition();
        List<Seen> bodies = new ArrayList<>(TAKEN);
        TAKEN.clear();
        for (FarCopy copy : FarCopies.all()) {
            Entity entity = copy.entity();
            double range = entity == null ? 0 : rangeOf(entity);
            if (range > 0) {
                bodies.add(new Seen(entity, range, entity.position().distanceTo(eye), reachOf(entity), copy));
            }
        }
        bodies.removeIf(body -> body.away - body.reach > body.range);
        furthest = 0f;
        for (Seen body : bodies) {
            furthest = Math.max(furthest, (float) (body.away + (body.reach > 0 ? body.reach : UNKNOWN_REACH)) + 1f);
        }
        float levelStart = RenderSystem.getShaderFogStart(), levelEnd = RenderSystem.getShaderFogEnd();
        // under water by itself: on a short render distance its fog ends with that
        boolean closedIn = event.getCamera().getFluidInCamera() != FogType.NONE
                || levelEnd < Minecraft.getInstance().gameRenderer.getRenderDistance() - 1f;
        if (closedIn) {
            bodies.removeIf(body -> body.away - body.reach > levelEnd);
        }
        if (bodies.isEmpty()) {
            return;
        }
        bodies.sort(Comparator.comparingDouble(Seen::range));
        if (buffers == null) {
            buffers = MultiBufferSource.immediate(new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE));
        }
        try {
            for (int i = 0; i < bodies.size(); ) {
                double range = bodies.get(i).range;
                DrawFog.set(
                        closedIn || levelEnd >= range
                                ? null
                                : new DrawFog(Math.max(levelStart, (float) range * CLEAR), (float) range));
                for (; i < bodies.size() && bodies.get(i).range == range; i++) {
                    draw(bodies.get(i), event, eye, buffers);
                }
                buffers.endBatch();
                DeformScheduler.runQueuedWork();
                InstanceBatcher.flush();
            }
        } finally {
            drawingCopy = false;
            DrawFog.set(null);
            RenderBounds.forget();
        }
    }

    private static void draw(Seen body, RenderLevelStageEvent event, Vec3 eye, MultiBufferSource into) {
        Entity entity = body.entity;
        if (body.reach > 0) {
            Vec3 at = entity.position();
            float radius = ESViewMetrics.screenRadiusSquaredAt(at.x, at.y, at.z, (float) body.reach);
            float pixels =
                    SMALLEST_PIXELS / 2 / Minecraft.getInstance().getWindow().getHeight();
            if (radius > 0f && radius < pixels * pixels) {
                return;
            }
        }
        if (!RenderBounds.inViewFromAfar(entity, event.getFrustum())) {
            return;
        }
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        float partialTick = event.getPartialTick()
                .getGameTimeDeltaPartialTick(!entity.level().tickRateManager().isEntityFrozen(entity));
        PoseStack poseStack = event.getPoseStack();
        drawingCopy = body.copy != null;
        dispatcher.render(
                entity,
                Mth.lerp(partialTick, entity.xOld, entity.getX()) - eye.x,
                Mth.lerp(partialTick, entity.yOld, entity.getY()) - eye.y,
                Mth.lerp(partialTick, entity.zOld, entity.getZ()) - eye.z,
                Mth.lerp(partialTick, entity.yRotO, entity.getYRot()),
                partialTick,
                poseStack,
                into,
                body.copy != null ? body.copy.packedLight() : dispatcher.getPackedLightCoords(entity, partialTick));
        drawingCopy = false;
    }
}
