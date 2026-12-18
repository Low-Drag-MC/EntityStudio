package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.LevelThreads;
import com.lowdragmc.minebox3d.mc.entity.EntityCollisions;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.natives.NativeLibrary;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastHits;
import com.lowdragmc.minebox3d.physics.Filter;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Overlaps;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Collision queries in MineBox3D (doc 56 §19): the volumes go into the level's own physics world, so one cast meets a
 * hurt box and whatever else that world holds.
 *
 * <p>Each volume is a kinematic sensor. A sensor makes no contacts — a hurt box pushes nothing, and MineBox3D's entity
 * collision passes through sensors — while every query reports it; kinematic, so the terrain streamer and the entity
 * proxies leave it alone. Nothing here steps the world: the level's physics does, and a volume nobody moves stays
 * where it was put.
 *
 * <p>ES's channel bits are not MineBox3D's categories. ES numbers its channels by id, so two machines agree whatever
 * order their mods loaded in, and a new channel renumbers the rest; MineBox3D hands its categories out in registration
 * order for the life of the process, from bit 8 — its terrain and entity proxies are bits 1 and 2. Used as they were,
 * ES's bits made a hurt box terrain to anyone asking MineBox3D for terrain. So each ES channel registers a category of
 * its own, and a mask is translated where it crosses ({@link #nativeBits}).
 */
public final class MineBox3DBackend implements CollisionBackend {

    /** The smallest a volume's shape is made, in blocks: under a millimetre, nothing an author meant. */
    private static final float MIN_SIZE = 1.0E-3f;

    @Override
    public boolean isAvailable() {
        return NativeLibrary.isLoaded() || NativeLibrary.tryLoad();
    }

    @Override
    public String describe() {
        return isAvailable() ? "MineBox3D, in each level's own physics world" : "MineBox3D, natives not loaded";
    }

    @Nullable
    @Override
    public World createWorld(Level level) {
        try {
            LevelPhysics physics = LevelPhysics.of(level);
            return physics == null ? null : new QueryWorld(physics.world(), level, physics);
        } catch (WrongThreadException wrong) {
            WarnOnce.warn(
                    "collision-world-thread",
                    "a collision world was asked for off its level's thread "
                            + "({}); that level's colliders will not be hittable",
                    Thread.currentThread().getName());
            return null;
        }
    }

    @Override
    public boolean hasRigidBodies(Level level) {
        return LevelThreads.isLevelThread(level) && LevelPhysics.existing(level) != null;
    }

    /** Queries in a physics world of the caller's own, which it steps and closes — a test's. */
    public static World over(PhysicsWorld world) {
        return new QueryWorld(world, null, null);
    }

    // ---- ES channels as MineBox3D categories ----

    /** Per ES bit, the category its channel registered; as of a channel registry version. */
    private record Categories(int version, long[] byBit) {}

    private static volatile Categories categories = new Categories(Integer.MIN_VALUE, new long[0]);

    /**
     * ES channel bits as MineBox3D category bits. {@code ~0} — a query that is nothing in particular — stays every
     * category; a channel MineBox3D had no category left for is none, and matches nothing.
     */
    public static long nativeBits(long esBits) {
        if (esBits == ~0L) {
            return ~0L;
        }
        Categories now = categories;
        if (now.version != CollisionChannels.version()) {
            now = rebuild();
        }
        long out = 0L;
        for (long rest = esBits; rest != 0L; rest &= rest - 1) {
            int bit = Long.numberOfTrailingZeros(rest);
            if (bit < now.byBit.length) {
                out |= now.byBit[bit];
            }
        }
        return out;
    }

    private static synchronized Categories rebuild() {
        // the version before the ids: a channel registered in between leaves this one stale, built again next call
        int version = CollisionChannels.version();
        if (categories.version == version) {
            return categories;
        }
        List<String> ids = CollisionChannels.ids();
        long[] byBit = new long[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            try {
                byBit[i] = CollisionCategories.register(queryKey(id));
            } catch (IllegalStateException full) {
                WarnOnce.warn(
                        "collision-category-" + id,
                        "MineBox3D has no collision category left for the "
                                + "channel '{}' — its volumes cannot be found",
                        id);
            }
        }
        Categories built = new Categories(version, byBit);
        categories = built;
        return built;
    }

    /** The MineBox3D category a query channel's volumes are in, by name. */
    static ResourceLocation queryKey(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null
                ? key
                : ResourceLocation.fromNamespaceAndPath(
                        EntityStudio.MODID, "channel/" + Integer.toHexString(id.hashCode()));
    }

    private static QueryFilter filter(long queryChannel, long targetMask) {
        return new QueryFilter(nativeBits(queryChannel), nativeBits(targetMask));
    }

    private static long physicsBodyBit() {
        return CollisionChannels.bit(CollisionChannels.PHYSICS_BODY_ID);
    }

    /**
     * Whether the physics moves {@code body} — on a client, whether the server's does. Only such a body is a rigid body
     * here: a kinematic deck or a static platform is Unreal's WorldDynamic / WorldStatic, not its PhysicsBody, and met as
     * one a low swing by somebody standing on a deck was cut where it started.
     */
    private static boolean simulated(com.lowdragmc.minebox3d.physics.Body body) {
        return SyncedBodies.isReplica(body) ? SyncedBodies.isDynamicOnServer(body) : body.type() == BodyType.DYNAMIC;
    }

    /**
     * The shape as MineBox3D's geometry at its own origin, no size under {@link ShapeGeometry#MIN_SIZE}: a shape of no
     * size is one no query can meet, and MineBox3D refuses one — with an exception, where a script's zero or
     * not-a-number radius should cost nothing. Null for a mesh whose triangles are not here.
     */
    @Nullable
    private static Geometry geometry(EsShape shape) {
        return ShapeGeometry.of(shape, null);
    }

    /**
     * {@code rotation} as MineBox3D takes it — of unit length; one with no direction is none. Into {@code dest} when it
     * is not already.
     */
    private static Quaternionf unit(Quaternionf rotation, Quaternionf dest) {
        float lengthSquared = rotation.lengthSquared();
        if (Math.abs(lengthSquared - 1f) <= 1.0E-4f) {
            return rotation;
        }
        return lengthSquared > 1.0E-12f && Float.isFinite(lengthSquared)
                ? dest.set(rotation).normalize()
                : dest.identity();
    }

    /**
     * One level's volumes, in its physics world, and the queries asked of them. A shape that is not one of the volumes is
     * met as a rigid body ({@link PhysicsBody}) when the query asks for {@code es:physics_body}, the shape is in that
     * category — every body made with MineBox3D's default filter is; terrain and entity proxies, in their own, are not —
     * and the physics moves its body ({@link #simulated}). A sensor of somebody else's is a region, not a body, and is
     * not met.
     */
    private static final class QueryWorld implements World {

        private final PhysicsWorld world;

        @Nullable
        private final Level level;
        /** shape id → the collider that owns it; a shape that is not here is not ours */
        private final Map<Long, Object> owners = new HashMap<>();
        /** every volume still open, so that closing this closes them */
        private final List<QueryBody> bodies = new ArrayList<>();

        private final List<SolidBody> solids = new ArrayList<>();
        private final CastHits hits = new CastHits();
        private final Overlaps overlaps = new Overlaps();
        private final Vector3d point = new Vector3d();
        private final Vector3f normal = new Vector3f();
        private final Quaternionf turn = new Quaternionf();
        private final Filter shapeFilter = new Filter();
        /** a cast is reporting: one asked from inside it gets hits of its own rather than this one's */
        private boolean casting;

        private boolean closed;

        /** The level's physics, told before each tick's steps; null for a world of a test's own */
        @Nullable
        private final LevelPhysics physics;

        private final LevelPhysics.TickListener stopUndriven = new LevelPhysics.TickListener() {
            @Override
            public void beforeSteps(LevelPhysics physics) {
                for (SolidBody solid : solids) {
                    solid.stopUnlessDriven();
                }
            }
        };

        QueryWorld(PhysicsWorld world, @Nullable Level level, @Nullable LevelPhysics physics) {
            this.world = world;
            this.level = level;
            this.physics = physics;
            if (physics != null) {
                physics.addTickListener(stopUndriven);
            }
        }

        /** Who a shape the query met is: a volume's owner, a rigid body when {@code bodies} are asked for, or null. */
        @Nullable
        private Object ownerOf(long shapeId, boolean bodies) {
            Object owner = owners.get(shapeId);
            if (owner != null || !bodies) {
                return owner;
            }
            Shape shape = world.shape(shapeId);
            if (shape == null
                    || !shape.isValid()
                    || shape.isSensor()
                    || (shape.filter(shapeFilter).categoryBits & nativeBits(physicsBodyBit())) == 0L
                    || !simulated(shape.body())) {
                return null;
            }
            return PhysicsBody.of(shape.body(), level);
        }

        /**
         * Whether there is a world to ask. The level's physics may close before this does — both go with the level, in
         * whichever order the two unload handlers run — and a closed world answers nothing rather than throwing.
         */
        private boolean usable() {
            return !closed && world.isOpen();
        }

        @Override
        public Body add(EsShape shape, long categoryBits, long maskBits, Object owner) {
            Geometry geometry = usable() ? geometry(shape) : null;
            if (geometry == null) {
                return NoCollisionBackend.DEAD_BODY;
            }
            // asleep, and moved without waking (doc 56 §19.9): awake, every collider that moved was stepped three
            // times a tick for nothing a query needs — 0.85 µs a tick each
            com.lowdragmc.minebox3d.physics.Body body = world.createBody(
                    new BodyDef().type(BodyType.KINEMATIC).awake(false).name("es:collider"));
            // what a kinematic body wants already; said, because a hurt box streaming terrain is a cost per mob
            LevelBodies.setNeedsTerrain(body, false);
            LevelBodies.setPushedByEntities(body, false);
            ShapeDef def = new ShapeDef().sensor(true);
            def.filter.categoryBits = nativeBits(categoryBits);
            def.filter.maskBits = nativeBits(maskBits);
            Shape made = body.createShape(def, geometry);
            owners.put(made.id(), owner);
            QueryBody handle = new QueryBody(this, body, made.id());
            bodies.add(handle);
            return handle;
        }

        @Override
        public List<Object> overlap(
                EsShape shape, double x, double y, double z, Quaternionf rotation, long queryChannel, long targetMask) {
            // a mesh is met, never what looks: Box3D's queries take convex shapes only
            Geometry geometry = usable() && shape.canQuery() ? geometry(shape) : null;
            if (geometry == null) {
                return List.of();
            }
            int count = world.overlapShape(
                    geometry, x, y, z, unit(rotation, turn), filter(queryChannel, targetMask), overlaps);
            return overlapped(count, targetMask);
        }

        @Override
        public List<Object> overlapBounds(
                double minX,
                double minY,
                double minZ,
                double maxX,
                double maxY,
                double maxZ,
                long queryChannel,
                long targetMask) {
            if (!usable()) {
                return List.of();
            }
            int count =
                    world.overlapAABB(minX, minY, minZ, maxX, maxY, maxZ, filter(queryChannel, targetMask), overlaps);
            return overlapped(count, targetMask);
        }

        private List<Object> overlapped(int count, long targetMask) {
            boolean bodies = (targetMask & physicsBodyBit()) != 0L;
            List<Object> found = new ArrayList<>(Math.min(count, 4));
            for (int i = 0; i < count; i++) {
                Object owner = ownerOf(overlaps.shapeId(i), bodies);
                // a body of several shapes is one thing found
                if (owner != null && (owner instanceof ColliderComponent || !found.contains(owner))) {
                    found.add(owner);
                }
            }
            return found;
        }

        @Override
        public void castAll(
                @Nullable EsShape shape,
                double ox,
                double oy,
                double oz,
                Quaternionf rotation,
                float tx,
                float ty,
                float tz,
                long queryChannel,
                long targetMask,
                CastSink sink) {
            if (!usable() || (shape != null && !shape.canQuery())) {
                return;
            }
            boolean nested = casting;
            CastHits out = nested ? new CastHits(2) : hits;
            QueryFilter filter = filter(queryChannel, targetMask);
            int count = shape == null
                    ? world.castRay(ox, oy, oz, tx, ty, tz, filter, out)
                    : world.castShape(
                            geometry(shape),
                            ox,
                            oy,
                            oz,
                            unit(rotation, nested ? new Quaternionf() : turn),
                            tx,
                            ty,
                            tz,
                            filter,
                            out);
            Vector3d at = nested ? new Vector3d() : point;
            Vector3f facing = nested ? new Vector3f() : normal;
            boolean bodies = (targetMask & physicsBodyBit()) != 0L;
            casting = true;
            try {
                for (int i = 0; i < count; i++) {
                    Object owner = out.isTerrain(i) ? null : ownerOf(out.shapeId(i), bodies);
                    if (owner != null && sink.hit(owner, out.point(i, at), out.normal(i, facing), out.fraction(i))) {
                        return;
                    }
                }
            } finally {
                casting = nested;
            }
        }

        void forget(QueryBody body) {
            if (closed) {
                return; // the world is closing and is walking the list itself
            }
            owners.remove(body.shapeId);
            bodies.remove(body);
        }

        @Nullable
        @Override
        public Solid addSolid(EsShape shape, long categoryBits, long maskBits, @Nullable Entity ignored) {
            Geometry geometry = usable() ? geometry(shape) : null;
            if (geometry == null) {
                return null;
            }
            com.lowdragmc.minebox3d.physics.Body body =
                    world.createBody(new BodyDef().type(BodyType.KINEMATIC).name("es:solid_collider"));
            LevelBodies.setNeedsTerrain(body, false);
            LevelBodies.setPushedByEntities(body, false);
            LevelBodies.setIgnoredEntity(body, ignored);
            ShapeDef def = new ShapeDef();
            def.filter.categoryBits = categoryBits;
            def.filter.maskBits = maskBits;
            // what the level's bridge asks of a body that ignores an entity
            def.enableCustomFiltering = true;
            body.createShape(def, geometry);
            SolidBody handle = new SolidBody(this, body);
            solids.add(handle);
            return handle;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true; // before the walk, so each body's forget() leaves the list alone
            if (physics != null) {
                physics.removeTickListener(stopUndriven);
            }
            for (QueryBody body : List.copyOf(bodies)) {
                body.close();
            }
            for (SolidBody solid : List.copyOf(solids)) {
                solid.close();
            }
            bodies.clear();
            solids.clear();
            owners.clear();
        }
    }

    /** One volume. Its transform is written every tick it moves; its enabled flag is the pose-validity rule. */
    private static final class QueryBody implements Body {

        private final QueryWorld owner;
        private final com.lowdragmc.minebox3d.physics.Body body;
        private final long shapeId;
        private final Quaternionf turn = new Quaternionf();
        private boolean enabled = true;
        private boolean destroyed;

        QueryBody(QueryWorld owner, com.lowdragmc.minebox3d.physics.Body body, long shapeId) {
            this.owner = owner;
            this.body = body;
            this.shapeId = shapeId;
        }

        @Override
        public void setTransform(double x, double y, double z, Quaternionf rotation) {
            if (!destroyed && body.isValid()) {
                body.setTransform(x, y, z, unit(rotation, turn), false);
            }
        }

        @Override
        public void setEnabled(boolean enabled) {
            // the switch rebuilds the body's broad-phase entries: saying it twice is not free
            if (destroyed || enabled == this.enabled || !body.isValid()) {
                return;
            }
            this.enabled = enabled;
            body.setEnabled(enabled);
            if (enabled) {
                body.setAwake(false); // Box3D enables a body awake
            }
        }

        @Override
        public boolean isEnabled() {
            return !destroyed && body.isValid() && body.isEnabled();
        }

        @Override
        public void close() {
            if (destroyed) {
                return;
            }
            destroyed = true;
            owner.forget(this);
            // a world closed first took its bodies with it
            if (body.isValid()) {
                body.destroy();
            }
        }
    }

    /**
     * A collider's solid shape: kinematic, driven to its object each tick.
     *
     * <p>Driven by velocity, which Box3D keeps: a tick its collider did not drive it — its entity out of the ticking
     * range, untracked, its component not ticking — it would carry on at the last one's for good, through blocks and
     * whatever it pushes. So before each tick's steps one not driven is stopped where it is.
     */
    private static final class SolidBody implements Solid {

        private final QueryWorld owner;
        private final com.lowdragmc.minebox3d.physics.Body body;
        private final Quaternionf turn = new Quaternionf();
        private boolean enabled = true;
        private boolean destroyed;
        /** Driven since the last steps */
        private boolean driven;
        /** Has a velocity a step would carry it on with */
        private boolean moving;
        /** What its shapes were last told; null before they were */
        @Nullable
        private CanBeCharacterBase stepUpOn;

        SolidBody(QueryWorld owner, com.lowdragmc.minebox3d.physics.Body body) {
            this.owner = owner;
            this.body = body;
        }

        @Override
        public void teleport(double x, double y, double z, Quaternionf rotation) {
            if (!destroyed && body.isValid()) {
                body.setTransform(x, y, z, unit(rotation, turn), false);
                stop();
                driven = true;
            }
        }

        @Override
        public void moveTo(double x, double y, double z, Quaternionf rotation, float seconds) {
            if (!destroyed && body.isValid()) {
                body.setTargetTransform(x, y, z, unit(rotation, turn), seconds);
                driven = true;
                moving = true;
            }
        }

        @Override
        public Vector3d position(Vector3d dest) {
            return destroyed || !body.isValid() ? dest.set(Double.NaN) : body.position(dest);
        }

        @Override
        public void setCanCharacterStepUpOn(CanBeCharacterBase stepUpOn) {
            // asked every tick; the shapes are walked through the native side
            if (stepUpOn != this.stepUpOn && !destroyed && body.isValid()) {
                this.stepUpOn = stepUpOn;
                for (Shape shape : body.shapes()) {
                    EntityCollisions.setStepUpOn(shape, stepUpOn.stepUpOn());
                }
            }
        }

        void stopUnlessDriven() {
            if (!driven && moving && !destroyed && body.isValid()) {
                stop();
            }
            driven = false;
        }

        private void stop() {
            body.setLinearVelocity(0, 0, 0);
            body.setAngularVelocity(0, 0, 0);
            moving = false;
        }

        @Override
        public void setEnabled(boolean enabled) {
            if (destroyed || enabled == this.enabled || !body.isValid()) {
                return;
            }
            this.enabled = enabled;
            body.setEnabled(enabled);
        }

        @Override
        public void close() {
            if (destroyed) {
                return;
            }
            destroyed = true;
            if (!owner.closed) {
                owner.solids.remove(this);
            }
            if (body.isValid()) {
                body.destroy();
            }
        }
    }
}
