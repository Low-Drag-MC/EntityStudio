package com.lowdragmc.entitystudio.core.navigation;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.jetbrains.annotations.Nullable;

/**
 * One cell of a coarser level of the region graph (doc 50 §4.15, §5.12): a cube {@code 2^(level − 1)} sections a
 * side, its groups made of its eight children's — sections' regions at level 2, smaller cells' groups above — joined
 * where the default body walks between them both ways. Immutable; made by {@link NavRegionHierarchy} on a worker, or on
 * the thread of a search that asks for it, and a cell that changes is made again, not edited.
 *
 * <p>It promises what a section's regions do: nothing on its own — a body is taken to go anywhere in its group, which
 * is more than one that cannot do what the default body does — and every step from one of its groups to another, or to
 * a group of a cell round it, is an edge that says no more than the steps under it ({@link NavRegionLinks}). Joining
 * only ever makes more seem reachable, so a goal this level shows out of reach is.
 *
 * <p>Versions: {@link #stamp()} is the hierarchy's clock when it was made; the hierarchy keeps, per cell, when
 * anything under it last changed, and a cell older than that is not handed out ({@link NavRegionHierarchy#cell}). Its
 * children are the very objects it was made of: a region or group is only ever carried up through the cell that names
 * it as a child. What is worked out against it is kept with its {@link #serial()}, which no other cell ever has.
 */
public final class NavRegionCell {

    private static final AtomicLong SERIALS = new AtomicLong();

    /**
     * Not a cell: what {@link NavRegionHierarchy#lookup} answers for one waiting to be made again — no groups, never gone
     * into, but not ground nobody built either.
     */
    static final NavRegionCell PENDING = empty(0, 0, 0, 0);

    private final long serial = SERIALS.incrementAndGet();
    private final int level;
    private final int x;
    private final int y;
    private final int z;
    private final long stamp;
    /** By child index ({@link #child}): a {@link NavSection} at level 2, a {@link NavRegionCell} above; null for none. */
    private final Object[] children;
    /** Per child: each of its regions or groups, the group here it is in; null for a child that is not there. */
    private final int[][] up;

    private final int count;
    private final int[] minX;
    private final int[] maxX;
    private final int[] minZ;
    private final int[] maxZ;
    /** Floors, sixteenths of a block above y = 0. */
    private final int[] minFloor;

    private final int[] maxFloor;
    private final int[] reach;
    /** Per group, what it is ({@link NavRegionBuilder#nature}): only its like is joined with it a level up. */
    private final byte[] nature;
    /** A bit per child that is not there, or is itself missing some of what is under it. */
    private final int unknownChildren;

    private final NavRegionLinks out;
    private final NavRegionLinks in;
    private final AtomicReferenceArray<NavSideLinks> sides;

    NavRegionCell(
            int level,
            int x,
            int y,
            int z,
            long stamp,
            Object[] children,
            int[][] up,
            int count,
            int[] minX,
            int[] maxX,
            int[] minZ,
            int[] maxZ,
            int[] minFloor,
            int[] maxFloor,
            int[] reach,
            byte[] nature,
            int unknownChildren,
            NavRegionLinks out,
            NavRegionLinks in) {
        this.level = level;
        this.x = x;
        this.y = y;
        this.z = z;
        this.stamp = stamp;
        this.children = children;
        this.up = up;
        this.count = count;
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.minFloor = minFloor;
        this.maxFloor = maxFloor;
        this.reach = reach;
        this.nature = nature;
        this.unknownChildren = unknownChildren;
        this.out = out;
        this.in = in;
        this.sides = new AtomicReferenceArray<>(27);
    }

    /**
     * A cell with nothing in it, known to be so — one outside the world's height ({@link NavSectionSource#minSectionY}),
     * which no section under it is ever built for.
     */
    static NavRegionCell empty(int level, int x, int y, int z) {
        return new NavRegionCell(
                level,
                x,
                y,
                z,
                0L,
                new Object[8],
                new int[8][],
                0,
                new int[0],
                new int[0],
                new int[0],
                new int[0],
                new int[0],
                new int[0],
                new int[0],
                new byte[0],
                0,
                NavRegionLinks.NONE,
                NavRegionLinks.NONE);
    }

    /** Which child a unit {@code (cx, cy, cz)} one level down is, by its coordinates' lowest bits. */
    public static int child(int cx, int cy, int cz) {
        return (cx & 1) | (cy & 1) << 1 | (cz & 1) << 2;
    }

    /** Whether a cell of {@code level} at height {@code y} lies wholly outside the world {@code source} reads. */
    static boolean outsideWorld(NavSectionSource source, int level, int y) {
        int shift = level - 1;
        long lowest = (long) y << shift;
        long highest = ((long) y + 1 << shift) - 1;
        return highest < source.minSectionY() || lowest > source.maxSectionY();
    }

    /** No other cell has it: what another cell keeps worked out against this one says which one it was. */
    public long serial() {
        return serial;
    }

    public int level() {
        return level;
    }

    /** Its coordinates at its level: a section's, shifted right by {@code level − 1}. */
    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public long key() {
        return NavSection.key(x, y, z);
    }

    /** The hierarchy's clock when it was made. */
    public long stamp() {
        return stamp;
    }

