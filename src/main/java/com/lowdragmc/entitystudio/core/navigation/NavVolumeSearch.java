package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.random.RandomGenerator;
import org.jetbrains.annotations.Nullable;

/**
 * Finds a way through the air for a body that flies (doc 59 §5.2), or through water for one that dives (doc 59 §11) —
 * what {@link NavPathfinder} is on the ground, read from the sections' {@link NavVolume}s.
 *
 * <p>A body is a box {@code w × h × w} blocks ({@link NavAgent#footprint}, its height rounded up), placed by the block
 * at its lowest corner — its anchor. Each section's blocks a body can be in are worn down by the box (x and z by
 * {@code w − 1}, y by {@code h − 1}, reading the sections on the far sides), so that an anchor free of the worn mask is a
 * whole body free — and the search is of a point. A body between two anchors overlaps both: a straight run is free
 * when every anchor its box overlaps on the way is ({@link #clear}).
 *
 * <p>The search: a straight run first, which in open air nearly always is all there is; else, for a goal two or more
 * sections away, by the sections' pieces first ({@link #route}); else A* over anchors, 26 ways round, never across a
 * corner it does not clear; then the path cut down to the points it cannot see past. Every section the anchors are
 * read from is recorded, so the path is found again once one changes; one not built is no space at all — unless all of
 * it is over its chunk's highest block, which is air (doc 59 §5.6) — and once built is a change.
 *
 * <p>One a thread, reused: not thread safe.
 */
public final class NavVolumeSearch {

    /** How far apart a straight run is looked along, in blocks: less than a block, so no anchor is stepped over. */
    private static final double RUN_STEP = 0.2;
    /** How far round a point to look for one a body can be in, blocks, when no extent is given. */
    private static final int PROJECT_ACROSS = 2;

    private static final int PROJECT_UP_DOWN = 2;
    /** The largest body side, blocks: the worn mask reads one section on each far side. */
    static final int MAX_SIDE = 16;

    private static final long[] ALL_FREE = filled(-1L);
    private static final long[] NONE_FREE = filled(0L);

    private static final int[][] WAYS = ways();
    private static final float[] WAY_LENGTH = new float[WAYS.length];

    static {
        for (int i = 0; i < WAYS.length; i++) {
            int[] d = WAYS[i];
            WAY_LENGTH[i] = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        }
    }

    private NavSectionSource source;
    private int w;
    private int h;
    private boolean inWater;
    private final Long2ObjectOpenHashMap<long[]> worn = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<NavSection> sections = new Long2ObjectOpenHashMap<>();
    /** Every section read, by key, and its version — {@link NavPath#UNBUILT} for one not built. */
    private final Long2LongLinkedOpenHashMap read = new Long2LongLinkedOpenHashMap();

    private boolean metUnknown;
    private int[] rows = new int[31 * 31];

    private long[] nodeKey = new long[1024];
    private float[] g = new float[1024];
    private int[] parent = new int[1024];
    private boolean[] closed = new boolean[1024];
    private int nodes;
    private final Long2IntOpenHashMap index = new Long2IntOpenHashMap();
    private int[] heap = new int[1024];
    private float[] heapF = new float[1024];
    private int heapSize;

    /** Whether a far way goes by the pieces of space first (doc 59 §10.2) — the region graph's switch on the ground. */
    private boolean byPieces = true;

    public NavVolumeSearch() {
        index.defaultReturnValue(-1);
    }

    public void setPieces(boolean byPieces) {
        this.byPieces = byPieces;
    }

    private void begin(NavSectionSource source, NavAgent agent) {
        this.source = source;
        this.w = Math.min(MAX_SIDE, Math.max(1, agent.footprint()));
        this.h = Math.min(MAX_SIDE, Math.max(1, (agent.height16() + 15) / 16));
        this.inWater = agent.dives();
        worn.clear();
        sections.clear();
        read.clear();
        metUnknown = false;
        nodes = 0;
        index.clear();
        heapSize = 0;
        expanded = 0;
        graph.clear();
        pieceIds.clear();
        pieces = 0;
        avoided.clear();
        awaited = Long.MIN_VALUE;
    }

    private void end() {
        source = null;
        worn.clear();
        sections.clear();
        graph.clear();
        pieceIds.clear();
    }

    // ---- the search ----

    /** A way from the query's start to its goal, or as near as it gets — {@link NavPathfinder#find}'s answer. */
    public NavPathfinder.Result find(NavSectionSource source, NavPathQuery query) {
        try {
            begin(source, query.agent());
            return search(query, true);
        } finally {
            end();
        }
    }

    /** Whether a whole way to the goal exists — {@link NavPathfinder#testPath}. */
    public boolean test(NavSectionSource source, NavPathQuery query) {
        try {
            begin(source, query.agent());
            return search(query.withAllowPartialPaths(false), false).status() == NavPathfinder.Status.SUCCESS;
        } finally {
            end();
        }
    }

