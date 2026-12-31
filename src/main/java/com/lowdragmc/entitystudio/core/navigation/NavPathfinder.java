package com.lowdragmc.entitystudio.core.navigation;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Arrays;
import java.util.BitSet;
import java.util.random.RandomGenerator;
import org.jetbrains.annotations.Nullable;

/**
 * A* over the cells of published sections (doc 50 §5.2). Pure: it reads {@link NavSection}s through a
 * {@link NavSectionSource} and knows nothing about Minecraft.
 *
 * <p>One instance per thread; it keeps its scratch between searches and allocates nothing while searching except
 * what a search touches for the first time (a section's scratch arrays, once, then reused). It lets go of every
 * section and source it read when a question is answered.
 *
 * <p>Nodes: a node is a cell, its section's slot in this search and its index in that section packed as
 * {@code slot << 12 | index}. Each section the search touches gets a slot and arrays as long as its cell count — g,
 * parent, the move that reached it, where the body stands, open / closed. Section key → slot is a hash map behind a
 * small direct-mapped cache, so a column read is a cache hit nearly always.
 *
 * <p>Moves, per side: a body standing at floor {@code S} moves into the next column in up to two ways. Not one
 * "highest floor within reach": that hid the cell a walking body actually enters — a shut gate's own cell under its
 * top, a ladder's foot under its next rung, the room under a slab a short body walks beneath.
 *
 * <ol>
 *   <li>Walking onto the highest cell no higher than a step up, or up a stair's front ({@link NavEntryProfiles});
 *       higher cells are passed over, and whatever is under the one walked into is not looked at. It must have room
 *       for the body at the height it comes in at; no room is a wall. Lower than a step down is a drop — but walked,
 *       down a stair's front.</li>
 *   <li>Jumping onto the highest cell within a jump that is more than a step up — or, holding a ladder, climbing up
 *       and over onto one up to a block and a step up.</li>
 * </ol>
 *
 * <p>Swimming, the walk reaches higher: onto dry ground with a floor up to the body's {@link NavAgent#swimExit16} —
 * climbing out onto a bank, a walk that costs a jump's air time. A follower does it by swimming on at the bank and up.
 *
 * <p>Climbing is also vertical, between a ladder's cells, and down into one from the cell above it (the top of a
 * scaffolding tower).
 *
 * <p>Water, for this body: water deep enough to swim in is at the surface for a body whose head is out of it and under
 * it for one whose head is not. A swimmer swims at the surface — entering deep water low down it comes up there; a
 * body that walks underwater walks the bottom; one that does neither keeps out. A swimmer leaves water onto dry ground
 * up to its {@link NavAgent#swimExit16} above it — a bank level with the water, climbed out of it as vanilla's swimmer
 * does (doc 50 §4.10 ②).
 *
 * <p>Doors, as vanilla ({@code WalkNodeEvaluator}): a shut wooden door needs a body that opens doors and passes them,
 * an open one a body that passes them, an iron one is a wall; a shut gate needs a body that opens gates, an open one
 * has nothing to collide with. A shut door or gate is only ever walked into — that is the {@link NavPath#DOOR} point a
 * follower opens it at — never jumped or dropped at; a doorway is passed along its axis.
 *
 * <p>Big bodies ({@link Footprint}): a body wider than a block stands on the highest floor under its footprint; the
 * columns within a step of it are its footing, the lower ones it hangs over — room over them, nothing hanging into it,
 * no deeper than it drops. It moves by the same rules a body a block wide does — stairs, jumps from dry ground, drops,
 * swimming and climbing out onto a bank — and swims with all of its footing in water it swims, wades with some of it;
 * it neither climbs nor uses doorways. Each height it stands at over a cell is a place of its own ({@link #stateAt}).
 *
 * <p>Ground not built yet (doc 50 §5.8): navigation is built round what finds paths, so a goal may lie in ground
 * nobody has built — which is not ground known to have no floor: such a goal is headed for, not refused
 * ({@link Status#NO_END} is for built ground only). A goal in such ground, or one a search in built ground cannot reach
 * whose section is next to such ground, is searched for by taking what is not built as walkable — Koenig and
 * Likhachev's free-space assumption: each section not built a single stand-in node, a section's walk apart, entered
 * from a built cell whose next column is in one at its own height. The way found is followed as far as the built
 * ground goes ({@link NavPath#isFrontier}); built further, it is looked at again. So a wall longer than the built
 * ground round a body is gone round, along it, as it is found — not given up at the foot of.
 */
public final class NavPathfinder {

    public enum Status {
        /** The path reaches the goal. */
        SUCCESS,
        /** It stops where it got closest: the goal is out of reach, or the node budget or cost limit ran out. */
        PARTIAL,
        /** The goal is out of reach and the query allows no partial path ({@code bAllowPartialPaths}). */
        FAIL,
        /** The start is on no cell a body could stand in. */
        NO_START,
        /** The goal is on no cell, and the query requires that it be ({@code bRequireNavigableEndLocation}). */
        NO_END,
        /** The start's section is not built. */
        START_UNKNOWN,
        /**
         * The question could not be answered — the navigation data went away, or a fault (Unreal's
         * {@code ENavigationQueryResult::Error}). Asking again will not help.
         */
        ERROR
    }

    /**
     * A search's answer: how it ended, and the path (null when there is none).
     *
     * @param explored what the search went through, when the query asked ({@link NavPathQuery#recordExplored}); null
     *                 otherwise, and for a search that never started
     * @param uses     what the search went by on its way to this answer, {@code USED_*} bits — none: cell by cell through
     *                 built ground alone
     */
    public record Result(Status status, NavPath path, boolean metUnknown, @Nullable NavSearchTrace explored, int uses) {

        public Result(Status status, NavPath path, boolean metUnknown, @Nullable NavSearchTrace explored) {
            this(status, path, metUnknown, explored, 0);
        }

        public Result(Status status, NavPath path, boolean metUnknown) {
            this(status, path, metUnknown, null, 0);
        }

        public static Result of(Status status, boolean metUnknown) {
            return new Result(status, null, metUnknown);
        }

        /** The same answer with another path — straightened — and what the search went through kept. */
        public Result withPath(NavPath path) {
            return new Result(status, path, metUnknown, explored, uses);
        }

        Result withUses(int uses) {
            return new Result(status, path, metUnknown, explored, uses);
        }
    }

    // ---- what a search went by (Result.uses): counted, so whether the region graph answers is measured, not guessed

    /** The region graph showed the goal out of reach. */
    public static final int USED_PROVEN_UNREACHABLE = 1;
    /** The goal sealed off: gone for the nearest place the body can come instead. */
    public static final int USED_NEAREST = 1 << 1;
    /** Narrowed to a corridor through the sections' regions. */
    public static final int USED_CORRIDOR = 1 << 2;
    /** That corridor found under a coarser level's — the levels above the sections' regions. */
    public static final int USED_COARSE = 1 << 3;
    /** Along the corridor a leg at a time. */
    public static final int USED_LEGS = 1 << 4;
    /** On through ground not built yet. */
    public static final int USED_UNBUILT = 1 << 5;
    /** A corridor gone through short of the goal, and searched again without it. */
    public static final int USED_AGAIN = 1 << 6;

    public static final int USES = 7;

    /** What the search running has gone by so far — see {@link Result#uses}. */
    private int uses;

    private static final float SQRT2 = (float) Math.sqrt(2.0);
    /** A one-block jump's air time beyond walking the same distance, and a little more, so stairs are preferred. */
    private static final float JUMP_EXTRA = 6f;
    /** Opening a door. */
    private static final float DOOR_EXTRA = 5f;
    /** How wide a doorway is clear, in sixteenths: a door's panel is 3 thick. */
    static final int DOORWAY = 13;
    /** Our mover's gravity, blocks per second squared (doc 50 R5). */
    private static final float GRAVITY = 32f;
    /** Near enough the goal: within the acceptance radius across, and within this much up or down. */
    private static final int ACCEPT_HEIGHT = 16;
    /** The most octile distance a point within a disc of radius 1 can be from its centre: 1 / cos 22.5°. */
    private static final double OCTILE_DISC = 1.0824;
    /**
     * The estimate a hair over the truth, so that of the many equally short ways across open ground — every order of
     * diagonal and straight steps costs the same — the one already nearest the goal is taken up first. Without it a
     * search across open ground expanded the whole parallelogram between start and goal: 2775 nodes for a 115-block
     * line, 1.2 ms (doc 50 §5.7). The cost is a path at most 1/1024 dearer than the best — Unreal's Detour scales its
     * estimate by 0.999 the other way, but its nodes are polygons and have no such ties.
     */
    private static final float TIE_BREAK = 1f + 1f / 1024f;
    /**
     * The largest accept radius whose columns the estimate measures to one by one — a dozen or so, scanned on every
     * node opened; past it, to the disc's edge.
     */
    private static final double LISTED_RADIUS = 2.0;
    /** Room for them all: the columns within {@link #LISTED_RADIUS}, and the goal node's own. */
    private static final int MAX_TARGETS = 32;
    /**
     * A node that stands for a whole section not built yet, in a search that goes on through such ground (doc 50
     * §5.8): {@code VIRTUAL | its number}. Real nodes never set this bit — a search touches nowhere near 2¹⁸ sections.
     */
    private static final int VIRTUAL = 1 << 30;
    /** The goal, reached through ground not built yet. */
    private static final int WAY_ON = Integer.MAX_VALUE;
    /**
     * How many sections beyond the box round the start and the goal a search may go through ground not built yet —
     * at least; as many as they are apart when that is more, room to go round what lies between. Past it, nobody knows
     * on purpose: a goal walled in is not looked for all over the world. (Half as many was too few: a wall with its gap
     * three sections off to the side was given up at — the field test in {@code NavigationMazeGameTest}.)
     */
    private static final int UNKNOWN_MARGIN = 4;
    /**
     * How many times the filter's node budget a search going on through ground not built yet may expand. The way
     * round a long wall leads away from the goal before it comes back, so every built cell the guess would cost less
     * through is gone through first — the ground built round a body is a few thousand of them (radius 32 and the
     * sections round it), past the budget, and the search settled for the wall's foot, a body walked back to it from
     * half way round (the field test in {@code NavigationMazeGameTest}). Weighing the estimate (weighted A*) did not
     * help: the way round is the one it weighs worst.
     */
    private static final int OPTIMISTIC_NODES = 4;

    /** A situation ({@link #situations}): in a doorway. */
    private static final int IN_DOORWAY = 1;
    /** A situation: walking the bottom of water deep enough to swim in. */
    private static final int UNDER = 1 << 1;
    /** {@link #arrived}: the ground in the low six bits, the situations above them. */
    private static final int ARRIVED_GROUND = 63;

    private static final int ARRIVED_SITUATIONS = 6;

    // the built-in moves' areas, by number — fixed, registered first (NavAreas)
    private static final int JUMP_AREA = NavAreas.JUMP.index();
    private static final int DROP_AREA = NavAreas.DROP.index();
    private static final int CLIMB_AREA = NavAreas.CLIMB.index();
    private static final int SWIM_AREA = NavAreas.SWIM.index();
    private static final int DOOR_AREA = NavAreas.DOOR.index();
    private static final int GATE_AREA = NavAreas.GATE.index();
    private static final int DOORWAY_AREA = NavAreas.DOORWAY.index();
    private static final int UNDERWATER_AREA = NavAreas.UNDERWATER.index();

    static final int DRY = 0;
    static final int SURFACE = 1;
    static final int SUBMERGED = 2;

    private static final int FREE = 0;
    private static final int OPENS = 1;
    private static final int BLOCKED = 2;

    private static final int NONE = -1;
    private static final int UNKNOWN = -2;
    private static final int UNKNOWN_SLOT = -2;

    private static final byte UNSEEN = 0;
    private static final byte OPEN = 1;
    private static final byte CLOSED = 2;
    /**
     * Open, and let go of where a leg ended ({@link #onAlongLegs}): opened as if unseen once the search comes to it again,
     * not counted again; taken up as it was if the legs come to a dead end ({@link #takeUpDropped}).
     */
    private static final byte DROPPED = 3;

    private NavSectionSource source;
    private NavAgent agent;
    private NavQueryFilter filter;
    /** Per area number, this search: its cost, negative where this agent never goes ({@link #compileAreas}). */
    private final float[] areaCost = new float[NavAreas.MAX];

    private final float[] areaEntering = new float[NavAreas.MAX];
    private float walkTicks;
    private float swimTicks;
    private float estimatePerBlock;
    private double acceptReach;
    /**
     * Where the estimate measures to: the middles of the columns a search may stop at — the goal's own, or every one
     * within the accept radius — so it is exact there. Measured to the goal point less the radius instead, every node
     * on the way was under-estimated by the radius, the goal alone was not, and a search expanded every node within
     * that much of the best way before it would take the goal: 231 nodes for a 31-step walk across open ground,
     * 31 without (doc 50 §5.7). And measured to the goal point with a radius of 0, a node beyond the goal's column
     * was over-estimated by up to 0.7 of a block. Past {@link #LISTED_RADIUS}, to the disc's edge after all.
     */
    private final double[] targetX = new double[MAX_TARGETS];

    private final double[] targetZ = new double[MAX_TARGETS];
    private int targetCount;
    private float costLimit;
    /** Spreading by distance for a random place rather than searching, within this many blocks across. */
    private boolean flood;

    private double floodRadius;
    /**
     * Going on through ground not built yet (doc 50 §5.8) — Koenig and Likhachev's free-space assumption: what
     * nobody knows is taken as walkable, a section a step, so a goal there, or one whose way runs out past what is
     * built, is headed for along the likeliest way rather than given up at the edge. Only for a goal in such ground
     * or next to it, and only within a box round the start and the goal: for any other, every way is in built ground.
     */
    private boolean optimistic;

    private int boxMinX;
    private int boxMaxX;
    private int boxMinY;
    private int boxMaxY;
    private int boxMinZ;
    private int boxMaxZ;
    private int goalSx;
    private int goalSy;
    private int goalSz;
    /** What a block of ground nobody knows is taken to cost: plain ground, walked. */
    private float unknownPerBlock;

    private final Long2IntOpenHashMap virtualOf = new Long2IntOpenHashMap();
    private long[] virtualKey = new long[64];
    private float[] virtualG = new float[64];
    private int[] virtualParent = new int[64];
    private byte[] virtualState = new byte[64];
    private int virtualCount;
    private float wayOnG;
    private int wayOnParent;

    private final Long2IntOpenHashMap slots = new Long2IntOpenHashMap();
    private final long[] cacheKey = new long[64];
    private final int[] cacheSlot = new int[64];
    private NavSection[] sectionOf = new NavSection[64];
    /**
     * Per slot, the next slot over the same section holding a big body's places at other heights over its cells
     * ({@link #stateAt}); {@link #NONE} for none. Those slots are no section's own: never in {@link #slots}.
     */
    private int[] heightNext = new int[64];

    private float[][] g = new float[64][];
    private int[][] parent = new int[64][];
    private int[][] stand = new int[64][];
    private byte[][] reached = new byte[64][];
    /**
     * What the body stands on at each node, as it got there — its ground's number and the situations it is in
     * ({@link #ARRIVED_GROUND}, {@link #ARRIVED_SITUATIONS}): what a move out of it changes from, for entering costs.
     */
    private byte[][] arrived = new byte[64][];

    private byte[][] state = new byte[64][];
    private int slotCount;
    private boolean metUnknown;

    private int[] heapNode = new int[256];
    private float[] heapKey = new float[256];
    private int heapSize;

    private double goalX;
    private double goalY;
    private double goalZ;

    // a column's cells, highest first (column()), and whether a section on the way was not known
    private final int[] colNode = new int[16];
    private int colCount;
    private boolean colUnknown;

    // the level move along each side of the node being expanded — what a diagonal between two sides needs
    private final byte[] sideKind = new byte[4];
    private final int[] sideNode = new int[4];
    private final int[] sideStand = new int[4];
    private final int[] sideArea = new int[4];
    private final int[] sideSituations = new int[4];
    private final int[] sideSlow = new int[4];

    // a big body's footprints: where it stands, and where it is going
    private final Footprint fromFoot = new Footprint();
    private final Footprint toFoot = new Footprint();

    // ---- links (doc 60 §3.2) ----
    private static final int UNRESOLVED = -3;
    private NavLinkSet links = NavLinkSet.EMPTY;
    /** Who asks ({@link NavPathQuery#querier}). */
    @Nullable
    private Object querier;
    /** Per link step, this search: the node the end it leaves from lands on, and the end it comes to; or why none. */
    private int[] linkFrom = new int[0];

    private int[] linkTo = new int[0];
    private final NavLinkSet.Landing landing = new NavLinkSet.Landing();
    private final NavLinkSet.Sections slotSections = (sx, sy, sz) -> {
        int slot = slot(sx, sy, sz);
        return slot == UNKNOWN_SLOT ? null : sectionOf[slot];
    };
    /** The link step each node reached across a link came by. */
    private final Int2IntOpenHashMap viaLink = new Int2IntOpenHashMap();

    public NavPathfinder() {
        slots.defaultReturnValue(NONE);
        virtualOf.defaultReturnValue(NONE);
        corridorIndex.defaultReturnValue(NONE);
    }

    // ---- finding a path ----

    /** Finds a path — Unreal's {@code FindPath}: see {@link NavPathQuery}. Not straightened. */
    public Result find(NavSectionSource source, NavPathQuery query) {
        uses = 0;
        Result result = search(source, query, true);
        return result.withUses(uses);
    }

    /** Whether a path exists — Unreal's {@code TestPath}: the same search, no path built. */
    public boolean testPath(NavSectionSource source, NavPathQuery query) {
        uses = 0;
        return search(source, query, false).status() == Status.SUCCESS;
    }

    /**
     * What {@link #test} found: whether a path exists, and how many nodes it opened — cells, or regions for a
     * hierarchical test: Unreal's {@code NumVisitedNodes}, its query's nodes put on the open list.
     */
    public record TestResult(boolean exists, int visited) {}

    /**
     * Whether a path exists, by {@code mode} — Unreal's {@code TestPathSync} with its {@code EPathFindingMode}.
     * {@link NavPathfindingMode#HIERARCHICAL} with a filter that {@linkplain NavQueryFilter#walksAsDefault walks as the
     * default one} answers from the region graph alone, as
     * {@code ARecastNavMesh::TestHierarchicalPath} does from its clusters: some way through the regions within
     * {@link #HIERARCHICAL_NODES} of them, cell-by-cell steps unchecked (doc 50 §5.12). With any other filter it is the
     * regular test — Unreal's fallback; ours also falls back with the region graph turned off, for a body it does not
     * cover or the sections' regions are not grouped for ({@link NavRegionBuilder#groupedFor}), with an end on no cell,
     * and where the cells near enough the goal cannot all be listed (an accept radius past {@link #PROVING_ACCEPT}, or
     * ground not built within it). It goes by the coarsest level made over both ends —
     * for a body that walks wherever the default one does ({@link NavRegionHierarchy#walksAsReference}); any other goes
     * by the sections' own regions, as Unreal's clusters are its own agent type's. A coarse level that finds no way after
     * passing a cell not made again yet leaves the question to the sections' regions too, which may show one there.
     */
    public TestResult test(NavSectionSource source, NavPathQuery query, NavPathfindingMode mode) {
        if (mode == NavPathfindingMode.HIERARCHICAL
                && useRegions
                && query.filter().walksAsDefault()
                && NavRegionSearch.eligible(query.agent())) {
            try {
                begin(source, query.agent(), query.filter());
                goalX = query.goalX();
                goalY = query.goalY();
                goalZ = query.goalZ();
                int start = projectStart(query.startX(), query.startY(), query.startZ());
                int goal = project(goalX, goalY, goalZ);
                if (NavRegionBuilder.groupedFor(agent, allowedAreas())
                        && start >= 0
                        && goal >= 0
                        && seeds(goal, query.acceptRadius())) {
                    try {
                        // the coarsest level made over both ends, as Unreal's clusters are coarser than its polygons
                        // — for a body that walks wherever the default one does: Unreal's clusters are its own agent
                        // type's, and a coarse level's groups are joined as the default body walks
                        int level = NavRegionHierarchy.walksAsReference(agent)
                                ? coarseLevel(start, false, PROVING_LEVEL)
                                : 1;
                        NavRegionGraphSearch<?> regions = level >= 2 ? beginRegions(start, level) : null;
                        if (regions != null) {
                            boolean reached = regions.test(HIERARCHICAL_NODES);
                            // no way found past a cell not made again yet is not an answer: the sections under it
                            // may show one, so they are asked
                            if (reached || !regions.passedPending()) {
                                return new TestResult(reached, regions.visited());
                            }
                        }
                        regions = beginRegions(start, 1);
                        if (regions != null) {
                            return new TestResult(regions.test(HIERARCHICAL_NODES), regions.visited());
                        }
                    } finally {
                        regionSearch.finish();
                        coarseSearch.finish();
                    }
                }
            } finally {
                finish();
            }
        }
        Result result = search(source, query, false);
        return new TestResult(result.status() == Status.SUCCESS, opened);
    }

