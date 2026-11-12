package com.lowdragmc.entitystudio.core.navigation;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of {@link NavArea}s (doc 50 §5.10) — the built-in ground and moves, numbered first and always the same,
 * then whatever an add-on registers, in the order it does. A cell holds an area's number in six bits: 64 areas at
 * most, Unreal's {@code RECAST_MAX_AREAS}.
 *
 * <p>An area past the 64th is an {@link IllegalStateException} there and then: Unreal logs it and goes on without the
 * area, whose ground then stays walkable as if it were not there; here it is a mistake the add-on hears of before
 * anyone walks on it. Registering an id twice gives back the first. Registering late is allowed, as Unreal adds an
 * area class loaded late: a number never changes once given, and the block tag naming the new area is read the next
 * time the block table is built — the next data load.
 */
public final class NavAreas {

    /** How many areas a cell's six bits can tell apart. */
    public static final int MAX = 64;

    private static final Map<String, NavArea> BY_ID = new ConcurrentHashMap<>();
    /** Every area by number; replaced whole on each registration, so a search reading it never sees one half-added. */
    private static volatile NavArea[] numbered = new NavArea[0];
    /** {@link #numbered}'s priorities, replaced with it. */
    private static volatile int[] priorities = new int[0];

    // ---- ground: vanilla's PathType malus as the cost, 1 + malus; what a cell is, by priority ----

    /** Ground that is nothing else: below everything, so any area a block is given beats it. */
    public static final NavArea DEFAULT = register(
            NavArea.builder("entitystudio:default").priority(Integer.MIN_VALUE).color(0x20D020));
    /** Standing in water shallow enough to walk. Vanilla {@code WATER}. */
    public static final NavArea WATER =
            register(NavArea.builder("entitystudio:water").cost(9f).priority(79).color(0x3070FF));
    /** In lava. Vanilla {@code LAVA}: nothing walks here unless its filter says so. */
    public static final NavArea LAVA = register(NavArea.builder("entitystudio:lava")
            .cost(Float.POSITIVE_INFINITY)
            .priority(100)
            .color(0xFF2000));
    /** In fire or on something burning. Vanilla {@code DAMAGE_FIRE}. */
    public static final NavArea DAMAGE_FIRE = register(
            NavArea.builder("entitystudio:damage_fire").cost(17f).priority(90).color(0xFF5000));
    /** Next to something burning. Vanilla {@code DANGER_FIRE}. */
    public static final NavArea DANGER_FIRE = register(
            NavArea.builder("entitystudio:danger_fire").cost(9f).priority(80).color(0xFFA000));
    /** In a berry bush, on a cactus. Vanilla {@code DAMAGE_OTHER}: nothing walks here unless its filter says so. */
    public static final NavArea DAMAGE_OTHER = register(NavArea.builder("entitystudio:damage_other")
            .cost(Float.POSITIVE_INFINITY)
            .priority(99)
            .color(0xC00000));
    /** Next to one. Vanilla {@code DANGER_OTHER}. */
    public static final NavArea DANGER_OTHER = register(
            NavArea.builder("entitystudio:danger_other").cost(9f).priority(77).color(0xFFE000));
    /** In powder snow. Vanilla {@code POWDER_SNOW}: nothing walks here unless its filter says so. */
    public static final NavArea POWDER_SNOW = register(NavArea.builder("entitystudio:powder_snow")
            .cost(Float.POSITIVE_INFINITY)
            .priority(98)
            .color(0xFFFFFF));
    /** On honey. Vanilla {@code STICKY_HONEY}. */
    public static final NavArea STICKY_HONEY = register(
            NavArea.builder("entitystudio:sticky_honey").cost(9f).priority(78).color(0xD09000));
    /** In a cobweb — vanilla charges nothing for this; its slowness is the time it costs (doc 50 §4.9 ⑧). */
    public static final NavArea COBWEB =
            register(NavArea.builder("entitystudio:cobweb").priority(50).color(0xA0A0A0));
    /** By a wither rose, pointed dripstone. Vanilla {@code DAMAGE_CAUTIOUS}. */
    public static final NavArea CAUTIOUS =
            register(NavArea.builder("entitystudio:cautious").priority(40).color(0xFF40FF));
    /** Next to water. Vanilla {@code WATER_BORDER}. */
    public static final NavArea WATER_BORDER = register(
            NavArea.builder("entitystudio:water_border").cost(9f).priority(76).color(0x60B0FF));
    /** On a rail. */
    public static final NavArea RAIL =
            register(NavArea.builder("entitystudio:rail").priority(20).color(0x806040));
    /** On a shut trapdoor. Vanilla {@code DANGER_TRAPDOOR}. */
    public static final NavArea TRAPDOOR =
            register(NavArea.builder("entitystudio:trapdoor").priority(10).color(0x00C0A0));

    // ---- what a modifier gives (doc 60 §3.1) ----