    private NavPathfinder.Result search(NavPathQuery query, boolean wantPath) {
        double perBlock = 20.0 / speedOf(query.agent());
        long start = anchorOf(query.startX(), query.startY(), query.startZ());
        if (section(keyX(start) >> 4, keyY(start) >> 4, keyZ(start) >> 4) == null) {
            return NavPathfinder.Result.of(NavPathfinder.Status.START_UNKNOWN, true);
        }
        start = nearestFree(start, PROJECT_ACROSS, PROJECT_UP_DOWN);
        if (start == Long.MIN_VALUE) {
            return NavPathfinder.Result.of(NavPathfinder.Status.NO_START, metUnknown);
        }
        long goalAt = anchorOf(query.goalX(), query.goalY(), query.goalZ());
        // a goal where nobody knows is kept as asked, the way partial up to what is known: projected, it would be
        // moved into the known section beside it — two blocks off and called reached
        long goal = unknown(goalAt) ? Long.MIN_VALUE : nearestFree(goalAt, PROJECT_ACROSS, PROJECT_UP_DOWN);
        if (goal == Long.MIN_VALUE) {
            if (query.requireNavigableEndLocation() && !metUnknown) {
                return NavPathfinder.Result.of(NavPathfinder.Status.NO_END, false);
            }
            goal = goalAt;
        }
        if (start == goal || clear(start, goal)) {
            return done(
                    wantPath ? path(new long[] {start, goal}, perBlock, false, 0) : null, NavPathfinder.Status.SUCCESS);
        }
        int budget = Math.max(1, query.filter().maxSearchNodes());
        if (byPieces && apart(start, goal) > 1) {
            NavPathfinder.Result routed = route(query, wantPath, start, goal, perBlock, budget);
            if (routed != null) {
                return routed;
            }
        }
        int reached = astar(start, goal, budget, perBlock, query.costLimit(), query, query.acceptRadius());
        if (reached >= 0) {
            return done(
                    wantPath ? path(trail(reached), perBlock, false, expanded) : null, NavPathfinder.Status.SUCCESS);
        }
        if (!query.allowPartialPaths() || !wantPath) {
            return done(null, NavPathfinder.Status.FAIL);
        }
        long nearest = nodeKey[best];
        awaitBeside(NavSection.key(keyX(nearest) >> 4, keyY(nearest) >> 4, keyZ(nearest) >> 4), goal);
        return done(path(trail(best), perBlock, true, expanded), NavPathfinder.Status.PARTIAL);
    }

    /** How many sections apart two anchors are, the most along any axis. */
    private static int apart(long a, long b) {
        return Math.max(
                Math.abs((keyX(a) >> 4) - (keyX(b) >> 4)),
                Math.max(Math.abs((keyY(a) >> 4) - (keyY(b) >> 4)), Math.abs((keyZ(a) >> 4) - (keyZ(b) >> 4))));
    }

    /** The nearest node to the goal {@link #astar} came to, and how many it opened. */
    private int best;

    private int expanded;
    /** Whether the last search over anchors stopped for its budget, not for having nowhere left to go. */
    private boolean lastExhausted;

    /**
     * A* over anchors from {@code from} to {@code to}, 26 ways round, never across a corner it does not clear:
     * the node reached — at {@code to}, or within the query's accept radius of its goal when {@code near} is given — or
     * −1, {@link #best} then the nearest it came.
     */
    private int astar(
            long from,
            long to,
            int budget,
            double perBlock,
            float costLimit,
            @Nullable NavPathQuery near,
            double acceptRadius) {
        nodes = 0;
        index.clear();
        heapSize = 0;
        int s = add(from, 0f, -1);
        push(s, (float) (heuristic(from, to) * perBlock));
        best = s;
        double bestH = heuristic(from, to);
        int opened = 0;
        lastExhausted = false;
        int reached = -1;
        while (heapSize > 0) {
            int n = pop();
            if (closed[n]) {
                continue;
            }
            closed[n] = true;
            long at = nodeKey[n];
            if (at == to || near != null && near(at, near, acceptRadius)) {
                reached = n;
                break;
            }
            if (++opened > budget) {
                lastExhausted = true;
                break;
            }
            double toGoal = heuristic(at, to);
            if (toGoal < bestH) {
                bestH = toGoal;
                best = n;
            }
            int x = keyX(at);
            int y = keyY(at);
            int z = keyZ(at);
            for (int way = 0; way < WAYS.length; way++) {
                int[] d = WAYS[way];
                int tx = x + d[0];
                int ty = y + d[1];
                int tz = z + d[2];
                if (!free(tx, ty, tz) || !acrossClear(x, y, z, d)) {
                    continue;
                }
                float cost = g[n] + (float) (WAY_LENGTH[way] * perBlock);
                if (cost > costLimit) {
                    continue;
                }
                long key = key(tx, ty, tz);
                int t = index.get(key);
                if (t < 0) {
                    t = add(key, cost, n);
                } else if (closed[t] || g[t] <= cost) {
                    continue;
                } else {
                    g[t] = cost;
                    parent[t] = n;
                }
                push(t, (float) (cost + heuristic(key, to) * perBlock));
            }
        }
        expanded += Math.min(opened, budget);
        return reached;
    }

    // ---- far: by the sections' pieces first (doc 59 §10.2) ----

    /** How many pieces a side of the proof that a goal cannot be reached may look at. */
    private static final int PROOF_BUDGET = 256;
    /** How many pieces the way through the pieces may look at: 2000 blocks of open sky is 125. */
    private static final int ROUTE_BUDGET = 2048;
    /** How many anchors ahead the cutting down of a long trail looks for one it can see. */
    private static final int LOOK_AHEAD = 64;

    /** How many times a way through the pieces is found again, a step the body does not fit through left out. */
    private static final int ROUTE_RETRIES = 4;

