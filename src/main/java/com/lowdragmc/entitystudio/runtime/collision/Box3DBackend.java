package com.lowdragmc.entitystudio.runtime.collision;

import com.github.xpenatan.box3d.B3;
import com.github.xpenatan.box3d.B3Body;
import com.github.xpenatan.box3d.B3BodyDef;
import com.github.xpenatan.box3d.B3Capsule;
import com.github.xpenatan.box3d.B3Filter;
import com.github.xpenatan.box3d.B3Hull;
import com.github.xpenatan.box3d.B3QueryFilter;
import com.github.xpenatan.box3d.B3RayResult;
import com.github.xpenatan.box3d.B3Shape;
import com.github.xpenatan.box3d.B3ShapeDef;
import com.github.xpenatan.box3d.B3ShapeProxy;
import com.github.xpenatan.box3d.B3Sphere;
import com.github.xpenatan.box3d.B3Vec3;
import com.github.xpenatan.box3d.B3Vec3Array;
import com.github.xpenatan.box3d.B3Quat;
import com.github.xpenatan.box3d.B3World;
import com.github.xpenatan.box3d.B3WorldDef;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>The only class in this project that names a native type.</b> Box3D behind
 * {@link CollisionBackend} (doc 28 §6).
 *
 * <h2>The world is never stepped</h2>
 *
 * <p>Everything here is a <b>query</b>: the broad-phase tree is updated when a body's transform is
 * written, so a cast is answerable without simulating anything. Not stepping is what keeps the one
 * part of a physics engine with persistent state — contact solving, islands, sleeping — out of a
 * path two machines have to agree on, and it is why the settings below switch off everything that
 * only matters while stepping. Gravity is zero for the same reason: every body here is kinematic,
 * placed from a pose, and a body that could fall would be a bug rather than a feature.
 *
 * <p>The physics-bone world (doc 28 §7, P3) is the opposite of this one — real gravity, stepped
 * every frame — which is why it will be a second world rather than a second mode of this one.
 *
 * <h2>⚠️ Main thread only</h2>
 *
 * <p>Transforms may be computed in parallel; the write may not. Box3D's world is not safe against
 * concurrent mutation, and a native data race is a dead process rather than a wrong answer.
 */
public final class Box3DBackend implements CollisionBackend {

    private static Boolean nativesLoaded;

    /**
     * Loads the natives once, and never lets a failure out.
     *
     * <p>⚠️ <b>Both sides.</b> Hits are decided by the server, so a dedicated server needs this as
     * much as a client — and a dedicated server is the machine most likely not to have a native for
     * its platform (there is no linux-arm64 build). Failure is a {@code false} here and a degraded
     * backend upstairs, never a throw.
     */
    public static synchronized boolean ensureLoaded() {
        if (nativesLoaded != null) {
            return nativesLoaded;
        }
        nativesLoaded = false;
        try {
            // ⚠️ Ours, not JBox3DLoader's: its loader reads the library through Class.getResource,
            // which a named module does not expose. See Box3DNatives for the measurement.
            if (!Box3DNatives.load()) {
                return false;
            }
            installCallbacks();
            // 1 block = 1 metre. Every tolerance inside Box3D is scaled by this, so saying it once
            // here is what makes "0.01" mean a centimetre in the places we never look at.
            B3.SetLengthUnitsPerMeter(1f);
            nativesLoaded = true;
            EntityStudio.LOGGER.info("[es] Box3D {}.{}.{} loaded for collision queries",
                    B3.GetVersionMajor(), B3.GetVersionMinor(), B3.GetVersionRevision());
        } catch (Throwable t) {
            // Throwable: an UnsatisfiedLinkError is an Error, and it is the likely one
            EntityStudio.LOGGER.warn("[es] Box3D natives are unusable; collision queries are off", t);
        }
        return nativesLoaded;
    }

