package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * The query volumes of one level, on one side — doc 28 §6.
 *
 * <p>Layer two of the three shapes. The body's own box is layer one and belongs to the entity
 * ({@code BodyShapeComponent}); this is every other volume a body carries — a hurt box on a head, the swept arc of a
 * claw, a trigger region — none of which ever blocks movement. Unreal draws the line in the same place: the capsule a
 * character walks with is one shape, and the mesh's bodies are a separate, query-only affair.
 *
 * <p>One world per level per side, persistent rather than rebuilt per query: the broad-phase tree makes "what did this
 * ray hit" a descent rather than a scan over every volume, and is only worth having if it survives between questions.
 * A body's transform is written when it moves and the tree updates on that write. The volumes live in the level's own
 * MineBox3D world ({@link MineBox3DBackend}). Both sides have one: the server decides hits, and a client predicts and
 * the editor draws them.
 *
 * <p>Three rules, all here rather than in each caller:
 *
 * <ol>
 *   <li>A volume with nowhere to be is switched off, not left behind. A collider bound to a bone has no world position
 *       until something has posed that bone — on a dedicated server, most of the time — and the alternative is a hurt
 *       box at the bind pose and an arrow that hits a sword which is not there. {@link Volume#setEnabled} is that
 *       switch, and {@code ColliderComponent} flips it from whether the locator answered.</li>
 *   <li>The lifecycle is central. A level that unloads takes its volumes with it ({@link #unload}) — the same
 *       discipline, in the same event, as {@code ESLevelRuntime}, and for a sharper reason: these handles own native
 *       memory, which nothing the JVM knows about can collect.</li>
 *   <li>Writes happen on the level's own thread. Poses are evaluated in parallel, so "write the volume where the bone
 *       is" is exactly the line somebody will one day move onto a worker; a native world is not safe against that, and
 *       the failure is a process that disappears, not a wrong answer. So a write from the wrong thread is refused and
 *       said once, rather than being intermittently fatal.</li>
 * </ol>
 */
public final class CollisionWorld {

    /**
     * One per level. {@code Level} does not override {@code equals}, so the concurrent map is identity-keyed already —
     * the same arrangement as {@code ESLevelRuntime}, whose note on why a weak key would buy nothing applies here too.
     */
    private static final Map<Level, CollisionWorld> WORLDS = new ConcurrentHashMap<>();

    @Nullable
    private static CollisionBackend backend;

    /**
     * The backend this machine has, decided once: {@link MineBox3DBackend} when its natives loaded, and
     * {@link NoCollisionBackend} when they did not. The natives are built for every platform, so that is a library that
     * failed to load; the game keeps running with queries off rather than crashing, and the tests treat it as a failure.
     *
     * <p>The same when the library's classes are missing, not just its natives: a jar built without them shipped once,
     * and the {@code NoClassDefFoundError} took the game down on the first collider instead of turning queries off.
     */
    public static synchronized CollisionBackend backend() {
        if (backend == null) {
            try {
                MineBox3DBackend minebox = new MineBox3DBackend();
                backend = minebox.isAvailable()
                        ? minebox
                        : new NoCollisionBackend("no MineBox3D native loaded for this platform");
            } catch (LinkageError missing) {
                EntityStudio.LOGGER.error(
                        "[es] MineBox3D is missing from this build; collision queries are off", missing);
                backend = new NoCollisionBackend("MineBox3D is missing from this build");
            }
        }
        return backend;
    }

    /**
     * Swaps the backend — another physics library, or none (doc 41 §14). Worlds made from now on use it; a level's
     * world already made keeps its own, since its volumes live in it.
     */
    public static synchronized void useBackend(CollisionBackend chosen) {
        backend = chosen;
    }

    /** Whether volumes on this machine can actually be queried. */
    public static boolean isAvailable() {
        return backend().isAvailable();
    }

    private final Level level;
    /**
     * Whether this world's backend can hold a volume at all. Without one a volume is dead from the
     * start, so a body carrying volumes is still met as its box — rather than stepping aside, precise
     * first, for volumes nothing can find (doc 41 §3.4).
     */
    private final boolean holds;

    private final CollisionBackend.World world;
    /**
     * The thread that made this world — the level's own. Taken rather than named, because the two sides name it
     * differently and the rule is the same on both: a level is ticked by one thread, this is created from that tick,
     * and everything else has to be on it.
     */
    private final Thread thread;

    private int volumes;
    private boolean closed;

    private CollisionWorld(Level level) {
        this.level = level;
        this.thread = Thread.currentThread();
        CollisionBackend chosen = backend();
        CollisionBackend.World made = chosen.createWorld(level);
        // The backend may answer null for "not me" — MineBox3D's does when the level's physics cannot be had.
        // Left null, it would be an NPE at the first query rather than a level with no volumes.
        this.world = made != null ? made : new NoCollisionBackend.EmptyWorld();
        this.holds = made != null && chosen.isAvailable();
    }

    /** This level's world, made on first use. */
    public static CollisionWorld of(Level level) {
        return WORLDS.computeIfAbsent(level, CollisionWorld::new);
    }

    /**
     * This level's world if anything ever made one; null otherwise. What a query asks: a level in which nothing has
     * ever placed a volume needs no world, and building one to be told it is empty is how a feature nobody uses starts
     * costing something.
     */
    @Nullable
    public static CollisionWorld existing(Level level) {
        return WORLDS.get(level);
    }

    /**
     * The world a query asks: {@link #existing}, or — for one that meets rigid bodies, in a level whose physics has some
     * — one made now: a crate is there to be cut whether or not a collider ever was.
     */
    @Nullable
    static CollisionWorld forQuery(Level level, boolean rigidBodies) {
        CollisionWorld found = WORLDS.get(level);
        return found != null || !rigidBodies || !backend().hasRigidBodies(level) ? found : of(level);
    }

    /**
     * A level that unloaded takes its volumes with it. The only thing that removes an entry ({@link #unloadAll} goes
     * through it), so the one call standing between us and leaked native memory — memory no heap dump will attribute
     * to this mod. Fired from the same handler as {@code ESLevelRuntime.unload}, so the two cannot get out of step.
     */
    public static void unload(Level level) {
        CollisionWorld found = WORLDS.remove(level);
        if (found != null) {
            found.close();
        }
    }

    /** Every level's world dropped — leaving a world, and what a test resets between cases. */
    public static void unloadAll() {
        for (Level level : List.copyOf(WORLDS.keySet())) {
            unload(level);
        }
    }

    public Level level() {
        return level;
    }

    /** The level's open overlaps — see {@link OverlapLedger}. */
    private final OverlapLedger overlaps = new OverlapLedger();

    OverlapLedger overlaps() {
        return overlaps;
    }

    /** How many volumes this level is holding. Only tests read it. */
    public int volumeCount() {
        return volumes;
    }

    // ---- what it did: /es collision stats (doc 41 §13.3) ----

    /** The live volumes, for the census — concurrent, since the command may read a client's from the server thread. */
    private final Set<Volume> live = ConcurrentHashMap.newKeySet();

    private final CollisionStats stats = new CollisionStats();

    CollisionStats stats() {
        return stats;
    }

    /** Every world on this machine. */
    static Collection<CollisionWorld> all() {
        return WORLDS.values();
    }

    /** The volumes by state. */
    public record Census(int volumes, int inWorld, int withOverlapEvents, int off) {}

    public Census census() {
        int inWorld = 0;
        int withEvents = 0;
        int off = 0;
        for (Volume volume : live) {
            if (!volume.enabled) {
                off++;
                continue;
            }
            inWorld++;
            if (volume.component instanceof ColliderComponent collider && collider.isGeneratingOverlapEvents()) {
                withEvents++;
            }
        }
        return new Census(inWorld + off, inWorld, withEvents, off);
    }

    /** One scan of the level's entities for bodies, by a query in this level. */
    void countBodyScan() {
        stats.bodyScans++;
    }

    void countOverlap(boolean begun) {
        if (begun) {
            stats.overlapsBegun++;
        } else {
            stats.overlapsEnded++;
        }
    }

    /**
     * Whether the caller is on the thread that owns this world, having said so once if it is not.
     *
     * @param what what the caller was about to do, for the one log line
     */
    private boolean onOurThread(String what) {
        if (Thread.currentThread() == thread) {
            return true;
        }
        WarnOnce.warn(
                "collision-thread",
                "{} from {} instead of the level's own thread ({}) — refused. A native "
                        + "collision world is not safe against concurrent writes, and the failure "
                        + "mode is a dead process rather than a wrong answer.",
                what,
                Thread.currentThread().getName(),
                thread.getName());
        return false;
    }

    /**
     * Places a volume in this world.
     *
     * @param categoryBits what this volume is — one {@code CollisionChannels} bit
     * @param maskBits     what may find it
     * @param owner        handed straight back by a query that hits it; a collider component
     */
    public Volume add(EsShape shape, long categoryBits, long maskBits, Object owner) {
        if (closed || !holds || !onOurThread("placing a collider")) {
            return DEAD;
        }
        Volume volume = new Volume(this, world.add(shape, categoryBits, maskBits, owner), owner);
        volumes++;
        live.add(volume);
        return volume;
    }

    /**
     * A collider's solid shape in this world ({@link CollisionBackend.Solid}); null where there is none to be had — closed,
     * no backend, the wrong thread. Closed with the world.
     */
    @Nullable
    public CollisionBackend.Solid addSolid(EsShape shape, long categoryBits, long maskBits, @Nullable Entity ignored) {
        if (closed || !holds || !onOurThread("placing a solid collider")) {
            return null;
        }
        return world.addSolid(shape, categoryBits, maskBits, ignored);
    }

    /** Whether {@link #add} can make a volume that is not dead — false once closed, or with no backend. */
    boolean canHold() {
        return holds && !closed;
    }

    /** Every volume a shape sitting still overlaps — an attack window, an aura, a trigger. */
    public List<Object> overlap(EsShape shape, Vec3 at, Quaternionf rotation, long queryChannel, long targetMask) {
        return overlap(shape, at.x, at.y, at.z, rotation, queryChannel, targetMask);
    }

    /** {@link #overlap(EsShape, Vec3, Quaternionf, long, long)} for a caller holding the point as three doubles. */
    public List<Object> overlap(
            EsShape shape, double x, double y, double z, Quaternionf rotation, long queryChannel, long targetMask) {
        if (closed || !onOurThread("overlapping a shape")) {
            return List.of();
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !rotation.isFinite()) {
            return List.of(); // nowhere is met by nothing, and the native side is not asked
        }
        long started = System.nanoTime();
        try {
            return world.overlap(shape, x, y, z, rotation, queryChannel, targetMask);
        } finally {
            stats.queries++;
            stats.queryNanos += System.nanoTime() - started;
        }
    }

    /**
     * Every volume whose bounds may reach into the box, no shape tested: candidates for a caller that works each one out
     * itself ({@link LineOfSight}'s cover), cheaper than {@link #overlap} by the tests it skips.
     */
    public List<Object> overlapBounds(AABB box, long queryChannel, long targetMask) {
        if (closed || !onOurThread("overlapping a box")) {
            return List.of();
        }
        if (!Double.isFinite(box.minX)
                || !Double.isFinite(box.minY)
                || !Double.isFinite(box.minZ)
                || !Double.isFinite(box.maxX)
                || !Double.isFinite(box.maxY)
                || !Double.isFinite(box.maxZ)) {
            return List.of();
        }
        long started = System.nanoTime();
        try {
            return world.overlapBounds(
                    box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, queryChannel, targetMask);
        } finally {
            stats.queries++;
            stats.queryNanos += System.nanoTime() - started;
        }
    }

    /**
     * Every volume in the way, reported to the sink, which says per hit whether the cast stops.
     *
     * <p>What {@code BLOCK} needs — see {@link CollisionBackend.World#castAll}. {@code shape} may be
     * null for a bare ray. Most callers want {@link Collision} rather than this.
     */
    public void castAll(
            @Nullable EsShape shape,
            Vec3 from,
            Quaternionf rotation,
            Vec3 to,
            long queryChannel,
            long targetMask,
            CollisionBackend.CastSink sink) {
        castAll(shape, from.x, from.y, from.z, rotation, to.x, to.y, to.z, queryChannel, targetMask, sink);
    }

    /**
     * {@link #castAll(EsShape, Vec3, Quaternionf, Vec3, long, long, CollisionBackend.CastSink)} for a
     * caller holding both ends as doubles — an attack window sweeping every tick, which must not
     * make two {@link Vec3}s per source per tick to say where it went.
     *
     * <p>The travel is subtracted as doubles before narrowing: with each end narrowed first, two
     * eleven-million-block numbers rounded to a one-block grid give a length that can be a block out on
     * a swing of twenty centimetres.
     */
    public void castAll(
            @Nullable EsShape shape,
            double fromX,
            double fromY,
            double fromZ,
            Quaternionf rotation,
            double toX,
            double toY,
            double toZ,
            long queryChannel,
            long targetMask,
            CollisionBackend.CastSink sink) {
        if (closed || !onOurThread("casting through a world")) {
            return;
        }
        float tx = (float) (toX - fromX);
        float ty = (float) (toY - fromY);
        float tz = (float) (toZ - fromZ);
        if (!Double.isFinite(fromX)
                || !Double.isFinite(fromY)
                || !Double.isFinite(fromZ)
                || !Float.isFinite(tx)
                || !Float.isFinite(ty)
                || !Float.isFinite(tz)
                || !rotation.isFinite()) {
            return;
        }
        long started = System.nanoTime();
        try {
            world.castAll(shape, fromX, fromY, fromZ, rotation, tx, ty, tz, queryChannel, targetMask, sink);
        } finally {
            stats.queries++;
            stats.queryNanos += System.nanoTime() - started;
        }
    }

    private void close() {
        if (closed) {
            return;
        }
        closed = true;
        // Not conditional on the thread. This runs from the unload event, on the level's thread; refusing it if it
        // somehow were not would leak the volumes instead, the worse of the two failures.
        world.close();
        volumes = 0;
        live.clear();
        EntityStudio.LOGGER.debug(
                "[es] collision world released for {}", level.dimension().location());
    }

    /**
     * One volume, and the writes it accepts.
     *
     * <p>A handle rather than the backend's own, so that the thread rule is enforced at the write
     * that will actually be moved onto a worker one day — following a bone is the hot one — rather
     * than only where a volume is created.
     */
    public static final class Volume implements AutoCloseable {

        @Nullable
        private final CollisionWorld owner;

        @Nullable
        private final CollisionBackend.Body body;
        /** What a query hands back when it meets this — a collider component. */
        @Nullable
        private final Object component;
        /** The switch as last written, for the census — a Java copy, since the native one is a guarded read. */
        private volatile boolean enabled = true;

        private boolean closed;

        private Volume(
                @Nullable CollisionWorld owner, @Nullable CollisionBackend.Body body, @Nullable Object component) {
            this.owner = owner;
            this.body = body;
            this.component = component;
        }

        /**
         * Whether this holds nothing — there was no world to put it in: a closed level, a write from
         * the wrong thread, a machine with no backend. Such a volume is never in the world.
         */
        public boolean isDead() {
            return body == null;
        }

        /** Where the volume is now, in the level. */
        public void setTransform(double x, double y, double z, Quaternionf rotation) {
            if (closed || body == null || !owner.onOurThread("moving a collider")) {
                return;
            }
            body.setTransform(x, y, z, rotation);
            owner.stats.transforms++;
        }

        /**
         * Whether this volume takes part in queries at all — rule one: a volume that cannot say where it is must not
         * be found anywhere.
         */
        public void setEnabled(boolean enabled) {
            if (closed || body == null || !owner.onOurThread("enabling a collider")) {
                return;
            }
            body.setEnabled(enabled);
            this.enabled = enabled;
        }

        /**
         * Guarded like the writes, because it is a native read: the body may be being destroyed by the level's
         * thread while another reads it, a use-after-free that takes the process with it. That crash happened once,
         * from the render thread, through {@code ColliderComponent.isInWorld} before it was made a cached flag. Only
         * tests call this; leaving the one unguarded door open is how the next caller finds it.
         */
        public boolean isEnabled() {
            if (closed || body == null || !owner.onOurThread("reading a collider")) {
                return false;
            }
            return body.isEnabled();
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (body != null) {
                body.close();
            }
            // Not once the world is closed: its close() zeroes the count itself, so counting volumes out after it
            // would drive it negative
            if (owner != null && !owner.closed) {
                owner.volumes--;
                owner.live.remove(this);
            }
        }
    }

    /**
     * What a caller gets when there was no world to put a volume in — a closed level, or a write
     * from the wrong thread. Accepts everything and holds nothing, so a caller never has to decide
     * what to do about it.
     */
    private static final Volume DEAD = new Volume(null, null, null);
}