    /**
     * A way between sections apart: by the pieces of space first. Shut in where nothing is unknown — the goal's
     * side or the start's — the goal cannot be reached, and no anchor is opened to find that out. Else the way through
     * the pieces — to the goal's piece, or toward its section when the goal is in none (not built, or in a block) — then
     * the doorway into each next section on it, then each stretch between doorways searched on its own: a few sections'
     * search at a time, however far. A doorway the body does not fit through, or a stretch it cannot make, and the way is
     * found again without that step. Null when the pieces do not decide it: the search over anchors then does it all.
     */
    @Nullable
    private NavPathfinder.Result route(
            NavPathQuery query, boolean wantPath, long start, long goal, double perBlock, int budget) {
        int from = piece(start);
        if (from < 0) {
            return null;
        }
        int to = piece(goal);
        boolean shut = to >= 0 && shutIn(to, from) || shutIn(from, to);
        if (shut && (!query.allowPartialPaths() || !wantPath)) {
            return done(null, NavPathfinder.Status.FAIL);
        }
        if (!wantPath) {
            return null;
        }
        long goalSection = NavSection.key(keyX(goal) >> 4, keyY(goal) >> 4, keyZ(goal) >> 4);
        // one budget for all the stretches, whichever way they are on: one run out ends the way there, as near as
        // it came
        int spent = expanded;
        for (int attempt = 0; attempt <= ROUTE_RETRIES; attempt++) {
            int[] way = through(from, to, goalSection);
            if (way == null) {
                return null;
            }
            int last = way[way.length - 1];
            boolean whole = last == to;
            long end = whole ? goal : nearestIn(last, goal);
            if (end == Long.MIN_VALUE) {
                return null;
            }
            LongArrayList trail = new LongArrayList();
            long at = start;
            int notFitting = -1;
            boolean got = true;
            for (int i = 0; i + 1 < way.length; i++) {
                long[] door = doorway(way[i], way[i + 1], at, end);
                if (door == null) {
                    notFitting = i;
                    break;
                }
                got = stretch(at, door[0], budget - (expanded - spent), perBlock, query.costLimit(), trail);
                if (!got) {
                    // not reached with budget left: there is no way to the doorway inside the piece for this body
                    notFitting = lastExhausted ? -1 : i;
                    break;
                }
                at = door[1];
            }
            if (notFitting >= 0) {
                avoided.add(edge(way[notFitting], way[notFitting + 1]));
                continue;
            }
            if (got) {
                got = stretch(at, end, budget - (expanded - spent), perBlock, query.costLimit(), trail);
            }
            boolean partial = !whole || !got;
            if (!whole && !shut) {
                awaitBeside(pieceSection[last], goal);
            }
            if (partial && !query.allowPartialPaths()) {
                return done(null, NavPathfinder.Status.FAIL);
            }
            return done(
                    path(trail.toLongArray(), perBlock, partial, expanded),
                    partial ? NavPathfinder.Status.PARTIAL : NavPathfinder.Status.SUCCESS);
        }
        return null;
    }

    private static long edge(int a, int b) {
        return (long) a << 32 | b & 0xFFFFFFFFL;
    }

    /** Steps between pieces the body was found not to fit through, this search. */
    private final LongOpenHashSet avoided = new LongOpenHashSet();

    /**
     * Of the sections nobody built beside section {@code key}, the one nearest {@code goal} made the path's first
     * dependency, and the section it waits for: where a body at its end waits for the way on
     * ({@code PathFollowingComponent.frontierKey}) — only a partial path that ends against one is a frontier path.
     */
    private void awaitBeside(long key, long goal) {
        long nearest = Long.MIN_VALUE;
        double nearestD = Double.MAX_VALUE;
        for (int[] face : FACE) {
            int nx = NavSection.keyX(key) + face[0];
            int ny = NavSection.keyY(key) + face[1];
            int nz = NavSection.keyZ(key) + face[2];
            if (graphSection(nx, ny, nz) != null) {
                continue;
            }
            double d = squared(
                    sectionCentre(nx) - keyX(goal), sectionCentre(ny) - keyY(goal), sectionCentre(nz) - keyZ(goal));
            if (d < nearestD) {
                nearestD = d;
                nearest = NavSection.key(nx, ny, nz);
            }
        }
        if (nearest != Long.MIN_VALUE) {
            read.putAndMoveToFirst(nearest, NavPath.UNBUILT);
            awaited = nearest;
            metUnknown = true;
        }
    }

    /** The section nobody built a partial path waits at the end of for, or {@link Long#MIN_VALUE}. */
    private long awaited;

    /**
     * {@code trail} on to {@code to} from {@code from}: straight when it can be, else by A* opening at most {@code budget}
     * anchors. Not found, on to the nearest it came, and false — {@link #lastExhausted} saying whether for the budget.
     */
    private boolean stretch(long from, long to, int budget, double perBlock, float costLimit, LongArrayList trail) {
        if (from == to || clear(from, to)) {
            if (trail.isEmpty() || trail.getLong(trail.size() - 1) != from) {
                trail.add(from);
            }
            if (to != from) {
                trail.add(to);
            }
            return true;
        }
        if (budget <= 0) {
            if (trail.isEmpty()) {
                trail.add(from);
            }
            lastExhausted = true;
            return false;
        }
        int reached = astar(from, to, budget, perBlock, costLimit, null, 0);
        long[] leg = trail(reached >= 0 ? reached : best);
        for (int i = trail.isEmpty() || trail.getLong(trail.size() - 1) != leg[0] ? 0 : 1; i < leg.length; i++) {
            trail.add(leg[i]);
        }
        return reached >= 0;
    }

    // pieces as nodes: (section, piece), found again by the section's key

    private final Long2ObjectOpenHashMap<NavSection> graph = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<int[]> pieceIds = new Long2ObjectOpenHashMap<>();
    private long[] pieceSection = new long[256];
    private int[] pieceRegion = new int[256];
    private int pieces;

    /**
     * A section as the pieces see it — read without being recorded: a path depends on the sections its own anchors are
     * in, not on every one looked at for a way round. The same one all the search long, once read: a section taken away
     * between the way through the pieces and its doorways would be one the doorway asked of and found gone.
     */
    @Nullable
    private NavSection graphSection(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        NavSection section = graph.get(key);
        if (section != null || graph.containsKey(key)) {
            return section;
        }
        section = sections.get(key);
        if (section != null || sections.containsKey(key)) {
            graph.put(key, section);
            return section;
        }
        section = source.section(sx, sy, sz);
        if (section == null && source.sky(sx, sy, sz) >= 0L) {
            section = NavSection.empty(sx, sy, sz, 0, 0, NavVolume.AIR);
        }
        graph.put(key, section);
        return section;
    }

    /** The node of the piece anchor {@code at}'s block is in, −1 for none. */
    private int piece(long at) {
        int x = keyX(at);
        int y = keyY(at);
        int z = keyZ(at);
        NavSection section = graphSection(x >> 4, y >> 4, z >> 4);
        if (section == null) {
            return -1;
        }
        int region = section.volumeRegions(inWater).region(x & 15, y & 15, z & 15);
        return region < 0 ? -1 : node(NavSection.key(x >> 4, y >> 4, z >> 4), section, region);
    }

