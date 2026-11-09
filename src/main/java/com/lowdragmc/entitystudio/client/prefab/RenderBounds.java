package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What an entity carrying prefabs is culled by</b> — Unreal's primitive components' bounds (doc 62): each renderer says
 * where it draws ({@link IComponentDrawer#bounds}), its entity is culled by its own box grown by all of them, and inside an
 * entity drawn at all a renderer out of view or out of its draw distances is skipped ({@link #drawn}), as Unreal culls a
 * primitive at a time. A prop with no box of its own is culled by what it draws, and seen as far as that is big —
 * vanilla's rule for a box. What each renderer asks of it is its {@link BoundsSettings} (§7).
 *
 * <p>Asked by vanilla's culling ({@code EntityRenderer.shouldRender}) once a frame per entity, on the render thread. A
 * renderer that cannot say where it draws — an effect, an interface drawn at its own size — is never skipped for the
 * frustum, only for its draw distances (measured to its object), and keeps a prop with no box of its own from being
 * culled, as one with no box was before — until it is given a box of its own.
 */
public final class RenderBounds {

    /** Not culled when something cannot say: what culling is asked of an entity whose box is that */
    private static final AABB NOT_CULLED = new AABB(0, 0, 0, 0, 0, 0);

    private static int frame = Integer.MIN_VALUE;
    private static final Map<Entity, AABB> ENTITIES = new IdentityHashMap<>();
    private static final Map<ESComponent, Seen> COMPONENTS = new IdentityHashMap<>();
    private static final RenderBox BOX = new RenderBox();
    private static final Matrix4f TO_WORLD = new Matrix4f();
    private static final Vector3f CORNER = new Vector3f();
    private static final double[] GROWN = new double[6];
    private static boolean known;

    /** The entity the frustum below culled last, and the frustum: what its renderers are skipped against while drawn */
    @Nullable
    private static Entity culled;
    @Nullable
    private static Frustum culledBy;

    private RenderBounds() {
    }

    /**
     * Vanilla's {@code EntityRenderer.shouldRender} for an entity carrying prefabs: its distance as vanilla takes it — one
     * with no box of its own as far as what it draws is big — and its own box grown by where its renderers draw, in the
     * frustum. Null for an entity carrying none: vanilla's own answer.
     */
    @Nullable
    public static Boolean shouldRender(Entity entity, Frustum frustum, double camX, double camY, double camZ) {
        if (!(entity instanceof IESEntity studio) || !studio.hasESContent()) {
            return null;
        }
        rollFrame();
        boolean prop = entity instanceof StudioEntity studioEntity && !studioEntity.hasBox();
        culled = entity;
        BEYOND.remove(entity);
        // too far as vanilla measures it, asked before anything is measured — every entity in the level is asked every
        // frame — unless a renderer of it is never culled by distance (Unreal's bNeverDistanceCull): drawn for those
        // alone then ({@link #drawn}, and not its own model: ESMountRenderer)
        boolean beyond = !prop && !entity.shouldRender(camX, camY, camZ);
        if (beyond && !anyNeverDistanceCulled(entity)) {
            return entity.noCulling ? null : false;
        }
        // vanilla's never-culled entity — a mod's boss, a display — stays so, its renderers drawn whatever the frustum
        // says; their own draw distances still hold ({@link #drawn}). A prop's is ours, for having no box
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
        // one that cannot say keeps it drawn, and a renderer never culled for being out of view — Minecraft's noCulling
        if (box == NOT_CULLED || flags != null && flags.neverCulled) {
            return true;
        }
        AABB seen = box.inflate(0.5);
        if (seen.hasNaN() || seen.getSize() == 0.0) {
            seen = new AABB(entity.getX() - 2.0, entity.getY() - 2.0, entity.getZ() - 2.0, entity.getX() + 2.0,
                    entity.getY() + 2.0, entity.getZ() + 2.0);
        }
        if (frustum.isVisible(seen)) {
            return true;
        }
        // vanilla's rope: drawn by the leashed entity, so in view whenever what holds it is
        if (entity instanceof net.minecraft.world.entity.Leashable leashed) {
            Entity holder = leashed.getLeashHolder();
            return holder != null && frustum.isVisible(holder.getBoundingBoxForCulling());
        }
        return false;
    }

    /**
     * <b>How the world culls an entity's renderers as it draws them</b> ({@link #drawn}): the frustum it was culled by —
     * none in a shader pack's shadow pass, which is the world seen from elsewhere, nor for an entity vanilla never culls
     * — and whether it was drawn beyond its distance for a renderer that is never culled by distance, the rest of them
     * not drawn then.
     */
    public record Cull(@Nullable Frustum frustum, boolean beyondReach) {
    }

    /**
     * How the entity's renderers are culled as it is drawn now ({@link Cull}): in the world as it was just culled, and in
     * a shader pack's shadow pass by their draw distances; null anywhere else — an inventory doll, which draws what it is
     * given.
     */
    @Nullable
    public static Cull cullFor(Entity entity, boolean shadowPass) {
        if (shadowPass) {
            // ⚠️ measured here if not yet: a shader pack culls its shadow pass by a frustum of its own, perhaps without
            // asking vanilla's culling first
            cullingBox(entity);
            return new Cull(null, BEYOND.contains(entity));
        }
        return culled == entity ? new Cull(culledBy, BEYOND.contains(entity)) : null;
    }

    /** Done drawing the entity, or the level's entities: what was culled no longer says where anything is drawn. */
    public static void forget() {
        culled = null;
        culledBy = null;
    }

    /**
     * Whether the entity is being drawn in the world past its distance, for its renderers never culled by distance alone —
     * its own model is not drawn then ({@code ESMountRenderer}), as Unreal's {@code bNeverDistanceCull} keeps one primitive,
     * not its actor.
     */
    public static boolean drawnBeyondReach(Entity entity) {
        return BEYOND.contains(entity)
                && (culled == entity || com.lowdragmc.entitystudio.client.render.iris.IrisCompat.isShadowPass());
    }

    /**
     * Whether a renderer is drawn, as {@code cull} has its entity drawn: not beyond its entity's distance unless it is never
     * culled by distance; within its draw distances, as Unreal measures them ({@link BoundsSettings#drawnAt}: the ball
     * round its bounds, from the camera, times Minecraft's Entity Distance); and in the frustum, unless it is never culled.
     * One whose bounds were not taken this frame, or cannot be, is never skipped for the frustum, and is measured to where
     * its object is.
     */
    public static boolean drawn(ESComponent component, Cull cull) {
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (cull.beyondReach() && (settings == null || !settings.neverDistanceCull)) {
            return false;
        }
        Seen seen = COMPONENTS.get(component);
        if (settings != null && settings.cullsByDistance()) {
            net.minecraft.world.phys.Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double distance = -1, radius = 0;
            if (seen != null) {
                AABB box = seen.box();
                distance = Math.sqrt(eye.distanceToSqr((box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2,
                        (box.minZ + box.maxZ) / 2));
                radius = seen.radius();
            } else {
                net.minecraft.world.phys.Vec3 at = PLACES.get(component);
                if (at != null) {
                    distance = eye.distanceTo(at);
                }
            }
            if (distance >= 0 && !settings.drawnAt(Math.max(0, distance - radius), distance + radius,
                    Entity.getViewScale())) {
                return false;
            }
        }
        Frustum frustum = cull.frustum();
        return frustum == null || seen == null || settings != null && settings.neverCulled
                || frustum.isVisible(seen.box());
    }

    /** A renderer's box this frame, grown a little for the frustum, and the radius of the ball round it as it is */
    private record Seen(AABB box, double radius) {
    }

    /**
     * Whether a renderer is drawn in an editor's view by its draw distances, as the world draws it
     * ({@link BoundsSettings#drawnAt}) — measured from the view's own eye, its model-view's, which is the editor's camera
     * or a camera's preview: a preview hides what the game would. One that cannot say how big it is is measured to its
     * object, as in the world.
     */
    public static boolean drawnInEditor(ESComponent component, com.mojang.blaze3d.vertex.PoseStack poseStack) {
        if (!(component instanceof BoundedRenderer bounded) || !bounded.boundsSettings().cullsByDistance()) {
            return true;
        }
        Matrix4f pose = poseStack.last().pose();
        double radius = 0;
        if (boxOf(component, VIEWED) && !VIEWED.isEmpty()) {
            pose.transformPosition((VIEWED.minX + VIEWED.maxX) / 2, (VIEWED.minY + VIEWED.maxY) / 2,
                    (VIEWED.minZ + VIEWED.maxZ) / 2, VIEWED_AT);
            float sx = VIEWED.maxX - VIEWED.minX, sy = VIEWED.maxY - VIEWED.minY, sz = VIEWED.maxZ - VIEWED.minZ;
            Vector3f scale = pose.getScale(CORNER);
            radius = Math.sqrt(sx * sx + sy * sy + sz * sz) / 2 * Math.max(scale.x, Math.max(scale.y, scale.z));
        } else if (component.owner() != null) {
            org.joml.Matrix4fc local = component.owner().transform().localToWorld();
            pose.transformPosition(local.m30(), local.m31(), local.m32(), VIEWED_AT);
        } else {
            return true;
        }
        com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix().invert(EYE_FROM).getTranslation(CORNER);
        double distance = VIEWED_AT.distance(CORNER);
        return bounded.boundsSettings().drawnAt(Math.max(0, distance - radius), distance + radius,
                Entity.getViewScale());
    }

    private static final RenderBox VIEWED = new RenderBox();
    private static final Vector3f VIEWED_AT = new Vector3f();
    private static final Matrix4f EYE_FROM = new Matrix4f();

    /** Forgets the last frame's boxes once a new frame asks. */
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

    /**
     * The entity's box for culling this frame: its own grown by every renderer of the prefabs it carries and draws, each
     * where it draws now — {@link #NOT_CULLED} when one cannot say.
     */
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

    /** What an entity's renderers asked of its culling this frame: never culled for being out of view, or for distance */
    private record Flags(boolean neverCulled, boolean neverDistanceCull) {
    }

    private static final Map<Entity, Flags> FLAGS = new IdentityHashMap<>();
    private static boolean neverCulled, neverDistanceCull;
    /** Where a renderer that cannot say how big it is draws, for its draw distances: its object's place in the level */
    private static final Map<ESComponent, net.minecraft.world.phys.Vec3> PLACES = new IdentityHashMap<>();
    /** The entities drawn this frame beyond their distance, for a renderer never culled by distance — only those drawn */
    private static final java.util.Set<Entity> BEYOND = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    /** Whether any renderer the entity draws is never culled by distance — asked before anything is measured. */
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
            if (component.isEnabled() && component instanceof BoundedRenderer bounded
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
        // ⚠️ before a pose is read, as the draw waits: the frame's animation workers may still be writing them
        com.lowdragmc.entitystudio.client.runtime.ESAnimParallel.await();
        float partialTicks = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        double ox = entity.getX(), oy = entity.getY(), oz = entity.getZ();
        // where it is drawn: the mover's smoothing of a correction moves it off where it is (EntityRenderDispatcherMixin)
        net.minecraft.world.phys.Vec3 drawn = com.lowdragmc.entitystudio.client.runtime.MoverVisualOffset.of(entity,
                partialTicks);
        List<ESMount> mounts = IESEntity.of(entity).esMounts();
        for (ESMount mount : mounts) {
            PrefabInstance instance = handle.instance(mount.id());
            if (instance == null || mount.hidesSelfRender()) {
                continue;
            }
            instance.hostToWorld(TO_WORLD, partialTicks, ox, oy, oz);
            grown |= walk(instance.root(), ox + drawn.x, oy + drawn.y, oz + drawn.z, grown);
        }
        // something that cannot say keeps a prop from being culled at all, as it never was; a body with a box of its own is
        // culled by the box and what is known, as it was by the box alone
        if (!known && !hasOwn) {
            return NOT_CULLED;
        }
        return grown ? new AABB(GROWN[0], GROWN[1], GROWN[2], GROWN[3], GROWN[4], GROWN[5]) : own;
    }

    /** Every renderer the walk draws, as {@code PrefabRenderWalk} decides what it draws. Whether it grew the box. */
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
                // a renderer whose box came out as no number is drawn, as one that cannot say
                known = false;
                continue;
            }
            // kept grown a little, as the entity's is: a renderer at the frustum's edge is not lost a frame early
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
     * <b>The box a renderer is culled by</b>, in its tree's space: a box of its own when it has one (Unity's renderer
     * bounds, Niagara's Fixed Bounds), else where it draws ({@link ComponentDrawers#bounds}), grown about its middle by
     * its bounds scale — what the world culls it by, and what the editor draws for it. False when it cannot say.
     */
    public static boolean boxOf(ESComponent component, RenderBox out) {
        out.reset();
        BoundsSettings settings = component instanceof BoundedRenderer bounded ? bounded.boundsSettings() : null;
        if (settings != null && settings.useCustomBounds) {
            ESObject owner = component.owner();
            if (owner != null) {
                Vector3f c = settings.customCenter, s = settings.customSize;
                out.add(customSpace(component, owner), c.x - s.x / 2, c.y - s.y / 2, c.z - s.z / 2,
                        c.x + s.x / 2, c.y + s.y / 2, c.z + s.z / 2);
            }
        } else if (!ComponentDrawers.bounds(component, out)) {
            return false;
        }
        if (settings != null) {
            out.scale(settings.boundsScale);
        }
        return true;
    }

    /**
     * The space a renderer's own box is in: its object's — a skinned mesh's root bone's, which carries what it draws while
     * its object stays where the rig is, as Unity's {@code SkinnedMeshRenderer} bounds are its root bone's.
     */
    private static org.joml.Matrix4fc customSpace(ESComponent component, ESObject owner) {
        if (component instanceof com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent skinned) {
            Matrix4f[] bones = skinned.boneMatrices();
            com.lowdragmc.entitystudio.core.mesh.Mesh mesh = skinned.mesh();
            if (bones != null && mesh != null) {
                int joint = SkinBounds.rootJoint(skinned, mesh);
                if (joint < bones.length) {
                    return bones[joint];
                }
            }
        }
        return owner.transform().localToWorld();
    }

    /** Where {@code object} is in the level. */
    private static net.minecraft.world.phys.Vec3 placeOf(ESObject object, double ox, double oy, double oz) {
        org.joml.Matrix4fc local = object.transform().localToWorld();
        TO_WORLD.transformPosition(local.m30(), local.m31(), local.m32(), CORNER);
        return new net.minecraft.world.phys.Vec3(ox + CORNER.x, oy + CORNER.y, oz + CORNER.z);
    }

    /** {@link #BOX}, in its tree's space, as a box in the level about its eight corners. */
    private static AABB toWorld(double ox, double oy, double oz) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int corner = 0; corner < 8; corner++) {
            TO_WORLD.transformPosition((corner & 1) == 0 ? BOX.minX : BOX.maxX, (corner & 2) == 0 ? BOX.minY : BOX.maxY,
                    (corner & 4) == 0 ? BOX.minZ : BOX.maxZ, CORNER);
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