    /** Unreal's {@code DefaultMaxHierarchicalSearchNodes}: {@code RECAST_MAX_SEARCH_NODES}, 2048. */
    public static final int HIERARCHICAL_NODES = 2048;
    /**
     * How many regions each side of {@link #provenUnreachable}'s search may go through: enough for a room, a roof, a
     * pit or an island of a few dozen sections, and no more — a goal in the open is searched for anyway.
     */
    private static final int PROVING_REGIONS = 128;
    /** An accept radius wider than this, blocks, is not looked at column by column for proving: too many columns. */
    private static final double PROVING_ACCEPT = 8.0;

    /**
     * Whether the region graph is asked before a search (doc 50 §5.12) — the server's {@code useRegionGraph}; off, every
     * search goes cell by cell as it did before there was one.
     */
    public void setRegionGraph(boolean use) {
        useRegions = use;
    }

    private boolean useRegions = true;
    private final NavRegionSearch regionSearch = new NavRegionSearch();
    private final NavCoarseSearch coarseSearch = new NavCoarseSearch();
    /** Set by a search: the region graph showed its goal out of reach. */
    private boolean provenUnreachable;
    /** How many nodes the last search opened — Unreal's {@code NumVisitedNodes}; 0 for one never begun. */
    private int opened;
    /** The cells the search takes as at the goal ({@link #seeds}), as nodes. */
    private int[] seedNodes = new int[64];

    private int seedCount;

    /**
     * Whether the region graph shows the goal out of reach for certain — from {@code start}, to {@code goal} (a
     * node, or {@link #NONE}) or any cell the search would take as near enough; with {@code sealedGoal}, only by the
     * goal's side running out, the goal sealed off — and only that side gone through. Asked at the coarsest level made
     * over both ends first (doc 50 §5.12), then at the sections' own regions. False when it cannot say: a body it does
     * not cover, a radius too wide to list, near-enough ground not built, or a side gone through that ran past its budget
     * or into ground nobody has built.
     */
    private boolean provenUnreachable(int start, int goal, double accept, boolean sealedGoal) {
        return provenUnreachable(start, goal, accept, sealedGoal, false);
    }

    /**
     * {@link #provenUnreachable}, and with {@code bound}, the goal shown sealed off, {@link #goalBound} — and where the
     * body's side is all gone through, {@link #nearest} — worked out from the two sides.
     */
    private boolean provenUnreachable(int start, int goal, double accept, boolean sealedGoal, boolean bound) {
        if (!useRegions || !NavRegionSearch.eligible(agent) || !seeds(goal, accept)) {
            return false;
        }
        // the coarsest level whose cells at both ends have all their children: one missing some shows nothing out of
        // reach
        int coarse = coarseLevel(start, true, PROVING_LEVEL);
        try {
            if (coarse >= 2) {
                NavRegionGraphSearch<?> regions = beginRegions(start, coarse);
                if (regions != null) {
                    if (proven(regions, coarse, sealedGoal, bound)) {
                        return true;
                    }
                    if (bound) {
                        // part way through a search, one level asked and no more: most that get that far reach their
                        // goal after all, and pay for every question. One shown nothing here is asked again at the end,
                        // by both levels — the coarse one shows less for a body short of the default one
                        return false;
                    }
                }
            }
            NavRegionGraphSearch<?> regions = beginRegions(start, 1);
            return regions != null && proven(regions, 1, sealedGoal, bound);
        } finally {
            regionSearch.finish();
            coarseSearch.finish();
        }
    }

    /**
     * One level's question: out of reach for certain — with {@code sealedGoal}, by the goal's side alone, which is all such
     * a question asks for and so all it goes through (a smaller budget when part way through a search, {@code bound}: it
     * must cost little to the many that reach their goal after all).
     */
    private boolean proven(NavRegionGraphSearch<?> regions, int level, boolean sealedGoal, boolean bound) {
        if (!sealedGoal) {
            return regions.prove(PROVING_REGIONS) == NavRegionSearch.Reach.UNREACHABLE;
        }
        if (regions.proveSealed(bound ? SEALED_REGIONS : PROVING_REGIONS) != NavRegionSearch.Reach.UNREACHABLE) {
            return false;
        }
        if (bound) {
            bound(regions, level);
        }
        return true;
    }

    /** How many regions the goal's side is gone through part way through a search, to see whether it is sealed off. */
    private static final int SEALED_REGIONS = 64;

    /**
     * How near the goal anything the body may reach comes, at least, with the goal sealed off (doc 50 §5.12 G4c) — as
     * {@link #distanceToGoal} measures it; −1 when none is worked out. A search that pops a node this near ends there:
     * only a nearer one would take the best's place.
     */
    private double goalBound = -1;
    /**
     * Where, with the goal sealed off and every place the body may get to known ({@link #bound}), the nearest of those
     * to the goal is — the point a body's feet stand at — or null; and the cell itself, its section's key and index there.
     */
    @Nullable
    private double[] nearest;

    private long nearestKey;
    private int nearestIndex;
    /**
     * How far from the goal the nearest place the body reaches is looked for: wherever it is all known, the one beyond is
     * not looked for — searched for cell by cell, as ever.
     */
    private static final double NEAREST_RADIUS = 32.0;
    /** How far, with only the goal's side known, the cells off it are looked at for the bound. */
    private static final double BOUND_RADIUS = 16.0;
    /** How many regions more the body's side is gone on through, to know all it may get to. */
    private static final int REACH_REGIONS = 1024;
    /**
     * How many nodes a search expands before it goes by the region graph — asks whether its goal is sealed off, when it
     * takes a partial path, and is held to a corridor, on built ground: most that reach their goal do so first, and pay
     * nothing for asking.
     */
    private static final int PROVE_AFTER = 512;

    /**
     * How many regions the way to the goal is looked for through, for a corridor (doc 50 §5.12 G4c-2) — Unreal's
     * {@code RECAST_MAX_SEARCH_NODES}, as its hierarchical test has ({@link #HIERARCHICAL_NODES}).
     */
    private static final int CORRIDOR_REGIONS = 2048;
    /** Set while a search opens only cells within the corridor {@link #corridor} found. */
    private boolean corridorOn;
    /** Set by a search that went through its corridor without coming to the goal: it is had again without one. */
    private boolean corridorEmptied;
    /** Set while it is: no corridor. */
    private boolean corridorRefused;
    /** Set by a corridor found under a coarser level's: a search through it gone short is had again in one that is not. */
    private boolean corridorUnder;
    /** Set while it is: a corridor through the sections' own regions only. */
    private boolean corridorFlat;
    /** The corridor, by section key: the section the region graph read there, and which of its regions are in it. */
    private final Long2IntOpenHashMap corridorIndex = new Long2IntOpenHashMap();

    private NavSection[] corridorSection = new NavSection[64];
    private long[][] corridorRegions = new long[64][];
    private int corridorCount;
    /** Per slot, while {@link #corridorOn}: which of its section's regions are in the corridor, a bit each; null, all. */
    private long[][] corridorBits = new long[64][];

    private static final long[] NO_REGIONS = new long[0];
    /**
     * Per corridor section, as {@link #corridorRegions}: each region's place along the way, from the body's region at 0
     * to the goal's — −1 for one only round it.
     */
    private int[][] corridorWay = new int[64][];
    /** Per slot, while {@link #corridorOn}: its section's {@link #corridorWay}, or null — no place along it. */
    private int[][] wayOf = new int[64][];
    /**
     * The legs the corridor's way is searched along — Castle Story's refinement (GDC 2018: the way from A to any
     * child of B, doc 50 §4.15), all at once: the search heads for where the way comes into a region some
     * {@link #LEG} blocks on ({@link #legX}, {@link #legZ}), and once it has come to that region or past it, lets go of
     * what else it had open and heads for the next, the goal itself last. Each leg short and aimed along the way, a long
     * way costs nodes as long as it is, not as wide as the corridor round it.
     */
    private int[] legAt = new int[16];

    private double[] legX = new double[16];
    private double[] legZ = new double[16];
    private int legCount;
    /** The leg being searched for; {@link #legCount} for the last, to the goal. */
    private int leg;

    private boolean legsOn;
    /** The nodes let go of where legs ended, {@link #DROPPED} — some since opened again. */
    private int[] dropped = new int[256];

    private int droppedCount;
    /** What the search had open, while {@link #beginLegs} weighs it again. */
    private int[] reweighed = new int[256];

    private final double[] goalTargetX = new double[MAX_TARGETS];
    private final double[] goalTargetZ = new double[MAX_TARGETS];
    private int goalTargetCount;
    private final double[] wayEntry = new double[3];
    /**
     * How long a leg is, blocks along the way's entries. A leg's search spreads as its length squared, the more the
     * dearer the ground is than the estimate takes it — a terrace's step a jump. On 146 ways of 150 to 450 blocks across
     * over 512 a side of hills, unweighted, 16 found 87 within the budget, 24 64, 32 49 (doc 50 §5.12); weighted
     * ({@link #LEG_WEIGHT}), 16 finds every one of NavCorridorTest's that can be got to.
     */
    private static final double LEG = 16.0;
    /**
     * What the estimate is weighed by along the legs — more than it is: a leg is searched for as weighted A* is, a way
     * found at most this much dearer than the best the leg holds, for nodes enough to go the whole way. 1 found 87 of
     * those 146 ways over the hills, 1.5 141 — all of them with {@link #REGIONS_UNDER} at 4096 — a way 1.07 times the
     * cheapest on average. On top of the filter's own heuristic scale, whatever it is (doc 50 §5.12 G4c-3).
     */
    private static final float LEG_WEIGHT = 1.5f;
    /**
     * How long a way must be, blocks along its entries, to be searched along legs at all: a shorter one the search goes
     * through in its budget as it is, and legs would only make it dearer.
     */
    private static final double LEGS_FROM = 192.0;

    /**
     * How many groups each coarse level's way is looked for through: the top level's cells are a quarter of the way's
     * length across at most, and each level under it is searched only under the corridor a level up — Unreal's
     * {@code RECAST_MAX_SEARCH_NODES}, as the sections' own regions have.
     */
    private static final int COARSE_REGIONS = 2048;
    /**
     * How many of the sections' own regions a way is looked for through under a coarse corridor: the corridor bounds it,
     * and terraced ground is many small regions a coarse group each — 2048 left four of 146 ways over the hills unfound.
     */
    private static final int REGIONS_UNDER = 4096;
    /**
     * How many of a level's cells a way crosses at least for the search to begin at that level: a coarser one would be a
     * cell or two, nothing to go by (on those 146 ways over the hills, two a way made the worst 1.43 times the
     * cheapest, four 1.32).
     */
    private static final int CELLS_ACROSS = 4;
    /** Coarse corridors, two taking turns: the one a level is searched under, and the one it makes. */
    private final Above aboveA = new Above();

    private final Above aboveB = new Above();

    /**
     * Narrows the search to a corridor (doc 50 §5.12 G4c): the way through the sections' regions from
     * {@code start} to the cells near enough the goal ({@link NavRegionGraphSearch#corridor}), and the regions round it —
     * from now on the search opens no cell outside them. A long way, for a body the coarser levels' groups are made for,
     * is looked for at the coarsest level its length is worth ({@link #topLevel}) first, and each level under it only
     * under the corridor the level above found: Castle Story's hierarchy (GDC 2018, doc 50 §4.15), refined level by level
     * as HPA* does, so that no level's search goes through more than a few of its cells across the way. False, the search
     * left as it was, when there is none: a body the region graph does not cover, or whose legs or filter the sections'
     * regions are not grouped for ({@link NavRegionBuilder#groupedFor}), an end whose cells cannot all be listed, or no
     * way within {@link #CORRIDOR_REGIONS} regions.
     */
    private boolean corridor(int start, int goal, double accept) {
        if (!useRegions || !NavRegionSearch.eligible(agent) || !NavRegionBuilder.groupedFor(agent, allowedAreas())) {
            return false;
        }
        // the look round the goal is not the search meeting ground nobody built
        boolean met = metUnknown;
        try {
            if (!seeds(goal, accept) || seedCount == 0) {
                return false;
            }
            Above above = null;
            for (int level = topLevel(start); level >= 2; level--) {
                Above made = above == aboveA ? aboveB : aboveA;
                made.clear();
                // a way that went by a cell waiting to be made again may have gone round the way there is: the
                // cell's groups are not known, and the way round is all its search found. Every level over the
                // section that changed waits as long
                boolean found = beginRegions(start, level, level) != null
                        && coarseSearch.corridor(
                                COARSE_REGIONS,
                                coarsePricing,
                                estimatePerBlock,
                                above == null ? null : above.cellsUnder)
                        && !coarseSearch.passedPending();
                if (found) {
                    for (int i = 0, size = coarseSearch.corridorSize(); i < size; i++) {
                        made.add(coarseSearch.corridorUnit(i), coarseSearch.corridorRegion(i));
                    }
                }
                coarseSearch.finish();
                if (!found) {
                    // no way at this level, or none under the one above — out of reach, past the budget, a cell made
                    // again in between or waiting to be: the sections' own regions, on their own
                    above = null;
                    break;
                }
                above = made;
            }
            boolean found = beginRegions(start, 1) != null
                    && regionSearch.corridor(
                            above == null ? CORRIDOR_REGIONS : REGIONS_UNDER,
                            regionPricing,
                            estimatePerBlock,
                            above == null ? null : above.sectionsUnder);
            corridorUnder = found && above != null;
            if (!found && above != null) {
                regionSearch.finish();
                found = beginRegions(start, 1) != null
                        && regionSearch.corridor(CORRIDOR_REGIONS, regionPricing, estimatePerBlock, null);
            }
            if (!found) {
                return false;
            }
            int way = regionSearch.wayLength();
            for (int i = 0, size = regionSearch.corridorSize(); i < size; i++) {
                NavSection section = regionSearch.corridorUnit(i);
                int count = section.regions().count();
                int at = corridorIndex.get(section.key());
                if (at == NONE) {
                    at = corridorCount++;
                    if (at == corridorSection.length) {
                        corridorSection = Arrays.copyOf(corridorSection, at * 2);
                        corridorRegions = Arrays.copyOf(corridorRegions, at * 2);
                        corridorWay = Arrays.copyOf(corridorWay, at * 2);
                    }
                    int words = count + 63 >>> 6;
                    if (corridorRegions[at] == null || corridorRegions[at].length < words) {
                        corridorRegions[at] = new long[words];
                    } else {
                        Arrays.fill(corridorRegions[at], 0L);
                    }
                    if (corridorWay[at] == null || corridorWay[at].length < count) {
                        corridorWay[at] = new int[Math.max(count, 16)];
                    }
                    Arrays.fill(corridorWay[at], NONE);
                    corridorSection[at] = section;
                    corridorIndex.put(section.key(), at);
                }
                int region = regionSearch.corridorRegion(i);
                corridorRegions[at][region >>> 6] |= 1L << region;
                if (i < way) {
                    // the way's own, the goal's region first: its place from the body's
                    corridorWay[at][region] = way - 1 - i;
                }
            }
            legs(start, way);
            corridorOn = true;
            uses |= USED_CORRIDOR | (corridorUnder ? USED_COARSE : 0);
            for (int slot = 0; slot < slotCount; slot++) {
                corridorBits[slot] = regionsInCorridor(sectionOf[slot]);
                wayOf[slot] = wayIn(sectionOf[slot]);
            }
            return true;
        } finally {
            regionSearch.finish();
            coarseSearch.finish();
            aboveA.clear();
            aboveB.clear();
            metUnknown = met;
        }
    }

    /**
     * The coarsest level a corridor is looked for at first, from {@code start} to the goal: one whose cells the way
     * crosses {@link #CELLS_ACROSS} of at least, made up to date over both ends. 1 — the sections' own regions only —
     * for a body or a filter the coarser levels are not made for: their groups are joined as the default body walks by
     * the default filter (doc 50 §5.12 G4b), and a way through them is no way for one that walks less.
     */
    private int topLevel(int start) {
        NavRegionHierarchy hierarchy = source.hierarchy();
        if (corridorFlat
                || hierarchy == null
                || !NavRegionHierarchy.walksAsReference(agent)
                || !filter.walksAsDefault()) {
            return 1;
        }
        double dx = goalX - (columnX(start) + 0.5);
        double dz = goalZ - (columnZ(start) + 0.5);
        double far = Math.sqrt(dx * dx + dz * dz);
        int level = 1;
        while (level < NavRegionHierarchy.TOP && (16L << level) * CELLS_ACROSS <= far) {
            level++;
        }
        if (level < 2) {
            return 1;
        }
        int made = coarseLevel(start, false, level);
        if (made < level) {
            // the levels are made where searches ask for them: what is not made in time is asked for along the way
            // now, for the next search
            hierarchy.wantAlong(
                    level, columnX(start) + 0.5, floorOf(start) / 16.0, columnZ(start) + 0.5, goalX, goalY, goalZ);
        }
        return Math.min(level, made);
    }

    /** The coarser levels' groups priced as plain ground walked: a group holds ground of every sort. */
    private final NavRegionGraphSearch.Pricing<NavRegionCell> coarsePricing = new NavRegionGraphSearch.Pricing<>() {
        @Override
        public float perBlock(NavRegionCell cell, int group) {
            return walkTicks * areaCost[NavAreas.DEFAULT.index()];
        }

        @Override
        public float entering(NavRegionCell fromCell, int fromGroup, NavRegionCell cell, int group) {
            return 0f;
        }

        @Override
        public float link(int area, double length) {
            return linkCost(area, length);
        }
    };

    /**
     * A coarse level's corridor, for the level under it to be searched within: by cell key, the cell the level's
     * search read and which of its groups the corridor holds. A unit a level down may be gone into where it is that very
     * cell's child and its region or group is carried up into one of them; a unit made again since the cell was —
     * numbered otherwise — is not held to it.
     */
    private static final class Above {
        private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();
        private NavRegionCell[] cells = new NavRegionCell[16];
        private long[][] groups = new long[16][];
        private int count;
        final NavRegionGraphSearch.Restriction<NavRegionCell> cellsUnder =
                (cell, into) -> restrict(cell, cell.x(), cell.y(), cell.z(), cell.count(), into);
        final NavRegionGraphSearch.Restriction<NavSection> sectionsUnder = (section, into) -> restrict(
                section,
                section.x(),
                section.y(),
                section.z(),
                section.regions().count(),
                into);

        Above() {
            index.defaultReturnValue(NONE);
        }

        void add(NavRegionCell cell, int group) {
            int at = index.get(cell.key());
            if (at == NONE) {
                at = count++;
                if (at == cells.length) {
                    cells = Arrays.copyOf(cells, at * 2);
                    groups = Arrays.copyOf(groups, at * 2);
                }
                int words = Math.max(1, cell.count() + 63 >>> 6);
                if (groups[at] == null || groups[at].length < words) {
                    groups[at] = new long[words];
                } else {
                    Arrays.fill(groups[at], 0L);
                }
                cells[at] = cell;
                index.put(cell.key(), at);
            }
            groups[at][group >>> 6] |= 1L << group;
        }

        /** {@link NavRegionGraphSearch.Restriction#restrict} for a unit at ({@code x}, {@code y}, {@code z}) of its level. */
        private boolean restrict(Object unit, int x, int y, int z, int units, long[] into) {
            int at = index.get(NavSection.key(x >> 1, y >> 1, z >> 1));
            if (at == NONE) {
                // under no cell the corridor goes through
                return true;
            }
            NavRegionCell cell = cells[at];
            int child = NavRegionCell.child(x, y, z);
            if (cell.child(child) != unit) {
                return false;
            }
            long[] in = groups[at];
            for (int r = 0; r < units; r++) {
                int group = cell.up(child, r);
                if (group >= 0 && (in[group >>> 6] >>> group & 1L) != 0) {
                    into[r >>> 6] |= 1L << r;
                }
            }
            return true;
        }

        /** Lets go of the cells. */
        void clear() {
            if (count > 0) {
                Arrays.fill(cells, 0, count, null);
                index.clear();
                count = 0;
            }
        }
    }

