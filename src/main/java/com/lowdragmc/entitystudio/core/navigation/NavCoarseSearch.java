package com.lowdragmc.entitystudio.core.navigation;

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
        this.source = source;
        this.hierarchy = source.hierarchy();
        this.level = level;
        this.makeUntil = makeUntil;
        this.makeTo = makeTo;
        beginQuestion(agent, allowed);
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
    public static int levelOf(NavRegionHierarchy hierarchy, NavSection section, boolean complete, int makeTo,
                              @Nullable NavSectionSource source, @Nullable NavRegionHierarchy.Scratch scratch,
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
            NavRegionCell cell = k > makeTo ? hierarchy.peek(k, x, y, z) : source == null ? hierarchy.cell(k, x, y, z)
                    : hierarchy.obtain(k, x, y, z, source, scratch, makeUntil);
            if (cell == null || cell == NavRegionCell.PENDING || cell.child(index) != below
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
        return other.nearUnknown(cell.minX(group), cell.maxX(group), cell.minFloor(group), cell.maxFloor(group),
                cell.minZ(group), cell.maxZ(group));
    }

    @Override
    NavSideLinks linksOf(NavRegionCell cell, NavRegionCell neighbour, int d) {
        return NavRegionHierarchy.between(cell, neighbour, d, scratch);
    }

    @Override
    double distanceOf(NavRegionCell cell, int group, double x, double y, double z) {
        return distance(cell.minX(group), cell.maxX(group) + 1, cell.minFloor(group) / 16.0,
                cell.maxFloor(group) / 16.0, cell.minZ(group), cell.maxZ(group) + 1, x, y, z);
    }

    @Override
    void portalOf(NavRegionCell cell, int group, int portal, double[] into) {
        int shift = cell.level() + 3;
        into[0] = ((long) cell.x() << shift) + NavRegionLinks.portalX(portal) + 0.5;
        into[1] = ((long) cell.y() << shift) + NavRegionLinks.portalFloor(portal) / 16.0;
        into[2] = ((long) cell.z() << shift) + NavRegionLinks.portalZ(portal) + 0.5;
    }
}
