package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.jetbrains.annotations.Nullable;

/**
 * A section's space, cut into the pieces a body gets between without leaving it (doc 59 §10.2): the blocks of one
 * medium it can be in ({@link NavVolume#openRow}), joined face to face. Face to face is the whole of it: a step
 * across an edge or a corner is one the search takes only with the blocks beside it open ({@code acrossClear}), so it
 * joins nothing faces did not already.
 *
 * <p>For a body a block across and a block high. A bigger body gets through fewer places, never more, so what these say
 * cannot be reached it cannot reach either — and where they say it can, the search through the blocks finds out.
 *
 * <p>Worked out when a search first needs them ({@link NavSection#volumeRegions}), not with the section: most sections
 * never have a body fly or swim through them. A section all one way is one shared piece, or none, and holds nothing; a
 * section in one piece holds no per-block table, only the steps across its faces.
 */
public final class NavVolumeRegions {

    private static final int FACES = 6;

    /** No block of the medium. */
    static final NavVolumeRegions NONE = new NavVolumeRegions(NavVolume.SOLID, false, 0, null);
    /** Every block of it, one piece — shared, so what a neighbour kept against it stays good. */
    private static final NavVolumeRegions ALL_AIR = new NavVolumeRegions(NavVolume.AIR, false, 1, null);

    private static final NavVolumeRegions ALL_WATER = new NavVolumeRegions(NavVolume.WATER, true, 1, null);

    private final NavVolume volume;
    private final boolean inWater;
    private final int count;
    /** Per block, its piece + 1, 0 for none of the medium; null when there is one piece or none. */
    @Nullable
    private final char[] regionOf;
    /** The steps across each face as last worked out, against the neighbour's pieces then. */
    @Nullable
    private final AtomicReferenceArray<Face> faces;

    private NavVolumeRegions(NavVolume volume, boolean inWater, int count, @Nullable char[] regionOf) {
        this.volume = volume;
        this.inWater = inWater;
        this.count = count;
        this.regionOf = regionOf;
        this.faces =
                regionOf == null && (volume.allOpen(inWater) || count == 0) ? null : new AtomicReferenceArray<>(FACES);
    }

    /** The pieces of {@code volume}'s blocks of medium {@code inWater}. */
    static NavVolumeRegions of(NavVolume volume, boolean inWater) {
        if (volume.noneOpen(inWater)) {
            return NONE;
        }
        if (volume.allOpen(inWater)) {
            return inWater ? ALL_WATER : ALL_AIR;
        }
        int[] rows = new int[256];
        for (int i = 0; i < 256; i++) {
            rows[i] = volume.openRow(i >> 4, i & 15, inWater);
        }
        char[] of = new char[4096];
        int[] stack = new int[4096];
        int count = 0;
        for (int i = 0; i < 4096; i++) {
            if (of[i] != 0 || (rows[i >> 4] >>> (i & 15) & 1) == 0) {
                continue;
            }
            char mark = (char) ++count;
            int top = 0;
            stack[top++] = i;
            of[i] = mark;
            while (top > 0) {
                int at = stack[--top];
                int lx = at & 15;
                int lz = at >> 4 & 15;
                int ly = at >> 8;
                if (lx > 0) {
                    top = visit(at - 1, rows, of, mark, stack, top);
                }
                if (lx < 15) {
                    top = visit(at + 1, rows, of, mark, stack, top);
                }
                if (lz > 0) {
                    top = visit(at - 16, rows, of, mark, stack, top);
                }
                if (lz < 15) {
                    top = visit(at + 16, rows, of, mark, stack, top);
                }
                if (ly > 0) {
                    top = visit(at - 256, rows, of, mark, stack, top);
                }
                if (ly < 15) {
                    top = visit(at + 256, rows, of, mark, stack, top);
                }
            }
        }
        if (count == 0) {
            return NONE;
        }
        return new NavVolumeRegions(volume, inWater, count, count == 1 ? null : of);
    }

    private static int visit(int i, int[] rows, char[] of, char mark, int[] stack, int top) {
        if (of[i] == 0 && (rows[i >> 4] >>> (i & 15) & 1) != 0) {
            of[i] = mark;
            stack[top++] = i;
        }
        return top;
    }