    /**
     * How this search prices the regions a corridor's way goes through (doc 50 §5.12 G4c-2): each region by one of its
     * cells' ground ({@link NavRegions#first}), as Detour's way is by its polygons' areas. A region is of one kind,
     * area and band of headroom ({@link NavRegionBuilder}), but not of one speed or depth: soul sand joins the stone
     * round it, deep water's head-out and head-under bottoms are one region — the first cell may price it as either.
     * Only the corridor is off for it, never the path: the cell-by-cell search prices every step itself.
     */
    private final NavRegionGraphSearch.Pricing<NavSection> regionPricing = new NavRegionGraphSearch.Pricing<>() {
        /**
         * What a block across it costs, walked or swum level on its ground, before what a kind of move adds; negative
         * where this search never goes.
         */
        @Override
        public float perBlock(NavSection section, int region) {
            int i = section.regions().first(region);
            long cell = section.cell(i);
            float multiplier = areaCost[situated(areaFor(section, i, agent.height16(), areaCost), situations(cell))];
            if (multiplier < 0f) {
                return -1f;
            }
            float ticks = walkTicks;
            if (swimsIn(cell)) {
                float swim = areaCost[SWIM_AREA];
                if (swim < 0f) {
                    return -1f;
                }
                ticks = swimTicks * swim;
            }
            return ticks * multiplier / Math.max(0.05f, 1f - slowFor(section, i, agent.height16()) / 64f);
        }

        /** What stepping into it costs on top, as {@link #cost} has it: its ground's entering, and a situation's. */
        @Override
        public float entering(NavSection fromSection, int fromRegion, NavSection section, int region) {
            int height = agent.height16();
            int i = section.regions().first(region);
            long cell = section.cell(i);
            int from = fromSection.regions().first(fromRegion);
            long fromCell = fromSection.cell(from);
            int ground = areaFor(section, i, height, areaCost);
            float total = ground != areaFor(fromSection, from, height, areaCost) ? areaEntering[ground] : 0f;
            int entered = situations(cell) & ~situations(fromCell);
            if ((entered & IN_DOORWAY) != 0) {
                total += areaEntering[DOORWAY_AREA];
            }
            if ((entered & UNDER) != 0) {
                total += areaEntering[UNDERWATER_AREA];
            }
            return total;
        }

        @Override
        public float link(int area, double length) {
            return linkCost(area, length);
        }
    };

    /**
     * Which of {@code section}'s regions are in the corridor, a bit each: none of one it does not go through; null — all
     * of them — for one the region graph read as another section than this, built again since and numbered otherwise.
     */
    private long[] regionsInCorridor(NavSection section) {
        int at = corridorIndex.get(section.key());
        if (at == NONE) {
            return NO_REGIONS;
        }
        return corridorSection[at] == section ? corridorRegions[at] : null;
    }

    /** Whether cell {@code index} of the section in {@code slot} is in the corridor. */
    private boolean inCorridor(int slot, int index) {
        long[] bits = corridorBits[slot];
        if (bits == null) {
            return true;
        }
        int region = sectionOf[slot].regions().region(index);
        return region >>> 6 < bits.length && (bits[region >>> 6] >>> region & 1L) != 0;
    }

    /**
     * Where {@link #legAt the legs} end along the way of {@code way} regions the corridor search just found: at each region
     * whose way in is {@link #LEG} blocks on from the last leg's, along the way's entries from {@code start} — the goal's
     * own region never, the last leg being the goal's.
     */
    private void legs(int start, int way) {
        legCount = 0;
        double lastX = columnX(start) + 0.5;
        double lastZ = columnZ(start) + 0.5;
        double run = 0;
        double length = 0;
        for (int place = 1; place < way; place++) {
            regionSearch.wayEntry(way - 1 - place, wayEntry);
            length += Math.hypot(wayEntry[0] - lastX, wayEntry[2] - lastZ);
            lastX = wayEntry[0];
            lastZ = wayEntry[2];
        }
        if (length < LEGS_FROM) {
            // a way the search goes through in its budget as it is: no legs, the shortest the corridor holds
            return;
        }
        lastX = columnX(start) + 0.5;
        lastZ = columnZ(start) + 0.5;
        for (int place = 1; place < way - 1; place++) {
            regionSearch.wayEntry(way - 1 - place, wayEntry);
            run += Math.hypot(wayEntry[0] - lastX, wayEntry[2] - lastZ);
            lastX = wayEntry[0];
            lastZ = wayEntry[2];
            if (run >= LEG) {
                if (legCount == legAt.length) {
                    legAt = Arrays.copyOf(legAt, legCount * 2);
                    legX = Arrays.copyOf(legX, legCount * 2);
                    legZ = Arrays.copyOf(legZ, legCount * 2);
                }
                legAt[legCount] = place;
                legX[legCount] = wayEntry[0];
                legZ[legCount] = wayEntry[2];
                legCount++;
                run = 0;
            }
        }
    }

    /** {@code section}'s regions' places along the way ({@link #corridorWay}); null for one read as another section. */
    @Nullable
    private int[] wayIn(NavSection section) {
        int at = corridorIndex.get(section.key());
        return at == NONE || corridorSection[at] != section ? null : corridorWay[at];
    }

    /** Where along the way {@code node}'s region is, from the body's at 0; −1 off it. */
    private int wayPlace(int node) {
        int[] way = wayOf[node >>> 12];
        return way == null ? NONE : way[sectionOf(node).regions().region(node & 0xFFF)];
    }

    /**
     * The search narrowed to a corridor with legs to go along ({@link #legAt}), at {@code current}: heading for the end
     * of the leg past the farthest along the way it has come to, everything it has open weighed again for that.
     */
    private void beginLegs(int current) {
        if (legCount == 0 || costLimit != Float.MAX_VALUE) {
            // a way of one leg, the goal's; or a search held to a cost, which a way weighed toward the legs could go
            // over where the cheapest does not
            return;
        }
        System.arraycopy(targetX, 0, goalTargetX, 0, targetCount);
        System.arraycopy(targetZ, 0, goalTargetZ, 0, targetCount);
        goalTargetCount = targetCount;
        legsOn = true;
        uses |= USED_LEGS;
        droppedCount = 0;
        int farthest = wayPlace(current);
        for (int i = 0; i < heapSize; i++) {
            int node = heapNode[i];
            if ((node & VIRTUAL) == 0 && state[node >>> 12][node & 0xFFF] == OPEN) {
                farthest = Math.max(farthest, wayPlace(node));
            }
        }
        toLeg(firstLegPast(farthest));
        int count = heapSize;
        if (reweighed.length < count) {
            reweighed = new int[Math.max(count, reweighed.length * 2)];
        }
        System.arraycopy(heapNode, 0, reweighed, 0, count);
        heapSize = 0;
        for (int i = 0; i < count; i++) {
            int node = reweighed[i];
            int slot = node >>> 12;
            int index = node & 0xFFF;
            if ((node & VIRTUAL) == 0 && state[slot][index] == OPEN && inCorridor(slot, index)) {
                push(node, g[slot][index] + estimate(node) * TIE_BREAK);
            }
        }
    }

    /** At {@code node}, popped: past the end of the leg being searched for ⇒ on from here to the next. */
    private void onAlongLegs(int node) {
        int place = wayPlace(node);
        if (leg >= legCount || place < legAt[leg]) {
            return;
        }
        // what else was open is let go of — opened again as the way on from here comes to it, or all taken up again
        // where that way comes to a dead end
        for (int i = 0; i < heapSize; i++) {
            int open = heapNode[i];
            if ((open & VIRTUAL) == 0 && state[open >>> 12][open & 0xFFF] == OPEN) {
                state[open >>> 12][open & 0xFFF] = DROPPED;
                if (droppedCount == dropped.length) {
                    dropped = Arrays.copyOf(dropped, droppedCount * 2);
                }
                dropped[droppedCount++] = open;
            }
        }
        heapSize = 0;
        toLeg(firstLegPast(place));
    }

    /**
     * The legs come to a dead end — nothing open, every way on from where a leg ended gone through within the corridor
     * (as where the regions take a step the body cannot, and the way round it was let go of when an earlier leg ended):
     * the legs given up, and everything let go of and not opened since taken up again as it was, for the goal itself.
     * The corridor is then searched as a whole, as it is without legs. False when there is nothing to take up.
     */
    private boolean takeUpDropped() {
        legsOn = false;
        toLeg(legCount);
        for (int i = 0; i < droppedCount; i++) {
            int node = dropped[i];
            int slot = node >>> 12;
            int index = node & 0xFFF;
            if (state[slot][index] == DROPPED) {
                state[slot][index] = OPEN;
                if (inCorridor(slot, index)) {
                    push(node, g[slot][index] + estimate(node) * TIE_BREAK);
                }
            }
        }
        droppedCount = 0;
        return heapSize > 0;
    }

    /** The first leg ending past {@code place} along the way; {@link #legCount} — the goal's — when none does. */
    private int firstLegPast(int place) {
        int i = 0;
        while (i < legCount && legAt[i] <= place) {
            i++;
        }
        return i;
    }

    /** Heads for the end of leg {@code i}: where the way comes into its region; the goal itself for the last. */
    private void toLeg(int i) {
        leg = i;
        if (i < legCount) {
            targetX[0] = legX[i];
            targetZ[0] = legZ[i];
            targetCount = 1;
        } else {
            System.arraycopy(goalTargetX, 0, targetX, 0, goalTargetCount);
            System.arraycopy(goalTargetZ, 0, targetZ, 0, goalTargetCount);
            targetCount = goalTargetCount;
        }
    }

    /** Lets go of the corridor and the sections it names. */
    private void dropCorridor() {
        corridorOn = false;
        legsOn = false;
        legCount = 0;
        droppedCount = 0;
        if (corridorCount > 0) {
            Arrays.fill(corridorSection, 0, corridorCount, null);
            corridorIndex.clear();
            corridorCount = 0;
        }
    }

    /**
     * How near the body can come to a goal shown sealed off — {@code regions} the question that showed it, at
     * {@code level}. If the body's side can be gone through whole, nothing the body may reach is off it: the nearest of
     * its cells within {@link #NEAREST_RADIUS} gives {@link #goalBound}, and is {@link #nearest} — gone for at once —
     * where that side is as true of this body as the level makes it: the sections' own regions for a body they are
     * grouped for ({@link NavRegionBuilder#groupedFor}), a coarse level's groups for one that walks as the default one
     * ({@link NavRegionHierarchy#walksAsReference}). A body short of it may find its side's nearest cell up a step it
     * cannot take, and the search for it, and then the whole search again, would cost twice what it saves. If the side
     * cannot be gone through, no cell on the goal's side is reachable, and the nearest off it within
     * {@link #BOUND_RADIUS} — ground nobody knows counting as near as its column is across — is only a bound.
     */
    private void bound(NavRegionGraphSearch<?> regions, int level) {
        boolean whole = regions.exhaustForward(REACH_REGIONS);
        // a coarse level's groups are joined as the default body walks by the default filter: a filter keeping it off
        // some of that is a body short of it; the sections' regions, past half a block, as it jumps and drops
        boolean aim = whole
                && (level == 1
                        ? NavRegionBuilder.groupedFor(agent, allowedAreas())
                        : NavRegionHierarchy.walksAsReference(agent) && filter.walksAsDefault());
        double radius = whole ? NEAREST_RADIUS : BOUND_RADIUS;
        boundBest = radius;
        boundFound = false;
        int reach = (int) Math.ceil(radius);
        int centreX = (int) Math.floor(goalX);
        int centreZ = (int) Math.floor(goalZ);
        int top = (int) Math.floor((goalY + radius) * 16.0);
        int bottom = (int) Math.ceil((goalY - radius) * 16.0);
        // ring by ring out from the goal's column, as far as a ring could still hold one nearer: a column r rings out
        // is r − ½ across from the goal at least
        for (int r = 0; r <= reach && r - 0.5 < boundBest; r++) {
            for (int gz = centreZ - r; gz <= centreZ + r; gz++) {
                // the ring's first and last rows whole; the ones between, their two ends
                int step = gz == centreZ - r || gz == centreZ + r ? 1 : 2 * r;
                for (int gx = centreX - r; gx <= centreX + r; gx += step) {
                    boundColumn(regions, whole, gx, gz, top, bottom);
                }
            }
        }
        goalBound = boundBest;
        nearest = aim && boundFound ? new double[] {boundX + 0.5, boundFloor / 16.0, boundZ + 0.5} : null;
        nearestKey = boundKey;
        nearestIndex = boundIndex;
    }

    private double boundBest;
    private boolean boundFound;
    private int boundX;
    private int boundFloor;
    private int boundZ;
    private long boundKey;
    private int boundIndex;

    /** {@link #bound}'s look at one column: every cell of it within the floors, and ground nobody knows. */
    private void boundColumn(NavRegionGraphSearch<?> regions, boolean whole, int gx, int gz, int top, int bottom) {
        double dx = gx + 0.5 - goalX;
        double dz = gz + 0.5 - goalZ;
        double across = dx * dx + dz * dz;
        if (across >= boundBest * boundBest) {
            return;
        }
        // every cell of the column, not through column(): the sixteen it keeps would drop some
        int sx = gx >> 4;
        int sz = gz >> 4;
        int lx = gx & 15;
        int lz = gz & 15;
        for (int sy = top >> 8; sy >= bottom >> 8; sy--) {
            int slot = slot(sx, sy, sz);
            if (slot == UNKNOWN_SLOT) {
                if (!whole) {
                    // nobody knows what stands there: as near as the column is (a side gone through whole came to none)
                    double near = Math.sqrt(across);
                    if (near < boundBest) {
                        boundBest = near;
                        boundFound = false;
                    }
                }
                continue;
            }
            NavSection section = sectionOf[slot];
            for (int i = section.columnStart(lx, lz), end = section.columnEnd(lx, lz); i < end; i++) {
                int floor = floorOf(section, section.cell(i));
                if (floor < bottom
                        || floor > top
                        || (whole ? !regions.reachedIn(section, i) : regions.sealedIn(section, i))) {
                    continue;
                }
                // worked out as distanceToGoal works it out, to the bit: the search stops on equal
                double dy = floor / 16.0 - goalY;
                double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (distance < boundBest) {
                    boundBest = distance;
                    boundX = gx;
                    boundFloor = floor;
                    boundZ = gz;
                    boundKey = section.key();
                    boundIndex = i;
                    boundFound = true;
                }
            }
        }
    }

    /**
     * Lists the cells the search would take as there, into {@link #seedNodes}: {@code goal} (a node, or {@link #NONE})
     * and every cell within the accept radius and a block up or down of the goal point. False when they cannot all be
     * listed: a radius too wide, or some of it not built.
     */
    private boolean seeds(int goal, double accept) {
        seedCount = 0;
        if (accept > PROVING_ACCEPT) {
            return false;
        }
        if (goal >= 0) {
            addSeed(goal);
        }
        int reach = (int) Math.ceil(accept) + 1;
        int centreX = (int) Math.floor(goalX);
        int centreZ = (int) Math.floor(goalZ);
        int top = (int) Math.floor(goalY * 16.0) + ACCEPT_HEIGHT;
        int bottom = (int) Math.ceil(goalY * 16.0) - ACCEPT_HEIGHT;
        for (int gz = centreZ - reach; gz <= centreZ + reach; gz++) {
            for (int gx = centreX - reach; gx <= centreX + reach; gx++) {
                double dx = gx + 0.5 - goalX;
                double dz = gz + 0.5 - goalZ;
                if (dx * dx + dz * dz > accept * accept) {
                    continue;
                }
                column(gx, gz, top, bottom);
                if (colUnknown) {
                    return false;
                }
                for (int c = 0; c < colCount; c++) {
                    addSeed(colNode[c]);
                }
            }
        }
        return true;
    }

    private void addSeed(int node) {
        if (seedCount == seedNodes.length) {
            seedNodes = Arrays.copyOf(seedNodes, seedCount * 2);
        }
        seedNodes[seedCount++] = node;
    }

    /**
     * The coarsest level of the source's {@link NavRegionHierarchy} that {@code start} and every seed can be carried up
     * to, through cells with all their children if {@code complete} — 1 when there is none, or not even level 2 for one of
     * them.
     */
    private int coarseLevel(int start, boolean complete, int makeTo) {
        NavRegionHierarchy hierarchy = source.hierarchy();
        if (hierarchy == null) {
            return 1;
        }
        int level = NavCoarseSearch.levelOf(
                hierarchy, sectionOf(start), complete, makeTo, source, hierarchyScratch, makeUntil);
        NavSection last = null;
        for (int i = 0; i < seedCount && level >= 2; i++) {
            NavSection section = sectionOf(seedNodes[i]);
            if (section != last) {
                level = Math.min(
                        level,
                        NavCoarseSearch.levelOf(
                                hierarchy, section, complete, makeTo, source, hierarchyScratch, makeUntil));
                last = section;
            }
        }
        return level;
    }

    /**
     * How long one question may spend making cells of the coarser levels it meets not made, on its own thread
     * ({@link NavRegionHierarchy#obtain}) — what is left is asked for, and made for the next: on a worker,
     * {@link #MAKE_NANOS}; on the server's own thread less ({@link #setCoarseMaking}), whose tick it would take from.
     */
    public void setCoarseMaking(long nanos) {
        makeNanos = nanos;
    }

    public static final long MAKE_NANOS = 2_000_000L;
    private long makeNanos = MAKE_NANOS;
    /**
     * The coarsest level a proof or a hierarchical test has made where it is not ({@link NavRegionHierarchy#obtain}): 64
     * blocks — a room, a pit, an island of a few dozen sections. Coarser ones it goes by where a long way had them made;
     * made for every proof, they would be made over all the ground round every body, as they were before they were made
     * on demand (doc 50 §5.16).
     */
    private static final int PROVING_LEVEL = 3;

    private final NavRegionHierarchy.Scratch hierarchyScratch = new NavRegionHierarchy.Scratch();
    /** Until when ({@link System#nanoTime}) this question makes coarse cells it meets not made — {@link #MAKE_NANOS}. */
    private long makeUntil;

    /**
     * Begins a search over the regions of {@code level} — the sections' own at 1, the hierarchy's cells' above — from
     * {@code start} toward the seeds; null when one of them cannot be carried up to it after all, or is carried up to
     * a cell other than one the search already read under its key — made again in between. Coarse cells it
     * meets not made it makes up to {@link #PROVING_LEVEL} — a proof's, a hierarchical test's.
     */
    @Nullable
    private NavRegionGraphSearch<?> beginRegions(int start, int level) {
        return beginRegions(start, level, PROVING_LEVEL);
    }

    /** {@link #beginRegions(int, int)}, making coarse cells up to {@code makeTo} — a long way's level, for its corridor. */
    @Nullable
    private NavRegionGraphSearch<?> beginRegions(int start, int level, int makeTo) {
        long allowed = allowedAreas();
        double startX = columnX(start) + 0.5;
        double startY = floorOf(start) / 16.0;
        double startZ = columnZ(start) + 0.5;
        if (level < 2) {
            NavRegionSearch regions = regionSearch;
            regions.begin(source, agent, allowed, links);
            if (!regions.from(sectionOf(start), start & 0xFFF, startX, startY, startZ)) {
                return null;
            }
            regions.toward(goalX, goalY, goalZ);
            for (int i = 0; i < seedCount; i++) {
                if (!regions.goal(sectionOf(seedNodes[i]), seedNodes[i] & 0xFFF)) {
                    return null;
                }
            }
            return regions;
        }
        NavCoarseSearch coarse = coarseSearch;
        coarse.begin(source, level, agent, allowed, makeUntil, makeTo, links);
        if (!coarse.from(sectionOf(start), start & 0xFFF, startX, startY, startZ)) {
            return null;
        }
        coarse.toward(goalX, goalY, goalZ);
        for (int i = 0; i < seedCount; i++) {
            if (!coarse.goal(sectionOf(seedNodes[i]), seedNodes[i] & 0xFFF)) {
                return null;
            }
        }
        return coarse;
    }

    /** The areas this search's filter lets the body onto, a bit per number. */
    private long allowedAreas() {
        long allowed = 0L;
        for (int area = 0; area < NavAreas.MAX; area++) {
            if (areaCost[area] >= 0f) {
                allowed |= 1L << area;
            }
        }
        return allowed;
    }

    /**
     * A search, in built ground first. A goal it does not reach there — the built ground gone through, or the budget
     * spent — with ground not built yet in or next to its section and met on the way, is searched for again going on
     * through that ground (doc 50 §5.8): a way through built ground found within the budget is the one taken, however
     * much shorter a guess through what nobody knows would be. A goal itself in such ground is searched for that way
     * at once. Never for a query that takes no partial path, nor for {@link #testPath}: a way on through ground nobody
     * knows is a partial path, and a second search with more nodes would answer another question.
     *
     * <p>Both share one budget, {@link #setOptimisticNodes} times the filter's: the second goes on with what the first
     * left, and only when that is more than the first spent — it goes through all of that again before it gets
     * anywhere new. On the server's own thread a search so costs no more than it did before ground not built was gone
     * on through.
     *
     * <p>A first search taking a partial path, its goal shown sealed off part way and every place the body may get to
     * known, goes for the nearest of those at once instead of on round toward the goal (doc 50 §5.12 G4c): the path to
     * it is the partial path — the one Unreal's {@code lastBestNode} is, given nodes enough. That search has what the
     * first left of the filter's nodes; not reached after all — the region graph lets through more than the search
     * walks — the query is searched for as it ever was, with the filter's nodes again: rare, and twice the work then.
     */
    private Result search(NavSectionSource source, NavPathQuery query, boolean build) {
        // never left over from a query before, whatever it ended on
        towardNearest = false;
        Result first = search(source, query, build, false, 0);
        if (towardNearest) {
            towardNearest = false;
            Result there = searchNearest(source, query, build);
            if (there != null) {
                uses |= USED_NEAREST;
                return there;
            }
            nearestRefused = true;
            try {
                first = search(source, query, build, false, 0);
            } finally {
                nearestRefused = false;
            }
        }
        // read before the next search begins: whether this one went on through ground not built yet already, and
        // whether its goal is in or next to such ground — and not shown out of reach by the region graph, which a way
        // on through ground nobody has built would never lead to
        boolean again = !optimistic
                && goalNearUnbuilt
                && !provenUnreachable
                && first.metUnknown()
                && first.status() == Status.PARTIAL
                && build
                && query.allowPartialPaths()
                && query.filter().cost(NavAreas.DEFAULT) >= 0f;
        if (!again || first.path() == null) {
            return first;
        }
        int spent = first.path().explored();
        long left = (long) query.filter().maxSearchNodes() * optimisticNodes - spent;
        return left > spent ? search(source, query, build, true, spent) : first;
    }