    private int node(long sectionKey, NavSection section, int region) {
        int[] ids = pieceIds.get(sectionKey);
        if (ids == null) {
            ids = new int[section.volumeRegions(inWater).count()];
            Arrays.fill(ids, -1);
            pieceIds.put(sectionKey, ids);
        }
        if (ids[region] < 0) {
            if (pieces == pieceSection.length) {
                pieceSection = Arrays.copyOf(pieceSection, pieces * 2);
                pieceRegion = Arrays.copyOf(pieceRegion, pieces * 2);
            }
            pieceSection[pieces] = sectionKey;
            pieceRegion[pieces] = region;
            ids[region] = pieces++;
        }
        return ids[region];
    }

    private static final int[][] FACE = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    /**
     * The pieces next to node {@code n} into {@code out}, by the face crossed ({@code out[2k]} the node,
     * {@code out[2k + 1]} the face), steps found not to fit through left out; how many unknown sections are beside it.
     */
    private int around(int n, IntArrayList out) {
        out.clear();
        long key = pieceSection[n];
        int sx = NavSection.keyX(key);
        int sy = NavSection.keyY(key);
        int sz = NavSection.keyZ(key);
        NavSection section = graphSection(sx, sy, sz);
        NavVolumeRegions mine = section.volumeRegions(inWater);
        int unknown = 0;
        for (int face = 0; face < 6; face++) {
            int nx = sx + FACE[face][0];
            int ny = sy + FACE[face][1];
            int nz = sz + FACE[face][2];
            NavSection next = graphSection(nx, ny, nz);
            if (next == null) {
                unknown++;
                continue;
            }
            NavVolumeRegions theirs = next.volumeRegions(inWater);
            long nextKey = NavSection.key(nx, ny, nz);
            for (int pair : mine.across(face, theirs)) {
                if (pair >>> 16 == pieceRegion[n]) {
                    int to = node(nextKey, next, pair & 0xFFFF);
                    if (!avoided.contains(edge(n, to))) {
                        out.add(to);
                        out.add(face);
                    }
                }
            }
        }
        return unknown;
    }

    private final IntArrayList aroundScratch = new IntArrayList();

    /**
     * Whether node {@code from} is shut in — every piece it reaches looked at, none unknown beside them, and node
     * {@code other} not among them: whatever is in {@code other}'s piece cannot be got to from here, nor here from it.
     */
    private boolean shutIn(int from, int other) {
        IntArrayList queue = new IntArrayList();
        IntOpenHashSet seen = new IntOpenHashSet();
        queue.add(from);
        seen.add(from);
        for (int head = 0; head < queue.size(); head++) {
            if (head >= PROOF_BUDGET) {
                return false;
            }
            int n = queue.getInt(head);
            if (around(n, aroundScratch) > 0) {
                metUnknown = true;
                return false;
            }
            for (int k = 0; k < aroundScratch.size(); k += 2) {
                int next = aroundScratch.getInt(k);
                if (next == other) {
                    return false;
                }
                if (seen.add(next)) {
                    queue.add(next);
                }
            }
        }
        return true;
    }

    /**
     * The way through the pieces from node {@code from} to node {@code to} (−1 for none: the goal in no piece) —
     * A* over pieces toward section {@code goalKey}, a section's width a step — or, not getting there, to the piece it
     * came nearest that section in. Null when it went nowhere.
     */
    @Nullable
    private int[] through(int from, int to, long goalKey) {
        pieceOpened = 0;
        pieceHeapSize = 0;
        reachPiece(from, 0, -1);
        pushPiece(from, steps(from, goalKey));
        int bestNode = from;
        int bestH = steps(from, goalKey);
        int looked = 0;
        int reached = -1;
        while (pieceHeapSize > 0) {
            int n = popPiece();
            if (pieceClosed[n]) {
                continue;
            }
            pieceClosed[n] = true;
            if (n == to) {
                reached = n;
                break;
            }
            if (++looked > ROUTE_BUDGET) {
                break;
            }
            int h = steps(n, goalKey);
            if (h < bestH) {
                bestH = h;
                bestNode = n;
            }
            if (around(n, aroundScratch) > 0) {
                metUnknown = true;
            }
            int cost = pieceCost[n] + 1;
            for (int k = 0; k < aroundScratch.size(); k += 2) {
                int next = aroundScratch.getInt(k);
                if (next >= pieceOpened) {
                    reachPiece(next, cost, n);
                } else if (pieceClosed[next] || pieceCost[next] <= cost) {
                    continue;
                } else {
                    pieceCost[next] = cost;
                    pieceParent[next] = n;
                }
                pushPiece(next, cost + steps(next, goalKey));
            }
        }
        int last = reached >= 0 ? reached : bestNode;
        if (last == from && reached < 0) {
            return null;
        }
        int length = 0;
        for (int n = last; n >= 0; n = pieceParent[n]) {
            length++;
        }
        int[] ordered = new int[length];
        for (int n = last, i = length - 1; n >= 0; n = pieceParent[n], i--) {
            ordered[i] = n;
        }
        return ordered;
    }

    /** The fewest face-to-face steps between node {@code n}'s section and section {@code key}: never more than taken. */
    private int steps(int n, long key) {
        long at = pieceSection[n];
        return Math.abs(NavSection.keyX(at) - NavSection.keyX(key))
                + Math.abs(NavSection.keyY(at) - NavSection.keyY(key))
                + Math.abs(NavSection.keyZ(at) - NavSection.keyZ(key));
    }

    // the way through the pieces' own nodes: dense by node id, the ids handed out as nodes are met

    private int[] pieceCost = new int[256];
    private int[] pieceParent = new int[256];
    private boolean[] pieceClosed = new boolean[256];
    /** How many nodes, from 0, {@link #through} has costs for: every node met is opened in id order. */
    private int pieceOpened;

    private int[] pieceHeap = new int[256];
    private int[] pieceHeapF = new int[256];
    private int pieceHeapSize;

