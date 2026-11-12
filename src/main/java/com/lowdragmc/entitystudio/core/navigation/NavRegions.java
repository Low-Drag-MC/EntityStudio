package com.lowdragmc.entitystudio.core.navigation;

import java.util.concurrent.atomic.AtomicReferenceArray;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A section's regions</b> — the first level of the region graph (doc 50 §4.15, §5.12): its cells grouped by what
 * a body walks between without leaving the section, with the edges between the groups.
 *
 * <p>Built on the worker with the section ({@link NavRegionBuilder}) from the section's own cells, and published with
 * it. The edges to the 26 sections round it are worked out when a search first needs them, against the neighbour as it
 * is then, and kept here until either side changes ({@link #side}).
 *
 * <h2>What a region promises</h2>
 *
 * <p>Nothing on its own: a body is taken to go anywhere in its region, which for a body that cannot climb a stair, or
 * is too tall for some of it, is more than it can — the cell-by-cell search finds that out. What the graph promises is
 * the other way round: a step the search can take from one region to another is an edge the body passes
 * ({@link NavRegionMoves}), so a goal the graph cannot reach the search cannot either.
 */
public final class NavRegions {

    /** A section with no cells. */
    static final NavRegions EMPTY = new NavRegions(
            new char[0], 0, new int[0], new char[0], new int[0], NavRegionLinks.NONE, NavRegionLinks.NONE);

    /** The 27 sections round one and itself, by {@code (dx + 1) + 3 (dy + 1) + 9 (dz + 1)}; 13 is itself. */
    public static final int SELF = 13;

    private final char[] regionOf;
    private final int count;
    /** Per region: lowest and highest column across and floor, packed ({@link #minX} and on). */
    private final int[] bounds;

    private final char[] first;
    /** Per region: the sections round this one its cells can step into or be stepped to from, a bit per direction. */
    private final int[] reach;

    private final NavRegionLinks out;
    private final NavRegionLinks in;
    /** The edges to each of the sections round this one, as last worked out; by direction. */
    private final AtomicReferenceArray<NavSideLinks> sides;

    NavRegions(
            char[] regionOf,
            int count,
            int[] bounds,
            char[] first,
            int[] reach,
            NavRegionLinks out,
            NavRegionLinks in) {
        this.regionOf = regionOf;
        this.count = count;
        this.bounds = bounds;
        this.first = first;
        this.reach = reach;
        this.out = out;
        this.in = in;
        this.sides = count == 0 ? null : new AtomicReferenceArray<>(27);
    }

    /** How many regions there are. */
    public int count() {
        return count;
    }

    /** The region cell {@code cell} (its index in the section) is in. */
    public int region(int cell) {
        return regionOf[cell];
    }

    /** One of its cells — the first the grouping came to. */
    public int first(int region) {
        return first[region];
    }

    /** Its lowest column across, in the section. */
    public int minX(int region) {
        return bounds[region] & 15;
    }

    public int maxX(int region) {
        return bounds[region] >>> 4 & 15;
    }

    public int minZ(int region) {
        return bounds[region] >>> 8 & 15;
    }

    public int maxZ(int region) {
        return bounds[region] >>> 12 & 15;
    }

    /** Its lowest floor, sixteenths above the section's bottom. */
    public int minFloor(int region) {
        return bounds[region] >>> 16 & 255;
    }

    public int maxFloor(int region) {
        return bounds[region] >>> 24 & 255;
    }

    /** The sections round this one region {@code region}'s cells can step into or be stepped to from, a bit per direction. */
    int reach(int region) {
        return reach[region];
    }

    /** The edges between its regions, by the region they leave. */
    public NavRegionLinks out() {
        return out;
    }

    /** The same edges, by the region they arrive at. */
    public NavRegionLinks in() {
        return in;
    }

    /** The edges to the section in {@code direction}, as last worked out — null when they have not been. */
    @Nullable
    NavSideLinks side(int direction) {
        return sides == null ? null : sides.get(direction);
    }

    /**
     * Adds what it takes on the heap to {@code bytes} — [1] itself and its per-cell and per-region arrays, [2] the edges
     * between its own regions, [3] the edges kept to the sections round it — and to {@code counts} — [0] regions, [1]
     * edges between its own, [2] side tables kept, [3] edges in them (doc 50 §5.16).
     */
    void addHeap(long[] bytes, long[] counts) {
        if (count == 0) {
            return;
        }
        bytes[1] += 48
                + NavSection.arrayBytes(regionOf.length, 2)
                + NavSection.arrayBytes(bounds.length, 4)
                + NavSection.arrayBytes(first.length, 2)
                + NavSection.arrayBytes(reach.length, 4);
        bytes[2] += out.heapBytes() + in.heapBytes();
        bytes[3] += 16 + NavSection.arrayBytes(27, 4);
        counts[0] += count;
        counts[1] += out.edges() + in.edges();
        for (int d = 0; d < 27; d++) {
            NavSideLinks side = sides.get(d);
            if (side != null && side != NavSideLinks.NONE) {
                bytes[3] += 32 + side.out.heapBytes() + side.in.heapBytes();
                counts[2]++;
                counts[3] += side.out.edges() + side.in.edges();
            }
        }
    }

    void side(int direction, NavSideLinks links) {
        if (sides != null) {
            sides.set(direction, links);
        }
    }

    static int direction(int dx, int dy, int dz) {
        return (dx + 1) + 3 * (dy + 1) + 9 * (dz + 1);
    }

    static int dx(int direction) {
        return direction % 3 - 1;
    }

    static int dy(int direction) {
        return direction / 3 % 3 - 1;
    }

    static int dz(int direction) {
        return direction / 9 - 1;
    }

    static int bounds(int minX, int maxX, int minZ, int maxZ, int minFloor, int maxFloor) {
        return minX | maxX << 4 | minZ << 8 | maxZ << 12 | minFloor << 16 | maxFloor << 24;
    }

    long memoryBytes() {
        if (count == 0) {
            return 0;
        }
        long bytes = 64 + 2L * regionOf.length + 10L * count + out.memoryBytes() + in.memoryBytes() + 16 + 4 * 27;
        for (int d = 0; d < 27; d++) {
            NavSideLinks side = sides.get(d);
            if (side != null) {
                bytes += side.memoryBytes();
            }
        }
        return bytes;
    }
}