    /**
     * How many times the filter's node budget a search going on through ground not built yet may expand on this
     * instance — {@link #OPTIMISTIC_NODES} on a worker; 1 on the server's own thread, whose tick it would stall.
     */
    public void setOptimisticNodes(int times) {
        optimisticNodes = Math.max(1, times);
    }

    private int optimisticNodes = OPTIMISTIC_NODES;

    /** Set by a search: whether its goal is in or next to ground not built yet. */
    private boolean goalNearUnbuilt;
    /** Set by a first search that stopped to go for {@link #nearest} instead. */
    private boolean towardNearest;
    /** Set while a first search is had again after the nearest place was not reached: it goes for it no more. */
    private boolean nearestRefused;
    /** Set while a search heads for {@link #nearest}: reaching it is the partial path, and only reaching it. */
    private boolean reachAsPartial;

    /**
     * The search for {@link #nearest}, from the same start, by the same filter with what the first search left of its
     * nodes: its path, as a partial one — or null, not reached.
     */
    @Nullable
    private Result searchNearest(NavSectionSource source, NavPathQuery query, boolean build) {
        double[] at = nearest;
        nearest = null;
        NavQueryFilter left = query.filter().toBuilder()
                .maxSearchNodes(Math.max(1, query.filter().maxSearchNodes() - PROVE_AFTER))
                .build();
        NavPathQuery toward = new NavPathQuery(
                query.agent(),
                left,
                query.startX(),
                query.startY(),
                query.startZ(),
                at[0],
                at[1],
                at[2],
                0.0,
                false,
                true,
                query.costLimit(),
                query.recordExplored(),
                query.querier());
        reachAsPartial = true;
        try {
            Result there = search(source, toward, build, false, 0);
            return there.status() == Status.PARTIAL && (there.path() != null || !build) ? there : null;
        } finally {
            reachAsPartial = false;
        }
    }

    /**
     * The node of the cell {@link #nearest} names — the very cell, not the highest within half a block of its point, as
     * {@link #project} would take; {@link #NONE} when its section is not that one any more.
     */
    private int nearestNode(double x, double y, double z) {
        int slot = slot(NavSection.keyX(nearestKey), NavSection.keyY(nearestKey), NavSection.keyZ(nearestKey));
        if (slot == UNKNOWN_SLOT || nearestIndex >= sectionOf[slot].size()) {
            return NONE;
        }
        int node = slot << 12 | nearestIndex;
        return columnX(node) + 0.5 == x && columnZ(node) + 0.5 == z && floorOf(node) / 16.0 == y ? node : NONE;
    }

    /**
     * One search; {@code spent}: what a first one in built ground spent of the budget this one shares with it. One that
     * narrowed itself to a corridor and went through all of it short of the goal is had again without one (doc 50 §5.12
     * G4c-2): the region graph lets through more than the search walks, and a step on its way may be one the body
     * cannot take. Rare; twice the work then. One whose corridor was found under a coarser level's is had in a corridor
     * through the sections' own regions first — the coarse level's groups priced as plain ground, its way may not be
     * theirs — and only then without one: three times the work at most.
     */
    private Result search(
            NavSectionSource source, NavPathQuery query, boolean build, boolean onThroughUnbuilt, int spent) {
        corridorEmptied = false;
        corridorUnder = false;
        Result result = searchOnce(source, query, build, onThroughUnbuilt, spent);
        if (!corridorEmptied) {
            return result;
        }
        uses |= USED_AGAIN;
        if (corridorUnder) {
            corridorEmptied = false;
            corridorFlat = true;
            try {
                result = searchOnce(source, query, build, onThroughUnbuilt, spent);
            } finally {
                corridorFlat = false;
            }
            if (!corridorEmptied) {
                return result;
            }
        }
        corridorEmptied = false;
        corridorRefused = true;
        try {
            return searchOnce(source, query, build, onThroughUnbuilt, spent);
        } finally {
            corridorRefused = false;
        }
    }