    /** How many pieces. */
    public int count() {
        return count;
    }

    /** The piece block {@code (lx, ly, lz)} is in, −1 when it is not of the medium. */
    public int region(int lx, int ly, int lz) {
        if ((volume.openRow(ly, lz, inWater) >>> lx & 1) == 0) {
            return -1;
        }
        return regionOf == null ? 0 : regionOf[ly << 8 | lz << 4 | lx] - 1;
    }

    /** {@link #region} by index {@code ly << 8 | lz << 4 | lx}. */
    int region(int index) {
        return region(index & 15, index >> 8, index >> 4 & 15);
    }

    /**
     * The steps across face {@code face} into {@code neighbour}'s pieces — which of this one's pieces touches which
     * of the neighbour's, each pair once, packed {@code mine << 16 | theirs}. Face: 0 −x, 1 +x, 2 −y, 3 +y, 4 −z, 5 +z.
     * Kept against the neighbour as it is now, and worked out again when it is another.
     */
    int[] across(int face, NavVolumeRegions neighbour) {
        if (count == 0 || neighbour.count == 0) {
            return EMPTY;
        }
        if (volume.allOpen(inWater) && neighbour.volume.allOpen(neighbour.inWater)) {
            return ONE_TO_ONE;
        }
        if (faces == null && neighbour.faces != null) {
            // a shared one keeps nothing: kept on the other side instead, and turned round
            int[] theirs = neighbour.across(face ^ 1, this);
            int[] mine = new int[theirs.length];
            for (int i = 0; i < theirs.length; i++) {
                mine[i] = (theirs[i] & 0xFFFF) << 16 | theirs[i] >>> 16;
            }
            return mine;
        }
        if (faces != null) {
            Face kept = faces.get(face);
            if (kept != null && kept.neighbour == neighbour) {
                return kept.pairs;
            }
        }
        int[] pairs = work(face, neighbour);
        if (faces != null) {
            faces.set(face, new Face(neighbour, pairs));
        }
        return pairs;
    }

    private static final int[] EMPTY = new int[0];
    /** All open both sides: the one piece into the one piece. */
    private static final int[] ONE_TO_ONE = {0};

    private int[] work(int face, NavVolumeRegions neighbour) {
        IntArrayList pairs = new IntArrayList(2);
        int axis = face >> 1;
        boolean up = (face & 1) != 0;
        int mine = up ? 15 : 0;
        int theirs = up ? 0 : 15;
        for (int a = 0; a < 16; a++) {
            for (int b = 0; b < 16; b++) {
                int here;
                int there;
                switch (axis) {
                    case 0 -> {
                        here = region(mine, a, b);
                        there = here < 0 ? -1 : neighbour.region(theirs, a, b);
                    }
                    case 1 -> {
                        here = region(a, mine, b);
                        there = here < 0 ? -1 : neighbour.region(a, theirs, b);
                    }
                    default -> {
                        here = region(a, b, mine);
                        there = here < 0 ? -1 : neighbour.region(a, b, theirs);
                    }
                }
                if (there >= 0) {
                    int pair = here << 16 | there;
                    if (!pairs.contains(pair)) {
                        pairs.add(pair);
                    }
                }
            }
        }
        return pairs.isEmpty() ? EMPTY : pairs.toIntArray();
    }

    /** What it takes on the heap, headers and alignment counted — nothing for a shared one. */
    long heapBytes() {
        if (regionOf == null && faces == null) {
            return 0;
        }
        long bytes = 40 + (regionOf == null ? 0 : NavSection.arrayBytes(regionOf.length, 2));
        if (faces != null) {
            bytes += 16 + NavSection.arrayBytes(FACES, 4);
            for (int f = 0; f < FACES; f++) {
                Face kept = faces.get(f);
                if (kept != null) {
                    bytes += 24 + NavSection.arrayBytes(kept.pairs.length, 4);
                }
            }
        }
        return bytes;
    }

    private record Face(NavVolumeRegions neighbour, int[] pairs) {}
}
