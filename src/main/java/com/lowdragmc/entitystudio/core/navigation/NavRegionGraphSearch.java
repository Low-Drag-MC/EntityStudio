package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Searches over the regions of one level of the region graph</b> (doc 50 §5.12) — a section's regions
 * ({@link NavRegionSearch}), or a coarser cell's groups ({@link NavCoarseSearch}): whether a goal is out of a body's reach
 * for certain, Unreal's hierarchical {@code TestPath}, and the corridor a long search is held to ({@link #corridor}).
 * One per thread, keeping its scratch.
 *
 * <p>A unit once read is the one read for the rest of the question — the regions an edge names are that unit's. The edges
 * to the units round one are worked out the first time any search needs them and kept on the unit.
 *
 * @param <U> what a unit of the level is
 */
abstract class NavRegionGraphSearch<U> {

    private static final int PENDING_SLOT = -3;
    private static final int UNKNOWN_SLOT = -2;
    private static final int UNFETCHED = -1;
    private static final byte FORWARD = 1;
    private static final byte BACKWARD = 2;
    private static final byte GOAL = 4;
    /** {@link #corridor}: gone on from — its cost so far final. */
    private static final byte DONE = 8;
    /** {@link #corridor}: one of the regions the corridor is made of. */
    private static final byte CORRIDOR = 16;

    private NavAgent agent;
    private long allowed;

    private final Long2IntOpenHashMap slots = new Long2IntOpenHashMap();
    private Object[] units = new Object[64];
    private byte[][] marks = new byte[64][];
    /** Per slot and direction: the slot of the unit that way, or {@link #UNFETCHED} / {@link #UNKNOWN_SLOT}. */
    private int[] sideSlot = new int[64 * 27];

    private NavSideLinks[] sideLinks = new NavSideLinks[64 * 27];
    private int slotCount;

    /**
     * Per slot and region, for {@link #corridor}: the cost so far, the node it came from, and where it was come into —
     * x, y and z, three a region; read only where reached.
     */
    private float[][] costs = new float[64][];

    private long[][] cameFrom = new long[64][];
    private double[][] cameInAt = new double[64][];
    private long[] corridorNodes = new long[256];
    private int corridorSize;
    private int wayLength;
    private final double[] fromAt = new double[3];
    private final double[] toAt = new double[3];

    @Nullable
    private Pricing<U> pricing;

    private float leastPerBlock;
    private float fromPerBlock;

    @Nullable
    private Restriction<U> restriction;
    /** Per slot, while {@link #restriction} is set: whether worked out yet, and which regions may be gone into. */
    private byte[] restricted = new byte[64];

    private long[][] allowedRegions = new long[64][];
    private static final byte NOT_ASKED = 0;
    private static final byte ALL_ALLOWED = 1;
    private static final byte SOME_ALLOWED = 2;

    /** Which regions of a unit a way may go into — those under the corridor a level up (doc 50 §5.12 G4c-3). */
    interface Restriction<U> {
        /**
         * Sets in {@code into} — zeroed, a bit per region of {@code unit} — the regions a way may go into, and answers
         * true; false when the unit is not held to any, its regions all allowed.
         */
        boolean restrict(U unit, long[] into);
    }

    /** What a region costs the search that asks for a corridor — its own pricing of the ground. */
    interface Pricing<U> {
        /** At least what a block across region {@code region} of {@code unit} costs; negative where it never goes. */
        float perBlock(U unit, int region);

        /**
         * What stepping from region {@code fromRegion} of {@code fromUnit} into region {@code region} of {@code unit}
         * costs once, on top — what is entered there that was not before: Detour's area entering cost
         * ({@code DetourNavMeshQuery.h} {@code getInlineCost}, {@code WITH_FIXED_AREA_ENTERING_COST}).
         */
        float entering(U fromUnit, int fromRegion, U unit, int region);

        /**
         * What crossing a link of area {@code area}, {@code length} long ({@link NavLinkSet#length}), costs — as the
         * asking search prices it; negative where it never goes.
         */
        float link(int area, double length);
    }

    // ---- links: steps that are no unit's side (doc 60 §3.2) ----

    /** The links over the level's units, as the question read them — the subclass's to set as it begins. */
    NavLinkSet links = NavLinkSet.EMPTY;
    /** What {@link #farOf} found: each step's unit and region at its other end, and the link step. */
    private Object[] farUnits = new Object[16];

    private int[] farRegions = new int[16];
    private int[] farSteps = new int[16];
    private int farCount;
    /**
     * {@link #farOf} met an end on ground nobody has built: no proof goes past it — but no way the cell-by-cell search
     * takes either, which crosses no link into what it does not know, so a corridor goes on without it.
     */
    boolean farUnknown;
    /**
     * {@link #farOf} met an end on built ground it cannot tell here — not carried up to this level, or on a unit made again
     * since the question read it: no proof goes past it, and a corridor may be missing a way across it, as past a cell
     * waiting to be made again ({@link #passedPending}).
     */
    boolean farPending;

