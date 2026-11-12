package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * <b>How a block's top rises as a body walks onto it, per side</b> — what makes a stair walkable
 * from the front and a jump from the back (doc 50 §4.4).
 *
 * <p>A block's top is not always one height. A bottom stair is 0.5 on its front half and 1 on its back
 * half; a body stepping on from the front meets two rises of 0.5, which a step height of 0.6 takes, and
 * from the back or a side meets one rise of 1, which takes a jump. Vanilla records only the highest
 * point, so every stair is a jump and mobs hop up staircases.
 *
 * <p>Per side, two numbers, both in sixteenths:
 *
 * <ul>
 *   <li><b>entry low</b> — how far below the top the first part of the shape a body meets from that
 *       side is. 8 for a stair's front, 0 for its back.</li>
 *   <li><b>max inner rise</b> — the largest single rise after that, walking across. 8 for a stair's
 *       front, 0 for anything flat.</li>
 * </ul>
 *
 * <p>Entering a cell whose floor is {@code F} from a floor {@code Fn} on side {@code s}, the largest
 * single rise is {@code max(F − entryLow(s) − Fn, maxInnerRise(s))}.
 *
 * <p>Profile 0 is "flat": entry low 0 and no inner rise on every side, which is most blocks. The rest are
 * interned, so two stairs facing the same way share one.
 *
 * <p>Sides are indexed as {@link #NORTH} (−z), {@link #SOUTH} (+z), {@link #WEST} (−x), {@link #EAST} (+x)
 * — the side of the block a body comes in through.
 */
public final class NavEntryProfiles {

    public static final int NORTH = 0;
    public static final int SOUTH = 1;
    public static final int WEST = 2;
    public static final int EAST = 3;

    /** The most profiles a table holds; a block past it is treated as flat (its highest point counts). */
    public static final int CAPACITY = 1 << 12;

    private final long[] profiles;

    private NavEntryProfiles(long[] profiles) {
        this.profiles = profiles;
    }

    public int size() {
        return profiles.length;
    }

    /** Entry low on {@code side} of profile {@code id}, in sixteenths. */
    public int entryLow(int id, int side) {
        return (int) (profiles[id] >>> (side * 10)) & 31;
    }

    /** Max inner rise on {@code side} of profile {@code id}, in sixteenths. */
    public int maxInnerRise(int id, int side) {
        return (int) (profiles[id] >>> (side * 10 + 5)) & 31;
    }

    /**
     * <b>The packed form of one profile</b>: per side, entry low then max inner rise, five bits each.
     * Zero is flat.
     */
    public static long pack(int[] entryLow, int[] maxInnerRise) {
        long packed = 0;
        for (int side = 0; side < 4; side++) {
            packed |= ((long) (entryLow[side] & 31)) << (side * 10);
            packed |= ((long) (maxInnerRise[side] & 31)) << (side * 10 + 5);
        }
        return packed;
    }

    /**
     * <b>Works a profile out from a shape's top heights</b>, sampled on a 16 × 16 grid.
     *
     * <p>{@code tops[z * 16 + x]} is the highest point of the shape over that pixel column in
     * sixteenths, or −1 where nothing of the shape is above it. Walking in from a side, the rows are
     * taken from that edge inward: the first row the shape reaches decides the entry, and every later
     * row that is higher than all before it is one more rise.
     *
     * <p>⚠️ A row the shape does not reach is a hole, not a floor at the block's bottom: a honey block
     * is inset by a pixel, and a body coming in from a lower slab meets its 15/16 top, not a step at
     * the block's base. Treating an empty edge row as height 0 would claim a rise that is not there.
     */
    public static long profileOf(int[] tops) {
        int top = -1;
        for (int t : tops) {
            top = Math.max(top, t);
        }
        if (top <= 0) {
            return 0L;
        }
        int[] entryLow = new int[4];
        int[] innerRise = new int[4];
        for (int side = 0; side < 4; side++) {
            int running = -1;
            int maxInc = 0;
            int first = -1;
            for (int row = 0; row < 16; row++) {
                int rowMax = -1;
                for (int across = 0; across < 16; across++) {
                    int x;
                    int z;
                    switch (side) {
                        case NORTH -> {
                            z = row;
                            x = across;
                        }
                        case SOUTH -> {
                            z = 15 - row;
                            x = across;
                        }
                        case WEST -> {
                            x = row;
                            z = across;
                        }
                        default -> {
                            x = 15 - row;
                            z = across;
                        }
                    }
                    rowMax = Math.max(rowMax, tops[z * 16 + x]);
                }
                if (rowMax < 0) {
                    continue;
                }
                if (first < 0) {
                    first = rowMax;
                    running = rowMax;
                } else if (rowMax > running) {
                    maxInc = Math.max(maxInc, rowMax - running);
                    running = rowMax;
                }
            }
            entryLow[side] = first < 0 ? 0 : top - first;
            innerRise[side] = maxInc;
        }
        return pack(entryLow, innerRise);
    }

    /** <b>Collects profiles while a table is being built</b>, sharing equal ones. */
    public static final class Interner {
        private final LongArrayList list = new LongArrayList();
        private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();

        public Interner() {
            list.add(0L);
            index.put(0L, 0);
            index.defaultReturnValue(-1);
        }

        /** @return the id, or 0 (flat) when the table is full */
        public int intern(long packed) {
            int found = index.get(packed);
            if (found >= 0) {
                return found;
            }
            if (list.size() >= CAPACITY) {
                return 0;
            }
            int id = list.size();
            list.add(packed);
            index.put(packed, id);
            return id;
        }

        public NavEntryProfiles build() {
            return new NavEntryProfiles(list.toLongArray());
        }
    }

    private static final NavEntryProfiles FLAT = new NavEntryProfiles(new long[] {0L});

    /** A table with only the flat profile — what a builder sees before any real table exists, and what an empty section carries. */
    public static NavEntryProfiles flatOnly() {
        return FLAT;
    }
}
