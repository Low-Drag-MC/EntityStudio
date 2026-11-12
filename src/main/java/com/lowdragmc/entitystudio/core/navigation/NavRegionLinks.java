package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Arrays;

/**
 * <b>Edges between regions, each with what crossing it takes</b> (doc 50 §5.12): one region's edges to the regions of
 * one other section or of its own — or, a level up, one coarse cell's groups to another's or its own — packed by region
 * as a compressed row. Immutable once built.
 *
 * <h2>Labels</h2>
 *
 * <p>An edge stands for every step a body could take from a cell of one region to a cell of the other. Each way of
 * taking such a step — a walk, a jump, a drop, a swim — is a <b>label</b>: three numbers, every one of which says only
 * what that way of taking the step <i>certainly</i> needs. A body passes a label when it has all of it
 * ({@link #passes}); it can cross the edge when it passes any of the edge's labels. Saying less than a step needs only
 * makes the region graph think more is reachable than is — the cell-by-cell search then finds out; saying more would
 * make it think less is, and a goal that can be reached would be given up on.
 *
 * <ul>
 *   <li>{@code need}: numbers, sixteenths, saturating at 255 — the step height, jump height, reach down
 *       ({@code max(drop, step)}) and climb out of water it takes at least, the tallest body that fits
 *       ({@link #maxHeight}), and whether only a body narrow enough for a doorway passes ({@link #NARROW});</li>
 *   <li>{@code all}: areas, a bit per number, every one of which the body's filter must let it onto;</li>
 *   <li>{@code any}: areas of which at least one must be allowed, or 0 — swimming or walking the bottom, in deep
 *       water.</li>
 * </ul>
 */
public final class NavRegionLinks {

    private static final int STEP_SHIFT = 0;
    private static final int JUMP_SHIFT = 8;
    private static final int DOWN_SHIFT = 16;
    private static final int SWIM_EXIT_SHIFT = 24;
    private static final int HEIGHT_SHIFT = 32;
    /** Only a body narrow enough for a doorway ({@link NavPathfinder#DOORWAY}) takes it. */
    public static final long NARROW = 1L << 40;
    /** How many labels one edge keeps that do not cover each other; past it they are merged into one. */
    static final int MAX_LABELS = 4;
    /**
     * How many regions or groups the other end of an edge can be numbered among: a section's regions always fit, and a
     * coarse cell with more groups is not made ({@link NavRegionHierarchy}).
     */
    static final int MAX_UNITS = 1 << 20;
    /** How many labels one table holds; past it the last says only what all of those merged into it say. */
    private static final int MAX_TABLE = 1 << 16;

    private static final int LABEL_SHIFT = 20;
    private static final int PORTAL_SHIFT = 36;

    static final NavRegionLinks NONE = new NavRegionLinks(new int[1], new long[0], new long[0]);

    private final int[] start;
    /**
     * Per edge, one long (doc 50 §5.16, at a quarter of what four arrays took): the region at the other end, below
     * {@link #MAX_UNITS}; where its label is in {@link #labels}; and its {@link #portal}, 28 bits.
     */
    private final long[] edges;
    /**
     * The labels of the edges, each once — need, all, any: an edge's three numbers repeat across a section (a walk up
     * a block onto grass, under so much room), and its place in here is what it keeps.
     */
    private final long[] labels;

    private NavRegionLinks(int[] start, long[] edges, long[] labels) {
        this.start = start;
        this.edges = edges;
        this.labels = labels;
    }

    /** The first edge of region {@code region}. */
    public int start(int region) {
        return region + 1 < start.length ? start[region] : 0;
    }

    /** Past its last edge. */
    public int end(int region) {
        return region + 1 < start.length ? start[region + 1] : 0;
    }

    /** The region at the other end of edge {@code e}. */
    public int other(int e) {
        return (int) edges[e] & MAX_UNITS - 1;
    }

    private int label(int e) {
        return 3 * ((int) (edges[e] >>> LABEL_SHIFT) & MAX_TABLE - 1);
    }

    public long need(int e) {
        return labels[label(e)];
    }

    public long all(int e) {
        return labels[label(e) + 1];
    }

    public long any(int e) {
        return labels[label(e) + 2];
    }

