package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.random.RandomGenerator;

/**
 * <b>Finds a way through the air</b> for a body that flies (doc 59 §5.2) — what {@link NavPathfinder} is on the ground,
 * read from the sections' {@link NavVolume}s.
 *
 * <p>A body is a box {@code w × h × w} blocks ({@link NavAgent#footprint}, its height rounded up), placed by the block
 * at its lowest corner — its <i>anchor</i>. Each section's blocks a body can be in are worn down by the box (x and z by
 * {@code w − 1}, y by {@code h − 1}, reading the sections on the far sides), so that an anchor free of the worn mask is a
 * whole body free — and the search is of a point. A body between two anchors overlaps both: a straight run is free
 * when every anchor its box overlaps on the way is ({@link #clear}).
 *
 * <p>The search: a straight run first, which in open air nearly always is all there is; else A* over anchors, 26 ways
 * round, never across a corner it does not clear; then the path cut down to the points it cannot see past. Every
 * section read is recorded, so the path is found again once one changes; one not built is no space at all, and once
 * built is a change.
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

    public NavVolumeSearch() {
        index.defaultReturnValue(-1);
    }

    private void begin(NavSectionSource source, NavAgent agent) {
        this.source = source;
        this.w = Math.min(MAX_SIDE, Math.max(1, agent.footprint()));
        this.h = Math.min(MAX_SIDE, Math.max(1, (agent.height16() + 15) / 16));
        this.inWater = false;
        worn.clear();
        sections.clear();
        read.clear();
        metUnknown = false;
        nodes = 0;
        index.clear();
        heapSize = 0;
    }

    private void end() {
        source = null;
        worn.clear();
        sections.clear();
    }

    // ---- the search ----

    /** <b>A way from the query's start to its goal</b>, or as near as it gets — {@link NavPathfinder#find}'s answer. */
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
        long goal = nearestFree(goalAt, PROJECT_ACROSS, PROJECT_UP_DOWN);
        if (goal == Long.MIN_VALUE) {
            if (query.requireNavigableEndLocation() && !metUnknown) {
                return NavPathfinder.Result.of(NavPathfinder.Status.NO_END, false);
            }
            goal = goalAt;
        }
        if (start == goal || clear(start, goal)) {
            return done(wantPath ? path(new long[]{start, goal}, perBlock, false, 0) : null,
                    NavPathfinder.Status.SUCCESS);
        }
        int budget = Math.max(1, query.filter().maxSearchNodes());
        float costLimit = query.costLimit();
        double acceptRadius = query.acceptRadius();
        int s = add(start, 0f, -1);
        push(s, (float) (heuristic(start, goal) * perBlock));
        int best = s;
        double bestH = heuristic(start, goal);
        int expanded = 0;
        int reached = -1;
        while (heapSize > 0) {
            int n = pop();
            if (closed[n]) {
                continue;
            }
            closed[n] = true;
            long at = nodeKey[n];
            if (at == goal || near(at, query, acceptRadius)) {
                reached = n;
                break;
            }
            if (++expanded > budget) {
                break;
            }
            double toGoal = heuristic(at, goal);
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
                push(t, (float) (cost + heuristic(key, goal) * perBlock));
            }
        }
        if (reached >= 0) {
            return done(wantPath ? path(trail(reached), perBlock, false, expanded) : null,
                    NavPathfinder.Status.SUCCESS);
        }
        if (!query.allowPartialPaths() || !wantPath) {
            return done(null, NavPathfinder.Status.FAIL);
        }
        return done(path(trail(best), perBlock, true, expanded), NavPathfinder.Status.PARTIAL);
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

    private static double speedOf(NavAgent agent) {
        float speed = agent.flySpeed() > 0f ? agent.flySpeed() : agent.walkSpeed();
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
            int to = trail.length - 1;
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
            kinds[i] = i == 0 ? NavPath.START : NavPath.FLY;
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
        return new NavPath(points, kinds, costs, partial, false, explored, keys, versions);
    }

    // ---- other questions ----

    /**
     * <b>Where a body would be nearest {@code (x, y, z)}</b>, within the extents — {@link NavPathfinder#projectPoint}
     * for a body that flies: a place in the air, not on the ground. No ground cell: {@link NavLocation#cell} is −1.
     */
    @Nullable
    public NavLocation project(NavSectionSource source, NavAgent agent, double x, double y, double z,
                               double extentXZ, double extentY) {
        try {
            begin(source, agent);
            long at = nearestFree(anchorOf(x, y, z), (int) Math.ceil(extentXZ), (int) Math.ceil(extentY));
            return at == Long.MIN_VALUE ? null : location(at);
        } finally {
            end();
        }
    }

    /** A straight flight from {@code from} toward {@code to}: whether it is stopped, and where the body gets to. */
    public NavPathSmoother.Raycast raycast(NavSectionSource source, NavAgent agent, double fromX, double fromY,
                                           double fromZ, double toX, double toY, double toZ) {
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
     * <b>A random place within {@code radius} a body can fly to</b> — {@link NavPathfinder#randomReachable}: tried a few
     * times, each a place in the air and a way to it.
     */
    @Nullable
    public NavLocation randomReachable(NavSectionSource source, NavAgent agent, NavQueryFilter filter, double x,
                                       double y, double z, double radius, RandomGenerator random) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double[] p = randomIn(random, x, y, z, radius);
            NavLocation at = project(source, agent, p[0], p[1], p[2], 1, 1);
            if (at == null) {
                continue;
            }
            NavPathQuery query = NavPathQuery.of(agent, x, y, z, at.x(), at.y(), at.z()).withFilter(filter)
                    .withAllowPartialPaths(false);
            if (test(source, query)) {
                return at;
            }
        }
        return null;
    }

    /** A random place within {@code radius} a body can be in — {@link NavPathfinder#randomNavigable}. */
    @Nullable
    public NavLocation randomNavigable(NavSectionSource source, NavAgent agent, double x, double y, double z,
                                       double radius, RandomGenerator random) {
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
        return new double[]{x + dx * radius, y + dy * radius, z + dz * radius};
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
        return key((int) Math.floor(x - w / 2.0 + 0.5), (int) Math.floor(y + 1.0E-4), (int) Math.floor(z - w / 2.0 + 0.5));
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
        if (d[0] != 0 && !free(x + d[0], y, z) || d[1] != 0 && !free(x, y + d[1], z)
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
                read.put(NavSection.skyKey(sx, sz), sky);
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
                        ways[n++] = new int[]{dx, dy, dz};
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
