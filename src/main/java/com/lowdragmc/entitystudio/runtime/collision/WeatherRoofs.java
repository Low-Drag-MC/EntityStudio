package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.minebox3d.mc.LevelThreads;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3dc;

/**
 * Colliders Minecraft's rain and snow meet as roofs (doc 83 §13): one that blocks {@code es:visibility} — what hides a
 * body from sight keeps the weather off it too — on an entity still alive, a car's body included. The level's own
 * crates are not. Its own entity is under it as much as anything, as a helmet keeps the sun off a zombie. A collider on
 * a bone is where the pose puts it, so a server that poses nothing has no such roofs.
 *
 * <p>Vanilla asks one thing of a column for its weather: its height map, the cell over the highest thing that stops
 * movement. Whether rain falls on a body, a fire goes out, snow settles, water freezes, lightning strikes, where the
 * rain is drawn to and splashes. A roof raises that to the cell over the roof, as a block put on it would go — the whole
 * number nearest it — and the rest is vanilla's own rules. The sun burning the undead asks sky light, which a model
 * does not block; {@code MobMixin} asks the roof as well.
 *
 * <p>A column's roof is where a ray straight down its middle first meets one, worked out when first asked and kept
 * until a roof over that column is put, moved, turned, changed or taken away. Each side keeps its own, from its own
 * colliders.
 */
public final class WeatherRoofs {

    /** Above a column no roof stands over. */
    public static final int NONE = Integer.MIN_VALUE;

    private static final float UNKNOWN = Float.NaN;
    private static final float OPEN = Float.NEGATIVE_INFINITY;

    /**
     * In {@link #drawnTo}: a roof this little over a whole number counts as on it, so a float's error does not draw a
     * grid-built roof's rain a block high.
     */
    private static final double ON_GRID = 1.0E-3;

    /**
     * More chunks than this under one roof — a roof a thousand blocks across, a size typed wrong — and it is no roof:
     * each put walks every chunk under it, and one far bigger would stop the game.
     */
    private static final long WIDEST = 4096;

    private static final Map<Level, Index> INDEXES = new ConcurrentHashMap<>();

    /** Levels with a roof, on this machine: the first thing every question asks, and in a world without one the only. */
    private static final AtomicInteger LEVELS_IN_USE = new AtomicInteger();

    private WeatherRoofs() {}

    static final class Index {

        final Level level;
        /** The level's, which made it: nothing here is synchronised, so any other thread is answered as vanilla. */
        final Thread thread = Thread.currentThread();

        final Long2ObjectOpenHashMap<Columns> chunks = new Long2ObjectOpenHashMap<>();
        int roofs;
        boolean closed;
        boolean counted;

        Index(Level level) {
            this.level = level;
        }
    }

    /** One chunk's columns: the roofs over any of them, how high and low they reach, each column's roof once asked. */
    private static final class Columns {

        final List<Entry> roofs = new ArrayList<>(2);
        private double bottom;
        private double top;
        /**
         * Worked out again when next asked, not at each change: a ship of two hundred boxes moving puts each of them
         * again every tick.
         */
        private boolean measured;
        /** Per column, x + 16 z in the chunk: its roof's height, {@link #OPEN} for none, {@link #UNKNOWN} not asked. */
        @Nullable
        float[] heights;

        double bottom() {
            measure();
            return bottom;
        }

        double top() {
            measure();
            return top;
        }

        private void measure() {
            if (measured) {
                return;
            }
            bottom = Double.POSITIVE_INFINITY;
            top = Double.NEGATIVE_INFINITY;
            for (Entry each : roofs) {
                bottom = Math.min(bottom, each.bottom);
                top = Math.max(top, each.top);
            }
            measured = true;
        }

        /** Whether any roof's box stands over column {@code x}, {@code z}: none, and no ray need go down it. */
        boolean under(int x, int z) {
            for (Entry each : roofs) {
                if (x >= each.westmost && x <= each.eastmost && z >= each.northmost && z <= each.southmost) {
                    return true;
                }
            }
            return false;
        }

        /**
         * {@code roof} came or went: the columns under it asked again — only those, as a roof meets no column outside
         * its own box, so a car driving past leaves the rest of the chunk's answers alone.
         */
        void changed(Entry roof, int chunkX, int chunkZ) {
            measured = false;
            float[] known = heights;
            if (known == null) {
                return;
            }
            int fromX = Math.max(roof.westmost, chunkX << 4) & 15;
            int toX = Math.min(roof.eastmost, (chunkX << 4) + 15) & 15;
            int fromZ = Math.max(roof.northmost, chunkZ << 4) & 15;
            int toZ = Math.min(roof.southmost, (chunkZ << 4) + 15) & 15;
            for (int z = fromZ; z <= toZ; z++) {
                Arrays.fill(known, fromX | z << 4, (toX | z << 4) + 1, UNKNOWN);
            }
        }
    }