    private Result searchOnce(
            NavSectionSource source, NavPathQuery query, boolean build, boolean onThroughUnbuilt, int spent) {
        try {
            begin(source, query.agent(), query.filter());
            querier = query.querier();
            costLimit = query.costLimit();
            goalX = query.goalX();
            goalY = query.goalY();
            goalZ = query.goalZ();
            goalNearUnbuilt = false;
            provenUnreachable = false;
            goalBound = -1;
            nearest = null;
            opened = 0;
            double accept = query.acceptRadius();
            acceptReach = accept * OCTILE_DISC;
            int start = projectStart(query.startX(), query.startY(), query.startZ());
            if (start == UNKNOWN) {
                return Result.of(Status.START_UNKNOWN, true);
            }
            if (start == NONE) {
                return Result.of(Status.NO_START, metUnknown);
            }
            int startStand = projected;
            int goal = reachAsPartial ? nearestNode(goalX, goalY, goalZ) : project(goalX, goalY, goalZ);
            goalStand = reachAsPartial ? (goal >= 0 ? floorOf(goal) : 0) : projected;
            // a goal on ground not built yet is not one known to be off the ground: it is headed for (doc 50 §5.8)
            if (goal == NONE && query.requireNavigableEndLocation()) {
                return Result.of(Status.NO_END, metUnknown);
            }
            if (goal == UNKNOWN && (!build || !query.allowPartialPaths())) {
                // never reached whole while nobody knows its ground: only a partial path heads for it
                return Result.of(query.allowPartialPaths() ? Status.PARTIAL : Status.FAIL, true);
            }
            aimAt(goal, accept);
            goalSx = (int) Math.floor(goalX) >> 4;
            goalSy = (int) Math.floor(goalY) >> 4;
            goalSz = (int) Math.floor(goalZ) >> 4;
            if (!onThroughUnbuilt
                    && !reachAsPartial
                    && goal != UNKNOWN
                    && (!build || !query.allowPartialPaths())
                    && provenUnreachable(start, goal, accept, false)) {
                // the region graph shows it out of reach: all a search could find is a partial path, and none is asked
                // for — answered without expanding a node (doc 50 §5.12)
                provenUnreachable = true;
                uses |= USED_PROVEN_UNREACHABLE;
                return new Result(
                        query.allowPartialPaths() ? Status.PARTIAL : Status.FAIL, null, metUnknown, explored(query));
            }
            if (onThroughUnbuilt || goal == UNKNOWN) {
                beginOptimism(start);
            }
            int budget = optimistic
                    ? (int) Math.min(Integer.MAX_VALUE, (long) filter.maxSearchNodes() * optimisticNodes - spent)
                    : filter.maxSearchNodes();
            openStart(start, startStand);
            int best = start;
            double bestDistance = distanceToGoal(start);
            int expanded = 0;
            // a search taking a partial path asks, once it has gone a while without getting there, whether the goal is
            // sealed off — and stops at the nearest the body can come (doc 50 §5.12 G4c)
            boolean askBound =
                    build && query.allowPartialPaths() && !onThroughUnbuilt && !optimistic && goal != UNKNOWN;
            boolean asked = false;
            // and any search in built ground, gone as long without getting there, goes on only through the corridor the
            // region graph shows the way in (doc 50 §5.12 G4c-2)
            boolean narrow = !onThroughUnbuilt && !optimistic && goal != UNKNOWN && !corridorRefused;
            boolean emptied = false;
            while (true) {
                if (heapSize == 0) {
                    if (legsOn && takeUpDropped()) {
                        continue;
                    }
                    emptied = true;
                    break;
                }
                int node = pop();
                if ((node & VIRTUAL) != 0) {
                    if (node == WAY_ON) {
                        // the goal, by way of ground not built yet: the path goes as far as the built ground does
                        if (!query.allowPartialPaths()) {
                            return new Result(Status.FAIL, null, metUnknown, explored(query));
                        }
                        return new Result(
                                Status.PARTIAL, build ? frontierPath(expanded) : null, metUnknown, explored(query));
                    }
                    int v = node & ~VIRTUAL;
                    if (virtualState[v] == CLOSED) {
                        continue;
                    }
                    virtualState[v] = CLOSED;
                    expanded++;
                    if (expanded >= budget) {
                        break;
                    }
                    expandVirtual(v);
                    continue;
                }
                int slot = node >>> 12;
                int index = node & 0xFFF;
                if (state[slot][index] == CLOSED) {
                    continue;
                }
                if (corridorOn && !inCorridor(slot, index)) {
                    // opened before there was a corridor, and outside it: left where it is
                    continue;
                }
                state[slot][index] = CLOSED;
                expanded++;
                // heading for the nearest place the body may reach: that place, and no other near it — a big body's at
                // the goal's height, as the cell under its corner holds a place at every height it stands at (stateAt)
                if (sameCell(node, goal) && (agent.footprint() == 1 || standOf(node) == goalStand)
                        || !reachAsPartial && accepted(node, accept)) {
                    return new Result(
                            reachAsPartial ? Status.PARTIAL : Status.SUCCESS,
                            build ? path(node, reachAsPartial, expanded) : null,
                            metUnknown,
                            explored(query));
                }
                double distance = distanceToGoal(node);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = node;
                }
                if (bestDistance <= goalBound) {
                    // nothing the body can reach is nearer the goal, and only a nearer one takes the best's place:
                    // where the rest of the search would end anyway, Unreal's lastBestNode — got to without the rest
                    break;
                }
                if (expanded >= budget) {
                    break;
                }
                if (askBound && expanded == PROVE_AFTER) {
                    askBound = false;
                    // the question's own look round the goal is not the search meeting ground nobody built: what
                    // the search met is what it says it met, and what decides on a second search
                    boolean met = metUnknown;
                    provenUnreachable = provenUnreachable(start, goal, accept, true, true);
                    metUnknown = met;
                    asked = provenUnreachable;
                    uses |= provenUnreachable ? USED_PROVEN_UNREACHABLE : 0;
                    if (bestDistance <= goalBound) {
                        nearest = null;
                        break;
                    }
                    if (nearest != null && !nearestRefused) {
                        // every place the body may get to known, and the nearest of them not got to yet: gone for at
                        // once (search(source, query, build)), not round on toward a goal it cannot reach
                        towardNearest = true;
                        break;
                    }
                }
                if (narrow && expanded == PROVE_AFTER && !provenUnreachable && corridor(start, goal, accept)) {
                    // what is open already stays open, what is closed closed: from here on, nothing outside it, and
                    // along it a leg at a time
                    beginLegs(node);
                }
                if (legsOn) {
                    onAlongLegs(node);
                }
                expand(node);
            }
            if (emptied && corridorOn) {
                // all of the corridor gone through, and the goal not in what the body got to: had again without one
                corridorEmptied = true;
                return Result.of(Status.FAIL, metUnknown);
            }
            // short of the goal: looked round only now, as a search that reaches it never needs to
            goalNearUnbuilt = goal == UNKNOWN || metUnknown && nearUnbuilt(goalSx, goalSy, goalSz);
            // not asked again once shown sealed part way through; shown nothing then (one level, a smaller budget),
            // asked as ever
            if (goalNearUnbuilt && !optimistic && goal != UNKNOWN && build && query.allowPartialPaths() && !asked) {
                // about to be searched for again on through ground not built yet — not when the region graph shows the
                // goal sealed off in built ground, which no way on through what is not built leads into. Only the
                // goal's side: a body sealed in still has the second search's larger budget to find a closer place in
                provenUnreachable = provenUnreachable(start, goal, accept, true);
                uses |= provenUnreachable ? USED_PROVEN_UNREACHABLE : 0;
            }
            if (!query.allowPartialPaths()) {
                return new Result(Status.FAIL, null, metUnknown, explored(query));
            }
            int guess = optimistic && expanded >= budget ? bestOpenVirtual() : NONE;
            if (guess != NONE) {
                // out of nodes on the way through ground not built yet: on along the best guess it had open — not back
                // to the built ground nearest the goal, which, round a wall, is its foot (doc 50 §5.8)
                return new Result(
                        Status.PARTIAL,
                        build ? frontierPath(VIRTUAL | guess, expanded) : null,
                        metUnknown,
                        explored(query));
            }
            return new Result(Status.PARTIAL, build ? path(best, true, expanded) : null, metUnknown, explored(query));
        } finally {
            finish();
        }
    }

    /** Near enough: within the acceptance radius across, and within a block up or down. */
    private boolean accepted(int node, double accept) {
        double dx = columnX(node) + agent.footprint() / 2.0 - goalX;
        double dz = columnZ(node) + agent.footprint() / 2.0 - goalZ;
        return dx * dx + dz * dz <= accept * accept && Math.abs(standOf(node) - goalY * 16.0) <= ACCEPT_HEIGHT;
    }

    // ---- other questions ----

    /**
     * The place nearest ({@code x}, {@code y}, {@code z}) where this agent can be — Unreal's
     * {@code ProjectPointToNavigation}: in a column overlapping {@code extentXZ} blocks across from the point and
     * {@code extentY} up or down, a cell with room for the body, ground the filter allows, and nothing this body cannot
     * use (a ladder's rung, water it neither swims nor walks), the nearest by straight distance to the point. The
     * location is the body's centre on that cell — the column's centre, where the data says a body fits — not the
     * point; null when there is none, or none known.
     */
    public NavLocation projectPoint(
            NavSectionSource source,
            NavAgent agent,
            NavQueryFilter filter,
            double x,
            double y,
            double z,
            double extentXZ,
            double extentY) {
        try {
            begin(source, agent, filter);
            int best = nearest(x, y, z, extentXZ, extentY);
            return best == NONE ? null : locationOf(best, nearestStand);
        } finally {
            finish();
        }
    }

    /** Where the body stands on what {@link #nearest} found, sixteenths. */
    private int nearestStand;

    /**
     * {@link #projectPoint}'s search, on a search already begun: the node nearest the point within the extent, or
     * {@link #NONE}; {@link #nearestStand} where a body stands on it.
     */
    private int nearest(double x, double y, double z, double extentXZ, double extentY) {
        double half = agent.footprint() / 2.0;
        int reach = (int) Math.ceil(extentXZ) + 1;
        int cornerX = (int) Math.floor(x - half + 0.5);
        int cornerZ = (int) Math.floor(z - half + 0.5);
        int top = (int) Math.floor((y + extentY) * 16);
        int bottom = (int) Math.ceil((y - extentY) * 16);
        int best = NONE;
        int bestStand = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int gz = cornerZ - reach; gz <= cornerZ + reach; gz++) {
            for (int gx = cornerX - reach; gx <= cornerX + reach; gx++) {
                double dx = gx + half - x;
                double dz = gz + half - z;
                if (Math.abs(dx) > extentXZ + half || Math.abs(dz) > extentXZ + half) {
                    continue;
                }
                int found = heightsAt(gx, gz, top, bottom);
                for (int c = 0; c < found; c++) {
                    int node;
                    int standing;
                    if (agent.footprint() == 1) {
                        node = heightNode[c];
                        standing = floorOf(node);
                        if (!usableHere(node)) {
                            continue;
                        }
                    } else {
                        standing = heights[c];
                        if (!footprintUsable(gx, gz, standing)) {
                            continue;
                        }
                        node = toFoot.node[0];
                    }
                    double dy = standing / 16.0 - y;
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = node;
                        bestStand = standing;
                    }
                }
            }
        }
        nearestStand = bestStand;
        return best;
    }

    // what heightsAt found: each height, and for a body a block wide its cell
    private int[] heights = new int[16];
    private int[] heightNode = new int[16];

    /**
     * The heights, sixteenths, a body cornered at ({@code gx}, {@code gz}) may stand at with its feet in
     * [{@code bottom}, {@code top}], into {@link #heights} — and for a body a block wide, the cells, into
     * {@link #heightNode}: the floors of its own column, or for a big body every floor of any of its columns
     * ({@link Footprint}), once each. How many.
     */
    private int heightsAt(int gx, int gz, int top, int bottom) {
        if (agent.footprint() == 1) {
            column(gx, gz, top, bottom);
            if (heightNode.length < colCount) {
                heightNode = new int[colCount];
            }
            System.arraycopy(colNode, 0, heightNode, 0, colCount);
            return colCount;
        }
        int k = agent.footprint();
        int count = 0;
        for (int i = 0; i < k; i++) {
            for (int j = 0; j < k; j++) {
                column(gx + i, gz + j, top, bottom);
                for (int c = 0; c < colCount; c++) {
                    int floor = floorOf(colNode[c]);
                    boolean seen = false;
                    for (int h = 0; h < count && !seen; h++) {
                        seen = heights[h] == floor;
                    }
                    if (!seen) {
                        if (count == heights.length) {
                            heights = Arrays.copyOf(heights, count * 2);
                        }
                        heights[count++] = floor;
                    }
                }
            }
        }
        return count;
    }

    /**
     * Whether a big body may stand cornered at ({@code gx}, {@code gz}) at {@code standing}: its footprint there, left
     * in {@link #toFoot}, on ground the filter allows, in water it can be in.
     */
    private boolean footprintUsable(int gx, int gz, int standing) {
        return toFoot.standsAt(this, gx, gz, standing)
                && allows(situated(toFoot.area, toFoot.under ? UNDER : 0))
                && (!toFoot.swims || allows(SWIM_AREA));
    }

    /**
     * Whether the body may be at {@code node} standing at {@code standing}: {@link #usableHere}, or a big body's
     * {@link #footprintUsable}.
     */
    private boolean usableAt(int node, int standing) {
        return agent.footprint() == 1 ? usableHere(node) : footprintUsable(columnX(node), columnZ(node), standing);
    }

    /**
     * Whether {@code node}, the body standing at {@code standing}, is a place on the ground ({@link #isGround}) — for a
     * big body, its whole footing.
     */
    private boolean groundAt(int node, int standing) {
        return agent.footprint() == 1
                ? isGround(node)
                : toFoot.standsAt(this, columnX(node), columnZ(node), standing) && toFoot.ground;
    }

    /**
     * A random place this agent can walk to from where it stands within {@code radius} blocks across — Unreal's
     * {@code GetRandomReachablePointInRadius}: every place on the ground reachable with the filter's moves and within
     * the radius is as likely as any other, as far as the filter's node budget reaches. The search spreads by distance
     * from the start, never past the radius. Null when the start stands on nothing, or on ground the filter will not
     * have.
     */
    public NavLocation randomReachable(
            NavSectionSource source,
            NavAgent agent,
            NavQueryFilter filter,
            double x,
            double y,
            double z,
            double radius,
            RandomGenerator random) {
        try {
            begin(source, agent, filter);
            flood = true;
            floodRadius = radius;
            estimatePerBlock = 0f;
            goalX = x;
            goalY = y;
            goalZ = z;
            int start = project(x, y, z);
            int startStand = projected;
            if (start < 0 || !usableAt(start, startStand)) {
                return null;
            }
            openStart(start, startStand);
            int chosen = NONE;
            int chosenStand = 0;
            int within = 0;
            int expanded = 0;
            while (heapSize > 0 && expanded < filter.maxSearchNodes()) {
                int node = pop();
                int slot = node >>> 12;
                int index = node & 0xFFF;
                if (state[slot][index] == CLOSED) {
                    continue;
                }
                state[slot][index] = CLOSED;
                expanded++;
                // reservoir sampling over places on the ground: the n-th found replaces the choice with chance 1/n
                if (groundAt(node, stand[slot][index]) && random.nextInt(++within) == 0) {
                    chosen = node;
                    chosenStand = stand[slot][index];
                }
                expand(node);
            }
            return chosen == NONE ? null : locationOf(chosen, chosenStand);
        } finally {
            finish();
        }
    }

    /**
     * A random place on the navigation data within {@code radius} blocks across of the point and as much up or down —
     * Unreal's {@code GetRandomPointInNavigableRadius}: reachable from it or not, every place on the ground with room
     * for the body and ground the filter allows as likely as any other. Null when there is none, or none known.
     */
    public NavLocation randomNavigable(
            NavSectionSource source,
            NavAgent agent,
            NavQueryFilter filter,
            double x,
            double y,
            double z,
            double radius,
            RandomGenerator random) {
        try {
            begin(source, agent, filter);
            double half = agent.footprint() / 2.0;
            int reach = (int) Math.ceil(radius) + 1;
            int cornerX = (int) Math.floor(x - half + 0.5);
            int cornerZ = (int) Math.floor(z - half + 0.5);
            int top = (int) Math.floor((y + radius) * 16);
            int bottom = (int) Math.ceil((y - radius) * 16);
            int chosen = NONE;
            int chosenStand = 0;
            int within = 0;
            for (int gz = cornerZ - reach; gz <= cornerZ + reach; gz++) {
                for (int gx = cornerX - reach; gx <= cornerX + reach; gx++) {
                    double dx = gx + half - x;
                    double dz = gz + half - z;
                    if (dx * dx + dz * dz > radius * radius) {
                        continue;
                    }
                    int found = heightsAt(gx, gz, top, bottom);
                    for (int c = 0; c < found; c++) {
                        int node;
                        int standing;
                        if (agent.footprint() == 1) {
                            node = heightNode[c];
                            standing = floorOf(node);
                            if (!isGround(node) || !usableHere(node)) {
                                continue;
                            }
                        } else {
                            standing = heights[c];
                            if (!footprintUsable(gx, gz, standing) || !toFoot.ground) {
                                continue;
                            }
                            node = toFoot.node[0];
                        }
                        if (random.nextInt(++within) == 0) {
                            chosen = node;
                            chosenStand = standing;
                        }
                    }
                }
            }
            return chosen == NONE ? null : locationOf(chosen, chosenStand);
        } finally {
            finish();
        }
    }

    /** A place a body stands on its own feet: not a rung, not the surface of deep water, not a door's way. */
    private boolean isGround(int node) {
        long cell = cellOf(node);
        return !NavCell.has(cell, NavCell.NO_FLOOR | NavCell.CLIMB | NavCell.SCAFFOLD | NavCell.DOOR | NavCell.GATE)
                && waterState(cell, agent) == DRY;
    }

    /**
     * Whether this body can be in this cell at all: room, ground it goes onto in the situation it would be in there,
     * water it can be in — swimming, if it swims there, being something it may do.
     */
    private boolean usableHere(int node) {
        long cell = cellOf(node);
        if (NavCell.headroom(cell) < agent.height16()
                || !allows(situated(areaOf(node, agent.height16()), situations(cell)))
                || swimsIn(cell) && !allows(SWIM_AREA)) {
            return false;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR) && !NavCell.has(cell, NavCell.SWIM)) {
            return false;
        }
        // what the body does in water is the body's — its capabilities — and a filter only says where it may go
        return switch (waterState(cell, agent)) {
            case SURFACE ->
                agent.can(NavCapabilities.SWIM)
                        || !NavCell.has(cell, NavCell.NO_FLOOR) && agent.can(NavCapabilities.WALK_UNDERWATER);
            case SUBMERGED -> agent.can(NavCapabilities.WALK_UNDERWATER);
            default -> true;
        };
    }

    private NavLocation locationOf(int node, int standing) {
        double half = agent.footprint() / 2.0;
        return new NavLocation(
                columnX(node) + half,
                standing / 16.0,
                columnZ(node) + half,
                sectionOf(node).key(),
                node & 0xFFF);
    }

    private void begin(NavSectionSource source, NavAgent agent, NavQueryFilter filter) {
        this.source = source;
        this.agent = agent;
        this.filter = filter;
        this.makeUntil = makeNanos > 0 ? System.nanoTime() + makeNanos : Long.MIN_VALUE;
        this.walkTicks = 20f / Math.max(0.01f, agent.walkSpeed());
        this.swimTicks = 20f / Math.max(0.01f, agent.swimSpeed());
        compileAreas(agent, filter);
        this.estimatePerBlock = cheapestPerBlock() * filter.cheapestGround() * filter.heuristicScale();
        this.acceptReach = 0;
        this.costLimit = Float.MAX_VALUE;
        this.flood = false;
        this.optimistic = false;
        slots.clear();
        Arrays.fill(cacheKey, Long.MIN_VALUE);
        slotCount = 0;
        heapSize = 0;
        metUnknown = false;
        virtualOf.clear();
        virtualCount = 0;
        wayOnParent = NONE;
        wayOnG = Float.MAX_VALUE;
        links = source.links();
        querier = null;
        viaLink.clear();
        int steps = links.size();
        if (linkFrom.length < steps) {
            linkFrom = new int[steps];
            linkTo = new int[steps];
        }
        Arrays.fill(linkFrom, 0, steps, UNRESOLVED);
        Arrays.fill(linkTo, 0, steps, UNRESOLVED);
    }

    /**
     * What crossing a link of {@code area}, {@code length} long, costs: its length at walking pace times its area's cost —
     * never under what the estimate takes a block to cost, which keeps it consistent — and its area's entering cost;
     * negative where this search never goes.
     */
    private float linkCost(int area, double length) {
        float multiplier = areaCost[area];
        if (multiplier < 0f) {
            return -1f;
        }
        return (float) length * Math.max(estimatePerBlock, walkTicks * multiplier) + areaEntering[area];
    }

    /** The node the end of link step {@code e} it leaves from ({@code from}) or comes to lands on; or why none. */
    private int landed(int e, boolean from) {
        int[] cache = from ? linkFrom : linkTo;
        int node = cache[e];
        if (node == UNRESOLVED) {
            if (from) {
                links.landFrom(e, slotSections, landing);
            } else {
                links.landTo(e, slotSections, landing);
            }
            node = landing.unknown
                    ? UNKNOWN
                    : landing.section == null ? NONE : slots.get(landing.section.key()) << 12 | landing.index;
            cache[e] = node;
        }
        return node;
    }

    /**
     * Across the links that start at {@code node} — Recast's off-mesh connections: to the cell each one's other
     * end lands on, when the body may cross it (its area, what that needs, the link's own say) and be there.
     */
    private void acrossLinks(int node) {
        for (int e : links.from(sectionOf(node).key())) {
            if (!sameCell(landed(e, true), node)) {
                continue;
            }
            int area = links.area(e);
            if (!allows(area) || !linkAllowed(e)) {
                continue;
            }
            int to = landed(e, false);
            if (to < 0) {
                continue;
            }
            int standing;
            int ground;
            int situations;
            if (agent.footprint() > 1) {
                if (!toFoot.evaluate(this, columnX(to), columnZ(to), floorOf(to), agent.step16(), agent.step16())) {
                    continue;
                }
                standing = toFoot.top;
                ground = toFoot.area;
                situations = toFoot.under ? UNDER : 0;
                to = stateAt(toFoot.node[0], standing);
            } else {
                if (!usableHere(to)) {
                    continue;
                }
                long cell = cellOf(to);
                standing = floorOf(to);
                ground = areaOf(to, agent.height16());
                situations = situations(cell);
            }
            if (!allows(situated(ground, situations))) {
                continue;
            }
            float across = linkCost(
                    area,
                    NavLinkSet.length(
                            columnX(to) - columnX(node),
                            (standing - standOf(node)) / 16.0,
                            columnZ(to) - columnZ(node)));
            // and what landing on other ground costs, as any move pays it
            int before = arrived[node >>> 12][node & 0xFFF] & 0xFF;
            if ((before & ARRIVED_GROUND) != ground) {
                across += areaEntering[ground];
            }
            if (relax(node, to, NavPath.LINK, across, standing, ground, situations)) {
                viaLink.put(to, e);
            }
        }
    }

    /** Whether the smart link of step {@code e}, if it is one, lets this search's asker plan across it. */
    private boolean linkAllowed(int e) {
        NavLinkCustom custom = links.custom(e);
        if (custom == null) {
            return true;
        }
        try {
            return custom.isLinkPathfindingAllowed(querier);
        } catch (RuntimeException | LinkageError failure) {
            // one add-on's mistake keeps its link out of the way, not the search from answering
            WarnOnce.warn(
                    "nav-link-allowed-" + custom.getClass().getName(),
                    "navigation link {} could not say whether it may be planned across; taken as not: {}",
                    custom,
                    failure.toString());
            return false;
        }
    }

    /**
     * The least a block across can cost by any move this agent and filter allow, before the ground's own multiplier —
     * what the estimate may assume. Every move's time is at least a walk's, or a swim's, times its area's multiplier
     * (taking the plain walk alone, a cheap jump or a fast swimmer made it an overestimate) — every kind of move's, an
     * add-on's door's opening among them, which is walked ({@link NavAreas#isOpening}: never swimming's); the two
     * situations never cost under the ground.
     */
    private float cheapestPerBlock() {
        float per = walkTicks;
        int count = NavAreas.count();
        for (int area = 0; area < count; area++) {
            if (area != DOORWAY_AREA
                    && area != UNDERWATER_AREA
                    && NavAreas.byIndex(area).isMove()) {
                per = cheaper(per, area, area == SWIM_AREA ? swimTicks : walkTicks);
            }
        }
        return per;
    }

    private float cheaper(float per, int area, float base) {
        return areaCost[area] < 0f ? per : Math.min(per, base * areaCost[area]);
    }

    /**
     * What each area costs this search, by number (doc 50 §5.10): negative where this agent never goes — it cannot do
     * what the area needs ({@link NavArea#requires}), whatever the filter — or the filter keeps it off; else the
     * filter's cost, its own or overriding the area's. Worked out once a search, as Unreal's filter is once a query.
     */
    private void compileAreas(NavAgent agent, NavQueryFilter filter) {
        int count = NavAreas.count();
        for (int i = 0; i < NavAreas.MAX; i++) {
            areaCost[i] = i < count ? filter.costFor(agent, i) : -1f;
            areaEntering[i] = i < count ? filter.entering(i) : 0f;
        }
    }

    /** Whether this agent goes onto area number {@code area} this search. */
    private boolean allows(int area) {
        return areaCost[area] >= 0f;
    }

    /**
     * What this search went through, when {@code query} asked — every node it closed and every one still open,
     * copied out of its arrays now it has finished, so the search itself is not slowed (doc 50 §5.6). Past what is
     * kept, the expanded ones go in first: they are what the search went through; the open ones only where it might
     * have gone next. Null when it did not ask.
     */
    @Nullable
    private NavSearchTrace explored(NavPathQuery query) {
        if (!query.recordExplored()) {
            return null;
        }
        int reached = 0;
        int expanded = 0;
        for (int slot = 0; slot < slotCount; slot++) {
            byte[] states = state[slot];
            int cells = sectionOf[slot].size();
            for (int i = 0; i < cells; i++) {
                if (states[i] != UNSEEN) {
                    reached++;
                    expanded += states[i] == CLOSED ? 1 : 0;
                }
            }
        }
        int count = Math.min(reached, NavSearchTrace.MAX_NODES);
        int[] xs = new int[count];
        int[] zs = new int[count];
        int[] stands = new int[count];
        float[] costs = new float[count];
        BitSet closed = new BitSet(count);
        int n = 0;
        for (byte wanted : new byte[] {CLOSED, OPEN}) {
            for (int slot = 0; slot < slotCount && n < count; slot++) {
                byte[] states = state[slot];
                int cells = sectionOf[slot].size();
                for (int i = 0; i < cells && n < count; i++) {
                    // one let go of where a leg ended is open, as far as anyone looking is concerned
                    if (states[i] != wanted && (wanted != OPEN || states[i] != DROPPED)) {
                        continue;
                    }
                    int node = slot << 12 | i;
                    xs[n] = columnX(node);
                    zs[n] = columnZ(node);
                    stands[n] = stand[slot][i];
                    costs[n] = g[slot][i];
                    closed.set(n, wanted == CLOSED);
                    n++;
                }
            }
        }
        return new NavSearchTrace(xs, zs, stands, costs, closed, count, agent.footprint(), reached, expanded);
    }

    /** Lets go of everything the question read — the source holds a level. */
    private void finish() {
        for (int i = 0; i < slotCount; i++) {
            sectionOf[i] = null;
        }
        dropCorridor();
        slotCount = 0;
        source = null;
        agent = null;
        filter = null;
        links = NavLinkSet.EMPTY;
        querier = null;
    }

    // ---- sections and cells ----

    private int slot(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        int hash = (int) (key ^ key >>> 21 ^ key >>> 42) & 63;
        int found;
        if (cacheKey[hash] == key) {
            found = cacheSlot[hash];
        } else {
            found = slots.get(key);
            if (found == NONE) {
                found = load(key, sx, sy, sz);
            }
            cacheKey[hash] = key;
            cacheSlot[hash] = found;
        }
        // met every time it is read, not only the first: a question's look round the goal that read it first, its
        // meeting put back, must not hide the search's own
        if (found == UNKNOWN_SLOT) {
            metUnknown = true;
        }
        return found;
    }

    private int load(long key, int sx, int sy, int sz) {
        NavSection section = source.section(sx, sy, sz);
        if (section == null) {
            slots.put(key, UNKNOWN_SLOT);
            metUnknown = true;
            return UNKNOWN_SLOT;
        }
        int slot = newSlot(section);
        slots.put(key, slot);
        return slot;
    }

    /** A slot for the cells of {@code section}, nothing reached in it yet — a section's own, or another height's. */
    private int newSlot(NavSection section) {
        int slot = slotCount++;
        if (slot >= sectionOf.length) {
            int grown = sectionOf.length * 2;
            sectionOf = Arrays.copyOf(sectionOf, grown);
            g = Arrays.copyOf(g, grown);
            parent = Arrays.copyOf(parent, grown);
            stand = Arrays.copyOf(stand, grown);
            reached = Arrays.copyOf(reached, grown);
            arrived = Arrays.copyOf(arrived, grown);
            state = Arrays.copyOf(state, grown);
            corridorBits = Arrays.copyOf(corridorBits, grown);
            wayOf = Arrays.copyOf(wayOf, grown);
            heightNext = Arrays.copyOf(heightNext, grown);
        }
        sectionOf[slot] = section;
        heightNext[slot] = NONE;
        corridorBits[slot] = corridorOn ? regionsInCorridor(section) : null;
        wayOf[slot] = corridorOn ? wayIn(section) : null;
        int cells = section.size();
        if (state[slot] == null || state[slot].length < cells) {
            int size = Math.max(cells, 64);
            g[slot] = new float[size];
            parent[slot] = new int[size];
            stand[slot] = new int[size];
            reached[slot] = new byte[size];
            arrived[slot] = new byte[size];
            state[slot] = new byte[size];
        } else {
            Arrays.fill(state[slot], 0, cells, UNSEEN);
        }
        return slot;
    }

    /**
     * The node of a big body standing at {@code standing} over the cell {@code cell} under its corner column. Hanging
     * over that column, it may stand at several heights over the one cell — on a floor beside the corner, and on
     * another more than its height above that one — and each is a place of its own: a node in another slot over the
     * same section ({@link #heightNext}), so the search keeps every one of them. A body a block wide stands on its cell:
     * the cell is the node.
     */
    private int stateAt(int cell, int standing) {
        if (agent.footprint() == 1) {
            return cell;
        }
        int index = cell & 0xFFF;
        int slot = cell >>> 12;
        while (state[slot][index] != UNSEEN && stand[slot][index] != standing) {
            int next = heightNext[slot];
            if (next == NONE) {
                next = newSlot(sectionOf[slot]);
                heightNext[slot] = next;
            }
            slot = next;
        }
        return slot << 12 | index;
    }

    /** Whether nodes {@code a} and {@code b} are over the same cell — at whatever height ({@link #stateAt}). */
    private boolean sameCell(int a, int b) {
        return a >= 0 && b >= 0 && (a & 0xFFF) == (b & 0xFFF) && sectionOf[a >>> 12] == sectionOf[b >>> 12];
    }

    private NavSection sectionOf(int node) {
        return sectionOf[node >>> 12];
    }

    private long cellOf(int node) {
        return sectionOf[node >>> 12].cell(node & 0xFFF);
    }

    private static int floorOf(NavSection section, long cell) {
        return ((section.y() << 4) + NavCell.y(cell)) * 16 + NavCell.floor(cell);
    }

    private int floorOf(int node) {
        return floorOf(sectionOf(node), cellOf(node));
    }

    private int standOf(int node) {
        return stand[node >>> 12][node & 0xFFF];
    }

    private int columnX(int node) {
        return (sectionOf(node).x() << 4) + NavCell.x(cellOf(node));
    }

    private int columnZ(int node) {
        return (sectionOf(node).z() << 4) + NavCell.z(cellOf(node));
    }

    private int blockY(int node) {
        return (sectionOf(node).y() << 4) + NavCell.y(cellOf(node));
    }

    /**
     * The cells of column ({@code gx}, {@code gz}) with floors in [{@code bottom}, {@code top}], highest first,
     * into {@link #colNode}. A section on the way that is not known is passed over (and noted as met): what
     * lies under it is still found — a cell's own headroom already stops at what nobody knows.
     */
    private void column(int gx, int gz, int top, int bottom) {
        colCount = 0;
        colUnknown = false;
        int sx = gx >> 4;
        int sz = gz >> 4;
        int lx = gx & 15;
        int lz = gz & 15;
        for (int sy = top >> 8; sy >= bottom >> 8; sy--) {
            int slot = slot(sx, sy, sz);
            if (slot == UNKNOWN_SLOT) {
                colUnknown = true;
                continue;
            }
            NavSection section = sectionOf[slot];
            int start = section.columnStart(lx, lz);
            for (int i = section.columnEnd(lx, lz) - 1; i >= start; i--) {
                int floor = floorOf(section, section.cell(i));
                if (floor > top) {
                    continue;
                }
                if (floor < bottom) {
                    return;
                }
                if (colCount < colNode.length) {
                    colNode[colCount++] = slot << 12 | i;
                }
            }
        }
    }

    /**
     * The highest cell of column ({@code gx}, {@code gz}) with its floor in [{@code bottom}, {@code top}] that holds a
     * big body up ({@link Footprint}): a floor, or the top of water it swims — not a rung, as it climbs nothing, nor
     * the top of water it sinks through. {@link #NONE} with none; {@link #colUnknown} as {@link #column} left it.
     */
    private int holding(int gx, int gz, int top, int bottom) {
        column(gx, gz, top, bottom);
        boolean swims = agent.can(NavCapabilities.SWIM);
        for (int c = 0; c < colCount; c++) {
            long cell = cellOf(colNode[c]);
            if (!NavCell.has(cell, NavCell.NO_FLOOR) || swims && NavCell.has(cell, NavCell.SWIM)) {
                return colNode[c];
            }
        }
        return NONE;
    }

    /** The cell whose feet are in block ({@code gx}, {@code by}, {@code gz}). */
    private int cellAt(int gx, int by, int gz) {
        int slot = slot(gx >> 4, by >> 4, gz >> 4);
        if (slot == UNKNOWN_SLOT) {
            return UNKNOWN;
        }
        int index = sectionOf[slot].find(gx & 15, by & 15, gz & 15);
        return index < 0 ? NONE : slot << 12 | index;
    }

    /**
     * The node a body whose footprint is centred at ({@code x}, {@code z}) with its feet at {@code y} stands
     * on: the highest cell within half a block above its feet and two below — for a big body, the highest floor under
     * any of its columns there ({@link Footprint}) — and where it stands on it in {@link #projected}. {@link #UNKNOWN}
     * when nothing is found and some of that is not known.
     */
    private int project(double x, double y, double z) {
        double half = agent.footprint() / 2.0;
        int ax = (int) Math.floor(x - half + 0.5);
        int az = (int) Math.floor(z - half + 0.5);
        int feet = (int) Math.floor(y * 16.0);
        if (agent.footprint() > 1) {
            if (toFoot.evaluate(this, ax, az, feet, 8, 32)) {
                projected = toFoot.top;
                return toFoot.node[0];
            }
            if (toFoot.unknown) {
                return UNKNOWN;
            }
        } else {
            column(ax, az, feet + 8, feet - 32);
            if (colCount > 0) {
                projected = floorOf(colNode[0]);
                return colNode[0];
            }
            if (colUnknown) {
                return UNKNOWN;
            }
        }
        // nothing under the point itself: the nearest place within Unreal's query extent, as its search puts both ends
        // on the mesh (findNearestPoly with DefaultQueryExtent) — a body standing past a ledge's edge, held up by the
        // ledge, or a goal there, is the ledge's; looked for under the point alone, it was nowhere, and a body
        // following somebody gave up the moment they stood at an edge
        int best = nearest(x, y, z, QUERY_EXTENT_XZ, QUERY_EXTENT_Y);
        projected = nearestStand;
        return best;
    }

    /** Where the body stands on the node {@link #project} or {@link #projectStart} last gave, sixteenths. */
    private int projected;
    /** Where the body stands at the goal of the search under way, as {@link #projected} said. */
    private int goalStand;

    /**
     * A search's start: {@link #project}, but a body that swims sunk in deep water — its head under, the bottom no
     * ground it walks — starts from the top of the water over it, where it swims: from the bottom it went nowhere, and an
     * idle swimmer sinks (doc 59 §11).
     */
    private int projectStart(double x, double y, double z) {
        int start = project(x, y, z);
        if (start < 0
                || !agent.can(NavCapabilities.SWIM)
                || agent.can(NavCapabilities.WALK_UNDERWATER)
                || waterState(cellOf(start), agent) != SUBMERGED) {
            return start;
        }
        double half = agent.footprint() / 2.0;
        int ax = (int) Math.floor(x - half + 0.5);
        int az = (int) Math.floor(z - half + 0.5);
        int feet = (int) Math.floor(y * 16.0);
        column(ax, az, feet + SWIM_UP_TO * 16, feet + 8);
        for (int i = colCount - 1; i >= 0; i--) {
            int surface = colNode[i];
            if (waterState(cellOf(surface), agent) != SURFACE) {
                continue;
            }
            int floor = floorOf(surface);
            if (agent.footprint() == 1) {
                projected = floor;
                return surface;
            }
            if (toFoot.standsAt(this, ax, az, floor)) {
                projected = floor;
                return toFoot.node[0];
            }
            break;
        }
        return start;
    }

    /** How far up through water a sunk swimmer's start looks for its top, blocks. */
    private static final int SWIM_UP_TO = 32;

    /**
     * Unreal's {@code DefaultQueryExtent} (50, 50, 250 cm: {@code DEFAULT_NAV_QUERY_EXTENT_HORIZONTAL} and
     * {@code DEFAULT_NAV_QUERY_EXTENT_VERTICAL}): how far across, and up or down, the place nearest a search's end is looked for when there is
     * none under it.
     */
    static final double QUERY_EXTENT_XZ = 0.5;

    static final double QUERY_EXTENT_Y = 2.5;

    /**
     * How a cell holds {@code agent}: {@link #DRY} (water too shallow to swim in counts as dry), at the
     * {@link #SURFACE} — floating, or with its head out over the bottom — or {@link #SUBMERGED}, its head under.
     */
    static int waterState(long cell, NavAgent agent) {
        if (!NavCell.has(cell, NavCell.SWIM)) {
            return DRY;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR)) {
            return SURFACE;
        }
        return NavCell.water(cell) * 2 < agent.height16() ? SURFACE : SUBMERGED;
    }

    /**
     * Whether the body is swimming when it is in {@code cell}, by its state there and what it can do — what it does,
     * not what a filter lets it: a swimmer swims in water deep enough to, and a filter keeping it out of swimming
     * keeps it out of that water rather than having it wade.
     */
    private boolean swimsIn(long cell) {
        return waterState(cell, agent) == SURFACE && agent.can(NavCapabilities.SWIM);
    }

    /** The surface cell the water over {@code bottom} reaches up to — where a swimmer that enters low comes up. */
    private int surfaceAbove(int bottom) {
        long cell = cellOf(bottom);
        int floor = floorOf(bottom);
        int surfaceAt = floor + NavCell.water(cell) * 2;
        int gx = columnX(bottom);
        int gz = columnZ(bottom);
        column(gx, gz, surfaceAt, floor + 1);
        for (int c = colCount - 1; c >= 0; c--) {
            long above = cellOf(colNode[c]);
            if (NavCell.has(above, NavCell.NO_FLOOR) && NavCell.has(above, NavCell.SWIM)) {
                return colNode[c];
            }
        }
        return NONE;
    }

    // ---- the search ----

    private void open(int node, int standing, float cost, int from, byte kind, int landed, int situations) {
        int slot = node >>> 12;
        int index = node & 0xFFF;
        // one let go of where a leg ended was opened, and counted, before
        if (state[slot][index] == UNSEEN) {
            opened++;
        }
        g[slot][index] = cost;
        parent[slot][index] = from;
        stand[slot][index] = standing;
        reached[slot][index] = kind;
        arrived[slot][index] = (byte) (landed | situations << ARRIVED_SITUATIONS);
        state[slot][index] = OPEN;
        push(node, cost + estimate(node) * TIE_BREAK);
    }

    /**
     * Opens the search's first node, the body standing at {@code standing} on it ({@link #projected}): reached by
     * nothing, on what it stands on — a big body's whole footprint.
     */
    private void openStart(int start, int standing) {
        long cell = cellOf(start);
        if (agent.footprint() > 1 && toFoot.standsAt(this, columnX(start), columnZ(start), standing)) {
            open(start, standing, 0f, NONE, NavPath.START, toFoot.area, toFoot.under ? UNDER : 0);
        } else {
            open(start, standing, 0f, NONE, NavPath.START, areaOf(start, agent.height16()), situations(cell));
        }
    }

    /**
     * {@code landed}: the ground the move ends on, by number, and {@code situations} what it is in there — what the
     * body stands on at {@code to}, and the next move out of it changes from.
     */
    private boolean relax(int from, int to, byte kind, float cost, int standing, int landed, int situations) {
        if (cost < 0f) {
            return false;
        }
        int slot = to >>> 12;
        int index = to & 0xFFF;
        byte seen = state[slot][index];
        if (seen == CLOSED || corridorOn && !inCorridor(slot, index)) {
            return false;
        }
        if (flood) {
            // spreading for a random place: by distance, and never past the radius
            double dx = columnX(to) + agent.footprint() / 2.0 - goalX;
            double dz = columnZ(to) + agent.footprint() / 2.0 - goalZ;
            if (dx * dx + dz * dz > floodRadius * floodRadius) {
                return false;
            }
            boolean across = columnX(from) != columnX(to) && columnZ(from) != columnZ(to);
            cost = kind == NavPath.LINK
                    ? (float) Math.hypot(columnX(to) - columnX(from), columnZ(to) - columnZ(from))
                    : across ? SQRT2 : 1f;
        }
        float total = g[from >>> 12][from & 0xFFF] + cost;
        if (total > costLimit || seen == OPEN && total >= g[slot][index]) {
            return false;
        }
        open(to, standing, total, from, kind, landed, situations);
        return true;
    }

    /**
     * Sets what {@link #estimate} measures to: the middles of the columns within {@code accept} of the goal, and the
     * goal node's own ({@code goal}, when it is on the ground) — or, with none of either, the goal point. A radius over
     * {@link #LISTED_RADIUS} is not listed column by column: the estimate is to the disc's edge instead.
     */
    private void aimAt(int goal, double accept) {
        targetCount = 0;
        if (accept > LISTED_RADIUS) {
            return;
        }
        double half = agent.footprint() / 2.0;
        // the goal node, where it is on the ground: a search stops there as well as within the radius
        int goalColumnX = Integer.MIN_VALUE;
        int goalColumnZ = Integer.MIN_VALUE;
        if (goal >= 0) {
            goalColumnX = columnX(goal);
            goalColumnZ = columnZ(goal);
            targetX[0] = goalColumnX + half;
            targetZ[0] = goalColumnZ + half;
            targetCount = 1;
        }
        if (accept > 0) {
            int x0 = (int) Math.floor(goalX - half - accept);
            int x1 = (int) Math.ceil(goalX - half + accept);
            int z0 = (int) Math.floor(goalZ - half - accept);
            int z1 = (int) Math.ceil(goalZ - half + accept);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    double dx = x + half - goalX;
                    double dz = z + half - goalZ;
                    if (dx * dx + dz * dz > accept * accept || x == goalColumnX && z == goalColumnZ) {
                        continue;
                    }
                    targetX[targetCount] = x + half;
                    targetZ[targetCount] = z + half;
                    targetCount++;
                }
            }
        }
        if (targetCount == 0) {
            // off the ground and with no column within reach of it: the goal point itself
            targetX[0] = goalX;
            targetZ[0] = goalZ;
            targetCount = 1;
        }
    }

    private float estimate(int node) {
        if (estimatePerBlock == 0f) {
            return 0f;
        }
        return (float) (toTargets(columnX(node) + agent.footprint() / 2.0, columnZ(node) + agent.footprint() / 2.0)
                        * estimatePerBlock)
                * (legsOn ? LEG_WEIGHT : 1f);
    }

    /** The least octile distance across from (x, z) to where a search may stop — what {@link #estimate} prices. */
    private double toTargets(double x, double z) {
        if (targetCount == 0) {
            // to the disc's edge: two bounds that never overstate — the octile one less the most a radius can be in
            // octile terms, and the straight one less the radius — the larger kept
            double dx = x - goalX;
            double dz = z - goalZ;
            return Math.max(
                    0,
                    Math.max(octile(dx, dz) - acceptReach, Math.sqrt(dx * dx + dz * dz) - acceptReach / OCTILE_DISC));
        }
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < targetCount; i++) {
            nearest = Math.min(nearest, octile(x - targetX[i], z - targetZ[i]));
        }
        return nearest;
    }

    // ---- ground not built yet (doc 50 §5.8) ----

    /**
     * This search goes on through ground not built yet — within a box round the start and the goal, so a goal nobody
     * can reach does not send it off for ever. Not with a filter that keeps off plain ground: that is what such ground
     * is taken to be.
     */
    private void beginOptimism(int start) {
        float plain = filter.cost(NavAreas.DEFAULT);
        if (plain < 0f) {
            return;
        }
        optimistic = true;
        uses |= USED_UNBUILT;
        // plain ground walked — and never under what the estimate takes a block to cost, which keeps it consistent
        unknownPerBlock = Math.max(estimatePerBlock, walkTicks * plain);
        int startSx = columnX(start) >> 4;
        int startSy = blockY(start) >> 4;
        int startSz = columnZ(start) >> 4;
        int margin = Math.max(UNKNOWN_MARGIN, Math.max(Math.abs(goalSx - startSx), Math.abs(goalSz - startSz)));
        boxMinX = Math.min(startSx, goalSx) - margin;
        boxMaxX = Math.max(startSx, goalSx) + margin;
        boxMinZ = Math.min(startSz, goalSz) - margin;
        boxMaxZ = Math.max(startSz, goalSz) + margin;
        boxMinY = Math.min(startSy, goalSy) - 1;
        boxMaxY = Math.max(startSy, goalSy) + 1;
    }

    /** Whether section ({@code sx}, {@code sy}, {@code sz}) or one of the 26 round it is not built. */
    private boolean nearUnbuilt(int sx, int sy, int sz) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    // asked of the source itself: a look round the goal is not ground this search met
                    if (source.section(sx + dx, sy + dy, sz + dz) == null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * From {@code from} on into column ({@code gx}, {@code gz}), section {@code sy}, where nothing is known: when
     * that section is not built, into its stand-in node — priced as plain ground walked to its middle. Built, with
     * nothing in it to go into, it is a wall or a drop, as ever.
     */
    private void frontier(int from, int gx, int gz, int sy) {
        if (!optimistic) {
            return;
        }
        int sx = gx >> 4;
        int sz = gz >> 4;
        if (slot(sx, sy, sz) != UNKNOWN_SLOT) {
            return;
        }
        int v = virtualAt(sx, sy, sz);
        if (v != NONE) {
            double x = columnX(from) + agent.footprint() / 2.0;
            double z = columnZ(from) + agent.footprint() / 2.0;
            relaxVirtual(from, v, (float) (octile((sx << 4) + 8 - x, (sz << 4) + 8 - z) * unknownPerBlock));
        }
    }

    /** A big body's way on into ground not built yet: the columns its footprint would come into. */
    private void frontierAhead(int from, int fx, int fz, int dx, int dz) {
        int k = agent.footprint();
        int standing = standOf(from);
        for (int i = 0; i < k; i++) {
            int gx = dx > 0 ? fx + k : dx < 0 ? fx - 1 : fx + i;
            int gz = dz > 0 ? fz + k : dz < 0 ? fz - 1 : fz + i;
            frontier(from, gx, gz, nearestUnknown(gx, gz, standing));
        }
    }

    /**
     * The section of column ({@code gx}, {@code gz}) not built yet that a body standing at {@code standing} goes on
     * into: its own height's, else the nearest above or below it of those it could step, jump or drop into — the one
     * above on a tie; its own height's when there is none, which {@link #frontier} then passes over. For a hillside
     * going on past the top or the foot of what is built (doc 50 §5.8). The nearest, for a body of any width: a wide
     * body's once looked at the farthest within reach, past the ones between, and a narrow body's at the highest and
     * the lowest met.
     */
    private int nearestUnknown(int gx, int gz, int standing) {
        int sx = gx >> 4;
        int sz = gz >> 4;
        int sy = standing >> 8;
        if (slot(sx, sy, sz) == UNKNOWN_SLOT) {
            return sy;
        }
        int up = (standing + Math.max(agent.step16(), agent.jump16())) >> 8;
        int down = (standing - Math.max(agent.drop16(), agent.step16())) >> 8;
        for (int d = 1; sy + d <= up || sy - d >= down; d++) {
            boolean above = sy + d <= up && slot(sx, sy + d, sz) == UNKNOWN_SLOT;
            boolean below = sy - d >= down && slot(sx, sy - d, sz) == UNKNOWN_SLOT;
            if (above && (!below || ((sy + d) << 8) - standing <= standing - ((sy - d + 1) << 8))) {
                return sy + d;
            }
            if (below) {
                return sy - d;
            }
        }
        return sy;
    }

    /**
     * A section not built yet, walked through: on into each one round it at the same height that is not built either,
     * and up or down one — and to the goal, from a section next to the goal's own. Never back into built ground: what
     * is built is known, and is reached through built ground.
     */
    private void expandVirtual(int v) {
        long key = virtualKey[v];
        int sx = NavSection.keyX(key);
        int sy = NavSection.keyY(key);
        int sz = NavSection.keyZ(key);
        int node = VIRTUAL | v;
        if (Math.abs(sx - goalSx) <= 1 && Math.abs(sy - goalSy) <= 1 && Math.abs(sz - goalSz) <= 1) {
            relaxWayOn(node, (float) (toTargets((sx << 4) + 8, (sz << 4) + 8) * unknownPerBlock));
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dz != 0) {
                    onInto(node, sx + dx, sy, sz + dz, (dx != 0 && dz != 0 ? SQRT2 : 1f) * 16 * unknownPerBlock);
                }
            }
        }
        onInto(node, sx, sy + 1, sz, 16 * unknownPerBlock);
        onInto(node, sx, sy - 1, sz, 16 * unknownPerBlock);
    }

    /** From a section not built yet on into section ({@code sx}, {@code sy}, {@code sz}), if it is not built either. */
    private void onInto(int from, int sx, int sy, int sz, float cost) {
        if (source.section(sx, sy, sz) != null) {
            return;
        }
        int v = virtualAt(sx, sy, sz);
        if (v != NONE) {
            relaxVirtual(from, v, cost);
        }
    }

    /** The stand-in node of section ({@code sx}, {@code sy}, {@code sz}), made the first time; none outside the box. */
    private int virtualAt(int sx, int sy, int sz) {
        if (sx < boxMinX || sx > boxMaxX || sy < boxMinY || sy > boxMaxY || sz < boxMinZ || sz > boxMaxZ) {
            return NONE;
        }
        long key = NavSection.key(sx, sy, sz);
        int v = virtualOf.get(key);
        if (v != NONE) {
            return v;
        }
        v = virtualCount++;
        if (v == virtualKey.length) {
            int grown = v * 2;
            virtualKey = Arrays.copyOf(virtualKey, grown);
            virtualG = Arrays.copyOf(virtualG, grown);
            virtualParent = Arrays.copyOf(virtualParent, grown);
            virtualState = Arrays.copyOf(virtualState, grown);
        }
        virtualKey[v] = key;
        virtualState[v] = UNSEEN;
        virtualOf.put(key, v);
        return v;
    }

    private void relaxVirtual(int from, int v, float cost) {
        if (virtualState[v] == CLOSED) {
            return;
        }
        float total = costSoFar(from) + cost;
        if (total > costLimit || virtualState[v] == OPEN && total >= virtualG[v]) {
            return;
        }
        if (virtualState[v] == UNSEEN) {
            opened++;
        }
        virtualG[v] = total;
        virtualParent[v] = from;
        virtualState[v] = OPEN;
        double x = (NavSection.keyX(virtualKey[v]) << 4) + 8;
        double z = (NavSection.keyZ(virtualKey[v]) << 4) + 8;
        push(VIRTUAL | v, total + (float) (toTargets(x, z) * estimatePerBlock) * TIE_BREAK);
    }

    /** The goal, through ground not built yet: nothing left to estimate. */
    private void relaxWayOn(int from, float cost) {
        float total = costSoFar(from) + cost;
        if (total > costLimit || wayOnParent != NONE && total >= wayOnG) {
            return;
        }
        wayOnG = total;
        wayOnParent = from;
        push(WAY_ON, total);
    }

    private float costSoFar(int node) {
        return (node & VIRTUAL) != 0 ? virtualG[node & ~VIRTUAL] : g[node >>> 12][node & 0xFFF];
    }

    /**
     * The path to where the way through ground not built yet leaves the built ground: back along the stand-in nodes
     * to the first, whose way in is the cell it left from — and that section, not built, what the path goes on into.
     */
    private NavPath frontierPath(int expanded) {
        return frontierPath(wayOnParent, expanded);
    }

    /** The path to where the way through ground not built yet that {@code virtual}, a stand-in node, lies on leaves the built ground. */
    private NavPath frontierPath(int virtual, int expanded) {
        int v = virtual & ~VIRTUAL;
        while ((virtualParent[v] & VIRTUAL) != 0) {
            v = virtualParent[v] & ~VIRTUAL;
        }
        return path(virtualParent[v], true, true, expanded, virtualKey[v]);
    }

    /** The open stand-in node the search would have taken next — the best guess it had left; {@link #NONE} with none. */
    private int bestOpenVirtual() {
        int best = NONE;
        float bestKey = Float.MAX_VALUE;
        for (int v = 0; v < virtualCount; v++) {
            if (virtualState[v] != OPEN) {
                continue;
            }
            double x = (NavSection.keyX(virtualKey[v]) << 4) + 8;
            double z = (NavSection.keyZ(virtualKey[v]) << 4) + 8;
            float key = virtualG[v] + (float) (toTargets(x, z) * estimatePerBlock) * TIE_BREAK;
            if (key < bestKey) {
                bestKey = key;
                best = v;
            }
        }
        return best;
    }

    private static double octile(double dx, double dz) {
        double ax = Math.abs(dx);
        double az = Math.abs(dz);
        return Math.max(ax, az) + (SQRT2 - 1) * Math.min(ax, az);
    }

    private double distanceToGoal(int node) {
        double dx = columnX(node) + agent.footprint() / 2.0 - goalX;
        double dy = standOf(node) / 16.0 - goalY;
        double dz = columnZ(node) + agent.footprint() / 2.0 - goalZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void expand(int node) {
        boolean east = side(node, 0, 1, 0);
        boolean west = side(node, 1, -1, 0);
        boolean south = side(node, 2, 0, 1);
        boolean north = side(node, 3, 0, -1);
        if (east && south) {
            diagonal(node, 0, 2, 1, 1);
        }
        if (east && north) {
            diagonal(node, 0, 3, 1, -1);
        }
        if (west && south) {
            diagonal(node, 1, 2, -1, 1);
        }
        if (west && north) {
            diagonal(node, 1, 3, -1, -1);
        }
        if (agent.footprint() == 1) {
            climbVertically(node);
        }
        if (!links.isEmpty()) {
            acrossLinks(node);
        }
    }

    // ---- one side, a body a block wide ----

    /**
     * The moves into the column at ({@code dx}, {@code dz}), relaxed; true when one is a level walk (or a level swim),
     * which is what a diagonal needs both sides to be.
     */
    private boolean side(int from, int side, int dx, int dz) {
        sideKind[side] = 0;
        if (agent.footprint() > 1) {
            return bigSide(from, side, dx, dz);
        }
        long fromCell = cellOf(from);
        if (doorway(from, dx, dz, true) == BLOCKED) {
            return false;
        }
        int standing = standOf(from);
        int step = agent.step16();
        int gx = columnX(from) + dx;
        int gz = columnZ(from) + dz;
        // up as far as a jump, a climb over or a climb out of water reaches; down as far as a fall it takes — and a
        // step down is a walk, whatever falls it takes
        column(
                gx,
                gz,
                standing + Math.max(16 + step, Math.max(agent.jump16(), agent.swimExit16())),
                standing - Math.max(agent.drop16(), step));
        int walk = NONE;
        int jump = NONE;
        int hold = NONE;
        boolean swimming = swimsIn(fromCell);
        for (int c = 0; c < colCount; c++) {
            int node = colNode[c];
            long cell = cellOf(node);
            if (NavCell.has(cell, NavCell.NO_FLOOR)
                    && NavCell.has(cell, NavCell.SWIM)
                    && !agent.can(NavCapabilities.SWIM)) {
                // a surface a body that does not swim sinks through, to what is under it
                continue;
            }
            if (NavCell.has(cell, NavCell.NO_FLOOR)
                    && NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD)
                    && !agent.can(NavCapabilities.CLIMB)) {
                // and a rung hanging over nothing, one that does not climb falls through — a vine over a pond is no
                // wall to a body that cannot hold on to it
                continue;
            }
            int rise = floorOf(node) - standing;
            if (rise > step) {
                if (swimming
                        && rise <= agent.swimExit16()
                        && waterState(cell, agent) == DRY
                        && !NavCell.has(cell, NavCell.NO_FLOOR)) {
                    // out of the water onto the bank: the mover climbs out, as vanilla's swimmer does. Ground, not a
                    // rung hanging over the water — that is no bank, and it would hide the water under it
                    walk = node;
                    break;
                }
                if (rise <= 16 + step && waterState(cell, agent) == DRY && stairWalked(node, cell, rise, dx, dz)) {
                    walk = node;
                    break;
                }
                if (hold == NONE && rise <= 16 + step) {
                    hold = node;
                }
                if (jump == NONE && rise <= agent.jump16()) {
                    jump = node;
                }
                continue;
            }
            walk = node;
            break;
        }
        if (walk == NONE && jump == NONE && hold == NONE && colUnknown) {
            // nothing known to go into, and not all of it known: on into what is not (doc 50 §5.8)
            frontier(from, gx, gz, nearestUnknown(gx, gz, standing));
        }
        boolean level = walk >= 0 && walkInto(from, side, walk, standing, dx, dz, fromCell);
        boolean holding = NavCell.has(fromCell, NavCell.CLIMB | NavCell.SCAFFOLD);
        if (holding) {
            if (hold >= 0) {
                climbOver(from, hold, standing, dx, dz, fromCell);
            }
        } else if (jump >= 0 && waterState(fromCell, agent) == DRY) {
            jumpOnto(from, jump, standing, dx, dz, fromCell);
        }
        return level;
    }

    /** Whether a rise of more than a step onto {@code node} is walked, up a stair's front from this side. */
    private boolean stairWalked(int node, long cell, int rise, int dx, int dz) {
        int profile = NavCell.profile(cell);
        if (profile == 0) {
            return false;
        }
        NavEntryProfiles profiles = sectionOf(node).profiles();
        int side = dx > 0
                ? NavEntryProfiles.WEST
                : dx < 0 ? NavEntryProfiles.EAST : dz > 0 ? NavEntryProfiles.NORTH : NavEntryProfiles.SOUTH;
        int walked = Math.max(rise - profiles.entryLow(profile, side), profiles.maxInnerRise(profile, side));
        return walked <= agent.step16();
    }

    /**
     * Whether a descent of {@code drop} off {@code fromNode} along ({@code dx}, {@code dz}) is walked: a step, or down
     * a stair's front — the way up it from this side, backwards. Taken as a drop instead, a filter excluding drops let a
     * body go up the stairs but not down.
     */
    private boolean descentWalked(int fromNode, long fromCell, int drop, int dx, int dz, boolean diagonal) {
        if (drop <= agent.step16()) {
            return true;
        }
        int profile = NavCell.profile(fromCell);
        if (profile == 0 || diagonal || drop > 16 + agent.step16()) {
            return false;
        }
        NavEntryProfiles profiles = sectionOf(fromNode).profiles();
        // leaving through the side a body walking the other way would come in by
        int side = dx > 0
                ? NavEntryProfiles.EAST
                : dx < 0 ? NavEntryProfiles.WEST : dz > 0 ? NavEntryProfiles.SOUTH : NavEntryProfiles.NORTH;
        int walked = Math.max(drop - profiles.entryLow(profile, side), profiles.maxInnerRise(profile, side));
        return walked <= agent.step16();
    }

    /** The walk (or drop, or swim) into {@code target}; true when it is level enough for a diagonal. */
    private boolean walkInto(int from, int side, int target, int standing, int dx, int dz, long fromCell) {
        long cell = cellOf(target);
        int floor = floorOf(target);
        int rise = floor - standing;
        int height = agent.height16();
        // room for the body at the height it comes in at; none is a wall, whatever is under it
        if (NavCell.headroom(cell) < Math.max(standing, floor) - floor + height) {
            return false;
        }
        if (rise > 0 && NavCell.headroom(fromCell) < rise + height) {
            return false;
        }
        int landing = target;
        boolean swims;
        // what it does in the water is what it can do; whether it may is the move's cost — the swim's, the bottom's
        switch (waterState(cell, agent)) {
            case SURFACE -> {
                if (agent.can(NavCapabilities.SWIM)) {
                    swims = true;
                } else if (!NavCell.has(cell, NavCell.NO_FLOOR) && agent.can(NavCapabilities.WALK_UNDERWATER)) {
                    swims = false;
                } else {
                    return false;
                }
            }
            case SUBMERGED -> {
                if (agent.can(NavCapabilities.WALK_UNDERWATER)) {
                    swims = false;
                } else if (agent.can(NavCapabilities.SWIM)) {
                    // in under the surface: a swimmer comes up at the top of this water
                    landing = surfaceAbove(target);
                    if (landing < 0 || NavCell.headroom(cellOf(landing)) < height) {
                        return false;
                    }
                    swims = true;
                } else {
                    return false;
                }
            }
            default -> swims = false;
        }
        boolean fromSwims = swimsIn(fromCell);
        long landCell = cellOf(landing);
        int landFloor = floorOf(landing);
        byte kind;
        if (swims) {
            kind = NavPath.SWIM;
        } else {
            if (fromSwims && rise > agent.swimExit16()) {
                return false;
            }
            if (rise > 0 || descentWalked(from, fromCell, -rise, dx, dz, false)) {
                kind = NavPath.WALK;
            } else if (-rise <= agent.drop16()) {
                kind = NavPath.DROP;
            } else {
                return false;
            }
            if (NavCell.has(landCell, NavCell.NO_FLOOR)) {
                // a rung with nothing under it is caught hold of
                kind = NavPath.CLIMB;
            }
        }
        int door = doorway(landing, dx, dz, false);
        if (door == BLOCKED) {
            return false;
        }
        if (door == OPENS) {
            if (kind != NavPath.WALK || Math.abs(rise) > agent.step16()) {
                return false;
            }
            kind = NavPath.DOOR;
        }
        if (kind == NavPath.CLIMB && !allows(CLIMB_AREA)) {
            return false;
        }
        // what it touches on the way: the ground it ends on, and on the way down whatever the fall passes
        int reach = kind == NavPath.DROP ? standing - landFloor + height : height;
        int ground = areaOf(landing, reach);
        int situations = situations(landCell);
        int slow = slowOf(landing, reach);
        float cost = cost(from, landing, kind, false, landFloor - standing, ground, situations, slow, true);
        if (fromSwims && rise > agent.step16() && cost >= 0f) {
            // climbing out up the bank's face takes about a jump's air time — not a jump, the swim lifts it
            cost += JUMP_EXTRA;
        }
        int landed = reach == height ? ground : areaOf(landing, height);
        relax(from, landing, kind, cost, landFloor, landed, situations);
        boolean level = Math.abs(rise) <= agent.step16()
                && !NavCell.has(landCell, NavCell.NO_FLOOR | NavCell.DOOR)
                && door == FREE
                && !NavCell.has(landCell, NavCell.GATE)
                && landing == target
                && (kind == NavPath.WALK && !fromSwims || kind == NavPath.SWIM && fromSwims);
        if (level) {
            sideKind[side] = kind;
            sideNode[side] = landing;
            sideStand[side] = landFloor;
            sideArea[side] = ground;
            sideSituations[side] = situations;
            sideSlow[side] = slow;
        }
        return level;
    }

    /** A jump onto {@code target}, more than a step up. */
    private void jumpOnto(int from, int target, int standing, int dx, int dz, long fromCell) {
        long cell = cellOf(target);
        int floor = floorOf(target);
        int rise = floor - standing;
        int height = agent.height16();
        if (NavCell.headroom(cell) < height || NavCell.headroom(fromCell) < rise + height) {
            return;
        }
        int water = waterState(cell, agent);
        if (water == SUBMERGED
                || water == SURFACE
                        && !agent.can(NavCapabilities.SWIM)
                        && (NavCell.has(cell, NavCell.NO_FLOOR) || !agent.can(NavCapabilities.WALK_UNDERWATER))) {
            return;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR)
                && !NavCell.has(cell, NavCell.SWIM)
                && (!agent.can(NavCapabilities.CLIMB) || !allows(CLIMB_AREA))) {
            // a rung in mid-air is caught only by a body that climbs — and then it is climbing, which a filter may
            // keep it out of as it keeps it off a walk onto one
            return;
        }
        if (doorway(target, dx, dz, false) != FREE) {
            // a shut door is walked into and opened, never jumped at
            return;
        }
        // the body rises through its own column first: what hangs there within the jump counts
        int landed = areaOf(target, height);
        int ground = worse(landed, areaOf(from, rise + height));
        int situations = situations(cell);
        int slow = Math.max(slowOf(target, height), slowOf(from, rise + height));
        relax(
                from,
                target,
                NavPath.JUMP,
                cost(from, target, NavPath.JUMP, false, rise, ground, situations, slow, true),
                floor,
                landed,
                situations);
    }

    /** Holding a ladder, up it and over onto {@code target}: up to a block and a step up. */
    private void climbOver(int from, int target, int standing, int dx, int dz, long fromCell) {
        if (!allows(CLIMB_AREA)) {
            return;
        }
        long cell = cellOf(target);
        int floor = floorOf(target);
        int rise = floor - standing;
        int height = agent.height16();
        if (NavCell.headroom(cell) < height
                || NavCell.headroom(fromCell) < rise + height
                || waterState(cell, agent) != DRY
                || doorway(target, dx, dz, false) != FREE) {
            return;
        }
        int ground = areaOf(target, height);
        int situations = situations(cell);
        int slow = slowOf(target, height);
        relax(
                from,
                target,
                NavPath.CLIMB,
                cost(from, target, NavPath.CLIMB, false, rise, ground, situations, slow, true),
                floor,
                ground,
                situations);
    }

    /**
     * Whether a door or gate in node {@code node}'s cell lets this agent through along ({@code dx}, {@code dz}), and
     * whether it must be opened first. Leaving a doorway, only the axis matters.
     *
     * <p>A door's panel takes {@code 16 − DOORWAY} of its block across, shut or open — open, it lies along one side of
     * the doorway — so a body wider than {@link #DOORWAY} never fits through. An open gate has nothing to collide with.
     * Opening one is its area's ({@link #openingArea}): what it needs, what it costs.
     */
    private int doorway(int node, int dx, int dz, boolean leaving) {
        long cell = cellOf(node);
        boolean alongAxis = NavCell.has(cell, NavCell.AXIS_X) ? dz == 0 : dx == 0;
        if (NavCell.has(cell, NavCell.DOOR)) {
            if (!alongAxis || agent.width16() > DOORWAY) {
                return BLOCKED;
            }
            if (leaving) {
                return FREE;
            }
            if (NavCell.has(cell, NavCell.OPEN)) {
                return allows(DOORWAY_AREA) ? FREE : BLOCKED;
            }
            return NavCell.has(cell, NavCell.BY_HAND) && allows(openingArea(node)) ? OPENS : BLOCKED;
        }
        if (NavCell.has(cell, NavCell.GATE)) {
            if (NavCell.has(cell, NavCell.OPEN)) {
                return FREE;
            }
            if (!alongAxis) {
                return BLOCKED;
            }
            // a gate an add-on keeps for redstone is no more opened than an iron door
            return leaving ? FREE : NavCell.has(cell, NavCell.BY_HAND) && allows(openingArea(node)) ? OPENS : BLOCKED;
        }
        return FREE;
    }

    /**
     * The area of opening the door or gate at {@code node} (doc 50 §5.10): an add-on's own, as its block table
     * entry says ({@link NavSection#opening}), or the built-in one of its kind.
     */
    private int openingArea(int node) {
        int own = sectionOf(node).opening(node & 0xFFF);
        if (own >= 0) {
            return own;
        }
        return NavCell.has(cellOf(node), NavCell.GATE) ? GATE_AREA : DOOR_AREA;
    }

    /** Up and down a ladder's column; and down into one from the cell standing on it. */
    private void climbVertically(int node) {
        if (!allows(CLIMB_AREA)) {
            return;
        }
        long cell = cellOf(node);
        int gx = columnX(node);
        int gz = columnZ(node);
        int by = blockY(node);
        int standing = standOf(node);
        int height = agent.height16();
        if (NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD)) {
            int up = cellAt(gx, by + 1, gz);
            if (up >= 0) {
                long above = cellOf(up);
                // a door is gone through along its axis only — opened on the way in, a shut one's panel across the
                // way out — never climbed up into; nor is a shut gate, a bar across its middle; an open gate has
                // nothing in the way
                if (NavCell.headroom(above) >= height
                        && waterState(above, agent) == DRY
                        && !NavCell.has(above, NavCell.DOOR)
                        && !(NavCell.has(above, NavCell.GATE) && !NavCell.has(above, NavCell.OPEN))) {
                    int floor = floorOf(up);
                    int ground = areaOf(up, height);
                    int situations = situations(above);
                    relax(
                            node,
                            up,
                            NavPath.CLIMB,
                            cost(
                                    node,
                                    up,
                                    NavPath.CLIMB,
                                    false,
                                    floor - standing,
                                    ground,
                                    situations,
                                    slowOf(up, height),
                                    false),
                            floor,
                            ground,
                            situations);
                }
            }
        }
        int down = cellAt(gx, by - 1, gz);
        if (down >= 0) {
            long below = cellOf(down);
            if (NavCell.has(below, NavCell.CLIMB | NavCell.SCAFFOLD) && waterState(below, agent) == DRY) {
                int floor = floorOf(down);
                int ground = areaOf(down, height);
                int situations = situations(below);
                relax(
                        node,
                        down,
                        NavPath.CLIMB,
                        cost(
                                node,
                                down,
                                NavPath.CLIMB,
                                false,
                                floor - standing,
                                ground,
                                situations,
                                slowOf(down, height),
                                false),
                        floor,
                        ground,
                        situations);
            }
        }
    }

    // ---- diagonals ----

    /**
     * Between two level sides, the cell across the corner — if it is as level, and the body has room over all four
     * columns it crosses at the height of the highest of their floors, paying for the worst ground among the three it
     * moves into.
     */
    private void diagonal(int from, int a, int b, int dx, int dz) {
        byte kind = sideKind[a];
        if (kind != sideKind[b]) {
            return;
        }
        if (agent.footprint() > 1) {
            bigDiagonal(from, a, b, dx, dz, kind);
            return;
        }
        long fromCell = cellOf(from);
        int standing = standOf(from);
        int step = agent.step16();
        int gx = columnX(from) + dx;
        int gz = columnZ(from) + dz;
        column(gx, gz, standing + step, standing - step);
        if (colCount == 0) {
            return;
        }
        int target = colNode[0];
        long cell = cellOf(target);
        int floor = floorOf(target);
        if (NavCell.has(cell, NavCell.NO_FLOOR | NavCell.DOOR | NavCell.CLIMB | NavCell.SCAFFOLD)
                || NavCell.has(cell, NavCell.GATE) && !NavCell.has(cell, NavCell.OPEN)
                || swimsIn(cell) != (kind == NavPath.SWIM)
                || kind == NavPath.WALK
                        && waterState(cell, agent) != DRY
                        && !agent.can(NavCapabilities.WALK_UNDERWATER)) {
            return;
        }
        int height = agent.height16();
        int top = Math.max(Math.max(standing, floor), Math.max(sideStand[a], sideStand[b]));
        if (NavCell.headroom(fromCell) < top - standing + height
                || NavCell.headroom(cell) < top - floor + height
                || NavCell.headroom(cellOf(sideNode[a])) < top - sideStand[a] + height
                || NavCell.headroom(cellOf(sideNode[b])) < top - sideStand[b] + height) {
            return;
        }
        // the worst of the three cells it moves into, and every situation it passes through on the way
        int landed = areaOf(target, height);
        int ground = worse(landed, worse(sideArea[a], sideArea[b]));
        int situations = situations(cell);
        int slow = Math.max(slowOf(target, height), Math.max(sideSlow[a], sideSlow[b]));
        relax(
                from,
                target,
                kind,
                cost(
                        from,
                        target,
                        kind,
                        true,
                        floor - standing,
                        ground,
                        situations | sideSituations[a] | sideSituations[b],
                        slow,
                        true),
                floor,
                landed,
                situations);
    }

    // ---- big bodies ----

    /**
     * A big body's footprint: the cell under each of its columns, the floor it stands on, the worst ground, and whether
     * it swims, or walks the bottom of water ({@link #UNDER}) — some column in water it does not swim.
     *
     * <p>It stands on the highest floor under it, as a box rests on whatever is highest under any part of it. The
     * columns within a step of that floor are its footing: what it stands on, and the ground and water it is on. Over
     * the others it hangs — past a ledge's edge, over the stair below the one it is on, across a trench narrower than
     * it is, from a bank over the water — and each of those needs only room for the body above it, nothing in that
     * room that hurts or holds, and no deeper a drop under it than the body would take. Moving a column at a time,
     * part of a body wider than a block is always still below when it goes up anything higher than a step, and still
     * above going down: asked to stand within a step everywhere, as it once was, it went up and down nothing but steps —
     * no block, no stair, no ledge, no bank out of the water.
     *
     * <p>What holds it up is a floor, or the top of water it swims ({@link #holding}) — never a rung, as it climbs
     * nothing and falls past a ladder or a vine as through the air, nor water it does not swim, which it sinks
     * through. All of its footing in water it swims, it swims; some in water and some on dry ground, it wades — walks
     * the bottom; only some of it on the top of deep water is no place: it cannot half float.
     *
     * <p>Its place in the search is the cell under its corner column ({@link #node}{@code [0]}) at the height it stands
     * at ({@link #stateAt}): hanging, the corner column may be a low one, and the one cell under it is a place at every
     * height the body stands at over it.
     */
    private static final class Footprint {
        int[] node = new int[4];
        int top;
        /** The ground it stands on, and how much it is held back there: the worst over its columns. */
        int area;

        int slow;
        /**
         * The same on its way in ({@link #evaluate}) or out of it ({@link #through}): what it stands on, and what hangs
         * in the space it is swept through — the shaft of a drop into it, the rise of a jump out of it.
         */
        int passArea;

        int passSlow;
        boolean swims;
        boolean under;
        /** Whether none of what it stands on is in water — swum, waded or walked the bottom of. */
        boolean dry;
        /** Whether every column it stands on is ground of its own: no scaffolding, no gate's way, no water. */
        boolean ground;
        /** Whether a column it would be over had nothing under it found, and part of what was looked at is not known. */
        boolean unknown;

        /**
         * Evaluates the footprint cornered at ({@code gx}, {@code gz}) for a body coming from standing height
         * {@code from}: it stands on the highest cell holding it up of any column with its floor within {@code up}
         * above and {@code down} below {@code from}; under each other column, the highest holding it up below that.
         * False when no column has one in reach, a column has nothing under the body within the drop it takes, a column
         * is no place for it (a doorway, a shut gate), it would half float, or a column has no room for it at the
         * height it comes in at.
         */
        boolean evaluate(NavPathfinder search, int gx, int gz, int from, int up, int down) {
            NavAgent agent = search.agent;
            int k = agent.footprint();
            int count = k * k;
            if (node.length < count) {
                node = new int[count];
            }
            top = Integer.MIN_VALUE;
            unknown = false;
            for (int i = 0; i < k; i++) {
                for (int j = 0; j < k; j++) {
                    int n = i * k + j;
                    node[n] = search.holding(gx + i, gz + j, from + up, from - down);
                    if (node[n] == NONE) {
                        unknown |= search.colUnknown;
                        continue;
                    }
                    top = Math.max(top, search.floorOf(node[n]));
                }
            }
            if (top == Integer.MIN_VALUE) {
                return false;
            }
            int step = agent.step16();
            int hang = Math.max(agent.drop16(), step);
            for (int i = 0; i < k; i++) {
                for (int j = 0; j < k; j++) {
                    int n = i * k + j;
                    if (node[n] != NONE) {
                        continue;
                    }
                    // nothing in reach: what it would hang over, as deep as it would drop
                    node[n] = search.holding(gx + i, gz + j, top, top - hang);
                    if (node[n] == NONE) {
                        unknown |= search.colUnknown;
                        return false;
                    }
                }
            }
            int height = agent.height16();
            int comesIn = Math.max(from, top);
            int wet = 0;
            int floating = 0;
            int footing = 0;
            boolean inWater = false;
            area = -1;
            slow = 0;
            ground = true;
            for (int n = 0; n < count; n++) {
                NavSection section = search.sectionOf(node[n]);
                int i = node[n] & 0xFFF;
                long cell = section.cell(i);
                int floor = search.floorOf(node[n]);
                if (floor < top - hang
                        || NavCell.has(cell, NavCell.DOOR)
                        || NavCell.has(cell, NavCell.GATE) && !NavCell.has(cell, NavCell.OPEN)
                        || NavCell.headroom(cell) < comesIn - floor + height) {
                    return false;
                }
                if (floor < top - step) {
                    // hung over: only what hangs up in the body counts
                    int over = hazardArea(section, i, top - floor, top - floor + height, search.areaCost);
                    if (over >= 0) {
                        area = search.worse(area, over);
                        slow = Math.max(slow, hazardSlow(section, i, top - floor, top - floor + height));
                    }
                    continue;
                }
                footing++;
                int water = waterState(cell, agent);
                if (water == SUBMERGED && !agent.can(NavCapabilities.WALK_UNDERWATER)) {
                    return false;
                }
                if (water == SURFACE && agent.can(NavCapabilities.SWIM)) {
                    wet++;
                    floating += NavCell.has(cell, NavCell.NO_FLOOR) ? 1 : 0;
                } else if (water == SURFACE && !agent.can(NavCapabilities.WALK_UNDERWATER)) {
                    return false;
                } else {
                    // water it does not swim in: what it walks the bottom of. Water it swims in it wades, the rest
                    // of it on dry ground — walked, as a narrow body steps from water it swims onto a bank
                    inWater |= water != DRY;
                }
                ground &= water == DRY && !NavCell.has(cell, NavCell.CLIMB | NavCell.SCAFFOLD | NavCell.GATE);
                area = search.worse(area, areaFor(section, i, top - floor + height, search.areaCost));
                slow = Math.max(slow, slowFor(section, i, top - floor + height));
            }
            if (floating != 0 && wet != footing) {
                // on the top of deep water and on ground at once: the shallows by deep water float with it
                return false;
            }
            swims = wet != 0 && wet == footing;
            under = !swims && inWater;
            dry = wet == 0 && !inWater;
            through(search, comesIn + height);
            return true;
        }

        /** {@link #evaluate} standing at {@code top} exactly — where it is at a place the search reached. */
        boolean standsAt(NavPathfinder search, int gx, int gz, int top) {
            return evaluate(search, gx, gz, top, 0, 0);
        }

        /**
         * {@link #passArea} and {@link #passSlow} for the body swept from where it stands up to {@code high}, its top,
         * over every column: what it stands on, and the worst of what hangs in that space.
         */
        void through(NavPathfinder search, int high) {
            passArea = area;
            passSlow = slow;
            int step = search.agent.step16();
            int count = search.agent.footprint() * search.agent.footprint();
            for (int n = 0; n < count; n++) {
                NavSection section = search.sectionOf(node[n]);
                int i = node[n] & 0xFFF;
                int floor = search.floorOf(node[n]);
                int low = floor >= top - step ? 0 : top - floor;
                int over = hazardArea(section, i, low, high - floor, search.areaCost);
                if (over >= 0) {
                    passArea = search.worse(passArea, over);
                    passSlow = Math.max(passSlow, hazardSlow(section, i, low, high - floor));
                }
            }
        }

        /** Whether every column under it has room for a body {@code rise} higher than its own floor's top. */
        boolean roomAbove(NavPathfinder search, int rise) {
            int k = search.agent.footprint();
            for (int n = 0; n < k * k; n++) {
                if (NavCell.headroom(search.cellOf(node[n]))
                        < top + rise - search.floorOf(node[n]) + search.agent.height16()) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * The moves of a big body into the footprint one column over, by the rules a body a block wide moves by: level,
     * a step up or down, down a stair's front, a drop, or into water; up a stair's front, out of water it swims onto a
     * bank, or a jump from dry ground. True when one is a level walk or swim.
     */
    private boolean bigSide(int from, int side, int dx, int dz) {
        int standing = standOf(from);
        int step = agent.step16();
        int fx = columnX(from);
        int fz = columnZ(from);
        if (!fromFoot.standsAt(this, fx, fz, standing)) {
            return false;
        }
        boolean fromSwims = fromFoot.swims;
        boolean level = false;
        if (toFoot.evaluate(this, fx + dx, fz + dz, standing, step, Math.max(agent.drop16(), step))) {
            int rise = toFoot.top - standing;
            byte kind;
            if (toFoot.swims) {
                kind = NavPath.SWIM;
            } else if (fromSwims && rise > agent.swimExit16()) {
                kind = 0;
            } else if (-rise <= step || walksDownStairs(toFoot.top, dx, dz)) {
                kind = NavPath.WALK;
            } else {
                kind = -rise <= agent.drop16() ? NavPath.DROP : 0;
            }
            if (kind != 0 && (rise <= 0 || fromFoot.roomAbove(this, rise))) {
                int situations = toFoot.under ? UNDER : 0;
                int to = stateAt(toFoot.node[0], toFoot.top);
                relax(
                        from,
                        to,
                        kind,
                        cost(from, to, kind, false, rise, toFoot.passArea, situations, toFoot.passSlow, true),
                        toFoot.top,
                        toFoot.area,
                        situations);
                if (rise == 0 && (kind == NavPath.WALK && !fromSwims || kind == NavPath.SWIM && fromSwims)) {
                    level = true;
                    sideKind[side] = kind;
                    sideNode[side] = to;
                    sideStand[side] = toFoot.top;
                    sideArea[side] = toFoot.area;
                    sideSituations[side] = situations;
                    sideSlow[side] = toFoot.slow;
                }
            }
        } else {
            frontierAhead(from, fx, fz, dx, dz);
        }
        // up more than a step: up a stair's front, out of the water onto a bank, else jumped — as high as any reaches
        int up = Math.max(16 + step, Math.max(agent.jump16(), fromSwims ? agent.swimExit16() : 0));
        if (toFoot.evaluate(this, fx + dx, fz + dz, standing, up, 0) && toFoot.top - standing > step) {
            int rise = toFoot.top - standing;
            byte kind;
            boolean climbsOut = false;
            if (rise <= 16 + step && !toFoot.swims && walksUpStairs(standing, dx, dz)) {
                kind = NavPath.WALK;
            } else if (fromSwims && toFoot.dry && rise <= agent.swimExit16()) {
                // climbed out, as the mover climbs out of water it swims: its footing on the bank, the rest of it
                // still over the water
                kind = NavPath.WALK;
                climbsOut = true;
            } else if (fromFoot.dry && rise <= agent.jump16()) {
                // from dry ground only, as a body a block wide jumps; into water it swims as onto ground
                kind = NavPath.JUMP;
            } else {
                kind = 0;
            }
            // room over what it leaves for it risen — as a narrow body's move up asks
            if (kind != 0 && fromFoot.roomAbove(this, rise)) {
                int ground = toFoot.passArea;
                int slow = toFoot.passSlow;
                if (kind == NavPath.JUMP) {
                    // it rises over where it took off from first: what hangs there within the jump counts
                    fromFoot.through(this, toFoot.top + agent.height16());
                    ground = worse(ground, fromFoot.passArea);
                    slow = Math.max(slow, fromFoot.passSlow);
                }
                int situations = toFoot.under ? UNDER : 0;
                int to = stateAt(toFoot.node[0], toFoot.top);
                float cost = cost(from, to, kind, false, rise, ground, situations, slow, true);
                if (climbsOut && cost >= 0f) {
                    // up the bank's face takes about a jump's air time, as a narrow body's climb out costs
                    cost += JUMP_EXTRA;
                }
                relax(from, to, kind, cost, toFoot.top, toFoot.area, situations);
            }
        }
        return level;
    }

    /**
     * Whether the rise onto {@link #toFoot} from {@code standing} along ({@code dx}, {@code dz}) is walked: every
     * column of it more than a step up is a stair walked up from its front ({@link #stairWalked}), dry — the columns
     * it comes into, as the ones it leaves are no higher than it stands.
     */
    private boolean walksUpStairs(int standing, int dx, int dz) {
        int count = agent.footprint() * agent.footprint();
        for (int n = 0; n < count; n++) {
            int node = toFoot.node[n];
            long cell = cellOf(node);
            int rise = floorOf(node) - standing;
            if (rise > agent.step16() && (waterState(cell, agent) != DRY || !stairWalked(node, cell, rise, dx, dz))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the descent from {@link #fromFoot} to {@code top} along ({@code dx}, {@code dz}) is walked: every column
     * it leaves more than a step above where it comes down to is a stair walked down its front
     * ({@link #descentWalked}) — the ones it stays over being no higher than that.
     */
    private boolean walksDownStairs(int top, int dx, int dz) {
        int count = agent.footprint() * agent.footprint();
        for (int n = 0; n < count; n++) {
            int node = fromFoot.node[n];
            long cell = cellOf(node);
            int drop = floorOf(node) - top;
            if (drop > agent.step16() && !descentWalked(node, cell, drop, dx, dz, false)) {
                return false;
            }
        }
        return true;
    }

    /** A big body's diagonal: everything level, so each footprint's own room is the room it needs. */
    private void bigDiagonal(int from, int a, int b, int dx, int dz, byte kind) {
        int standing = standOf(from);
        if (sideStand[a] != standing
                || sideStand[b] != standing
                || !toFoot.evaluate(
                        this, columnX(from) + dx, columnZ(from) + dz, standing, agent.step16(), agent.step16())
                || toFoot.top != standing
                || toFoot.swims != (kind == NavPath.SWIM)) {
            return;
        }
        int ground = worse(toFoot.area, worse(sideArea[a], sideArea[b]));
        int situations = toFoot.under ? UNDER : 0;
        int slow = Math.max(toFoot.slow, Math.max(sideSlow[a], sideSlow[b]));
        int to = stateAt(toFoot.node[0], standing);
        relax(
                from,
                to,
                kind,
                cost(from, to, kind, true, 0, ground, situations | sideSituations[a] | sideSituations[b], slow, true),
                standing,
                toFoot.area,
                situations);
    }

    // ---- ground and cost ----

    /**
     * The ground of cell {@code i} of {@code section} for a body standing on it and reaching {@code reach} sixteenths
     * above its floor: the cell's own, or what hangs over its floor ({@link NavSection#hazard}) where the body reaches
     * it — a cobweb at a man's head, which a chicken walks under; anything in the shaft a body falls down — whichever
     * is worse. Worse first by {@code cost}, the filter's per area: any of them it keeps the body off is the ground, so
     * the filter has its say on everything the body touches — fire at its knees does not hide the cobweb at its chest
     * from a filter keeping it off cobwebs. Then by priority.
     */
    static int areaFor(NavSection section, int i, int reach, float[] cost) {
        int area = NavCell.area(section.cell(i));
        if (cost[area] < 0f) {
            return area;
        }
        int over = hazardArea(section, i, 0, reach, cost);
        if (over >= 0) {
            int[] ranks = NavAreas.priorities();
            if (cost[over] < 0f || NavAreas.priority(ranks, over) > NavAreas.priority(ranks, area)) {
                area = over;
            }
        }
        return area;
    }

    /** How much a cell holds a body back, the same way: the cell's own, or what the body reaches. */
    static int slowFor(NavSection section, int i, int reach) {
        return Math.max(NavCell.slow(section.cell(i)), hazardSlow(section, i, 0, reach));
    }

    /**
     * The worst of what hangs over cell {@code i}'s floor in the body's way from {@code low} up to {@code high}
     * sixteenths above that floor — each thing a block's, from its height up a block — or −1 for nothing: what a body
     * standing on the floor reaches from 0, and one held up over it by something else only from where it is. Worst as
     * {@link #areaFor} has it: one {@code cost} keeps the body off first, then by priority.
     */
    static int hazardArea(NavSection section, int i, int low, int high, float[] cost) {
        int area = -1;
        int[] ranks = null;
        for (int k = 0, n = section.hazardCount(i); k < n; k++) {
            int hazard = section.hazard(i, k);
            if (inTheWay(hazard, low, high)) {
                int over = NavCell.hazardArea(hazard);
                if (cost[over] < 0f) {
                    return over;
                }
                if (area < 0) {
                    area = over;
                } else {
                    ranks = ranks == null ? NavAreas.priorities() : ranks;
                    if (NavAreas.priority(ranks, over) > NavAreas.priority(ranks, area)) {
                        area = over;
                    }
                }
            }
        }
        return area;
    }

    /** How much what hangs over cell {@code i}'s floor from {@code low} up to {@code high} holds a body back, the same way. */
    static int hazardSlow(NavSection section, int i, int low, int high) {
        int slow = 0;
        for (int k = 0, n = section.hazardCount(i); k < n; k++) {
            int hazard = section.hazard(i, k);
            if (inTheWay(hazard, low, high)) {
                slow = Math.max(slow, NavCell.hazardSlow(hazard));
            }
        }
        return slow;
    }

    private static boolean inTheWay(int hazard, int low, int high) {
        int bottom = NavCell.hazardHeight(hazard);
        return bottom < high && bottom + 16 > low;
    }

    private int areaOf(int node, int reach) {
        return areaFor(sectionOf(node), node & 0xFFF, reach, areaCost);
    }

    private int slowOf(int node, int reach) {
        return slowFor(sectionOf(node), node & 0xFFF, reach);
    }

    /** The worse of two grounds for this search: one it never goes onto, else the dearer. */
    private int worse(int a, int b) {
        if (a < 0) {
            return b;
        }
        float costA = areaCost[a];
        float costB = areaCost[b];
        if (costA < 0f) {
            return a;
        }
        if (costB < 0f) {
            return b;
        }
        return costB > costA ? b : a;
    }

    /**
     * The situations a body is in, in {@code cell} (doc 50 §5.10): {@link #IN_DOORWAY} — a door's block, open
     * or opened on the way; {@link #UNDER} — the bottom of water deep enough to swim in, walked because the body does
     * not swim there ({@link #swimsIn}; a climb never ends in water). Each is an area of its own: the body is on it
     * unless its ground is dearer ({@link #situated}), and stepping into one pays its entering cost whatever the ground
     * — so a filter's settings for either always count, and a body that cannot be in one never is.
     */
    private int situations(long cell) {
        int situations = NavCell.has(cell, NavCell.DOOR) ? IN_DOORWAY : 0;
        if (waterState(cell, agent) != DRY && !swimsIn(cell)) {
            situations |= UNDER;
        }
        return situations;
    }

    /** What a body on ground {@code area}, in {@code situations}, pays for: {@link #over} each. */
    private int situated(int area, int situations) {
        if ((situations & IN_DOORWAY) != 0) {
            area = over(area, DOORWAY_AREA);
        }
        if ((situations & UNDER) != 0) {
            area = over(area, UNDERWATER_AREA);
        }
        return area;
    }

    /**
     * What a body in the situation {@code situation} on ground {@code area} pays for: the situation, unless the ground
     * is dearer — or whichever of the two it never goes onto.
     */
    int over(int area, int situation) {
        float ground = areaCost[area];
        float there = areaCost[situation];
        if (ground < 0f) {
            return area;
        }
        if (there < 0f) {
            return situation;
        }
        return there >= ground ? situation : area;
    }

    /** The area of a kind of move into node {@code node} — what costs on top of the ground's; −1 for a walk. */
    private int moveAreaOf(byte kind, int node) {
        return switch (kind) {
            case NavPath.JUMP -> JUMP_AREA;
            case NavPath.DROP -> DROP_AREA;
            case NavPath.CLIMB -> CLIMB_AREA;
            case NavPath.SWIM -> SWIM_AREA;
            // opening: the door's or gate's own area, a gate's being another kind of move than a door's
            case NavPath.DOOR -> openingArea(node);
            default -> -1;
        };
    }

    /**
     * What a move from {@code from} to {@code to} costs, in ticks: its time (doc 50 §5.2's table), times what it is on
     * ({@code ground} in {@code situations}, {@link #situated}) and its kind of move's area — a jump, a door opened, a
     * gate…; entering costs on a change only, as Unreal's ({@code DetourNavMeshQuery.h}): the ground's when the ground
     * differs from what the body stood on at {@code from}, a situation's when it was not in it there, the kind of
     * move's when the kind changes. −1 when this search never goes onto any of them.
     *
     * @param rise       sixteenths, the move's change of standing height
     * @param ground     the worst ground the move touches, by number — where it lands, and what it rises or falls
     *                   through on the way
     * @param situations what it is in where it lands ({@link #situations})
     * @param horizontal whether it crosses into another column (a climb straight up does not)
     */
    private float cost(
            int from,
            int to,
            byte kind,
            boolean diagonal,
            int rise,
            int ground,
            int situations,
            int slow,
            boolean horizontal) {
        float multiplier = areaCost[situated(ground, situations)];
        if (multiplier < 0f) {
            return -1f;
        }
        float distance = diagonal ? SQRT2 : 1f;
        float slowFactor = 1f / Math.max(0.05f, 1f - slow / 64f);
        float time =
                switch (kind) {
                    case NavPath.JUMP -> distance * walkTicks * slowFactor + JUMP_EXTRA;
                    // a web the fall passes through catches the body, as one underfoot does
                    case NavPath.DROP ->
                        (distance * walkTicks + (float) Math.sqrt(2f * (-rise / 16f) / GRAVITY) * 20f) * slowFactor;
                    case NavPath.CLIMB ->
                        Math.max(1f, Math.abs(rise) / 16f)
                                        * 20f
                                        / Math.max(0.01f, rise >= 0 ? agent.climbUpSpeed() : agent.climbDownSpeed())
                                + (horizontal ? distance * walkTicks : 0f);
                    case NavPath.SWIM -> distance * swimTicks * slowFactor;
                    case NavPath.DOOR -> distance * walkTicks * slowFactor + DOOR_EXTRA;
                    default -> distance * walkTicks * slowFactor;
                };
        float total = time * multiplier;
        int move = moveAreaOf(kind, to);
        if (move >= 0) {
            float moveCost = areaCost[move];
            if (moveCost < 0f) {
                return -1f;
            }
            total *= moveCost;
            if (moveAreaOf(reached[from >>> 12][from & 0xFFF], from) != move) {
                total += areaEntering[move];
            }
        }
        int before = arrived[from >>> 12][from & 0xFFF] & 0xFF;
        if ((before & ARRIVED_GROUND) != ground) {
            total += areaEntering[ground];
        }
        int entered = situations & ~(before >>> ARRIVED_SITUATIONS);
        if ((entered & IN_DOORWAY) != 0) {
            total += areaEntering[DOORWAY_AREA];
        }
        if ((entered & UNDER) != 0) {
            total += areaEntering[UNDERWATER_AREA];
        }
        return total;
    }

    // ---- the path ----

    private NavPath path(int end, boolean partial, int expanded) {
        return path(end, partial, false, expanded, 0L);
    }

    /**
     * The path back from {@code end}; a {@code frontier} one also depends on {@code onInto}, the section not built yet
     * its way goes on into, as {@link NavPath#UNBUILT} — built, it is a change to look at the way again for.
     */
    private NavPath path(int end, boolean partial, boolean frontier, int expanded, long onInto) {
        int length = 0;
        for (int node = end; node != NONE; node = parent[node >>> 12][node & 0xFFF]) {
            length++;
        }
        double[] points = new double[length * 3];
        byte[] kinds = new byte[length];
        float[] costs = new float[length];
        int[] via = null;
        LongLinkedOpenHashSet sections = new LongLinkedOpenHashSet();
        double half = agent.footprint() / 2.0;
        int i = length - 1;
        for (int node = end; node != NONE; node = parent[node >>> 12][node & 0xFFF], i--) {
            int slot = node >>> 12;
            int index = node & 0xFFF;
            points[i * 3] = columnX(node) + half;
            points[i * 3 + 1] = stand[slot][index] / 16.0;
            points[i * 3 + 2] = columnZ(node) + half;
            kinds[i] = reached[slot][index];
            costs[i] = g[slot][index];
            sections.add(sectionOf(node).key());
            if (kinds[i] == NavPath.LINK) {
                if (via == null) {
                    via = new int[length];
                    Arrays.fill(via, -1);
                }
                via[i] = links.id(viaLink.get(node));
            }
        }
        int built = sections.size();
        if (frontier) {
            sections.add(onInto);
        }
        long[] keys = sections.toLongArray();
        long[] versions = new long[keys.length];
        for (int k = 0; k < keys.length; k++) {
            versions[k] = k < built ? sectionOf[slots.get(keys[k])].version() : NavPath.UNBUILT;
        }
        return new NavPath(points, kinds, costs, partial, frontier, expanded, keys, versions, via);
    }

    // ---- the open list: a binary heap, stale entries skipped when popped ----

    private void push(int node, float key) {
        if (heapSize == heapNode.length) {
            heapNode = Arrays.copyOf(heapNode, heapSize * 2);
            heapKey = Arrays.copyOf(heapKey, heapSize * 2);
        }
        int i = heapSize++;
        while (i > 0) {
            int up = (i - 1) >>> 1;
            if (heapKey[up] <= key) {
                break;
            }
            heapNode[i] = heapNode[up];
            heapKey[i] = heapKey[up];
            i = up;
        }
        heapNode[i] = node;
        heapKey[i] = key;
    }

    private int pop() {
        int top = heapNode[0];
        int lastNode = heapNode[--heapSize];
        float lastKey = heapKey[heapSize];
        int i = 0;
        while (true) {
            int child = 2 * i + 1;
            if (child >= heapSize) {
                break;
            }
            if (child + 1 < heapSize && heapKey[child + 1] < heapKey[child]) {
                child++;
            }
            if (heapKey[child] >= lastKey) {
                break;
            }
            heapNode[i] = heapNode[child];
            heapKey[i] = heapKey[child];
            i = child;
        }
        heapNode[i] = lastNode;
        heapKey[i] = lastKey;
        return top;
    }
}
