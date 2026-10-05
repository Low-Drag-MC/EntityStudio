package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.Arrays;

/**
 * <b>Searches over regions</b> rather than cells (doc 50 §5.12): whether a goal is out of a body's reach for certain,
 * and Unreal's hierarchical {@code TestPath}. Pure, like {@link NavPathfinder}; one per thread, keeping its scratch.
 *
 * <p>Both read the region graph through the same {@link NavSectionSource} as the search, and a section once read is
 * the one read for the rest of the question — the regions an edge names are that section's. The edges to the sections
 * round one are worked out the first time any search needs them and kept on the section ({@link NavRegions#side}).
 */
public final class NavRegionSearch {

    /** What {@link #prove} found out. */
    public enum Reach {
        /** Some way through the regions leads there: maybe reachable — the search will say. */
        REACHABLE,
        /** No way does, through ground that is all built: not reachable, whatever the search would spend finding so. */
        UNREACHABLE,
        /** Neither, within the budget, or not without ground nobody has built. */
        UNKNOWN
    }

    /**
     * <b>Whether the region graph covers {@code agent}</b> — a body a block wide whose reach is within the steps
     * {@link NavRegionMoves} looks at: up to two blocks of step, four of rise, sixteen of reach down. A body past them
     * is searched for cell by cell only.
     */
    public static boolean eligible(NavAgent agent) {
        // ⚠️ a step below 0 makes level ground a jump to the search (a rise of 0 over the step), which no label says; a
        // jump or a climb out of water below 0 fails every label, whose least need is 0, where the search still walks
        return agent.footprint() == 1 && agent.step16() >= 0 && agent.jump16() >= 0 && agent.swimExit16() >= 0
                && agent.step16() <= NavRegionMoves.STEP
                && Math.max(16 + agent.step16(), Math.max(agent.jump16(), agent.swimExit16())) <= NavRegionMoves.UP
                && Math.max(agent.drop16(), agent.step16()) <= NavRegionMoves.DOWN;
    }

    private static final int UNKNOWN_SLOT = -2;
    private static final int UNFETCHED = -1;
    private static final byte FORWARD = 1;
    private static final byte BACKWARD = 2;
    private static final byte GOAL = 4;

    private final NavRegionMoves moves = new NavRegionMoves();
    private final NavRegionLinks.Builder linkBuilder = new NavRegionLinks.Builder();

    private NavSectionSource source;
    private NavAgent agent;
    private long allowed;

    private final Long2IntOpenHashMap slots = new Long2IntOpenHashMap();
    private NavSection[] sections = new NavSection[64];
    private byte[][] marks = new byte[64][];
    /** Per slot and direction: the slot of the section that way, or {@link #UNFETCHED} / {@link #UNKNOWN_SLOT}. */
    private int[] sideSlot = new int[64 * 27];
    private NavSideLinks[] sideLinks = new NavSideLinks[64 * 27];
    private int slotCount;

    private final Heap forward = new Heap();
    private final Heap backward = new Heap();
    private boolean forwardUnknown;
    private boolean backwardUnknown;
    private boolean met;
    private boolean goalSealed;
    private int visited;

    private int startNode = -1;
    private double startX;
    private double startY;
    private double startZ;
    private double goalX;
    private double goalY;
    private double goalZ;

    public NavRegionSearch() {
        slots.defaultReturnValue(UNFETCHED);
    }

    /**
     * Begins a question for {@code agent}, whose filter lets it onto {@code allowed} — a bit per area number this
     * search may cross.
     */
    public void begin(NavSectionSource source, NavAgent agent, long allowed) {
        this.source = source;
        this.agent = agent;
        this.allowed = allowed;
        slots.clear();
        slotCount = 0;
        forward.clear();
        backward.clear();
        forwardUnknown = false;
        backwardUnknown = false;
        met = false;
        goalSealed = false;
        visited = 0;
        startNode = -1;
    }

    /**
     * After {@link #prove} said {@link Reach#UNREACHABLE}: whether it was the goal's side that ran out — the goal sealed
     * off in built ground — rather than the body's own.
     */
    public boolean goalSealed() {
        return goalSealed;
    }

    /** Where the body is: cell {@code cell} of {@code section}, and its point. */
    public void from(NavSection section, int cell, double x, double y, double z) {
        startNode = node(slotOf(section), section.regions().region(cell));
        startX = x;
        startY = y;
        startZ = z;
    }

    /** Where it is going, the point; {@link #goal} each cell that is near enough. */
    public void toward(double x, double y, double z) {
        goalX = x;
        goalY = y;
        goalZ = z;
    }

    /** One cell the search would take as there. */
    public void goal(NavSection section, int cell) {
        int slot = slotOf(section);
        int region = section.regions().region(cell);
        marks[slot][region] |= GOAL;
    }

    /** Lets go of everything the question read. */
    public void finish() {
        for (int i = 0; i < slotCount; i++) {
            sections[i] = null;
        }
        Arrays.fill(sideLinks, 0, slotCount * 27, null);
        slotCount = 0;
        source = null;
        agent = null;
    }

