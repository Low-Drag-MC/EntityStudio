package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>What one block state means to ground navigation</b>, packed in a {@code long} — layer L0 of
 * doc 50 §4.2.
 *
 * <p>Worked out once per block state by {@code NavBlockTable} and read by {@link NavSectionBuilder}
 * for every position of every section it builds, so it is a table lookup on the hottest path
 * navigation has.
 *
 * <h2>⚠️ Everything the builder reads about a block is in here</h2>
 *
 * <p>Not most of it — all of it, including the axis a door is gone through along and a fluid's height. That is
 * what lets a block change be skipped by comparing two numbers: a redstone wire changing power, a
 * crop growing, a leaf counting its distance to a log all change the block state and none of them
 * changes a single bit here, so none of them costs a section rebuild. A builder that started reading
 * a property from the state itself would make that comparison silently wrong.
 *
 * <h2>Layout</h2>
 *
 * <table>
 *   <tr><th>bits</th><th>what</th></tr>
 *   <tr><td>0–4</td><td>collision top, in sixteenths (a fence is 24)</td></tr>
 *   <tr><td>5–9</td><td>collision bottom, in sixteenths (a top slab is 8)</td></tr>
 *   <tr><td>10–14</td><td>{@linkplain #kind kind}</td></tr>
 *   <tr><td>15–16</td><td>{@linkplain #fluid fluid}</td></tr>
 *   <tr><td>17–21</td><td>fluid height, in sixteenths of this block</td></tr>
 *   <tr><td>22–24</td><td>danger to a neighbour, by severity ({@link #DANGER_FIRE} worst)</td></tr>
 *   <tr><td>25–26</td><td>horizontal facing — Minecraft's 2D data value: south, west, north, east</td></tr>
 *   <tr><td>27–33</td><td>{@link #OPEN}, {@link #UPPER}, {@link #HINGE_RIGHT}, {@link #BY_HAND},
 *       {@link #FULL}, {@link #DYNAMIC}, {@link #COLLIDES}</td></tr>
 *   <tr><td>34–39</td><td>slowdown: {@code (1 − speed factor) × 64}</td></tr>
 *   <tr><td>40–51</td><td>entry profile ({@link NavEntryProfiles}); 0 = a flat top</td></tr>
 *   <tr><td>52</td><td>{@link #LADDER}</td></tr>
 *   <tr><td>53–59</td><td>the block's own {@linkplain #area area}, by number + 1; 0 = none (doc 50 §5.10) — for a
 *       {@link #DOOR} or {@link #GATE}, the area of opening it when it is not the built-in one of its kind</td></tr>
 *   <tr><td>63</td><td>{@link #UNKNOWN}</td></tr>
 * </table>
 */
public final class NavBlockInfo {

    private NavBlockInfo() {
    }

    // ---- kinds: what the builder does with the block ----

    /** Nothing at all. */
    public static final int AIR = 0;
    /** Something with a collision shape and no other meaning: stone, a slab, a chest, a cactus' cousins. */
    public static final int SOLID = 1;
    /** Not air, but nothing collides with it: grass, a torch, a sign, a pressure plate, a snow layer of one. */
    public static final int PLANT = 2;
    /** A door, either half. A body can be in it when it is open or when it can open it. */
    public static final int DOOR = 3;
    /** A fence gate: a 1.5-tall barrier shut, nothing at all open. */
    public static final int GATE = 4;
    /** A trapdoor: a floor shut on the bottom, a ceiling shut on top, a wall panel open. */
    public static final int TRAPDOOR = 5;
    /** A ladder, a vine — something a body climbs while standing in it. */
    public static final int CLIMBABLE = 6;
    /** Scaffolding: climbed from inside, stood on from above. */
    public static final int SCAFFOLDING = 7;
    /** A fence or a wall: 1.5 tall, so nothing that cannot jump that high gets over it. */
    public static final int FENCE = 8;
    public static final int LEAVES = 9;
    public static final int RAIL = 10;
    public static final int COBWEB = 11;
    /** Powder snow: nothing collides with it, so a body that walks onto it sinks. */
    public static final int POWDER_SNOW = 12;
    public static final int HONEY = 13;
    /** Burns what is in it or on it: fire, lava, magma, a lit campfire. */
    public static final int BURNING = 14;
    /** Hurts what touches it otherwise: a cactus, a sweet berry bush. */
    public static final int DAMAGING = 15;
    /** Hurts only the careless: a wither rose, pointed dripstone — vanilla's {@code DAMAGE_CAUTIOUS}. */
    public static final int CAUTIOUS = 16;
    /**
     * Nothing collides with it, and a mod's path type hook says to keep out of it all the same
     * ({@code BLOCKED} from {@code getBlockPathType}): neither stood in, stood on, nor walked through.
     */
    public static final int AVOID = 17;

    // ---- fluids ----

    public static final int FLUID_NONE = 0;
    public static final int FLUID_WATER = 1;
    public static final int FLUID_LAVA = 2;

    // ---- danger to a neighbour, by severity: the builder keeps the worst of 24 ----

    public static final int DANGER_NONE = 0;
    public static final int DANGER_WATER = 1;
    public static final int DANGER_CAUTIOUS = 2;
    public static final int DANGER_OTHER = 3;
    public static final int DANGER_FIRE = 4;

    // ---- layout ----

    private static final int TOP_SHIFT = 0;
    private static final int BOTTOM_SHIFT = 5;
    private static final int KIND_SHIFT = 10;
    private static final int FLUID_SHIFT = 15;
    private static final int FLUID_HEIGHT_SHIFT = 17;
    private static final int DANGER_SHIFT = 22;
    private static final int FACING_SHIFT = 25;
    private static final int SLOW_SHIFT = 34;
    private static final int PROFILE_SHIFT = 40;
    /** An area an add-on gave the block (doc 50 §5.10), its number plus one in seven bits; 0 for none. */
    private static final int AREA_SHIFT = 53;

    /** A door, gate or trapdoor that is open. */
    public static final long OPEN = 1L << 27;
    /** A door's upper half; a trapdoor on the top half of its block. */
    public static final long UPPER = 1L << 28;
    /** A door hinged on its right. */
    public static final long HINGE_RIGHT = 1L << 29;
    /** A door a hand can open — not an iron one, which only redstone opens. */
    public static final long BY_HAND = 1L << 30;
    /** A full cube of collision. */
    public static final long FULL = 1L << 31;
    /**
     * ⚠️ <b>Not a property of the state alone</b>: a block whose shape or path type depends on where it
     * is (a mod's override of the path type hooks, a dynamic shape this table does not special-case).
     * Such a position is worked out at its position, on the server thread, when its section is
     * snapshotted — never from this table.
     */
    public static final long DYNAMIC = 1L << 32;
    /** The collision shape is not empty. */
    public static final long COLLIDES = 1L << 33;
    /**
     * A ladder — the one climbable an open trapdoor of the same facing above it makes climbable too
     * (NeoForge's {@code makesOpenTrapdoorAboveClimbable}); its facing is in the facing bits.
     */
    public static final long LADDER = 1L << 52;
    /**
     * Outside anything known — a neighbouring chunk that is not loaded. Never a property of a block
     * state; only a snapshot answers it.
     */
    public static final long UNKNOWN = 1L << 63;

    /** What a position above the build height, or below the floor of the world, is. */
    public static final long OUT_OF_WORLD = 0L;

    // ---- writing ----

    public static long of(int kind, int top16, int bottom16) {
        return ((long) clamp(top16, 0, 31) << TOP_SHIFT)
                | ((long) clamp(bottom16, 0, 16) << BOTTOM_SHIFT)
                | ((long) kind << KIND_SHIFT);
    }

    public static long withFluid(long info, int fluid, int height16) {
        return (info & ~(3L << FLUID_SHIFT) & ~(31L << FLUID_HEIGHT_SHIFT))
                | ((long) fluid << FLUID_SHIFT)
                | ((long) clamp(height16, 0, 16) << FLUID_HEIGHT_SHIFT);
    }

    public static long withDanger(long info, int danger) {
        return (info & ~(7L << DANGER_SHIFT)) | ((long) danger << DANGER_SHIFT);
    }

    /** @param facing Minecraft's horizontal 2D data value: 0 south, 1 west, 2 north, 3 east */
    public static long withFacing(long info, int facing) {
        return (info & ~(3L << FACING_SHIFT)) | ((long) (facing & 3) << FACING_SHIFT);
    }

    /** @param speedFactor what the block multiplies a body's speed by; 1 for most */
    public static long withSpeed(long info, float speedFactor) {
        int slow = clamp(Math.round((1f - speedFactor) * 64f), 0, 63);
        return (info & ~(63L << SLOW_SHIFT)) | ((long) slow << SLOW_SHIFT);
    }

    public static long withProfile(long info, int profile) {
        return (info & ~(0xFFFL << PROFILE_SHIFT)) | ((long) (profile & 0xFFF) << PROFILE_SHIFT);
    }

    /**
     * The block given area number {@code area} of its own — by its tag (doc 50 §5.10), or for a door or gate the area
     * of opening it, an add-on's; −1 for none.
     */
    public static long withArea(long info, int area) {
        return (info & ~(127L << AREA_SHIFT)) | ((long) (area < 0 ? 0 : (area + 1) & 127) << AREA_SHIFT);
    }

    // ---- reading ----

    public static int top(long info) {
        return (int) (info >>> TOP_SHIFT) & 31;
    }

    public static int bottom(long info) {
        return (int) (info >>> BOTTOM_SHIFT) & 31;
    }

    public static int kind(long info) {
        return (int) (info >>> KIND_SHIFT) & 31;
    }

    public static int fluid(long info) {
        return (int) (info >>> FLUID_SHIFT) & 3;
    }

    public static int fluidHeight(long info) {
        return (int) (info >>> FLUID_HEIGHT_SHIFT) & 31;
    }

    public static int danger(long info) {
        return (int) (info >>> DANGER_SHIFT) & 7;
    }

    public static int facing(long info) {
        return (int) (info >>> FACING_SHIFT) & 3;
    }

    /** {@code (1 − speed factor) × 64}: 0 for most blocks, 38 for soul sand. */
    public static int slow(long info) {
        return (int) (info >>> SLOW_SHIFT) & 63;
    }

    public static int profile(long info) {
        return (int) (info >>> PROFILE_SHIFT) & 0xFFF;
    }

    /**
     * The number of the area the block has of its own; −1 for none — ground the built-in rules make of it. A door's or
     * gate's is the area of opening it ({@link NavSection#opening}), never ground.
     */
    public static int area(long info) {
        return ((int) (info >>> AREA_SHIFT) & 127) - 1;
    }

    public static boolean has(long info, long flag) {
        return (info & flag) != 0;
    }

    public static boolean isUnknown(long info) {
        return (info & UNKNOWN) != 0;
    }

    // ---- what the builder asks ----

    /**
     * <b>A body can stand inside this block</b> — its collision, if any, is out of the way or is a
     * door the search decides about.
     *
     * <p>No collision at all, or one of the kinds a body stands in on purpose: a ladder's panel, a door or a
     * shut gate (whether this body may pass is the search's question, per agent), scaffolding.
     *
     * <p>⚠️ Not an open trapdoor: its panel stands full height along one edge, and a body 0.8 wide centred
     * in the block meets it. Open trapdoors are railings as often as they are hatches; the one hatch a body
     * does go through — open over a ladder of the same facing — is the builder's special case, not this.
     * Not a full block either, whatever it says it is: nothing stands inside a full cube.
     */
    public static boolean isBodyPassable(long info) {
        if (isUnknown(info)) {
            return false;
        }
        if ((info & COLLIDES) == 0) {
            return kind(info) != AVOID;
        }
        return switch (kind(info)) {
            case DOOR, GATE -> true;
            case CLIMBABLE, SCAFFOLDING -> (info & FULL) == 0;
            default -> false;
        };
    }

    /**
     * <b>This block's top is something to stand on</b>, and how high it is, in sixteenths of its own
     * height — or −1.
     *
     * <p>What collides and is not stood in: every solid, a fence (24), a shut gate (24), scaffolding
     * (16, stood on from above), a shut trapdoor. A door is not one — nobody paths over the top of a
     * door.
     */
    public static int supportTop(long info) {
        if (isUnknown(info) || (info & COLLIDES) == 0) {
            return -1;
        }
        return switch (kind(info)) {
            case DOOR, POWDER_SNOW, COBWEB -> -1;
            case CLIMBABLE -> (info & FULL) != 0 ? top(info) : -1;
            case GATE -> (info & OPEN) != 0 ? -1 : top(info);
            case TRAPDOOR -> (info & OPEN) != 0 ? -1 : top(info);
            default -> top(info);
        };
    }

    /**
     * <b>A floor inside this block</b>: its collision stops short of its top — a bottom slab, a carpet, a
     * snow layer, a bed, a chest, a shut bottom trapdoor, and the ones that float (a big dripleaf, a hanging
     * lantern): a body's box rests on whatever top is under it. A body stands in this block, on that top.
     */
    public static boolean isFloorInside(long info) {
        if (isUnknown(info) || (info & COLLIDES) == 0 || isBodyPassable(info)) {
            return false;
        }
        int top = top(info);
        return top > 0 && top < 16;
    }

    /**
     * <b>Where this block starts getting in the way of a head</b>, in sixteenths of its height — or −1
     * when it never does.
     *
     * <p>A shut gate is passable for the feet of an agent that opens it, and a head still meets it: over a
     * cell, it is a ceiling.
     */
    public static int obstructionBottom(long info) {
        if (isUnknown(info)) {
            return -1;
        }
        if (kind(info) == GATE && (info & OPEN) == 0 && (info & COLLIDES) != 0) {
            return bottom(info);
        }
        if (kind(info) == AVOID) {
            return 0;
        }
        if (isBodyPassable(info)) {
            return -1;
        }
        return bottom(info);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