    /**
     * Sends Box3D's own asserts and logs into ours.
     *
     * <p>⚠️ <b>The point is the assert.</b> A native assertion's default is to abort the process —
     * no stack, no crash report, the game simply gone. This project met that failure once already
     * this month from a different native (doc 27 §9.8's GL abort), and the fix is the same: take
     * the callback so the thing that goes wrong is a log line.
     */
    private static void installCallbacks() {
        // ⚠️ Subclasses, not lambdas: the generated callbacks are native objects with a protected
        // method to override, and they must be held alive — a local that went out of scope would be
        // collected and the native side would call into freed memory.
        logCallback = new com.github.xpenatan.box3d.B3LogCallbackEm() {
            @Override
            protected void Log(String message) {
                EntityStudio.LOGGER.info("[box3d] {}", message);
            }
        };
        assertCallback = new com.github.xpenatan.box3d.B3AssertCallbackEm() {
            @Override
            protected boolean Assert(String condition, String file, int line) {
                EntityStudio.LOGGER.error("[box3d] assertion failed: {} at {}:{}",
                        condition, file, line);
                return false;   // false = do not break into the debugger; carry on
            }
        };
        B3.SetLogCallback(logCallback);
        B3.SetAssertCallback(assertCallback);
    }

    /**
     * ⚠️ <b>Built here and not in a field initialiser.</b> These are native objects: constructing
     * one calls into the library, so a {@code static final} would run at class-initialisation time —
     * which is <i>before</i> the loader in {@link #ensureLoaded()} has had a chance to run, and
     * fails with {@code UnsatisfiedLinkError} on the first touch of this class. Held afterwards
     * because the native side keeps the pointer: a local would be collected and called into.
     */
    private static com.github.xpenatan.box3d.B3LogCallbackEm logCallback;
    private static com.github.xpenatan.box3d.B3AssertCallbackEm assertCallback;

    @Override
    public boolean isAvailable() {
        return ensureLoaded();
    }

    @Override
    public String describe() {
        return ensureLoaded() ? "Box3D " + B3.GetVersionMajor() + "." + B3.GetVersionMinor() + "." + B3.GetVersionRevision()
                : "Box3D, natives not loaded";
    }

    @Nullable
    @Override
    public World createWorld() {
        if (!ensureLoaded()) {
            return null;
        }
        // ⚠️ Every call into this library is serialised — see CollisionBackend.NATIVE for the two
        // crashes that established that, both of which need a client and a server in one process.
        synchronized (NATIVE) {
            Box3DWorld made = new Box3DWorld();
            if (made.isValid()) {
                return made;
            }
            // ⚠️ Asked, rather than assumed from a count. A world is made per LEVEL, and a heavily
            // modded server has a lot of dimensions — but {@code B3.GetMaxWorldCount()} answers
            // zero, which is no answer at all, so there is no number to check against. What there
            // is, is the world telling us whether it came out usable; a level that cannot have one
            // degrades to no colliders instead of querying a broken world.
            EntityStudio.LOGGER.warn("[es] Box3D would not give another world — this level's "
                    + "colliders will not be hittable. Levels holding one so far: {}", LIVE_WORLDS);
            made.close();
            return null;
        }
    }

    /** How many worlds are open. Only for the message above, and for a test that makes several. */
    static int LIVE_WORLDS;

    /** The smallest a volume's body is made, in blocks: under a millimetre, nothing an author meant. */
    private static final float MIN_SIZE = 1.0E-3f;

    /** A query world: no gravity, no stepping, no sleeping, one thread. */
    private static final class Box3DWorld implements World {

        private final B3World world;
        /** shape id → the collider that owns it. Box3D hands back an id and nothing else. */
        private final Map<Long, Object> owners = new HashMap<>();
        /**
         * Every body still open on this world.
         *
         * <p>⚠️ So that closing the world closes them first. A {@code B3Body} handle outlives the
         * world it came from, and calling {@code Destroy()} on one afterwards is a use-after-free in
         * native code — a dead process, not an exception. Shutdown is exactly the moment both
         * orders happen, so the world takes responsibility for the ones still open.
         */
        private final List<Box3DBody> bodies = new ArrayList<>();
        /** Scratch, because a query on a hot path must not allocate — see the spike's numbers. */
        private final B3Vec3 tmpA = new B3Vec3();
        private final B3Vec3 tmpB = new B3Vec3();
        private final B3Vec3 tmpPoint = new B3Vec3();
        private final Vector3f corner = new Vector3f();
        /** The query shape's points. Eight is Box3D's own maximum, and a box's corner count. */
        private final B3Vec3Array proxyPoints = new B3Vec3Array(8);
        private final B3QueryFilter queryFilter = new B3QueryFilter();
        private boolean closed;

