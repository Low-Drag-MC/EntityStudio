package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * <b>The coarser levels of the region graph</b> (doc 50 §4.15, §5.12): cells of 2, 4, 8 and 16 sections a side — 32 to 256
 * blocks — each grouping its eight children's groups where the default body walks between them both ways
 * ({@link NavRegionCell}). One per level of the world; pure, like the rest of {@code core.navigation}.
 *
 * <h2>Kept up to date</h2>
 *
 * <ul>
 *   <li>Whoever publishes or drops a section says so ({@link #changed}): every cell over it is stamped with the hierarchy's
 *       clock as its last change, and marked to make again.</li>
 *   <li>A worker makes the marked cells again, smallest first, all stamped with the clock as it began
 *       ({@link #rebuild}).</li>
 *   <li>A cell is handed out only when it is no older than the last change under it ({@link #cell}): a search never gets
 *       one that might say less than the sections it was made of now say — it gets none, and goes by a finer level.</li>
 * </ul>
 *
 * <h2>Joined by the default body's own legs</h2>
 *
 * <p>The first level joins cells next to each other of one area and one band of headroom ({@link NavRegionBuilder}).
 * Here children's groups are joined further — across areas, sections' edges, drops and climbs out of a hollow taken by
 * edges rather than by side-by-side cells — when, both ways, some edge between them lets {@link NavAgent#HUMANOID} through with
 * the default filter on its legs alone — walked, jumped or dropped; never swum, waded, climbed or through a door, which
 * keep apart what a body without the capability does not cross. That only makes more seem reachable — never less — so a
 * goal a coarse level shows out of reach is out of reach for every body; for one that cannot jump or drop as far, a coarse
 * level says so less often, and the first level is asked instead.
 */
public final class NavRegionHierarchy {

    /** The coarsest level: cells of 16 sections a side. */
    public static final int TOP = 5;

    /** Per level from 2, per cell: when something under it last changed, and the cell as last made. */
    private final ConcurrentHashMap<Long, Slot>[] levels;
    /**
     * Moved on by every change; guarded by {@code this} — ⚠️ with the marks it moves with: a rebuild reading it apart
     * from the marks could stamp a cell made before a change as made after it, or the other way round.
     */
    private long clock;
    /** Per level from 2, the cells to make again; guarded by {@code this}. */
    private final LongOpenHashSet[] dirty;
    /** Cells made since the hierarchy began, and the time making them took. */
    private final AtomicLong remade = new AtomicLong();
    private final AtomicLong remakeNanos = new AtomicLong();

    private static final class Slot {
        volatile long changed;
        @Nullable
        volatile NavRegionCell cell;
    }

    @SuppressWarnings("unchecked")
    public NavRegionHierarchy() {
        levels = new ConcurrentHashMap[TOP + 1];
        dirty = new LongOpenHashSet[TOP + 1];
        for (int level = 2; level <= TOP; level++) {
            levels[level] = new ConcurrentHashMap<>();
            dirty[level] = new LongOpenHashSet();
        }
    }

    // ---- what changed ----

    /**
     * <b>Section ({@code sx}, {@code sy}, {@code sz}) was published, or dropped</b> — after it is in place or gone, so a
     * cell made from now on sees it. Every cell over it is out of date until made again.
     */
    public void changed(int sx, int sy, int sz) {
        synchronized (this) {
            long now = ++clock;
            for (int level = 2; level <= TOP; level++) {
                int shift = level - 1;
                long key = NavSection.key(sx >> shift, sy >> shift, sz >> shift);
                levels[level].computeIfAbsent(key, any -> new Slot()).changed = now;
                dirty[level].add(key);
            }
        }
    }

    /** Whether some cell waits to be made again. */
    public synchronized boolean hasDirty() {
        for (int level = 2; level <= TOP; level++) {
            if (!dirty[level].isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Forgets everything — the level's navigation went away. */
    public synchronized void clear() {
        for (int level = 2; level <= TOP; level++) {
            levels[level].clear();
            dirty[level].clear();
        }
    }

    /**
     * <b>The cell at ({@code x}, {@code y}, {@code z}) of {@code level}</b>, made since anything under it last changed —
     * or null: none made, or out of date. Any thread.
     */
    @Nullable
    public NavRegionCell cell(int level, int x, int y, int z) {
        Slot slot = levels[level].get(NavSection.key(x, y, z));
        if (slot == null) {
            return null;
        }
        NavRegionCell cell = slot.cell;
        return cell != null && cell.stamp() >= slot.changed ? cell : null;
    }

    /**
     * {@link #cell}, and whether it waits, from one reading — the cell; or {@link NavRegionCell#PENDING}, waiting to be
     * made again since something under it changed, though sections under it are built; or null, nothing ever built under
     * it. ⚠️ Asked apart, the cell could be made in between, and a cell that was waiting be taken for ground nobody built
     * (review round 2).
     */
    @Nullable
    NavRegionCell lookup(int level, int x, int y, int z) {
        Slot slot = levels[level].get(NavSection.key(x, y, z));
        if (slot == null) {
            return null;
        }
        NavRegionCell cell = slot.cell;
        return cell != null && cell.stamp() >= slot.changed ? cell : NavRegionCell.PENDING;
    }

    /**
     * <b>Whether {@code agent} goes everywhere the default body goes on its legs</b> — steps, jumps and drops as far, fits
     * where it fits, and the default filter lets it onto every area it walks — so that a coarse level's groups, joined
     * where the default body walks, are joined where it walks too, and a way through them is one for it. Unreal's clusters
     * belong to the navmesh of the query's own agent type; a body short of the default one goes by the sections' regions.
     */
    public static boolean walksAsReference(NavAgent agent) {
        NavAgent reference = NavAgent.HUMANOID;
        if (agent.step16() < reference.step16() || agent.jump16() < reference.jump16()
                || Math.max(agent.drop16(), agent.step16()) < Math.max(reference.drop16(), reference.step16())
                || agent.swimExit16() < reference.swimExit16() || agent.height16() > reference.height16()
                || reference.width16() <= NavPathfinder.DOORWAY && agent.width16() > NavPathfinder.DOORWAY) {
            return false;
        }
        NavQueryFilter filter = NavQueryFilter.defaults();
        for (int area = 0; area < NavAreas.count(); area++) {
            if (NavAreas.byIndex(area).requires() == 0 && filter.costFor(reference, area) >= 0f
                    && filter.costFor(agent, area) < 0f) {
                return false;
            }
        }
        return true;
    }

    /**
     * What the coarser levels take on the heap, by level 2 to {@link #TOP} (index = level), and how many groups and edges
     * they hold in all ({@code counts} [0] and [1]), and groups made of one group a level down ([2]) — the navigation
     * bench's account (doc 50 §5.16).
     */
    public long[] heapBytes(long[] counts) {
        long[] bytes = new long[TOP + 1];
        for (int level = 2; level <= TOP; level++) {
            for (Slot slot : levels[level].values()) {
                NavRegionCell cell = slot.cell;
                if (cell != null) {
                    bytes[level] += cell.heapBytes(counts);
                }
            }
        }
        return bytes;
    }

    /**
     * How many cells are made, at every level, and what they hold on the heap, roughly; how many have been made since
     * the hierarchy began, and in how long, nanoseconds; how many wait to be made again; and how many places it keeps
     * a cell, or a last change, for — made or not.
     */
    public long[] stats() {
        long cells = 0;
        long bytes = 0;
        long slots = 0;
        for (int level = 2; level <= TOP; level++) {
            for (Slot slot : levels[level].values()) {
                slots++;
                NavRegionCell cell = slot.cell;
                if (cell != null) {
                    cells++;
                    bytes += cell.memoryBytes();
                }
            }
        }
        long waiting = 0;
        synchronized (this) {
            for (int level = 2; level <= TOP; level++) {
                waiting += dirty[level].size();
            }
        }
        return new long[]{cells, bytes, remade.get(), remakeNanos.get(), waiting, slots};
    }

    // ---- making cells ----

    /**
     * <b>Makes the marked cells again</b>, level by level from the smallest, reading sections from {@code source}, until
     * {@code deadline} ({@link System#nanoTime}) — and at least the first. What is left stays marked, with every level over
     * it: a cell is made from children already made. On a worker, or on the server thread without one — ⚠️ one at a time:
     * two at once could put an older cell over a newer one.
     *
     * @return whether nothing is left
     */
    public boolean rebuild(NavSectionSource source, Scratch scratch, long deadline) {
        long stamp;
        long[][] work = new long[TOP + 1][];
        synchronized (this) {
            // the changes these marks are for, and no others: one after this is marked again, and newer than the cells
            stamp = clock;
            for (int level = 2; level <= TOP; level++) {
                work[level] = dirty[level].toLongArray();
                dirty[level].clear();
            }
        }
        boolean first = true;
        for (int level = 2; level <= TOP; level++) {
            long[] keys = work[level];
            for (int i = 0; i < keys.length; i++) {
                if (!first && System.nanoTime() > deadline) {
                    markAgain(work, level, i);
                    return false;
                }
                first = false;
                long begin = System.nanoTime();
                try {
                    remake(level, keys[i], stamp, source, scratch);
                } catch (RuntimeException | Error e) {
                    // ⚠️ marked again, this one and every one after it: a cell left out of date and unmarked is never
                    // made, and one over it made without it would take the ground under it for ground nobody built
                    markAgain(work, level, i);
                    throw e;
                }
                remakeNanos.addAndGet(System.nanoTime() - begin);
                remade.incrementAndGet();
            }
        }
        return true;
    }

    /** Marks again what a rebuild took and did not make: level {@code level}'s from {@code from} on, and every level over. */
    private synchronized void markAgain(long[][] work, int level, int from) {
        for (int j = from; j < work[level].length; j++) {
            dirty[level].add(work[level][j]);
        }
        for (int above = level + 1; above <= TOP; above++) {
            for (long key : work[above]) {
                dirty[above].add(key);
            }
        }
    }

    private void remake(int level, long key, long stamp, NavSectionSource source, Scratch scratch) {
        Slot slot = levels[level].get(key);
        if (slot == null) {
            return;
        }
        int x = NavSection.keyX(key);
        int y = NavSection.keyY(key);
        int z = NavSection.keyZ(key);
        Object[] children = new Object[8];
        boolean any = false;
        int unknown = 0;
        for (int i = 0; i < 8; i++) {
            int cx = 2 * x + (i & 1);
            int cy = 2 * y + (i >> 1 & 1);
            int cz = 2 * z + (i >> 2 & 1);
            if (NavRegionCell.outsideWorld(source, level - 1, cy)) {
                // above the world's height or below its floor: nothing there, and known to be so — no child, and none
                // missing (a cell on the floor of the world would otherwise never be complete)
                continue;
            }
            Object child = level == 2 ? source.section(cx, cy, cz) : cell(level - 1, cx, cy, cz);
            children[i] = child;
            if (child == null) {
                unknown |= 1 << i;
            } else {
                any = true;
                if (child instanceof NavRegionCell made && !made.isComplete()) {
                    unknown |= 1 << i;
                }
            }
        }
        if (any) {
            slot.cell = scratch.make(level, x, y, z, stamp, children, unknown);
            return;
        }
        // ⚠️ nothing at all under it: the slot goes too, or one is kept for every cell a body ever went by — unless
        // something under it changed since this began, which marked it to make again and must find it
        synchronized (this) {
            slot.cell = null;
            if (slot.changed <= stamp) {
                levels[level].remove(key, slot);
            }
        }
    }

    // ---- the edges between two cells ----

    /**
     * <b>The edges between {@code cell} and {@code neighbour}</b>, in direction {@code d} from it — kept on the cell, or
     * worked out again from their children's: every pair of a child of one and a child of the other a step apart, their
     * edges carried up to the groups they are in.
     */
    static NavSideLinks between(NavRegionCell cell, NavRegionCell neighbour, int d, Scratch scratch) {
        if (cell.count() == 0 || neighbour.count() == 0) {
            return NavSideLinks.NONE;
        }
        NavSideLinks kept = cell.side(d);
        if (kept != null && neighbour.matchedBy(kept)) {
            return kept;
        }
        NavRegionLinks.Builder builder = scratch.builders[cell.level()];
        int childBlocks = 16 << (cell.level() - 2);
        NavRegionLinks out = null;
        for (int pass = 0; pass < 2; pass++) {
            builder.clear();
            for (int i = 0; i < 8; i++) {
                Object from = cell.child(i);
                if (from == null) {
                    continue;
                }
                for (int j = 0; j < 8; j++) {
                    Object to = neighbour.child(j);
                    if (to == null) {
                        continue;
                    }
                    int dx = 2 * neighbour.x() + (j & 1) - (2 * cell.x() + (i & 1));
                    int dy = 2 * neighbour.y() + (j >> 1 & 1) - (2 * cell.y() + (i >> 1 & 1));
                    int dz = 2 * neighbour.z() + (j >> 2 & 1) - (2 * cell.z() + (i >> 2 & 1));
                    if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || Math.abs(dz) > 1) {
                        continue;
                    }
                    NavSideLinks links = childLinks(from, to, NavRegions.direction(dx, dy, dz), scratch);
                    NavRegionLinks below = pass == 0 ? links.out : links.in;
                    int count = countOf(from);
                    for (int g = 0; g < count; g++) {
                        int here = cell.up(i, g);
                        for (int e = below.start(g), end = below.end(g); e < end; e++) {
                            int there = neighbour.up(j, below.other(e));
                            // where the steps leave: this cell's child going out, the neighbour's coming in
                            if (pass == 0) {
                                builder.add(here, there, below.need(e), below.all(e), below.any(e),
                                        NavRegionLinks.carriedUp(below.portal(e), i, childBlocks));
                            } else {
                                builder.add(there, here, below.need(e), below.all(e), below.any(e),
                                        NavRegionLinks.carriedUp(below.portal(e), j, childBlocks));
                            }
                        }
                    }
                }
            }
            if (pass == 0) {
                out = builder.build(cell.count(), true);
            } else {
                NavSideLinks made = new NavSideLinks(neighbour.serial(), neighbour.level(), neighbour.count(), out,
                        builder.build(cell.count(), false));
                cell.side(d, made);
                return made;
            }
        }
        throw new IllegalStateException("unreachable");
    }

    /** The edges between two children a level down — two sections, or two cells. */
    private static NavSideLinks childLinks(Object from, Object to, int d, Scratch scratch) {
        if (from instanceof NavSection section) {
            return NavSideLinks.between(section, (NavSection) to, d, scratch.moves, scratch.builders[1]);
        }
        return between((NavRegionCell) from, (NavRegionCell) to, d, scratch);
    }

    private static int countOf(Object unit) {
        return unit instanceof NavSection section ? section.regions().count() : ((NavRegionCell) unit).count();
    }

    // ---- making one cell ----

    /**
     * <b>What making cells needs, kept between them</b> — one per thread: the move enumeration and an edge builder per
     * level (working out a cell's edges works out its children's first, with the builder a level down).
     */
    public static final class Scratch {
        final NavRegionMoves moves = new NavRegionMoves();
        final NavRegionLinks.Builder[] builders = new NavRegionLinks.Builder[TOP + 1];
        private final LongOpenHashSet walked = new LongOpenHashSet();
        private int[] parent = new int[256];
        private int[] group = new int[256];
        private final int[] offset = new int[9];
        /** The areas the default body may cross by the default filter, as last worked out, and how many there were. */
        private long reference;
        private int referenceAreas = -1;

        public Scratch() {
            for (int level = 1; level <= TOP; level++) {
                builders[level] = new NavRegionLinks.Builder();
            }
        }

        /**
         * The areas {@link NavAgent#HUMANOID} may cross by the default filter that need no capability at all — worked out
         * again when areas are added.
         */
        private long reference() {
            int areas = NavAreas.count();
            if (areas != referenceAreas) {
                long allowed = 0L;
                for (int area = 0; area < areas; area++) {
                    if (NavAreas.byIndex(area).requires() == 0
                            && NavQueryFilter.defaults().costFor(NavAgent.HUMANOID, area) >= 0f) {
                        allowed |= 1L << area;
                    }
                }
                reference = allowed;
                referenceAreas = areas;
            }
            return reference;
        }

        /**
         * Whether the default body takes edge {@code e} with nothing but its own legs: it passes the label, and the label
         * asks for no area a capability is needed for — no swimming, wading, climbing or door — nor for water's either-or.
         * A river, a ladder or a door keeps two groups apart at every level, so a body that cannot swim, climb or open
         * doors is still shown out of reach by a coarse one.
         */
        private boolean walkable(NavRegionLinks links, int e, long allowed) {
            return links.any(e) == 0L && (links.all(e) & ~allowed) == 0L
                    && NavRegionLinks.passes(links.need(e), links.all(e), 0L, NavAgent.HUMANOID, allowed);
        }

        @Nullable
        NavRegionCell make(int level, int x, int y, int z, long stamp, Object[] children, int unknownChildren) {
            long allowed = reference();
            int total = 0;
            for (int i = 0; i < 8; i++) {
                offset[i] = total;
                total += children[i] == null ? 0 : countOf(children[i]);
            }
            offset[8] = total;
            if (parent.length < total) {
                parent = new int[Math.max(total, parent.length * 2)];
                group = new int[parent.length];
            }
            for (int n = 0; n < total; n++) {
                parent[n] = n;
            }
            // which of the children's groups the default body walks from, and into: within a child, and between two
            walked.clear();
            for (int i = 0; i < 8; i++) {
                Object child = children[i];
                if (child == null) {
                    continue;
                }
                NavRegionLinks own = outOf(child);
                int count = countOf(child);
                for (int g = 0; g < count; g++) {
                    for (int e = own.start(g), end = own.end(g); e < end; e++) {
                        if (walkable(own, e, allowed)) {
                            walked.add(pair(offset[i] + g, offset[i] + own.other(e)));
                        }
                    }
                }
                for (int j = 0; j < 8; j++) {
                    if (j == i || children[j] == null) {
                        continue;
                    }
                    NavSideLinks links = childLinks(child, children[j], NavRegions.direction((j & 1) - (i & 1),
                            (j >> 1 & 1) - (i >> 1 & 1), (j >> 2 & 1) - (i >> 2 & 1)), this);
                    for (int g = 0; g < count; g++) {
                        for (int e = links.out.start(g), end = links.out.end(g); e < end; e++) {
                            if (walkable(links.out, e, allowed)) {
                                walked.add(pair(offset[i] + g, offset[j] + links.out.other(e)));
                            }
                        }
                    }
                }
            }
            // joined where it walks both ways
            for (LongIterator it = walked.iterator(); it.hasNext(); ) {
                long one = it.nextLong();
                int a = (int) (one >>> 32);
                int b = (int) one;
                if (a < b && walked.contains(pair(b, a))) {
                    union(a, b);
                }
            }
            int count = 0;
            for (int n = 0; n < total; n++) {
                group[n] = -1;
            }
            for (int n = 0; n < total; n++) {
                int root = find(n);
                if (group[root] < 0) {
                    group[root] = count++;
                }
                group[n] = group[root];
            }
            if (count > NavRegionLinks.MAX_UNITS) {
                // ⚠️ more groups than an edge numbers: not made, and searched for by the finer levels, as one waiting
                return null;
            }
            int[][] up = new int[8][];
            for (int i = 0; i < 8; i++) {
                if (children[i] != null) {
                    up[i] = Arrays.copyOfRange(group, offset[i], offset[i + 1]);
                }
            }
            // the groups' bounds, from their children's
            int[] minX = new int[count];
            int[] maxX = new int[count];
            int[] minZ = new int[count];
            int[] maxZ = new int[count];
            int[] minFloor = new int[count];
            int[] maxFloor = new int[count];
            Arrays.fill(minX, Integer.MAX_VALUE);
            Arrays.fill(minZ, Integer.MAX_VALUE);
            Arrays.fill(minFloor, Integer.MAX_VALUE);
            Arrays.fill(maxX, Integer.MIN_VALUE);
            Arrays.fill(maxZ, Integer.MIN_VALUE);
            Arrays.fill(maxFloor, Integer.MIN_VALUE);
            for (int i = 0; i < 8; i++) {
                Object child = children[i];
                if (child == null) {
                    continue;
                }
                int childCount = countOf(child);
                for (int g = 0; g < childCount; g++) {
                    int here = up[i][g];
                    if (child instanceof NavSection section) {
                        NavRegions regions = section.regions();
                        minX[here] = Math.min(minX[here], (section.x() << 4) + regions.minX(g));
                        maxX[here] = Math.max(maxX[here], (section.x() << 4) + regions.maxX(g));
                        minZ[here] = Math.min(minZ[here], (section.z() << 4) + regions.minZ(g));
                        maxZ[here] = Math.max(maxZ[here], (section.z() << 4) + regions.maxZ(g));
                        minFloor[here] = Math.min(minFloor[here], (section.y() << 8) + regions.minFloor(g));
                        maxFloor[here] = Math.max(maxFloor[here], (section.y() << 8) + regions.maxFloor(g));
                    } else {
                        NavRegionCell cell = (NavRegionCell) child;
                        minX[here] = Math.min(minX[here], cell.minX(g));
                        maxX[here] = Math.max(maxX[here], cell.maxX(g));
                        minZ[here] = Math.min(minZ[here], cell.minZ(g));
                        maxZ[here] = Math.max(maxZ[here], cell.maxZ(g));
                        minFloor[here] = Math.min(minFloor[here], cell.minFloor(g));
                        maxFloor[here] = Math.max(maxFloor[here], cell.maxFloor(g));
                    }
                }
            }
            int[] reach = reach(level, x, y, z, count, minX, maxX, minZ, maxZ, minFloor, maxFloor);
            // the edges between the groups: the children's own and those between children, carried up
            NavRegionLinks.Builder builder = builders[level];
            int childBlocks = 16 << (level - 2);
            NavRegionLinks out = null;
            NavRegionLinks in = null;
            for (int pass = 0; pass < 2; pass++) {
                builder.clear();
                for (int i = 0; i < 8; i++) {
                    Object child = children[i];
                    if (child == null) {
                        continue;
                    }
                    int childCount = countOf(child);
                    NavRegionLinks own = outOf(child);
                    for (int g = 0; g < childCount; g++) {
                        int from = up[i][g];
                        for (int e = own.start(g), end = own.end(g); e < end; e++) {
                            int to = up[i][own.other(e)];
                            if (from != to) {
                                builder.add(from, to, own.need(e), own.all(e), own.any(e),
                                        NavRegionLinks.carriedUp(own.portal(e), i, childBlocks));
                            }
                        }
                    }
                    for (int j = 0; j < 8; j++) {
                        if (j == i || children[j] == null) {
                            continue;
                        }
                        NavSideLinks links = childLinks(child, children[j], NavRegions.direction((j & 1) - (i & 1),
                                (j >> 1 & 1) - (i >> 1 & 1), (j >> 2 & 1) - (i >> 2 & 1)), this);
                        for (int g = 0; g < childCount; g++) {
                            int from = up[i][g];
                            for (int e = links.out.start(g), end = links.out.end(g); e < end; e++) {
                                int to = up[j][links.out.other(e)];
                                if (from != to) {
                                    builder.add(from, to, links.out.need(e), links.out.all(e), links.out.any(e),
                                            NavRegionLinks.carriedUp(links.out.portal(e), i, childBlocks));
                                }
                            }
                        }
                    }
                }
                if (pass == 0) {
                    out = builder.build(count, true);
                } else {
                    in = builder.build(count, false);
                }
            }
            return new NavRegionCell(level, x, y, z, stamp, children, up, count, minX, maxX, minZ, maxZ, minFloor,
                    maxFloor, reach, unknownChildren, out, in);
        }

        private static long pair(int a, int b) {
            return (long) a << 32 | (b & 0xFFFFFFFFL);
        }

        private int find(int n) {
            while (parent[n] != n) {
                parent[n] = parent[parent[n]];
                n = parent[n];
            }
            return n;
        }

        private void union(int a, int b) {
            int ra = find(a);
            int rb = find(b);
            if (ra != rb) {
                parent[Math.max(ra, rb)] = Math.min(ra, rb);
            }
        }

        private static NavRegionLinks outOf(Object unit) {
            return unit instanceof NavSection section ? section.regions().out() : ((NavRegionCell) unit).out();
        }
    }

    /**
     * Per group, the cells round its own its steps may go into or come from — by its bounds: across only from a group
     * touching that face, up or down only from one within a section's height of it (a step reaches at most sixteen blocks
     * down, six up).
     */
    private static int[] reach(int level, int x, int y, int z, int count, int[] minX, int[] maxX, int[] minZ,
                               int[] maxZ, int[] minFloor, int[] maxFloor) {
        int blocks = 16 << (level - 1);
        int cellMinX = x * blocks;
        int cellMaxX = cellMinX + blocks - 1;
        int cellMinZ = z * blocks;
        int cellMaxZ = cellMinZ + blocks - 1;
        int bottom = y * blocks * 16;
        int top = bottom + blocks * 16;
        int[] reach = new int[count];
        for (int g = 0; g < count; g++) {
            boolean west = minX[g] <= cellMinX;
            boolean east = maxX[g] >= cellMaxX;
            boolean north = minZ[g] <= cellMinZ;
            boolean south = maxZ[g] >= cellMaxZ;
            boolean down = minFloor[g] < bottom + 256;
            boolean upward = maxFloor[g] >= top - 256;
            int mask = 0;
            for (int dx = -1; dx <= 1; dx++) {
                if (dx < 0 && !west || dx > 0 && !east) {
                    continue;
                }
                for (int dz = -1; dz <= 1; dz++) {
                    if (dz < 0 && !north || dz > 0 && !south) {
                        continue;
                    }
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dy < 0 && !down || dy > 0 && !upward) {
                            continue;
                        }
                        int direction = NavRegions.direction(dx, dy, dz);
                        if (direction != NavRegions.SELF) {
                            mask |= 1 << direction;
                        }
                    }
                }
            }
            reach[g] = mask;
        }
        return reach;
    }
}
