package com.lowdragmc.entitystudio.client.far;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.Dissolve;
import com.lowdragmc.entitystudio.client.render.DistantTerrain;
import com.lowdragmc.entitystudio.client.render.DrawFog;
import com.lowdragmc.entitystudio.client.render.FarAsNear;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.ESViewMetrics;
import com.lowdragmc.entitystudio.runtime.far.VisibleDistance;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Draws the bodies seen from afar ({@link VisibleDistance}), right after the level's entities: the stand-ins of those
 * the server does not send ({@link FarCopies}), and those it does send that the level's own fog would hide, or whose
 * piece of terrain is not there to be drawn with ({@link #takes}). Through a fog of their own ({@link DrawFog}), which
 * ends where each is seen no longer.
 *
 * <p>Under water, in the Nether, blinded: a fog nearer than the render distance is what one sees through there, and
 * holds for these too. A shader pack fogs by itself, from the depth it finds, and some do not at all; and where another
 * mod draws terrain past the level's ({@link DistantTerrain}), there is a horizon behind them no longer: there they
 * {@link Dissolve} where the fog would take them. What lies over all that is as far away as they are is told they are
 * nearer ({@link FarAsNear}).
 */
public final class FarDrawing {

    /** How much of the way out a body is seen clearly. */
    private static final float CLEAR = 0.6f;

    /** A body smaller than this many pixels across the screen's height is not drawn. */
    private static final float SMALLEST_PIXELS = 1f;

    /** Behind one that cannot say how far it draws, an effect for one: still not cut off by the far plane. */
    private static final double UNKNOWN_REACH = 64;

    /** Those seen about as far go out of sight together, this many blocks apart at most: each fog is a batch. */
    private static final int RANGE_STEP = 16;

    /**
     * @param range    how far it is seen
     * @param away     how far it is
     * @param near     how far the nearest of what it draws is
     * @param reach    how far what it draws goes from where it is; 0 when it cannot say
     * @param copy     what it stands in with, or null for the body itself
     */
    private record Seen(Entity entity, double range, double away, double near, double reach, @Nullable FarCopy copy) {}

    private static Seen seen(Entity entity, double away, Vec3 eye, @Nullable FarCopy copy) {
        return new Seen(entity, rangeOf(entity), away, nearest(entity, away, eye), reachOf(entity), copy);
    }

    /**
     * @param past   whether it is seen from further than the level is
     * @param fog    what it is drawn through, or null for the level's own
     * @param pixels how many of {@link Dissolve#WHOLE} are drawn
     */
    private record Shown(Seen body, boolean past, @Nullable DrawFog fog, int pixels) {

        boolean isDrawnWith(Shown other) {
            return past == other.past && pixels == other.pixels && Objects.equals(fog, other.fog);
        }
    }

    /** The bodies the level's entity pass left for this one. */
    private static final Map<Entity, Seen> TAKEN = new Reference2ObjectLinkedOpenHashMap<>();

    /** From the sky to the entities' end: what is asked in between is asked by the level's own pass. */
    private static boolean levelOpen;

    private static boolean drawingCopy;

    /** How far away the furthest of them ended last frame. */
    private static float furthest;

    @Nullable
    private static MultiBufferSource.BufferSource buffers;

    /** Into {@link #buffers}, for one that glows. */
    @Nullable
    private static OutlineBufferSource outlined;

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

    /** Whether {@code entity} is seen from as far as this camera is by a distance of its own, however small it is. */
    public static boolean reaches(Entity entity, double camX, double camY, double camZ) {
        double range = rangeOf(entity);
        if (range <= 0) {
            return false;
        }
        double away = Math.sqrt(entity.distanceToSqr(camX, camY, camZ));
        return away <= range || nearest(entity, away, new Vec3(camX, camY, camZ)) <= range;
    }

    /** Whether {@code entity}, which this camera {@link #reaches}, is drawn here and not by the level's entity pass. */
    public static boolean takes(Entity entity, double camX, double camY, double camZ) {
        if (TAKEN.containsKey(entity)) {
            return true;
        }
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        // what carries the player is drawn by the level whatever is answered here
        if (!levelOpen
                || level == null
                || entity == minecraft.getCameraEntity()
                || (minecraft.player != null && entity.hasIndirectPassenger(minecraft.player))) {
            return false;
        }
        double away = Math.sqrt(entity.distanceToSqr(camX, camY, camZ));
        BlockPos at = entity.blockPosition();
        if (away + reachOf(entity) < levelClear()
                && (level.isOutsideBuildHeight(at.getY()) || minecraft.levelRenderer.isSectionCompiled(at))) {
            return false;
        }
        TAKEN.put(entity, seen(entity, away, new Vec3(camX, camY, camZ), null));
        return true;
    }

    /** Up to how far away the level's own fog, or what is there in its place, hides nothing. */
    private static double levelClear() {
        float start = RenderSystem.getShaderFogStart();
        return IrisCompat.isUsingShaderPack() || DistantTerrain.now() != null
                ? Math.min(start, Minecraft.getInstance().gameRenderer.getRenderDistance() * FarAsNear.CLEAR)
                : start;
    }

    /** As its prefabs say, and no further than the player has bodies drawn ({@link RenderBounds#visibleScale}). */
    private static double rangeOf(Entity entity) {
        return VisibleDistance.allowed(entity) * RenderBounds.visibleScale();
    }

    private static double nearest(Entity entity, double away, Vec3 eye) {
        AABB box = RenderBounds.cullingBox(entity);
        return box.getSize() == 0 ? away : Math.min(away, Math.sqrt(box.distanceToSqr(eye)));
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
        List<Seen> bodies = new ArrayList<>(TAKEN.values());
        TAKEN.clear();
        for (FarCopy copy : FarCopies.all()) {
            if (copy.isDrawn()) {
                Entity entity = copy.entity();
                bodies.add(seen(entity, entity.position().distanceTo(eye), eye, copy));
            }
        }
        bodies.removeIf(body -> body.near > body.range);
        furthest = 0f;
        for (Seen body : bodies) {
            furthest = Math.max(furthest, (float) (body.away + (body.reach > 0 ? body.reach : UNKNOWN_REACH)) + 1f);
        }
        float levelStart = RenderSystem.getShaderFogStart(), levelEnd = RenderSystem.getShaderFogEnd();
        // under water by itself: on a short render distance its fog ends with that
        float renderDistance = Minecraft.getInstance().gameRenderer.getRenderDistance();
        boolean closedIn = event.getCamera().getFluidInCamera() != FogType.NONE || levelEnd < renderDistance - 1f;
        if (closedIn) {
            bodies.removeIf(body -> body.near > levelEnd);
        }
        if (bodies.isEmpty()) {
            return;
        }
        if (buffers == null || outlined == null) {
            buffers = MultiBufferSource.immediate(new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE));
            outlined = new OutlineBufferSource(buffers);
        }
        boolean pack = !closedIn && IrisCompat.drawsLevel();
        DistantTerrain.Drawn terrain = closedIn ? null : DistantTerrain.now();
        boolean dissolve = pack || terrain != null;
        // there it ends with the render distance, wherever the level's own was moved to
        float clearTo = dissolve ? Math.min(levelEnd, renderDistance) : levelEnd;
        float clearFrom = Math.min(levelStart, clearTo);
        List<Shown> shown = new ArrayList<>();
        for (Seen body : bodies) {
            float to = (float) Math.floor(body.range / RANGE_STEP) * RANGE_STEP;
            if (closedIn || clearTo >= to) {
                shown.add(new Shown(body, false, null, Dissolve.WHOLE));
                continue;
            }
            DrawFog end = new DrawFog(Math.max(clearFrom, to * CLEAR), to);
            int pixels = dissolve ? Dissolve.of(end.leaves((float) body.near)) : Dissolve.WHOLE;
            if (pixels > 0) {
                shown.add(new Shown(body, true, terrain == null || pack ? end : terrain.fog(), pixels));
            }
        }
        // those seen no further than the level is come first, and are left as they are
        shown.sort(Comparator.comparing(Shown::past)
                .thenComparingInt(Shown::pixels)
                .thenComparingDouble(body -> body.body.range));
        // a pack that shows the terrain goes by how far that is, not by the render distance
        float within = 0f;
        if (terrain == null) {
            within = pack ? renderDistance : 0f;
        } else if (!pack) {
            within = Math.min(renderDistance, terrain.clear());
        }
        Matrix4f projection = event.getProjectionMatrix();
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        boolean begun = false, asNear = false;
        try {
            for (int i = 0; i < shown.size(); ) {
                Shown first = shown.get(i);
                DrawFog.set(first.fog);
                boolean any = false;
                for (; i < shown.size() && shown.get(i).isDrawnWith(first); i++) {
                    Seen body = shown.get(i).body;
                    if (!inView(body, event)) {
                        continue;
                    }
                    if (!begun && terrain != null) {
                        IrisBatch.flushQueued();
                        DistantTerrain.lay(projection);
                    }
                    begun = true;
                    if (first.past && !any) {
                        if (!asNear && within > 0f) {
                            IrisBatch.flushQueued();
                            FarAsNear.begin();
                            asNear = true;
                        }
                        Dissolve.show(
                                first.pixels, main.frameBufferId, main.getDepthTextureId(), main.width, main.height);
                    }
                    any = true;
                    draw(body, event, eye, glows(body.entity) ? outlined(body.entity, outlined) : buffers);
                }
                buffers.endBatch();
                outlined.endOutlineBatch();
                DeformScheduler.runQueuedWork();
                InstanceBatcher.flush();
                if (dissolve) {
                    IrisBatch.flushQueued();
                }
            }
        } finally {
            Dissolve.end();
            if (asNear) {
                FarAsNear.drawn(projection, within);
            }
            DistantTerrain.takeOut();
            drawingCopy = false;
            DrawFog.set(null);
            RenderBounds.forget();
        }
    }

    /** Asked right before it is drawn, which goes by what this measured. */
    private static boolean inView(Seen body, RenderLevelStageEvent event) {
        if (body.reach > 0) {
            Vec3 at = body.entity.position();
            float radius = ESViewMetrics.screenRadiusSquaredAt(at.x, at.y, at.z, (float) body.reach);
            float pixels =
                    SMALLEST_PIXELS / 2 / Minecraft.getInstance().getWindow().getHeight();
            if (radius > 0f && radius < pixels * pixels) {
                return false;
            }
        }
        return RenderBounds.inViewFromAfar(body.entity, event.getFrustum());
    }

    private static boolean glows(Entity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.levelRenderer.shouldShowEntityOutlines() && minecraft.shouldEntityAppearGlowing(entity);
    }

    /** As the level's entity pass has one glow. */
    private static MultiBufferSource outlined(Entity entity, OutlineBufferSource into) {
        int colour = entity.getTeamColor();
        into.setColor(FastColor.ARGB32.red(colour), FastColor.ARGB32.green(colour), FastColor.ARGB32.blue(colour), 255);
        Minecraft.getInstance().levelRenderer.requestOutlineEffect();
        return into;
    }

    private static void draw(Seen body, RenderLevelStageEvent event, Vec3 eye, MultiBufferSource into) {
        Entity entity = body.entity;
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