        Box3DWorld() {
            B3WorldDef def = new B3WorldDef();
            B3Vec3 noGravity = new B3Vec3(0f, 0f, 0f);
            def.SetGravity(noGravity);
            def.SetWorkerCount(1);
            def.SetEnableSleep(false);
            def.SetEnableContinuous(false);
            world = new B3World(def);
            // the world copies the def; these are ours to free, and every `new` here is a native
            // allocation rather than a Java one
            def.dispose();
            noGravity.dispose();
            if (world.IsValid()) {
                LIVE_WORLDS++;
            }
        }

        boolean isValid() {
            return world.IsValid();
        }

        @Override
        public Body add(EsShape shape, long categoryBits, long maskBits, Object owner) {
            B3BodyDef bodyDef = new B3BodyDef();
            // kinematic: moved by us, never by the solver, and unaffected by a gravity that is zero
            // anyway. Static would be cheaper and is the wrong word — these move every tick.
            bodyDef.SetType(B3.KinematicBody());
            B3Body body = world.CreateBody(bodyDef);

            B3ShapeDef shapeDef = new B3ShapeDef();
            B3Filter filter = new B3Filter();
            filter.SetCategoryBits(categoryBits);
            filter.SetMaskBits(maskBits);
            shapeDef.SetFilter(filter);
            // a sensor takes part in queries and generates no contacts — which is the whole of what
            // a hurt box is, and it stays true even if this world were ever stepped
            shapeDef.SetIsSensor(true);

            B3Hull hull = null;
            B3Shape created;
            // a body of no size is one no query can meet, and a hull of no size is not a hull
            float radius = Math.max(MIN_SIZE, shape.radius);
            switch (shape.kind) {
                case SPHERE -> {
                    B3Vec3 centre = new B3Vec3(0f, 0f, 0f);
                    B3Sphere sphere = new B3Sphere(centre, radius);
                    created = body.CreateSphereShape(shapeDef, sphere);
                    sphere.dispose();
                    centre.dispose();
                }
                case CAPSULE -> {
                    // ours is "a radius swept along local Y, halfHeight either way"; Box3D wants
                    // the two segment ends
                    B3Vec3 bottom = new B3Vec3(0f, -shape.halfHeight, 0f);
                    B3Vec3 top = new B3Vec3(0f, shape.halfHeight, 0f);
                    B3Capsule capsule = new B3Capsule(bottom, top, radius);
                    created = body.CreateCapsuleShape(shapeDef, capsule);
                    capsule.dispose();
                    top.dispose();
                    bottom.dispose();
                }
                case BOX -> {
                    // ⚠️ Box3D has no box primitive: a box is a hull, and a hull is a NEW_OBJECT
                    // that has to be destroyed with the body rather than rebuilt per tick.
                    hull = B3Hull.CreateBox(Math.max(MIN_SIZE, shape.halfExtents.x),
                            Math.max(MIN_SIZE, shape.halfExtents.y), Math.max(MIN_SIZE, shape.halfExtents.z));
                    created = body.CreateHullShape(shapeDef, hull);
                }
                default -> throw new IllegalStateException("unhandled shape " + shape.kind);
            }
            // ⚠️ Every `new B3X()` above allocates on the native side and is freed by nothing else.
            // Box3D copies a def into the object it creates, so these die here rather than with the
            // body — a collider added and removed per mount would otherwise leak on every mount.
            shapeDef.dispose();
            filter.dispose();
            bodyDef.dispose();

            long shapeId = created.GetId();
            // the wrapper is ours to free — the shape itself belongs to the body and goes with it
            created.dispose();
            owners.put(shapeId, owner);
            Box3DBody handle = new Box3DBody(this, body, shapeId, hull);
            bodies.add(handle);
            return handle;
        }