    private void reachPiece(int n, int cost, int from) {
        while (pieceOpened <= n) {
            if (pieceOpened == pieceCost.length) {
                int grown = pieceOpened * 2;
                pieceCost = Arrays.copyOf(pieceCost, grown);
                pieceParent = Arrays.copyOf(pieceParent, grown);
                pieceClosed = Arrays.copyOf(pieceClosed, grown);
            }
            pieceCost[pieceOpened] = Integer.MAX_VALUE;
            pieceParent[pieceOpened] = -1;
            pieceClosed[pieceOpened] = false;
            pieceOpened++;
        }
        pieceCost[n] = cost;
        pieceParent[n] = from;
    }

    private void pushPiece(int n, int f) {
        if (pieceHeapSize == pieceHeap.length) {
            pieceHeap = Arrays.copyOf(pieceHeap, pieceHeapSize * 2);
            pieceHeapF = Arrays.copyOf(pieceHeapF, pieceHeapSize * 2);
        }
        int i = pieceHeapSize++;
        while (i > 0) {
            int up = (i - 1) >>> 1;
            if (pieceHeapF[up] <= f) {
                break;
            }
            pieceHeap[i] = pieceHeap[up];
            pieceHeapF[i] = pieceHeapF[up];
            i = up;
        }
        pieceHeap[i] = n;
        pieceHeapF[i] = f;
    }

    private int popPiece() {
        int top = pieceHeap[0];
        int last = pieceHeap[--pieceHeapSize];
        int lastF = pieceHeapF[pieceHeapSize];
        int i = 0;
        while (true) {
            int child = 2 * i + 1;
            if (child >= pieceHeapSize) {
                break;
            }
            if (child + 1 < pieceHeapSize && pieceHeapF[child + 1] < pieceHeapF[child]) {
                child++;
            }
            if (pieceHeapF[child] >= lastF) {
                break;
            }
            pieceHeap[i] = pieceHeap[child];
            pieceHeapF[i] = pieceHeapF[child];
            i = child;
        }
        pieceHeap[i] = last;
        pieceHeapF[i] = lastF;
        return top;
    }

    private static double sectionCentre(int s) {
        return (s << 4) + 8.0;
    }

    /**
     * The doorway from node {@code a}'s piece into node {@code b}'s: the pair of free anchors either side of
     * their shared face, each in its piece, that makes the shortest way from {@code coming} on to {@code going} — or null
     * when the body fits through nowhere.
     */
    @Nullable
    private long[] doorway(int a, int b, long coming, long going) {
        long ka = pieceSection[a];
        long kb = pieceSection[b];
        int dx = NavSection.keyX(kb) - NavSection.keyX(ka);
        int dy = NavSection.keyY(kb) - NavSection.keyY(ka);
        int dz = NavSection.keyZ(kb) - NavSection.keyZ(ka);
        int ox = NavSection.keyX(ka) << 4;
        int oy = NavSection.keyY(ka) << 4;
        int oz = NavSection.keyZ(ka) << 4;
        NavVolumeRegions here = graphSection(NavSection.keyX(ka), NavSection.keyY(ka), NavSection.keyZ(ka))
                .volumeRegions(inWater);
        NavVolumeRegions there = graphSection(NavSection.keyX(kb), NavSection.keyY(kb), NavSection.keyZ(kb))
                .volumeRegions(inWater);
        long bestA = Long.MIN_VALUE;
        long bestB = Long.MIN_VALUE;
        double bestD = Double.MAX_VALUE;
        for (int u = 0; u < 16; u++) {
            for (int v = 0; v < 16; v++) {
                int lx = dx != 0 ? (dx > 0 ? 15 : 0) : u;
                int ly = dy != 0 ? (dy > 0 ? 15 : 0) : (dx != 0 ? u : v);
                int lz = dz != 0 ? (dz > 0 ? 15 : 0) : v;
                if (here.region(lx, ly, lz) != pieceRegion[a]
                        || there.region((lx + dx) & 15, (ly + dy) & 15, (lz + dz) & 15) != pieceRegion[b]) {
                    continue;
                }
                int x = ox + lx;
                int y = oy + ly;
                int z = oz + lz;
                if (!free(x, y, z) || !free(x + dx, y + dy, z + dz)) {
                    continue;
                }
                double d = Math.sqrt(squared(x - keyX(coming), y - keyY(coming), z - keyZ(coming)))
                        + Math.sqrt(squared(x + dx - keyX(going), y + dy - keyY(going), z + dz - keyZ(going)));
                if (d < bestD) {
                    bestD = d;
                    bestA = key(x, y, z);
                    bestB = key(x + dx, y + dy, z + dz);
                }
            }
        }
        return bestA == Long.MIN_VALUE ? null : new long[] {bestA, bestB};
    }

    private static double squared(double x, double y, double z) {
        return x * x + y * y + z * z;
    }

