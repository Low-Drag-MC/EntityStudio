package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>One place a body can be</b>, packed in a {@code long} — a cell of a {@link NavSection}
 * (doc 50 §4.14.1).
 *
 * <p>A cell is the block the body's feet are in, plus where in that block the floor is: standing on a
 * bottom slab is the slab's own block with the floor at 8/16, standing on a fence is the block above
 * the fence with the floor at 8/16, standing on stone is the block above the stone with the floor at
 * 0. One block can hold at most one cell, so the block's position is the cell's identity.
 *
 * <p>Everything here is about the place, not about who stands in it: the floor, the room above it,
 * the ground, the doors. Whether a body of some size and some capabilities can use it is the search's
 * question, asked with an agent's numbers — which is why one section serves every agent.
 *
 * <h2>Layout</h2>
 *
 * <table>
 *   <tr><th>bits</th><th>what</th></tr>
 *   <tr><td>0–11</td><td>position in the section: {@code x | z << 4 | y << 8}</td></tr>
 *   <tr><td>12–15</td><td>floor, in sixteenths above the block's bottom</td></tr>
 *   <tr><td>16–23</td><td>headroom above the floor, in sixteenths, saturating at 255</td></tr>
 *   <tr><td>24–29</td><td>{@link NavArea}</td></tr>
 *   <tr><td>30–41</td><td>{@link NavEntryProfiles} id of what the floor is</td></tr>
 *   <tr><td>42–46</td><td>water above the floor, in eighths of a block, saturating at 31</td></tr>
 *   <tr><td>47–52</td><td>slowdown, as {@link NavBlockInfo#slow}</td></tr>
 *   <tr><td>53–62</td><td>flags</td></tr>
 * </table>
 */
public final class NavCell {

    private NavCell() {
    }

    private static final int FLOOR_SHIFT = 12;
    private static final int HEADROOM_SHIFT = 16;
    private static final int AREA_SHIFT = 24;
    private static final int PROFILE_SHIFT = 30;
    private static final int WATER_SHIFT = 42;
    private static final int SLOW_SHIFT = 47;

    /** Nothing under the feet: a body here is on a ladder, or swimming. */
    public static final long NO_FLOOR = 1L << 53;
    /** The feet are in something climbable. */
    public static final long CLIMB = 1L << 54;
    /** The feet are in scaffolding. */
    public static final long SCAFFOLD = 1L << 55;
    /** At the surface of water too deep to stand in. */
    public static final long SWIM = 1L << 56;
    /** The feet are in a door's lower half. */
    public static final long DOOR = 1L << 57;
    /** The feet are in a fence gate. */
    public static final long GATE = 1L << 58;
    /** The door or gate here is open. */
    public static final long OPEN = 1L << 59;
    /** The door or gate here opens by hand — not an iron door, not an add-on's kept for redstone. */
    public static final long BY_HAND = 1L << 60;
    /** The door or gate here is passed through along x; otherwise along z. */
    public static final long AXIS_X = 1L << 61;
    /** Something next to this cell was in a chunk that was not loaded; it is rebuilt when that loads. */
    public static final long EDGE_UNKNOWN = 1L << 62;

    public static long of(int index, int floor16, int headroom16, int area, int profile, int water8,
                          int slow, long flags) {
        return (index & 0xFFFL)
                | ((long) (floor16 & 15) << FLOOR_SHIFT)
                | ((long) Math.min(Math.max(headroom16, 0), 255) << HEADROOM_SHIFT)
                | ((long) (area & 63) << AREA_SHIFT)
                | ((long) (profile & 0xFFF) << PROFILE_SHIFT)
                | ((long) Math.min(Math.max(water8, 0), 31) << WATER_SHIFT)
                | ((long) (slow & 63) << SLOW_SHIFT)
                | flags;
    }

    public static int index(long cell) {
        return (int) cell & 0xFFF;
    }

    public static int x(long cell) {
        return (int) cell & 15;
    }

    public static int z(long cell) {
        return (int) (cell >>> 4) & 15;
    }

    public static int y(long cell) {
        return (int) (cell >>> 8) & 15;
    }

    /** The floor, in sixteenths above the bottom of the cell's block. */
    public static int floor(long cell) {
        return (int) (cell >>> FLOOR_SHIFT) & 15;
    }

    /** The floor, in sixteenths above the bottom of the cell's section. */
    public static int sectionFloor(long cell) {
        return y(cell) * 16 + floor(cell);
    }

    /** The room above the floor, in sixteenths; 255 means at least that much. */
    public static int headroom(long cell) {
        return (int) (cell >>> HEADROOM_SHIFT) & 255;
    }

    public static int area(long cell) {
        return (int) (cell >>> AREA_SHIFT) & 63;
    }

    public static int profile(long cell) {
        return (int) (cell >>> PROFILE_SHIFT) & 0xFFF;
    }

    /** Water above the floor, in eighths of a block; 31 means at least that much. */
    public static int water(long cell) {
        return (int) (cell >>> WATER_SHIFT) & 31;
    }

    public static int slow(long cell) {
        return (int) (cell >>> SLOW_SHIFT) & 63;
    }

    public static boolean has(long cell, long flag) {
        return (cell & flag) != 0;
    }

    public static int index(int x, int y, int z) {
        return x | z << 4 | y << 8;
    }

    // ---- what a body meets above its own floor ----
    //
    // Kept beside the cells, not in them ({@link NavSection#hazard}), because most sections have none:
    // a cobweb at head height, lava over a slab, powder snow over a carpet. Whether a body meets it is the
    // search's question — the hazard is so high, the body is so tall.

    private static final int HAZARD_PRESENT = 1 << 20;

    /**
     * A hazard {@code height16} above the floor, of ground {@code area}, holding a body back by
     * {@code slow} (as {@link NavBlockInfo#slow}). Never 0.
     */
    public static int hazard(int area, int height16, int slow) {
        return HAZARD_PRESENT | (area & 63) | (Math.min(Math.max(height16, 0), 255) << 6) | ((slow & 63) << 14);
    }

    public static int hazardArea(int hazard) {
        return hazard & 63;
    }

    /** How far above the floor it starts, in sixteenths. */
    public static int hazardHeight(int hazard) {
        return (hazard >>> 6) & 255;
    }

    public static int hazardSlow(int hazard) {
        return (hazard >>> 14) & 63;
    }
}