    /**
     * <b>The link steps out of region {@code region} of {@code unit}</b> — or, not {@code forwards}, into it — each told
     * to {@link #farOut} as the unit and region at its other end; an end that cannot be told, {@link #farUnknown} or
     * {@link #farPending} set. None at a level that knows no links.
     */
    void farOf(U unit, int region, boolean forwards) {}

    /** One of {@link #farOf}'s: the other end in region {@code region} of {@code unit}, across link step {@code step}. */
    final void farOut(U unit, int region, int step) {
        if (farCount == farSteps.length) {
            farUnits = Arrays.copyOf(farUnits, farCount * 2);
            farRegions = Arrays.copyOf(farRegions, farCount * 2);
            farSteps = Arrays.copyOf(farSteps, farCount * 2);
        }
        farUnits[farCount] = unit;
        farRegions[farCount] = region;
        farSteps[farCount] = step;
        farCount++;
    }

    /** The far edges of {@code unit}'s {@code region}, {@link #farCount} of them; its unknowns in {@link #farUnknown}. */
    private void far(U unit, int region, boolean forwards) {
        farCount = 0;
        farUnknown = false;
        farPending = false;
        if (!links.isEmpty()) {
            farOf(unit, region, forwards);
        }
    }

    /** The unit read under {@code key} already, or null. */
    @Nullable
    final U read(long key) {
        int slot = slots.get(key);
        return slot < 0 ? null : unit(slot);
    }

    /**
     * The slot of far edge {@code f}'s unit — taken in if it is new to the question; −1 when another unit was read under
     * its key, whose regions are numbered otherwise.
     */
    private int farSlot(int f) {
        @SuppressWarnings("unchecked")
        U other = (U) farUnits[f];
        long key = keyOf(other);
        int slot = slots.get(key);
        if (slot < 0) {
            return add(key, other);
        }
        return units[slot] == other ? slot : -1;
    }

    /** Whether the body and its filter cross link step {@code step}: its area allowed, and what that area needs. */
    private boolean linkPasses(int step) {
        int area = links.area(step);
        int requires = NavAreas.byIndex(area).requires();
        return (allowed >>> area & 1L) != 0 && (agent.capabilities() & requires) == requires;
    }

    private final Heap forward = new Heap();
    private final Heap backward = new Heap();
    private boolean forwardUnknown;
    private boolean backwardUnknown;
    private boolean met;
    private boolean passedPending;
    private int visited;

    private long startNode = -1;
    private double startX;
    private double startY;
    private double startZ;
    private double goalX;
    private double goalY;
    private double goalZ;

    NavRegionGraphSearch() {
        slots.defaultReturnValue(UNFETCHED);
    }

    // ---- the level ----

    /** The unit's key: unique among the units of the level. */
    abstract long keyOf(U unit);

    /** The unit in direction {@code d} ({@link NavRegions#direction}) of {@code unit}; null when nobody knows it. */
    @Nullable
    abstract U neighbour(U unit, int d);

    abstract int countOf(U unit);

    abstract NavRegionLinks outOf(U unit);

    abstract NavRegionLinks inOf(U unit);

    /** The directions region {@code region}'s steps may go into or come from. */
    abstract int reachOf(U unit, int region);

    /**
     * Whether region {@code region} of {@code unit} could step into, or be stepped to from, a part of {@code other} — the
     * unit itself or one round it — that is not there: a coarse cell missing a child. Steps there are not all known.
     */
    abstract boolean nearUnknown(U unit, int region, U other);

    /** The edges between {@code unit} and {@code neighbour}, in direction {@code d} from it, kept or worked out. */
    abstract NavSideLinks linksOf(U unit, U neighbour, int d);

    /**
     * Whether {@code unit}, as {@link #neighbour} gave it, stands for one not made again yet since what is under it changed
     * — not gone into, as ground nobody has built is not, but not taken for it either. A section never does.
     */
    boolean isPending(U unit) {
        return false;
    }

    /** How far region {@code region} of {@code unit} is from a point, at least, in blocks. */
    abstract double distanceOf(U unit, int region, double x, double y, double z);

    /**
     * Where an edge out of region {@code region} of {@code unit} with portal {@code portal} ({@link NavRegionLinks#portal})
     * crosses, in blocks — x, y and z into {@code into}: where {@link #corridor} measures through.
     */
    abstract void portalOf(U unit, int region, int portal, double[] into);

    /** What else the level lets go of at the end of a question. */
    void release() {}

    // ---- a question ----

    /** Begins a question for {@code agent}, whose filter lets it onto {@code allowed}, a bit per area number. */
    final void beginQuestion(NavAgent agent, long allowed) {
        this.agent = agent;
        this.allowed = allowed;
        slots.clear();
        slotCount = 0;
        forward.clear();
        backward.clear();
        forwardUnknown = false;
        backwardUnknown = false;
        met = false;
        visited = 0;
        startNode = -1;
        corridorSize = 0;
        wayLength = 0;
    }

    /**
     * Where the body is: region {@code region} of {@code unit}, and its point. False when the question has read another
     * unit under its key already — one made again since, numbered otherwise — and cannot be asked.
     */
    final boolean fromRegion(U unit, int region, double x, double y, double z) {
        int slot = slotOf(unit);
        if (units[slot] != unit) {
            return false;
        }
        startNode = node(slot, region);
        startX = x;
        startY = y;
        startZ = z;
        return true;
    }

