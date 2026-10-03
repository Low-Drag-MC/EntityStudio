package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.NavSectionBuilder;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import it.unimi.dsi.fastutil.longs.Long2DoubleMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleMaps;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * <b>One level's ground navigation data</b> — Unreal's {@code UNavigationSystemV1} for the part that
 * keeps navigation data alive (doc 50 §4.3). G1 builds and publishes {@link NavSection}s; G2 adds the
 * queries.
 *
 * <h2>Who does what</h2>
 *
 * <ul>
 *   <li><b>The server thread</b> notes what changed ({@link #blockChanged}, chunks becoming accessible and
 *       not), decides which sections are wanted ({@link NavInvoker}s), copies the ones to build
 *       ({@link NavSnapshot}) within a time budget, and publishes what comes back.</li>
 *   <li><b>Workers</b> ({@link NavWorkers}) build — from the copy only.</li>
 *   <li><b>Anyone</b> may read a published section ({@link #section}): it is immutable, and replaced
 *       whole.</li>
 * </ul>
 *
 * <h2>Versions</h2>
 *
 * <p>The level keeps one change clock. A change moves it on and stamps the new time on every tracked
 * section whose cells it can touch — its own, the one below (headroom), the one above (the floor of the
 * cells at its bottom), and the neighbours it borders (danger) — and marks them to rebuild. A build
 * carries the time it was copied at and the very entry it was copied for:
 *
 * <ul>
 *   <li>one that comes back to an entry no longer tracked is thrown away — a section dropped and tracked
 *       again is a new entry, so nothing built for the old one can land on it;</li>
 *   <li>one that comes back older than its entry is published all the same — it is newer than what was
 *       there — and the section is built again. Throwing it away instead starves a section that changes
 *       every tick (a redstone clock, a piston) of ever being published.</li>
 * </ul>
 *
 * <p>A clock rather than a count per section: a version is never reused, not by a section dropped and
 * tracked again either, so anything that remembers one (a path) can tell.
 *
 * <p>⚠️ A change that does not alter the block's {@link NavBlockInfo} costs nothing: redstone power, a
 * crop's age, a leaf's distance. That test is exact only because the info is everything the builder
 * reads — save for blocks worked out where they are, whose hooks may read their neighbours: a change
 * next to one of those counts.
 *
 * <h2>Chunks</h2>
 *
 * <p>Only sections of accessible chunks — full status, the ones a body can be in — are tracked. A chunk a
 * player walks away from becomes inaccessible long before it unloads, with no event; {@code ChunkMapNavMixin}
 * reports every change of full status, both ways ({@link #chunkStatusChanged}).
 */
public final class NavigationSystem {

    /** How often the wanted set is worked out again, in ticks — Unreal refreshes its invokers once a second. */
    private static final int RANGE_PERIOD_TICKS = 20;
    /** Builds handed to workers and not yet back, at most. */
    private static final int MAX_IN_FLIGHT = 256;
    /** Half a section's diagonal: a section is in range when any of it could be. */
    private static final double SECTION_RADIUS = Math.sqrt(3 * 8 * 8);
    private static final int PRIORITY_BUILD = 1000;
    private static final int TIMINGS = 512;
    /**
     * Dirty sections wait in bands of 16 blocks' distance from the nearest invoker, nearest band first — not
     * sorted: within a band, first come first served. The last band is everything farther, and
     * "everywhere".
     */
    private static final int BANDS = 17;
    /** The distance of a section nothing is near — wanted only because the server builds everywhere. */
    private static final double FAR = 1.0E6;

    private static final Map<Level, NavigationSystem> SYSTEMS = new ConcurrentHashMap<>();

    private final ServerLevel level;
    private final LoadedLevelReader reader;
    private final Long2ObjectOpenHashMap<Entry> entries = new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet[] bands = new LongLinkedOpenHashSet[BANDS];
    private int dirtyCount;
    private final ConcurrentHashMap<Long, NavSection> published = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Built> finished = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Long> changedElsewhere = new ConcurrentLinkedQueue<>();
    private final List<NavInvoker> invokers = new ArrayList<>();
    private final LongOpenHashSet accessibleChunks = new LongOpenHashSet();
    /** Sections last copied holding a block worked out where it is. */
    private final LongOpenHashSet dynamicSections = new LongOpenHashSet();
    private final Long2DoubleOpenHashMap want = new Long2DoubleOpenHashMap();
    private final LongOpenHashSet keep = new LongOpenHashSet();
    private long clock;
    private int inFlight;
    private int rangeCountdown;
    private boolean rangeStale = true;

    private long builds;
    private long empties;
    private long discarded;
    private long failed;
    private long changesSeen;
    private final long[] buildTimings = new long[TIMINGS];
    private long timingCount;
    private long lastTickNanos;
    private long lastCopies;

    /** A tracked section: wanted, or kept since it was. */
    private static final class Entry {
        final long key;
        /** The clock when it last changed. */
        long version;
        double distance = FAR;
        /** The band it waits in to be built, or −1. */
        int band = -1;
        boolean inFlight;
        /** No longer tracked — a build still out for it is for nobody. Read by the worker, to skip it. */
        volatile boolean dropped;

        Entry(long key, long version) {
            this.key = key;
            this.version = version;
        }
    }

    private record Built(Entry entry, long version, int generation, @Nullable NavSection section, long nanos) {
    }

    private NavigationSystem(ServerLevel level) {
        this.level = level;
        this.reader = new LoadedLevelReader(level);
        for (int i = 0; i < BANDS; i++) {
            bands[i] = new LongLinkedOpenHashSet();
        }
        want.defaultReturnValue(Double.MAX_VALUE);
    }

    // ---- per level ----

    /**
     * This level's navigation, made on first use. Made for every server level as it loads
     * ({@code NavigationEvents}), before any of its chunks are — one made later would not know them.
     */
    public static NavigationSystem of(ServerLevel level) {
        return SYSTEMS.computeIfAbsent(level, l -> new NavigationSystem((ServerLevel) l));
    }

    @Nullable
    public static NavigationSystem existing(Level level) {
        return SYSTEMS.get(level);
    }

    /** A level that unloaded takes its navigation with it. Fired with {@code ESLevelRuntime.unload}. */
    public static void unload(Level level) {
        NavigationSystem system = SYSTEMS.remove(level);
        if (system != null) {
            system.clear();
        }
    }

    public static void unloadAll() {
        for (Level level : List.copyOf(SYSTEMS.keySet())) {
            unload(level);
        }
    }

    public ServerLevel level() {
        return level;
    }

    // ---- invokers ----

    public void addInvoker(NavInvoker invoker) {
        invokers.add(invoker);
        rangeStale = true;
    }

    public void removeInvoker(NavInvoker invoker) {
        if (invokers.remove(invoker)) {
            rangeStale = true;
        }
    }

    // ---- reading ----

    /** The published section at {@code key} ({@code SectionPos.asLong}), or null. Any thread. */
    @Nullable
    public NavSection section(long key) {
        return published.get(key);
    }

    @Nullable
    public NavSection section(int sx, int sy, int sz) {
        return published.get(NavSection.key(sx, sy, sz));
    }

    /** Every published section. Any thread; a section published or dropped meanwhile may or may not be seen. */
    public void forEachSection(Consumer<NavSection> visitor) {
        published.values().forEach(visitor);
    }

    /**
     * <b>Nothing left to do</b>: every wanted section has been built from the latest change it saw. What a
     * test waits for.
     */
    public boolean isSettled() {
        return !rangeStale && dirtyCount == 0 && inFlight == 0 && finished.isEmpty() && changedElsewhere.isEmpty();
    }

    /** Whether {@code key} is wanted or kept — tracked, built or not. */
    public boolean isTracked(long key) {
        return entries.containsKey(key);
    }

    /** The clock's time now: every version stamped so far is at most this. Server thread. */
    public long clock() {
        return clock;
    }

    /**
     * The clock when the tracked section at {@code key} last changed — what its next build will carry — or −1
     * when it is not tracked. Server thread. Unlike the published section's version, it moves the moment a
     * change is seen, not when the rebuild lands.
     */
    public long version(long key) {
        Entry entry = entries.get(key);
        return entry == null ? -1L : entry.version;
    }

    // ---- what changed ----

    /**
     * <b>A block changed</b> — from {@code LevelChunkNavMixin}, at the line the section's storage changes.
     *
     * <p>On the server thread, ordinarily. A change from any other thread (a mod writing a loaded chunk
     * from a worker) is queued and taken up at the next tick rather than touching state the server
     * thread owns.
     */
    public static void blockChanged(Level level, BlockPos pos, BlockState previous, BlockState now) {
        long before = NavBlockTable.info(previous);
        long after = NavBlockTable.info(now);
        boolean same = before == after && (before & NavBlockInfo.DYNAMIC) == 0;
        if (same) {
            // nothing of its own changed; only a block worked out where it is, next to it, could care
            NavBlockTable table = NavBlockTable.current();
            if (table == null || table.dynamic() == 0) {
                return;
            }
        }
        NavigationSystem system = SYSTEMS.get(level);
        if (system == null) {
            return;
        }
        if (!system.level.getServer().isSameThread()) {
            system.changedElsewhere.add(pos.asLong());
            return;
        }
        if (system.entries.isEmpty() || same && !system.nextToDynamic(pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        system.changedAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * Whether the block at ({@code x}, {@code y}, {@code z}) is in, or on the border of, a section holding
     * a block worked out where it is. Its neighbours, then — the reach a hook that looks around itself
     * ordinarily has; a hook that looks farther is not followed.
     */
    private boolean nextToDynamic(int x, int y, int z) {
        if (dynamicSections.isEmpty()) {
            return false;
        }
        int sx = x >> 4;
        int sy = y >> 4;
        int sz = z >> 4;
        int lx = x & 15;
        int ly = y & 15;
        int lz = z & 15;
        for (int dy = ly == 0 ? -1 : 0; dy <= (ly == 15 ? 1 : 0); dy++) {
            for (int dz = lz == 0 ? -1 : 0; dz <= (lz == 15 ? 1 : 0); dz++) {
                for (int dx = lx == 0 ? -1 : 0; dx <= (lx == 15 ? 1 : 0); dx++) {
                    if (dynamicSections.contains(NavSection.key(sx + dx, sy + dy, sz + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A new block table: every section was built from the old one. */
    static void blockTableChanged() {
        for (NavigationSystem system : SYSTEMS.values()) {
            system.level.getServer().execute(system::touchAll);
        }
    }

    /**
     * <b>A chunk became accessible, or stopped being</b> — from {@code ChunkMapNavMixin}, on every change of
     * the chunk's full status. Idempotent: a chunk rising from full to ticking is reported again.
     */
    public static void chunkStatusChanged(ServerLevel level, int cx, int cz, boolean accessible) {
        NavigationSystem system = SYSTEMS.get(level);
        if (system == null) {
            return;
        }
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> chunkStatusChanged(level, cx, cz, accessible));
            return;
        }
        if (accessible) {
            system.chunkAccessible(cx, cz);
        } else {
            system.chunkInaccessible(cx, cz);
        }
    }

    private void chunkAccessible(int cx, int cz) {
        if (!accessibleChunks.add(ChunkPos.asLong(cx, cz))) {
            return;
        }
        // its neighbours' cells along the shared edge read it as unknown until now
        touchColumns(cx, cz);
        // and its own sections that something wants — worked out here, not by redoing the whole range
        int minSection = level.getMinSection();
        double[] nearest = new double[level.getMaxSection() - minSection];
        Arrays.fill(nearest, ESServerConfig.navigationEverywhere() ? FAR : Double.MAX_VALUE);
        for (NavInvoker invoker : invokers) {
            if (!invoker.isValid()) {
                continue;
            }
            Vec3 at = invoker.position();
            double generation = invoker.generationRadius();
            for (int i = 0; i < nearest.length; i++) {
                double distance = distance(at, cx, minSection + i, cz);
                if (distance <= generation && distance < nearest[i]) {
                    nearest[i] = distance;
                }
            }
        }
        for (int i = 0; i < nearest.length; i++) {
            if (nearest[i] != Double.MAX_VALUE) {
                track(NavSection.key(cx, minSection + i, cz), nearest[i]);
            }
        }
    }

    private void chunkInaccessible(int cx, int cz) {
        if (!accessibleChunks.remove(ChunkPos.asLong(cx, cz))) {
            return;
        }
        for (int sy = level.getMinSection(); sy < level.getMaxSection(); sy++) {
            long key = NavSection.key(cx, sy, cz);
            Entry entry = entries.remove(key);
            if (entry != null) {
                retire(entry);
            }
            dynamicSections.remove(key);
        }
        // its neighbours' cells along the shared edge read it; they now read "unknown" there
        touchColumns(cx, cz);
    }

    private void touchColumns(int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int sy = level.getMinSection(); sy < level.getMaxSection(); sy++) {
                    touch(NavSection.key(cx + dx, sy, cz + dz));
                }
            }
        }
    }

    /**
     * Every section whose cells the block at ({@code x}, {@code y}, {@code z}) can touch, rebuilt — see
     * the class notes. Kept in step with what {@link NavSectionBuilder} reads: headroom up to
     * {@link NavSectionBuilder#HEADROOM_REACH} blocks straight up, the floor one block down, danger one
     * block around.
     */
    private void changedAt(int x, int y, int z) {
        changesSeen++;
        int sx = x >> 4;
        int sy = y >> 4;
        int sz = z >> 4;
        int lx = x & 15;
        int ly = y & 15;
        int lz = z & 15;
        touch(NavSection.key(sx, sy, sz));
        if (ly < NavSectionBuilder.HEADROOM_REACH) {
            touch(NavSection.key(sx, sy - 1, sz));
        }
        if (ly == 15) {
            touch(NavSection.key(sx, sy + 1, sz));
        }
        int dxLo = lx == 0 ? -1 : 0;
        int dxHi = lx == 15 ? 1 : 0;
        int dzLo = lz == 0 ? -1 : 0;
        int dzHi = lz == 15 ? 1 : 0;
        if (dxLo == 0 && dxHi == 0 && dzLo == 0 && dzHi == 0) {
            return;
        }
        int dyLo = ly == 0 ? -1 : 0;
        int dyHi = ly == 15 ? 1 : 0;
        for (int dx = dxLo; dx <= dxHi; dx++) {
            for (int dz = dzLo; dz <= dzHi; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = dyLo; dy <= dyHi; dy++) {
                    touch(NavSection.key(sx + dx, sy + dy, sz + dz));
                }
            }
        }
    }

    private void touch(long key) {
        Entry entry = entries.get(key);
        if (entry != null) {
            stamp(entry);
        }
    }

    /** {@code entry} changed now: a new version, and built again once no build is out for it. */
    private void stamp(Entry entry) {
        entry.version = ++clock;
        if (!entry.inFlight) {
            markDirty(entry);
        }
    }

    private void markDirty(Entry entry) {
        if (entry.band >= 0) {
            return;
        }
        int band = band(entry.distance);
        bands[band].add(entry.key);
        entry.band = band;
        dirtyCount++;
    }

    private void unmarkDirty(Entry entry) {
        if (entry.band < 0) {
            return;
        }
        bands[entry.band].remove(entry.key);
        entry.band = -1;
        dirtyCount--;
    }

    private static int band(double distance) {
        return (int) Math.min(BANDS - 1, Math.max(0, distance / 16.0));
    }

    /** Every tracked section built again — {@code /es nav rebuild}. Server thread. */
    void rebuildAll() {
        touchAll();
    }

    private void touchAll() {
        for (Entry entry : entries.values()) {
            stamp(entry);
        }
    }

    /** Tracks {@code key} at {@code distance}, or brings a tracked one's distance up to date. */
    private void track(long key, double distance) {
        Entry entry = entries.get(key);
        if (entry == null) {
            entry = new Entry(key, ++clock);
            entry.distance = distance;
            entries.put(key, entry);
            markDirty(entry);
            return;
        }
        entry.distance = distance;
        if (entry.band >= 0 && entry.band != band(distance)) {
            unmarkDirty(entry);
            markDirty(entry);
        }
    }

    /** {@code entry} is no longer tracked (and already out of {@link #entries}). */
    private void retire(Entry entry) {
        entry.dropped = true;
        unmarkDirty(entry);
        published.remove(entry.key);
    }

    // ---- the tick ----

    /** Once per level tick, on the server thread. */
    void tick() {
        long start = System.nanoTime();
        Long elsewhere;
        while ((elsewhere = changedElsewhere.poll()) != null) {
            changedAt(BlockPos.getX(elsewhere), BlockPos.getY(elsewhere), BlockPos.getZ(elsewhere));
        }
        NavBlockTable table = NavBlockTable.current();
        if (table == null) {
            return;
        }
        drain(table);
        if (rangeStale || --rangeCountdown <= 0) {
            updateRange();
            rangeCountdown = RANGE_PERIOD_TICKS;
            rangeStale = false;
        }
        schedule(table);
        lastTickNanos = System.nanoTime() - start;
    }

    private void drain(NavBlockTable table) {
        Built built;
        while ((built = finished.poll()) != null) {
            inFlight--;
            Entry entry = built.entry();
            entry.inFlight = false;
            if (entry.dropped) {
                discarded++;
                continue;
            }
            if (built.section() == null) {
                // the build threw (reported where it did); left as it was until the next change touches it,
                // rather than retried every tick against the same blocks
                failed++;
                if (built.version() != entry.version) {
                    markDirty(entry);
                }
                continue;
            }
            if (built.generation() != table.generation()) {
                discarded++;
                markDirty(entry);
                continue;
            }
            published.put(entry.key, built.section());
            builds++;
            buildTimings[(int) (timingCount++ % TIMINGS)] = built.nanos();
            if (built.version() != entry.version) {
                // changed while it was building: what came back is still newer than what was there
                markDirty(entry);
            }
        }
    }

    /**
     * <b>Works out which sections are wanted</b>: within an invoker's generation radius and in an accessible
     * chunk (or every accessible chunk, when the server says so). What no invoker keeps any more is
     * dropped.
     */
    private void updateRange() {
        invokers.removeIf(invoker -> !invoker.isValid());
        want.clear();
        keep.clear();
        int minSection = level.getMinSection();
        int maxSection = level.getMaxSection();
        for (NavInvoker invoker : invokers) {
            Vec3 at = invoker.position();
            double generation = invoker.generationRadius();
            double removal = Math.max(invoker.removalRadius(), generation);
            int reach = (int) Math.ceil(removal / 16.0) + 1;
            int cx = Mth.floor(at.x) >> 4;
            int cy = Mth.floor(at.y) >> 4;
            int cz = Mth.floor(at.z) >> 4;
            for (int sz = cz - reach; sz <= cz + reach; sz++) {
                for (int sx = cx - reach; sx <= cx + reach; sx++) {
                    boolean accessible = accessibleChunks.contains(ChunkPos.asLong(sx, sz));
                    for (int sy = Math.max(minSection, cy - reach); sy <= Math.min(maxSection - 1, cy + reach); sy++) {
                        double distance = distance(at, sx, sy, sz);
                        long key = NavSection.key(sx, sy, sz);
                        if (distance <= removal) {
                            keep.add(key);
                        }
                        if (accessible && distance <= generation && distance < want.get(key)) {
                            want.put(key, distance);
                        }
                    }
                }
            }
        }
        if (ESServerConfig.navigationEverywhere()) {
            LongIterator chunks = accessibleChunks.iterator();
            while (chunks.hasNext()) {
                long chunk = chunks.nextLong();
                int cx = ChunkPos.getX(chunk);
                int cz = ChunkPos.getZ(chunk);
                for (int sy = minSection; sy < maxSection; sy++) {
                    long key = NavSection.key(cx, sy, cz);
                    keep.add(key);
                    if (!want.containsKey(key)) {
                        want.put(key, FAR);
                    }
                }
            }
        }
        ObjectIterator<Entry> tracked = entries.values().iterator();
        while (tracked.hasNext()) {
            Entry entry = tracked.next();
            if (!keep.contains(entry.key) && !want.containsKey(entry.key)) {
                tracked.remove();
                retire(entry);
            }
        }
        for (Long2DoubleMap.Entry wanted : Long2DoubleMaps.fastIterable(want)) {
            track(wanted.getLongKey(), wanted.getDoubleValue());
        }
    }

    private static double distance(Vec3 at, int sx, int sy, int sz) {
        double dx = (sx << 4) + 8 - at.x;
        double dy = (sy << 4) + 8 - at.y;
        double dz = (sz << 4) + 8 - at.z;
        return Math.max(0, Math.sqrt(dx * dx + dy * dy + dz * dz) - SECTION_RADIUS);
    }

    /**
     * <b>Copies and hands out the dirty sections</b>, nearest band first, until the server-thread budget is
     * spent or enough builds are out — and at least one a tick, so a tick spent elsewhere does not stop
     * them. The budget is this loop's own: draining and the range are not charged to it.
     *
     * <p>A section the live palettes already say is empty is published as such here, with no copy and no
     * worker — most of a world is sky or stone.
     */
    private void schedule(NavBlockTable table) {
        if (dirtyCount == 0 || inFlight >= MAX_IN_FLIGHT) {
            lastCopies = 0;
            return;
        }
        long budget = ESServerConfig.navigationBudgetNanos();
        boolean inline = NavWorkers.threads() <= 0;
        long start = System.nanoTime();
        boolean first = true;
        NavSnapshot.Copies copies = new NavSnapshot.Copies(level, reader, dynamicSections);
        bands:
        for (LongLinkedOpenHashSet band : bands) {
            while (!band.isEmpty()) {
                if (inFlight >= MAX_IN_FLIGHT || !first && System.nanoTime() - start > budget) {
                    break bands;
                }
                first = false;
                long key = band.removeFirstLong();
                dirtyCount--;
                Entry entry = entries.get(key);
                entry.band = -1;
                int sx = NavSection.keyX(key);
                int sy = NavSection.keyY(key);
                int sz = NavSection.keyZ(key);
                LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
                if (chunk == null) {
                    // not accessible after all; it will be tracked again when it is
                    entries.remove(key);
                    retire(entry);
                    continue;
                }
                if (NavSnapshot.cannotHoldCells(chunk, sy)) {
                    published.put(key, NavSection.empty(sx, sy, sz, entry.version, table.generation()));
                    empties++;
                    continue;
                }
                NavSnapshot snapshot = NavSnapshot.take(sx, sy, sz, entry.version, table.generation(), copies);
                entry.inFlight = true;
                inFlight++;
                Runnable work = () -> build(entry, snapshot);
                if (inline || !NavWorkers.submit(PRIORITY_BUILD + (int) Math.min(entry.distance, 10_000), work)) {
                    work.run();
                }
            }
        }
        lastCopies = copies.size();
        if (inline) {
            drain(table);
        }
    }

    /** On a worker (or inline): builds, and always hands something back, even when it throws. */
    private void build(Entry entry, NavSnapshot snapshot) {
        long begin = System.nanoTime();
        NavSection section = null;
        try {
            if (entry.dropped) {
                return;
            }
            section = snapshot.build(NavWorkers.builder(), NavWorkers.window());
        } catch (RuntimeException e) {
            // ⚠️ Reported and handed back, never swallowed by the pool: a build that never came back would
            // leave its section "building" for good and the level never settled
            WarnOnce.warn("nav-build-" + e.getClass().getName(), "[es] building navigation section {} {} {} failed: {}",
                    snapshot.sx, snapshot.sy, snapshot.sz, e.toString());
        } finally {
            finished.add(new Built(entry, snapshot.version, snapshot.generation, section, System.nanoTime() - begin));
        }
    }

    private void clear() {
        for (Entry entry : entries.values()) {
            entry.dropped = true;
        }
        entries.clear();
        for (LongLinkedOpenHashSet band : bands) {
            band.clear();
        }
        dirtyCount = 0;
        published.clear();
        finished.clear();
        invokers.clear();
        accessibleChunks.clear();
        dynamicSections.clear();
        inFlight = 0;
    }

    // ---- what it costs ----

    /** One section's copy and build, timed — what {@link #measure} answers. */
    public record Measured(NavSection section, long copyNanos, long buildNanos) {
    }

    /**
     * <b>Copies and builds one section {@code iterations} times on the calling thread</b> and says what each
     * took on average — the instrument {@code NavigationBenchGameTest} reads. Nothing is published.
     *
     * <p>The copy is of the whole 3 × 3 × 3 neighbourhood with nothing shared, which is the most a copy
     * ever costs; in a real tick neighbours share theirs. Server thread.
     */
    public Measured measure(int sx, int sy, int sz, int iterations) {
        NavBlockTable table = NavBlockTable.current();
        int generation = table == null ? 0 : table.generation();
        LongOpenHashSet scratch = new LongOpenHashSet();
        NavSnapshot snapshot = null;
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            snapshot = NavSnapshot.take(sx, sy, sz, 0, generation, new NavSnapshot.Copies(level, reader, scratch));
        }
        long copy = (System.nanoTime() - start) / iterations;
        NavSection section = null;
        start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            section = snapshot.build(NavWorkers.builder(), NavWorkers.window());
        }
        long build = (System.nanoTime() - start) / iterations;
        return new Measured(section, copy, build);
    }

    /** What {@code /es nav stats} prints. */
    public record Stats(int invokers, int tracked, int published, int withCells, int cells, int dirty, int inFlight,
                        long builds, long empties, long discarded, long failed, long changesSeen, long buildP50Nanos,
                        long buildP99Nanos, long memoryBytes, long lastTickNanos, long lastCopies) {
    }

    public Stats stats() {
        int withCells = 0;
        int cells = 0;
        long memory = 0;
        for (NavSection section : published.values()) {
            memory += section.memoryBytes();
            if (!section.isEmpty()) {
                withCells++;
                cells += section.size();
            }
        }
        int samples = (int) Math.min(timingCount, TIMINGS);
        long[] sorted = Arrays.copyOf(buildTimings, samples);
        Arrays.sort(sorted);
        long p50 = samples == 0 ? 0 : sorted[samples / 2];
        long p99 = samples == 0 ? 0 : sorted[Math.min(samples - 1, (int) (samples * 0.99))];
        return new Stats(invokers.size(), entries.size(), published.size(), withCells, cells, dirtyCount, inFlight,
                builds, empties, discarded, failed, changesSeen, p50, p99, memory, lastTickNanos, lastCopies);
    }
}
