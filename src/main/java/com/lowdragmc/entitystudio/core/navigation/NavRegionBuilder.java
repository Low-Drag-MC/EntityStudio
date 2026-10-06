package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * <b>Groups a section's cells into regions</b> and works out the edges between them — the first level of the region
 * graph (doc 50 §5.12). Reads the section's own cells only. One per thread, as {@link NavSectionBuilder} is: it keeps
 * its scratch between sections.
 *
 * <h2>What is grouped</h2>
 *
 * <p>Cells next to each other along an axis that every body walks between both ways the same: plain ground both — a
 * floor, no water deep enough to swim, no door, gate, ladder or scaffolding, nothing hanging over the floor — of the
 * same area and the same band of headroom, level within half a block or up a stair's front within it. The surface of
 * deep water is grouped the same way with the surface next to it, the bottom with the bottom. Everything else is a
 * region of its own: a doorway, a gate, a rung, a cell with something over its floor — what one body crosses and
 * another does not, kept apart so an edge can say which.
 */
public final class NavRegionBuilder {

    /** What the half-block rise a region is grouped across is: as much as anybody steps. */
    static final int BASE_STEP = 8;

    private static final int SINGLE = 0;
    private static final int GROUND = 1;
    private static final int SURFACE = 2;
    private static final int BOTTOM = 3;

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
    private int[] size = new int[64];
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
        moves.enumerate(section, section, region, (from, to, need, all, any) ->
                links.add(region[from], region[to], need, all, any, NavRegionLinks.leaving(section.cell(from))));
        NavRegionLinks out = links.build(count, true);
        NavRegionLinks in = links.build(count, false);
        return new NavRegions(regionOf, count, Arrays.copyOf(bounds, count), Arrays.copyOf(size, count),
                Arrays.copyOf(first, count), Arrays.copyOf(reach, count), out, in);
    }

    /** Floods region {@code id} from cell {@code seed}. */
    private void group(NavSection section, char[] regionOf, int seed, int id) {
        if (id == bounds.length) {
            int grown = id * 2;
            bounds = Arrays.copyOf(bounds, grown);
            size = Arrays.copyOf(size, grown);
            first = Arrays.copyOf(first, grown);
            reach = Arrays.copyOf(reach, grown);
        }
        long seedCell = section.cell(seed);
        int kind = kind(section, seed, seedCell);
        int minX = 15;
        int maxX = 0;
        int minZ = 15;
        int maxZ = 0;
        int minFloor = 255;
        int maxFloor = 0;
        int mask = 0;
        int count = 0;
        regionOf[seed] = (char) id;
        int top = 0;
        stack[top++] = seed;
        while (top > 0) {
            int i = stack[--top];
            long cell = section.cell(i);
            int x = NavCell.x(cell);
            int z = NavCell.z(cell);
            int floor = NavCell.y(cell) * 16 + NavCell.floor(cell);
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            minFloor = Math.min(minFloor, floor);
            maxFloor = Math.max(maxFloor, floor);
            mask |= REACH[(x == 0 ? 1 : x == 15 ? 2 : 0) * 3 + (z == 0 ? 1 : z == 15 ? 2 : 0)];
            count++;
            if (kind == SINGLE) {
                continue;
            }
            for (int side = 0; side < 4; side++) {
                int nx = x + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = z + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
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
        }
        bounds[id] = NavRegions.bounds(minX, maxX, minZ, maxZ, minFloor, maxFloor);
        size[id] = count;
        first[id] = (char) seed;
        reach[id] = mask;
    }

    /** What kind of place cell {@code i} is, as far as grouping goes. */
    private static int kind(NavSection section, int i, long cell) {
        if (section.hazard(i) != 0
                || NavCell.has(cell, NavCell.DOOR | NavCell.GATE | NavCell.CLIMB | NavCell.SCAFFOLD)) {
            return SINGLE;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR)) {
            return NavCell.has(cell, NavCell.SWIM) ? SURFACE : SINGLE;
        }
        return NavCell.has(cell, NavCell.SWIM) ? BOTTOM : GROUND;
    }

    /** The band of headroom a cell is in: half a block, a block, a block and a half, two, three or more. */
    static int band(int headroom) {
        return headroom < 16 ? 0 : headroom < 24 ? 1 : headroom < 32 ? 2 : headroom < 48 ? 3 : 4;
    }

    /**
     * Whether cell {@code j}, one column over on {@code side} (0 +x, 1 −x, 2 +z, 3 −z) from cell {@code i} of kind
     * {@code kind}, is in the same region: the same kind, area and band of headroom, and walked (or swum) between both
     * ways within {@link #BASE_STEP} — up a stair's front counts, the way {@code NavPathfinder.stairWalked} measures it.
     */
    private static boolean joined(NavSection section, int i, long cell, int kind, int j, int side) {
        long other = section.cell(j);
        if (kind(section, j, other) != kind || NavCell.area(other) != NavCell.area(cell)
                || band(NavCell.headroom(other)) != band(NavCell.headroom(cell))) {
            return false;
        }
        int floor = NavCell.y(cell) * 16 + NavCell.floor(cell);
        int floorOther = NavCell.y(other) * 16 + NavCell.floor(other);
        int rise = Math.abs(floorOther - floor);
        if (rise <= BASE_STEP) {
            return true;
        }
        if (kind != GROUND || rise > 16 + BASE_STEP) {
            return false;
        }
        // up a stair's front onto the higher one, and down it backwards — the same side of the higher one either way
        boolean otherHigher = floorOther > floor;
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
        int entered = towards == 0 ? NavEntryProfiles.WEST : towards == 1 ? NavEntryProfiles.EAST
                : towards == 2 ? NavEntryProfiles.NORTH : NavEntryProfiles.SOUTH;
        return Math.max(rise - profiles.entryLow(profile, entered), profiles.maxInnerRise(profile, entered))
                <= BASE_STEP;
    }
}