    /** Where it is going, the point; {@link #goalRegion} each region that is near enough. */
    public final void toward(double x, double y, double z) {
        goalX = x;
        goalY = y;
        goalZ = z;
    }

    /** One region the search would take as there. False as {@link #fromRegion} is. */
    final boolean goalRegion(U unit, int region) {
        int slot = slotOf(unit);
        if (units[slot] != unit) {
            return false;
        }
        marks[slot][region] |= GOAL;
        return true;
    }

    /** Lets go of everything the question read. */
    public final void finish() {
        Arrays.fill(units, 0, slotCount, null);
        Arrays.fill(sideLinks, 0, slotCount * 27, null);
        Arrays.fill(farUnits, null);
        farCount = 0;
        slotCount = 0;
        agent = null;
        release();
    }

    /** How many nodes the last question opened — Unreal's {@code NumVisitedNodes}. */
    public final int visited() {
        return visited;
    }

    /**
     * After {@link #proveSealed} showed the goal sealed off: whether cell {@code cell} of {@code section} is on the
     * goal's side — in a region, or group, from which the goal may be reached. The body cannot get to any such
     * cell: it is not on that side, and the side holds every region with a way into it. False for one the question never
     * read, or read as another unit than now — the side it is safe to be wrong on.
     */
    public abstract boolean sealedIn(NavSection section, int cell);

    /**
     * After {@link #proveSealed} showed the goal sealed off: goes on from the body's side until it has gone through all
     * of it — every region the body may get to, and maybe more — within {@code budget} more. True when it has, without
     * coming to ground nobody has built: then nothing the body can reach is off {@link #reachedIn}.
     */
    public final boolean exhaustForward(int budget) {
        int spent = 0;
        while (!forward.isEmpty()) {
            if (forwardUnknown || spent++ >= budget) {
                // ⚠️ come to ground nobody has built: never whole, whatever more is gone through
                return false;
            }
            expand(forward.pop(), true);
            if (met) {
                // never, after the goal's side ran out — but then it is not all the body's side
                return false;
            }
        }
        return !forwardUnknown;
    }

    /**
     * After {@link #exhaustForward}: whether cell {@code cell} of {@code section} may be on the body's side. True also for
     * one whose unit the question read as another than now — made again in between, its cells maybe the body's — the side
     * it is safe to be wrong on here (review G4c-1 L2).
     */
    public abstract boolean reachedIn(NavSection section, int cell);

    /** Whether region {@code region} of {@code unit} was reached going backward — the very unit the question read. */
    final boolean reachedBackward(U unit, int region) {
        return reached(unit, region, BACKWARD, false);
    }

    /** Whether region {@code region} of {@code unit} was reached going forward — or the unit the question read is another. */
    final boolean reachedForward(U unit, int region) {
        return reached(unit, region, FORWARD, true);
    }

    private boolean reached(U unit, int region, byte side, boolean another) {
        int slot = slots.get(keyOf(unit));
        if (slot < 0) {
            return false;
        }
        if (units[slot] != unit) {
            return another;
        }
        return region >= 0 && (marks[slot][region] & side) != 0;
    }

    // ---- whether it is out of reach ----

    /**
     * <b>Whether the goal is out of reach for certain</b>: from the body's region forward and from the goal's regions
     * backward, each side up to {@code budget} regions, nearest the other end first. A side that runs out of regions
     * without meeting the other, and without coming to ground nobody has built, has gone through everything there is
     * on its side: the goal is {@link NavRegionSearch.Reach#UNREACHABLE}. The two meeting is
     * {@link NavRegionSearch.Reach#REACHABLE}.
     */
    public final NavRegionSearch.Reach prove(int budget) {
        seedGoals();
        if (backward.isEmpty()) {
            // nowhere near enough to be there
            return NavRegionSearch.Reach.UNREACHABLE;
        }
        if (met || reachForward(startNode)) {
            return NavRegionSearch.Reach.REACHABLE;
        }
        int forwardSpent = 0;
        int backwardSpent = 0;
        while (true) {
            if (backward.isEmpty() && !backwardUnknown || forward.isEmpty() && !forwardUnknown) {
                return NavRegionSearch.Reach.UNREACHABLE;
            }
            boolean forwardOn = !forward.isEmpty() && forwardSpent < budget;
            boolean backwardOn = !backward.isEmpty() && backwardSpent < budget;
            if (!forwardOn && !backwardOn) {
                return NavRegionSearch.Reach.UNKNOWN;
            }
            if (forwardOn) {
                forwardSpent++;
                expand(forward.pop(), true);
                if (met) {
                    return NavRegionSearch.Reach.REACHABLE;
                }
            }
            if (backwardOn) {
                backwardSpent++;
                expand(backward.pop(), false);
                if (met) {
                    return NavRegionSearch.Reach.REACHABLE;
                }
            }
        }
    }