    /** The free anchor in node {@code n}'s piece nearest {@code goal}, or {@link Long#MIN_VALUE}. */
    private long nearestIn(int n, long goal) {
        long key = pieceSection[n];
        int ox = NavSection.keyX(key) << 4;
        int oy = NavSection.keyY(key) << 4;
        int oz = NavSection.keyZ(key) << 4;
        NavVolumeRegions regions = graphSection(NavSection.keyX(key), NavSection.keyY(key), NavSection.keyZ(key))
                .volumeRegions(inWater);
        long best = Long.MIN_VALUE;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < 4096; i++) {
            if (regions.region(i) != pieceRegion[n]) {
                continue;
            }
            int x = ox + (i & 15);
            int y = oy + (i >> 8);
            int z = oz + (i >> 4 & 15);
            double d = squared(x - keyX(goal), y - keyY(goal), z - keyZ(goal));
            if (d < bestD && free(x, y, z)) {
                bestD = d;
                best = key(x, y, z);
            }
        }
        return best;
    }

    private boolean near(long at, NavPathQuery query, double acceptRadius) {
        if (acceptRadius <= 0) {
            return false;
        }
        double dx = keyX(at) + w / 2.0 - query.goalX();
        double dz = keyZ(at) + w / 2.0 - query.goalZ();
        return dx * dx + dz * dz <= acceptRadius * acceptRadius && Math.abs(keyY(at) - query.goalY()) <= 1.0;
    }

    private NavPathfinder.Result done(@Nullable NavPath path, NavPathfinder.Status status) {
        return new NavPathfinder.Result(status, path, metUnknown, null);
    }

    /** How fast it goes through its medium, blocks a second: flying, or swimming. */
    public static double speedOf(NavAgent agent) {
        float speed = agent.dives() ? agent.swimSpeed() : agent.flySpeed();
        if (speed <= 0f) {
            speed = agent.walkSpeed();
        }
        return speed > 0f ? speed : 1.0;
    }

    /** The anchors from the start to node {@code n}. */
    private long[] trail(int n) {
        int length = 0;
        for (int i = n; i >= 0; i = parent[i]) {
            length++;
        }
        long[] trail = new long[length];
        for (int i = n, k = length - 1; i >= 0; i = parent[i], k--) {
            trail[k] = nodeKey[i];
        }
        return trail;
    }

    /** The path through {@code trail}, cut down to the anchors it cannot see past from the last kept. */
    private NavPath path(long[] trail, double perBlock, boolean partial, int explored) {
        long[] kept = new long[trail.length];
        int count = 0;
        kept[count++] = trail[0];
        int from = 0;
        while (from < trail.length - 1) {
            int to = Math.min(trail.length - 1, from + LOOK_AHEAD);
            while (to > from + 1 && !clear(trail[from], trail[to])) {
                to--;
            }
            kept[count++] = trail[to];
            from = to;
        }
        double[] points = new double[count * 3];
        byte[] kinds = new byte[count];
        float[] costs = new float[count];
        double cost = 0;
        for (int i = 0; i < count; i++) {
            points[i * 3] = keyX(kept[i]) + w / 2.0;
            points[i * 3 + 1] = keyY(kept[i]);
            points[i * 3 + 2] = keyZ(kept[i]) + w / 2.0;
            kinds[i] = i == 0 ? NavPath.START : inWater ? NavPath.DIVE : NavPath.FLY;
            if (i > 0) {
                double dx = points[i * 3] - points[i * 3 - 3];
                double dy = points[i * 3 + 1] - points[i * 3 - 2];
                double dz = points[i * 3 + 2] - points[i * 3 - 1];
                cost += Math.sqrt(dx * dx + dy * dy + dz * dz) * perBlock;
            }
            costs[i] = (float) cost;
        }
        long[] keys = read.keySet().toLongArray();
        long[] versions = new long[keys.length];
        for (int i = 0; i < keys.length; i++) {
            versions[i] = read.get(keys[i]);
        }
        // stopped where nobody built: the way on is past its end, and is built toward the goal as it goes
        // (doc 50 §5.14)
        return new NavPath(
                points, kinds, costs, partial, partial && awaited != Long.MIN_VALUE, explored, keys, versions);
    }

    // ---- other questions ----

    /**
     * Where a body would be nearest {@code (x, y, z)}, within the extents — {@link NavPathfinder#projectPoint} for a
     * body that flies or dives: a place in its medium, not on the ground. No ground cell: {@link NavLocation#cell} is
     * −1.
     */
    @Nullable
    public NavLocation project(
            NavSectionSource source, NavAgent agent, double x, double y, double z, double extentXZ, double extentY) {
        try {
            begin(source, agent);
            // nowhere for a point nobody knows, as for one with no room: not the nearest place in the known beside it
            long anchor = anchorOf(x, y, z);
            long at = unknown(anchor)
                    ? Long.MIN_VALUE
                    : nearestFree(anchor, (int) Math.ceil(extentXZ), (int) Math.ceil(extentY));
            return at == Long.MIN_VALUE ? null : location(at);
        } finally {
            end();
        }
    }

    /** A straight flight from {@code from} toward {@code to}: whether it is stopped, and where the body gets to. */
    public NavPathSmoother.Raycast raycast(
            NavSectionSource source,
            NavAgent agent,
            double fromX,
            double fromY,
            double fromZ,
            double toX,
            double toY,
            double toZ) {
        try {
            begin(source, agent);
            double ax = fromX - w / 2.0;
            double az = fromZ - w / 2.0;
            double bx = toX - w / 2.0;
            double bz = toZ - w / 2.0;
            double length = Math.sqrt((bx - ax) * (bx - ax) + (toY - fromY) * (toY - fromY) + (bz - az) * (bz - az));
            int steps = Math.max(1, (int) Math.ceil(length / RUN_STEP));
            double lastX = fromX;
            double lastY = fromY;
            double lastZ = fromZ;
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                double px = ax + (bx - ax) * t;
                double py = fromY + (toY - fromY) * t;
                double pz = az + (bz - az) * t;
                if (!clearAt(px, py, pz)) {
                    return new NavPathSmoother.Raycast(true, lastX, lastY, lastZ);
                }
                lastX = px + w / 2.0;
                lastY = py;
                lastZ = pz + w / 2.0;
            }
            return new NavPathSmoother.Raycast(false, toX, toY, toZ);
        } finally {
            end();
        }
    }

    /**
     * A random place within {@code radius} a body can fly or dive to — {@link NavPathfinder#randomReachable}: tried a
     * few times, each a place in its medium and a way to it.
     */
    @Nullable
    public NavLocation randomReachable(
            NavSectionSource source,
            NavAgent agent,
            NavQueryFilter filter,
            double x,
            double y,
            double z,
            double radius,
            RandomGenerator random) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double[] p = randomIn(random, x, y, z, radius);
            NavLocation at = project(source, agent, p[0], p[1], p[2], 1, 1);
            if (at == null) {
                continue;
            }
            NavPathQuery query = NavPathQuery.of(agent, x, y, z, at.x(), at.y(), at.z())
                    .withFilter(filter)
                    .withAllowPartialPaths(false);
            if (test(source, query)) {
                return at;
            }
        }
        return null;
    }

    /** A random place within {@code radius} a body can be in — {@link NavPathfinder#randomNavigable}. */
    @Nullable
    public NavLocation randomNavigable(
            NavSectionSource source,
            NavAgent agent,
            double x,
            double y,
            double z,
            double radius,
            RandomGenerator random) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double[] p = randomIn(random, x, y, z, radius);
            NavLocation at = project(source, agent, p[0], p[1], p[2], 1, 1);
            if (at != null) {
                return at;
            }
        }
        return null;
    }

    private static double[] randomIn(RandomGenerator random, double x, double y, double z, double radius) {
        double dx;
        double dy;
        double dz;
        do {
            dx = random.nextDouble() * 2 - 1;
            dy = random.nextDouble() * 2 - 1;
            dz = random.nextDouble() * 2 - 1;
        } while (dx * dx + dy * dy + dz * dz > 1);
        return new double[] {x + dx * radius, y + dy * radius, z + dz * radius};
    }

    private NavLocation location(long at) {
        int x = keyX(at);
        int y = keyY(at);
        int z = keyZ(at);
        return new NavLocation(x + w / 2.0, y, z + w / 2.0, NavSection.key(x >> 4, y >> 4, z >> 4), -1);
    }

    // ---- space ----

    /** The anchor of a body whose feet are at {@code (x, y, z)}: its box's lowest corner block, the box centred on x and z. */
    private long anchorOf(double x, double y, double z) {
        return key(
                (int) Math.floor(x - w / 2.0 + 0.5), (int) Math.floor(y + 1.0E-4), (int) Math.floor(z - w / 2.0 + 0.5));
    }

    /**
     * Whether a body anchored at {@code at} is in a section nobody knows, neither built nor sky. {@link #free} cannot
     * say: an unknown section is as closed to it as a solid one.
     */
    private boolean unknown(long at) {
        int x = keyX(at);
        int y = keyY(at);
        int z = keyZ(at);
        for (int sy = y >> 4; sy <= (y + h - 1) >> 4; sy++) {
            for (int sz = z >> 4; sz <= (z + w - 1) >> 4; sz++) {
                for (int sx = x >> 4; sx <= (x + w - 1) >> 4; sx++) {
                    if (section(sx, sy, sz) == null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The free anchor nearest {@code at} within the extents, or {@link Long#MIN_VALUE}. */
    private long nearestFree(long at, int across, int upDown) {
        int x = keyX(at);
        int y = keyY(at);
        int z = keyZ(at);
        if (free(x, y, z)) {
            return at;
        }
        long best = Long.MIN_VALUE;
        int bestD = Integer.MAX_VALUE;
        for (int dy = -upDown; dy <= upDown; dy++) {
            for (int dz = -across; dz <= across; dz++) {
                for (int dx = -across; dx <= across; dx++) {
                    // up before down at the same distance: a place in the ground is over it, not under
                    int d = 2 * (dx * dx + dy * dy + dz * dz) + (dy < 0 ? 1 : 0);
                    if (d < bestD && free(x + dx, y + dy, z + dz)) {
                        bestD = d;
                        best = key(x + dx, y + dy, z + dz);
                    }
                }
            }
        }
        return best;
    }

    /** Whether a body anchored at block {@code (x, y, z)} is wholly in blocks it can be in. */
    boolean free(int x, int y, int z) {
        long[] mask = worn(x >> 4, y >> 4, z >> 4);
        if (mask == ALL_FREE) {
            return true;
        }
        if (mask == NONE_FREE) {
            return false;
        }
        int i = (y & 15) << 8 | (z & 15) << 4 | (x & 15);
        return (mask[i >>> 6] >>> (i & 63) & 1L) != 0L;
    }

    /**
     * Whether a step {@code d} from anchor {@code (x, y, z)} clears what it goes past: every anchor the box crosses on
     * the way — one along each axis it moves on, and each pair — free, so no corner is cut.
     */
    private boolean acrossClear(int x, int y, int z, int[] d) {
        int moving = (d[0] != 0 ? 1 : 0) + (d[1] != 0 ? 1 : 0) + (d[2] != 0 ? 1 : 0);
        if (moving < 2) {
            return true;
        }
        if (d[0] != 0 && !free(x + d[0], y, z)
                || d[1] != 0 && !free(x, y + d[1], z)
                || d[2] != 0 && !free(x, y, z + d[2])) {
            return false;
        }
        if (moving < 3) {
            return true;
        }
        return free(x + d[0], y + d[1], z) && free(x + d[0], y, z + d[2]) && free(x, y + d[1], z + d[2]);
    }

    /** Whether a body flies straight from anchor {@code a} to anchor {@code b} through nothing but free anchors. */
    private boolean clear(long a, long b) {
        double ax = keyX(a);
        double ay = keyY(a);
        double az = keyZ(a);
        double dx = keyX(b) - ax;
        double dy = keyY(b) - ay;
        double dz = keyZ(b) - az;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(length / RUN_STEP));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            if (!clearAt(ax + dx * t, ay + dy * t, az + dz * t)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a body anchored at the fractional place {@code (x, y, z)} is clear: every anchor its box overlaps free. */
    private boolean clearAt(double x, double y, double z) {
        int x0 = (int) Math.floor(x + 1.0E-6);
        int y0 = (int) Math.floor(y + 1.0E-6);
        int z0 = (int) Math.floor(z + 1.0E-6);
        int x1 = x - x0 > 1.0E-6 ? x0 + 1 : x0;
        int y1 = y - y0 > 1.0E-6 ? y0 + 1 : y0;
        int z1 = z - z0 > 1.0E-6 ? z0 + 1 : z0;
        for (int yy = y0; yy <= y1; yy++) {
            for (int zz = z0; zz <= z1; zz++) {
                for (int xx = x0; xx <= x1; xx++) {
                    if (!free(xx, yy, zz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Section {@code (sx, sy, sz)}'s anchors a whole body is free at, a bit each — worn down by the box. */
    private long[] worn(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        long[] mask = worn.get(key);
        if (mask != null) {
            return mask;
        }
        mask = wear(sx, sy, sz);
        worn.put(key, mask);
        return mask;
    }

    private long[] wear(int sx, int sy, int sz) {
        NavSection self = section(sx, sy, sz);
        if (self == null || self.volume().noneOpen(inWater)) {
            return NONE_FREE;
        }
        boolean far = w > 1 || h > 1;
        if (self.volume().allOpen(inWater) && (!far || farSidesAllOpen(sx, sy, sz))) {
            return ALL_FREE;
        }
        int width = 15 + w;
        int height = 15 + h;
        if (rows.length < width * height) {
            rows = new int[width * height];
        }
        // each row: the open blocks along x, sixteen of this section's and the rest of the next one's
        for (int ry = 0; ry < height; ry++) {
            for (int rz = 0; rz < width; rz++) {
                int low = openRow(sx, sy + (ry >> 4), sz + (rz >> 4), ry & 15, rz & 15);
                int high = w > 1 ? openRow(sx + 1, sy + (ry >> 4), sz + (rz >> 4), ry & 15, rz & 15) : 0;
                int row = low | high << 16;
                int across = row;
                for (int i = 1; i < w; i++) {
                    across &= row >>> i;
                }
                rows[ry * width + rz] = across;
            }
        }
        long[] mask = new long[64];
        for (int ry = 0; ry < 16; ry++) {
            for (int rz = 0; rz < 16; rz++) {
                int all = 0xFFFF;
                for (int j = 0; j < h && all != 0; j++) {
                    for (int k = 0; k < w && all != 0; k++) {
                        all &= rows[(ry + j) * width + rz + k];
                    }
                }
                mask[ry << 2 | rz >>> 2] |= (long) (all & 0xFFFF) << ((rz & 3) << 4);
            }
        }
        return mask;
    }

    private boolean farSidesAllOpen(int sx, int sy, int sz) {
        for (int dy = 0; dy <= (h > 1 ? 1 : 0); dy++) {
            for (int dz = 0; dz <= (w > 1 ? 1 : 0); dz++) {
                for (int dx = 0; dx <= (w > 1 ? 1 : 0); dx++) {
                    NavSection side = section(sx + dx, sy + dy, sz + dz);
                    if (side == null || !side.volume().allOpen(inWater)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private int openRow(int sx, int sy, int sz, int ly, int lz) {
        NavSection section = section(sx, sy, sz);
        return section == null ? 0 : section.volume().openRow(ly, lz, inWater);
    }

    /** Section {@code (sx, sy, sz)}, or null when not built — recorded either way. */
    @Nullable
    private NavSection section(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        NavSection section = sections.get(key);
        if (section == null && !sections.containsKey(key)) {
            section = source.section(sx, sy, sz);
            long sky = section == null ? source.sky(sx, sy, sz) : -1L;
            if (sky >= 0L) {
                // over its chunk's highest block: air, though nobody built it — gone stale when that sky rises
                section = NavSection.empty(sx, sy, sz, 0, 0, NavVolume.AIR);
                // the first version read: the column's sections share the key, and a sky risen between two of them
                // kept at the later version would leave the path up to date through the block that raised it
                long skyKey = NavSection.skyKey(sx, sz);
                if (!read.containsKey(skyKey)) {
                    read.put(skyKey, sky);
                }
            } else {
                read.put(key, section == null ? NavPath.UNBUILT : section.version());
                metUnknown |= section == null;
            }
            sections.put(key, section);
        }
        return section;
    }

    // ---- nodes ----

    private int add(long key, float cost, int from) {
        if (nodes == nodeKey.length) {
            int grown = nodes * 2;
            nodeKey = Arrays.copyOf(nodeKey, grown);
            g = Arrays.copyOf(g, grown);
            parent = Arrays.copyOf(parent, grown);
            closed = Arrays.copyOf(closed, grown);
        }
        int n = nodes++;
        nodeKey[n] = key;
        g[n] = cost;
        parent[n] = from;
        closed[n] = false;
        index.put(key, n);
        return n;
    }

    private void push(int n, float f) {
        if (heapSize == heap.length) {
            heap = Arrays.copyOf(heap, heapSize * 2);
            heapF = Arrays.copyOf(heapF, heapSize * 2);
        }
        int i = heapSize++;
        while (i > 0) {
            int up = (i - 1) >>> 1;
            if (heapF[up] <= f) {
                break;
            }
            heap[i] = heap[up];
            heapF[i] = heapF[up];
            i = up;
        }
        heap[i] = n;
        heapF[i] = f;
    }

    private int pop() {
        int top = heap[0];
        int last = heap[--heapSize];
        float lastF = heapF[heapSize];
        int i = 0;
        while (true) {
            int child = 2 * i + 1;
            if (child >= heapSize) {
                break;
            }
            if (child + 1 < heapSize && heapF[child + 1] < heapF[child]) {
                child++;
            }
            if (heapF[child] >= lastF) {
                break;
            }
            heap[i] = heap[child];
            heapF[i] = heapF[child];
            i = child;
        }
        heap[i] = last;
        heapF[i] = lastF;
        return top;
    }

    /** The 3D octile distance between two anchors, blocks: never more than the way between them. */
    private static double heuristic(long a, long b) {
        int dx = Math.abs(keyX(a) - keyX(b));
        int dy = Math.abs(keyY(a) - keyY(b));
        int dz = Math.abs(keyZ(a) - keyZ(b));
        int small = Math.min(dx, Math.min(dy, dz));
        int large = Math.max(dx, Math.max(dy, dz));
        int middle = dx + dy + dz - small - large;
        return small * Math.sqrt(3) + (middle - small) * Math.sqrt(2) + (large - middle);
    }

    // ---- packing ----

    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    static int keyX(long key) {
        return (int) (key >> 38);
    }

    static int keyZ(long key) {
        return (int) (key << 26 >> 38);
    }

    static int keyY(long key) {
        return (int) (key << 52 >> 52);
    }

    private static int[][] ways() {
        int[][] ways = new int[26][];
        int n = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        ways[n++] = new int[] {dx, dy, dz};
                    }
                }
            }
        }
        return ways;
    }

    private static long[] filled(long value) {
        long[] mask = new long[64];
        Arrays.fill(mask, value);
        return mask;
    }
}