    /** How many regions the last question looked at — Unreal's {@code NumVisitedNodes}. */
    public int visited() {
        return visited;
    }

    // ---- whether it is out of reach ----

    /**
     * <b>Whether the goal is out of reach for certain</b>: from the body's region forward and from the goal's regions
     * backward, each side up to {@code budget} regions, nearest the other end first. A side that runs out of regions
     * without meeting the other, and without coming to ground nobody has built, has gone through everything there is
     * on its side: the goal is {@link Reach#UNREACHABLE}. The two meeting is {@link Reach#REACHABLE}.
     */
    public Reach prove(int budget) {
        // the goal's regions, found as the body's own or as where the backward side begins
        for (int slot = 0; slot < slotCount; slot++) {
            byte[] mark = marks[slot];
            for (int region = 0; region < mark.length; region++) {
                if ((mark[region] & GOAL) != 0) {
                    reachBackward(node(slot, region));
                }
            }
        }
        if (backward.isEmpty()) {
            // nowhere near enough to be there
            goalSealed = true;
            return Reach.UNREACHABLE;
        }
        if (met || reachForward(startNode)) {
            return Reach.REACHABLE;
        }
        int forwardSpent = 0;
        int backwardSpent = 0;
        while (true) {
            goalSealed = backward.isEmpty() && !backwardUnknown;
            if (goalSealed || forward.isEmpty() && !forwardUnknown) {
                return Reach.UNREACHABLE;
            }
            boolean forwardOn = !forward.isEmpty() && forwardSpent < budget;
            boolean backwardOn = !backward.isEmpty() && backwardSpent < budget;
            if (!forwardOn && !backwardOn) {
                return Reach.UNKNOWN;
            }
            if (forwardOn) {
                forwardSpent++;
                expandForward(forward.pop());
                if (met) {
                    return Reach.REACHABLE;
                }
            }
            if (backwardOn) {
                backwardSpent++;
                expandBackward(backward.pop());
                if (met) {
                    return Reach.REACHABLE;
                }
            }
        }
    }