    /**
     * <b>Whether the goal is sealed off</b> — {@link #prove} going from the goal's side only, up to {@code budget}
     * regions: that side running out without coming to the body's region or to ground nobody has built is
     * {@link NavRegionSearch.Reach#UNREACHABLE}, the goal sealed off; coming to the body's region,
     * {@link NavRegionSearch.Reach#REACHABLE}. The body's side is not gone through — its own region marked, whatever
     * the answer, for {@link #exhaustForward} to go on from. What a question that only cares for a goal sealed off asks:
     * half the work of proving, and none of the body's side, which for a goal in the open is the bigger.
     */
    public final NavRegionSearch.Reach proveSealed(int budget) {
        seedGoals();
        if (backward.isEmpty()) {
            // nowhere near enough to be there — and the body's region marked all the same: a side gone on from nothing
            // is not one gone through whole (review G4c-1 H1)
            reachForward(startNode);
            return NavRegionSearch.Reach.UNREACHABLE;
        }
        if (met || reachForward(startNode)) {
            return NavRegionSearch.Reach.REACHABLE;
        }
        int spent = 0;
        while (!backward.isEmpty()) {
            if (spent++ >= budget) {
                return NavRegionSearch.Reach.UNKNOWN;
            }
            expand(backward.pop(), false);
            if (met) {
                return NavRegionSearch.Reach.REACHABLE;
            }
        }
        return backwardUnknown ? NavRegionSearch.Reach.UNKNOWN : NavRegionSearch.Reach.UNREACHABLE;
    }

    /** Begins the backward side at the goal's regions — found as the body's own, or as where that side begins. */
    private void seedGoals() {
        for (int slot = 0; slot < slotCount; slot++) {
            byte[] mark = marks[slot];
            for (int region = 0; region < mark.length; region++) {
                if ((mark[region] & GOAL) != 0) {
                    reachBackward(node(slot, region));
                }
            }
        }
    }

    /** Marks {@code node} reached going forward; true when the backward side reached it first. */
    private boolean reachForward(long node) {
        byte[] mark = marks[slotIn(node)];
        int region = regionIn(node);
        if ((mark[region] & FORWARD) != 0) {
            return false;
        }
        mark[region] |= FORWARD;
        visited++;
        if ((mark[region] & (BACKWARD | GOAL)) != 0) {
            met = true;
            return true;
        }
        forward.push(node, (float) distance(node, goalX, goalY, goalZ));
        return false;
    }

    private boolean reachBackward(long node) {
        byte[] mark = marks[slotIn(node)];
        int region = regionIn(node);
        if ((mark[region] & BACKWARD) != 0) {
            return false;
        }
        mark[region] |= BACKWARD;
        visited++;
        if ((mark[region] & FORWARD) != 0) {
            met = true;
            return true;
        }
        backward.push(node, (float) distance(node, startX, startY, startZ));
        return false;
    }

    /** Goes on from {@code node} — forward along the edges out of it, or backward along those into it. */
    private void expand(long node, boolean forwards) {
        int slot = slotIn(node);
        int region = regionIn(node);
        U unit = unit(slot);
        if (nearUnknown(unit, region, unit)) {
            unknownOn(forwards);
        }
        NavRegionLinks own = forwards ? outOf(unit) : inOf(unit);
        for (int e = own.start(region), end = own.end(region); e < end && !met; e++) {
            if (passes(own, e)) {
                reach(node(slot, own.other(e)), forwards);
            }
        }
        int reach = reachOf(unit, region);
        for (int d = 0; d < 27 && !met; d++) {
            if ((reach >>> d & 1) == 0) {
                continue;
            }
            NavSideLinks side = side(slot, d);
            if (side == null) {
                unknownOn(forwards);
                continue;
            }
            int there = sideSlot[slot * 27 + d];
            if (nearUnknown(unit, region, unit(there))) {
                // some of what lies that way is not there: the steps into it are not all among these
                unknownOn(forwards);
            }
            NavRegionLinks links = forwards ? side.out : side.in;
            for (int e = links.start(region), end = links.end(region); e < end && !met; e++) {
                if (passes(links, e)) {
                    reach(node(there, links.other(e)), forwards);
                }
            }
        }
        far(unit, region, forwards);
        if (farUnknown || farPending) {
            unknownOn(forwards);
        }
        for (int f = 0; f < farCount && !met; f++) {
            if (!linkPasses(farSteps[f])) {
                continue;
            }
            int there = farSlot(f);
            if (there < 0) {
                unknownOn(forwards);
            } else {
                reach(node(there, farRegions[f]), forwards);
            }
        }
    }

    private void reach(long node, boolean forwards) {
        if (forwards) {
            reachForward(node);
        } else {
            reachBackward(node);
        }
    }

    private void unknownOn(boolean forwards) {
        if (forwards) {
            forwardUnknown = true;
        } else {
            backwardUnknown = true;
        }
    }

    private boolean passes(NavRegionLinks links, int e) {
        return NavRegionLinks.passes(links.need(e), links.all(e), links.any(e), agent, allowed);
    }

    // ---- Unreal's hierarchical TestPath ----

