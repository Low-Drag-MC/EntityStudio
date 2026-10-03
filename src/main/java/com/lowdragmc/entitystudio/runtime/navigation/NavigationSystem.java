package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.navigation.NavBlockInfo;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.NavSectionBuilder;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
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
 *   <li><b>The server thread</b> notes what changed ({@link #blockChanged}, chunk loads and unloads),
 *       decides which sections are wanted ({@link NavInvoker}s), copies the ones to build
 *       ({@link NavSnapshot}) within a time budget, and publishes what comes back.</li>
 *   <li><b>Workers</b> ({@link NavWorkers}) build — from the copy only.</li>
 *   <li><b>Anyone</b> may read a published section ({@link #section}): it is immutable, and replaced
 *       whole.</li>
 * </ul>
 *
 * <h2>Versions</h2>
 *
 * <p>Each tracked section has a change count. A change bumps the count of every section whose cells it
 * can touch — its own, the one below (headroom), the one above (the floor of the cells at its bottom),
 * and the neighbours it borders (danger) — and marks them to rebuild. A build carries the count it was
 * copied at; one that comes back to a section that has changed since is thrown away, and the section
 * is built again from a fresh copy.
 *
 * <p>⚠️ A change that does not alter the block's {@link NavBlockInfo} costs nothing: redstone power, a
 * crop's age, a leaf's distance. That test is exact only because the info is everything the builder
 * reads.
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

    private static final Map<Level, NavigationSystem> SYSTEMS = new ConcurrentHashMap<>();

    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Entry> entries = new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet dirty = new LongLinkedOpenHashSet();
    private final ConcurrentHashMap<Long, NavSection> published = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Built> finished = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Long> changedElsewhere = new ConcurrentLinkedQueue<>();
    private final List<NavInvoker> invokers = new ArrayList<>();
    private final LongOpenHashSet loadedChunks = new LongOpenHashSet();
    private final LongOpenHashSet changedSections = new LongOpenHashSet();
    private int inFlight;
    private int rangeCountdown;
    private boolean rangeStale = true;

    private long builds;
    private long discarded;
    private long changesSeen;
    private final long[] buildTimings = new long[TIMINGS];
    private int timingCount;
    private long lastTickNanos;
    private long lastCopies;

    private static final class Entry {
        int version;
        boolean inFlight;
        double distance = Double.MAX_VALUE;
    }

    private record Built(long key, int version, int generation, NavSection section, long nanos) {
    }

    private NavigationSystem(ServerLevel level) {
        this.level = level;
    }

    // ---- per level ----

    /** This level's navigation, made on first use. */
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
        return !rangeStale && dirty.isEmpty() && inFlight == 0 && finished.isEmpty() && changedElsewhere.isEmpty();
    }

    /** Whether {@code key} is wanted or kept — tracked, built or not. */
    public boolean isTracked(long key) {
        return entries.containsKey(key);
    }

    /** The sections published or dropped since the last call. Server thread. */
    LongOpenHashSet drainChangedSections() {
        LongOpenHashSet copy = new LongOpenHashSet(changedSections);
        changedSections.clear();
        return copy;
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
        if (before == after && (before & NavBlockInfo.DYNAMIC) == 0) {
            return;
        }
        NavigationSystem system = SYSTEMS.get(level);
        if (system == null || system.entries.isEmpty()) {
            return;
        }
        if (!system.level.getServer().isSameThread()) {
            system.changedElsewhere.add(pos.asLong());
            return;
        }
        system.changedAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /** A new block table: every section was built from the old one. */
    static void blockTableChanged() {
        for (NavigationSystem system : SYSTEMS.values()) {
            system.level.getServer().execute(system::touchAll);
        }
    }

    void chunkLoaded(int cx, int cz) {
        loadedChunks.add(ChunkPos.asLong(cx, cz));
        touchChunks(cx, cz);
        rangeStale = true;
    }

    void chunkUnloaded(int cx, int cz) {
        loadedChunks.remove(ChunkPos.asLong(cx, cz));
        for (int sy = level.getMinSection(); sy < level.getMaxSection(); sy++) {
            long key = NavSection.key(cx, sy, cz);
            if (entries.remove(key) != null) {
                dirty.remove(key);
                if (published.remove(key) != null) {
                    changedSections.add(key);
                }
            }
        }
        // its neighbours' cells along the shared edge read it; they now read "unknown" there
        touchChunks(cx, cz);
        rangeStale = true;
    }

    private void touchChunks(int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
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
            entry.version++;
            dirty.add(key);
        }
    }

    /** Every tracked section built again — {@code /es nav rebuild}. Server thread. */
    void rebuildAll() {
        touchAll();
    }

    private void touchAll() {
        for (Long2ObjectMap.Entry<Entry> each : entries.long2ObjectEntrySet()) {
            each.getValue().version++;
            dirty.add(each.getLongKey());
        }
    }

    // ---- the tick ----

    /** Once per level tick, on the server thread. */
    void tick() {
        Long elsewhere;
        while ((elsewhere = changedElsewhere.poll()) != null) {
            changedAt(BlockPos.getX(elsewhere), BlockPos.getY(elsewhere), BlockPos.getZ(elsewhere));
        }
        NavBlockTable table = NavBlockTable.current();
        if (table == null) {
            return;
        }
        long start = System.nanoTime();
        drain(table);
        if (rangeStale || --rangeCountdown <= 0) {
            updateRange();
            rangeCountdown = RANGE_PERIOD_TICKS;
            rangeStale = false;
        }
        schedule(table, start);
        lastTickNanos = System.nanoTime() - start;
    }

    private void drain(NavBlockTable table) {
        Built built;
        while ((built = finished.poll()) != null) {
            inFlight--;
            Entry entry = entries.get(built.key());
            if (entry == null) {
                discarded++;
                continue;
            }
            entry.inFlight = false;
            if (built.section() == null) {
                // the build threw (reported where it did); left as it was until the next change touches it,
                // rather than retried every tick against the same blocks
                discarded++;
                continue;
            }
            if (built.generation() != table.generation() || built.version() != entry.version) {
                discarded++;
                dirty.add(built.key());
                continue;
            }
            published.put(built.key(), built.section());
            changedSections.add(built.key());
            builds++;
            buildTimings[(int) (timingCount++ % TIMINGS)] = built.nanos();
        }
    }

    /**
     * <b>Works out which sections are wanted</b>: within an invoker's generation radius and in a loaded
     * chunk (or every loaded chunk, when the server says so). What no invoker keeps any more is dropped.
     */
    private void updateRange() {
        invokers.removeIf(invoker -> !invoker.isValid());
        Long2DoubleOpenHashMap want = new Long2DoubleOpenHashMap();
        want.defaultReturnValue(Double.MAX_VALUE);
        LongOpenHashSet keep = new LongOpenHashSet();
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
                    boolean loaded = loadedChunks.contains(ChunkPos.asLong(sx, sz));
                    for (int sy = Math.max(minSection, cy - reach); sy <= Math.min(maxSection - 1, cy + reach); sy++) {
                        double dx = (sx << 4) + 8 - at.x;
                        double dy = (sy << 4) + 8 - at.y;
                        double dz = (sz << 4) + 8 - at.z;
                        double distance = Math.max(0, Math.sqrt(dx * dx + dy * dy + dz * dz) - SECTION_RADIUS);
                        long key = NavSection.key(sx, sy, sz);
                        if (distance <= removal) {
                            keep.add(key);
                        }
                        if (loaded && distance <= generation && distance < want.get(key)) {
                            want.put(key, distance);
                        }
                    }
                }
            }
        }
        if (ESServerConfig.navigationEverywhere()) {
            for (long chunk : loadedChunks) {
                int cx = ChunkPos.getX(chunk);
                int cz = ChunkPos.getZ(chunk);
                for (int sy = minSection; sy < maxSection; sy++) {
                    long key = NavSection.key(cx, sy, cz);
                    keep.add(key);
                    if (!want.containsKey(key)) {
                        want.put(key, 1.0E6);
                    }
                }
            }
        }
        ObjectIterator<Long2ObjectMap.Entry<Entry>> tracked = entries.long2ObjectEntrySet().fastIterator();
        while (tracked.hasNext()) {
            long key = tracked.next().getLongKey();
            if (!keep.contains(key) && !want.containsKey(key)) {
                tracked.remove();
                dirty.remove(key);
                if (published.remove(key) != null) {
                    changedSections.add(key);
                }
            }
        }
        for (Long2DoubleOpenHashMap.Entry wanted : want.long2DoubleEntrySet()) {
            long key = wanted.getLongKey();
            Entry entry = entries.get(key);
            if (entry == null) {
                entry = new Entry();
                entries.put(key, entry);
                dirty.add(key);
            }
            entry.distance = wanted.getDoubleValue();
        }
    }

    /**
     * <b>Copies and hands out the dirty sections</b>, nearest an invoker first, until the server-thread
     * budget is spent or enough builds are out.
     */
    private void schedule(NavBlockTable table, long start) {
        if (dirty.isEmpty() || inFlight >= MAX_IN_FLIGHT) {
            return;
        }
        long budget = ESServerConfig.navigationBudgetNanos();
        boolean inline = NavWorkers.threads() <= 0;
        long[] keys = dirty.toLongArray();
        int size = keys.length;
        double[] distances = new double[size];
        int[] index = new int[size];
        for (int i = 0; i < size; i++) {
            Entry entry = entries.get(keys[i]);
            distances[i] = entry == null ? Double.MAX_VALUE : entry.distance;
            index[i] = i;
        }
        IntArrays.quickSort(index, (a, b) -> Double.compare(distances[a], distances[b]));
        NavSnapshot.Copies copies = new NavSnapshot.Copies();
        for (int i = 0; i < size; i++) {
            if (inFlight >= MAX_IN_FLIGHT || System.nanoTime() - start > budget) {
                break;
            }
            long key = keys[index[i]];
            Entry entry = entries.get(key);
            if (entry == null) {
                dirty.remove(key);
                continue;
            }
            if (entry.inFlight) {
                continue;
            }
            dirty.remove(key);
            NavSnapshot snapshot = NavSnapshot.take(level, NavSection.keyX(key), NavSection.keyY(key),
                    NavSection.keyZ(key), entry.version, table.generation(), copies);
            entry.inFlight = true;
            inFlight++;
            Runnable work = () -> {
                long begin = System.nanoTime();
                NavSection section = null;
                try {
                    section = snapshot.build(NavWorkers.builder(), NavWorkers.window());
                } catch (RuntimeException e) {
                    // ⚠️ Reported and handed back, never swallowed by the pool: a build that never came
                    // back would leave its section "building" for good and the level never settled
                    WarnOnce.warn("nav-build-" + key, "[es] building navigation section {} {} {} failed: {}",
                            NavSection.keyX(key), NavSection.keyY(key), NavSection.keyZ(key), e.toString());
                } finally {
                    finished.add(new Built(key, snapshot.version, snapshot.generation, section,
                            System.nanoTime() - begin));
                }
            };
            if (inline || !NavWorkers.submit(PRIORITY_BUILD + (int) Math.min(entry.distance, 10_000), work)) {
                work.run();
            }
        }
        lastCopies = copies.size();
        if (inline) {
            drain(table);
        }
    }

    private void clear() {
        entries.clear();
        dirty.clear();
        published.clear();
        finished.clear();
        invokers.clear();
        loadedChunks.clear();
        changedSections.clear();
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
        NavSnapshot snapshot = null;
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            snapshot = NavSnapshot.take(level, sx, sy, sz, 0, generation, new NavSnapshot.Copies());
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
                        long builds, long discarded, long changesSeen, long buildP50Nanos, long buildP99Nanos,
                        long memoryBytes, long lastTickNanos, long lastCopies) {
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
        return new Stats(invokers.size(), entries.size(), published.size(), withCells, cells, dirty.size(), inFlight,
                builds, discarded, changesSeen, p50, p99, memory, lastTickNanos, lastCopies);
    }
}
