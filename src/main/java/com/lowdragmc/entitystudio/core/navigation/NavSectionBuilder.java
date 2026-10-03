package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * <b>Turns one section's blocks into its cells</b> — doc 50 §4.14.
 *
 * <p>Pure: it reads {@link NavBlockInfo}s through a {@link NavBlockSource} and knows nothing about
 * Minecraft, which is what lets it run on a worker and be tested without a world. One instance per
 * worker thread: it keeps its scratch arrays between sections and is not safe to share.
 *
 * <h2>The rules, per block of the section</h2>
 *
 * <ol>
 *   <li><b>Where is the floor?</b> In the block itself when the block is a floor that stops short of
 *       its top ({@link NavBlockInfo#isFloorInside}: a slab, a carpet, a snow layer). Otherwise, when a
 *       body can stand in the block ({@link NavBlockInfo#isBodyPassable}), on the block below — if that
 *       one's top reaches into this block (a full block: floor 0; a fence: floor 8/16). A block whose
 *       top stops lower holds its own cell instead. No floor and something to hold on to — a ladder,
 *       scaffolding, the surface of deep water — still makes a cell, marked {@link NavCell#NO_FLOOR}.</li>
 *   <li><b>How much room is above it?</b> Up to the first thing a head hits
 *       ({@link NavBlockInfo#obstructionBottom}), at most {@link #HEADROOM_REACH} blocks. Less than
 *       {@link #MIN_HEADROOM} and it is no place at all.</li>
 *   <li><b>What ground is it?</b> {@link NavArea}, worst first: lava, fire, thorns, powder snow, honey,
 *       cobweb, the cautious kind, water, rails, a trapdoor underfoot — and only when none of those, the
 *       worst danger among the 24 neighbours (vanilla's {@code checkNeighbourBlocks}, but the worst
 *       rather than the first found: doc 50 §4.9 ③).</li>
 * </ol>
 */
public final class NavSectionBuilder {

    /** How far up headroom is measured, in blocks — and so how far above a section its copy must reach. */
    public static final int HEADROOM_REACH = 8;
    /** Less room than this (sixteenths) and nothing fits: half a block. */
    public static final int MIN_HEADROOM = 8;

    private long[] cells = new long[1024];
    private final char[] columns = new char[257];
    /** Whether the danger scan of the cell being built met a block nobody knows. */
    private boolean sawUnknown;

    /**
     * Builds section ({@code sx}, {@code sy}, {@code sz}).
     *
     * @param version    the change count the copy was taken at
     * @param generation the block table the infos came from
     */
    public NavSection build(int sx, int sy, int sz, int version, int generation, NavBlockSource src) {
        int count = 0;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                columns[lz << 4 | lx] = (char) count;
                for (int ly = 0; ly < 16; ly++) {
                    long cell = cellAt(src, lx, ly, lz);
                    if (cell == 0L) {
                        continue;
                    }
                    if (count == cells.length) {
                        cells = Arrays.copyOf(cells, count * 2);
                    }
                    cells[count++] = cell;
                }
            }
        }
        columns[256] = (char) count;
        if (count == 0) {
            return NavSection.empty(sx, sy, sz, version, generation);
        }
        return new NavSection(sx, sy, sz, version, generation, Arrays.copyOf(cells, count), columns.clone());
    }

    /**
     * The cell whose feet are in block ({@code lx}, {@code ly}, {@code lz}), or 0 when there is none.
     *
     * <p>⚠️ 0 is never a real cell: every real one has headroom of at least {@link #MIN_HEADROOM}, which
     * sets a bit.
     */
    long cellAt(NavBlockSource src, int lx, int ly, int lz) {
        long feet = src.info(lx, ly, lz);
        if (NavBlockInfo.isUnknown(feet)) {
            return 0L;
        }
        int kind = NavBlockInfo.kind(feet);
        int floor;
        long support;
        boolean supported;
        long flags = 0;
        if (NavBlockInfo.isFloorInside(feet)) {
            floor = NavBlockInfo.top(feet);
            support = feet;
            supported = true;
        } else if (NavBlockInfo.isBodyPassable(feet)) {
            long below = src.info(lx, ly - 1, lz);
            int top = NavBlockInfo.supportTop(below);
            if (top >= 16) {
                floor = top - 16;
                support = below;
                supported = true;
            } else if (kind == NavBlockInfo.CLIMBABLE || kind == NavBlockInfo.SCAFFOLDING) {
                floor = 0;
                support = 0L;
                supported = false;
                flags |= NavCell.NO_FLOOR;
            } else if (NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_WATER
                    && NavBlockInfo.fluid(src.info(lx, ly + 1, lz)) != NavBlockInfo.FLUID_WATER) {
                // the surface of water too deep to stand in: a body floats here, its head out
                floor = 0;
                support = 0L;
                supported = false;
                flags |= NavCell.NO_FLOOR | NavCell.SWIM;
            } else {
                return 0L;
            }
        } else {
            return 0L;
        }

        int floorAbs = ly * 16 + floor;
        int headroom = -1;
        for (int y = ly + 1; y <= ly + HEADROOM_REACH; y++) {
            long above = src.info(lx, y, lz);
            if (NavBlockInfo.isUnknown(above)) {
                break;
            }
            int obstruction = NavBlockInfo.obstructionBottom(above);
            if (obstruction >= 0) {
                headroom = y * 16 + obstruction - floorAbs;
                break;
            }
        }
        if (headroom < 0) {
            // nothing within reach: at least everything that was looked at, and no more is claimed —
            // an agent taller than the reach is told no rather than told a guess
            headroom = (ly + HEADROOM_REACH + 1) * 16 - floorAbs;
        }
        if (headroom < MIN_HEADROOM) {
            return 0L;
        }

        switch (kind) {
            case NavBlockInfo.CLIMBABLE -> flags |= NavCell.CLIMB;
            case NavBlockInfo.SCAFFOLDING -> flags |= NavCell.SCAFFOLD;
            case NavBlockInfo.DOOR -> flags |= NavCell.DOOR | passage(feet)
                    | (NavBlockInfo.has(feet, NavBlockInfo.BY_HAND) ? NavCell.BY_HAND : 0L);
            case NavBlockInfo.GATE -> flags |= NavCell.GATE | passage(feet);
            default -> {
            }
        }

        int water8 = 0;
        if (NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_WATER) {
            int surface = ly * 16 + NavBlockInfo.fluidHeight(feet);
            for (int y = ly + 1; y <= ly + HEADROOM_REACH; y++) {
                long above = src.info(lx, y, lz);
                if (NavBlockInfo.fluid(above) != NavBlockInfo.FLUID_WATER) {
                    break;
                }
                surface = y * 16 + NavBlockInfo.fluidHeight(above);
            }
            water8 = (surface - floorAbs + 1) / 2;
        }

        sawUnknown = false;
        int area = area(src, feet, support, supported, lx, ly, lz);
        if (sawUnknown) {
            flags |= NavCell.EDGE_UNKNOWN;
        }
        int slow = NavBlockInfo.slow(feet);
        if (slow == 0 && supported) {
            slow = NavBlockInfo.slow(support);
        }
        int profile = supported ? NavBlockInfo.profile(support) : 0;
        return NavCell.of(NavCell.index(lx, ly, lz), floor, headroom, area, profile, water8, slow, flags);
    }

    /** A door or gate's open state and the axis a body passes through it along — its facing's axis. */
    private static long passage(long info) {
        long flags = NavBlockInfo.has(info, NavBlockInfo.OPEN) ? NavCell.OPEN : 0L;
        int facing = NavBlockInfo.facing(info);
        // Minecraft's 2D data values: 0 south, 1 west, 2 north, 3 east — west and east face along x
        if (facing == 1 || facing == 3) {
            flags |= NavCell.AXIS_X;
        }
        return flags;
    }

    private int area(NavBlockSource src, long feet, long support, boolean supported, int lx, int ly, int lz) {
        if (NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_LAVA) {
            return NavArea.LAVA;
        }
        int feetKind = NavBlockInfo.kind(feet);
        int supportKind = supported ? NavBlockInfo.kind(support) : -1;
        if (feetKind == NavBlockInfo.BURNING || supportKind == NavBlockInfo.BURNING) {
            return NavArea.DAMAGE_FIRE;
        }
        if (feetKind == NavBlockInfo.DAMAGING || supportKind == NavBlockInfo.DAMAGING) {
            return NavArea.DAMAGE_OTHER;
        }
        if (feetKind == NavBlockInfo.POWDER_SNOW) {
            return NavArea.POWDER_SNOW;
        }
        if (feetKind == NavBlockInfo.HONEY || supportKind == NavBlockInfo.HONEY) {
            return NavArea.STICKY_HONEY;
        }
        if (feetKind == NavBlockInfo.COBWEB) {
            return NavArea.COBWEB;
        }
        if (feetKind == NavBlockInfo.CAUTIOUS || supportKind == NavBlockInfo.CAUTIOUS) {
            return NavArea.CAUTIOUS;
        }
        if (NavBlockInfo.fluid(feet) == NavBlockInfo.FLUID_WATER) {
            return NavArea.WATER;
        }
        if (feetKind == NavBlockInfo.RAIL) {
            return NavArea.RAIL;
        }
        if (supportKind == NavBlockInfo.TRAPDOOR) {
            return NavArea.TRAPDOOR;
        }
        int worst = NavBlockInfo.DANGER_NONE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    long near = src.info(lx + dx, ly + dy, lz + dz);
                    if (NavBlockInfo.isUnknown(near)) {
                        sawUnknown = true;
                        continue;
                    }
                    worst = Math.max(worst, NavBlockInfo.danger(near));
                }
            }
        }
        return switch (worst) {
            case NavBlockInfo.DANGER_FIRE -> NavArea.DANGER_FIRE;
            case NavBlockInfo.DANGER_OTHER -> NavArea.DANGER_OTHER;
            case NavBlockInfo.DANGER_CAUTIOUS -> NavArea.CAUTIOUS;
            case NavBlockInfo.DANGER_WATER -> NavArea.WATER_BORDER;
            default -> NavArea.DEFAULT;
        };
    }
}