    /**
     * <b>Whether some way through the regions leads to the goal</b> — Unreal's {@code testClusterPath}
     * ({@code DetourNavMeshQuery.cpp}): from the body's region, the one nearest the goal first, at most {@code budget}
     * regions looked at; reaching a goal region is true, and so is nothing else — running out of regions is false, as
     * Unreal's running out of nodes is. Ground nobody has built is not gone through; whether a cell not made again yet
     * was passed by, at a coarse level, says {@link #passedPending}.
     */
    public final boolean test(int budget) {
        passedPending = false;
        for (int slot = 0; slot < slotCount; slot++) {
            byte[] mark = marks[slot];
            for (int region = 0; region < mark.length; region++) {
                if ((mark[region] & GOAL) != 0 && node(slot, region) == startNode) {
                    visited = 1;
                    return true;
                }
            }
        }
        forward.clear();
        marks[slotIn(startNode)][regionIn(startNode)] |= FORWARD;
        forward.push(startNode, 0f);
        visited = 1;
        while (!forward.isEmpty()) {
            long node = forward.pop();
            int slot = slotIn(node);
            int region = regionIn(node);
            if ((marks[slot][region] & GOAL) != 0) {
                return true;
            }
            U unit = unit(slot);
            NavRegionLinks own = outOf(unit);
            for (int e = own.start(region), end = own.end(region); e < end; e++) {
                if (passes(own, e)) {
                    open(node(slot, own.other(e)), budget);
                }
            }
            int reach = reachOf(unit, region);
            for (int d = 0; d < 27; d++) {
                if ((reach >>> d & 1) == 0) {
                    continue;
                }
                NavSideLinks side = side(slot, d);
                if (side == null) {
                    // ground nobody has built is no way at any level; a cell not made again yet may hide one the
                    // sections under it show
                    passedPending |= sideSlot[slot * 27 + d] == PENDING_SLOT;
                    continue;
                }
                int there = sideSlot[slot * 27 + d];
                for (int e = side.out.start(region), end = side.out.end(region); e < end; e++) {
                    if (passes(side.out, e)) {
                        open(node(there, side.out.other(e)), budget);
                    }
                }
            }
            far(unit, region, true);
            passedPending |= farPending;
            for (int f = 0; f < farCount; f++) {
                if (!linkPasses(farSteps[f])) {
                    continue;
                }
                int there = farSlot(f);
                if (there >= 0) {
                    open(node(there, farRegions[f]), budget);
                } else {
                    // another unit read under its key: a way across it the units under it may show
                    passedPending = true;
                }
            }
        }
        return false;
    }

    /**
     * After {@link #test} or {@link #corridor}: whether it passed by a cell not made again yet since what is under it
     * changed — so a way the sections themselves show may go through it. A cell made is whole as of then: a part of it
     * missing is ground nobody has built, which the sections do not go through either.
     */
    public final boolean passedPending() {
        return passedPending;
    }

    /** Opens {@code node} for {@link #test} — unless it has been, or the budget of regions is spent. */
    private void open(long node, int budget) {
        byte[] mark = marks[slotIn(node)];
        int region = regionIn(node);
        if ((mark[region] & FORWARD) != 0 || visited >= budget) {
            return;
        }
        mark[region] |= FORWARD;
        visited++;
        forward.push(node, (float) distance(node, goalX, goalY, goalZ));
    }

    // ---- a corridor for the cell-by-cell search (doc 50 §5.12 G4c-2) ----

    /**
     * <b>A way through the regions to the goal, and the corridor round it</b>: A* from the body's region along the edges
     * its body and filter pass — Detour's over its polygons ({@code DetourNavMeshQuery.cpp} {@code findPath}), measured
     * as Detour measures. A region is come into at the portal of the edge that led there ({@link NavRegionLinks#portal},
     * the middle of where the two meet, as Detour's node is at the middle of its polygon's portal edge; the body's own
     * region at its point), and going on costs the distance from there to the next edge's portal at the region's price a
     * block ({@code pricing}: the asking search's own, by the ground there); into a region near enough the goal, the rest
     * of the way to the goal point at its price as well. The estimate is how far a portal is from the goal point at
     * {@code leastPerBlock}, the least any block costs — never more than the costs on from there. At most {@code budget}
     * regions gone on from; ground nobody has built, and a cell waiting to be made again, not gone into. The corridor is
     * the way's regions and every region an edge of theirs the body passes leads into — room for the cell-by-cell search
     * where the way's own steps are not all as the regions take them, and for a shorter way than the regions' measure
     * shows: {@link #corridorSize} of them. With a {@code restriction}, the way and the corridor go only into regions it
     * allows — the body's own always. False when there is no way within the budget.
     */
    public final boolean corridor(
            int budget, Pricing<U> pricing, float leastPerBlock, @Nullable Restriction<U> restriction) {
        corridorSize = 0;
        wayLength = 0;
        passedPending = false;
        forward.clear();
        visited = 0;
        if (startNode < 0) {
            return false;
        }
        this.pricing = pricing;
        this.leastPerBlock = leastPerBlock;
        this.restriction = restriction;
        if (restriction != null) {
            Arrays.fill(restricted, 0, slotCount, NOT_ASKED);
        }
        try {
            return wayThrough(budget);
        } finally {
            this.pricing = null;
            this.restriction = null;
        }
    }

