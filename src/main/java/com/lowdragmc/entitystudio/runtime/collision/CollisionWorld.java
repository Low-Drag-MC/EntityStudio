package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>The query volumes of one level, on one side</b> — doc 28 §6.
 *
 * <p>Layer two of the three shapes. The body's own box is layer one and belongs to the entity
 * ({@code BodyShapeComponent}); this is every <i>other</i> volume a body carries — a hurt box on a
 * head, the swept arc of a claw, a trigger region — none of which ever blocks movement. Unreal
 * draws the line in the same place: the capsule a character walks with is one shape, and the mesh's
 * bodies are a separate, query-only affair.
 *
 * <h2>One world per level per side, and it is persistent</h2>
 *
 * <p>Not rebuilt per query. The broad-phase tree is what makes "what did this ray hit" cost a
 * descent rather than a scan over every volume in the level, and a tree is only worth having if it
 * survives between questions. A body's transform is written when it moves; the tree updates itself
 * on that write, and nothing is ever stepped (see {@link Box3DBackend}).
 *
 * <p>Both sides have one. Hits are decided by the server, so a server that had no volumes would be
 * a server that could not answer the only question that matters; a client has one because it
 * predicts, and because the editor draws them.
 *
 * <h2>⚠️ Three rules, all of them here rather than in each caller</h2>
 *
 * <ol>
 *   <li><b>A volume with nowhere to be is switched off, not left behind.</b> A collider bound to a
 *       bone has no world position until something has posed that bone — on a dedicated server that
 *       is most of the time. The alternative is a hurt box sitting at the bind pose, and an arrow
 *       that hits a sword which is not there. {@link Volume#setEnabled} is that switch, and
 *       {@code ColliderComponent} flips it from whether the locator answered.</li>
 *   <li><b>The lifecycle is central.</b> A level that unloads takes its volumes with it
 *       ({@link #unload}) — the same discipline, in the same event, as {@code ESLevelRuntime}, and
 *       for a sharper reason: these handles own native memory, and a leaked one is not collectable
 *       by anything the JVM knows about.</li>
 *   <li><b>Writes happen on the level's own thread.</b> Poses are evaluated in parallel in this
 *       project, so "write the volume where the bone is" is exactly the line somebody will one day
 *       move onto a worker. A native world is not safe against that, and the failure is not a wrong
 *       answer — it is a process that disappears. So a write from the wrong thread is refused and
 *       said once, rather than being allowed to be intermittently fatal.</li>
 * </ol>
 */
public final class CollisionWorld {

    /**
     * One per level. Identity is the right key and {@code Level} does not override {@code equals},
     * so the concurrent map is identity-keyed already — the same arrangement as
     * {@code ESLevelRuntime}, whose note on why a weak key would buy nothing applies here too.
     */
    private static final Map<Level, CollisionWorld> WORLDS = new ConcurrentHashMap<>();

    @Nullable
    private static CollisionBackend backend;

    /**
     * The backend this machine has, decided once.
     *
     * <p>{@link Box3DBackend} when its natives loaded, and {@link NoCollisionBackend} when they did
     * not — which is a supported state rather than a failure, because the bindings ship no
     * linux-arm64 build and that is an ordinary machine to run a server on.
     *
     * <p>⚠️ The same when the binding's <b>classes</b> are missing, not just its natives: a jar built
     * without them shipped once, and the {@code NoClassDefFoundError} took the game down on the first
     * collider instead of turning collision queries off.
     */
    public static synchronized CollisionBackend backend() {
        if (backend == null) {
            try {
                Box3DBackend box3d = new Box3DBackend();
                backend = box3d.isAvailable() ? box3d
                        : new NoCollisionBackend("no Box3D native loaded for this platform");
            } catch (LinkageError missing) {
                EntityStudio.LOGGER.error("[es] the Box3D binding is missing from this build; collision queries are off",
                        missing);
                backend = new NoCollisionBackend("the Box3D binding is missing from this build");
            }
        }
        return backend;
    }

    /**
     * <b>Swaps the backend</b> — another physics library, or none (doc 41 §14). Worlds made from now on
     * use it; a level's world already made keeps its own, since its volumes live in it.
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
     * The thread that made this world — the level's own.
     *
     * <p>Taken rather than named, because the two sides name it differently and the rule is the
     * same on both: a level is ticked by one thread, this is created from that tick, and everything
     * else has to be on it.
     */
    private final Thread thread;
    private int volumes;
    private boolean closed;

    /**
     * <b>Where this world measures from.</b> Everything the backend is told is relative to it.
     *
     * <h2>⚠️ Why it cannot just be the level's zero</h2>
     *
     * <p>Box3D is {@code float} throughout — {@code B3Vec3} is three of them and there is not one
     * {@code double} in its API, because the library it ports is float by design. A float's
     * resolution is relative to its magnitude: a ten-thousandth of a block near spawn, 6 cm at a
     * million out, a <b>whole block</b> at eleven million, two at the world border.
     *
     * <p>A collider is <i>smaller than a block</i>. Placed on a one-block grid it can be a whole
     * diameter from where it belongs, a swing of 20 cm either does not move it or teleports it a
     * block, and two code paths that round the same coordinate independently disagree by more than
     * the volume's own size. That is not a wrong answer occasionally — past eight million blocks it
     * is a coin toss, and Minecraft's border is thirty.
     *
     * <p>Measured from a point near the bodies instead, every number handed over is a few tens of
     * blocks and accurate to a micrometre.
     */
    private double originX;
    private double originY;
    private double originZ;
    private boolean originSet;

    /**
     * How far from the origin a body can be before its precision is worth worrying about.
     *
     * <p>A million blocks, because that is where a float's step reaches 6 cm — still smaller than
     * any hurt box, and thirty times better than the block-sized step this whole arrangement exists
     * to escape. Inside a hundred thousand it is 8 mm; inside a thousand, a hundredth of a
     * millimetre. So <b>one origin covers essentially any amount of play</b>, and the question of
     * moving it barely arises.
     */
    private static final double GOOD_RANGE = 1_000_000.0;

    private CollisionWorld(Level level) {
        this.level = level;
        this.thread = Thread.currentThread();
        CollisionBackend chosen = backend();
        CollisionBackend.World made = chosen.createWorld();
        // ⚠️ The backend is allowed to answer null for "not me" and Box3D does when its natives are
        // missing. It should not be reachable — backend() only picks Box3D when it says it is
        // available — but a null here would be an NPE at the first query rather than a level with
        // no volumes, which is the answer this project already has a name for.
        this.world = made != null ? made : new NoCollisionBackend.EmptyWorld();
        this.holds = made != null && chosen.isAvailable();
    }

    /** This level's world, made on first use. */
    public static CollisionWorld of(Level level) {
        return WORLDS.computeIfAbsent(level, CollisionWorld::new);
    }

    /**
     * This level's world if anything ever made one; null otherwise.
     *
     * <p>What a <i>query</i> asks. A level in which nothing has ever placed a volume has no world
     * and needs none, and building one to be told it is empty is how a feature nobody uses starts
     * costing something.
     */
    @Nullable
    public static CollisionWorld existing(Level level) {
        return WORLDS.get(level);
    }

    /**
     * A level that unloaded takes its volumes with it.
     *
     * <p>⚠️ <b>The only thing that removes an entry</b>, which makes it the one call standing
     * between us and leaked native memory — memory no heap dump will attribute to this mod. Fired
     * from the same handler as {@code ESLevelRuntime.unload}, so the two cannot get out of step.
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

    // ---- the origin ----

    public double originX() {
        return originX;
    }

    public double originY() {
        return originY;
    }

    public double originZ() {
        return originZ;
    }

    /**
     * Makes sure the origin is somewhere useful for {@code at}, and answers whether it moved.
     *
     * <h2>⚠️ It moves only while the world is empty</h2>
     *
     * <p>The obvious design — follow whatever is furthest away — has a hole in it. Moving the origin
     * puts <b>every volume already written</b> into the wrong frame, and they are only put right
     * when their own components next write them, which for a component that has already ticked is
     * the <i>next</i> tick. For that one tick every hurt box in the level would be thousands of
     * blocks from its body: far worse than the imprecision it was trying to avoid.
     *
     * <p>So the origin is chosen when there is nothing to invalidate, and after that it stays. That
     * is not a compromise in practice: from one origin, a float still resolves 8 mm a hundred
     * thousand blocks away and 6 cm at a million, and everything with a prefab on it is near a
     * player. An empty world re-anchors freely, which is what happens when the last body in a
     * dimension goes and play resumes somewhere else entirely.
     *
     * <p>Snapped to a coarse grid so that a body wandering near a boundary cannot make it twitch.
     */
    public boolean anchorNear(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            // ⚠️ an origin of NaN stays while anything is in the world, and puts every volume nowhere
            return false;
        }
        boolean near = originSet
                && Math.abs(x - originX) < GOOD_RANGE
                && Math.abs(y - originY) < GOOD_RANGE
                && Math.abs(z - originZ) < GOOD_RANGE;
        if (near) {
            return false;
        }
        if (originSet && volumes > 0) {
            // ⚠️ Two groups of bodies a million blocks apart, which one origin cannot serve. The far
            // one keeps working with a coarser grid rather than everything being wrenched at once.
            WarnOnce.warn("collision-origin-spread",
                    "[es] a collider or query {} blocks from this level's collision origin — it "
                            + "works, but less precisely. One origin cannot serve two groups this "
                            + "far apart.", (long) Math.max(Math.abs(x - originX),
                            Math.max(Math.abs(y - originY), Math.abs(z - originZ))));
            return false;
        }
        originX = Math.floor(x / 1024.0) * 1024.0;
        originY = Math.floor(y / 1024.0) * 1024.0;
        originZ = Math.floor(z / 1024.0) * 1024.0;
        originSet = true;
        generation++;
        return true;
    }

    /**
     * Bumped whenever the origin moves.
     *
     * <p>What a collider compares against to notice that everything it wrote is now in the wrong
     * frame — the same way it notices a changed channel — so it rebuilds instead of sitting in the
     * old one.
     */
    public int generation() {
        return generation;
    }

    private int generation;

    /** How many volumes this level is holding. Nothing in production reads it; a test and a debug overlay do. */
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
    public record Census(int volumes, int inWorld, int withOverlapEvents, int off) {
    }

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
        WarnOnce.warn("collision-thread",
                "[es] {} from {} instead of the level's own thread ({}) — refused. A native "
                        + "collision world is not safe against concurrent writes, and the failure "
                        + "mode is a dead process rather than a wrong answer.",
                what, Thread.currentThread().getName(), thread.getName());
        return false;
    }

    /**
     * Places a volume in this world.
     *
     * @param categoryBits what this volume <i>is</i> — one {@code CollisionChannels} bit
     * @param maskBits     what may find it
     * @param owner        handed straight back by a query that hits it; a collider component
     */
    public Volume add(EsShape shape, long categoryBits, long maskBits, Object owner) {
        if (closed || !holds || !onOurThread("placing a collider")) {
            return DEAD;
        }
        Volume volume;
        synchronized (CollisionBackend.NATIVE) {
            volume = new Volume(this, world.add(shape, categoryBits, maskBits, owner), owner);
        }
        volumes++;
        live.add(volume);
        return volume;
    }

    /** Whether {@link #add} can make a volume that is not dead — false once closed, or with no backend. */
    boolean canHold() {
        return holds && !closed;
    }

    /** Every volume a shape sitting still overlaps — an attack window, an aura, a trigger. */
    public List<Object> overlap(EsShape shape, Vec3 at, Quaternionf rotation,
                                long queryChannel, long targetMask) {
        return overlap(shape, at.x, at.y, at.z, rotation, queryChannel, targetMask);
    }

    /** {@link #overlap(EsShape, Vec3, Quaternionf, long, long)} for a caller holding the point as three doubles. */
    public List<Object> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation,
                                long queryChannel, long targetMask) {
        if (closed || !onOurThread("overlapping a shape")) {
            return List.of();
        }
        anchorNear(x, y, z);
        scratchStart.set((float) (x - originX), (float) (y - originY), (float) (z - originZ));
        if (!scratchStart.isFinite() || !rotation.isFinite()) {
            return List.of();   // nowhere is met by nothing, and the native side is not asked
        }
        long started = System.nanoTime();
        try {
            synchronized (CollisionBackend.NATIVE) {
                return world.overlap(shape, scratchStart, rotation, queryChannel, targetMask);
            }
        } finally {
            stats.queries++;
            stats.queryNanos += System.nanoTime() - started;
        }
    }

    /**
     * Room for the origin-relative start and travel of one query. Fields rather than locals so
     * that a sweep asked every tick allocates nothing; safe because every query is on this world's
     * one thread ({@link #onOurThread}) and the two are consumed before the call returns.
     */
    private final Vector3f scratchStart = new Vector3f();
    private final Vector3f scratchTravel = new Vector3f();

    /** A level-absolute point in this world's frame. */
    public Vector3f relative(Vec3 at, Vector3f dest) {
        return dest.set((float) (at.x - originX), (float) (at.y - originY),
                (float) (at.z - originZ));
    }

    /** Where a point in this world's frame really is. */
    public Vec3 absolute(Vector3f at) {
        return new Vec3(at.x + originX, at.y + originY, at.z + originZ);
    }

    /**
     * Every volume in the way, reported to the sink, which says per hit whether the cast stops.
     *
     * <p>What {@code BLOCK} needs — see {@link CollisionBackend.World#castAll}. {@code shape} may be
     * null for a bare ray. Most callers want {@link Collision} rather than this.
     */
    public void castAll(@Nullable EsShape shape, Vec3 from, Quaternionf rotation, Vec3 to,
                        long queryChannel, long targetMask, CollisionBackend.CastSink sink) {
        castAll(shape, from.x, from.y, from.z, rotation, to.x, to.y, to.z, queryChannel, targetMask, sink);
    }

    /**
     * {@link #castAll(EsShape, Vec3, Quaternionf, Vec3, long, long, CollisionBackend.CastSink)} for a
     * caller holding both ends as doubles — an attack window sweeping every tick, which must not
     * make two {@link Vec3}s per source per tick to say where it went.
     *
     * <p>⚠️ The travel is subtracted as doubles before narrowing. Casting each end to a float first
     * and taking the difference is the origin's mistake at one remove: two eleven-million-block
     * numbers rounded to a one-block grid give a length that can be a block out on a swing of
     * twenty centimetres.
     */
    public void castAll(@Nullable EsShape shape, double fromX, double fromY, double fromZ,
                        Quaternionf rotation, double toX, double toY, double toZ,
                        long queryChannel, long targetMask, CollisionBackend.CastSink sink) {
        if (closed || !onOurThread("casting through a world")) {
            return;
        }
        anchorNear(fromX, fromY, fromZ);
        scratchStart.set((float) (fromX - originX), (float) (fromY - originY), (float) (fromZ - originZ));
        scratchTravel.set((float) (toX - fromX), (float) (toY - fromY), (float) (toZ - fromZ));
        if (!scratchStart.isFinite() || !scratchTravel.isFinite() || !rotation.isFinite()) {
            return;
        }
        long started = System.nanoTime();
        try {
            synchronized (CollisionBackend.NATIVE) {
                world.castAll(shape, scratchStart, rotation, scratchTravel, queryChannel, targetMask, sink);
            }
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
        // ⚠️ Not conditional on the thread. This runs from the unload event, which is the level's
        // thread; refusing it if it somehow were not would leak the native world instead, which is
        // the worse of the two failures.
        synchronized (CollisionBackend.NATIVE) {
            world.close();
        }
        volumes = 0;
        live.clear();
        EntityStudio.LOGGER.debug("[es] collision world released for {}", level.dimension().location());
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

        private Volume(@Nullable CollisionWorld owner, @Nullable CollisionBackend.Body body,
                       @Nullable Object component) {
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

        /** Where the volume is now, in level space. */
        public void setTransform(Vector3f position, Quaternionf rotation) {
            if (closed || body == null || !owner.onOurThread("moving a collider")) {
                return;
            }
            synchronized (CollisionBackend.NATIVE) {
                body.setTransform(position, rotation);
            }
            owner.stats.transforms++;
        }

        /**
         * Whether this volume takes part in queries at all — rule one.
         *
         * <p>Off is the honest answer for a collider whose bone has not been posed: a volume that
         * cannot say where it is must not be found anywhere.
         */
        public void setEnabled(boolean enabled) {
            if (closed || body == null || !owner.onOurThread("enabling a collider")) {
                return;
            }
            synchronized (CollisionBackend.NATIVE) {
                body.setEnabled(enabled);
            }
            this.enabled = enabled;
        }

        /**
         * ⚠️ <b>Guarded like the writes, because it is a native read.</b> It is tempting to let a
         * read through — nothing is being mutated — and that is not what the rule is about: the
         * body may be being destroyed by the level's thread while this one is reading it, which is
         * a use-after-free and takes the process with it. This project has already had that exact
         * crash once, from the render thread, through {@code ColliderComponent.isInWorld} before it
         * was made a cached flag. Nothing in production calls this; the tests do, and leaving the
         * one unguarded door open is how the next caller finds it.
         */
        public boolean isEnabled() {
            if (closed || body == null || !owner.onOurThread("reading a collider")) {
                return false;
            }
            synchronized (CollisionBackend.NATIVE) {
                return body.isEnabled();
            }
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (body != null) {
                synchronized (CollisionBackend.NATIVE) {
                    body.close();
                }
            }
            // ⚠️ Not while the world is closing. close() zeroes the count and then walks its bodies,
            // so counting each of them out again drives it negative — and a negative count reads as
            // "empty" to anchorNear, which would let the origin move under a level that still has
            // volumes in it if the world were ever reopened. Cheap to get right, invisible to spot.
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
