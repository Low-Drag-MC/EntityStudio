package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Searches over a coarser level's groups</b> (doc 50 §5.12) — {@link NavRegionSearch}'s questions, asked of the cells of
 * one level of {@link NavRegionHierarchy}: far fewer nodes for the same ground, so a goal shut off from the body by more
 * than the first level's budget of regions is still shown out of reach. One per thread, keeping its scratch.
 *
 * <p>A region of a section is carried up to its group only through cells made of that very section ({@link #levelOf}):
 * a cell made before the section was built again, or after a newer one replaced the one the question read, is not
 * used — the question goes by the first level instead.
 */
public final class NavCoarseSearch extends NavRegionGraphSearch<NavRegionCell> {

    private final NavRegionHierarchy.Scratch scratch = new NavRegionHierarchy.Scratch();

    @Nullable
    private NavSectionSource source;

    @Nullable
    private NavRegionHierarchy hierarchy;

    private int level;
    private int mapped;
    /** Until when ({@link System#nanoTime}) a cell this question meets not made is made on its own thread. */
    private long makeUntil;
    /** The coarsest level it makes cells of; over that, it goes only where they are made. */
    private int makeTo;

    /**
     * Begins a question at {@code level} of the hierarchy {@code source} keeps, for {@code agent} whose filter allows
     * {@code allowed}; a cell it meets not made, of {@code makeTo} or finer, is made on the spot until {@code makeUntil}
     * ({@link System#nanoTime}), asked for after ({@link NavRegionHierarchy#obtain}) — one coarser is waiting.
     */
    public void begin(NavSectionSource source, int level, NavAgent agent, long allowed, long makeUntil, int makeTo) {
        begin(source, level, agent, allowed, makeUntil, makeTo, source.links());
    }

    /**
     * {@link #begin(NavSectionSource, int, NavAgent, long, long, int)} over {@code links} — the set the asking search
     * began with, not one made since (review M2): a link it crosses the graph must have.
     */
    public void begin(
            NavSectionSource source,
            int level,
            NavAgent agent,
            long allowed,
            long makeUntil,
            int makeTo,
            NavLinkSet links) {
        this.source = source;
        this.hierarchy = source.hierarchy();
        this.level = level;
        this.makeUntil = makeUntil;
        this.makeTo = makeTo;
        beginQuestion(agent, allowed);
        this.links = links;
        ends.begin(links);
        stepsFrom.clear();
        stepsTo.clear();
        int size = links.size() * 2;
        if (carriedGroup.length < size) {
            carriedGroup = new int[size];
            carried = new NavRegionCell[size];
        } else {
            Arrays.fill(carried, 0, size, null);
        }
        Arrays.fill(carriedGroup, 0, size, NavRegionSearch.Ends.UNRESOLVED);
    }

    // ---- links: each end landed on a section's cell, then carried up to its group at this level ----

    private final NavRegionSearch.Ends ends = new NavRegionSearch.Ends();
    private final NavLinkSet.Sections landOn = (sx, sy, sz) -> source.section(sx, sy, sz);
    private NavRegionCell[] carried = new NavRegionCell[0];
    private int[] carriedGroup = new int[0];

    @Override
    void farOf(NavRegionCell cell, int group, boolean forwards) {
        for (int e : stepsUnder(cell, forwards)) {
            int here = carry(e, forwards);
            if (here == NavRegionSearch.Ends.UNKNOWN || here == NOT_CARRIED) {
                tell(here);
                continue;
            }
            NavRegionCell up = carried[e * 2 + (forwards ? 0 : 1)];
            if (here >= 0 && up != cell && up.key() == cell.key()) {
                // carried up through a cell made again since the question read this one: its groups are another's
                farPending = true;
                continue;
            }
            if (here < 0 || up != cell || here != group) {
                continue;
            }
            int there = carry(e, !forwards);
            if (there >= 0) {
                farOut(carried[e * 2 + (forwards ? 1 : 0)], there, e);
            } else {
                tell(there);
            }
        }
    }

    /** An end {@link #carry} could not carry up: ground nobody built, or built ground under no cell of this level made of it. */
    private void tell(int why) {
        if (why == NavRegionSearch.Ends.UNKNOWN) {
            farUnknown = true;
        } else if (why == NOT_CARRIED) {
            farPending = true;
        }
    }

    /** {@link #carry}: the end's section is built, and under no cell of this level made of that very section. */
    private static final int NOT_CARRIED = -4;

    /** Per question, by cell key: the steps whose end it leaves from may land under the cell, and those coming to it. */
    private final Long2ObjectOpenHashMap<int[]> stepsFrom = new Long2ObjectOpenHashMap<>();

    private final Long2ObjectOpenHashMap<int[]> stepsTo = new Long2ObjectOpenHashMap<>();

    /**
     * The steps whose end it leaves from ({@code from}) or comes to may land under {@code cell} — their whole window, as
     * the link set indexes it (review H1: an end projected far down lands sections from its point) — worked out once a
     * question.
     */
    private int[] stepsUnder(NavRegionCell cell, boolean from) {
        var cache = from ? stepsFrom : stepsTo;
        int[] steps = cache.get(cell.key());
        if (steps != null) {
            return steps;
        }
        int shift = NavRegionHierarchy.TOP - level;
        long top = NavSection.key(cell.x() >> shift, cell.y() >> shift, cell.z() >> shift);
        int[] under = from ? links.fromUnder(top) : links.toUnder(top);
        int down = level - 1;
        int sx0 = cell.x() << down;
        int sy0 = cell.y() << down;
        int sz0 = cell.z() << down;
        int side = (1 << down) - 1;
        IntArrayList kept = new IntArrayList();
        for (int e : under) {
            if (links.mayLandIn(e, from, sx0, sy0, sz0, sx0 + side, sy0 + side, sz0 + side)) {
                kept.add(e);
            }
        }
        steps = kept.toIntArray();
        cache.put(cell.key(), steps);
        return steps;
    }

    /**
     * The group at this level that the end of step {@code e} it leaves from, or comes to, lands in — its cell in
     * {@link #carried}; {@link NavRegionSearch.Ends#UNKNOWN} on ground not built, {@link #NOT_CARRIED} on a section not
     * under cells of this level made of it.
     */
    private int carry(int e, boolean from) {
        int at = e * 2 + (from ? 0 : 1);
        if (carriedGroup[at] == NavRegionSearch.Ends.UNRESOLVED) {
            int cell = ends.land(links, e, from, landOn);
            if (cell < 0) {
                carriedGroup[at] = cell;
            } else {
                NavSection section = ends.section(e, from);
                NavRegionCell up = up(section, section.regions().region(cell));
                carriedGroup[at] = up == null ? NOT_CARRIED : mapped;
                carried[at] = up;
            }
        }
        return carriedGroup[at];
    }

    /** The cell of {@code k}, made on the spot if this question makes that level's ({@link #begin}). */
    @Nullable
    private NavRegionCell cellOf(int k, int x, int y, int z) {
        return k > makeTo ? hierarchy.glance(k, x, y, z) : hierarchy.obtain(k, x, y, z, source, scratch, makeUntil);
    }

    /**
     * <b>The coarsest level {@code section}'s regions can be carried up to</b>: through a cell at every level between that
     * is up to date and made of the very unit below it — and, with {@code complete}, has all of its children: a search
     * at a level whose cells are missing some can show nothing out of reach near them. 1 when not even the second.
     */
    public static int levelOf(NavRegionHierarchy hierarchy, NavSection section, boolean complete) {
        return levelOf(hierarchy, section, complete, NavRegionHierarchy.TOP, null, null, Long.MIN_VALUE);
    }

    /**
     * {@link #levelOf(NavRegionHierarchy, NavSection, boolean)}, a cell not made up to {@code makeTo} made on the spot
     * from {@code source} with {@code scratch} until {@code makeUntil} ({@link NavRegionHierarchy#obtain}) — or, with no
     * source, asked for; one over {@code makeTo} gone by only if it is made.
     */
    public static int levelOf(
            NavRegionHierarchy hierarchy,
            NavSection section,
            boolean complete,
            int makeTo,
            @Nullable NavSectionSource source,
            @Nullable NavRegionHierarchy.Scratch scratch,
            long makeUntil) {
        Object below = section;
        int x = section.x();
        int y = section.y();
        int z = section.z();
        int reached = 1;
        for (int k = 2; k <= NavRegionHierarchy.TOP; k++) {
            int index = NavRegionCell.child(x, y, z);
            x >>= 1;
            y >>= 1;
            z >>= 1;
            NavRegionCell cell = k > makeTo
                    ? hierarchy.peek(k, x, y, z)
                    : source == null
                            ? hierarchy.cell(k, x, y, z)
                            : hierarchy.obtain(k, x, y, z, source, scratch, makeUntil);
            if (cell == null
                    || cell == NavRegionCell.PENDING
                    || cell.child(index) != below
                    || complete && !cell.isComplete()) {
                break;
            }
            reached = k;
            below = cell;
        }
        return reached;
    }

    /**
     * <b>Each region of {@code section}, carried up to its group at {@code level}</b>, by region number — and the stamp of
     * the cell at that level in {@code stamp[0]}; null when the section is not under cells of that level made of it.
     */
    @Nullable
    public static int[] groupsOf(NavRegionHierarchy hierarchy, NavSection section, int level, long[] stamp) {
        int count = section.regions().count();
        int[] groups = new int[count];
        for (int r = 0; r < count; r++) {
            groups[r] = r;
        }
        Object below = section;
        int x = section.x();
        int y = section.y();
        int z = section.z();
        NavRegionCell cell = null;
        for (int k = 2; k <= level; k++) {
            int index = NavRegionCell.child(x, y, z);
            x >>= 1;
            y >>= 1;
            z >>= 1;
            // ⚠️ asked for, as a search asks: the levels are made where something asks, and a view of a level that only
            // read what was made showed nothing (uitest es_nav_debug) — kept while it is looked at, let go of after
            cell = hierarchy.cell(k, x, y, z);
            if (cell == null || cell.child(index) != below) {
                return null;
            }
            for (int r = 0; r < count; r++) {
                groups[r] = cell.up(index, groups[r]);
            }
            below = cell;
        }
        stamp[0] = cell == null ? section.version() : cell.stamp();
        return groups;
    }

    /**
     * Where the body is: cell {@code cell} of {@code section}, and its point. False when it cannot be carried up — or
     * the cell it is carried up to is not the one this question read under that key already.
     */
    public boolean from(NavSection section, int cell, double x, double y, double z) {
        NavRegionCell up = up(section, section.regions().region(cell));
        return up != null && fromRegion(up, mapped, x, y, z);
    }

    /** One cell the search would take as there. False as {@link #from} is. */
    public boolean goal(NavSection section, int cell) {
        NavRegionCell up = up(section, section.regions().region(cell));
        return up != null && goalRegion(up, mapped);
    }

    @Override
    public boolean sealedIn(NavSection section, int cell) {
        NavRegionCell up = up(section, section.regions().region(cell));
        return up != null && reachedBackward(up, mapped);
    }

    @Override
    public boolean reachedIn(NavSection section, int cell) {
        NavRegionCell up = up(section, section.regions().region(cell));
        // not carried up to a cell any more — made again in between: maybe the body's (reachedIn)
        return up == null || reachedForward(up, mapped);
    }

    /** The cell at this question's level over region {@code region} of {@code section}, its group in {@link #mapped}. */
    @Nullable
    private NavRegionCell up(NavSection section, int region) {
        Object below = section;
        int group = region;
        int x = section.x();
        int y = section.y();
        int z = section.z();
        NavRegionCell cell = null;
        for (int k = 2; k <= level; k++) {
            int index = NavRegionCell.child(x, y, z);
            x >>= 1;
            y >>= 1;
            z >>= 1;
            cell = cellOf(k, x, y, z);
            if (cell == null || cell == NavRegionCell.PENDING || cell.child(index) != below) {
                return null;
            }
            group = cell.up(index, group);
            if (group < 0) {
                return null;
            }
            below = cell;
        }
        mapped = group;
        return cell;
    }

    @Override
    void release() {
        source = null;
        hierarchy = null;
        links = NavLinkSet.EMPTY;
        ends.clear();
        Arrays.fill(carried, null);
        stepsFrom.clear();
        stepsTo.clear();
    }

    @Override
    long keyOf(NavRegionCell cell) {
        return cell.key();
    }

    @Nullable
    @Override
    NavRegionCell neighbour(NavRegionCell cell, int d) {
        int x = cell.x() + NavRegions.dx(d);
        int y = cell.y() + NavRegions.dy(d);
        int z = cell.z() + NavRegions.dz(d);
        // ⚠️ up to date — made now if need be — waiting to be made, or nothing: from one reading (review round 2)
        NavRegionCell there = cellOf(level, x, y, z);
        if (there == null && NavRegionCell.outsideWorld(source, level, y)) {
            // above the world or below it: nothing there, and known to be so, as a section there is
            return NavRegionCell.empty(level, x, y, z);
        }
        return there;
    }

    @Override
    boolean isPending(NavRegionCell cell) {
        return cell == NavRegionCell.PENDING;
    }

    @Override
    int countOf(NavRegionCell cell) {
        return cell.count();
    }

    @Override
    NavRegionLinks outOf(NavRegionCell cell) {
        return cell.out();
    }

    @Override
    NavRegionLinks inOf(NavRegionCell cell) {
        return cell.in();
    }

    @Override
    int reachOf(NavRegionCell cell, int group) {
        return cell.reach(group);
    }

    @Override
    boolean nearUnknown(NavRegionCell cell, int group, NavRegionCell other) {
        return other.nearUnknown(
                cell.minX(group),
                cell.maxX(group),
                cell.minFloor(group),
                cell.maxFloor(group),
                cell.minZ(group),
                cell.maxZ(group));
    }

    @Override
    NavSideLinks linksOf(NavRegionCell cell, NavRegionCell neighbour, int d) {
        return NavRegionHierarchy.between(cell, neighbour, d, scratch);
    }

    @Override
    double distanceOf(NavRegionCell cell, int group, double x, double y, double z) {
        return distance(
                cell.minX(group),
                cell.maxX(group) + 1,
                cell.minFloor(group) / 16.0,
                cell.maxFloor(group) / 16.0,
                cell.minZ(group),
                cell.maxZ(group) + 1,
                x,
                y,
                z);
    }

    @Override
    void portalOf(NavRegionCell cell, int group, int portal, double[] into) {
        int shift = cell.level() + 3;
        into[0] = ((long) cell.x() << shift) + NavRegionLinks.portalX(portal) + 0.5;
        into[1] = ((long) cell.y() << shift) + NavRegionLinks.portalFloor(portal) / 16.0;
        into[2] = ((long) cell.z() << shift) + NavRegionLinks.portalZ(portal) + 0.5;
    }
}
