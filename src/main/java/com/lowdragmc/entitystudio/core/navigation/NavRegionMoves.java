package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Every step a body could take between two cells, and what each way of taking it certainly needs</b> — the
 * region graph's edges (doc 50 §5.12). Pure, and stateless between calls.
 *
 * <p>⚠️ The region graph says a goal cannot be reached only when no edge leads to it, so this has to cover every step
 * {@link NavPathfinder} takes — walked, climbed up a stair, jumped, climbed over from a ladder, climbed out of water,
 * walked or fallen down, swum, waded along the bottom, through a door opened or open, up or down a ladder — for every
 * body a block wide that {@link NavRegionSearch#eligible} lets in, whatever its filter. It is looser on purpose:
 * where the search takes one cell of a column (the highest within a step, the first within a jump), this takes every
 * cell of it within the reach any such body has; where a check depends on the body, the label says what the body
 * needs ({@link NavRegionLinks}) rather than deciding. A change to what the search can step to is a change here.
 */
final class NavRegionMoves {

    /** The highest a step rises for a body {@link NavRegionSearch#eligible} lets in — a jump, a climb out of water. */
    static final int UP = 64;
    /**
     * The highest into the surface of deep water: a swimmer that walks into water too deep for its head comes up at
     * its top ({@code NavPathfinder.surfaceAbove}) — a step up to the bottom, and as much water again as a cell holds.
     */
    static final int UP_SURFACE = 96;
    /** The deepest a step goes down for such a body: {@code max(drop, step)}. */
    static final int DOWN = 255;
    /** The highest step such a body walks — the most a diagonal rises or falls. */
    static final int STEP = 32;

    private static final long JUMP = bit(NavAreas.JUMP.index());
    private static final long DROP = bit(NavAreas.DROP.index());
    private static final long CLIMB = bit(NavAreas.CLIMB.index());
    private static final long SWIM = bit(NavAreas.SWIM.index());
    private static final long DOOR = bit(NavAreas.DOOR.index());
    private static final long GATE = bit(NavAreas.GATE.index());
    private static final long DOORWAY = bit(NavAreas.DOORWAY.index());
    private static final long UNDERWATER = bit(NavAreas.UNDERWATER.index());

    /** Where the steps go: cell {@code from} of the first section to cell {@code to} of the second, and the label. */
    @FunctionalInterface
    interface Sink {
        void step(int from, int to, long need, long all, long any);
    }

    private static long bit(int area) {
        return 1L << area;
    }

    /**
     * <b>Every step from a cell of {@code from} to a cell of {@code into}</b> — the same section, or one of the 26
     * round it; the cells, by their index in their section.
     */
    void enumerate(NavSection from, NavSection into, Sink sink) {
        enumerate(from, into, null, sink);
    }

    /**
     * {@link #enumerate(NavSection, NavSection, Sink)} within one section, leaving out steps between cells of the same
     * region by {@code regionOf} — before working out what they need: grouped together, they are no edge.
     */
    void enumerate(NavSection from, NavSection into, @Nullable char[] regionOf, Sink sink) {
        if (from.isEmpty() || into.isEmpty()) {
            return;
        }
        int ox = into.x() - from.x();
        int oz = into.z() - from.z();
        if (Math.abs(ox) > 1 || Math.abs(oz) > 1 || Math.abs(into.y() - from.y()) > 1) {
            return;
        }
        // only the columns a step from the other section's: its edge one, toward a section across
        int fromX = ox > 0 ? 15 : 0;
        int toX = ox < 0 ? 0 : 15;
        int fromZ = oz > 0 ? 15 : 0;
        int toZ = oz < 0 ? 0 : 15;
        for (int lz = fromZ; lz <= toZ; lz++) {
            for (int lx = fromX; lx <= toX; lx++) {
                int fromStart = from.columnStart(lx, lz);
                int fromEnd = from.columnEnd(lx, lz);
                if (fromStart == fromEnd) {
                    continue;
                }
                for (int dz = -1; dz <= 1; dz++) {
                    // the next column, in the other section's own coordinates
                    int tz = lz + dz - (oz << 4);
                    if (tz < 0 || tz > 15) {
                        continue;
                    }
                    for (int dx = -1; dx <= 1; dx++) {
                        int tx = lx + dx - (ox << 4);
                        if (tx < 0 || tx > 15) {
                            continue;
                        }
                        int intoStart = into.columnStart(tx, tz);
                        int intoEnd = into.columnEnd(tx, tz);
                        if (intoStart == intoEnd) {
                            continue;
                        }
                        for (int u = fromStart; u < fromEnd; u++) {
                            long cellU = from.cell(u);
                            int floorU = floor(from, cellU);
                            for (int v = intoStart; v < intoEnd; v++) {
                                if (from == into && (u == v || regionOf != null && regionOf[u] == regionOf[v])) {
                                    continue;
                                }
                                long cellV = into.cell(v);
                                int floorV = floor(into, cellV);
                                int rise = floorV - floorU;
                                if (rise < -DOWN || rise > UP_SURFACE) {
                                    continue;
                                }
                                if (dx == 0 && dz == 0) {
                                    vertical(from, u, cellU, into, v, cellV, sink);
                                } else if (dx == 0 || dz == 0) {
                                    side(from, u, cellU, into, v, cellV, rise, dx, dz, sink);
                                } else {
                                    diagonal(from, u, cellU, into, v, cellV, rise, lx, lz, dx, dz, sink);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Where a cell's floor is, sixteenths, in the level's terms. */
    static int floor(NavSection section, long cell) {
        return ((section.y() << 4) + NavCell.y(cell)) * 16 + NavCell.floor(cell);
    }

    /** Whether a door or gate in {@code cell} is passed going ({@code dx}, {@code dz}): along its axis. */
    private static boolean along(long cell, int dx, int dz) {
        return NavCell.has(cell, NavCell.AXIS_X) ? dz == 0 : dx == 0;
    }

    /** The ground a body lands on in cell {@code i}, as a bit — none when something hangs over the floor there. */
    private static long ground(NavSection section, int i, long cell) {
        // a hazard over the floor is the ground for a body reaching it, and which body that is is the body's height:
        // said nothing of, rather than the wrong one
        return section.hazard(i) == 0 ? bit(NavCell.area(cell)) : 0L;
    }

    /** The area of opening the door or gate in cell {@code i} — an add-on's own, or the built-in one of its kind. */
    private static long opening(NavSection section, int i, long cell) {
        int own = section.opening(i);
        if (own >= 0) {
            return bit(own);
        }
        return NavCell.has(cell, NavCell.GATE) ? GATE : DOOR;
    }

    /**
     * Into the next column along an axis — {@code NavPathfinder.side}: walked, up a stair, jumped, climbed over from a
     * ladder, out of the water, down, fallen, swum, waded, through a door.
     */
    private static void side(
            NavSection fs, int u, long cellU, NavSection ts, int v, long cellV, int rise, int dx, int dz, Sink sink) {
        // leaving: a doorway along its axis only, and only a body narrow enough; a shut gate along its axis
        boolean narrow = false;
        if (NavCell.has(cellU, NavCell.DOOR)) {
            if (!along(cellU, dx, dz)) {
                return;
            }
            narrow = true;
        } else if (NavCell.has(cellU, NavCell.GATE) && !NavCell.has(cellU, NavCell.OPEN) && !along(cellU, dx, dz)) {
            return;
        }
        int roomU = NavCell.headroom(cellU);
        int roomV = NavCell.headroom(cellV);
        long ground = ground(ts, v, cellV);
        boolean wetU = NavCell.has(cellU, NavCell.SWIM);
        if (NavCell.has(cellV, NavCell.SWIM)) {
            if (NavCell.has(cellV, NavCell.NO_FLOOR)) {
                // the surface of deep water: swum into — walked or fallen to, or come up to from under it, as high as
                // the water is deep, so nothing is said of the rise
                sink.step(u, v, NavRegionLinks.need(0, 0, -rise, 0, roomV, narrow), SWIM | ground, 0L);
            } else {
                if (rise > UP) {
                    return;
                }
                // the bottom of deep water: swum at for a body whose head is out, waded along for one that walks it
                sink.step(
                        u,
                        v,
                        NavRegionLinks.need(
                                rise,
                                0,
                                -rise,
                                0,
                                Math.min(roomV - Math.max(0, -rise), rise > 0 ? roomU - rise : 255),
                                narrow),
                        ground,
                        SWIM | UNDERWATER);
            }
            if (rise > 0 && rise <= UP && !wetU) {
                // jumped into: a swimmer at the surface, or one walking the bottom
                sink.step(
                        u,
                        v,
                        NavRegionLinks.need(0, rise, 0, 0, Math.min(roomV, roomU - rise), narrow),
                        JUMP | ground,
                        0L);
            }
            return;
        }
        if (rise > UP) {
            return;
        }
        // into a door or gate: along its axis; a doorway is in a door's block, open or opened on the way
        long doorway = 0L;
        long open = 0L;
        if (NavCell.has(cellV, NavCell.DOOR)) {
            if (!along(cellV, dx, dz)) {
                return;
            }
            narrow = true;
            doorway = DOORWAY;
            if (!NavCell.has(cellV, NavCell.OPEN)) {
                if (!NavCell.has(cellV, NavCell.BY_HAND)) {
                    return;
                }
                open = opening(ts, v, cellV);
            }
        } else if (NavCell.has(cellV, NavCell.GATE) && !NavCell.has(cellV, NavCell.OPEN)) {
            if (!along(cellV, dx, dz) || !NavCell.has(cellV, NavCell.BY_HAND)) {
                return;
            }
            open = opening(ts, v, cellV);
        }
        int room = Math.min(roomV - Math.max(0, -rise), rise > 0 ? roomU - rise : 255);
        if (open != 0L) {
            // opened and walked through, within a step of level — never jumped or fallen at
            sink.step(u, v, NavRegionLinks.need(Math.abs(rise), 0, 0, 0, room, narrow), open | doorway | ground, 0L);
            return;
        }
        // a rung over nothing is caught hold of: a climb
        long rung = NavCell.has(cellV, NavCell.NO_FLOOR) ? CLIMB : 0L;
        long walked = ground | doorway | rung;
        if (rise > 0) {
            sink.step(u, v, NavRegionLinks.need(rise, 0, 0, 0, room, narrow), walked, 0L);
            int profile = NavCell.profile(cellV);
            if (profile != 0 && rise <= 16 + STEP) {
                // up a stair's front, from this side
                int side = dx > 0
                        ? NavEntryProfiles.WEST
                        : dx < 0 ? NavEntryProfiles.EAST : dz > 0 ? NavEntryProfiles.NORTH : NavEntryProfiles.SOUTH;
                int step = stairStep(ts.profiles(), profile, side, rise);
                sink.step(u, v, NavRegionLinks.need(Math.max(step, rise - 16), 0, 0, 0, room, narrow), walked, 0L);
            }
            if (wetU && !NavCell.has(cellV, NavCell.NO_FLOOR)) {
                // out of the water onto the bank
                sink.step(u, v, NavRegionLinks.need(0, 0, 0, rise, room, narrow), walked, 0L);
            }
            int jumped = Math.min(roomV, roomU - rise);
            if (!wetU) {
                sink.step(u, v, NavRegionLinks.need(0, rise, 0, 0, jumped, narrow), JUMP | walked, 0L);
            }
            if (NavCell.has(cellU, NavCell.CLIMB | NavCell.SCAFFOLD)) {
                // holding a ladder, up it and over: up to a block and a step
                sink.step(u, v, NavRegionLinks.need(rise - 16, 0, 0, 0, jumped, narrow), CLIMB | ground | doorway, 0L);
            }
            return;
        }
        int drop = -rise;
        sink.step(u, v, NavRegionLinks.need(drop, 0, 0, 0, room, narrow), walked, 0L);
        int profile = NavCell.profile(cellU);
        if (profile != 0 && drop <= 16 + STEP) {
            // down a stair's front: the way up it from this side, backwards
            int side = dx > 0
                    ? NavEntryProfiles.EAST
                    : dx < 0 ? NavEntryProfiles.WEST : dz > 0 ? NavEntryProfiles.SOUTH : NavEntryProfiles.NORTH;
            int step = stairStep(fs.profiles(), profile, side, drop);
            sink.step(u, v, NavRegionLinks.need(Math.max(step, drop - 16), 0, 0, 0, room, narrow), walked, 0L);
        }
        if (drop > 0) {
            sink.step(
                    u,
                    v,
                    NavRegionLinks.need(0, 0, drop, 0, room, narrow),
                    (rung != 0L ? CLIMB : DROP) | ground | doorway,
                    0L);
        }
    }

    /**
     * The largest single rise walking {@code rise} up a stair's front on {@code side} — {@code NavPathfinder.stairWalked}.
     * A profile past the table (a section copied while the block table was replaced, never published) asks for
     * nothing.
     */
    private static int stairStep(NavEntryProfiles profiles, int profile, int side, int rise) {
        if (profile >= profiles.size()) {
            return 0;
        }
        return Math.max(rise - profiles.entryLow(profile, side), profiles.maxInnerRise(profile, side));
    }

    /**
     * Across a corner — {@code NavPathfinder.diagonal}: level within a step, between two sides the body walks or swims
     * level too; never out of a doorway or a shut gate, whose sides are not both open, and never onto a rung, the
     * surface of deep water, a doorway or a shut gate. The step from column ({@code lx}, {@code lz}) of {@code fs} by
     * ({@code dx}, {@code dz}); the two sides beside it looked at ({@link #sideRise}): with nothing either side a body
     * walks level into, nobody takes it — a terrace's corner, a wall's — and the least rise into each is a step the body
     * needs as well.
     */
    private static void diagonal(
            NavSection fs,
            int u,
            long cellU,
            NavSection ts,
            int v,
            long cellV,
            int rise,
            int lx,
            int lz,
            int dx,
            int dz,
            Sink sink) {
        if (Math.abs(rise) > STEP
                || NavCell.has(cellU, NavCell.DOOR)
                || NavCell.has(cellU, NavCell.GATE) && !NavCell.has(cellU, NavCell.OPEN)
                || NavCell.has(cellV, NavCell.NO_FLOOR | NavCell.DOOR | NavCell.CLIMB | NavCell.SCAFFOLD)
                || NavCell.has(cellV, NavCell.GATE) && !NavCell.has(cellV, NavCell.OPEN)) {
            return;
        }
        int floorU = floor(fs, cellU);
        int alongX = sideRise(fs, ts, lx + dx, lz, floorU);
        int alongZ = sideRise(fs, ts, lx, lz + dz, floorU);
        if (alongX < 0 || alongZ < 0) {
            return;
        }
        int room = Math.min(NavCell.headroom(cellV) - Math.max(0, -rise), NavCell.headroom(cellU) - Math.max(0, rise));
        long need = NavRegionLinks.need(Math.max(Math.abs(rise), Math.max(alongX, alongZ)), 0, 0, 0, room, false);
        sink.step(u, v, need, ground(ts, v, cellV), NavCell.has(cellV, NavCell.SWIM) ? SWIM | UNDERWATER : 0L);
    }

    /**
     * <b>The least rise into column ({@code cx}, {@code cz}) a diagonal's side could be</b> — {@code fs}'s own coordinates,
     * a column over the edge of it at most — from a floor at {@code floor}: the search walks a side level into a cell
     * within the body's step, with a floor, no doorway and no gate ({@code NavPathfinder.walkInto}), and takes the
     * diagonal only with both sides so. −1 when no cell there is within {@link #STEP}, the most any body steps. Of the
     * column that near, what lies in neither section is not looked at — what the edges between two sections say depends
     * on the two alone, as what they are kept against does ({@link NavSideLinks#matches}) — and taken to hold a cell as
     * near as it begins: the section under a floor a block up, a block off; one beside it at the floor's height, no
     * rise at all, which says nothing.
     */
    private static int sideRise(NavSection fs, NavSection ts, int cx, int cz, int floor) {
        int sx = fs.x() + (cx < 0 ? -1 : cx > 15 ? 1 : 0);
        int sz = fs.z() + (cz < 0 ? -1 : cz > 15 ? 1 : 0);
        int lx = cx & 15;
        int lz = cz & 15;
        int low = floor - STEP;
        int high = floor + STEP;
        int least = Integer.MAX_VALUE;
        for (int sy = low >> 8; sy <= high >> 8; sy++) {
            NavSection section = fs.x() == sx && fs.y() == sy && fs.z() == sz
                    ? fs
                    : ts.x() == sx && ts.y() == sy && ts.z() == sz ? ts : null;
            if (section == null) {
                int bottom = Math.max(low, sy << 8);
                int top = Math.min(high, (sy << 8) + 255);
                least = Math.min(least, floor < bottom ? bottom - floor : floor > top ? floor - top : 0);
                continue;
            }
            for (int i = section.columnStart(lx, lz), end = section.columnEnd(lx, lz); i < end; i++) {
                long cell = section.cell(i);
                int at = floor(section, cell);
                if (at >= low && at <= high && !NavCell.has(cell, NavCell.NO_FLOOR | NavCell.DOOR | NavCell.GATE)) {
                    least = Math.min(least, Math.abs(at - floor));
                }
            }
        }
        return least == Integer.MAX_VALUE ? -1 : least;
    }

    /**
     * Straight up or down a ladder's column — {@code NavPathfinder.climbVertically}: up into the block above from a
     * ladder, scaffolding or a hatch, unless it is wet, a doorway or a shut gate; down into one of those below, dry.
     */
    private static void vertical(NavSection fs, int u, long cellU, NavSection ts, int v, long cellV, Sink sink) {
        int above = (ts.y() << 4) + NavCell.y(cellV) - ((fs.y() << 4) + NavCell.y(cellU));
        if (above == 1) {
            if (!NavCell.has(cellU, NavCell.CLIMB | NavCell.SCAFFOLD)
                    || NavCell.has(cellV, NavCell.SWIM | NavCell.DOOR)
                    || NavCell.has(cellV, NavCell.GATE) && !NavCell.has(cellV, NavCell.OPEN)) {
                return;
            }
            sink.step(
                    u,
                    v,
                    NavRegionLinks.need(0, 0, 0, 0, NavCell.headroom(cellV), false),
                    CLIMB | ground(ts, v, cellV),
                    0L);
        } else if (above == -1) {
            if (!NavCell.has(cellV, NavCell.CLIMB | NavCell.SCAFFOLD) || NavCell.has(cellV, NavCell.SWIM)) {
                return;
            }
            sink.step(u, v, NavRegionLinks.need(0, 0, 0, 0, 255, false), CLIMB | ground(ts, v, cellV), 0L);
        }
    }
}