    /** Whether region {@code region} of the unit in {@code slot} is one {@link #restriction} lets a way into. */
    private boolean allowed(int slot, int region) {
        if (restriction == null) {
            return true;
        }
        byte state = restricted[slot];
        if (state == NOT_ASKED) {
            int words = Math.max(1, countOf(unit(slot)) + 63 >>> 6);
            long[] bits = allowedRegions[slot];
            if (bits == null || bits.length < words) {
                allowedRegions[slot] = bits = new long[words];
            } else {
                Arrays.fill(bits, 0L);
            }
            state = restriction.restrict(unit(slot), bits) ? SOME_ALLOWED : ALL_ALLOWED;
            restricted[slot] = state;
        }
        return state == ALL_ALLOWED || (allowedRegions[slot][region >>> 6] >>> region & 1L) != 0;
    }

    private boolean wayThrough(int budget) {
        toAt[0] = startX;
        toAt[1] = startY;
        toAt[2] = startZ;
        reachOnTheWay(startNode, 0f, -1L, (float) toGoal(toAt) * leastPerBlock);
        long end = -1L;
        int spent = 0;
        while (!forward.isEmpty()) {
            long node = forward.pop();
            int slot = slotIn(node);
            int region = regionIn(node);
            byte mark = marks[slot][region];
            if ((mark & DONE) != 0) {
                continue;
            }
            marks[slot][region] = (byte) (mark | DONE);
            if ((mark & GOAL) != 0) {
                end = node;
                break;
            }
            if (spent++ >= budget) {
                return false;
            }
            stepsFrom(node, false);
        }
        if (end < 0) {
            return false;
        }
        for (long node = end; node >= 0; node = cameFrom[slotIn(node)][regionIn(node)]) {
            intoCorridor(node);
        }
        wayLength = corridorSize;
        for (int i = 0; i < wayLength; i++) {
            stepsFrom(corridorNodes[i], true);
        }
        return true;
    }

    /** After {@link #corridor}: how many regions the corridor is made of. */
    public final int corridorSize() {
        return corridorSize;
    }

    /**
     * After {@link #corridor}: how many of them are the way's own — the first {@code wayLength} of the corridor's, from
     * the goal's region back to the body's.
     */
    public final int wayLength() {
        return wayLength;
    }

    /** Where the way comes into its {@code i}th region ({@link #corridorUnit}) — x, y and z into {@code into}. */
    final void wayEntry(int i, double[] into) {
        long node = corridorNodes[i];
        double[] at = cameInAt[slotIn(node)];
        int region = regionIn(node);
        into[0] = at[region * 3];
        into[1] = at[region * 3 + 1];
        into[2] = at[region * 3 + 2];
    }

    /** The unit of the corridor's {@code i}th region — the very one the question read. */
    final U corridorUnit(int i) {
        return unit(slotIn(corridorNodes[i]));
    }

    final int corridorRegion(int i) {
        return regionIn(corridorNodes[i]);
    }

    /**
     * Along every edge out of {@code node} the body passes: on with {@link #corridor}'s search, or — {@code round}, the
     * way found — the region it leads into taken into the corridor.
     */
    private void stepsFrom(long node, boolean round) {
        int slot = slotIn(node);
        int region = regionIn(node);
        U unit = unit(slot);
        float cost = 0f;
        if (!round) {
            double[] at = cameInAt[slot];
            fromAt[0] = at[region * 3];
            fromAt[1] = at[region * 3 + 1];
            fromAt[2] = at[region * 3 + 2];
            cost = costs[slot][region];
            fromPerBlock = price(unit, region);
        }
        NavRegionLinks own = outOf(unit);
        for (int e = own.start(region), end = own.end(region); e < end; e++) {
            if (passes(own, e)) {
                stepTo(node, cost, unit, region, own.portal(e), slot, own.other(e), round);
            }
        }
        int reach = reachOf(unit, region);
        for (int d = 0; d < 27; d++) {
            if ((reach >>> d & 1) == 0) {
                continue;
            }
            NavSideLinks side = side(slot, d);
            if (side == null) {
                // ground nobody has built, or a cell waiting to be made again: no way the search can take — the latter
                // one it may have to go round
                passedPending |= !round && sideSlot[slot * 27 + d] == PENDING_SLOT;
                continue;
            }
            int there = sideSlot[slot * 27 + d];
            for (int e = side.out.start(region), end = side.out.end(region); e < end; e++) {
                if (passes(side.out, e)) {
                    stepTo(node, cost, unit, region, side.out.portal(e), there, side.out.other(e), round);
                }
            }
        }
        far(unit, region, true);
        // an end on built ground not told here: a way across it may be shorter than any found — as a cell waiting to be
        // made again. One on ground nobody built is no way the search takes: gone on without (bench: given up for it, a
        // coarse corridor wherever links reached past the built ground — far ways' p99 10 → 19 ms)
        passedPending |= !round && farPending;
        for (int f = 0; f < farCount; f++) {
            if (!linkPasses(farSteps[f])) {
                continue;
            }
            int there = farSlot(f);
            if (there >= 0) {
                linkTo(node, cost, unit, region, farSteps[f], there, farRegions[f], round);
            } else {
                passedPending |= !round;
            }
        }
    }