    /** Where one collider stands among its level's roofs, as it was placed. */
    public static final class Entry {

        final Index index;
        private final Entity owner;
        private final double x;
        private final double y;
        private final double z;
        private final Quaternionf turn;
        private final EsShape shape;
        // the columns its box stands over
        private final int westmost;
        private final int northmost;
        private final int eastmost;
        private final int southmost;

        private final double bottom;
        private final double top;

        private Entry(Index index, Entity owner, Vector3dc at, Quaternionf turn, EsShape shape) {
            this.index = index;
            this.owner = owner;
            this.x = at.x();
            this.y = at.y();
            this.z = at.z();
            this.turn = new Quaternionf(turn);
            this.shape = shape.copy();
            float[] box = BuildableSurfaces.Entry.turnedBox(shape, turn);
            this.westmost = Mth.floor(x + box[0]);
            this.northmost = Mth.floor(z + box[2]);
            this.eastmost = Mth.floor(x + box[3]);
            this.southmost = Mth.floor(z + box[5]);
            this.bottom = y + box[1];
            this.top = y + box[4];
        }

        private boolean same(Level level, Entity owner, Vector3dc at, Quaternionf turn, EsShape shape) {
            return index.level == level
                    && this.owner == owner
                    && x == at.x()
                    && y == at.y()
                    && z == at.z()
                    && this.turn.equals(turn)
                    && this.shape.sameAs(shape);
        }

        private long chunks() {
            return ((long) (eastmost >> 4) - (westmost >> 4) + 1) * ((long) (southmost >> 4) - (northmost >> 4) + 1);
        }

        private void add() {
            for (int cx = westmost >> 4; cx <= eastmost >> 4; cx++) {
                for (int cz = northmost >> 4; cz <= southmost >> 4; cz++) {
                    Columns columns = index.chunks.computeIfAbsent(ChunkPos.asLong(cx, cz), key -> new Columns());
                    columns.roofs.add(this);
                    columns.changed(this, cx, cz);
                }
            }
            index.roofs++;
        }

        private void take() {
            for (int cx = westmost >> 4; cx <= eastmost >> 4; cx++) {
                for (int cz = northmost >> 4; cz <= southmost >> 4; cz++) {
                    long key = ChunkPos.asLong(cx, cz);
                    Columns columns = index.chunks.get(key);
                    if (columns == null) {
                        continue;
                    }
                    columns.roofs.remove(this);
                    if (columns.roofs.isEmpty()) {
                        index.chunks.remove(key);
                    } else {
                        columns.changed(this, cx, cz);
                    }
                }
            }
            index.roofs--;
        }
    }

    // ---- the colliders' side ----

    /**
     * {@link LineOfSight}'s rule for what hides, less its looker and looked: a blast skips its rays where
     * {@link #anyIn} finds no roof, so the two change together.
     */
    static boolean isRoof(ColliderComponent volume, Entity host) {
        return volume.responses().get(CollisionChannels.VISIBILITY_ID) == ChannelResponse.BLOCK
                && host.isAlive()
                && Body.enabled(host);
    }

    /**
     * {@code volume} among its level's roofs where it was just put: the same entry when nothing about it changed, a new
     * one otherwise, the columns under where it was and where it is now asked again. Null when it is no roof after all:
     * its level gone, or too wide.
     */
    @Nullable
    static Entry place(@Nullable Entry was, Level level, Entity owner, Vector3dc at, Quaternionf turn, EsShape shape) {
        if (was != null && was.index.closed) {
            if (was.index.level == level) {
                return null; // a tree torn down after its level: put back, the table would hold the level for good
            }
            was = null;
        }
        if (was != null && was.same(level, owner, at, turn, shape)) {
            return was;
        }
        if (!LevelThreads.isLevelThread(level)) {
            return was;
        }
        Index index = INDEXES.computeIfAbsent(level, Index::new);
        Entry entry = new Entry(index, owner, at, turn, shape);
        if (entry.chunks() > WIDEST) {
            WarnOnce.warn(
                    "weather-roof-too-wide",
                    "a collider over {} chunks is no roof to the weather (most {}): {}",
                    entry.chunks(),
                    WIDEST,
                    owner);
            entry = null;
        } else {
            entry.add();
        }
        // after the new one is in: a roof moving by itself keeps its chunks' columns, not dropped and made again
        if (was != null) {
            remove(was);
        }
        recount(index);
        return entry;
    }

    static void remove(Entry entry) {
        Index index = entry.index;
        if (index.closed) {
            return;
        }
        entry.take();
        recount(index);
    }

    private static void recount(Index index) {
        boolean inUse = !index.closed && index.roofs > 0;
        if (inUse != index.counted) {
            index.counted = inUse;
            LEVELS_IN_USE.addAndGet(inUse ? 1 : -1);
        }
    }

    // ---- what vanilla asks ----

