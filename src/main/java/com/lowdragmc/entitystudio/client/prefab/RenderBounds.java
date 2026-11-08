package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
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
 * entity drawn at all a renderer out of view is skipped ({@link #inView}), as Unreal culls a primitive at a time. A prop
 * with no box of its own is culled by what it draws, and seen as far as that is big — vanilla's rule for a box.
 *
 * <p>Asked by vanilla's culling ({@code EntityRenderer.shouldRender}) once a frame per entity, on the render thread. A
 * renderer that cannot say where it draws — an effect, an interface drawn at its own size — is never skipped, and its
 * entity never culled, as one with no box was before.
 */
public final class RenderBounds {

    /** Not culled when something cannot say: what culling is asked of an entity whose box is that */
    private static final AABB NOT_CULLED = new AABB(0, 0, 0, 0, 0, 0);

    private static int frame = Integer.MIN_VALUE;
    private static final Map<Entity, AABB> ENTITIES = new IdentityHashMap<>();
    private static final Map<ESComponent, AABB> COMPONENTS = new IdentityHashMap<>();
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
        boolean prop = entity instanceof StudioEntity studioEntity && !studioEntity.hasBox();
        // vanilla's never-culled entity — a mod's boss, a display — stays so; a prop's is ours, for having no box
        if (entity.noCulling && !prop) {
            return null;
        }
        culled = entity;
        culledBy = frustum;
        // too far as vanilla measures it before anything is measured: every entity in the level is asked every frame
        if (!prop && !entity.shouldRender(camX, camY, camZ)) {
            return false;
        }
        AABB box = cullingBox(entity);
        if (box == NOT_CULLED) {
            return entity.shouldRender(camX, camY, camZ);
        }
        if (prop) {
            double dx = entity.getX() - camX, dy = entity.getY() - camY, dz = entity.getZ() - camZ;
            double range = Math.max(1.0, box.getSize()) * 64.0 * Entity.getViewScale();
            if (dx * dx + dy * dy + dz * dz >= range * range) {
                return false;
            }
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
     * The frustum the entity was just culled by, while it is being drawn in the world — null anywhere else (an inventory
     * doll, the editor, a shadow pass): its renderers are skipped against it ({@link #inView}).
     */
    @Nullable
    public static Frustum frustumFor(Entity entity) {
        return culled == entity ? culledBy : null;
    }

    /** Done drawing the entity, or the level's entities: what was culled no longer says where anything is drawn. */
    public static void forget() {
        culled = null;
        culledBy = null;
    }

    /** Whether a renderer is in the frustum this frame; one whose bounds were not taken this frame, or cannot be, is. */
    public static boolean inView(ESComponent component, Frustum frustum) {
        AABB box = COMPONENTS.get(component);
        return box == null || frustum.isVisible(box);
    }

    /**
     * The entity's box for culling this frame: its own grown by every renderer of the prefabs it carries and draws, each
     * where it draws now — {@link #NOT_CULLED} when one cannot say.
     */
    public static AABB cullingBox(Entity entity) {
        int now = ESFrameDriver.frame();
        if (now != frame) {
            frame = now;
            ENTITIES.clear();
            COMPONENTS.clear();
        }
        AABB box = ENTITIES.get(entity);
        if (box == null) {
            box = measure(entity);
            ENTITIES.put(entity, box);
        }
        return box;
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
            BOX.reset();
            if (!ComponentDrawers.bounds(component, BOX)) {
                known = false;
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
            COMPONENTS.put(component, world.inflate(0.25));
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