    /**
     * <b>Where edge {@code e}'s steps leave from</b> — the cell they leave, on the average over every step the edge
     * stands for, in the leaving unit (a section, or a coarse cell — its children's edges' portals, carried up):
     * {@link #portalX}, {@link #portalZ}, {@link #portalFloor}, from the unit's lowest corner. The crossing a way through
     * the regions is measured through, as Detour's is through the middle of a polygon's portal edge (doc 50 §5.12 G4c).
     */
    public int portal(int e) {
        return (int) (edges[e] >>> PORTAL_SHIFT);
    }

    /** The column across of a {@link #portal}, from its unit's west edge: up to 255, a coarsest cell's width. */
    public static int portalX(int portal) {
        return portal & 255;
    }

    public static int portalZ(int portal) {
        return portal >>> 8 & 255;
    }

    /** Its floor, sixteenths above its unit's bottom: up to 4095. */
    public static int portalFloor(int portal) {
        return portal >>> 16 & 4095;
    }

    static int portal(int x, int z, int floor) {
        return x | z << 8 | floor << 16;
    }

    /** Cell {@code cell} as a step's leaving place, for {@link Builder#add(int, int, long, long, long, int)}. */
    static int leaving(long cell) {
        return portal(NavCell.x(cell), NavCell.z(cell), NavCell.sectionFloor(cell));
    }

    /**
     * A child's {@link #portal} in its parent's terms: the child is {@code index} of a cell ({@link NavRegionCell#child})
     * whose children are {@code childBlocks} a side.
     */
    static int carriedUp(int portal, int index, int childBlocks) {
        return portal(
                portalX(portal) + (index & 1) * childBlocks,
                portalZ(portal) + (index >> 2 & 1) * childBlocks,
                portalFloor(portal) + (index >> 1 & 1) * childBlocks * 16);
    }

    long memoryBytes() {
        return heapBytes();
    }

    /**
     * What it takes on the heap: its object and its three arrays, headers and alignment counted — none for
     * {@link #NONE}.
     */
    long heapBytes() {
        if (this == NONE) {
            return 0;
        }
        return 24
                + NavSection.arrayBytes(start.length, 4)
                + NavSection.arrayBytes(edges.length, 8)
                + NavSection.arrayBytes(labels.length, 8);
    }

    int edges() {
        return edges.length;
    }

    // ---- labels ----

    /**
     * A label's numbers; each clamped to 0–255. {@code maxHeight} below 1 is a step nobody takes — the caller leaves
     * such a label out.
     */
    public static long need(int step, int jump, int down, int swimExit, int maxHeight, boolean narrow) {
        return (long) clamp(step) << STEP_SHIFT
                | (long) clamp(jump) << JUMP_SHIFT
                | (long) clamp(down) << DOWN_SHIFT
                | (long) clamp(swimExit) << SWIM_EXIT_SHIFT
                | (long) clamp(maxHeight) << HEIGHT_SHIFT
                | (narrow ? NARROW : 0L);
    }

    private static int clamp(int value) {
        return Math.min(255, Math.max(0, value));
    }

    public static int step(long need) {
        return (int) (need >>> STEP_SHIFT) & 255;
    }

    public static int jump(long need) {
        return (int) (need >>> JUMP_SHIFT) & 255;
    }

    public static int down(long need) {
        return (int) (need >>> DOWN_SHIFT) & 255;
    }

    public static int swimExit(long need) {
        return (int) (need >>> SWIM_EXIT_SHIFT) & 255;
    }

    /** The tallest body that fits, sixteenths; 255 is any. */
    public static int maxHeight(long need) {
        return (int) (need >>> HEIGHT_SHIFT) & 255;
    }

    /**
     * Whether {@code agent} has everything a label says — {@code allowed} the areas its filter lets it onto this
     * search, a bit per number.
     */
    public static boolean passes(long need, long all, long any, NavAgent agent, long allowed) {
        return agent.step16() >= step(need)
                && agent.jump16() >= jump(need)
                && Math.max(agent.drop16(), agent.step16()) >= down(need)
                && agent.swimExit16() >= swimExit(need)
                && agent.height16() <= maxHeight(need)
                && ((need & NARROW) == 0 || agent.width16() <= NavPathfinder.DOORWAY)
                && (allowed & all) == all
                && (any == 0L || (allowed & any) != 0L);
    }