        @Nullable
        @Override
        public Hit castRay(Vector3f origin, Vector3f translation, long queryChannel, long targetMask) {
            if (closed) {
                return null;
            }
            tmpA.Set(origin.x, origin.y, origin.z);
            tmpB.Set(translation.x, translation.y, translation.z);
            aim(queryChannel, targetMask);
            B3RayResult result = world.CastRayClosest(tmpA, tmpB, queryFilter);
            return hitOf(result);
        }

        /**
         * Points the reusable filter at one question.
         *
         * <p>⚠️ Box3D tests <b>both</b> directions — {@code (a.category & b.mask) && (b.category &
         * a.mask)} — which is exactly the pair of questions a collision query has: does the volume
         * respond to this kind of query, and did the query want this kind of volume. Passing
         * {@code ~0} for the category, as this did at first, throws the first one away and makes
         * every collider's response table decorative.
         */
        private void aim(long queryChannel, long targetMask) {
            queryFilter.SetCategoryBits(queryChannel);
            queryFilter.SetMaskBits(targetMask);
        }

        @Nullable
        @Override
        public Hit castShape(EsShape shape, Vector3f origin, Quaternionf rotation,
                             Vector3f translation, long queryChannel, long targetMask) {
            if (closed) {
                return null;
            }
            tmpA.Set(origin.x, origin.y, origin.z);
            tmpB.Set(translation.x, translation.y, translation.z);
            aim(queryChannel, targetMask);
            if (shape.kind == EsShape.Kind.SPHERE) {
                // a sphere has no orientation and Box3D has a sweep for it that needs no proxy at
                // all — the one query shape that allocates nothing
                return hitOf(world.CastSphereClosest(tmpA, shape.radius, tmpB, queryFilter));
            }
            B3ShapeProxy proxy = proxyOf(shape, rotation);
            try {
                // initialOverlap = true: a sweep that starts already inside a body has hit it. The
                // alternative reads as "the sword was inside you when the window opened, so no".
                return hitOf(world.CastShapeClosest(tmpA, proxy, tmpB, queryFilter, true));
            } finally {
                proxy.dispose();
            }
        }

        @Override
        public List<Object> overlap(EsShape shape, Vector3f origin, Quaternionf rotation,
                                    long queryChannel, long targetMask) {
            if (closed) {
                return List.of();
            }
            tmpA.Set(origin.x, origin.y, origin.z);
            aim(queryChannel, targetMask);
            B3ShapeProxy proxy = proxyOf(shape, rotation);
            List<Object> found = new ArrayList<>(2);
            try {
                collector.into(found, owners);
                world.OverlapShapeWithCallback(tmpA, proxy, queryFilter, collector);
            } finally {
                collector.into(null, null);
                proxy.dispose();
            }
            return found;
        }

        @Override
        public void castAll(@Nullable EsShape shape, Vector3f origin, Quaternionf rotation,
                            Vector3f translation, long queryChannel, long targetMask,
                            CastSink sink) {
            if (closed) {
                return;
            }
            tmpA.Set(origin.x, origin.y, origin.z);
            tmpB.Set(translation.x, translation.y, translation.z);
            aim(queryChannel, targetMask);
            caster.into(sink, owners);
            try {
                if (shape == null) {
                    world.CastRay(tmpA, tmpB, queryFilter, caster);
                    return;
                }
                B3ShapeProxy proxy = proxyOf(shape, rotation);
                try {
                    world.CastShape(tmpA, proxy, tmpB, queryFilter, caster);
                } finally {
                    proxy.dispose();
                }
            } finally {
                caster.into(null, null);
            }
        }

        /** The one multi-hit caster, reused for the same reason as {@link Collector}. */
        private final Caster caster = new Caster();

        private static final class Caster extends com.github.xpenatan.box3d.B3CastResultCallbackEm {

            @Nullable
            private CastSink sink;
            @Nullable
            private Map<Long, Object> owners;
            private final Vector3f point = new Vector3f();
            private final Vector3f normal = new Vector3f();

            void into(@Nullable CastSink sink, @Nullable Map<Long, Object> owners) {
                this.sink = sink;
                this.owners = owners;
            }

