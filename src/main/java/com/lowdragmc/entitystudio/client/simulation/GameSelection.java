package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceScenePanel;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * What the Game view's Select picks and how it shows it (doc 63 §11.8): a ray from the camera of the frame last drawn,
 * through a point of the picture, to the first body the Runtime pane lists — as a click in Unreal's ejected viewport
 * selects — and a box round the selected body, drawn into the world.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class GameSelection {

    /** Blocks out along the ray to a drop onto nothing. */
    private static final double DROP_DISTANCE = 8;
    /** Blocks down from a body to the floor End puts it on: further, it stays where it is. */
    private static final double FLOOR_REACH = 256;

    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();
    private static final Matrix4f INVERSE_VIEW_PROJECTION = new Matrix4f();
    private static Vec3 cameraAt = Vec3.ZERO;
    private static final Vector3f LOOK = new Vector3f(0, 0, 1);
    private static float tanHalfFov = 1;
    private static boolean seen;

    private GameSelection() {}

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        // the game's own camera: not a shader pack's shadow pass, nor a preview drawn to a target of its own
        if (event.getCamera() != minecraft.gameRenderer.getMainCamera()) {
            return;
        }
        // shown, not only on screen: an editor of its own window minimised is still the current one
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            ESEditor editor = ESEditor.current();
            if (editor != null && editor.isShown()) {
                editor.gameView.drawGizmo(
                        event.getModelViewMatrix(),
                        cameraAt,
                        minecraft.renderBuffers().bufferSource(),
                        event.getPartialTick().getGameTimeDeltaPartialTick(false));
                // and a sequence's, on the slot its own picture moves
                SequenceScenePanel.drawHandles(
                        event.getModelViewMatrix(),
                        cameraAt,
                        minecraft.renderBuffers().bufferSource(),
                        event.getPartialTick().getGameTimeDeltaPartialTick(false));
            }
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        VIEW_PROJECTION.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        INVERSE_VIEW_PROJECTION.set(VIEW_PROJECTION).invert();
        cameraAt = event.getCamera().getPosition();
        LOOK.set(event.getCamera().getLookVector());
        tanHalfFov = 1 / event.getProjectionMatrix().m11();
        seen = true;
        ESEditor editor = ESEditor.current();
        Entity selected = editor == null || !editor.isShown() ? null : editor.runtime.selectedEntity();
        // not round the eyes looked through: its edges would cut across the view
        if (selected != null
                && !(selected == minecraft.getCameraEntity()
                        && minecraft.options.getCameraType().isFirstPerson())) {
            // Unreal's selection colour
            box(event, minecraft.renderBuffers().bufferSource(), selected, 1f, 0.6f, 0.1f);
        }
        // what a prefab dragged over the picture would be put on: a colour of its own, the selection's may be there too
        Entity target = editor == null || !editor.isShown() ? null : editor.gameView.dropTarget();
        if (target == null && editor != null && editor.isShown()) {
            // or what a click in a sequence's picture would cast in a role: the same question, asked of another view
            target = SequenceScenePanel.castTarget();
        }
        if (target != null) {
            box(event, minecraft.renderBuffers().bufferSource(), target, 0.2f, 0.8f, 1f);
        }
        if (editor != null && editor.isShown()) {
            // a sequence being edited, in free view: where its slots go over its length, and its keys along the way
            SequenceScenePanel.drawInLevel(
                    event.getPoseStack(), minecraft.renderBuffers().bufferSource(), cameraAt);
        }
    }

    private static void box(
            RenderLevelStageEvent event,
            MultiBufferSource.BufferSource buffers,
            Entity entity,
            float red,
            float green,
            float blue) {
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 at = entity.getPosition(partialTick).subtract(entity.position());
        AABB box = entity.getBoundingBox().move(at).move(cameraAt.reverse());
        // vanilla's own pending lines go out first, as they would have without us
        buffers.endBatch(RenderType.lines());
        LevelRenderer.renderLineBox(
                event.getPoseStack(), buffers.getBuffer(RenderType.lines()), box, red, green, blue, 1f);
        buffers.endBatch(RenderType.lines());
    }

    /**
     * The body at a point of the picture, {@code u} and {@code v} each 0..1 from its top left: the nearest whose box
     * the ray meets before a block does. Null for none, or before anything was drawn.
     */
    @Nullable
    public static Entity at(double u, double v) {
        // only what the Runtime pane lists: anything else could be picked and never shown there
        return nearest(u, v, entity -> DebugHierarchyNode.lists(entity, DebugHierarchyNode.Listing.EVERYTHING));
    }

    /**
     * What a prefab dropped at the picture's {@code (u, v)} would be put on (doc 63 §11.24): as {@link #at}, but any
     * living body, not only those the Runtime pane lists — a mount is what makes a vanilla mob listed; the player
     * themselves, never another.
     */
    @Nullable
    public static Entity wearerAt(double u, double v) {
        return bodyAt(u, v, entity -> true);
    }

    /**
     * The body at the picture's {@code (u, v)} that {@code takes} too: any living body or one the Runtime pane lists,
     * the player themselves and never another — what a prefab can be put on, and what a sequence's role can be cast
     * with.
     */
    @Nullable
    public static Entity bodyAt(double u, double v, Predicate<Entity> takes) {
        Player self = Minecraft.getInstance().player;
        return nearest(
                u,
                v,
                entity -> !entity.isSpectator()
                        && (!(entity instanceof Player) || entity == self)
                        && (entity instanceof LivingEntity
                                || DebugHierarchyNode.lists(entity, DebugHierarchyNode.Listing.EVERYTHING))
                        && takes.test(entity));
    }

    /** The nearest body {@code takes} whose box the ray through {@code (u, v)} meets before a block does. */
    @Nullable
    private static Entity nearest(double u, double v, Predicate<Entity> takes) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!seen || level == null) {
            return null;
        }
        float x = (float) (u * 2 - 1);
        float y = (float) (1 - v * 2);
        Vec3 from = unproject(x, y, -1);
        Vec3 to = unproject(x, y, 1);
        var wall = level.clip(
                new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (wall.getType() != HitResult.Type.MISS) {
            to = wall.getLocation();
        }
        // in first person the ray starts inside the viewer's own box
        Entity viewer = minecraft.options.getCameraType().isFirstPerson() ? minecraft.getCameraEntity() : null;
        Entity nearest = null;
        double best = Double.MAX_VALUE;
        Entity nearestProp = null;
        double bestProp = Double.MAX_VALUE;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity == viewer || !entity.isAlive() || !takes.test(entity)) {
                continue;
            }
            if (entity instanceof StudioEntity prop && !prop.hasBox()) {
                // a prop has no box of its own to meet: where it is drawn, then, which is what is clicked on
                AABB drawn = RenderBounds.cullingBox(entity);
                Optional<Vec3> hit = drawn.hasNaN() || drawn.getSize() <= 0.0 ? Optional.empty() : drawn.clip(from, to);
                if (hit.isPresent() && from.distanceToSqr(hit.get()) < bestProp) {
                    bestProp = from.distanceToSqr(hit.get());
                    nearestProp = entity;
                }
                continue;
            }
            Optional<Vec3> hit =
                    entity.getBoundingBox().inflate(entity.getPickRadius()).clip(from, to);
            if (hit.isPresent() && from.distanceToSqr(hit.get()) < best) {
                best = from.distanceToSqr(hit.get());
                nearest = entity;
            }
        }
        // A body with a box of its own before any prop: all a prop draws is one box round the lot — an effect a room
        // wide with it — and a body standing anywhere inside that would never be the one clicked.
        return nearest != null ? nearest : nearestProp;
    }

    /**
     * Where something dropped at the picture's {@code (u, v)} goes: the block face under it, or, with none, a little way
     * out along the ray. Null before the picture has been seen.
     */
    @Nullable
    public static Vec3 dropAt(double u, double v) {
        ClientLevel level = Minecraft.getInstance().level;
        if (!seen || level == null) {
            return null;
        }
        float x = (float) (u * 2 - 1);
        float y = (float) (1 - v * 2);
        Vec3 from = unproject(x, y, -1);
        Vec3 to = unproject(x, y, 1);
        var wall = level.clip(
                new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (wall.getType() != HitResult.Type.MISS) {
            // off the face it met, so a side is not inside its block: the server sets it down on the floor from there
            var out = wall.getDirection().getNormal();
            return wall.getLocation().add(out.getX() * 0.5, out.getY() * 0.5, out.getZ() * 0.5);
        }
        return from.add(to.subtract(from).normalize().scale(DROP_DISTANCE));
    }

    /**
     * The floor under {@code body}: the first top of a block straight down from the middle of its box — from there, so one
     * sunk into the ground comes up onto it. Null with none within reach, or with the middle itself in a block.
     */
    @Nullable
    public static Vec3 floorUnder(Entity body) {
        AABB box = body.getBoundingBox();
        Vec3 from = new Vec3(body.getX(), (box.minY + box.maxY) / 2, body.getZ());
        BlockHitResult floor = body.level()
                .clip(new ClipContext(
                        from,
                        from.subtract(0, FLOOR_REACH, 0),
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        CollisionContext.empty()));
        if (floor.getType() == HitResult.Type.MISS || floor.isInside()) {
            return null;
        }
        return new Vec3(body.getX(), floor.getLocation().y, body.getZ());
    }

    /**
     * Where {@code point} is in the picture, {@code u} and {@code v} each 0..1 from its top left — the inverse of
     * {@link #ray}. Null behind the camera, or before anything was drawn.
     */
    @Nullable
    public static double[] toPicture(Vec3 point) {
        if (!seen) {
            return null;
        }
        Vector4f clip = VIEW_PROJECTION.transform(new Vector4f(
                (float) (point.x - cameraAt.x), (float) (point.y - cameraAt.y), (float) (point.z - cameraAt.z), 1));
        if (clip.w <= 1e-4f) {
            return null;
        }
        return new double[] {(clip.x / clip.w + 1) / 2, (1 - clip.y / clip.w) / 2};
    }

    /** The ray through the picture's {@code (u, v)}: from the near plane to the far one. Null before anything was drawn. */
    @Nullable
    public static Vec3[] ray(double u, double v) {
        if (!seen) {
            return null;
        }
        float x = (float) (u * 2 - 1);
        float y = (float) (1 - v * 2);
        return new Vec3[] {unproject(x, y, -1), unproject(x, y, 1)};
    }

    /** How far {@code point} is from the camera of the frame last drawn. */
    public static double distance(Vec3 point) {
        return point.distanceTo(cameraAt);
    }

    /** Of the frame last drawn, as {@link #look()} and {@link #viewHalfHeight}. */
    public static Vec3 cameraAt() {
        return cameraAt;
    }

    public static Vector3f look() {
        return new Vector3f(LOOK);
    }

    public static float viewHalfHeight(float distance) {
        return distance * tanHalfFov;
    }

    private static Vec3 unproject(float x, float y, float depth) {
        Vector4f point = INVERSE_VIEW_PROJECTION.transform(new Vector4f(x, y, depth, 1));
        return cameraAt.add(point.x / point.w, point.y / point.w, point.z / point.w);
    }
}