    /** From {@code from} — region {@code fromRegion} of {@code fromUnit} — across link step {@code step}. */
    private void linkTo(
            long from, float cost, U fromUnit, int fromRegion, int step, int slot, int region, boolean round) {
        if (!allowed(slot, region)) {
            return;
        }
        long node = node(slot, region);
        if (round) {
            intoCorridor(node);
            return;
        }
        byte mark = marks[slot][region];
        if ((mark & DONE) != 0) {
            return;
        }
        U unit = unit(slot);
        float perBlock = price(unit, region);
        if (perBlock < 0f) {
            return;
        }
        double sx = links.fromX(step);
        double sy = links.fromY(step);
        double sz = links.fromZ(step);
        toAt[0] = links.toX(step);
        toAt[1] = links.toY(step);
        toAt[2] = links.toZ(step);
        float across = pricing.link(links.area(step), NavLinkSet.length(toAt[0] - sx, toAt[1] - sy, toAt[2] - sz));
        if (across < 0f) {
            return;
        }
        double dx = sx - fromAt[0];
        double dy = sy - fromAt[1];
        double dz = sz - fromAt[2];
        // to the link's start across the region it leaves, across the link, and into the region at its end
        float total = cost
                + (float) Math.sqrt(dx * dx + dy * dy + dz * dz) * fromPerBlock
                + across
                + pricing.entering(fromUnit, fromRegion, unit, region);
        float key;
        if ((mark & GOAL) != 0) {
            total += (float) toGoal(toAt) * perBlock;
            key = total;
        } else {
            key = total + (float) toGoal(toAt) * leastPerBlock;
        }
        if ((mark & FORWARD) == 0 || total < costs[slot][region]) {
            reachOnTheWay(node, total, from, key);
        }
    }

    /** From {@code from} — region {@code fromRegion} of {@code fromUnit} — across an edge with {@code portal}. */
    private void stepTo(
            long from, float cost, U fromUnit, int fromRegion, int portal, int slot, int region, boolean round) {
        if (!allowed(slot, region)) {
            return;
        }
        long node = node(slot, region);
        if (round) {
            intoCorridor(node);
            return;
        }
        byte mark = marks[slot][region];
        if ((mark & DONE) != 0) {
            return;
        }
        U unit = unit(slot);
        float perBlock = price(unit, region);
        if (perBlock < 0f) {
            // ground the asking search never goes onto, whatever the edge says
            return;
        }
        portalOf(fromUnit, fromRegion, portal, toAt);
        double dx = toAt[0] - fromAt[0];
        double dy = toAt[1] - fromAt[1];
        double dz = toAt[2] - fromAt[2];
        // across the region it leaves, at its price — Detour's getCost, the segment in the polygon it is in — and into
        // the next, what entering it costs
        float total = cost
                + (float) Math.sqrt(dx * dx + dy * dy + dz * dz) * fromPerBlock
                + pricing.entering(fromUnit, fromRegion, unit, region);
        float key;
        if ((mark & GOAL) != 0) {
            // and the rest of the way to the goal point, in the region near enough it: nothing left to estimate
            total += (float) toGoal(toAt) * perBlock;
            key = total;
        } else {
            key = total + (float) toGoal(toAt) * leastPerBlock;
        }
        if ((mark & FORWARD) == 0 || total < costs[slot][region]) {
            reachOnTheWay(node, total, from, key);
        }
    }

    /** What a block across region {@code region} of {@code unit} costs — never under the least, which keeps the estimate true. */
    private float price(U unit, int region) {
        float perBlock = pricing.perBlock(unit, region);
        return perBlock < 0f ? perBlock : Math.max(leastPerBlock, perBlock);
    }

