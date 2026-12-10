package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * Culling for entities carrying prefabs, as Unreal culls by primitive bounds (doc 62): the entity by its own box grown
 * by where each renderer draws ({@link IComponentDrawer#bounds}), then each renderer by the frustum and its
 * {@link BoundsSettings} ({@link #drawn}). A renderer that cannot say where it draws (an effect, a World UI at its own
 * size) is culled by distance only, measured to its object, and keeps a prop with no box of its own from being culled.
 *
 * <p>Render thread only; the tables hold one frame and are cleared by the next ({@link #rollFrame}) or on leaving the
 * world ({@link #clear}).
 */
public final class RenderBounds {

    /** The box of an entity that must not be culled: something it draws cannot say where. */
    private static final AABB NOT_CULLED = new AABB(0, 0, 0, 0, 0, 0);

    private static int frame = Integer.MIN_VALUE;
    private static final Map<Entity, AABB> ENTITIES = new IdentityHashMap<>();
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

    /** The frustum a shader pack's shadow pass last culled entities by, and the frame it did. */
    @Nullable
    private static Frustum shadowFrustum;

    private static int shadowFrustumFrame = Integer.MIN_VALUE;

    private RenderBounds() {}

    /** Drops every entity and component held: leaving the world must not keep the last frame's alive. */
    public static void clear() {
        frame = Integer.MIN_VALUE;
        ENTITIES.clear();
        COMPONENTS.clear();
        PLACES.clear();
        FLAGS.clear();
        BEYOND.clear();
        forget();
        shadowFrustum = null;
        shadowFrustumFrame = Integer.MIN_VALUE;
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
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return null;
        }
        rollFrame();
        boolean prop = entity instanceof StudioEntity studioEntity && !studioEntity.hasBox();
        culled = entity;
        BEYOND.remove(entity);
        // distance first, before anything is measured: every entity in the level is asked every frame. Past it, only
        // renderers never culled by distance are drawn (Unreal's bNeverDistanceCull), not the entity's own model
        boolean beyond = !prop && !entity.shouldRender(camX, camY, camZ);
        if (beyond && !(anyNeverDistanceCulled(entity) && drawsPrefabs(entity))) {
            return entity.noCulling ? null : false;
        }
        // vanilla's never-culled entity stays so; its renderers' draw distances still hold
        if (entity.noCulling && !prop) {
            culledBy = null;
            cullingBox(entity);
            if (beyond) {
                BEYOND.add(entity);
                return true;
            }
            return null;
        }
        culledBy = frustum;
        AABB box = cullingBox(entity);
        Flags flags = FLAGS.get(entity);
        if (prop) {
            if (box == NOT_CULLED) {
                beyond = !entity.shouldRender(camX, camY, camZ);
            } else {
                double dx = entity.getX() - camX, dy = entity.getY() - camY, dz = entity.getZ() - camZ;
                double range = Math.max(1.0, box.getSize()) * 64.0 * Entity.getViewScale();
                beyond = dx * dx + dy * dy + dz * dz >= range * range;
            }
        }
        if (beyond) {
            if (flags == null || !flags.neverDistanceCull) {
                return false;
            }
            BEYOND.add(entity);
        }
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
        if (frustum.isVisible(seen)) {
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
     * How an entity's renderers are culled as it is drawn: the frustum it was culled by (none for an entity vanilla
     * never culls), and whether it is drawn past its distance, for its never-distance-culled renderers only.
     */
    public record Cull(@Nullable Frustum frustum, boolean beyondReach) {}

    /**
     * In the world as just culled; in a shader pack's shadow pass by the frustum the pack culls its entities by, so a
     * renderer whose shadow cannot fall in view is not drawn into the map (Unreal culls a shadow's casters a primitive
     * at a time, {@code GatherShadowPrimitives}); null elsewhere (an inventory doll).
     */
    @Nullable
    public static Cull cullFor(Entity entity, boolean shadowPass) {
        if (shadowPass) {
            cullingBox(entity);
            // as in the picture, vanilla's never-culled entity has no frustum for its renderers to be culled by
            boolean prop = entity instanceof StudioEntity studio && !studio.hasBox();
            return new Cull(entity.noCulling && !prop ? null : shadowFrustum(), BEYOND.contains(entity));
        }
        return culled == entity ? new Cull(culledBy, BEYOND.contains(entity)) : null;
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
    }

    /**
     * How a tree standing in the level by itself is culled, as a prop with no box of its own is
     * ({@link #shouldRender}): what it draws seen as far as it is big, the whole tree by the frustum, then each renderer
     * by {@link #drawn}. Null when none of it is drawn. A tree something of which cannot say where it draws is left to
     * its renderers' own draw distances: there is no entity's box to measure it by instead.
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
        if (!walk(instance.root(), at.x, at.y, at.z, false) || !known) {
            return new Cull(frustum, false);
        }
        AABB box = new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]);
        double range = Math.max(1.0, box.getSize()) * 64.0 * Entity.getViewScale();
        boolean beyond = at.distanceToSqr(camera) >= range * range;
        if (beyond && !neverDistanceCull) {
            return null;
        }
        if (frustum != null && !neverCulled && !frustum.isVisible(box.inflate(0.5))) {
            return null;
        }
        return new Cull(frustum, beyond);
    }

    /** Drawn past its distance for its never-distance-culled renderers alone: its own model is not drawn then. */
    public static boolean drawnBeyondReach(Entity entity) {
        return BEYOND.contains(entity) && (culled == entity || IrisCompat.isShadowPass());
    }

    /**
     * Whether a renderer is drawn as {@code cull} has its entity drawn: within its draw distances as Unreal measures
     * them ({@link BoundsSettings#drawnAt}) and in the frustum unless never culled. One with no bounds this frame is
     * never frustum-culled and is measured to its object.
     */
    public static boolean drawn(ESComponent component, Cull cull) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (cull.beyondReach() && (settings == null || !settings.neverDistanceCull)) {
            return false;
        }
        Seen seen = COMPONENTS.get(component);
        if (settings != null && settings.cullsByDistance()) {
            Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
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
            if (distance >= 0
                    && !settings.drawnAt(Math.max(0, distance - radius), distance + radius, Entity.getViewScale())) {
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
     * A renderer's box this frame, grown a little for the frustum, and the radius of the ball round the ungrown box.
     */
    private record Seen(AABB box, double radius) {}

    /**
     * {@link #drawn} in an editor view: its frustum and draw distances, both from the view's own matrices as they are
     * when it draws (its model-view and projection), with the tree placed by {@code poseStack}.
     */
    public static boolean drawnInEditor(ESComponent component, PoseStack poseStack) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        boolean byDistance = settings != null && settings.cullsByDistance();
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
        double distance = VIEWED_AT.distance(VIEW_EYE);
        return settings.drawnAt(Math.max(0, distance - radius), distance + radius, Entity.getViewScale());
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

    /** What a renderer's box is grown by for the frustum, as {@link #walk} grows the world's. */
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
            frame = now;
            ENTITIES.clear();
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
            box = measure(entity);
            ENTITIES.put(entity, box);
            if (neverCulled || neverDistanceCull) {
                FLAGS.put(entity, new Flags(neverCulled, neverDistanceCull));
            }
        }
        return box;
    }

    private record Flags(boolean neverCulled, boolean neverDistanceCull) {}

    private static final Map<Entity, Flags> FLAGS = new IdentityHashMap<>();
    private static boolean neverCulled, neverDistanceCull;
    /** Where a renderer with no bounds sits, for its draw distances. */
    private static final Map<ESComponent, Vec3> PLACES = new IdentityHashMap<>();
    /** Entities drawn this frame past their distance, for their never-distance-culled renderers. */
    private static final Set<Entity> BEYOND = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Whether its renderer draws its prefabs ({@code ESMountRenderer}): for any other, being drawn past its distance
     * would draw its whole vanilla model and none of ours.
     */
    private static boolean drawsPrefabs(Entity entity) {
        return entity instanceof StudioEntity
                || Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity)
                        instanceof LivingEntityRenderer<?, ?>;
    }

    private static boolean anyNeverDistanceCulled(Entity entity) {
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        if (handle == null) {
            return false;
        }
        for (ESMount mount : IESEntity.of(entity).esMounts()) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance != null && !mount.hidesSelfRender() && neverDistanceCulled(instance.root())) {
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
        List<ESMount> mounts = IESEntity.of(entity).esMounts();
        for (ESMount mount : mounts) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance == null || mount.hidesSelfRender()) {
                continue;
            }
            instance.hostToWorld(TO_WORLD, partialTicks, ox, oy, oz);
            grown |= walk(instance.root(), ox + drawn.x, oy + drawn.y, oz + drawn.z, grown);
        }
        // a body with a box of its own is culled by it and what is known; a prop with none, only when all is known
        if (!known && !hasOwn) {
            return NOT_CULLED;
        }
        return grown ? new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]) : own;
    }

    /** Grows {@link #GROWN} by every renderer {@code PrefabRenderWalk} would draw; whether it grew. */
    private static boolean walk(ESObject object, double ox, double oy, double oz, boolean started) {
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
                if (settings != null && settings.cullsByDistance() && component.owner() != null) {
                    PLACES.put(component, placeOf(component.owner(), ox, oy, oz));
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
            // grown a little, as the entity's is: a renderer at the frustum's edge is not lost a frame early
            double xs = world.getXsize(), ys = world.getYsize(), zs = world.getZsize();
            COMPONENTS.put(component, new Seen(world.inflate(0.25), Math.sqrt(xs * xs + ys * ys + zs * zs) / 2));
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
            grew |= walk(children.get(i), ox, oy, oz, started || grew);
        }
        return grew;
    }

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