    /** Marks {@code node} reached going forward; true when the backward side reached it first. */
    private boolean reachForward(int node) {
        byte[] mark = marks[node >>> 12];
        int region = node & 0xFFF;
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

    private boolean reachBackward(int node) {
        byte[] mark = marks[node >>> 12];
        int region = node & 0xFFF;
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

    private void expandForward(int node) {
        int slot = node >>> 12;
        int region = node & 0xFFF;
        NavRegions regions = sections[slot].regions();
        NavRegionLinks own = regions.out();
        for (int e = own.start(region), end = own.end(region); e < end && !met; e++) {
            if (passes(own, e)) {
                reachForward(node(slot, own.other(e)));
            }
        }
        int reach = regions.reach(region);
        for (int d = 0; d < 27 && !met; d++) {
            if ((reach >>> d & 1) == 0) {
                continue;
            }
            NavSideLinks side = side(slot, d);
            if (side == null) {
                forwardUnknown = true;
                continue;
            }
            int there = sideSlot[slot * 27 + d];
            NavRegionLinks out = side.out;
            for (int e = out.start(region), end = out.end(region); e < end && !met; e++) {
                if (passes(out, e)) {
                    reachForward(node(there, out.other(e)));
                }
            }
        }
    }

    private void expandBackward(int node) {
        int slot = node >>> 12;
        int region = node & 0xFFF;
        NavRegions regions = sections[slot].regions();
        NavRegionLinks own = regions.in();
        for (int e = own.start(region), end = own.end(region); e < end && !met; e++) {
            if (passes(own, e)) {
                reachBackward(node(slot, own.other(e)));
            }
        }
        int reach = regions.reach(region);
        for (int d = 0; d < 27 && !met; d++) {
            if ((reach >>> d & 1) == 0) {
                continue;
            }
            NavSideLinks side = side(slot, d);
            if (side == null) {
                backwardUnknown = true;
                continue;
            }
            int there = sideSlot[slot * 27 + d];
            NavRegionLinks in = side.in;
            for (int e = in.start(region), end = in.end(region); e < end && !met; e++) {
                if (passes(in, e)) {
                    reachBackward(node(there, in.other(e)));
                }
            }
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
     * Unreal's running out of nodes is. Ground nobody has built is not gone through.
     */
    public boolean test(int budget) {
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
        marks[startNode >>> 12][startNode & 0xFFF] |= FORWARD;
        forward.push(startNode, 0f);
        visited = 1;
        while (!forward.isEmpty()) {
            int node = forward.pop();
            int slot = node >>> 12;
            int region = node & 0xFFF;
            if ((marks[slot][region] & GOAL) != 0) {
                return true;
            }
            NavRegions regions = sections[slot].regions();
            NavRegionLinks own = regions.out();
            for (int e = own.start(region), end = own.end(region); e < end; e++) {
                if (passes(own, e)) {
                    open(node(slot, own.other(e)), budget);
                }
            }
            int reach = regions.reach(region);
            for (int d = 0; d < 27; d++) {
                if ((reach >>> d & 1) == 0) {
                    continue;
                }
                NavSideLinks side = side(slot, d);
                if (side == null) {
                    continue;
                }
                int there = sideSlot[slot * 27 + d];
                for (int e = side.out.start(region), end = side.out.end(region); e < end; e++) {
                    if (passes(side.out, e)) {
                        open(node(there, side.out.other(e)), budget);
                    }
                }
            }
        }
        return false;
    }

    /** Opens {@code node} for {@link #test} — unless it has been, or the budget of regions is spent. */
    private void open(int node, int budget) {
        byte[] mark = marks[node >>> 12];
        int region = node & 0xFFF;
        if ((mark[region] & FORWARD) != 0 || visited >= budget) {
            return;
        }
        mark[region] |= FORWARD;
        visited++;
        forward.push(node, (float) distance(node, goalX, goalY, goalZ));
    }

    // ---- sections ----

    private static int node(int slot, int region) {
        return slot << 12 | region;
    }

    /** The slot of {@code section} — the very object, taken as the one read for the rest of the question. */
    private int slotOf(NavSection section) {
        long key = section.key();
        int slot = slots.get(key);
        if (slot >= 0) {
            return slot;
        }
        return add(key, section);
    }

    private int slotAt(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        int slot = slots.get(key);
        if (slot != UNFETCHED) {
            return slot;
        }
        NavSection section = source.section(sx, sy, sz);
        if (section == null) {
            slots.put(key, UNKNOWN_SLOT);
            return UNKNOWN_SLOT;
        }
        return add(key, section);
    }

    private int add(long key, NavSection section) {
        int slot = slotCount++;
        if (slot == sections.length) {
            int grown = slot * 2;
            sections = Arrays.copyOf(sections, grown);
            marks = Arrays.copyOf(marks, grown);
            sideSlot = Arrays.copyOf(sideSlot, grown * 27);
            sideLinks = Arrays.copyOf(sideLinks, grown * 27);
        }
        sections[slot] = section;
        int regions = section.regions().count();
        if (marks[slot] == null || marks[slot].length < regions) {
            marks[slot] = new byte[Math.max(regions, 16)];
        } else {
            // all of it: prove looks for the goal's marks over the whole array
            Arrays.fill(marks[slot], (byte) 0);
        }
        Arrays.fill(sideSlot, slot * 27, slot * 27 + 27, UNFETCHED);
        slots.put(key, slot);
        return slot;
    }

    /**
     * The edges between the section in {@code slot} and the one in direction {@code d} — worked out again if the
     * neighbour is not the one they were worked out against. Null when that section is not built.
     */
    private NavSideLinks side(int slot, int d) {
        int at = slot * 27 + d;
        if (sideSlot[at] == UNFETCHED) {
            NavSection section = sections[slot];
            int there = slotAt(section.x() + NavRegions.dx(d), section.y() + NavRegions.dy(d),
                    section.z() + NavRegions.dz(d));
            sideSlot[at] = there;
            if (there != UNKNOWN_SLOT) {
                sideLinks[at] = linksBetween(section, sections[there], d);
            }
        }
        return sideSlot[at] == UNKNOWN_SLOT ? null : sideLinks[at];
    }

    private NavSideLinks linksBetween(NavSection section, NavSection neighbour, int d) {
        if (neighbour.isEmpty()) {
            return NavSideLinks.NONE;
        }
        NavRegions regions = section.regions();
        NavSideLinks kept = regions.side(d);
        if (kept != null && kept.matches(neighbour)) {
            return kept;
        }
        NavSideLinks made = NavSideLinks.of(section, neighbour, moves, linkBuilder);
        regions.side(d, made);
        return made;
    }

    /** How far region {@code node} is from a point, at least: from the nearest corner of its bounds, blocks. */
    private double distance(int node, double x, double y, double z) {
        NavSection section = sections[node >>> 12];
        NavRegions regions = section.regions();
        int region = node & 0xFFF;
        double minX = (section.x() << 4) + regions.minX(region);
        double maxX = (section.x() << 4) + regions.maxX(region) + 1;
        double minZ = (section.z() << 4) + regions.minZ(region);
        double maxZ = (section.z() << 4) + regions.maxZ(region) + 1;
        double minY = (section.y() << 4) + regions.minFloor(region) / 16.0;
        double maxY = (section.y() << 4) + regions.maxFloor(region) / 16.0;
        double dx = x < minX ? minX - x : x > maxX ? x - maxX : 0;
        double dy = y < minY ? minY - y : y > maxY ? y - maxY : 0;
        double dz = z < minZ ? minZ - z : z > maxZ ? z - maxZ : 0;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** A binary heap of nodes by key, least first. */
    private static final class Heap {
        private int[] nodes = new int[64];
        private float[] keys = new float[64];
        private int size;

        void clear() {
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void push(int node, float key) {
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

        int pop() {
            int top = nodes[0];
            int lastNode = nodes[--size];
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