            /**
             * Box3D's cast callback: the <b>return value steers the cast</b>, it is not a boolean.
             *
             * <pre>
             *   -1  ignore this one entirely and carry on at full range
             *    0  stop here
             *    f  carry on, but no further than fraction f
             *    1  carry on unclipped
             * </pre>
             *
             * <p>⚠️ That contract is Box2D v3's, which this is a port of, and it is not written down
             * in the IDL — so it is <b>asserted</b> rather than assumed:
             * {@code anOverlappingVolumeDoesNotStopACast} would go red if {@code -1} turned out to
             * mean something else.
             */
            @Override
            protected float ReportHit(com.github.xpenatan.box3d.B3CastResult result) {
                if (sink == null || owners == null) {
                    return 0f;
                }
                Object owner = owners.get(result.GetShapeId());
                if (owner == null) {
                    return -1f;   // a volume we no longer know: not a hit, and not a reason to stop
                }
                B3Vec3 p = result.GetPoint();
                B3Vec3 n = result.GetNormal();
                point.set(p.GetX(), p.GetY(), p.GetZ());
                normal.set(n.GetX(), n.GetY(), n.GetZ());
                float fraction = result.GetFraction();
                if (sink.hit(owner, point, normal, fraction)) {
                    return 0f;   // it blocks: nothing behind it is in the cast
                }
                // ⚠️ -1, not the fraction. Reporting an overlap must not clip the ray, or the
                // blocking volume behind it would never be reached — which is the whole reason
                // this call exists rather than the nearest-hit one.
                return -1f;
            }
        }

        /**
         * The one overlap collector, reused.
         *
         * <p>⚠️ A fresh callback per query would be a native object per query — the binding's
         * callbacks are {@code NEW_OBJECT}s, not lambdas — so this is held and re-aimed instead.
         * Aimed at {@code null} between queries so a stray native call cannot append to a list
         * somebody else is now reading.
         */
        private final Collector collector = new Collector();

        private static final class Collector
                extends com.github.xpenatan.box3d.B3OverlapResultCallbackEm {

            @Nullable
            private List<Object> into;
            @Nullable
            private Map<Long, Object> owners;

            void into(@Nullable List<Object> into, @Nullable Map<Long, Object> owners) {
                this.into = into;
                this.owners = owners;
            }

            @Override
            protected boolean ReportShape(long shapeId) {
                if (into != null && owners != null) {
                    Object owner = owners.get(shapeId);
                    if (owner != null) {
                        into.add(owner);
                    }
                }
                return true;   // keep going: an overlap wants everything, not the nearest
            }
        }

        /**
         * The swept or overlapped geometry as Box3D's proxy: a few points and a rounding radius.
         *
         * <p>⚠️ <b>The rotation lives in the points.</b> Every cast and overlap on the native side
         * takes a <i>position</i> and nothing else — there is no transform argument — so an oriented
         * query shape has to arrive already turned. Built from a {@code B3Hull} instead, as this
         * first was, the {@code rotation} argument was accepted and dropped, and every swept query
         * answered axis-aligned: silently wrong, and the one thing this layer exists not to be.
         *
         * <p>The points are written into a scratch array the world keeps, so the only native
         * allocation left on a query is the proxy itself.
         */
        private B3ShapeProxy proxyOf(EsShape shape, Quaternionf rotation) {
            return switch (shape.kind) {
                case SPHERE -> {
                    point(0, 0f, 0f, 0f, rotation);
                    yield new B3ShapeProxy(proxyPoints, 1, shape.radius);
                }
                case CAPSULE -> {
                    // the segment ends, turned: this is what makes a tail lying on its side sweep
                    // along its own length
                    point(0, 0f, -shape.halfHeight, 0f, rotation);
                    point(1, 0f, shape.halfHeight, 0f, rotation);
                    yield new B3ShapeProxy(proxyPoints, 2, shape.radius);
                }
                case BOX -> {
                    float x = shape.halfExtents.x;
                    float y = shape.halfExtents.y;
                    float z = shape.halfExtents.z;
                    int i = 0;
                    for (int sx = -1; sx <= 1; sx += 2) {
                        for (int sy = -1; sy <= 1; sy += 2) {
                            for (int sz = -1; sz <= 1; sz += 2) {
                                point(i++, sx * x, sy * y, sz * z, rotation);
                            }
                        }
                    }
                    yield new B3ShapeProxy(proxyPoints, 8, 0f);
                }
            };
        }