    /** Whether everybody who passes label b passes label a — a says no more than b. */
    static boolean covers(long needA, long allA, long anyA, long needB, long allB, long anyB) {
        return step(needA) <= step(needB)
                && jump(needA) <= jump(needB)
                && down(needA) <= down(needB)
                && swimExit(needA) <= swimExit(needB)
                && maxHeight(needA) >= maxHeight(needB)
                && ((needA & NARROW) == 0 || (needB & NARROW) != 0)
                && (allA & ~allB) == 0
                && (anyA == 0L || anyB != 0L && (anyB & ~anyA) == 0);
    }

    // ---- building ----

    /**
     * <b>Collects edges</b> — labelled steps from a region to a region — keeping per pair of regions only labels that
     * do not cover each other, then lays them out by region. Reused: {@link #clear} between uses.
     */
    static final class Builder {
        private final Long2IntOpenHashMap pairs = new Long2IntOpenHashMap();
        private int[] pairFrom = new int[64];
        private int[] pairTo = new int[64];
        /** Per pair, its labels: {@link #MAX_LABELS} slots each. */
        private long[] needs = new long[64 * MAX_LABELS];

        private long[] alls = new long[64 * MAX_LABELS];
        private long[] anys = new long[64 * MAX_LABELS];
        private int[] labelCount = new int[64];
        /** Per pair: its steps' leaving places summed, and how many — the {@link #portal} is their average. */
        private int[] sumX = new int[64];

        private int[] sumZ = new int[64];
        private int[] sumFloor = new int[64];
        private int[] steps = new int[64];
        private int pairCount;

        Builder() {
            pairs.defaultReturnValue(-1);
        }

        void clear() {
            pairs.clear();
            pairCount = 0;
        }

        /**
         * A step from region {@code from} to region {@code to} with this label, leaving from {@code leaving} — a
         * {@link #portal}: {@link #leaving} in a section, {@link #carriedUp} in a coarse cell.
         */
        void add(int from, int to, long need, long all, long any, int leaving) {
            long key = (long) from << 32 | to;
            int pair = pairs.get(key);
            if (pair < 0) {
                pair = pairCount++;
                if (pair == pairFrom.length) {
                    int grown = pair * 2;
                    pairFrom = Arrays.copyOf(pairFrom, grown);
                    pairTo = Arrays.copyOf(pairTo, grown);
                    labelCount = Arrays.copyOf(labelCount, grown);
                    needs = Arrays.copyOf(needs, grown * MAX_LABELS);
                    alls = Arrays.copyOf(alls, grown * MAX_LABELS);
                    anys = Arrays.copyOf(anys, grown * MAX_LABELS);
                    sumX = Arrays.copyOf(sumX, grown);
                    sumZ = Arrays.copyOf(sumZ, grown);
                    sumFloor = Arrays.copyOf(sumFloor, grown);
                    steps = Arrays.copyOf(steps, grown);
                }
                pairs.put(key, pair);
                pairFrom[pair] = from;
                pairTo[pair] = to;
                labelCount[pair] = 0;
                sumX[pair] = 0;
                sumZ[pair] = 0;
                sumFloor[pair] = 0;
                steps[pair] = 0;
            }
            // every step, whatever its label: where the two regions meet, not where one way of crossing does
            sumX[pair] += portalX(leaving);
            sumZ[pair] += portalZ(leaving);
            sumFloor[pair] += portalFloor(leaving);
            steps[pair]++;
            int base = pair * MAX_LABELS;
            int count = labelCount[pair];
            for (int i = 0; i < count; i++) {
                if (covers(needs[base + i], alls[base + i], anys[base + i], need, all, any)) {
                    return;
                }
            }
            // the new one says no more than these: they go
            int kept = 0;
            for (int i = 0; i < count; i++) {
                if (!covers(need, all, any, needs[base + i], alls[base + i], anys[base + i])) {
                    needs[base + kept] = needs[base + i];
                    alls[base + kept] = alls[base + i];
                    anys[base + kept] = anys[base + i];
                    kept++;
                }
            }
            if (kept == MAX_LABELS) {
                // too many ways across that do not cover each other: one that says only what all of them say
                long mergedNeed = need;
                long mergedAll = all;
                long mergedAny = any;
                for (int i = 0; i < kept; i++) {
                    mergedNeed = loosest(mergedNeed, needs[base + i]);
                    mergedAll &= alls[base + i];
                    mergedAny = mergedAny == 0L || anys[base + i] == 0L ? 0L : mergedAny | anys[base + i];
                }
                needs[base] = mergedNeed;
                alls[base] = mergedAll;
                anys[base] = mergedAny;
                labelCount[pair] = 1;
                return;
            }
            needs[base + kept] = need;
            alls[base + kept] = all;
            anys[base + kept] = any;
            labelCount[pair] = kept + 1;
        }

