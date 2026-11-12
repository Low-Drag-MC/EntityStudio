package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;

/**
 * <b>A section's space for bodies that fly or swim</b> (doc 59 §5.1): per block, whether a body can be in it at all and
 * whether it is water. Built with the section's cells, from the same copy, and published with them.
 *
 * <p>A block is blocked when anything collides with it — a fence, a slab, a pane as much as stone: planning keeps clear
 * of part blocks, and only the last check of a path's straight runs reads their shapes (doc 59 §6, 3) — or when being
 * in it hurts or holds a body (fire, lava, a cactus, cobweb, powder snow), or a mod's hook keeps bodies out of it.
 *
 * <p>Bit {@code ly << 8 | lz << 4 | lx}: a long holds four rows of sixteen along x, one after another along z. A section
 * all air, all water or all blocked is one shared object and holds no arrays — nearly every section above the ground.
 */
public final class NavVolume {

    public static final NavVolume AIR = new NavVolume(null, null, false, false);
    public static final NavVolume WATER = new NavVolume(null, null, false, true);
    public static final NavVolume SOLID = new NavVolume(null, null, true, false);

    private static final int LONGS = 64;

    /** Blocked bits; null when every block is {@link #allBlocked}. */
    private final long[] blocked;
    /** Water bits; null when every block is {@link #allWater}. */
    private final long[] water;

    private final boolean allBlocked;
    private final boolean allWater;

    private NavVolume(long[] blocked, long[] water, boolean allBlocked, boolean allWater) {
        this.blocked = blocked;
        this.water = water;
        this.allBlocked = allBlocked;
        this.allWater = allWater;
    }