        /** One local point of the query shape, turned by its rotation, into the scratch array. */
        private void point(int index, float x, float y, float z, Quaternionf rotation) {
            corner.set(x, y, z);
            rotation.transform(corner);
            tmpPoint.Set(corner.x, corner.y, corner.z);
            proxyPoints.SetValue(index, tmpPoint);
        }

        @Nullable
        private Hit hitOf(@Nullable B3RayResult result) {
            // ⚠️ GetHit(), not a fraction test: a miss leaves the fraction at zero and the shape id
            // at whatever Box3D last wrote, so "fraction < 0" was really being saved by the owner
            // lookup below failing — which stops being true the moment a real shape gets id 0.
            if (result == null || !result.GetHit()) {
                return null;
            }
            Object owner = owners.get(result.GetShapeId());
            if (owner == null) {
                return null;   // a shape we no longer know: it was removed between query and answer
            }
            B3Vec3 point = result.GetPoint();
            B3Vec3 normal = result.GetNormal();
            return new Hit(owner,
                    new Vector3f(point.GetX(), point.GetY(), point.GetZ()),
                    new Vector3f(normal.GetX(), normal.GetY(), normal.GetZ()),
                    result.GetFraction());
        }

        void forget(Box3DBody body, long shapeId) {
            if (closed) {
                return;   // the world is closing and is walking the list itself
            }
            owners.remove(shapeId);
            bodies.remove(body);
        }

        boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;   // before the walk, so each body's forget() leaves the list alone
            if (world.IsValid()) {
                LIVE_WORLDS--;
            }
            for (Box3DBody body : List.copyOf(bodies)) {
                body.close();
            }
            bodies.clear();
            owners.clear();
            caster.dispose();
            collector.dispose();
            proxyPoints.dispose();
            queryFilter.dispose();
            tmpPoint.dispose();
            tmpB.dispose();
            tmpA.dispose();
            world.Destroy();
        }
    }

    /** One volume. Its transform is written every tick; its enabled flag is the pose-validity rule. */
    private static final class Box3DBody implements Body {

        private final Box3DWorld owner;
        private final B3Body body;
        private final long shapeId;
        @Nullable
        private final B3Hull hull;
        private final B3Vec3 position = new B3Vec3();
        private final B3Quat rotation = new B3Quat();
        private boolean destroyed;

        Box3DBody(Box3DWorld owner, B3Body body, long shapeId, @Nullable B3Hull hull) {
            this.owner = owner;
            this.body = body;
            this.shapeId = shapeId;
            this.hull = hull;
        }

        @Override
        public void setTransform(Vector3f p, Quaternionf q) {
            if (destroyed) {
                return;
            }
            position.Set(p.x, p.y, p.z);
            rotation.Set(q.x, q.y, q.z, q.w);
            body.SetTransform(position, rotation);
        }

        @Override
        public void setEnabled(boolean enabled) {
            if (destroyed || enabled == body.IsEnabled()) {
                return;   // Enable/Disable rebuild broad-phase proxies; saying it twice is not free
            }
            if (enabled) {
                body.Enable();
            } else {
                body.Disable();
            }
        }

        @Override
        public boolean isEnabled() {
            return !destroyed && body.IsEnabled();
        }

        @Override
        public void close() {
            if (destroyed) {
                return;
            }
            destroyed = true;
            boolean worldWasClosing = owner.isClosed();
            owner.forget(this, shapeId);
            if (!worldWasClosing) {
                // ⚠️ Only while the world is still there. Destroying the world already freed its
                // bodies, and a second Destroy() on the same handle is a native use-after-free —
                // the failure mode is a process that vanishes, not an exception.
                body.Destroy();
            }
            body.dispose();
            if (hull != null) {
                hull.Destroy();   // NEW_OBJECT, and nothing else will free it
                hull.dispose();
            }
            position.dispose();
            rotation.dispose();
        }
    }
}