    /** Child {@code index}: a section at level 2, a cell above; null when there is none. */
    @Nullable
    public Object child(int index) {
        return children[index];
    }

    /** The group here that region or group {@code below} of child {@code index} is in; −1 when there is no such child. */
    public int up(int index, int below) {
        int[] map = up[index];
        return map == null || below < 0 || below >= map.length ? -1 : map[below];
    }

    /** How many groups it has. */
    public int count() {
        return count;
    }

    /** Whether all eight children are there, and theirs below them: a cell missing one may lead where nobody knows. */
    public boolean isComplete() {
        return unknownChildren == 0;
    }

    /**
     * Whether a step could go from somewhere in the box into a part of this cell nobody knows, or come from one —
     * a child not there; or, in a child there missing some of what is under it, one of those parts (looked into, not the
     * whole child taken as unknown: a coarse cell beside the edge of what is built would otherwise count the built half of
     * it unknown too, and nothing near that edge be gone through whole). The box is blocks across and sixteenths up, as a
     * group's bounds are; a step reaches a column over, and sixteen blocks up or down.
     */
    public boolean nearUnknown(int minX, int maxX, int minFloor, int maxFloor, int minZ, int maxZ) {
        if (unknownChildren == 0) {
            return false;
        }
        int blocks = 16 << (level - 2);
        for (int i = 0; i < 8; i++) {
            if ((unknownChildren >>> i & 1) == 0) {
                continue;
            }
            int childMinX = (2 * x + (i & 1)) * blocks;
            int childMinY = (2 * y + (i >> 1 & 1)) * blocks;
            int childMinZ = (2 * z + (i >> 2 & 1)) * blocks;
            if (maxX + 1 >= childMinX
                    && minX - 1 < childMinX + blocks
                    && maxZ + 1 >= childMinZ
                    && minZ - 1 < childMinZ + blocks
                    && maxFloor + 256 >= childMinY * 16
                    && minFloor - 256 < (childMinY + blocks) * 16) {
                if (!(children[i] instanceof NavRegionCell made)
                        || made.nearUnknown(minX, maxX, minFloor, maxFloor, minZ, maxZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    public int minX(int group) {
        return minX[group];
    }

    public int maxX(int group) {
        return maxX[group];
    }

    public int minZ(int group) {
        return minZ[group];
    }

    public int maxZ(int group) {
        return maxZ[group];
    }

    /** Its lowest floor, sixteenths of a block above y = 0. */
    public int minFloor(int group) {
        return minFloor[group];
    }

    public int maxFloor(int group) {
        return maxFloor[group];
    }

    /** The cells round this one a group's steps may go into or come from, a bit per {@link NavRegions#direction}. */
    int reach(int group) {
        return reach[group];
    }

    int nature(int group) {
        return nature[group];
    }

    /** The edges between its groups, by the group they leave. */
    public NavRegionLinks out() {
        return out;
    }

    /** The same edges, by the group they arrive at. */
    public NavRegionLinks in() {
        return in;
    }

    @Nullable
    NavSideLinks side(int direction) {
        return sides.get(direction);
    }

    void side(int direction, NavSideLinks links) {
        sides.set(direction, links);
    }

    /** What the edges another cell keeps towards this one were worked out against: {@link NavSideLinks#matches}. */
    boolean matchedBy(NavSideLinks links) {
        return links.matches(serial, level, count);
    }

    /**
     * What it takes on the heap, headers and alignment counted; adds its groups and edges to {@code counts} [0] and
     * [1], and its groups made of one group a level down to [2].
     */
    long heapBytes(long[] counts) {
        long bytes = 96
                + NavSection.arrayBytes(children.length, 4)
                + NavSection.arrayBytes(up.length, 4)
                + 7 * NavSection.arrayBytes(count, 4)
                + NavSection.arrayBytes(count, 1)
                + out.heapBytes()
                + in.heapBytes()
                + 16
                + NavSection.arrayBytes(27, 4);
        for (int[] map : up) {
            bytes += map == null ? 0 : NavSection.arrayBytes(map.length, 4);
        }
        counts[0] += count;
        counts[1] += out.edges() + in.edges();
        int[] children = new int[count];
        for (int[] map : up) {
            if (map != null) {
                for (int group : map) {
                    children[group]++;
                }
            }
        }
        for (int n : children) {
            counts[2] += n == 1 ? 1 : 0;
        }
        for (int d = 0; d < 27; d++) {
            NavSideLinks side = sides.get(d);
            if (side != null && side != NavSideLinks.NONE) {
                bytes += 32 + side.out.heapBytes() + side.in.heapBytes();
                counts[1] += side.out.edges() + side.in.edges();
            }
        }
        return bytes;
    }

    long memoryBytes() {
        long bytes = 96 + 8 * 4L + 4L * 7 * count + out.memoryBytes() + in.memoryBytes() + 16 + 4 * 27;
        for (int[] map : up) {
            bytes += map == null ? 0 : 16 + 4L * map.length;
        }
        for (int d = 0; d < 27; d++) {
            NavSideLinks side = sides.get(d);
            if (side != null) {
                bytes += side.memoryBytes();
            }
        }
        return bytes;
    }
}