    /** Of the section {@code src} reads, blocks (0..15)³. */
    public static NavVolume build(NavBlockSource src) {
        long[] blocked = new long[LONGS];
        long[] water = new long[LONGS];
        for (int ly = 0; ly < 16; ly++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    long info = src.info(lx, ly, lz);
                    int i = ly << 8 | lz << 4 | lx;
                    if (blocks(info) || reachesUp(src.info(lx, ly - 1, lz))) {
                        blocked[i >>> 6] |= 1L << (i & 63);
                    } else if (NavBlockInfo.fluid(info) == NavBlockInfo.FLUID_WATER) {
                        water[i >>> 6] |= 1L << (i & 63);
                    }
                }
            }
        }
        return of(blocked, water);
    }

    /**
     * <b>This volume with what modifiers close shut</b> (doc 60 §3.1) — the section's, its first block at ({@code ox},
     * {@code oy}, {@code oz}); {@code modifiers} in {@link NavModifier#ORDER}. A block is closed where the dearest of
     * the modifiers giving their own area over it gives one nobody may walk; those replacing an area say nothing here,
     * where there are no areas.
     */
    public NavVolume closedBy(NavModifier[] modifiers, int ox, int oy, int oz) {
        if (this == SOLID) {
            return this;
        }
        int[] last = null;
        boolean anyCloses = false;
        for (int m = 0; m < modifiers.length; m++) {
            NavModifier modifier = modifiers[m];
            if (modifier.replace() >= 0) {
                continue;
            }
            int x0 = Math.max(modifier.lowestX() - ox, 0);
            int x1 = Math.min(modifier.highestX() - ox, 15);
            int z0 = Math.max(modifier.lowestZ() - oz, 0);
            int z1 = Math.min(modifier.highestZ() - oz, 15);
            int y0 = Math.max(modifier.lowestBlockY() - oy, 0);
            int y1 = Math.min(modifier.highestBlockY() - oy, 15);
            if (x0 > x1 || z0 > z1 || y0 > y1) {
                continue;
            }
            if (last == null) {
                last = new int[4096];
                Arrays.fill(last, -1);
            }
            anyCloses |= modifier.closes();
            for (int ly = y0; ly <= y1; ly++) {
                for (int lz = z0; lz <= z1; lz++) {
                    for (int lx = x0; lx <= x1; lx++) {
                        last[ly << 8 | lz << 4 | lx] = m;
                    }
                }
            }
        }
        if (!anyCloses) {
            return this;
        }
        long[] closed = new long[LONGS];
        long[] wet = new long[LONGS];
        for (int i = 0; i < LONGS; i++) {
            closed[i] = blocked == null ? (allBlocked ? -1L : 0L) : blocked[i];
            wet[i] = water == null ? (allWater ? -1L : 0L) : water[i];
        }
        for (int i = 0; i < 4096; i++) {
            if (last[i] >= 0 && modifiers[last[i]].closes()) {
                closed[i >>> 6] |= 1L << (i & 63);
                wet[i >>> 6] &= ~(1L << (i & 63));
            }
        }
        return of(closed, wet);
    }

    /** The volume of these bits — a shared one when they are all one thing. */
    static NavVolume of(long[] blocked, long[] water) {
        boolean noneBlocked = true;
        boolean allBlockedBits = true;
        boolean noWater = true;
        boolean waterWhereOpen = true;
        for (int i = 0; i < LONGS; i++) {
            noneBlocked &= blocked[i] == 0L;
            allBlockedBits &= blocked[i] == -1L;
            noWater &= water[i] == 0L;
            waterWhereOpen &= (water[i] | blocked[i]) == -1L;
        }
        if (allBlockedBits) {
            return SOLID;
        }
        if (noneBlocked && noWater) {
            return AIR;
        }
        if (noneBlocked && waterWhereOpen) {
            return WATER;
        }
        return new NavVolume(noneBlocked ? null : blocked, noWater ? null : water, false, false);
    }

    /**
     * Whether a body can never be in a block of {@code info}: anything collides with it, it burns or hurts or holds
     * what is in it, a mod keeps bodies out, or it is not known.
     */
    public static boolean blocks(long info) {
        if ((info & (NavBlockInfo.COLLIDES | NavBlockInfo.UNKNOWN)) != 0L
                || NavBlockInfo.fluid(info) == NavBlockInfo.FLUID_LAVA) {
            return true;
        }
        return switch (NavBlockInfo.kind(info)) {
            case NavBlockInfo.COBWEB,
                    NavBlockInfo.POWDER_SNOW,
                    NavBlockInfo.BURNING,
                    NavBlockInfo.DAMAGING,
                    NavBlockInfo.AVOID -> true;
            default -> false;
        };
    }

    /** Whether the block of {@code info} collides higher than its own block — a fence, a wall, a shut gate. */
    private static boolean reachesUp(long info) {
        return (info & NavBlockInfo.COLLIDES) != 0L && !NavBlockInfo.isUnknown(info) && NavBlockInfo.top(info) > 16;
    }

    public boolean blocked(int lx, int ly, int lz) {
        if (blocked == null) {
            return allBlocked;
        }
        int i = ly << 8 | lz << 4 | lx;
        return (blocked[i >>> 6] >>> (i & 63) & 1L) != 0L;
    }

    public boolean water(int lx, int ly, int lz) {
        if (water == null) {
            return allWater;
        }
        int i = ly << 8 | lz << 4 | lx;
        return (water[i >>> 6] >>> (i & 63) & 1L) != 0L;
    }

    /**
     * Row {@code (ly, lz)}'s blocks a body of medium {@code inWater} can be in, a bit per {@code lx}: open and water
     * for one that swims, open and not water for one that flies.
     */
    public int openRow(int ly, int lz, boolean inWater) {
        int shift = (lz & 3) << 4;
        int index = ly << 2 | lz >>> 2;
        int closed = blocked == null ? (allBlocked ? 0xFFFF : 0) : (int) (blocked[index] >>> shift) & 0xFFFF;
        int wet = water == null ? (allWater ? 0xFFFF : 0) : (int) (water[index] >>> shift) & 0xFFFF;
        return ~closed & (inWater ? wet : ~wet) & 0xFFFF;
    }

    /** Whether every block is one a body of medium {@code inWater} can be in. */
    public boolean allOpen(boolean inWater) {
        return this == (inWater ? WATER : AIR);
    }

    /** Whether no block is one a body of medium {@code inWater} can be in. */
    public boolean noneOpen(boolean inWater) {
        return this == SOLID || this == (inWater ? AIR : WATER);
    }

    /** What it takes on the heap, headers and alignment counted — nothing for a shared one. */
    long heapBytes() {
        if (blocked == null && water == null) {
            return 0;
        }
        return 24
                + (blocked == null ? 0 : NavSection.arrayBytes(LONGS, 8))
                + (water == null ? 0 : NavSection.arrayBytes(LONGS, 8));
    }
}