    /**
     * The height of the roof over column {@code x}, {@code z}: where a ray down its middle first meets one; negative
     * infinity with none, or asked off the level's own thread.
     */
    public static double roofAt(Level level, int x, int z) {
        if (LEVELS_IN_USE.get() == 0) {
            return Double.NEGATIVE_INFINITY;
        }
        Index index = INDEXES.get(level);
        if (index == null || index.closed || Thread.currentThread() != index.thread) {
            return Double.NEGATIVE_INFINITY;
        }
        Columns columns = index.chunks.get(ChunkPos.asLong(x >> 4, z >> 4));
        if (columns == null) {
            return Double.NEGATIVE_INFINITY;
        }
        float[] heights = columns.heights;
        if (heights == null) {
            heights = new float[256];
            Arrays.fill(heights, UNKNOWN);
            columns.heights = heights;
        }
        int i = (x & 15) | (z & 15) << 4;
        float height = heights[i];
        if (Float.isNaN(height)) {
            height = columns.under(x, z) ? cast(index, columns, x, z) : OPEN;
            heights[i] = height;
        }
        return height;
    }

    /** The first cell over column {@code x}, {@code z}'s roof: the whole number nearest it. {@link #NONE} with none. */
    public static int above(Level level, int x, int z) {
        double roof = roofAt(level, x, z);
        return roof == Double.NEGATIVE_INFINITY ? NONE : Mth.floor(roof + 0.5);
    }

    /** Vanilla's height map's cell for a column, raised to the cell over a roof higher than it. */
    public static BlockPos raise(Level level, BlockPos top) {
        int above = above(level, top.getX(), top.getZ());
        return above > top.getY() ? top.atY(above) : top;
    }

    /** Whether a roof stands over {@code pos}. */
    public static boolean covers(Level level, BlockPos pos) {
        return above(level, pos.getX(), pos.getZ()) > pos.getY();
    }

    /**
     * Where the rain over a column is drawn down to: vanilla's {@code height}, or over a roof higher than it the top of
     * the cell the roof is in — never under it, at most a block over it.
     */
    public static int drawnTo(Level level, int x, int z, int height) {
        double roof = roofAt(level, x, z);
        return roof == Double.NEGATIVE_INFINITY ? height : Math.max(height, Mth.ceil(roof - ON_GRID));
    }

    /** More chunks than this under a box, and {@link #anyIn} does not look: it says there may be. */
    private static final int MOST_CHUNKS = 16;

    /**
     * Whether any roof may reach into {@code box}, by the chunks it stands over and how high and low they go. A roof is
     * every collider that hides from sight ({@link LineOfSight}), so a blast asks this before it asks each of its rays.
     * True off the level's own thread, where the rays decide.
     */
    public static boolean anyIn(Level level, AABB box) {
        if (LEVELS_IN_USE.get() == 0) {
            return false;
        }
        Index index = INDEXES.get(level);
        if (index == null || index.closed) {
            return false;
        }
        if (Thread.currentThread() != index.thread) {
            return true;
        }
        int west = Mth.floor(box.minX) >> 4;
        int east = Mth.floor(box.maxX) >> 4;
        int north = Mth.floor(box.minZ) >> 4;
        int south = Mth.floor(box.maxZ) >> 4;
        if ((long) (east - west + 1) * (south - north + 1) > MOST_CHUNKS) {
            return true;
        }
        for (int cx = west; cx <= east; cx++) {
            for (int cz = north; cz <= south; cz++) {
                Columns columns = index.chunks.get(ChunkPos.asLong(cx, cz));
                if (columns != null && columns.top() >= box.minY && columns.bottom() <= box.maxY) {
                    return true;
                }
            }
        }
        return false;
    }

    private static float cast(Index index, Columns columns, int x, int z) {
        CollisionWorld world = CollisionWorld.existing(index.level);
        if (world == null) {
            return OPEN;
        }
        LineOfSight.Masks masks = LineOfSight.masks();
        double middleX = x + 0.5;
        double middleZ = z + 0.5;
        float[] met = {OPEN};
        world.castAll(
                null,
                middleX,
                columns.top() + 1.0,
                middleZ,
                Collision.NO_TURN,
                middleX,
                columns.bottom() - 1.0,
                middleZ,
                masks.visibility(),
                // a car's body is of the crates' object type; the level's own crates are not roofs, which the sink says
                masks.objects(),
                (owner, point, normal, fraction) -> {
                    if (owner instanceof ColliderComponent volume
                            && volume.roofEntry() != null
                            && volume.roofEntry().index == index) {
                        met[0] = (float) point.y;
                        return true;
                    }
                    return false;
                });
        return met[0];
    }

    // ---- the level's side ----

    public static void unload(Level level) {
        Index index = INDEXES.remove(level);
        if (index != null) {
            index.closed = true;
            recount(index);
        }
    }
}
