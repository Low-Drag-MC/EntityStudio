package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.ESServerConfig;
import com.lowdragmc.entitystudio.core.navigation.*;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleMaps;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One level's ground navigation data — Unreal's {@code UNavigationSystemV1} for the part that keeps navigation data
 * alive (doc 50 §4.3): it builds and publishes {@link NavSection}s, and answers the queries on them.
 *
 * <p>Who does what:
 *
 * <ul>
 *   <li>the server thread notes what changed ({@link #blockChanged}, chunks becoming accessible and not), decides
 *       which sections are wanted ({@link NavInvoker}s), copies the ones to build ({@link NavSnapshot}) within a time
 *       budget, and publishes what comes back;</li>
 *   <li>workers ({@link NavWorkers}) build, from the copy only;</li>
 *   <li>anyone may read a published section ({@link #section}): it is immutable, and replaced whole.</li>
 * </ul>
 *
 * <p>Versions: the level keeps one change clock. A change moves it on and stamps the new time on every tracked
 * section whose cells it can touch — its own, the one below (headroom), the one above (the floor of the cells at its
 * bottom), and the neighbours it borders (danger) — and marks them to rebuild. A build carries the time it was copied
 * at and the very entry it was copied for:
 *
 * <ul>
 *   <li>one that comes back to an entry no longer tracked is thrown away: a section dropped and tracked again is a
 *       new entry, so nothing built for the old one can land on it;</li>
 *   <li>one that comes back older than its entry is published all the same (it is newer than what was there), and
 *       the section is built again. Throwing it away instead starves a section that changes every tick (a redstone
 *       clock, a piston) of ever being published.</li>
 * </ul>
 *
 * <p>A clock rather than a count per section: a version is never reused, not by a section dropped and tracked again
 * either, so anything that remembers one (a path) can tell.
 *
 * <p>A change that does not alter the block's {@link NavBlockInfo} costs nothing: redstone power, a crop's age, a
 * leaf's distance. That test is exact only because the info is everything the builder reads — save for blocks worked
 * out where they are, whose hooks may read their neighbours: a change next to one of those counts.
 *
 * <p>Only sections of accessible chunks (full status, the ones a body can be in) are tracked. A chunk a player walks
 * away from becomes inaccessible long before it unloads, with no event; {@code ChunkMapNavMixin} reports every change
 * of full status, both ways ({@link #chunkStatusChanged}).
 */
public final class NavigationSystem {

    /** How often the wanted set is worked out again, in ticks — Unreal refreshes its invokers once a second. */
    private static final int RANGE_PERIOD_TICKS = 20;
    /** Builds handed to workers and not yet back, at most. */
    private static final int MAX_IN_FLIGHT = 256;
    /** Half a section's diagonal: a section is in range when any of it could be. */
    private static final double SECTION_RADIUS = Math.sqrt(3 * 8 * 8);
    /** How many of the latest builds and queries — the level's, whosever — {@link Stats}' percentiles are of. */
    public static final int TIMINGS = 512;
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
    private final int minSection;
    private final int maxSection;
    private final LoadedLevelReader reader;
    /** The coarser levels of the region graph over this level's sections (doc 50 §5.12). */
    private final NavRegionHierarchy hierarchy = new NavRegionHierarchy();
    /** A worker is making the hierarchy's marked cells again. Set on the server thread, cleared by the worker. */
    private final AtomicBoolean remaking = new AtomicBoolean();

    private final NavSectionSource searchSource = new NavSectionSource() {
        @Nullable
        @Override
        public NavSection section(int sx, int sy, int sz) {
            return searchSection(sx, sy, sz);
        }

        @Override
        public NavRegionHierarchy hierarchy() {
            return hierarchy;
        }

        @Override
        public int minSectionY() {
            return minSection;
        }

        @Override
        public int maxSectionY() {
            return maxSection - 1;
        }

        @Override
        public long sky(int sx, int sy, int sz) {
            Sky sky = skies.get(ChunkPos.asLong(sx, sz));
            return sky != null && sy << 4 >= sky.start() ? sky.version() : -1L;
        }

        @Override
        public NavLinkSet links() {
            return linkSet;
        }
    };
    /**
     * Per accessible chunk, where its sky starts — a block over the top of its highest block that is not air, as
     * {@code WORLD_SURFACE} counts (water, grass, a cobweb too) — and the clock when it last rose (doc 59 §5.6). Read by
     * searches on any thread.
     */
    private final ConcurrentHashMap<Long, Sky> skies = new ConcurrentHashMap<>();
    /** Accessible chunks whose sky could not be worked out when they became so. Server thread. */
    private final LongOpenHashSet skiesOwed = new LongOpenHashSet();

    /**
     * @param floor         over the blocks: only ever rises while the chunk is loaded
     * @param modifierFloor over the blocks the modifiers closing the air cover now, {@link Integer#MIN_VALUE} for none
     *                      (doc 60 §3.1): worked out again as they come, go and move — a box flown across the world
     *                      leaves no sky raised behind it
     * @param surfaceFloor  over the buildable surfaces there now ({@link BuildableSurfaces#navSky}, doc 83 §17), the
     *                      same way
     */
    private record Sky(int floor, int modifierFloor, int surfaceFloor, long version) {
        int start() {
            return Math.max(floor, Math.max(modifierFloor, surfaceFloor));
        }
    }

    /**
     * Chunk {@code key}'s sky made {@code floor}, {@code modifierFloor} and {@code surfaceFloor}: a new version only when
     * it rose a section.
     */
    private void putSky(long key, Sky sky, int floor, int modifierFloor, int surfaceFloor) {
        int now = Math.max(floor, Math.max(modifierFloor, surfaceFloor));
        boolean sectionLost = (now + 15) >> 4 > (sky.start() + 15) >> 4;
        skies.put(key, new Sky(floor, modifierFloor, surfaceFloor, sectionLost ? ++clock : sky.version()));
    }

    /** The level unloaded: nothing more is asked or answered. */
    private volatile boolean closed;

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
    /**
     * Sections kept for whoever pinned them, wanted by an invoker or not (doc 50 §5.8): by owner, each until the game
     * time beside it.
     */
    private final Map<Object, Long2LongOpenHashMap> pins = new IdentityHashMap<>();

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
    /** Running totals since the level loaded: navigation's own server-thread time, and the builds' time on workers. */
    private long tickNanosTotal;

    private long buildNanosTotal;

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

    private record Built(Entry entry, long version, int generation, @Nullable NavSection section, long nanos) {}

    private NavigationSystem(ServerLevel level) {
        this.level = level;
        this.minSection = level.getMinSection();
        this.maxSection = level.getMaxSection();
        this.reader = new LoadedLevelReader(level);
        for (int i = 0; i < BANDS; i++) {
            bands[i] = new LongLinkedOpenHashSet();
        }
        want.defaultReturnValue(Double.MAX_VALUE);
    }

    // ---- per level ----

    /**
     * This level's navigation, made on first use. Made for every server level as it loads ({@code NavigationEvents}),
     * before any of its chunks are — one made later would not know them.
     *
     * <p>A level the server no longer has (it unloaded) gets a closed navigation that answers nothing, and is not
     * kept: one kept would hold the dead level until the server stops.
     */
    public static NavigationSystem of(ServerLevel level) {
        NavigationSystem system = SYSTEMS.get(level);
        if (system != null) {
            return system;
        }
        if (level.getServer().getLevel(level.dimension()) != level) {
            NavigationSystem gone = new NavigationSystem(level);
            gone.closed = true;
            return gone;
        }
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

    /** The invokers registered for a body by its own name — Register Navigation Invoker's (doc 50 §5.11). */
    private final Map<Entity, NavInvoker> bodyInvokers = new IdentityHashMap<>();

    /**
     * Has navigation built round {@code body}, wherever it goes in this level, within {@code generationRadius} blocks
     * and kept within {@code removalRadius} — Unreal's {@code RegisterNavigationInvoker}, keyed by the body as Unreal's
     * is by its actor: called again for the same body, the radii change. Forgotten once the body is gone from this
     * level — removed, or gone to another one, where it is registered again if it is to be (a player's own tree is
     * built again there, and its scripts begin again). Server thread.
     */
    public void registerInvoker(Entity body, double generationRadius, double removalRadius) {
        unregisterInvoker(body);
        NavInvoker made = NavInvoker.following(
                body::position,
                Math.max(0, generationRadius),
                Math.max(0, removalRadius),
                () -> !body.isRemoved() && body.level() == level);
        bodyInvokers.put(body, made);
        addInvoker(made);
    }

    /** No more building round {@code body} for its own sake — Unreal's {@code UnregisterNavigationInvoker}. */
    public void unregisterInvoker(Entity body) {
        NavInvoker made = bodyInvokers.remove(body);
        if (made != null) {
            removeInvoker(made);
        }
    }

    // ---- modifiers (doc 60 §3.1) ----

    /** The boxes changing the ground's area, by owner, as each last said. Server thread. */
    private final Map<Object, NavModifier> modifiers = new IdentityHashMap<>();
    /**
     * Owners whose box goes where they go: asked every tick, and owners of their own modifier. A set: every body shape
     * on the server is one.
     */
    private final Set<NavModifierSource> modifierSources = new LinkedHashSet<>();

    /**
     * Puts {@code owner}'s modifier in place of the one it had; null takes it away. Unreal's modifier refreshed: every
     * section the old box or the new one touches is built again, so every path through them is found again; a box that
     * moved within the same columns, blocks and sixteenths of floor ({@link NavModifier#sameCells}) changes nothing
     * built, and rebuilds nothing. Kept until taken away, or the level unloads. Server thread.
     */
    public void setModifier(Object owner, @Nullable NavModifier modifier) {
        NavModifier old = modifier == null ? modifiers.remove(owner) : modifiers.put(owner, modifier);
        if (old == modifier || old != null && old.sameCells(modifier)) {
            return;
        }
        if (old != null) {
            touchModifier(old);
        }
        if (modifier != null) {
            touchModifier(modifier);
        }
        // what flies through the sky takes it for air without building it (doc 59 §5.6): over a box closing the air, no
        // sky — and back down once it has gone
        if (old != null && old.closes()) {
            reworkModifierSkies(old);
        }
        if (modifier != null && modifier.closes()) {
            reworkModifierSkies(modifier);
        }
    }

    /** Takes {@code owner}'s modifier away. Server thread. */
    public void removeModifier(Object owner) {
        setModifier(owner, null);
    }

    /** {@code owner}'s modifier, or null. Server thread. */
    @Nullable
    public NavModifier modifier(Object owner) {
        return modifiers.get(owner);
    }

    /** Has {@code source}'s modifier follow it, from this tick until it is no longer valid or is removed. Server thread. */
    public void addModifierSource(NavModifierSource source) {
        if (modifierSources.add(source)) {
            setModifier(source, source.isValid() ? source.modifier() : null);
        }
    }

    /** {@code source}'s modifier taken away, and the source asked no more. Server thread. */
    public void removeModifierSource(NavModifierSource source) {
        if (modifierSources.remove(source)) {
            setModifier(source, null);
        }
    }

    private void pollModifiers() {
        for (Iterator<NavModifierSource> it = modifierSources.iterator(); it.hasNext(); ) {
            NavModifierSource source = it.next();
            if (!source.isValid()) {
                it.remove();
                setModifier(source, null);
            } else {
                setModifier(source, source.modifier());
            }
        }
    }

    /** The modifiers touching section ({@code sx}, {@code sy}, {@code sz}), in {@link NavModifier#ORDER}. */
    private NavModifier[] modifiersTouching(int sx, int sy, int sz) {
        if (modifiers.isEmpty()) {
            return NavModifier.NONE;
        }
        List<NavModifier> touching = new ArrayList<>();
        for (NavModifier modifier : modifiers.values()) {
            if (modifier.touches(sx, sy, sz)) {
                touching.add(modifier);
            }
        }
        return NavModifier.sorted(touching);
    }

    // ---- links (doc 60 §3.2) ----

    /** Every link by its number. Server thread. */
    private final Int2ObjectOpenHashMap<NavLink> linksById = new Int2ObjectOpenHashMap<>();
    /** Each owner's links' numbers, in the order it gave them: a link keeps its number while its place does. */
    private final Map<Object, int[]> linkOwners = new IdentityHashMap<>();

    private int nextLinkId = 1;
    private long linkVersion;
    /** What searches read, on any thread: made again whole on each change. */
    private volatile NavLinkSet linkSet = NavLinkSet.EMPTY;

    /**
     * Puts {@code owner}'s links in place of the ones it had; none takes them away. Unreal's navigation links
     * registered: the ground each one's ends land on is built again, as Unreal's tiles at a link's ends are, so every
     * path through it is found again; a link moved within the same blocks changes nothing built. The link in each place
     * keeps its number ({@link NavPath#link}) while there is one there. Server thread.
     */
    public void setLinks(Object owner, List<NavLink> links) {
        if (putLinks(owner, links)) {
            publishLinks();
        }
    }

    /** {@link #setLinks} but for the set searches read, made again by the caller: whether anything changed. */
    private boolean putLinks(Object owner, List<NavLink> links) {
        int[] had = linkOwners.get(owner);
        int kept = had == null ? 0 : had.length;
        int[] ids = new int[links.size()];
        boolean changed = false;
        for (int i = 0; i < ids.length; i++) {
            NavLink link = links.get(i);
            ids[i] = i < kept ? had[i] : nextLinkId++;
            NavLink old = linksById.put(ids[i], link);
            if (!link.sameAs(old)) {
                if (old != null) {
                    touchLink(old);
                }
                touchLink(link);
                changed = true;
            }
        }
        for (int i = ids.length; i < kept; i++) {
            NavLink old = linksById.remove(had[i]);
            if (old != null) {
                touchLink(old);
                changed = true;
            }
        }
        if (ids.length == 0) {
            linkOwners.remove(owner);
        } else {
            linkOwners.put(owner, ids);
        }
        return changed;
    }

    /** The set searches read, made again whole from every link now. */
    private void publishLinks() {
        NavLinkSet.Builder builder = new NavLinkSet.Builder();
        for (var entry : linksById.int2ObjectEntrySet()) {
            builder.add(entry.getIntKey(), entry.getValue());
        }
        linkSet = builder.build(++linkVersion);
    }

    /** Takes {@code owner}'s links away. Server thread. */
    public void removeLinks(Object owner) {
        setLinks(owner, List.of());
    }

    /** The link numbered {@code id}, or null — gone, or never. Server thread. */
    @Nullable
    public NavLink link(int id) {
        return linksById.get(id);
    }

    /** The links as searches read them now. */
    public NavLinkSet links() {
        return linkSet;
    }

    /** Every tracked section either end of {@code link} may land in, built again. */
    private void touchLink(NavLink link) {
        touchWindow(link.leftX(), link.leftY(), link.leftZ(), link.snapRadius(), link.snapUp(), link.leftDown());
        touchWindow(link.rightX(), link.rightY(), link.rightZ(), link.snapRadius(), link.snapUp(), link.rightDown());
    }

    private void touchWindow(double x, double y, double z, float radius, float up, float down) {
        for (int sy = (int) Math.floor(y - down) >> 4; sy <= (int) Math.floor(y + up) >> 4; sy++) {
            for (int sz = (int) Math.floor(z - radius) >> 4; sz <= (int) Math.floor(z + radius) >> 4; sz++) {
                for (int sx = (int) Math.floor(x - radius) >> 4; sx <= (int) Math.floor(x + radius) >> 4; sx++) {
                    touch(NavSection.key(sx, sy, sz));
                }
            }
        }
    }

    // ---- links blocks make (doc 60 §6 ③) ----

    /** By block, what its links are registered under. Server thread. */
    private final Long2ObjectOpenHashMap<Object> blockLinkOwners = new Long2ObjectOpenHashMap<>();
    /** Blocks whose links are to be asked for again, at the next tick: by then a block entity put with them is there. */
    private final LongOpenHashSet blockLinksOwed = new LongOpenHashSet();
    /** Accessible chunks not looked through for blocks that make links yet. */
    private final LongOpenHashSet blockLinkChunksOwed = new LongOpenHashSet();

    /**
     * The links of the block at {@code pos} asked for again, by the next tick: for a mod whose block's links follow
     * something other than the block itself (where a teleporter's pair is). Server thread.
     */
    public void refreshBlockLinks(BlockPos pos) {
        blockLinksOwed.add(pos.asLong());
    }

    private void blockLinksNow() {
        if (!blockLinkChunksOwed.isEmpty()) {
            blockLinkChunksOwed.removeIf(chunk -> lookForBlockLinks(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)));
        }
        if (blockLinksOwed.isEmpty()) {
            return;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean changed = false;
        for (LongIterator it = blockLinksOwed.iterator(); it.hasNext(); ) {
            long pos = it.nextLong();
            at.set(pos);
            if (!accessibleChunks.contains(ChunkPos.asLong(at.getX() >> 4, at.getZ() >> 4))) {
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
            List<NavLink> made =
                    chunk == null ? List.of() : NavBlockLinks.linksAt(level, at.immutable(), chunk.getBlockState(at));
            Object owner = blockLinkOwners.get(pos);
            if (made.isEmpty()) {
                if (owner != null) {
                    blockLinkOwners.remove(pos);
                    changed |= putLinks(owner, List.of());
                }
                continue;
            }
            if (owner == null) {
                owner = new Object();
                blockLinkOwners.put(pos, owner);
            }
            changed |= putLinks(owner, made);
        }
        blockLinksOwed.clear();
        if (changed) {
            // once for all of them: a chunk come in with a hundred is one set made, not a hundred
            publishLinks();
        }
    }

    /** Chunk ({@code cx}, {@code cz})'s blocks that make links, owed — false while the chunk is not to be had. */
    private boolean lookForBlockLinks(int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return !accessibleChunks.contains(ChunkPos.asLong(cx, cz));
        }
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.getStates().maybeHas(state -> NavBlockLinks.find(state) != null)) {
                continue;
            }
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (NavBlockLinks.find(section.getBlockState(x, y, z)) != null) {
                            blockLinksOwed.add(BlockPos.asLong((cx << 4) + x, baseY + y, (cz << 4) + z));
                        }
                    }
                }
            }
        }
        return true;
    }

    /** Chunk ({@code cx}, {@code cz}) gone: its blocks' links with it. */
    private void forgetBlockLinks(int cx, int cz) {
        blockLinkChunksOwed.remove(ChunkPos.asLong(cx, cz));
        if (blockLinkOwners.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (var it = blockLinkOwners.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            long pos = entry.getLongKey();
            if (BlockPos.getX(pos) >> 4 == cx && BlockPos.getZ(pos) >> 4 == cz) {
                it.remove();
                changed |= putLinks(entry.getValue(), List.of());
            }
        }
        if (changed) {
            publishLinks();
        }
    }

    /** Every tracked section {@code modifier} touches, built again. */
    private void touchModifier(NavModifier modifier) {
        int sx0 = modifier.lowestX() >> 4;
        int sx1 = modifier.highestX() >> 4;
        int sz0 = modifier.lowestZ() >> 4;
        int sz1 = modifier.highestZ() >> 4;
        int sy0 = Math.max(minSection, modifier.lowestY() >> 4);
        int sy1 = Math.min(maxSection - 1, modifier.highestY() >> 4);
        if (sy0 > sy1) {
            return;
        }
        long sections = (long) (sx1 - sx0 + 1) * (sz1 - sz0 + 1) * (sy1 - sy0 + 1);
        if (sections > entries.size()) {
            // a box wider than what is tracked: the tracked ones asked instead
            for (Entry entry : List.copyOf(entries.values())) {
                if (modifier.touches(
                        NavSection.keyX(entry.key), NavSection.keyY(entry.key), NavSection.keyZ(entry.key))) {
                    stamp(entry);
                }
            }
            return;
        }
        for (int sy = sy0; sy <= sy1; sy++) {
            for (int sz = sz0; sz <= sz1; sz++) {
                for (int sx = sx0; sx <= sx1; sx++) {
                    touch(NavSection.key(sx, sy, sz));
                }
            }
        }
    }

    /**
     * Has the ground on from {@code path} built, for {@code owner} (doc 50 §5.14). When it is a frontier path: the
     * sections over the line from its end toward {@code to}, {@code reach} blocks of it at most — in each column the one
     * its ground is in by the world's heightmap, with the section over and the one under — wanted after a body's own
     * ground ({@link #ROUTE_PAST}), nearest first by how far along the line they are. Whatever the path: the sections it
     * was found through, kept. Until game time {@code until}, or asked for again in place of the last; past it, dropped
     * with nothing else keeping them. Unreal builds only round invokers, and a goal off the navmesh is no path at all;
     * a world without an end can be built round every body only, and a body goes after a goal far off across it.
     *
     * <p>The ground the path was found through is kept along with the way on: the next path is found through the last
     * way on. Before it was kept, the way on from the path's end, put in place of the last, let the ground under that
     * path go — the path went out of date, was found again short, asked for the way on from there, and so round.
     *
     * <p>Never the section {@code to} is in, nor one beside it: a goal next to ground not built is what lets a search
     * that cannot get there through built ground go on through what is not (doc 50 §5.8). With the ground round the goal
     * built, a body after a goal past a long wall whose gap lies off the line stood at the foot of the wall. Server
     * thread.
     */
    public void buildAlong(Object owner, NavPath path, Vec3 to, double reach, long until) {
        Long2DoubleOpenHashMap sections = new Long2DoubleOpenHashMap();
        sections.defaultReturnValue(Double.MAX_VALUE);
        for (int i = 0; i < path.sectionCount(); i++) {
            long key = path.sectionKey(i);
            int sy = NavSection.keyY(key);
            if (sy >= minSection && sy < maxSection) {
                sections.put(key, Double.MAX_VALUE);
            }
        }
        if (path.isFrontier() && path.size() > 0) {
            int end = path.size() - 1;
            wayOn(sections, path.x(end), path.z(end), to, reach);
        }
        // taken up at the next look at the range, a second on at most, not now: asked again every half second by every
        // body going far, a look each time had the whole range worked out every tick (bench: 0.5 → 3.5 ms a tick)
        routes.put(owner, new Route(sections, until));
    }

    /**
     * The way on's sections into {@code sections}. Where it goes from one column to the next across a corner, both the
     * columns beside the corner as well: a step across a corner needs the cells either side, and a way joined at
     * corners only is no way through.
     */
    private void wayOn(Long2DoubleOpenHashMap sections, double fromX, double fromZ, Vec3 to, double reach) {
        double dx = to.x - fromX;
        double dz = to.z - fromZ;
        double full = Math.sqrt(dx * dx + dz * dz);
        double length = Math.min(reach, full);
        if (length <= 0) {
            return;
        }
        int[] goal = {Mth.floor(to.x) >> 4, Mth.floor(to.y) >> 4, Mth.floor(to.z) >> 4};
        int lastX = 0;
        int lastZ = 0;
        for (double along = 0; along <= length; along += ROUTE_STEP) {
            int x = Mth.floor(fromX + dx / full * along);
            int z = Mth.floor(fromZ + dz / full * along);
            int sx = x >> 4;
            int sz = z >> 4;
            if (along > 0 && sx != lastX && sz != lastZ) {
                wayOnColumn(sections, lastX, sz, x, z, along, goal);
                wayOnColumn(sections, sx, lastZ, x, z, along, goal);
            }
            wayOnColumn(sections, sx, sz, x, z, along, goal);
            lastX = sx;
            lastZ = sz;
        }
    }

    /**
     * Column {@code sx, sz}'s sections at its ground — read by the block of it nearest {@code x, z} — and one either
     * side, as wanted from {@code along} on. A chunk not accessible, or not loaded, skipped: not built there anyway,
     * and the level's own height lookup waits on the server thread for a chunk still loading.
     */
    private void wayOnColumn(Long2DoubleOpenHashMap sections, int sx, int sz, int x, int z, double along, int[] goal) {
        if (!accessibleChunks.contains(ChunkPos.asLong(sx, sz))) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) {
            return;
        }
        int bx = Mth.clamp(x, sx << 4, (sx << 4) + 15);
        int bz = Mth.clamp(z, sz << 4, (sz << 4) + 15);
        int ground = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx & 15, bz & 15) >> 4;
        for (int sy = Math.max(minSection, ground - 1); sy <= Math.min(maxSection - 1, ground + 1); sy++) {
            if (Math.abs(sx - goal[0]) <= 1 && Math.abs(sy - goal[1]) <= 1 && Math.abs(sz - goal[2]) <= 1) {
                continue;
            }
            long key = NavSection.key(sx, sy, sz);
            if (ROUTE_PAST + along < sections.get(key)) {
                sections.put(key, ROUTE_PAST + along);
            }
        }
    }

    /** No more ground built along a way for {@code owner} ({@link #buildAlong}), from the next look at the range. */
    public void forgetRoute(Object owner) {
        routes.remove(owner);
    }

    /**
     * {@link #buildAlong}'s sections, each as far as it is wanted from — {@link Double#MAX_VALUE}, kept only — and
     * until when.
     */
    private record Route(Long2DoubleOpenHashMap sections, long until) {}

    private final Map<Object, Route> routes = new IdentityHashMap<>();
    /** How far apart along a way its columns are looked at, blocks: half a section, so no column is jumped. */
    private static final double ROUTE_STEP = 8.0;
    /**
     * How far from an invoker a way's nearest section counts as wanted from: past a body's own ground at the default
     * generation radius, 32.
     */
    private static final double ROUTE_PAST = 48.0;

    /**
     * Keeps the sections built now within {@code radius} of {@code at} for {@code owner}, until game time {@code until},
     * however far its invoker has gone — and builds them again when they change, as ever. What a body going on through
     * ground not built yet has seen: forgotten, a dead end it turned back from would look walkable again and send it
     * back there, and back, for ever (doc 50 §5.8). Pinned again, a section is kept the longer of the two; past its
     * time it goes at the next range update, so only what was seen lately is kept, and a move asked for again keeps
     * what the last one saw. Server thread.
     */
    public void pinAround(Object owner, Vec3 at, double radius, long until) {
        Long2LongOpenHashMap held = pins.computeIfAbsent(owner, o -> new Long2LongOpenHashMap());
        int reach = (int) Math.ceil(radius / 16.0) + 1;
        int cx = Mth.floor(at.x) >> 4;
        int cy = Mth.floor(at.y) >> 4;
        int cz = Mth.floor(at.z) >> 4;
        for (int sx = cx - reach; sx <= cx + reach; sx++) {
            for (int sy = Math.max(minSection, cy - reach); sy <= Math.min(maxSection - 1, cy + reach); sy++) {
                for (int sz = cz - reach; sz <= cz + reach; sz++) {
                    long key = NavSection.key(sx, sy, sz);
                    if (distance(at, sx, sy, sz) <= radius && published.containsKey(key)) {
                        held.put(key, Math.max(held.get(key), until));
                    }
                }
            }
        }
    }

    /** Lets go of every section {@code owner} kept, now. Server thread. */
    public void unpin(Object owner) {
        if (pins.remove(owner) != null) {
            rangeStale = true;
        }
    }

    /** How many sections {@code owner} keeps. */
    public int pinned(Object owner) {
        Long2LongOpenHashMap held = pins.get(owner);
        return held == null ? 0 : held.size();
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
     * Whether every section within {@code radius} of {@code at} is built — after Unreal's
     * {@code ARecastNavMesh::HasCompleteDataInRadius}, for sections: every one in the cube {@code radius} round it
     * published. Not quite Unreal's: its tiles are columns tested against a circle, ours are sections in a cube; an
     * empty section counts as built always, Unreal's empty tile only when it keeps empty layers; above or below the
     * world there is nothing to build, and it counts. What tells ground not built yet from ground with no floor (doc 50
     * §5.8). Any thread.
     */
    public boolean hasCompleteDataInRadius(Vec3 at, double radius) {
        if (closed) {
            return false;
        }
        int x1 = Mth.floor(at.x + radius) >> 4;
        int y1 = Math.min(maxSection - 1, Mth.floor(at.y + radius) >> 4);
        int z1 = Mth.floor(at.z + radius) >> 4;
        for (int sx = Mth.floor(at.x - radius) >> 4; sx <= x1; sx++) {
            for (int sy = Math.max(minSection, Mth.floor(at.y - radius) >> 4); sy <= y1; sy++) {
                for (int sz = Mth.floor(at.z - radius) >> 4; sz <= z1; sz++) {
                    if (!published.containsKey(NavSection.key(sx, sy, sz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Every wanted section built from the latest change it saw, its regions with it — what a test of the sections waits
     * for, Unreal's tiles built with their clusters. The region graph's coarser levels are made after, and may lag
     * behind ({@link #isHierarchySettled}).
     */
    public boolean isSettled() {
        return !rangeStale && dirtyCount == 0 && inFlight == 0 && finished.isEmpty() && changedElsewhere.isEmpty();
    }

    /**
     * Settled, and the region graph's coarser levels made over all of it (doc 50 §5.12): nothing left to do, Unreal's
     * build no longer in progress — what Is Navigation Being Built waits for. The levels have no counterpart in Unreal,
     * whose clusters are one level, built with the tiles. Where they are not made yet, a search goes by the sections'
     * own regions: a proof or a hierarchical test then answers the same, only slower; a long search does not — its
     * corridor comes from the coarsest level made at both ends, and on the first level alone it may run out of nodes and
     * give part of the way where it would have found all of it.
     */
    public boolean isHierarchySettled() {
        return isSettled() && !remaking.get() && !hierarchy.hasDirty();
    }

    /** Whether {@code key} is wanted or kept — tracked, built or not. */
    public boolean isTracked(long key) {
        return entries.containsKey(key);
    }

    /**
     * Whether {@code path} is still what a search would find on what is built: every section it was found on published
     * at the version it saw — Unreal's {@code FNavigationPath::IsUpToDate}, which a tile rebuilt under the path's
     * corridor turns false. A section dropped since, or built since where it was not, changes it as much as a block put
     * down does. Any thread.
     */
    public boolean isUpToDate(NavPath path) {
        for (int i = 0; i < path.sectionCount(); i++) {
            long key = path.sectionKey(i);
            int sy = NavSection.keyY(key);
            if (sy == NavSection.SKY_Y) {
                Sky sky = skies.get(ChunkPos.asLong(NavSection.keyX(key), NavSection.keyZ(key)));
                if (sky == null || sky.version() != path.sectionVersion(i)) {
                    return false;
                }
                continue;
            }
            if (sy < minSection || sy >= maxSection) {
                // read past the world's top or floor (searchSection): never built, never changed
                continue;
            }
            NavSection published = section(key);
            if ((published == null ? -1L : published.version()) != path.sectionVersion(i)) {
                return false;
            }
        }
        return true;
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
     * A block changed — from {@code LevelChunkNavMixin}, at the line the section's storage changes.
     *
     * <p>On the server thread, ordinarily. A change from any other thread (a mod writing a loaded chunk from a worker)
     * is queued and taken up at the next tick rather than touching state the server thread owns.
     */
    public static void blockChanged(Level level, BlockPos pos, BlockState previous, BlockState now) {
        if (NavBlockLinks.any() && (NavBlockLinks.find(previous) != null || NavBlockLinks.find(now) != null)) {
            // its links asked for again at the next tick, whatever else this change is
            NavigationSystem system = SYSTEMS.get(level);
            if (system != null) {
                long at = pos.asLong();
                if (system.level.getServer().isSameThread()) {
                    system.blockLinksOwed.add(at);
                } else {
                    system.level.getServer().execute(() -> system.blockLinksOwed.add(at));
                }
            }
        }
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
        if (!now.isAir()) {
            // anything not air: the sky starts over the highest of it, as WORLD_SURFACE does — water and grass too
            system.raiseSky(pos.getX(), pos.getY(), pos.getZ());
        }
        if (system.entries.isEmpty() || same && !system.nextToDynamic(pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        system.changedAt(pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * Buildable surfaces were placed or taken away over sections ({@code minX}, {@code minY}, {@code minZ}) to
     * ({@code maxX}, {@code maxY}, {@code maxZ}), whose cells they make solid (doc 83 §17): every tracked section built
     * from cells there is built again — those, and one round them, whose edges, floors and headroom read them — and the
     * sky of their chunks starts over the surfaces there now, as it would over blocks. Server thread.
     */
    public static void surfacesChanged(ServerLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        NavigationSystem system = SYSTEMS.get(level);
        if (system == null) {
            return;
        }
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> surfacesChanged(level, minX, minY, minZ, maxX, maxY, maxZ));
            return;
        }
        // a model over the ground is in the way of what flies there: unbuilt sections over it are not open air. Worked
        // out again, not only raised: one flown across the world leaves no sky raised behind it
        for (int cz = minZ; cz <= maxZ; cz++) {
            for (int cx = minX; cx <= maxX; cx++) {
                long key = ChunkPos.asLong(cx, cz);
                Sky sky = system.skies.get(key);
                if (sky != null) {
                    system.putSky(key, sky, sky.floor(), sky.modifierFloor(), BuildableSurfaces.navSky(level, cx, cz));
                }
            }
        }
        if (system.entries.isEmpty()) {
            return;
        }
        long box = (long) (maxX - minX + 3) * (maxY - minY + 3) * (maxZ - minZ + 3);
        if (box > system.entries.size()) {
            for (Entry entry : system.entries.values()) {
                int sx = NavSection.keyX(entry.key);
                int sy = NavSection.keyY(entry.key);
                int sz = NavSection.keyZ(entry.key);
                if (sx >= minX - 1
                        && sx <= maxX + 1
                        && sy >= minY - 1
                        && sy <= maxY + 1
                        && sz >= minZ - 1
                        && sz <= maxZ + 1) {
                    system.stamp(entry);
                }
            }
            return;
        }
        for (int sy = minY - 1; sy <= maxY + 1; sy++) {
            for (int sz = minZ - 1; sz <= maxZ + 1; sz++) {
                for (int sx = minX - 1; sx <= maxX + 1; sx++) {
                    system.touch(NavSection.key(sx, sy, sz));
                }
            }
        }
    }

    /**
     * Something in the way now at ({@code x}, {@code y}, {@code z}): its chunk's sky starts over it if it did not
     * already — and every path that flew through the air there is found again. Its sky never comes down while the
     * chunk stays loaded: taking a block away leaves air called unknown, which is only less said than is so.
     */
    private void raiseSky(int x, int y, int z) {
        long key = ChunkPos.asLong(x >> 4, z >> 4);
        Sky sky = skies.get(key);
        if (sky != null && y + 2 > sky.floor()) {
            // a new version only when a section stops being sky: what a path took for air is still air otherwise, and
            // a pillar going up under the sky's first section would make every flight over the chunk stale
            putSky(key, sky, y + 2, sky.modifierFloor(), sky.surfaceFloor());
        }
    }

    /** Where the closing modifiers over chunk ({@code cx}, {@code cz}) put its sky, {@link Integer#MIN_VALUE} for none. */
    private int modifierSky(int cx, int cz) {
        int floor = Integer.MIN_VALUE;
        for (NavModifier modifier : modifiers.values()) {
            if (modifier.closes()
                    && modifier.lowestX() >> 4 <= cx
                    && modifier.highestX() >> 4 >= cx
                    && modifier.lowestZ() >> 4 <= cz
                    && modifier.highestZ() >> 4 >= cz) {
                floor = Math.max(floor, modifier.highestBlockY() + 2);
            }
        }
        return floor;
    }

    /** The skies of the chunks {@code modifier} is over, worked out again from the modifiers there now. */
    private void reworkModifierSkies(NavModifier modifier) {
        for (int cz = modifier.lowestZ() >> 4; cz <= modifier.highestZ() >> 4; cz++) {
            for (int cx = modifier.lowestX() >> 4; cx <= modifier.highestX() >> 4; cx++) {
                long key = ChunkPos.asLong(cx, cz);
                Sky sky = skies.get(key);
                if (sky != null) {
                    putSky(key, sky, sky.floor(), modifierSky(cx, cz), sky.surfaceFloor());
                }
            }
        }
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
     * A chunk became accessible, or stopped being — from {@code ChunkMapNavMixin}, on every change of the chunk's full
     * status. Idempotent: a chunk rising from full to ticking is reported again.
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
        if (!knowSky(cx, cz)) {
            // told before the chunk map shows it: getChunkNow answers null until then
            skiesOwed.add(ChunkPos.asLong(cx, cz));
        }
        if (NavBlockLinks.any()) {
            blockLinkChunksOwed.add(ChunkPos.asLong(cx, cz));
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

    /**
     * Where chunk ({@code cx}, {@code cz})'s sky starts, worked out from its heightmap, the modifiers and the buildable
     * surfaces over it — false while it is not to be had.
     */
    private boolean knowSky(int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return false;
        }
        int top = level.getMinBuildHeight() - 1;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                // not MOTION_BLOCKING: it leaves out what stops a flyer and not a walker (chorus, cobweb, scaffolding,
                // powder snow), and a sky read from it did too
                top = Math.max(top, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
            }
        }
        // surfaces too: a chunk loaded again under a model, or a system made after it, would take it for air
        skies.put(
                ChunkPos.asLong(cx, cz),
                new Sky(top + 2, modifierSky(cx, cz), BuildableSurfaces.navSky(level, cx, cz), ++clock));
        return true;
    }

    private void chunkInaccessible(int cx, int cz) {
        if (!accessibleChunks.remove(ChunkPos.asLong(cx, cz))) {
            return;
        }
        skies.remove(ChunkPos.asLong(cx, cz));
        skiesOwed.remove(ChunkPos.asLong(cx, cz));
        forgetBlockLinks(cx, cz);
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
     * Every section whose cells the block at ({@code x}, {@code y}, {@code z}) can touch, rebuilt (see the class notes).
     * Kept in step with what {@link NavSectionBuilder} reads: headroom up to {@link NavSectionBuilder#HEADROOM_REACH}
     * blocks straight up, the floor one block down, danger one block around.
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
        if (published.remove(entry.key) != null) {
            hierarchy.changed(NavSection.keyX(entry.key), NavSection.keyY(entry.key), NavSection.keyZ(entry.key));
        }
    }

    /** Publishes {@code section} under {@code key}, and tells the hierarchy — after, so a cell made from now sees it. */
    private void publish(long key, NavSection section) {
        published.put(key, section);
        hierarchy.changed(NavSection.keyX(key), NavSection.keyY(key), NavSection.keyZ(key));
    }

    /**
     * Has the hierarchy's marked cells made again (doc 50 §5.12): on a worker, one task at a time, after this tick's
     * builds; without workers, here within what is left of the tick's budget. What is not made by then stays marked.
     */
    private void remakeHierarchy(long deadline) {
        if (!hierarchy.hasDirty() || !remaking.compareAndSet(false, true)) {
            return;
        }
        Runnable work = () -> remake(System.nanoTime() + REMAKE_NANOS);
        if (NavWorkers.threads() <= 0
                || !NavWorkers.submit(NavWorkers.buildPriority(level.getServer().getTickCount()), work)) {
            remake(deadline);
        }
    }

    /** One go at the hierarchy's marked cells, until {@code deadline}; {@link #remaking} cleared whatever happens. */
    private void remake(long deadline) {
        try {
            hierarchy.rebuild(searchSource, NavWorkers.hierarchyScratch(), deadline);
        } catch (RuntimeException e) {
            // reported and given up, never left running, nor thrown out of the server's tick on the server thread: a
            // hierarchy that cannot be made is a level the searches do without, not a level that stops
            WarnOnce.warn(
                    "nav-hierarchy-" + e.getClass().getName(),
                    "making the navigation region levels" + " failed: {}",
                    e.toString());
        } finally {
            remaking.set(false);
        }
    }

    /** How long one task making the hierarchy's cells may run before it leaves the rest to the next: a few ticks' worth. */
    private static final long REMAKE_NANOS = 20_000_000L;

    private static final int EVICT_PERIOD_TICKS = 100;
    private int evictCountdown = EVICT_PERIOD_TICKS;

    // ---- the tick ----

    /** Once per level tick, on the server thread. */
    void tick() {
        long start = System.nanoTime();
        callbackNanos = 0;
        Long elsewhere;
        while ((elsewhere = changedElsewhere.poll()) != null) {
            int x = BlockPos.getX(elsewhere);
            int y = BlockPos.getY(elsewhere);
            int z = BlockPos.getZ(elsewhere);
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk != null && !chunk.getBlockState(new BlockPos(x, y, z)).isAir()) {
                raiseSky(x, y, z);
            }
            changedAt(x, y, z);
        }
        if (!skiesOwed.isEmpty()) {
            skiesOwed.removeIf(chunk -> knowSky(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)));
        }
        pollModifiers();
        blockLinksNow();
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
        // one budget for the server thread's own navigation work — queries run here first, then copies
        long deadline = System.nanoTime() + ESServerConfig.navigationBudgetNanos();
        answer(deadline);
        tickObservedPaths();
        schedule(table, deadline);
        hierarchy.tick();
        if (--evictCountdown <= 0) {
            evictCountdown = EVICT_PERIOD_TICKS;
            hierarchy.evict(searchSource);
        }
        remakeHierarchy(deadline);
        lastTickNanos = System.nanoTime() - start - callbackNanos;
        tickNanosTotal += lastTickNanos;
    }

    /**
     * What this level's navigation takes on the heap, by part (doc 50 §5.16): {@code cells} the sections and their
     * cells; {@code regions} the regions' own arrays; {@code regionLinks} the edges between a section's own regions;
     * {@code sideLinks} the edges kept between sections; {@code coarse} the coarser levels' cells, by level. Counts:
     * sections with cells, regions, edges inside sections, side tables kept, edges in them, coarse groups and edges, and
     * coarse groups made of one group a level down. Walks every section — for a report, not a tick. Server thread.
     */
    public record HeapAccount(
            long cells,
            long regions,
            long regionLinks,
            long sideLinks,
            long[] coarse,
            long sectionsWithCells,
            long regionCount,
            long innerEdges,
            long sideTables,
            long sideEdges,
            long coarseGroups,
            long coarseEdges,
            long coarseSingles) {

        public long total() {
            long sum = cells + regions + regionLinks + sideLinks;
            for (long level : coarse) {
                sum += level;
            }
            return sum;
        }
    }

    /** {@link com.lowdragmc.entitystudio.core.navigation.NavRegionBuilder#splitReasons} over every section. Server thread. */
    public long[] regionSplitReasons() {
        long[] counts = new long[17];
        for (NavSection section : published.values()) {
            if (!section.isEmpty()) {
                NavRegionBuilder.splitReasons(section, counts);
            }
        }
        return counts;
    }

    public HeapAccount heapAccount() {
        long[] bytes = new long[4];
        long[] counts = new long[4];
        long withCells = 0;
        for (NavSection section : published.values()) {
            section.addHeap(bytes, counts);
            withCells += section.isEmpty() ? 0 : 1;
        }
        long[] coarseCounts = new long[3];
        long[] coarse = hierarchy.heapBytes(coarseCounts);
        return new HeapAccount(
                bytes[0],
                bytes[1],
                bytes[2],
                bytes[3],
                coarse,
                withCells,
                counts[0],
                counts[1],
                counts[2],
                counts[3],
                coarseCounts[0],
                coarseCounts[1],
                coarseCounts[2]);
    }

    public long tickNanosTotal() {
        return tickNanosTotal;
    }

    public long buildNanosTotal() {
        return buildNanosTotal;
    }

    /** How many sections wait to be built or are building now — what is still owed round the invokers. Server thread. */
    public int buildsOwed() {
        return dirtyCount + inFlight;
    }

    // ---- paths scripts hold (doc 50 §5.11) ----

    /** How often a path a script holds is looked at, ticks — Unreal's {@code ObservedPathsTickInterval}, half a second. */
    private static final int OBSERVE_PERIOD_TICKS = 10;
    /** The paths scripts hold here, weakly: one nothing refers to any more is forgotten. Server thread. */
    private final List<WeakReference<NavigationPath>> observedPaths = new ArrayList<>();

    private int observeCountdown = OBSERVE_PERIOD_TICKS;

    /** Looks after {@code path} from now on: drawn when it is to be, found again when what it went by changes. */
    void observe(NavigationPath path) {
        observedPaths.add(new WeakReference<>(path));
    }

    private void tickObservedPaths() {
        if (observedPaths.isEmpty()) {
            return;
        }
        boolean look = --observeCountdown <= 0;
        if (look) {
            observeCountdown = OBSERVE_PERIOD_TICKS;
        }
        List<WeakReference<NavigationPath>> paths = observedPaths;
        int count = paths.size();
        int kept = 0;
        for (int i = 0; i < count; i++) {
            WeakReference<NavigationPath> ref = paths.get(i);
            NavigationPath path = ref.get();
            if (path == null) {
                continue;
            }
            paths.set(kept++, ref);
            path.tell();
            path.draw();
            if (look) {
                path.observe();
            }
        }
        // the ones a handler found while this ran — told of a change, a script finds another way — kept after those
        for (int i = count; i < paths.size(); i++) {
            paths.set(kept++, paths.get(i));
        }
        paths.subList(kept, paths.size()).clear();
    }

    // ---- questions ----

    /**
     * The answer to a {@link #findPathAsync} — Unreal's {@code FNavPathQueryDelegate}: the query's id and what the
     * search found. Called on the server thread.
     */
    @FunctionalInterface
    public interface PathQueryListener {
        void onPathFound(long queryId, NavPathfinder.Result result);
    }

    /** What {@link #findPathAsync} answers when it asked nothing — Unreal's {@code INVALID_NAVQUERYID}. */
    public static final long INVALID_QUERY = 0;
    /** Query ids, for every level at once: an id is never reused, and never another level's. */
    private static final AtomicLong QUERY_IDS = new AtomicLong();

    private static final int PENDING = 0;
    private static final int RUNNING = 1;
    private static final int ABORTED = 2;

    /** One {@link #findPathAsync} in flight. */
    private static final class PathQuery {
        final long id;
        final NavPathQuery query;
        final PathQueryListener listener;
        /** The server tick it was asked in: its answer is given in a later one. */
        final int askedTick;
        /** Pending until a worker takes it; aborted, it never runs and is never answered. */
        final AtomicInteger phase = new AtomicInteger(PENDING);

        @Nullable
        NavPathfinder.Result result;

        long nanos;

        PathQuery(long id, NavPathQuery query, PathQueryListener listener, int askedTick) {
            this.id = id;
            this.query = query;
            this.listener = listener;
            this.askedTick = askedTick;
        }
    }

    /** Asked and not yet answered. Server thread. */
    private final Long2ObjectOpenHashMap<PathQuery> queries = new Long2ObjectOpenHashMap<>();
    /** Answered on a worker, waiting for the server thread. */
    private final ConcurrentLinkedQueue<PathQuery> answered = new ConcurrentLinkedQueue<>();
    /** Answered, but asked in the tick that is answering: given out in the next one. Server thread. */
    private final ArrayDeque<PathQuery> held = new ArrayDeque<>();
    /** Queries with no worker to run them: run here, inside the tick's budget. */
    private final ArrayDeque<PathQuery> inlineQueries = new ArrayDeque<>();

    private long queriesAnswered;
    private long queryNodes;
    /** How many answered queries went by each of the pathfinder's {@code USED_*} ways — and how many by none. */
    private final long[] queryUses = new long[NavPathfinder.USES];

    private long queriesPlain;
    private final long[] queryTimings = new long[TIMINGS];
    private long queryTimingCount;
    private long callbackNanos;

    @Nullable
    private QueryRecorder recorder;

    /** Told of every query answered here, on the server thread, as it is given to its asker. */
    public interface QueryRecorder {

        /** @param waitedTicks server ticks from being asked to being answered */
        void answered(NavPathQuery query, NavPathfinder.Result result, long nanos, int waitedTicks);
    }

    /** What is told of every query answered from now on — the navigation bench (doc 50 §5.16); null for nothing. */
    public void setQueryRecorder(@Nullable QueryRecorder recorder) {
        this.recorder = recorder;
    }

    /**
     * Finds a path now, on the calling thread — Unreal's {@code FindPathSync}, straightened. Any thread: it reads
     * published sections only, and each thread searches with its own scratch. A level whose navigation is gone answers
     * {@link NavPathfinder.Status#ERROR}.
     */
    public NavPathfinder.Result findPathSync(NavPathQuery query) {
        if (closed) {
            return NavPathfinder.Result.of(NavPathfinder.Status.ERROR, false);
        }
        if (query.agent().dives() && !hasRoom(query.agent(), new Vec3(query.goalX(), query.goalY(), query.goalZ()))) {
            // a goal out of the water: one way, swum at the top as a body that swims goes — never part one way and part
            // the other (doc 59 §11)
            query = query.withAgent(query.agent().without(NavCapabilities.DIVE));
        }
        if (query.agent().throughVolume()) {
            // through the air or water, cut down to its straight runs already (doc 59 §5.3)
            NavPathfinder.Result through = volumeSearcher().find(searchSource, query);
            NavPathfinder.Status status = through.status();
            if (!query.agent().dives()
                    || status != NavPathfinder.Status.NO_START && status != NavPathfinder.Status.NO_END) {
                return through;
            }
            // no room to dive where it starts or ends after all: the same, on the ground
            query = query.withAgent(query.agent().without(NavCapabilities.DIVE));
        }
        NavPathfinder.Result raw = searcher().find(searchSource, query);
        if (raw.path() == null) {
            return raw;
        }
        NavPath straight = NavWorkers.smoother().smooth(searchSource, query.agent(), query.filter(), raw.path());
        return raw.withPath(straight);
    }

    /**
     * {@link #findPathSync(NavPathQuery)} by {@code mode} — Unreal's {@code FindPathSync} with its
     * {@code EPathFindingMode}: the same either way, as Recast's hierarchical find is its regular one.
     */
    public NavPathfinder.Result findPathSync(NavPathQuery query, NavPathfindingMode mode) {
        return findPathSync(query);
    }

    /** Whether a path to the goal exists — Unreal's {@code TestPathSync}: the search, no path. Any thread. */
    public boolean testPathSync(NavPathQuery query) {
        if (closed) {
            return false;
        }
        return query.agent().throughVolume()
                ? volumeSearcher().test(searchSource, query)
                : searcher().testPath(searchSource, query);
    }

    /**
     * Whether a path to the goal exists, by {@code mode} — Unreal's {@code TestPathSync}:
     * {@link NavPathfindingMode#HIERARCHICAL} answers from the region graph alone when the query's filter is the
     * default one ({@link NavPathfinder#test}). Any thread.
     */
    public boolean testPathSync(NavPathQuery query, NavPathfindingMode mode) {
        return testPath(query, mode).exists();
    }

    /** {@link #testPathSync(NavPathQuery, NavPathfindingMode)} and how many nodes it looked at. Any thread. */
    public NavPathfinder.TestResult testPath(NavPathQuery query, NavPathfindingMode mode) {
        if (closed) {
            return new NavPathfinder.TestResult(false, 0);
        }
        if (query.agent().throughVolume()) {
            return new NavPathfinder.TestResult(volumeSearcher().test(searchSource, query), 0);
        }
        return searcher().test(searchSource, query, mode);
    }

    /** This thread's search through the air, by the pieces of space or not as the region graph setting says. */
    private NavVolumeSearch volumeSearcher() {
        NavVolumeSearch search = NavWorkers.volumeSearch();
        search.setPieces(regionGraph());
        return search;
    }

    /** This thread's search, asking the region graph first or not as the server says (doc 50 §5.12). */
    private NavPathfinder searcher() {
        NavPathfinder pathfinder = NavWorkers.pathfinder();
        pathfinder.setRegionGraph(regionGraph());
        return pathfinder;
    }

    /**
     * Whether searches ask the region graph — the server's setting, read on its own thread and handed on to the
     * workers through {@link #useRegionGraph}. Read on a worker, a setting changed while the server runs stayed unseen
     * there for whole rounds of searches: the config keeps its value in a field nothing makes visible across threads
     * (doc 50 §5.16).
     */
    private boolean regionGraph() {
        if (level.getServer().isSameThread()) {
            useRegionGraph = ESServerConfig.navigationRegionGraph();
        }
        return useRegionGraph;
    }

    private volatile boolean useRegionGraph = true;

    /** How long the path to the goal is, in blocks — Unreal's {@code GetPathLength}; empty unless it reaches it. */
    public OptionalDouble pathLength(NavPathQuery query) {
        NavPathfinder.Result result = findPathSync(query);
        return result.status() == NavPathfinder.Status.SUCCESS
                ? OptionalDouble.of(result.path().length())
                : OptionalDouble.empty();
    }

    /** What the path to the goal costs, in ticks — Unreal's {@code GetPathCost}; empty unless it reaches it. */
    public OptionalDouble pathCost(NavPathQuery query) {
        NavPathfinder.Result result = findPathSync(query);
        return result.status() == NavPathfinder.Status.SUCCESS
                ? OptionalDouble.of(result.path().cost())
                : OptionalDouble.empty();
    }

    /**
     * Finds a path on a worker — Unreal's {@code FindPathAsync}: {@code listener} is called on the server thread, in a
     * later server tick than this one, with the query's id and what {@link #findPathSync} would have answered. Never in
     * the tick that asked, so a listener that asks again is answered a tick later again, not in a loop. Unless aborted
     * before it started; a level that unloads answers what it had not with {@link NavPathfinder.Status#ERROR} (as
     * Unreal does when the nav data is gone). Server thread.
     *
     * <p>Queries and section builds share the workers by the tick they were handed in: what one tick hands out runs
     * before the next tick's, queries first within a tick, so a stream of queries cannot starve the sections they wait
     * for.
     *
     * @return the query's id, unique across levels; {@link #INVALID_QUERY} when this level's navigation is gone
     */
    public long findPathAsync(NavPathQuery query, PathQueryListener listener) {
        requireServerThread();
        if (closed) {
            return INVALID_QUERY;
        }
        // the setting as it is now, for the worker that answers
        regionGraph();
        int tick = level.getServer().getTickCount();
        PathQuery asked = new PathQuery(QUERY_IDS.incrementAndGet(), query, listener, tick);
        queries.put(asked.id, asked);
        if (!NavWorkers.submit(NavWorkers.queryPriority(tick), () -> run(asked))) {
            inlineQueries.add(asked);
        }
        return asked.id;
    }

    /**
     * {@link #findPathAsync(NavPathQuery, PathQueryListener)} by {@code mode} — Unreal's {@code FindPathAsync} with its
     * {@code EPathFindingMode}: the same either way, as Recast's hierarchical find is its regular one. Server thread.
     */
    public long findPathAsync(NavPathQuery query, PathQueryListener listener, NavPathfindingMode mode) {
        return findPathAsync(query, listener);
    }

    /**
     * Withdraws a query that has not started — Unreal's {@code AbortAsyncFindPathRequest}, which removes a query still
     * waiting to be handed to its task: it then never runs and is never answered. One already running is answered as
     * usual; the listener has the id to tell it from a newer one. Server thread.
     */
    public void abortAsyncFindPath(long id) {
        requireServerThread();
        PathQuery query = queries.get(id);
        if (query != null && query.phase.compareAndSet(PENDING, ABORTED)) {
            queries.remove(id);
        }
    }

    /** How many path queries are asked and not yet answered. */
    public int pendingQueries() {
        return queries.size();
    }

    /** On a worker (or inline): runs, and hands the query back — unless it was withdrawn first. */
    private void run(PathQuery query) {
        if (!query.phase.compareAndSet(PENDING, RUNNING)) {
            return;
        }
        long begin = System.nanoTime();
        try {
            query.result = findPathSync(query.query);
        } catch (RuntimeException e) {
            WarnOnce.warn("nav-query-" + e.getClass().getName(), "a navigation path query failed: {}", e.toString());
            query.result = NavPathfinder.Result.of(NavPathfinder.Status.ERROR, false);
        } finally {
            query.nanos = System.nanoTime() - begin;
            answered.add(query);
        }
    }

    /**
     * The answers to their askers, on the server thread: first the queries without a worker, asked in an earlier tick,
     * within the budget (at least one); then every answer that came back for a query asked before this tick — taken out
     * of the queue first, so what a listener asks now waits for the next tick.
     */
    private void answer(long deadline) {
        int now = level.getServer().getTickCount();
        boolean first = true;
        while (!inlineQueries.isEmpty()
                && inlineQueries.peek().askedTick < now
                && (first || System.nanoTime() < deadline)) {
            first = false;
            run(inlineQueries.poll());
        }
        PathQuery query;
        while ((query = answered.poll()) != null) {
            held.add(query);
        }
        for (int i = held.size(); i > 0; i--) {
            query = held.poll();
            if (query.askedTick >= now) {
                held.add(query);
                continue;
            }
            if (queries.remove(query.id) == null) {
                continue;
            }
            NavPathfinder.Result result = query.result;
            queriesAnswered++;
            queryTimings[(int) (queryTimingCount++ % TIMINGS)] = query.nanos;
            if (result.path() != null) {
                queryNodes += result.path().explored();
            }
            int uses = result.uses();
            if (uses == 0) {
                queriesPlain++;
            }
            for (int bit = 0; bit < NavPathfinder.USES; bit++) {
                queryUses[bit] += uses >>> bit & 1;
            }
            if (recorder != null) {
                recorder.answered(query.query, result, query.nanos, now - query.askedTick);
            }
            deliver(query, result);
        }
    }

    private void deliver(PathQuery query, NavPathfinder.Result result) {
        long begin = System.nanoTime();
        try {
            query.listener.onPathFound(query.id, result);
        } catch (RuntimeException e) {
            WarnOnce.warn(
                    "nav-query-listener-" + e.getClass().getName(),
                    "a navigation path query's listener threw: {}",
                    e.toString());
        } finally {
            callbackNanos += System.nanoTime() - begin;
        }
    }

    private void requireServerThread() {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("asynchronous navigation queries are asked and withdrawn on the server"
                    + " thread; findPathSync answers on any");
        }
    }

    /**
     * The place nearest {@code point} where this agent can be — Unreal's {@code ProjectPointToNavigation}: in a column
     * overlapping {@code extentXZ} blocks across, within {@code extentY} up or down, with room for the body and ground
     * {@code filter} allows; the body's centre on that cell. Null when there is none, or none built. Any thread.
     */
    @Nullable
    public NavLocation projectPoint(
            NavAgent agent, NavQueryFilter filter, Vec3 point, double extentXZ, double extentY) {
        if (closed) {
            return null;
        }
        if (agent.throughVolume()) {
            NavLocation in = NavWorkers.volumeSearch()
                    .project(searchSource, agent, point.x, point.y, point.z, extentXZ, extentY);
            if (in != null || !agent.dives()) {
                return in;
            }
            // no water there to dive in: a place on the ground, gone to as it swims at the top (doc 59 §11)
            agent = agent.without(NavCapabilities.DIVE);
        }
        return NavWorkers.pathfinder()
                .projectPoint(searchSource, agent, filter, point.x, point.y, point.z, extentXZ, extentY);
    }

    /** Whether a body of {@code agent} is wholly in space of its medium where its feet are at {@code at}. Any thread. */
    public boolean hasRoom(NavAgent agent, Vec3 at) {
        return !closed && NavWorkers.volumeSearch().project(searchSource, agent, at.x, at.y, at.z, 0, 0) != null;
    }

    /**
     * A random place this agent can walk to from {@code origin} within {@code radius} blocks across — Unreal's
     * {@code GetRandomReachablePointInRadius}; every place on the ground reachable within it as likely as any other, as
     * far as the filter's node budget reaches. Null when the origin stands on nothing. Any thread; {@code random} is
     * the caller's, and must be its thread's.
     */
    @Nullable
    public NavLocation randomReachablePoint(
            NavAgent agent, NavQueryFilter filter, Vec3 origin, double radius, RandomGenerator random) {
        if (closed) {
            return null;
        }
        if (agent.throughVolume()) {
            return NavWorkers.volumeSearch()
                    .randomReachable(searchSource, agent, filter, origin.x, origin.y, origin.z, radius, random);
        }
        return NavWorkers.pathfinder()
                .randomReachable(searchSource, agent, filter, origin.x, origin.y, origin.z, radius, random);
    }

    /**
     * A random place on the navigation data within {@code radius} blocks of {@code origin}, reachable from it or not —
     * Unreal's {@code GetRandomPointInNavigableRadius}. Any thread.
     */
    @Nullable
    public NavLocation randomPointInNavigableRadius(
            NavAgent agent, NavQueryFilter filter, Vec3 origin, double radius, RandomGenerator random) {
        if (closed) {
            return null;
        }
        if (agent.throughVolume()) {
            return NavWorkers.volumeSearch()
                    .randomNavigable(searchSource, agent, origin.x, origin.y, origin.z, radius, random);
        }
        return NavWorkers.pathfinder()
                .randomNavigable(searchSource, agent, filter, origin.x, origin.y, origin.z, radius, random);
    }

    /**
     * Whether this agent walks straight from {@code from} to {@code to} — Unreal's {@code NavigationRaycast}: from where
     * {@code from} is, its height put on the floor under it (a block up or down); a hit says where the body was
     * stopped. No floor under {@code from}, or no room there, is a hit there. Any thread.
     */
    public NavPathSmoother.Raycast raycast(NavAgent agent, NavQueryFilter filter, Vec3 from, Vec3 to) {
        if (agent.throughVolume()) {
            return closed
                    ? new NavPathSmoother.Raycast(true, from.x, from.y, from.z)
                    : NavWorkers.volumeSearch().raycast(searchSource, agent, from.x, from.y, from.z, to.x, to.y, to.z);
        }
        NavLocation at = projectPoint(agent, filter, from, 0, 1.0);
        if (at == null) {
            return new NavPathSmoother.Raycast(true, from.x, from.y, from.z);
        }
        return NavWorkers.smoother().raycast(searchSource, agent, filter, from.x, at.y(), from.z, to.x, to.z);
    }

    /**
     * The sections a search reads: the published ones, and nothing at all above the world's height or below
     * its floor — a section there is never built, and is no unknown either.
     */
    @Nullable
    private NavSection searchSection(int sx, int sy, int sz) {
        if (sy < minSection || sy >= maxSection) {
            // over the world's top a body flies on in air; under its floor there is nothing to be in
            return NavSection.empty(sx, sy, sz, 0, 0, sy < minSection ? NavVolume.SOLID : NavVolume.AIR);
        }
        return published.get(NavSection.key(sx, sy, sz));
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
            publish(entry.key, built.section());
            builds++;
            buildTimings[(int) (timingCount++ % TIMINGS)] = built.nanos();
            buildNanosTotal += built.nanos();
            if (built.version() != entry.version) {
                // changed while it was building: what came back is still newer than what was there
                markDirty(entry);
            }
        }
    }

    /**
     * Works out which sections are wanted: within an invoker's generation radius and in an accessible chunk (or every
     * accessible chunk, when the server says so), and along the ways on ({@link #buildAlong}). What nothing keeps any
     * more — an invoker's removal radius, a way on, a pin ({@link #pinAround}) — is dropped.
     */
    private void updateRange() {
        invokers.removeIf(invoker -> !invoker.isValid());
        bodyInvokers.values().removeIf(invoker -> !invoker.isValid());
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
        long now = level.getGameTime();
        routes.values().removeIf(route -> route.until < now);
        for (Route route : routes.values()) {
            for (var it = route.sections.long2DoubleEntrySet().fastIterator(); it.hasNext(); ) {
                var section = it.next();
                long key = section.getLongKey();
                keep.add(key);
                if (accessibleChunks.contains(ChunkPos.asLong(NavSection.keyX(key), NavSection.keyZ(key)))
                        && section.getDoubleValue() < want.get(key)) {
                    want.put(key, section.getDoubleValue());
                }
            }
        }
        Iterator<Long2LongOpenHashMap> owners = pins.values().iterator();
        while (owners.hasNext()) {
            Long2LongOpenHashMap held = owners.next();
            held.long2LongEntrySet().removeIf(pin -> pin.getLongValue() < now);
            if (held.isEmpty()) {
                owners.remove();
                continue;
            }
            keep.addAll(held.keySet());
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
     * Copies and hands out the dirty sections, nearest band first, until {@code deadline} (the tick's navigation budget,
     * which inline queries spent first) or enough builds are out — and at least one a tick, so a tick spent elsewhere
     * does not stop them. Draining and the range are not charged to it.
     *
     * <p>A section the live palettes already say is empty is published as such here, with no copy and no worker: most
     * of a world is sky or stone.
     */
    private void schedule(NavBlockTable table, long deadline) {
        if (dirtyCount == 0 || inFlight >= MAX_IN_FLIGHT) {
            lastCopies = 0;
            return;
        }
        boolean inline = NavWorkers.threads() <= 0;
        long priority = NavWorkers.buildPriority(level.getServer().getTickCount());
        boolean first = true;
        NavSnapshot.Copies copies = new NavSnapshot.Copies(level, reader, dynamicSections);
        bands:
        for (LongLinkedOpenHashSet band : bands) {
            while (!band.isEmpty()) {
                if (inFlight >= MAX_IN_FLIGHT || !first && System.nanoTime() > deadline) {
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
                NavModifier[] over = modifiersTouching(sx, sy, sz);
                Int2LongOpenHashMap surfaces = surfaceCells(sx, sy, sz, deadline);
                if (surfaces == SURFACES_PENDING) {
                    // worked out as far as the budget went and kept: the rest next tick, this section first
                    dirtyCount++;
                    entry.band = band(entry.distance);
                    bands[entry.band].addAndMoveToFirst(key);
                    break bands;
                }
                if (surfaces == null && NavSnapshot.cannotHoldCells(chunk, sy)) {
                    publish(
                            key,
                            NavSection.empty(
                                    sx,
                                    sy,
                                    sz,
                                    entry.version,
                                    table.generation(),
                                    NavSnapshot.emptyVolume(chunk, sy).closedBy(over, sx << 4, sy << 4, sz << 4)));
                    empties++;
                    continue;
                }
                NavSnapshot snapshot = NavSnapshot.take(
                        sx, sy, sz, entry.version, table.generation(), table.profiles(), over, surfaces, copies);
                entry.inFlight = true;
                inFlight++;
                Runnable work = () -> build(entry, snapshot);
                if (inline || !NavWorkers.submit(priority, work)) {
                    work.run();
                }
            }
        }
        lastCopies = copies.size();
        if (inline) {
            drain(table);
        }
    }

    /** What {@link #surfaceCells} answers when the cells could not all be worked out in the budget. */
    private static final Int2LongOpenHashMap SURFACES_PENDING = new Int2LongOpenHashMap();

    /**
     * The cells buildable surfaces make solid where the build of section ({@code sx}, {@code sy}, {@code sz}) reads — its
     * own, one round it across and below, its headroom's over it — as infos by {@link NavSnapshot#surfaceKey} (doc 83
     * §17); null where there are none, {@link #SURFACES_PENDING} when they could not all be worked out by
     * {@code deadline}. Asked of the surfaces live, as vanilla's path finding asks them. Server thread.
     */
    @Nullable
    private Int2LongOpenHashMap surfaceCells(int sx, int sy, int sz, long deadline) {
        if (!BuildableSurfaces.anywhere()) {
            return null;
        }
        int x0 = sx << 4;
        int y0 = sy << 4;
        int z0 = sz << 4;
        Int2LongOpenHashMap[] found = new Int2LongOpenHashMap[1];
        boolean done = BuildableSurfaces.navCells(
                level,
                x0 - 1,
                Math.max(level.getMinBuildHeight(), y0 - 1),
                z0 - 1,
                x0 + 16,
                Math.min(level.getMaxBuildHeight() - 1, y0 + 15 + NavSectionBuilder.HEADROOM_REACH),
                z0 + 16,
                deadline,
                (x, y, z, top) -> {
                    if (found[0] == null) {
                        found[0] = NavSnapshot.surfaceMap();
                    }
                    found[0].put(NavSnapshot.surfaceKey(x - x0, y - y0, z - z0), NavSnapshot.surfaceInfo(top));
                });
        return done ? found[0] : SURFACES_PENDING;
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
            // reported and handed back, never swallowed by the pool: a build that never came back would leave its
            // section "building" for good and the level never settled
            WarnOnce.warn(
                    "nav-build-" + e.getClass().getName(),
                    "building navigation section {} {} {} failed: {}",
                    snapshot.sx,
                    snapshot.sy,
                    snapshot.sz,
                    e.toString());
        } finally {
            finished.add(new Built(entry, snapshot.version, snapshot.generation, section, System.nanoTime() - begin));
        }
    }

    /**
     * The level unloaded: everything goes, and every query still waiting is answered {@link NavPathfinder.Status#ERROR}
     * — Unreal answers an asynchronous query whose navigation data is gone with {@code ENavigationQueryResult::Error}.
     * Server thread.
     */
    private void clear() {
        closed = true;
        for (PathQuery query : List.copyOf(queries.values())) {
            query.phase.set(ABORTED);
            deliver(query, NavPathfinder.Result.of(NavPathfinder.Status.ERROR, false));
        }
        for (Entry entry : entries.values()) {
            entry.dropped = true;
        }
        entries.clear();
        for (LongLinkedOpenHashSet band : bands) {
            band.clear();
        }
        dirtyCount = 0;
        published.clear();
        hierarchy.clear();
        finished.clear();
        invokers.clear();
        bodyInvokers.clear();
        modifiers.clear();
        modifierSources.clear();
        linksById.clear();
        linkOwners.clear();
        linkSet = NavLinkSet.EMPTY;
        blockLinkOwners.clear();
        blockLinksOwed.clear();
        blockLinkChunksOwed.clear();
        observedPaths.clear();
        pins.clear();
        accessibleChunks.clear();
        dynamicSections.clear();
        inFlight = 0;
        queries.clear();
        answered.clear();
        held.clear();
        inlineQueries.clear();
    }

    // ---- what it costs ----

    /** One section's copy and build, timed — what {@link #measure} answers. */
    public record Measured(NavSection section, long copyNanos, long buildNanos) {}

    /**
     * Copies and builds one section {@code iterations} times on the calling thread and says what each took on average —
     * the instrument {@code NavigationBenchGameTest} reads. Nothing is published.
     *
     * <p>The copy is of the whole 3 × 3 × 3 neighbourhood with nothing shared, which is the most a copy ever costs; in
     * a real tick neighbours share theirs. Server thread.
     */
    public Measured measure(int sx, int sy, int sz, int iterations) {
        NavBlockTable table = NavBlockTable.current();
        int generation = table == null ? 0 : table.generation();
        NavEntryProfiles profiles = table == null ? NavEntryProfiles.flatOnly() : table.profiles();
        LongOpenHashSet scratch = new LongOpenHashSet();
        NavSnapshot snapshot = null;
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            snapshot = NavSnapshot.take(
                    sx,
                    sy,
                    sz,
                    0,
                    generation,
                    profiles,
                    modifiersTouching(sx, sy, sz),
                    surfaceCells(sx, sy, sz, Long.MAX_VALUE),
                    new NavSnapshot.Copies(level, reader, scratch));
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

    /**
     * What {@code /es nav stats} prints. {@code lastTickNanos} is navigation's own server-thread time, without
     * the query listeners it called; {@code regionCells} the cells the region hierarchy has made over this level,
     * {@code regionCellBytes} what they hold, {@code regionCellsMade} / {@code regionMakeNanos} how many it has made
     * since the level loaded and in how long, on workers, {@code regionCellsWaiting} how many wait to be made again,
     * {@code regionRemaking} whether a worker is making some now, and {@code regionSlots} how many places the hierarchy
     * keeps a cell or a last change for (doc 50 §5.12). {@code queriesPlain} is how many queries were answered cell by
     * cell through built ground alone, {@code queryUses} how many went by each of the pathfinder's {@code USED_*} ways,
     * by bit (doc 50 §5.16).
     */
    public record Stats(
            int invokers,
            int tracked,
            int published,
            int withCells,
            int cells,
            int dirty,
            int inFlight,
            long builds,
            long empties,
            long discarded,
            long failed,
            long changesSeen,
            long buildP50Nanos,
            long buildP99Nanos,
            long memoryBytes,
            long lastTickNanos,
            long lastCopies,
            long queries,
            int pendingQueries,
            long queryP50Nanos,
            long queryP99Nanos,
            long queryNodes,
            long regionCells,
            long regionCellBytes,
            long regionCellsMade,
            long regionMakeNanos,
            long regionCellsWaiting,
            boolean regionRemaking,
            long regionSlots,
            long queriesPlain,
            long[] queryUses) {}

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
        long[] build = percentiles(buildTimings, timingCount);
        long[] query = percentiles(queryTimings, queryTimingCount);
        long[] regions = hierarchy.stats();
        return new Stats(
                invokers.size(),
                entries.size(),
                published.size(),
                withCells,
                cells,
                dirtyCount,
                inFlight,
                builds,
                empties,
                discarded,
                failed,
                changesSeen,
                build[0],
                build[1],
                memory,
                lastTickNanos,
                lastCopies,
                queriesAnswered,
                queries.size(),
                query[0],
                query[1],
                queryNodes,
                regions[0],
                regions[1],
                regions[2],
                regions[3],
                regions[4],
                remaking.get(),
                regions[5],
                queriesPlain,
                queryUses.clone());
    }

    /**
     * Each region of {@code section} carried up to its group at {@code level} of the region hierarchy, by region number,
     * and that level's cell's stamp in {@code stamp[0]} — null when it is not under cells of that level made of it (doc
     * 50 §5.12). For the debug view; any thread.
     */
    @Nullable
    public int[] regionGroups(NavSection section, int level, long[] stamp) {
        return NavCoarseSearch.groupsOf(hierarchy, section, level, stamp);
    }

    /** The p50 and p99 of the last {@link #TIMINGS} of {@code count} timings. */
    private static long[] percentiles(long[] timings, long count) {
        int samples = (int) Math.min(count, TIMINGS);
        long[] sorted = Arrays.copyOf(timings, samples);
        Arrays.sort(sorted);
        return new long[] {
            samples == 0 ? 0 : sorted[samples / 2],
            samples == 0 ? 0 : sorted[Math.min(samples - 1, (int) (samples * 0.99))]
        };
    }
}