        /** The edges by the region they leave from ({@code byFrom}) or the one they arrive at, for {@code regions}. */
        NavRegionLinks build(int regions, boolean byFrom) {
            if (pairCount == 0) {
                return NONE;
            }
            int[] start = new int[regions + 1];
            int total = 0;
            for (int p = 0; p < pairCount; p++) {
                start[(byFrom ? pairFrom[p] : pairTo[p]) + 1] += labelCount[p];
                total += labelCount[p];
            }
            for (int r = 0; r < regions; r++) {
                start[r + 1] += start[r];
            }
            int[] fill = Arrays.copyOf(start, regions);
            long[] edges = new long[total];
            tableCount = 0;
            // at most half full with a label an edge: never grown on the way, and never one a coarse cell's build
            // left as big cleared for a section's
            int wanted = Math.max(128, Integer.highestOneBit(2 * Math.min(total, MAX_TABLE) - 1) << 1);
            if (slots.length != wanted) {
                slots = new int[wanted];
            } else {
                Arrays.fill(slots, 0);
            }
            for (int p = 0; p < pairCount; p++) {
                int region = byFrom ? pairFrom[p] : pairTo[p];
                int other = byFrom ? pairTo[p] : pairFrom[p];
                if (other >= MAX_UNITS) {
                    throw new IllegalStateException("an edge to unit " + other + " of more than can be numbered");
                }
                int base = p * MAX_LABELS;
                int n = steps[p];
                long at = portal(
                        Math.round((float) sumX[p] / n),
                        Math.round((float) sumZ[p] / n),
                        Math.round((float) sumFloor[p] / n));
                for (int i = 0; i < labelCount[p]; i++) {
                    long label = intern(needs[base + i], alls[base + i], anys[base + i]);
                    edges[fill[region]++] = other | label << LABEL_SHIFT | at << PORTAL_SHIFT;
                }
            }
            return new NavRegionLinks(start, edges, Arrays.copyOf(table, 3 * tableCount));
        }

        /** The labels of the links being built, each once, by where they are in it. */
        private long[] table = new long[3 * 64];

        private int tableCount;
        /** Open-addressed over a label's three numbers: its place in the table and one, or 0 for none. */
        private int[] slots = new int[128];

        private int intern(long need, long all, long any) {
            int mask = slots.length - 1;
            int h = (int) HashCommon.mix(need * 31 + all * 961 + any) & mask;
            for (int at; (at = slots[h]) != 0; h = h + 1 & mask) {
                int i = 3 * (at - 1);
                if (table[i] == need && table[i + 1] == all && table[i + 2] == any) {
                    return at - 1;
                }
            }
            if (tableCount == MAX_TABLE) {
                // ⚠️ no room: the last one comes to say only what it and this both say — less than either, which
                // shows more within reach, never less
                int last = 3 * (MAX_TABLE - 1);
                table[last] = loosest(table[last], need);
                table[last + 1] &= all;
                table[last + 2] = table[last + 2] == 0L || any == 0L ? 0L : table[last + 2] | any;
                return MAX_TABLE - 1;
            }
            int label = tableCount++;
            if (3 * tableCount > table.length) {
                table = Arrays.copyOf(table, table.length * 2);
            }
            table[3 * label] = need;
            table[3 * label + 1] = all;
            table[3 * label + 2] = any;
            slots[h] = label + 1;
            return label;
        }

        /** The numbers both labels let through: the smaller need of each, the larger room. */
        private static long loosest(long a, long b) {
            return need(
                    Math.min(step(a), step(b)),
                    Math.min(jump(a), jump(b)),
                    Math.min(down(a), down(b)),
                    Math.min(swimExit(a), swimExit(b)),
                    Math.max(maxHeight(a), maxHeight(b)),
                    (a & NARROW) != 0 && (b & NARROW) != 0);
        }
    }
}
