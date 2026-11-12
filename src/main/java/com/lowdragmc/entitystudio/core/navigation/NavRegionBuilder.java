package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * <b>Groups a section's cells into regions</b> and works out the edges between them — the first level of the region
 * graph (doc 50 §5.12). Reads the section's own cells only. One per thread, as {@link NavSectionBuilder} is: it keeps
 * its scratch between sections.
 *
 * <h2>What is grouped</h2>
 *
 * <p>Cells next to each other along an axis that a body walks between both ways the same: plain ground both — a
 * floor, no water deep enough to swim, no door, gate, ladder or scaffolding, nothing hanging over the floor — of the
 * same area and the same band of headroom, level within half a block or up a stair's front within it, or with two
 * blocks of room over the rise, a block ({@link #GROUPED_RISE}). The surface of deep water is grouped the same way with
 * the surface next to it, the bottom with the bottom; a rung over nothing with the rungs over nothing beside, over and
 * under it — a ladder, a wall of vines, which only a body that climbs is ever in. Everything else is a region of its
 * own: a doorway, a gate, a rung on a floor, a cell with something over its floor — what one body crosses and another
 * does not, kept apart so an edge can say which.
 *
 * <h2>Grouped for the default body</h2>
 *
 * <p>Half a block is as much as anybody steps; a block is not. Grouped only within half a block, every one-block
 * terrace of natural ground was a region of its own — two in three regions one cell, and the edges between them most of
 * what navigation held (doc 50 §5.16). So regions are grouped for a body that jumps and drops a block and fits under
 * two ({@link #groupedFor}), the default body and anything like it: in the top band of headroom, two blocks and more,
 * cells are joined only where such a body has the room to go between them, and across a block where it does. To any
 * other body a region joins cells it may not go between. The regions still show what is out of its reach — grouping
 * only ever shows more within reach — but a way through them is no way for it, and it is given none.
 *
 * <p>And a region is a quarter of its section at most, 8 by 8 columns. Grouped as wide as the section, a region of
 * open hills is as crooked as they are, and a corridor through such regions and the ones round them took in most of
 * the ground: a long way within it ran out of nodes where one through smaller regions did not — for the reason
 * Detour's polygons are convex (doc 50 §5.16).
 */
public final class NavRegionBuilder {

    /** What the half-block rise a region is grouped across is: as much as anybody steps. */
    static final int BASE_STEP = 8;
    /**
     * The rise ground with room enough is grouped across, sixteenths: a block — and no more, though the default body
     * jumps a little over it ({@link NavAgent#HUMANOID}): a body made to jump a little less would be given no corridor.
     */
    static final int GROUPED_RISE = 16;
    /** The room it takes over the rise, sixteenths: two blocks, the top band of headroom ({@link #band}). */
    static final int GROUPED_HEIGHT = 32;

    private static final long JUMP = 1L << NavAreas.JUMP.index();
    private static final long DROP = 1L << NavAreas.DROP.index();

    private static final int SINGLE = 0;
    private static final int GROUND = 1;
    private static final int SURFACE = 2;
    private static final int BOTTOM = 3;
    /** A rung over nothing — a ladder's, a vine's, a hatch's: only a body that climbs is ever in one. */
    private static final int RUNG = 4;

    private static final char UNGROUPED = Character.MAX_VALUE;

    /**
     * Per pair of column positions: which of the 27 sections round a section a cell there can step into or be stepped
     * to from — every section above and below, and across only from an edge column.
     */
    private static final int[] REACH = new int[9];

    static {
        for (int xEdge = 0; xEdge < 3; xEdge++) {
            for (int zEdge = 0; zEdge < 3; zEdge++) {
                int mask = 0;
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx != 0 && (xEdge == 0 || (xEdge == 1) != (dx < 0))) {
                        continue;
                    }
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dz != 0 && (zEdge == 0 || (zEdge == 1) != (dz < 0))) {
                            continue;
                        }
                        for (int dy = -1; dy <= 1; dy++) {
                            int direction = NavRegions.direction(dx, dy, dz);
                            if (direction != NavRegions.SELF) {
                                mask |= 1 << direction;
                            }
                        }
                    }
                }
                REACH[xEdge * 3 + zEdge] = mask;
            }
        }
    }

    private final NavRegionMoves moves = new NavRegionMoves();
    private final NavRegionLinks.Builder links = new NavRegionLinks.Builder();
    private int[] stack = new int[256];
    private int[] bounds = new int[64];
    private char[] first = new char[64];
    private int[] reach = new int[64];

    /** <b>The regions of {@code section}</b>, a section with every cell built. */
    public NavRegions build(NavSection section) {
        int cells = section.size();
        if (cells == 0) {
            return NavRegions.EMPTY;
        }
        char[] regionOf = new char[cells];
        Arrays.fill(regionOf, UNGROUPED);
        int count = 0;
        for (int i = 0; i < cells; i++) {
            if (regionOf[i] == UNGROUPED) {
                group(section, regionOf, i, count++);
            }
        }
        char[] region = regionOf;
        links.clear();
        moves.enumerate(
                section,
                section,
                region,
                (from, to, need, all, any) -> links.add(
                        region[from], region[to], need, all, any, NavRegionLinks.leaving(section.cell(from))));
        NavRegionLinks out = links.build(count, true);
        NavRegionLinks in = links.build(count, false);
        return new NavRegions(
                regionOf,
                count,
                Arrays.copyOf(bounds, count),
                Arrays.copyOf(first, count),
                Arrays.copyOf(reach, count),
                out,
                in);
    }

    /** Floods region {@code id} from cell {@code seed}. */
    private void group(NavSection section, char[] regionOf, int seed, int id) {
        if (id == bounds.length) {
            int grown = id * 2;
            bounds = Arrays.copyOf(bounds, grown);
            first = Arrays.copyOf(first, grown);
            reach = Arrays.copyOf(reach, grown);
        }
        long seedCell = section.cell(seed);
        int kind = kind(section, seed, seedCell);
        int quarterX = NavCell.x(seedCell) & ~7;
        int quarterZ = NavCell.z(seedCell) & ~7;
        int minX = 15;
        int maxX = 0;
        int minZ = 15;
        int maxZ = 0;
        int minFloor = 255;
        int maxFloor = 0;
        int mask = 0;
        regionOf[seed] = (char) id;
        int top = 0;
        stack[top++] = seed;
        while (top > 0) {
            int i = stack[--top];
            long cell = section.cell(i);
            int x = NavCell.x(cell);
            int z = NavCell.z(cell);
            int floor = NavCell.sectionFloor(cell);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            minFloor = Math.min(minFloor, floor);
            maxFloor = Math.max(maxFloor, floor);
            mask |= REACH[(x == 0 ? 1 : x == 15 ? 2 : 0) * 3 + (z == 0 ? 1 : z == 15 ? 2 : 0)];
            if (kind == SINGLE) {
                continue;
            }
            for (int side = 0; side < 4; side++) {
                int nx = x + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                // within the seed's quarter, which is within the section
                if ((nx & ~7) != quarterX || (nz & ~7) != quarterZ) {
                    continue;
                }
                int end = section.columnEnd(nx, nz);
                for (int j = section.columnStart(nx, nz); j < end; j++) {
                    if (regionOf[j] != UNGROUPED || !joined(section, i, cell, kind, j, side)) {
                        continue;
                    }
                    regionOf[j] = (char) id;
                    if (top == stack.length) {
                        stack = Arrays.copyOf(stack, top * 2);
                    }
                    stack[top++] = j;
                }
            }
            if (kind != RUNG) {
                continue;
            }
            // and a rung over nothing the rungs over nothing straight over and under it: one ladder, one vine
            int y = NavCell.y(cell);
            for (int j = section.columnStart(x, z), end = section.columnEnd(x, z); j < end; j++) {
                long other = section.cell(j);
                if (regionOf[j] == UNGROUPED
                        && Math.abs(NavCell.y(other) - y) == 1
                        && kind(section, j, other) == RUNG
                        && NavCell.area(other) == NavCell.area(cell)
                        && band(NavCell.headroom(other)) == band(NavCell.headroom(cell))) {
                    regionOf[j] = (char) id;
                    if (top == stack.length) {
                        stack = Arrays.copyOf(stack, top * 2);
                    }
                    stack[top++] = j;
                }
            }
        }
        bounds[id] = NavRegions.bounds(minX, maxX, minZ, maxZ, minFloor, maxFloor);
        first[id] = (char) seed;
        reach[id] = mask;
    }

    /**
     * <b>Why neighbouring cells of {@code section} are in different regions</b> — the navigation bench's account (doc 50
     * §5.16): for every pair of cells a column apart along an axis, floors within a block and a half, in two regions,
     * the first rule of {@link #joined} that keeps them apart — [0] kind, [1] area, [2] headroom band, [3] rise past half
     * a block (and no stair's front), [4] rise within half a block yet apart (joined through nothing else); [5] pairs
     * joined. And the regions' sizes: [6] one cell, [7] two to four, [8] five to sixteen, [9] more; and what the cell of
     * a region of one is: [10] something hanging over its floor, [11] a door or gate, [12] a rung or scaffolding,
     * [13] no floor otherwise, [14] deep water, [15] ground with less room than {@link #GROUPED_HEIGHT}, [16] ground
     * with as much.
     */
    public static void splitReasons(NavSection section, long[] counts) {
        NavRegions regions = section.regions();
        int cells = section.size();
        for (int i = 0; i < cells; i++) {
            long cell = section.cell(i);
            int x = NavCell.x(cell);
            int z = NavCell.z(cell);
            int floor = NavCell.sectionFloor(cell);
            for (int side = 0; side < 4; side += 2) {
                int nx = x + (side == 0 ? 1 : 0);
                int nz = z + (side == 2 ? 1 : 0);
                if (nx > 15 || nz > 15) {
                    continue;
                }
                for (int j = section.columnStart(nx, nz), end = section.columnEnd(nx, nz); j < end; j++) {
                    long other = section.cell(j);
                    if (Math.abs(NavCell.sectionFloor(other) - floor) > 24) {
                        continue;
                    }
                    if (regions.region(i) == regions.region(j)) {
                        counts[5]++;
                    } else if (kind(section, i, cell) != kind(section, j, other)) {
                        counts[0]++;
                    } else if (NavCell.area(other) != NavCell.area(cell)) {
                        counts[1]++;
                    } else if (band(NavCell.headroom(other)) != band(NavCell.headroom(cell))) {
                        counts[2]++;
                    } else if (!joined(section, i, cell, kind(section, i, cell), j, side)) {
                        counts[3]++;
                    } else {
                        counts[4]++;
                    }
                }
            }
        }
        int[] size = new int[regions.count()];
        for (int i = 0; i < cells; i++) {
            size[regions.region(i)]++;
        }
        for (int s : size) {
            counts[s == 1 ? 6 : s <= 4 ? 7 : s <= 16 ? 8 : 9]++;
        }
        for (int i = 0; i < cells; i++) {
            if (size[regions.region(i)] != 1) {
                continue;
            }
            long cell = section.cell(i);
            counts[
                    section.hazard(i) != 0
                            ? 10
                            : NavCell.has(cell, NavCell.DOOR | NavCell.GATE)
                                    ? 11
                                    : NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD)
                                            ? 12
                                            : NavCell.has(cell, NavCell.SWIM)
                                                    ? 14
                                                    : NavCell.has(cell, NavCell.NO_FLOOR)
                                                            ? 13
                                                            : NavCell.headroom(cell) < GROUPED_HEIGHT ? 15 : 16]++;
        }
    }

    /** Land: what the coarser levels join by the default body's legs ({@link #nature}). */
    static final int LAND = 0;
    /** Deep water: joined only with deep water, swum both ways. */
    static final int WATER = 1;
    /** Rungs over nothing: joined only with rungs, climbed both ways. */
    static final int RUNGS = 2;

    /** What a region whose cells are like {@code cell} is to the coarser levels, which join only their like. */
    static int nature(long cell) {
        if (NavCell.has(cell, NavCell.SWIM)) {
            return WATER;
        }
        return NavCell.has(cell, NavCell.CLIMB)
                        && NavCell.has(cell, NavCell.NO_FLOOR)
                        && !NavCell.has(cell, NavCell.SCAFFOLD)
                ? RUNGS
                : LAND;
    }

    /** What kind of place cell {@code i} is, as far as grouping goes. */
    private static int kind(NavSection section, int i, long cell) {
        if (section.hazard(i) != 0) {
            return SINGLE;
        }
        if (NavCell.has(cell, NavCell.CLIMB)
                && NavCell.has(cell, NavCell.NO_FLOOR)
                && !NavCell.has(cell, NavCell.SWIM | NavCell.DOOR | NavCell.GATE | NavCell.SCAFFOLD)) {
            return RUNG;
        }
        if (NavCell.has(cell, NavCell.DOOR | NavCell.GATE | NavCell.CLIMB | NavCell.SCAFFOLD)) {
            return SINGLE;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR)) {
            return NavCell.has(cell, NavCell.SWIM) ? SURFACE : SINGLE;
        }
        return NavCell.has(cell, NavCell.SWIM) ? BOTTOM : GROUND;
    }

    /**
     * <b>Whether {@code agent}, let onto {@code allowed} (a bit per area number), takes every step within a region</b>:
     * up and down {@link #GROUPED_RISE}, jumped or stepped up and dropped or stepped down, and fits in
     * {@link #GROUPED_HEIGHT} — so that a way through the regions is one for it. Half a block is taken as walked by every
     * body, as it ever was; and below the top band of headroom, where such a body hardly stands, cells are grouped as they
     * ever were.
     */
    public static boolean groupedFor(NavAgent agent, long allowed) {
        boolean up = agent.step16() >= GROUPED_RISE || agent.jump16() >= GROUPED_RISE && (allowed & JUMP) != 0L;
        boolean down = agent.step16() >= GROUPED_RISE || agent.drop16() >= GROUPED_RISE && (allowed & DROP) != 0L;
        return up && down && agent.height16() <= GROUPED_HEIGHT;
    }

    /** The band of headroom a cell is in: half a block, a block, a block and a half, or two and more. */
    static int band(int headroom) {
        return headroom < 16 ? 0 : headroom < 24 ? 1 : headroom < GROUPED_HEIGHT ? 2 : 3;
    }

    /**
     * Whether cell {@code j}, one column over on {@code side} (0 +x, 1 −x, 2 +z, 3 −z) from cell {@code i} of kind
     * {@code kind}, is in the same region: the same kind, area and band of headroom, and walked (or swum) between both
     * ways within {@link #BASE_STEP} — up a stair's front counts, the way {@code NavPathfinder.stairWalked} measures it —
     * or, ground, within {@link #GROUPED_RISE}. In the top band only with room for {@link #GROUPED_HEIGHT} over the rise.
     */
    private static boolean joined(NavSection section, int i, long cell, int kind, int j, int side) {
        long other = section.cell(j);
        if (kind(section, j, other) != kind
                || NavCell.area(other) != NavCell.area(cell)
                || band(NavCell.headroom(other)) != band(NavCell.headroom(cell))) {
            return false;
        }
        int floor = NavCell.sectionFloor(cell);
        int floorOther = NavCell.sectionFloor(other);
        int rise = Math.abs(floorOther - floor);
        boolean otherHigher = floorOther > floor;
        boolean top = band(NavCell.headroom(cell)) == band(GROUPED_HEIGHT);
        // ⚠️ a body two blocks tall goes up or down only with room for it over the higher floor, in the lower cell
        // (NavPathfinder.walkInto, jumpOnto) — half a block too: two blocks of room beside a slab are no way onto it
        // for the default body itself (review)
        if (top && NavCell.headroom(otherHigher ? cell : other) - rise < GROUPED_HEIGHT) {
            return false;
        }
        if (rise <= BASE_STEP) {
            return true;
        }
        if (kind != GROUND) {
            return false;
        }
        if (top && rise <= GROUPED_RISE) {
            return true;
        }
        if (rise > 16 + BASE_STEP) {
            return false;
        }
        // up a stair's front onto the higher one, and down it backwards — the same side of the higher one either way
        long upper = otherHigher ? other : cell;
        int profile = NavCell.profile(upper);
        NavEntryProfiles profiles = section.profiles();
        // ⚠️ a profile past the table is a section copied as the block table was being replaced — never published
        // (its generation is gone), and grouped as if flat rather than thrown on
        if (profile == 0 || profile >= profiles.size()) {
            return false;
        }
        // the side of the upper cell facing the lower one: walking onto it from there comes in through that side
        int towards = otherHigher ? side : side ^ 1;
        int entered = towards == 0
                ? NavEntryProfiles.WEST
                : towards == 1 ? NavEntryProfiles.EAST : towards == 2 ? NavEntryProfiles.NORTH : NavEntryProfiles.SOUTH;
        return Math.max(rise - profiles.entryLow(profile, entered), profiles.maxInnerRise(profile, entered))
                <= BASE_STEP;
    }
}
