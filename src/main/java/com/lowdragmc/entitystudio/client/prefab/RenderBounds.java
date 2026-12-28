package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.far.VisibleDistance;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Culling for entities carrying prefabs, as Unreal culls by primitive bounds (doc 62): the entity by its own box grown
 * by where each renderer draws ({@link IComponentDrawer#bounds}), then each renderer by the frustum and its
 * {@link BoundsSettings} ({@link #drawn}). A renderer that cannot say where it draws (an effect, a World UI at its own
 * size) is culled by distance only, measured to its object, and keeps a prop with no box of its own from being culled.
 * Trees placed without an entity ({@link #cullPlaced}) and an editor's views ({@link #drawnInEditor}) are culled the
 * same way.
 *
 * <p>An object's own {@link ESObject#visibleDistance} culls every renderer under it as a draw distance of its own does,
 * but in blocks as they are: only an Entity Distance under 100% shortens it ({@link #visibleScale}). A root's holds for
 * all of its prefab, in the level alone: an editor shows the prefab itself.
 *
 * <p>Render thread only, but for {@link #boxForCulling}; the tables hold one frame and are cleared at its end
 * ({@link #endFrame}). A still tree's boxes are kept between frames ({@link #walkTree}).
 */
public final class RenderBounds {

    /** The box of an entity that must not be culled: something it draws cannot say where. */
    private static final AABB NOT_CULLED = new AABB(0, 0, 0, 0, 0, 0);

    private static int frame = Integer.MIN_VALUE;
    private static final Map<Entity, AABB> ENTITIES = new IdentityHashMap<>();
    /** {@link #knownBox} of those that must not be culled. */
    private static final Map<Entity, AABB> KNOWN = new IdentityHashMap<>();

    private static final Map<ESComponent, Seen> COMPONENTS = new IdentityHashMap<>();
    private static final RenderBox BOX = new RenderBox();
    private static final Matrix4f TO_WORLD = new Matrix4f();
    private static final Vector3f CORNER = new Vector3f();
    private static final double[] GROWN = new double[6];
    private static boolean known;

    /** The entity last culled here and its frustum: what its renderers are culled against while it is drawn. */
    @Nullable
    private static Entity culled;

    @Nullable
    private static Frustum culledBy;

    /** {@link Cull#seenFrom} of {@link #culled}. */
    private static float culledFrom;

    /** The frustum a shader pack's shadow pass last culled entities by, and the frame it did. */
    @Nullable
    private static Frustum shadowFrustum;

    private static int shadowFrustumFrame = Integer.MIN_VALUE;

    private RenderBounds() {}

    /** Drops every entity and component held, what is kept of still trees too: leaving the world, or a re-import. */
    public static void clear() {
        endFrame();
        frame = Integer.MIN_VALUE;
        KEPT.clear();
        EDITOR_KEPT.clear();
    }

    /**
     * Drops what this frame held, at its end: a body gone must not stay held, and all it holds with it, until something
     * else is drawn. What is kept of a still tree stays for the next frame; that of a tree destroyed, or not drawn for a
     * while, is let go here.
     */
    public static void endFrame() {
        ENTITIES.clear();
        KNOWN.clear();
        COMPONENTS.clear();
        PLACES.clear();
        FLAGS.clear();
        BEYOND.clear();
        forget();
        shadowFrustum = null;
        shadowFrustumFrame = Integer.MIN_VALUE;
        int now = ESFrameDriver.drawnFrame();
        if (now - keptSweptInFrame >= KEPT_UNUSED_FRAMES) {
            keptSweptInFrame = now;
            letGoOfUnused(KEPT, now);
            letGoOfUnused(EDITOR_KEPT, now);
        }
    }

    private static void letGoOfUnused(Map<PrefabInstance, ? extends StillTree> kept, int now) {
        kept.entrySet()
                .removeIf(entry ->
                        entry.getKey().isDestroyed() || now - entry.getValue().usedInFrame > KEPT_UNUSED_FRAMES);
    }

    /**
     * {@code EntityRenderer.shouldRender} for an entity carrying prefabs; null for one carrying none (vanilla's
     * answer). A prop with no box of its own is seen as far as what it draws is big, as vanilla sees a box.
     */
    @Nullable
    public static Boolean shouldRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        if (IrisCompat.isShadowPass()) {
            // a pack's shadow pass asks about every entity before it draws any: the frustum is kept for the pass, not
            // with the entity last asked
            shadowFrustum = frustum;
            shadowFrustumFrame = ESFrameDriver.frame();
        }
        if (!(entity instanceof IESEntity studio)) {
            return null;
        }
        if (!studio.hasESContent()) {
            letGoOfDrawnBox(studio);
            return null;
        }
        if (FarCopies.standsInFor(entity)) {
            letGoOfDrawnBox(studio);
            return false;
        }
        rollFrame();
        boolean prop = entity instanceof StudioEntity studioEntity && !studioEntity.hasBox();
        BEYOND.remove(entity);
        float own = VisibleDistance.of(entity);
        boolean far = own > 0f && FarDrawing.reaches(entity, camX, camY, camZ);
        if (far && !IrisCompat.isShadowPass() && FarDrawing.takes(entity, camX, camY, camZ)) {
            return false;
        }
        culled = entity;
        culledFrom = own > 0f ? seenWhole(entity, new Vec3(camX, camY, camZ)) : 0f;
        // distance first, before anything is measured: every entity in the level is asked every frame. Past it, only
        // renderers never culled by distance are drawn (Unreal's bNeverDistanceCull), not the entity's own model
        boolean beyond = !far
                && (!prop && !entity.shouldRender(camX, camY, camZ)
                        || own > 0f && culledFrom == 0f && isAllByDistance(entity));
        if (beyond && !anyNeverDistanceCulled(entity)) {
            letGoOfDrawnBox(studio);
            return false;
        }
        AABB box = cullingBox(entity);
        Flags flags = FLAGS.get(entity);
        // vanilla's never-culled entity stays so; its renderers' draw distances still hold
        if (entity.noCulling && !prop) {
            culledBy = null;
            if (!beyond) {
                return far ? true : null; // which would ask how far Minecraft shows it
            }
            if (flags == null || !flags.neverDistanceCull) {
                return false;
            }
            BEYOND.add(entity);
            return true;
        }
        culledBy = frustum;
        if (prop && !far) {
            if (box == NOT_CULLED) {
                beyond |= !entity.shouldRender(camX, camY, camZ);
            } else {
                double dx = entity.getX() - camX, dy = entity.getY() - camY, dz = entity.getZ() - camZ;
                double range = Math.max(1.0, box.getSize()) * 64.0 * Entity.getViewScale();
                beyond |= dx * dx + dy * dy + dz * dz >= range * range;
            }
        }
        if (beyond) {
            if (flags == null || !flags.neverDistanceCull) {
                return false;
            }
            BEYOND.add(entity);
        }
        if (isInView(entity, frustum)) {
            return true;
        }
        // vanilla's rope: drawn by the leashed entity, so in view whenever what holds it is
        if (entity instanceof Leashable leashed) {
            Entity holder = leashed.getLeashHolder();
            return holder != null && frustum.isVisible(holder.getBoundingBoxForCulling());
        }
        return false;
    }

    /**
     * Whether all {@code entity} shows is prefabs seen from less far than {@code eye} is: nothing of it is drawn then,
     * its name, its shadow and its bars included.
     */
    public static boolean isPastItsDistance(Entity entity, Vec3 eye) {
        return VisibleDistance.of(entity) > 0f && isAllByDistance(entity) && seenWhole(entity, eye) == 0f;
    }

    private static boolean isAllByDistance(Entity entity) {
        return VisibleDistance.isAllItShows(entity, !(entity instanceof StudioEntity));
    }

    /** {@link Cull#seenFrom} of {@code entity} from {@code eye}. */
    private static float seenWhole(Entity entity, Vec3 eye) {
        float from = VisibleDistance.of(entity);
        return from > 0f && isWithin(entity, from * visibleScale(), eye) ? from : 0f;
    }

    /**
     * Whether the nearest of what {@code entity} draws is within {@code distance} of {@code eye}: by where the entity is,
     * when nothing of it can say where it draws. One further off than it could have grown to since it was measured is not
     * measured, which waits for its pose; now and then it is all the same.
     */
    public static boolean isWithin(Entity entity, double distance, Vec3 eye) {
        double away = entity.position().distanceTo(eye);
        if (away <= distance) {
            return true;
        }
        ESEntityRuntime trees = ESEntityRuntime.of(entity);
        if (trees != null
                && away - distance > trees.drawnReach() * 1.25 + 1
                && (ESFrameDriver.frame() + entity.getId()) % REACH_MEASURED_FRAMES != 0) {
            return false;
        }
        AABB box = knownBox(entity);
        return box.getSize() > 0 && box.distanceToSqr(eye) <= distance * distance;
    }

    private static final int REACH_MEASURED_FRAMES = 32;

    /**
     * How far away the whole of {@code root}'s tree on {@code entity} is seen from where the camera is, as
     * {@link Cull#seenWithin} has it, for what of it no renderer draws; 0 for no limit.
     */
    public static float wholeSeenWithin(@Nullable Entity entity, ESObject root) {
        float distance = root.visibleDistance();
        return distance == 0f || entity == null
                ? distance
                : new Cull(null, false, seenWhole(entity, eye())).seenWithin(root);
    }

    /** Whether {@code object}, of a prefab on {@code entity}, is seen from where the camera is, by where the entity is. */
    public static boolean isSeen(Entity entity, @Nullable ESObject object) {
        if (object == null) {
            return true;
        }
        float within = seenWithin(object, null, wholeSeenWithin(entity, object.root()));
        return within == 0f || isNearEnough(null, within, entity.position().distanceTo(eye()), 0);
    }

    private static Vec3 eye() {
        return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    }

    /** What an object's {@link ESObject#visibleDistance} is taken times: Entity Distance, which never lengthens it. */
    public static double visibleScale() {
        return Math.min(
                1.0, Minecraft.getInstance().options.entityDistanceScaling().get());
    }

    /**
     * {@link #shouldRender} for one about to be drawn from afar ({@link FarDrawing}), which has asked how far it is
     * itself: by the frustum alone.
     */
    public static boolean inViewFromAfar(Entity entity, Frustum frustum) {
        rollFrame();
        BEYOND.remove(entity);
        culled = entity;
        culledBy = frustum;
        culledFrom = VisibleDistance.of(entity);
        return isInView(entity, frustum);
    }

    /** Whether what {@code entity} draws, however far away, is in {@code frustum}: yes when some of it cannot say where. */
    public static boolean isInView(Entity entity, Frustum frustum) {
        return isInView(entity, frustum, 0);
    }

    /** As {@link #isInView(Entity, Frustum)}, or something up to {@code beyond} blocks outside of what it draws. */
    public static boolean isInView(Entity entity, Frustum frustum, double beyond) {
        AABB box = cullingBox(entity);
        Flags flags = FLAGS.get(entity);
        if (box == NOT_CULLED || flags != null && flags.neverCulled) {
            return true;
        }
        AABB seen = box.inflate(0.5);
        if (seen.hasNaN() || seen.getSize() == 0.0) {
            seen = new AABB(
                    entity.getX() - 2.0,
                    entity.getY() - 2.0,
                    entity.getZ() - 2.0,
                    entity.getX() + 2.0,
                    entity.getY() + 2.0,
                    entity.getZ() + 2.0);
        }
        return frustum.isVisible(beyond > 0 ? seen.inflate(beyond) : seen);
    }

    /**
     * How an entity's renderers are culled as it is drawn: the frustum it was culled by (none for an entity vanilla
     * never culls), and whether it is drawn past its distance, for its never-distance-culled renderers only.
     *
     * @param seenFrom how far away the furthest seen of its prefabs is seen, when the nearest of what it draws is within
     *                 that: that prefab is then drawn whole, and goes out of sight as one. 0 when it is not
     */
    public record Cull(@Nullable Frustum frustum, boolean beyondReach, float seenFrom) {

        Cull(@Nullable Frustum frustum, boolean beyondReach) {
            this(frustum, beyondReach, 0f);
        }

        public Cull withoutFrustum() {
            return new Cull(null, beyondReach, seenFrom);
        }

        /** How far away every renderer of {@code root}'s tree is seen; 0 for no limit. */
        float seenWithin(ESObject root) {
            float distance = root.visibleDistance();
            return seenFrom > 0f && distance >= seenFrom ? 0f : distance;
        }
    }

    /**
     * In the world as just culled; in a shader pack's shadow pass by the frustum the pack culls its entities by, so a
     * renderer whose shadow cannot fall in view is not drawn into the map (Unreal culls a shadow's casters a primitive
     * at a time, {@code GatherShadowPrimitives}); null elsewhere (an inventory doll).
     */
    @Nullable
    public static Cull cullFor(Entity entity, boolean shadowPass) {
        if (shadowPass) {
            cullingBox(entity); // its renderers' boxes, which a pack that did not ask about it has not had measured
            // as in the main pass, vanilla's never-culled entity has no frustum for its renderers to be culled by
            boolean prop = entity instanceof StudioEntity studio && !studio.hasBox();
            return new Cull(
                    entity.noCulling && !prop ? null : shadowFrustum(),
                    BEYOND.contains(entity),
                    seenWhole(entity, eye()));
        }
        return culled == entity ? new Cull(culledBy, BEYOND.contains(entity), culledFrom) : null;
    }

    /**
     * The frustum this frame's shadow pass culls entities by, as Iris handed it to {@link #shouldRender}; null when it
     * has asked about none this frame (a body it draws without asking, a pack drawing no entities), which is then
     * culled by draw distances only.
     */
    @Nullable
    private static Frustum shadowFrustum() {
        return shadowFrustumFrame == ESFrameDriver.frame() ? shadowFrustum : null;
    }

    /**
     * Whether a shader pack's shadow pass has asked about entities this frame: it ran, and got as far as drawing them.
     * One cut short (a shadow distance of 0) asks about none.
     */
    public static boolean shadowPassReachedEntities() {
        return shadowFrustum() != null;
    }

    public static void forget() {
        culled = null;
        culledBy = null;
        culledFrom = 0f;
    }

    /**
     * How a tree standing in the level by itself is culled, as a prop with no box of its own is
     * ({@link #shouldRender}): what it draws seen as far as its root says or it is big, the whole tree by the frustum,
     * then each renderer by {@link #drawn}. Null when none of it is drawn. A tree something of which cannot say where it
     * draws is left to its renderers' own draw distances: there is no entity's box to measure it by instead.
     */
    @Nullable
    public static Cull cullPlaced(PrefabInstance instance, @Nullable Frustum frustum, Vec3 camera) {
        rollFrame();
        neverCulled = false;
        neverDistanceCull = false;
        known = true;
        Vec3 at = instance.placedPosition();
        // its frame runs inline (ClientLocalPrefabs.frame): no animation worker is writing its poses now
        instance.hostToWorld(TO_WORLD, 0f, at.x, at.y, at.z);
        if (!walkTree(instance, at.x, at.y, at.z, false) || !known) {
            return new Cull(frustum, false);
        }
        AABB box = new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]);
        double range = Math.max(1.0, box.getSize()) * 64.0 * Entity.getViewScale();
        double own = instance.root().visibleDistance() * visibleScale();
        boolean beyond = own > 0 ? box.distanceToSqr(camera) > own * own : at.distanceToSqr(camera) >= range * range;
        if (beyond && !neverDistanceCull) {
            return null;
        }
        if (frustum != null && !neverCulled && !frustum.isVisible(box.inflate(0.5))) {
            return null;
        }
        return new Cull(frustum, beyond, instance.root().visibleDistance());
    }

    /** Drawn past its distance for its never-distance-culled renderers alone: its own model is not drawn then. */
    public static boolean drawnBeyondReach(Entity entity) {
        return BEYOND.contains(entity) && (culled == entity || IrisCompat.isShadowPass());
    }

    /**
     * How far away what is on {@code object} is seen by it and the objects it is under, {@code whole} being how far all
     * of its tree is; 0 for no limit.
     */
    public static float seenWithin(@Nullable ESObject object, @Nullable BoundsSettings settings, float whole) {
        if (object == null || settings != null && settings.neverDistanceCull) {
            return 0f;
        }
        float part = object.visibleWithin();
        return part == 0f || whole > 0f && whole < part ? whole : part;
    }

    /**
     * Whether a renderer is drawn as {@code cull} has its entity drawn: within its draw distances as Unreal measures
     * them ({@link BoundsSettings#drawnAt}), within how far the objects it is under are seen, and in the frustum unless
     * never culled. One with no bounds this frame is never frustum-culled and is measured to its object.
     */
    public static boolean drawn(ESComponent component, Cull cull) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (cull.beyondReach() && (settings == null || !settings.neverDistanceCull)) {
            return false;
        }
        Seen seen = COMPONENTS.get(component);
        ESObject object = component.owner();
        PrefabInstance tree = object == null ? null : object.tree();
        float within = seenWithin(object, settings, tree == null ? 0f : cull.seenWithin(tree.root()));
        if (within > 0f || settings != null && settings.cullsByDistance()) {
            Vec3 eye = eye();
            double distance = -1, radius = 0;
            if (seen != null) {
                AABB box = seen.box();
                distance = Math.sqrt(eye.distanceToSqr(
                        (box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2));
                radius = seen.radius();
            } else {
                Vec3 at = PLACES.get(component);
                if (at != null) {
                    distance = eye.distanceTo(at);
                }
            }
            if (distance >= 0 && !isNearEnough(settings, within, distance, radius)) {
                return false;
            }
        }
        Frustum frustum = cull.frustum();
        return frustum == null
                || seen == null
                || settings != null && settings.neverCulled
                || frustum.isVisible(seen.box());
    }

    /**
     * Whether what is in a ball is within its draw distances and {@code within}, {@link #seenWithin}.
     *
     * @param distance to the ball's middle
     */
    public static boolean isNearEnough(
            @Nullable BoundsSettings settings, float within, double distance, double radius) {
        double closest = Math.max(0, distance - radius);
        return (within == 0f || closest <= within * visibleScale())
                && (settings == null || settings.drawnAt(closest, distance + radius, Entity.getViewScale()));
    }

    /**
     * {@link #drawn} for a box its drawer measured in the level itself, six doubles at {@code at}: a static batch's
     * block (doc 86), by its parts' settings, which cull by no draw distance but {@code within}, how far away the whole
     * tree is seen.
     */
    static boolean drawnBox(BoundsSettings settings, Cull cull, float within, double[] boxes, int at) {
        if (cull.beyondReach() && !settings.neverDistanceCull) {
            return false;
        }
        if (within > 0f && !settings.neverDistanceCull) {
            double x = boxes[at + 3] - boxes[at], y = boxes[at + 4] - boxes[at + 1], z = boxes[at + 5] - boxes[at + 2];
            Vec3 eye = eye();
            double distance =
                    Math.sqrt(eye.distanceToSqr(boxes[at] + x / 2, boxes[at + 1] + y / 2, boxes[at + 2] + z / 2));
            if (!isNearEnough(null, within, distance, Math.sqrt(x * x + y * y + z * z) / 2)) {
                return false;
            }
        }
        Frustum frustum = cull.frustum();
        return frustum == null
                || settings.neverCulled
                || frustum.isVisible(new AABB(
                        boxes[at] - SEEN_MARGIN,
                        boxes[at + 1] - SEEN_MARGIN,
                        boxes[at + 2] - SEEN_MARGIN,
                        boxes[at + 3] + SEEN_MARGIN,
                        boxes[at + 4] + SEEN_MARGIN,
                        boxes[at + 5] + SEEN_MARGIN));
    }

    /**
     * The box a renderer was last culled by, in the level and grown a little: where it draws, a skinned mesh's moved
     * bones and its cloth included. Null when it has none.
     */
    @Nullable
    public static AABB seenBox(ESComponent component) {
        Seen seen = COMPONENTS.get(component);
        return seen == null ? null : seen.box();
    }

    /**
     * A renderer's box this frame, grown a little for the frustum, and the radius of the ball round the ungrown box.
     */
    private record Seen(AABB box, double radius) {}

    /**
     * {@link #drawn} in an editor view: its frustum and draw distances, both from the view's own matrices as they are
     * when it draws (its model-view and projection), with the tree placed by {@code poseStack}.
     */
    public static boolean drawnInEditor(ESComponent component, PoseStack poseStack) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        float within = seenWithin(component.owner(), settings, 0f);
        boolean byDistance = within > 0f || settings != null && settings.cullsByDistance();
        if (!byDistance && settings != null && settings.neverCulled) {
            return true;
        }
        Matrix4f pose = poseStack.last().pose();
        boolean boxed = boxOf(component, VIEWED) && !VIEWED.isEmpty();
        if (boxed) {
            viewOf(pose);
            if ((settings == null || !settings.neverCulled)
                    && !VIEW_FRUSTUM.testAab(
                            VIEWED.minX - SEEN_MARGIN,
                            VIEWED.minY - SEEN_MARGIN,
                            VIEWED.minZ - SEEN_MARGIN,
                            VIEWED.maxX + SEEN_MARGIN,
                            VIEWED.maxY + SEEN_MARGIN,
                            VIEWED.maxZ + SEEN_MARGIN)) {
                return false;
            }
        }
        if (!byDistance) {
            return true;
        }
        double radius = 0;
        if (boxed) {
            pose.transformPosition(
                    (VIEWED.minX + VIEWED.maxX) / 2,
                    (VIEWED.minY + VIEWED.maxY) / 2,
                    (VIEWED.minZ + VIEWED.maxZ) / 2,
                    VIEWED_AT);
            float sx = VIEWED.maxX - VIEWED.minX, sy = VIEWED.maxY - VIEWED.minY, sz = VIEWED.maxZ - VIEWED.minZ;
            Vector3f scale = pose.getScale(CORNER);
            radius = Math.sqrt(sx * sx + sy * sy + sz * sz) / 2 * Math.max(scale.x, Math.max(scale.y, scale.z));
        } else if (component.owner() != null) {
            Matrix4fc local = component.owner().transform().localToWorld();
            pose.transformPosition(local.m30(), local.m31(), local.m32(), VIEWED_AT);
            viewOf(pose);
        } else {
            return true;
        }
        return isNearEnough(settings, within, VIEWED_AT.distance(VIEW_EYE), radius);
    }

    /**
     * Brings {@link #VIEW_FRUSTUM} (in the tree's space) and {@link #VIEW_EYE} (in the pose's) up to the view being
     * drawn. A tree is drawn under one pose and one pair of view matrices, so they are worked out once per view, not
     * per renderer.
     */
    private static void viewOf(Matrix4f pose) {
        Matrix4f view = RenderSystem.getModelViewMatrix();
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        if (pose.equals(VIEW_POSE) && view.equals(VIEW_MODEL_VIEW) && projection.equals(VIEW_PROJECTION)) {
            return;
        }
        VIEW_POSE.set(pose);
        VIEW_MODEL_VIEW.set(view);
        VIEW_PROJECTION.set(projection);
        VIEW_FRUSTUM.set(projection.mul(view, VIEW_SCRATCH).mul(pose));
        view.invert(VIEW_SCRATCH).getTranslation(VIEW_EYE);
    }

    /** What a renderer's box is grown by for the frustum: one at the frustum's edge is not lost a frame early. */
    private static final float SEEN_MARGIN = 0.25f;

    private static final RenderBox VIEWED = new RenderBox();
    private static final Vector3f VIEWED_AT = new Vector3f();
    private static final Matrix4f VIEW_POSE = new Matrix4f().zero();
    private static final Matrix4f VIEW_MODEL_VIEW = new Matrix4f().zero();
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f().zero();
    private static final Matrix4f VIEW_SCRATCH = new Matrix4f();
    private static final FrustumIntersection VIEW_FRUSTUM = new FrustumIntersection();
    private static final Vector3f VIEW_EYE = new Vector3f();

    private static void rollFrame() {
        int now = ESFrameDriver.frame();
        if (now != frame) {
            keptLastFrame = frame == now - 1 ? keptThisFrame : 0;
            walkedLastFrame = frame == now - 1 ? walkedThisFrame : 0;
            keptThisFrame = 0;
            walkedThisFrame = 0;
            frame = now;
            ENTITIES.clear();
            KNOWN.clear();
            COMPONENTS.clear();
            PLACES.clear();
            FLAGS.clear();
            BEYOND.clear();
        }
    }

    /** The entity's own box grown by every renderer it draws, this frame; {@link #NOT_CULLED} when one cannot say. */
    public static AABB cullingBox(Entity entity) {
        rollFrame();
        AABB box = ENTITIES.get(entity);
        if (box == null) {
            neverCulled = false;
            neverDistanceCull = false;
            measuring = Thread.currentThread();
            try {
                box = measure(entity);
            } finally {
                measuring = null;
            }
            ENTITIES.put(entity, box);
            if (neverCulled || neverDistanceCull) {
                FLAGS.put(entity, new Flags(neverCulled, neverDistanceCull));
            }
            IESEntity.of(entity).esSetDrawnBox(box == NOT_CULLED || neverCulled ? EVERYWHERE : box);
            ESEntityRuntime trees = ESEntityRuntime.of(entity);
            if (trees != null) {
                trees.setDrawnReach((float) reachOf(entity));
            }
        }
        return box;
    }

    /** {@link #cullingBox}, or of one that must not be culled the box of all that can say where it draws; empty for none. */
    public static AABB knownBox(Entity entity) {
        AABB box = cullingBox(entity);
        return box == NOT_CULLED ? KNOWN.getOrDefault(entity, NOT_CULLED) : box;
    }

    /** How far {@link #knownBox} goes from where {@code entity} is. */
    public static double reachOf(Entity entity) {
        AABB box = knownBox(entity);
        return box.getSize() == 0
                ? 0
                : Math.sqrt(Mth.square(Math.max(box.maxX - entity.getX(), entity.getX() - box.minX))
                        + Mth.square(Math.max(box.maxY - entity.getY(), entity.getY() - box.minY))
                        + Mth.square(Math.max(box.maxZ - entity.getZ(), entity.getZ() - box.minZ)));
    }

    /** {@link #boxForCulling} of an entity that must not be culled: too big to be hidden behind anything. */
    private static final AABB EVERYWHERE = new AABB(-3.0e7, -3.0e7, -3.0e7, 3.0e7, 3.0e7, 3.0e7);

    /** The thread in {@link #measure}, which asks the entity for its own box. */
    @Nullable
    private static volatile Thread measuring;

    /**
     * {@code Entity.getBoundingBoxForCulling}, for whoever culls by it (EntityCulling, on a thread of its own): round all
     * an entity carrying prefabs draws, as last measured, or {@code own}.
     */
    public static AABB boxForCulling(Entity entity, AABB own) {
        AABB drawn = IESEntity.of(entity).esDrawnBox();
        return drawn == null || measuring == Thread.currentThread() ? own : drawn;
    }

    /** For an entity not measured this frame: its box is where it was, and it moves on. */
    private static void letGoOfDrawnBox(IESEntity studio) {
        if (studio.esDrawnBox() != null) {
            studio.esSetDrawnBox(null);
        }
    }

    private record Flags(boolean neverCulled, boolean neverDistanceCull) {}

    private static final Map<Entity, Flags> FLAGS = new IdentityHashMap<>();
    private static boolean neverCulled, neverDistanceCull;
    /** Where a renderer with no bounds sits, for its draw distances. */
    private static final Map<ESComponent, Vec3> PLACES = new IdentityHashMap<>();
    /** Entities drawn this frame past their distance, for their never-distance-culled renderers. */
    private static final Set<Entity> BEYOND = Collections.newSetFromMap(new IdentityHashMap<>());

    private static boolean anyNeverDistanceCulled(Entity entity) {
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        if (handle == null) {
            return false;
        }
        ESMounts mounts = ESMounts.of(entity);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance != null && mounts.draws(mount) && neverDistanceCulled(instance.root())) {
                return true;
            }
        }
        return false;
    }

    private static boolean neverDistanceCulled(ESObject object) {
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return false;
        }
        for (ESComponent component : object.components()) {
            if (component.isEnabled()
                    && component instanceof BoundedRenderer bounded
                    && bounded.boundsSettings().neverDistanceCull) {
                return true;
            }
        }
        for (ESObject child : object.childObjects()) {
            if (neverDistanceCulled(child)) {
                return true;
            }
        }
        return false;
    }

    private static AABB measure(Entity entity) {
        AABB own = entity.getBoundingBoxForCulling();
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        if (handle == null || handle.isEmpty()) {
            return own;
        }
        boolean hasOwn = own.getXsize() > 0 || own.getYsize() > 0 || own.getZsize() > 0;
        GROWN[0] = own.minX;
        GROWN[1] = own.minY;
        GROWN[2] = own.minZ;
        GROWN[3] = own.maxX;
        GROWN[4] = own.maxY;
        GROWN[5] = own.maxZ;
        boolean grown = hasOwn;
        known = true;
        // before a pose is read, as the draw waits: the frame's animation workers may still be writing them
        ESAnimParallel.await();
        float partialTicks = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        double ox = entity.getX(), oy = entity.getY(), oz = entity.getZ();
        // where it is drawn: the mover's smoothing of a correction moves it off where it is
        // (EntityRenderDispatcherMixin)
        Vec3 drawn = MoverVisualOffset.of(entity, partialTicks);
        ESMounts mounts = ESMounts.of(entity);
        for (ESMount mount : mounts.mounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance == null || !mounts.draws(mount)) {
                continue;
            }
            instance.hostToWorld(TO_WORLD, partialTicks, ox, oy, oz);
            grown |= walkTree(instance, ox + drawn.x, oy + drawn.y, oz + drawn.z, grown);
        }
        // a body with a box of its own is culled by it and what is known; a prop with none, only when all is known
        if (!known && !hasOwn) {
            if (grown) {
                KNOWN.put(entity, new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]));
            }
            return NOT_CULLED;
        }
        return grown ? new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]) : own;
    }

    /** Grows {@link #GROWN} by every renderer {@code PrefabRenderWalk} would draw; whether it grew. */
    private static boolean walk(ESObject root, double ox, double oy, double oz, boolean started) {
        return walk(root, root, ox, oy, oz, started);
    }

    private static boolean walk(ESObject root, ESObject object, double ox, double oy, double oz, boolean started) {
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return false;
        }
        boolean grew = false;
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            if (!component.isEnabled()) {
                continue;
            }
            BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
            if (settings != null) {
                neverCulled |= settings.neverCulled;
                neverDistanceCull |= settings.neverDistanceCull;
            }
            if (!boxOf(component, BOX)) {
                known = false;
                if (settings != null && settings.cullsByDistance()
                        || root.visibleDistance() > 0f
                        || object.visibleWithin() > 0f) {
                    Vec3 place = placeOf(object, ox, oy, oz);
                    PLACES.put(component, place);
                    if (capturing != null) {
                        capturing.placed(component, place);
                    }
                }
                continue;
            }
            if (BOX.isEmpty()) {
                continue;
            }
            AABB world = toWorld(ox, oy, oz);
            if (world.hasNaN()) {
                known = false;
                continue;
            }
            double xs = world.getXsize(), ys = world.getYsize(), zs = world.getZsize();
            Seen seen = new Seen(world.inflate(SEEN_MARGIN), Math.sqrt(xs * xs + ys * ys + zs * zs) / 2);
            COMPONENTS.put(component, seen);
            if (capturing != null) {
                capturing.seen(component, seen);
            }
            if (!started && !grew) {
                GROWN[0] = world.minX;
                GROWN[1] = world.minY;
                GROWN[2] = world.minZ;
                GROWN[3] = world.maxX;
                GROWN[4] = world.maxY;
                GROWN[5] = world.maxZ;
            } else {
                GROWN[0] = Math.min(GROWN[0], world.minX);
                GROWN[1] = Math.min(GROWN[1], world.minY);
                GROWN[2] = Math.min(GROWN[2], world.minZ);
                GROWN[3] = Math.max(GROWN[3], world.maxX);
                GROWN[4] = Math.max(GROWN[4], world.maxY);
                GROWN[5] = Math.max(GROWN[5], world.maxZ);
            }
            grew = true;
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            grew |= walk(root, children.get(i), ox, oy, oz, started || grew);
        }
        return grew;
    }

    // ---- what is kept of a still tree (doc 79 §6.9)

    /**
     * {@link #walk} over a tree, or what it answered last time when nothing it reads has changed: walking every tree in
     * a level every frame was a fifth of the render thread for the same boxes. Unreal works a component's bounds out
     * when its transform changes ({@code USceneComponent::PropagateTransformUpdate}); ours are not told, a transform's
     * vectors being written in place by anyone holding them, so what the walk reads is written down ({@link Tape}) and
     * read again instead: the cheap half of the walk, without the matrices.
     *
     * <p>Kept only for a tree nothing of which moves by itself: no part bound to a joint, attached to another tree,
     * hung from a spring arm, drawn between ticks, and only renderers whose bounds are their object's place and inputs
     * named by their drawer ({@link IComponentDrawer#boundsInputs}). A tree that changes two frames running is walked
     * for a while without being written down; every kept tree is walked afresh every so often all the same. Off with
     * {@link ESClientConfig#staticBoundsCache}.
     */
    private static boolean walkTree(PrefabInstance instance, double ox, double oy, double oz, boolean started) {
        ESObject root = instance.root();
        StaticBatches.placed(instance, TO_WORLD, ox, oy, oz);
        if (!ESClientConfig.staticBoundsCache()) {
            walkedThisFrame++;
            return walk(root, ox, oy, oz, started);
        }
        int now = ESFrameDriver.drawnFrame();
        Kept kept = KEPT.computeIfAbsent(instance, unused -> new Kept(now));
        kept.usedInFrame = now;
        if (!kept.walkingOnly(now)) {
            boolean due = now - kept.walkAgainIn >= 0;
            if (!due && kept.sameHost(ox, oy, oz) && kept.readsAsWritten(root)) {
                keptThisFrame++;
                kept.found(now);
                return kept.replay(started);
            }
            if (due || kept.writeAgain(now)) {
                walkedThisFrame++;
                return keep(kept, instance, root, ox, oy, oz, started, now);
            }
        }
        walkedThisFrame++;
        return walk(root, ox, oy, oz, started);
    }

    /** {@link #walk}, with what this tree alone adds written down in {@code kept}, and what it read when it may hold. */
    private static boolean keep(
            Kept kept,
            PrefabInstance instance,
            ESObject root,
            double ox,
            double oy,
            double oz,
            boolean started,
            int now) {
        double minX = GROWN[0], minY = GROWN[1], minZ = GROWN[2], maxX = GROWN[3], maxY = GROWN[4], maxZ = GROWN[5];
        boolean knownBefore = known, neverCulledBefore = neverCulled, neverDistanceCullBefore = neverDistanceCull;
        known = true;
        neverCulled = false;
        neverDistanceCull = false;
        kept.seenCount = 0;
        kept.placedCount = 0;
        capturing = kept;
        boolean grew;
        try {
            grew = walk(root, ox, oy, oz, false);
        } finally {
            capturing = null;
        }
        kept.dropTail();
        kept.grew = grew;
        System.arraycopy(GROWN, 0, kept.box, 0, 6);
        kept.known = known;
        kept.neverCulled = neverCulled;
        kept.neverDistanceCull = neverDistanceCull;
        known = knownBefore && known;
        neverCulled |= neverCulledBefore;
        neverDistanceCull |= neverDistanceCullBefore;
        if (started && grew) {
            GROWN[0] = Math.min(GROWN[0], minX);
            GROWN[1] = Math.min(GROWN[1], minY);
            GROWN[2] = Math.min(GROWN[2], minZ);
            GROWN[3] = Math.max(GROWN[3], maxX);
            GROWN[4] = Math.max(GROWN[4], maxY);
            GROWN[5] = Math.max(GROWN[5], maxZ);
        }
        if (kept.write(root, now)) {
            kept.host.set(TO_WORLD);
            kept.ox = ox;
            kept.oy = oy;
            kept.oz = oz;
            // spread over the frames, so the trees kept in one frame are not all walked again in the same one
            kept.walkAgainIn =
                    now + WALK_AGAIN_FRAMES + Math.floorMod(System.identityHashCode(instance), WALK_AGAIN_FRAMES);
        }
        return grew;
    }

    /**
     * Whether a tree reads as it was last written down ({@link Tape}), and what it was found to draw then
     * ({@code StillDraws}): a level's tree ({@link Kept}) and one an editor shows ({@link #stillInEditor}) alike. In
     * the frames drawn, which go on with no level, where an editor may stay open.
     */
    static class StillTree {
        final Tape tape = new Tape();

        @Nullable
        ESObject root;

        int structure, distances;

        /** Whether what is written here may be answered again. */
        boolean holds;

        int changes, walkOnlyUntil;
        int usedInFrame = Integer.MIN_VALUE;
        int writtenInFrame = Integer.MIN_VALUE;

        StillTree(int now) {
            // not walked only: past it from the start, whichever way the frame count has wrapped
            walkOnlyUntil = now;
        }

        /** The frame the tree was last found as written down (or written down, still), and not touched since. */
        int stillInFrame = Integer.MIN_VALUE;

        /**
         * Moved when the tape is written down different from before. Numbered across every tree, so a number seen of
         * one tree is never another's, nor a tree's let go of and kept again.
         */
        long tapeVersion;

        @Nullable
        Object draws;

        long drawsFor = -1;

        boolean walkingOnly(int now) {
            return now - walkOnlyUntil < 0;
        }

        boolean readsAsWritten(ESObject root) {
            return holds
                    && this.root == root
                    && structure == root.structureEpoch()
                    && distances == root.visibleDistanceEpoch()
                    && tape.matches(root);
        }

        boolean stillIn(int now) {
            return holds && stillInFrame == now;
        }

        void found(int now) {
            // twice in the frame it was written in is not a frame found unchanged
            if (now != writtenInFrame) {
                changes = 0;
            }
            stillInFrame = now;
        }

        /**
         * Found otherwise than written: whether to write it down again now. Not when it changed the frame before too:
         * moving, it would be written down only to be thrown away the next frame, and is walked for a while instead.
         */
        boolean writeAgain(int now) {
            if (!holds) {
                return true;
            }
            holds = false;
            if (++changes < 2) {
                return true;
            }
            changes = 0;
            walkOnlyUntil = now + WALK_ONLY_FRAMES;
            return false;
        }

        /** Writes the tree down; whether it may be answered from now on. */
        boolean write(ESObject root, int now) {
            holds = tape.record(root);
            if (tape.changed) {
                tapeVersion = ++tapeVersions;
            }
            if (tape.changed || !holds) {
                // it holds the components and meshes it was written from: a tree that never stands still again would
                // keep a removed one's buffers for as long as it lives
                draws = null;
            }
            if (!holds) {
                walkOnlyUntil = now + WALK_ONLY_FRAMES;
                return false;
            }
            this.root = root;
            structure = root.structureEpoch();
            distances = root.visibleDistanceEpoch();
            writtenInFrame = now;
            stillInFrame = now;
            return true;
        }

        /** What {@link #keepDraws} kept, while what the tree was written down as is unchanged since. */
        @Nullable
        Object draws() {
            return drawsFor == tapeVersion ? draws : null;
        }

        void keepDraws(Object draws) {
            this.draws = draws;
            drawsFor = tapeVersion;
        }
    }

    /** A level's tree, with what {@link #walk} answered for it and the place it was walked at. */
    private static final class Kept extends StillTree {
        private final Matrix4f host = new Matrix4f();
        private double ox, oy, oz;
        private int walkAgainIn;

        private Kept(int now) {
            super(now);
            walkAgainIn = now;
        }

        private ESComponent[] seenFor = new ESComponent[8];
        private Seen[] seen = new Seen[8];
        private int seenCount;
        private ESComponent[] placedFor = new ESComponent[0];
        private Vec3[] places = new Vec3[0];
        private int placedCount;
        private final double[] box = new double[6];
        private boolean grew, known, neverCulled, neverDistanceCull;

        private boolean sameHost(double x, double y, double z) {
            return ox == x && oy == y && oz == z && host.equals(TO_WORLD);
        }

        private void seen(ESComponent component, Seen box) {
            if (seenCount == seen.length) {
                seenFor = Arrays.copyOf(seenFor, seenCount * 2);
                seen = Arrays.copyOf(seen, seenCount * 2);
            }
            seenFor[seenCount] = component;
            seen[seenCount++] = box;
        }

        private void placed(ESComponent component, Vec3 place) {
            if (placedCount == places.length) {
                placedFor = Arrays.copyOf(placedFor, Math.max(4, placedCount * 2));
                places = Arrays.copyOf(places, Math.max(4, placedCount * 2));
            }
            placedFor[placedCount] = component;
            places[placedCount++] = place;
        }

        /** Lets go of what a longer walk left past this one's end: components the tree no longer has. */
        private void dropTail() {
            Arrays.fill(seenFor, seenCount, seenFor.length, null);
            Arrays.fill(seen, seenCount, seen.length, null);
            Arrays.fill(placedFor, placedCount, placedFor.length, null);
            Arrays.fill(places, placedCount, places.length, null);
        }

        /** Puts back what the walk it was kept from put in the frame's tables; as {@link #walk}, whether it grew. */
        private boolean replay(boolean started) {
            for (int i = 0; i < seenCount; i++) {
                COMPONENTS.put(seenFor[i], seen[i]);
            }
            for (int i = 0; i < placedCount; i++) {
                PLACES.put(placedFor[i], places[i]);
            }
            RenderBounds.neverCulled |= neverCulled;
            RenderBounds.neverDistanceCull |= neverDistanceCull;
            RenderBounds.known &= known;
            if (grew) {
                for (int i = 0; i < 3; i++) {
                    GROWN[i] = started ? Math.min(GROWN[i], box[i]) : box[i];
                    GROWN[i + 3] = started ? Math.max(GROWN[i + 3], box[i + 3]) : box[i + 3];
                }
            }
            return grew;
        }
    }

    /**
     * Everything {@link #walk} reads of a tree besides its shape ({@link ESObject#structureEpoch}) and how far its objects
     * are seen ({@link ESObject#visibleDistanceEpoch}), in the order it reads it: each object's switches and TRS, each
     * component's switch, drawer inputs and bounds settings.
     */
    private static final class Tape {
        private float[] values = new float[64];
        private Object[] refs = new Object[16];
        private int valueCount, refCount;
        private boolean recording;
        private int valueAt, refAt;

        /** Whether the last {@link #record} wrote anything different from the one before it. */
        private boolean changed;

        private int valuesBefore, refsBefore;

        /** Writes the tree down; false when something in it may move by itself, and nothing is to be kept. */
        private boolean record(ESObject root) {
            recording = true;
            changed = false;
            valuesBefore = valueCount;
            refsBefore = refCount;
            valueCount = 0;
            refCount = 0;
            boolean still = read(root);
            changed |= valueCount != valuesBefore || refCount != refsBefore;
            Arrays.fill(refs, refCount, refs.length, null);
            return still;
        }

        /** Whether the tree reads as it was written down. */
        private boolean matches(ESObject root) {
            recording = false;
            valueAt = 0;
            refAt = 0;
            return read(root) && valueAt == valueCount && refAt == refCount;
        }

        private boolean value(float value) {
            if (recording) {
                if (valueCount == values.length) {
                    values = Arrays.copyOf(values, valueCount * 2);
                }
                // as matches compares, so a NaN reads as a change
                changed |= valueCount >= valuesBefore || !(values[valueCount] == value);
                values[valueCount++] = value;
                return true;
            }
            return valueAt < valueCount && values[valueAt++] == value;
        }

        private boolean flag(boolean value) {
            return value(value ? 1f : 0f);
        }

        private boolean ref(@Nullable Object value) {
            if (recording) {
                if (refCount == refs.length) {
                    refs = Arrays.copyOf(refs, refCount * 2);
                }
                changed |= refCount >= refsBefore || refs[refCount] != value;
                refs[refCount++] = value;
                return true;
            }
            return refAt < refCount && refs[refAt++] == value;
        }

        /** As {@link #walk} goes; false at the first thing that differs, or that may move by itself. */
        private boolean read(ESObject object) {
            boolean enabled = object.isEnabled(), visible = object.isVisible();
            if (!flag(enabled) || !flag(visible)) {
                return false;
            }
            if (!enabled || !visible || !object.hasComponentsInSubtree()) {
                return true;
            }
            ESTransform transform = object.transform();
            if (transform.isBoundToJoint()
                    || transform.movesBetweenTicks()
                    || !object.attachedMount().isEmpty()) {
                return false;
            }
            Vector3f p = transform.localPosition(), s = transform.localScale();
            Quaternionf r = transform.localRotation();
            if (!value(p.x)
                    || !value(p.y)
                    || !value(p.z)
                    || !value(r.x)
                    || !value(r.y)
                    || !value(r.z)
                    || !value(r.w)
                    || !value(s.x)
                    || !value(s.y)
                    || !value(s.z)) {
                return false;
            }
            List<ESComponent> components = object.components();
            for (int i = 0; i < components.size(); i++) {
                ESComponent component = components.get(i);
                if (component instanceof IChildSpace) {
                    return false; // its children hang where it says, which it works out by itself (a spring arm)
                }
                boolean on = component.isEnabled();
                if (!flag(on)) {
                    return false;
                }
                if (!on) {
                    continue;
                }
                Object inputs = ComponentDrawers.boundsInputs(component);
                if (inputs == IComponentDrawer.UNFIXED || !ref(inputs)) {
                    return false;
                }
                if (component instanceof BoundedRenderer bounded && !settings(bounded.boundsSettings())) {
                    return false;
                }
            }
            List<ESObject> children = object.childObjects();
            for (int i = 0; i < children.size(); i++) {
                if (!read(children.get(i))) {
                    return false;
                }
            }
            return true;
        }

        private boolean settings(BoundsSettings settings) {
            Vector3f c = settings.customCenter, s = settings.customSize;
            return flag(settings.useCustomBounds)
                    && value(c.x)
                    && value(c.y)
                    && value(c.z)
                    && value(s.x)
                    && value(s.y)
                    && value(s.z)
                    && value(settings.boundsScale)
                    && flag(settings.neverCulled)
                    && flag(settings.neverDistanceCull)
                    && value(settings.maxDrawDistance)
                    && value(settings.minDrawDistance);
        }
    }

    /**
     * Whether a tree's boxes are answered from what was kept, the next time they are asked for and nothing has
     * changed: it is still, and was written down.
     */
    public static boolean keeps(PrefabInstance instance) {
        Kept kept = KEPT.get(instance);
        return kept != null && kept.holds && !kept.walkingOnly(ESFrameDriver.drawnFrame());
    }

    /**
     * A level's tree found as it was written down this frame, or written down still, and nothing run on it since
     * ({@link #unsettle}): what lets it be drawn from what it was found to draw ({@code StillDraws}). Null otherwise.
     */
    @Nullable
    static StillTree stillThisFrame(PrefabInstance instance) {
        Kept kept = KEPT.get(instance);
        return kept != null && kept.stillIn(ESFrameDriver.drawnFrame()) ? kept : null;
    }

    /**
     * Something ran on a tree after it was culled and before it is drawn (a body's catch-up on its frame, {@code
     * ESMountRenderer}): it is walked this frame, not drawn from what it was found to draw, which may no longer be so.
     */
    public static void unsettle(PrefabInstance instance) {
        Kept kept = KEPT.get(instance);
        if (kept != null) {
            kept.stillInFrame = Integer.MIN_VALUE;
        }
    }

    // ---- what is kept of a still tree an editor shows

    /**
     * A tree an editor shows, when it reads as it did when it was last written down; null otherwise. Asked at most once
     * a frame however many of its views draw it: what lets them draw it from what it was found to draw ({@code
     * StillDraws}), as a level's still tree is. A scene of eleven thousand separate parts was walked, boxed and drawn
     * the long way every frame. Decided as {@link #walkTree} decides it, with no boxes kept: a view culls by its own
     * frustum. Off with {@link ESClientConfig#staticBoundsCache}, as the level's.
     */
    @Nullable
    static StillTree stillInEditor(PrefabInstance instance) {
        if (!ESClientConfig.staticBoundsCache()) {
            return null;
        }
        int now = ESFrameDriver.drawnFrame();
        StillTree still = EDITOR_KEPT.computeIfAbsent(instance, unused -> new StillTree(now));
        if (still.usedInFrame != now) {
            still.usedInFrame = now;
            ESObject root = instance.root();
            if (!still.walkingOnly(now)) {
                if (still.readsAsWritten(root)) {
                    still.found(now);
                } else if (still.writeAgain(now)) {
                    still.write(root, now);
                }
            }
        }
        return still.stillIn(now) ? still : null;
    }

    /**
     * A tree an editor shows moved by hand while its views draw it: a gizmo's drag is applied after the viewport has
     * drawn and before any other view does (a camera's preview), which would draw what the viewport found still. Each of
     * them walks it this frame.
     */
    public static void unsettleInEditor(PrefabInstance instance) {
        int now = ESFrameDriver.drawnFrame();
        StillTree still = EDITOR_KEPT.computeIfAbsent(instance, unused -> new StillTree(now));
        still.usedInFrame = now;
        still.stillInFrame = Integer.MIN_VALUE;
    }

    /** The frustum of the editor view about to draw under {@code pose}, in the tree's space. */
    static void editorFrustum(Matrix4fc pose, FrustumIntersection into) {
        into.set(RenderSystem.getProjectionMatrix()
                .mul(RenderSystem.getModelViewMatrix(), EDITOR_SCRATCH)
                .mul(pose));
    }

    /**
     * {@link #drawnInEditor} for a renderer of a still tree, by the box {@link #keepBox} kept of it and the view's
     * {@link #editorFrustum}. One culled by distance too is worked out the long way.
     */
    static boolean drawnInEditor(
            ESComponent component, PoseStack poseStack, FrustumIntersection view, float[] boxes, int at) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (settings != null && settings.cullsByDistance() || seenWithin(component.owner(), settings, 0f) > 0f) {
            return drawnInEditor(component, poseStack);
        }
        return settings != null && settings.neverCulled
                || Float.isNaN(boxes[at])
                || view.testAab(
                        boxes[at] - SEEN_MARGIN,
                        boxes[at + 1] - SEEN_MARGIN,
                        boxes[at + 2] - SEEN_MARGIN,
                        boxes[at + 3] + SEEN_MARGIN,
                        boxes[at + 4] + SEEN_MARGIN,
                        boxes[at + 5] + SEEN_MARGIN);
    }

    /** A renderer's {@link #boxOf} written into {@code into} at {@code at}, six floats; NaN when it has none. */
    static void keepBox(ESComponent component, float[] into, int at) {
        if (boxOf(component, KEPT_BOX) && !KEPT_BOX.isEmpty()) {
            into[at] = KEPT_BOX.minX;
            into[at + 1] = KEPT_BOX.minY;
            into[at + 2] = KEPT_BOX.minZ;
            into[at + 3] = KEPT_BOX.maxX;
            into[at + 4] = KEPT_BOX.maxY;
            into[at + 5] = KEPT_BOX.maxZ;
        } else {
            Arrays.fill(into, at, at + 6, Float.NaN);
        }
    }

    /**
     * A number for {@code root}'s tree that stays the same while nothing its tape reads changes, when an editor's view
     * found it still this frame ({@link #stillInEditor}); 0, which no tree is numbered, otherwise. A tree written down
     * differently takes a number never used before. It does not cover the tree's shape or the editor's eye: what is kept
     * under it checks those itself.
     */
    public static long stillInEditorAs(ESObject root) {
        PrefabInstance tree = root.tree();
        StillTree still = tree == null || tree.root() != root ? null : EDITOR_KEPT.get(tree);
        return still != null && still.stillIn(ESFrameDriver.drawnFrame()) ? still.tapeVersion : 0;
    }

    /** What the last tape written down differently was numbered, from 1; see {@link StillTree#tapeVersion}. */
    private static long tapeVersions;

    private static final RenderBox KEPT_BOX = new RenderBox();
    private static final Matrix4f EDITOR_SCRATCH = new Matrix4f();
    private static final Map<PrefabInstance, StillTree> EDITOR_KEPT = new IdentityHashMap<>();

    /** Trees whose boxes were answered from what was kept, the frame before this one. */
    public static int keptLastFrame() {
        rollFrame();
        return keptLastFrame;
    }

    /** Trees walked, the frame before this one. */
    public static int walkedLastFrame() {
        rollFrame();
        return walkedLastFrame;
    }

    /** The frames a tree is walked afresh within, at the most twice this. */
    private static final int WALK_AGAIN_FRAMES = 40;

    /** The frames a tree that keeps changing, or may move by itself, is walked without being written down. */
    private static final int WALK_ONLY_FRAMES = 40;

    private static final int KEPT_UNUSED_FRAMES = 60;

    private static final Map<PrefabInstance, Kept> KEPT = new IdentityHashMap<>();

    /** The tree being walked to be kept, which {@link #walk} tells what it puts in the frame's tables. */
    @Nullable
    private static Kept capturing;

    private static int keptSweptInFrame;
    private static int keptThisFrame, walkedThisFrame, keptLastFrame, walkedLastFrame;

    /**
     * The box a renderer is culled by (and the editor draws), in its tree's space: its custom box, else where it draws,
     * scaled about its middle by its bounds scale. False when it cannot say.
     */
    public static boolean boxOf(ESComponent component, RenderBox out) {
        out.reset();
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (settings != null && settings.useCustomBounds) {
            ESObject owner = component.owner();
            if (owner != null) {
                Vector3f c = settings.customCenter, s = settings.customSize;
                out.add(
                        customSpace(component, owner),
                        c.x - s.x / 2,
                        c.y - s.y / 2,
                        c.z - s.z / 2,
                        c.x + s.x / 2,
                        c.y + s.y / 2,
                        c.z + s.z / 2);
            }
        } else if (!ComponentDrawers.bounds(component, out)) {
            return false;
        }
        if (settings != null && Float.isFinite(settings.boundsScale)) {
            out.scale(settings.boundsScale);
        }
        return true;
    }

    /** The box round what a tree draws, in its own space. False when it draws nothing that says where. */
    public static boolean boxOf(PrefabInstance instance, RenderBox out) {
        out.reset();
        grow(instance.root(), out);
        return !out.isEmpty();
    }

    private static void grow(ESObject object, RenderBox out) {
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
            return;
        }
        for (ESComponent component : object.components()) {
            if (component.isEnabled() && boxOf(component, BOX) && !BOX.isEmpty()) {
                out.add(BOX.minX, BOX.minY, BOX.minZ);
                out.add(BOX.maxX, BOX.maxY, BOX.maxZ);
            }
        }
        object.childObjects().forEach(child -> grow(child, out));
    }

    /** Its object's space; a skinned mesh's root bone's, as Unity's {@code SkinnedMeshRenderer} bounds are. */
    private static Matrix4fc customSpace(ESComponent component, ESObject owner) {
        if (component instanceof SkinnedMeshRendererComponent skinned) {
            Matrix4f[] bones = skinned.boneMatrices();
            Mesh mesh = skinned.mesh();
            if (bones != null && mesh != null) {
                int joint = SkinBounds.rootJoint(skinned, mesh);
                if (joint < bones.length) {
                    return bones[joint];
                }
            }
        }
        return owner.transform().localToWorld();
    }

    private static Vec3 placeOf(ESObject object, double ox, double oy, double oz) {
        Matrix4fc local = object.transform().localToWorld();
        TO_WORLD.transformPosition(local.m30(), local.m31(), local.m32(), CORNER);
        return new Vec3(ox + CORNER.x, oy + CORNER.y, oz + CORNER.z);
    }

    private static AABB toWorld(double ox, double oy, double oz) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int corner = 0; corner < 8; corner++) {
            TO_WORLD.transformPosition(
                    (corner & 1) == 0 ? BOX.minX : BOX.maxX,
                    (corner & 2) == 0 ? BOX.minY : BOX.maxY,
                    (corner & 4) == 0 ? BOX.minZ : BOX.maxZ,
                    CORNER);
            minX = Math.min(minX, CORNER.x);
            minY = Math.min(minY, CORNER.y);
            minZ = Math.min(minZ, CORNER.z);
            maxX = Math.max(maxX, CORNER.x);
            maxY = Math.max(maxY, CORNER.y);
            maxZ = Math.max(maxZ, CORNER.z);
        }
        return new AABB(ox + minX, oy + minY, oz + minZ, ox + maxX, oy + maxY, oz + maxZ);
    }
}