    private double toGoal(double[] at) {
        double dx = at[0] - goalX;
        double dy = at[1] - goalY;
        double dz = at[2] - goalZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * {@link #corridor}'s search reaches {@code node} at {@code cost}, from {@code from}, at {@link #toAt}: on the open list
     * by {@code key}.
     */
    private void reachOnTheWay(long node, float cost, long from, float key) {
        int slot = slotIn(node);
        int region = regionIn(node);
        byte[] mark = marks[slot];
        if (costs[slot] == null || costs[slot].length < mark.length) {
            costs[slot] = new float[mark.length];
            cameFrom[slot] = new long[mark.length];
            cameInAt[slot] = new double[mark.length * 3];
        }
        costs[slot][region] = cost;
        cameFrom[slot][region] = from;
        cameInAt[slot][region * 3] = toAt[0];
        cameInAt[slot][region * 3 + 1] = toAt[1];
        cameInAt[slot][region * 3 + 2] = toAt[2];
        if ((mark[region] & FORWARD) == 0) {
            mark[region] |= FORWARD;
            visited++;
        }
        forward.push(node, key);
    }

    private void intoCorridor(long node) {
        byte[] mark = marks[slotIn(node)];
        int region = regionIn(node);
        if ((mark[region] & CORRIDOR) != 0) {
            return;
        }
        mark[region] |= CORRIDOR;
        if (corridorSize == corridorNodes.length) {
            corridorNodes = Arrays.copyOf(corridorNodes, corridorSize * 2);
        }
        corridorNodes[corridorSize++] = node;
    }

    // ---- units ----

    /**
     * A node: a unit's slot and one of its regions. ⚠️ Not packed into an int: a section has at most 4096 regions, but a
     * coarse cell's groups are as many as its children's that stay apart — a jungle's vines, each a region of its own and
     * never walked between, run to tens of thousands in a cell of the coarsest level.
     */
    private static long node(int slot, int region) {
        return (long) slot << 32 | region;
    }

    private static int slotIn(long node) {
        return (int) (node >>> 32);
    }

    private static int regionIn(long node) {
        return (int) node;
    }

    @SuppressWarnings("unchecked")
    private U unit(int slot) {
        return (U) units[slot];
    }

    /** The slot of {@code unit} — the very object, taken as the one read for the rest of the question. */
    private int slotOf(U unit) {
        long key = keyOf(unit);
        int slot = slots.get(key);
        if (slot >= 0) {
            return slot;
        }
        return add(key, unit);
    }

    private int add(long key, U unit) {
        int slot = slotCount++;
        if (slot == units.length) {
            int grown = slot * 2;
            units = Arrays.copyOf(units, grown);
            marks = Arrays.copyOf(marks, grown);
            costs = Arrays.copyOf(costs, grown);
            cameFrom = Arrays.copyOf(cameFrom, grown);
            cameInAt = Arrays.copyOf(cameInAt, grown);
            restricted = Arrays.copyOf(restricted, grown);
            allowedRegions = Arrays.copyOf(allowedRegions, grown);
            sideSlot = Arrays.copyOf(sideSlot, grown * 27);
            sideLinks = Arrays.copyOf(sideLinks, grown * 27);
        }
        units[slot] = unit;
        int regions = countOf(unit);
        if (marks[slot] == null || marks[slot].length < regions) {
            marks[slot] = new byte[Math.max(regions, 16)];
        } else {
            // all of it: prove looks for the goal's marks over the whole array
            Arrays.fill(marks[slot], (byte) 0);
        }
        Arrays.fill(sideSlot, slot * 27, slot * 27 + 27, UNFETCHED);
        restricted[slot] = NOT_ASKED;
        slots.put(key, slot);
        return slot;
    }

    /**
     * The edges between the unit in {@code slot} and the one in direction {@code d} — worked out again if the neighbour
     * is not the one they were worked out against. Null when that unit is not known, or waits to be made again.
     */
    @Nullable
    private NavSideLinks side(int slot, int d) {
        int at = slot * 27 + d;
        if (sideSlot[at] == UNFETCHED) {
            U unit = unit(slot);
            U neighbour = neighbour(unit, d);
            int there;
            if (neighbour == null) {
                there = UNKNOWN_SLOT;
            } else if (isPending(neighbour)) {
                // waiting to be made again: not gone into, nor taken for ground nobody built (test() asks the sections)
                there = PENDING_SLOT;
            } else {
                // the one already read under that key, if any: what this question's edges name
                long key = keyOf(neighbour);
                there = slots.get(key);
                if (there < 0) {
                    there = add(key, neighbour);
                }
            }
            sideSlot[at] = there;
            if (there >= 0) {
                sideLinks[at] = linksOf(unit, unit(there), d);
            }
        }
        return sideSlot[at] < 0 ? null : sideLinks[at];
    }

    private double distance(long node, double x, double y, double z) {
        return distanceOf(unit(slotIn(node)), regionIn(node), x, y, z);
    }

    /** How far a box is from a point, blocks; 0 inside it. */
    static double distance(
            double minX,
            double maxX,
            double minY,
            double maxY,
            double minZ,
            double maxZ,
            double x,
            double y,
            double z) {
        double dx = x < minX ? minX - x : x > maxX ? x - maxX : 0;
        double dy = y < minY ? minY - y : y > maxY ? y - maxY : 0;
        double dz = z < minZ ? minZ - z : z > maxZ ? z - maxZ : 0;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** A binary heap of nodes by key, least first. */
    private static final class Heap {
        private long[] nodes = new long[64];
        private float[] keys = new float[64];
        private int size;

        void clear() {
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void push(long node, float key) {
            if (size == nodes.length) {
                nodes = Arrays.copyOf(nodes, size * 2);
                keys = Arrays.copyOf(keys, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int up = (i - 1) >>> 1;
                if (keys[up] <= key) {
                    break;
                }
                nodes[i] = nodes[up];
                keys[i] = keys[up];
                i = up;
            }
            nodes[i] = node;
            keys[i] = key;
        }

        long pop() {
            long top = nodes[0];
            long lastNode = nodes[--size];
            float lastKey = keys[size];
            int i = 0;
            while (true) {
                int child = 2 * i + 1;
                if (child >= size) {
                    break;
                }
                if (child + 1 < size && keys[child + 1] < keys[child]) {
                    child++;
                }
                if (keys[child] >= lastKey) {
                    break;
                }
                nodes[i] = nodes[child];
                keys[i] = keys[child];
                i = child;
            }
            nodes[i] = lastNode;
            keys[i] = lastKey;
            return top;
        }
    }
}