    /**
     * Nobody goes here, whatever a filter says — Unreal's {@code NavArea_Null}, a nav modifier's default; a modifier of
     * it also closes the blocks it covers to bodies that fly or swim (a block given it by its tag shuts only its own
     * cells). Above every other ground: a big body with one column in it is in it.
     */
    public static final NavArea NULL = register(NavArea.builder("entitystudio:null")
            .cost(Float.POSITIVE_INFINITY)
            .flags(0)
            .priority(200)
            .color(0x101010));
    /**
     * Walkable at a cost nothing else comes near — Unreal's {@code NavArea_Obstacle}, what a dynamic obstacle gives: a
     * way round is taken whenever there is one. Above every ground whose cost is finite, under those nobody enters by
     * default — a big body half on lava is on lava.
     */
    public static final NavArea OBSTACLE = register(NavArea.builder("entitystudio:obstacle")
            .cost(1_000_000f)
            .priority(95)
            .color(0x804020));

    // ---- moves, on top of the ground's cost, and the two situations a body is in instead of the ground (a doorway,
    // the bottom of deep water); what a body must be able to do for each ----

    /** A jump onto something higher. */
    public static final NavArea JUMP =
            register(NavArea.builder("entitystudio:jump").move());
    /** A drop that is fallen rather than walked. */
    public static final NavArea DROP =
            register(NavArea.builder("entitystudio:drop").move());
    /** A move up or down a ladder, or off its top. */
    public static final NavArea CLIMB =
            register(NavArea.builder("entitystudio:climb").move().requires(NavCapabilities.CLIMB));
    /** A move through deep water, at its surface. */
    public static final NavArea SWIM =
            register(NavArea.builder("entitystudio:swim").move().requires(NavCapabilities.SWIM));
    /** A door opened by hand and walked through — vanilla's {@code canOpenDoors}, which needs {@code canPassDoors}. */
    public static final NavArea DOOR = register(NavArea.builder("entitystudio:door")
            .move()
            .requires(NavCapabilities.OPEN_DOORS, NavCapabilities.PASS_DOORS));
    /** A fence gate opened and walked through. */
    public static final NavArea GATE =
            register(NavArea.builder("entitystudio:gate").move().requires(NavCapabilities.OPEN_GATES));
    /**
     * In a doorway — a door's block, open or opened on the way: vanilla's {@code canPassDoors}. A situation, not ground
     * a block gives ({@code NavPathfinder#situations}): a body there pays its cost unless the ground is dearer, and its
     * entering cost on stepping in, whatever the ground.
     */
    public static final NavArea DOORWAY =
            register(NavArea.builder("entitystudio:doorway").move().requires(NavCapabilities.PASS_DOORS));
    /**
     * Walking the bottom of water deep enough to swim in, by a body that does not swim there — a situation the same
     * way: its cost unless the water is dearer, its entering cost on going in.
     */
    public static final NavArea UNDERWATER =
            register(NavArea.builder("entitystudio:underwater").move().requires(NavCapabilities.WALK_UNDERWATER));

    private NavAreas() {}

    /**
     * Registers an area, or gives back the one already under its id.
     *
     * @throws IllegalArgumentException for an id that is not {@code namespace:path} — its block tag is named after it
     * @throws IllegalStateException    past the {@value #MAX}th
     */
    public static synchronized NavArea register(NavArea.Builder builder) {
        NavArea existing = BY_ID.get(builder.id());
        if (existing != null) {
            return existing;
        }
        if (!NavIds.valid(builder.id())) {
            throw new IllegalArgumentException("navigation area '" + builder.id() + "': not a namespace:path id");
        }
        NavArea[] areas = numbered;
        if (areas.length >= MAX) {
            throw new IllegalStateException("navigation area '" + builder.id() + "': there are " + MAX
                    + " already, the most a cell can tell apart");
        }
        NavArea area = builder.build(areas.length);
        NavArea[] grown = Arrays.copyOf(areas, areas.length + 1);
        grown[areas.length] = area;
        int[] ranks = Arrays.copyOf(priorities, areas.length + 1);
        ranks[areas.length] = area.priority();
        // by number first, then by id: whoever finds it by id finds it by its number too
        priorities = ranks;
        numbered = grown;
        BY_ID.put(area.id(), area);
        return area;
    }

    /** How many areas there are. */
    public static int count() {
        return numbered.length;
    }

    /**
     * Every area's {@link NavArea#priority}, by number — read on the section builder's and the search's hottest paths,
     * once a call rather than an area at a time. Shared and never written once published: callers must not write it.
     */
    static int[] priorities() {
        return priorities;
    }

    /** Area number {@code area}'s priority from {@code priorities} — the lowest for a number nobody has. */
    static int priority(int[] priorities, int area) {
        return area >= 0 && area < priorities.length ? priorities[area] : Integer.MIN_VALUE;
    }

    /** Area number {@code index}; {@link #DEFAULT} for a number nobody has. */
    public static NavArea byIndex(int index) {
        NavArea[] areas = numbered;
        return index >= 0 && index < areas.length ? areas[index] : DEFAULT;
    }

    /**
     * Whether {@code area} may be what opening a door or gate is (doc 50 §5.10): a kind of move — the search's
     * estimate allows for every one — that is walked, as a door is, so not swimming, whose estimate is at swimming's
     * pace; and not one of the two situations, which are where a body is rather than a step it takes.
     */
    public static boolean isOpening(NavArea area) {
        return area.isMove() && area != SWIM && area != DOORWAY && area != UNDERWATER;
    }

    @Nullable
    public static NavArea byId(String id) {
        return BY_ID.get(id);
    }

    /** Every area, in number order. */
    public static List<NavArea> all() {
        return List.of(numbered);
    }
}
