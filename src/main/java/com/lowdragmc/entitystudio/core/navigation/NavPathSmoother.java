package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Arrays;

/**
 * Straightens a path, and says whether a body walks straight from one place to another — Unreal's string pulling and
 * {@code NavigationRaycast}, for a voxel world (doc 50 §5.2 拉直).
 *
 * <p>Pure, like the search: it reads cells through a {@link NavSectionSource}. One instance per thread; it lets go of
 * what it read when a question is answered.
 *
 * <p>The straight line: the body's centre moves along it in quarter blocks, and the box it sweeps from one sample to
 * the next — its real width, not its footprint — may lie over several columns (checking each sample's own square let a
 * wall's corner slip between two of them). Walking, every one of them must hold a cell the body can be on: a floor
 * within a step of where the body stands, nothing to hold on to, no doorway, water it walks in or none, room for the
 * body at the highest of their floors. Where it then stands is the highest floor under its own square at the sample,
 * not under the box it swept, which may still reach back over a bump it has walked off (a line broke at every carpet,
 * and, measured from a slab already behind it, took a full block as a step). Swimming, every one must be water it
 * swims in, at the same level.
 *
 * <p>Straightening: from each kept point, the farthest point of the walking (or swimming) run after it that is reached
 * in a straight line costing no more than the stretch of path it replaces (comparing only the ground's kind let a line
 * cross a cobweb the search went round, or wade a pond because the start was by water). The line's cost is its length
 * at the body's pace times, sample by sample, the worst of the ground it lies over — its multiplier, the slowing of
 * whatever holds the body back — plus the entering cost each time that ground changes. Found by halving the run, which
 * takes it as given that a point reached straight has the ones before it reached too; where that is not so, the point
 * kept is one the line does reach. A jump, a drop, a climb, a door or a link keeps both its ends: the follower does
 * those as what they are, not as a line.
 */
public final class NavPathSmoother {

    /** How far apart the straight line is checked, in blocks. */
    private static final double SAMPLE = 0.25;

    private static final int NONE = Integer.MIN_VALUE;
    /** A section asked for and not known. */
    private static final NavSection UNKNOWN = NavSection.empty(0, 0, 0, -1, -1);

    private NavSectionSource source;
    private NavAgent agent;
    private NavQueryFilter filter;
    private float walkTicks;
    private float swimTicks;
    private final Long2ObjectOpenHashMap<NavSection> sections = new Long2ObjectOpenHashMap<>();
    /** Every section a line read a cell from — what a path straightened through them depends on too. */
    private final LongLinkedOpenHashSet read = new LongLinkedOpenHashSet();

    // where the last line got to — the centre, on the floor — and what it cost
    private double reachedX;
    private double reachedY;
    private double reachedZ;
    private float lineCost;
    /** The lowest and highest floors the last line stood on, in sixteenths. */
    private int lowestFloor;

    private int highestFloor;

    // the cells under one swept box: their floors and headroom, row by row from its first column — and for a wide body
    // the cells themselves, and where each is
    private int[] coverFloor = new int[9];
    private int[] coverHeadroom = new int[9];
    private long[] coverCell = new long[9];
    private NavSection[] coverSection = new NavSection[9];
    private int[] coverIndex = new int[9];
    private int coverX0;
    private int coverZ0;
    private int coverWidth;
    // the ground the line lies over now, whether it walks the bottom there, and what a block of it costs as a multiple
    // of the body's pace
    private int lastArea;
    private boolean lastUnder;
    private float lastFactor;
    /** Per area number, this straightening: its cost, negative where this agent never goes. */
    private final float[] areaCost = new float[NavAreas.MAX];

    private final float[] areaEntering = new float[NavAreas.MAX];
    private static final int SWIM_AREA = NavAreas.SWIM.index();
    private static final int UNDERWATER_AREA = NavAreas.UNDERWATER.index();

    private void begin(NavSectionSource source, NavAgent agent, NavQueryFilter filter) {
        this.source = source;
        this.agent = agent;
        this.filter = filter;
        this.walkTicks = 20f / Math.max(0.01f, agent.walkSpeed());
        this.swimTicks = 20f / Math.max(0.01f, agent.swimSpeed());
        // as the search worked it out: what this agent cannot do, and what the filter keeps it off (doc 50 §5.10)
        int count = NavAreas.count();
        for (int i = 0; i < NavAreas.MAX; i++) {
            areaCost[i] = i < count ? filter.costFor(agent, i) : -1f;
            areaEntering[i] = i < count ? filter.entering(i) : 0f;
        }
        sections.clear();
        read.clear();
        int cover = (agent.footprint() + 2) * (agent.footprint() + 2);
        if (coverFloor.length < cover) {
            coverFloor = new int[cover];
            coverHeadroom = new int[cover];
            coverCell = new long[cover];
            coverSection = new NavSection[cover];
            coverIndex = new int[cover];
        }
    }

    /** Lets go of what the question read — the source holds a level. */
    private void finish() {
        sections.clear();
        Arrays.fill(coverSection, null);
        lastSection = null;
        source = null;
        agent = null;
        filter = null;
    }

    // ---- straightening ----

    /** {@code path}, straightened; the same path when nothing could be. */
    public NavPath smooth(NavSectionSource source, NavAgent agent, NavQueryFilter filter, NavPath path) {
        int n = path.size();
        if (n <= 2) {
            return path;
        }
        try {
            begin(source, agent, filter);
            DoubleArrayList points = new DoubleArrayList(n * 3);
            ByteArrayList kinds = new ByteArrayList(n);
            FloatArrayList costs = new FloatArrayList(n);
            links.clear();
            float carried = 0f;
            add(points, kinds, costs, path, 0, 0f);
            int anchor = 0;
            while (anchor < n - 1) {
                byte kind = path.kind(anchor + 1);
                if (kind != NavPath.WALK && kind != NavPath.SWIM) {
                    anchor++;
                    carried += path.costAt(anchor) - path.costAt(anchor - 1);
                    add(points, kinds, costs, path, anchor, carried);
                    continue;
                }
                // the run of this kind ahead, and the farthest point of it reached in a straight line: halving,
                // not trying each in turn — each try walks the whole line from the anchor
                int end = anchor + 1;
                while (end + 1 < n && path.kind(end + 1) == kind) {
                    end++;
                }
                int best = anchor + 1;
                float bestCost = path.costAt(best) - path.costAt(anchor);
                int high = end;
                while (best < high) {
                    int mid = (best + high + 1) >>> 1;
                    if (straight(path, anchor, mid, kind)) {
                        best = mid;
                        bestCost = lineCost;
                    } else {
                        high = mid - 1;
                    }
                }
                carried += bestCost;
                add(points, kinds, costs, path, best, carried);
                anchor = best;
            }
            if (kinds.size() == n) {
                return path;
            }
            long[] keys = dependencies(path);
            return new NavPath(
                    points.toDoubleArray(),
                    kinds.toByteArray(),
                    costs.toFloatArray(),
                    path.isPartial(),
                    path.isFrontier(),
                    path.explored(),
                    keys,
                    versions(path, keys),
                    path.count(NavPath.LINK) > 0 ? links.toIntArray() : null);
        } finally {
            finish();
        }
    }

    /** Per point kept, the link it is reached across ({@link NavPath#link}) — never straightened past. */
    private final IntArrayList links = new IntArrayList();

    /**
     * Whether the body goes straight from point {@code from} to point {@code to} of {@code path}, arriving on
     * its floor, costing no more than the path does between them. The line's cost is left in {@link #lineCost}.
     */
    private boolean straight(NavPath path, int from, int to, byte kind) {
        boolean swim = kind == NavPath.SWIM;
        if (!line(path.x(from), path.y(from), path.z(from), path.x(to), path.z(to), swim)
                || Math.abs(reachedY - path.y(to)) > 1.0E-6) {
            return false;
        }
        // a body walking it stays on it as path following has it: not a block down into a dip between level ends,
        // nor up over a rise (doc 50 §5.7 — a line over a dip had the body off its path half way along)
        double low = Math.min(path.y(from), path.y(to));
        double high = Math.max(path.y(from), path.y(to));
        if (lowestFloor / 16.0 < low - NavPath.BELOW_SEGMENT + 1.0 / 16.0
                || highestFloor / 16.0 > high + NavPath.ABOVE_SEGMENT - 1.0 / 16.0) {
            return false;
        }
        if (swim && path.kind(from) != NavPath.SWIM) {
            // going into the water is still a change of move, as it was on the path
            lineCost += areaEntering[SWIM_AREA];
        }
        return lineCost <= path.costAt(to) - path.costAt(from) + 1.0E-3f;
    }

    private void add(
            DoubleArrayList points, ByteArrayList kinds, FloatArrayList costs, NavPath path, int i, float cost) {
        points.add(path.x(i));
        points.add(path.y(i));
        points.add(path.z(i));
        kinds.add(path.kind(i));
        costs.add(cost);
        links.add(path.link(i));
    }

    private long[] dependencies(NavPath path) {
        LongLinkedOpenHashSet all = new LongLinkedOpenHashSet(path.sections());
        all.addAll(read);
        return all.toLongArray();
    }

    private long[] versions(NavPath path, long[] keys) {
        long[] raw = path.sections();
        long[] rawVersions = path.versions();
        long[] versions = new long[keys.length];
        for (int k = 0; k < keys.length; k++) {
            if (k < raw.length) {
                // the raw sections come first, in order
                versions[k] = rawVersions[k];
                continue;
            }
            NavSection section = sections.get(keys[k]);
            versions[k] = section == null || section == UNKNOWN ? NavPath.UNBUILT : section.version();
        }
        return versions;
    }

    // ---- the straight walk ----

    /** What a raycast found: whether something stopped the walk, and where the body got to. */
    public record Raycast(boolean hit, double x, double y, double z) {}

    /**
     * Walks the body straight from where it stands towards ({@code bx}, {@code bz}) — Unreal's
     * {@code NavigationRaycast}. ({@code ax}, {@code ay}, {@code az}) is where the body stands: its centre, its feet on
     * a floor ({@code ay} the floor's height, as {@link NavPathfinder#projectPoint} finds it). A body that does not fit
     * where it stands is stopped there. Ground the filter excludes stops it, and so does anything the straight walk
     * does not cross: a ladder, deep water, a doorway, a stair's rise (more than a step). Unreal's ray crosses doorways
     * and stairs, which its navmesh smooths into slopes; ours stops.
     */
    public Raycast raycast(
            NavSectionSource source,
            NavAgent agent,
            NavQueryFilter filter,
            double ax,
            double ay,
            double az,
            double bx,
            double bz) {
        try {
            begin(source, agent, filter);
            int floor = (int) Math.round(ay * 16);
            double half = agent.width16() / 32.0 - 1.0E-3;
            if (stand(ax - half, ax + half, az - half, az + half, floor, false) == NONE) {
                return new Raycast(true, ax, ay, az);
            }
            boolean through = line(ax, ay, az, bx, bz, false);
            return new Raycast(!through, reachedX, reachedY, reachedZ);
        } finally {
            finish();
        }
    }

    /**
     * The body's centre from ({@code ax}, {@code ay}, {@code az}) straight towards ({@code bx}, {@code bz}),
     * step by step; true when it gets there. Where it got to is left in {@link #reachedX} and the rest, what it
     * cost in {@link #lineCost}.
     */
    private boolean line(double ax, double ay, double az, double bx, double bz, boolean swim) {
        double dx = bx - ax;
        double dz = bz - az;
        double length = Math.sqrt(dx * dx + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(length / SAMPLE));
        double stepLength = length / steps;
        double half = agent.width16() / 32.0 - 1.0E-3;
        int floor = (int) Math.round(ay * 16);
        float perBlock = swim ? swimTicks * Math.max(0f, areaCost[SWIM_AREA]) : walkTicks;
        reachedX = ax;
        reachedY = ay;
        reachedZ = az;
        lineCost = 0f;
        lastArea = -1;
        lastUnder = false;
        lowestFloor = floor;
        highestFloor = floor;
        double px = ax;
        double pz = az;
        for (int s = 1; s <= steps; s++) {
            double t = (double) s / steps;
            double x = ax + dx * t;
            double z = az + dz * t;
            // the box swept from the last sample to this one
            if (stand(
                            Math.min(px, x) - half,
                            Math.max(px, x) + half,
                            Math.min(pz, z) - half,
                            Math.max(pz, z) + half,
                            floor,
                            swim)
                    == NONE) {
                return false;
            }
            // the body stands on what is under it here — not on what it swept over on its way, which may be a
            // bump it has already walked off. More than a step under where it stood: past the end of a ledge a wide
            // body hung over the edge of, it falls — no walk
            int under = floorUnder(x, z, half);
            if (under < floor - agent.step16()) {
                return false;
            }
            lineCost += (float) (stepLength * perBlock) * lastFactor;
            floor = under;
            lowestFloor = Math.min(lowestFloor, floor);
            highestFloor = Math.max(highestFloor, floor);
            px = x;
            pz = z;
            reachedX = x;
            reachedY = floor / 16.0;
            reachedZ = z;
        }
        return true;
    }

    /**
     * The floor a body over the box [{@code x0}, {@code x1}] × [{@code z0}, {@code z1}] stands on, coming from
     * {@code floor} — or {@link #NONE} when it does not fit there. What a block of the worst ground under it
     * costs, as a multiple of the body's pace, is left in {@link #lastFactor}; entering costs are added to
     * {@link #lineCost} as that ground changes.
     */
    private int stand(double x0, double x1, double z0, double z1, int floor, boolean swim) {
        if (!swim && agent.footprint() > 1) {
            return standWide(x0, x1, z0, z1, floor);
        }
        int cx0 = (int) Math.floor(x0);
        int cx1 = (int) Math.floor(x1);
        int cz0 = (int) Math.floor(z0);
        int cz1 = (int) Math.floor(z1);
        int count = (cx1 - cx0 + 1) * (cz1 - cz0 + 1);
        if (coverFloor.length < count) {
            coverFloor = Arrays.copyOf(coverFloor, count);
            coverHeadroom = Arrays.copyOf(coverHeadroom, count);
        }
        coverX0 = cx0;
        coverZ0 = cz0;
        coverWidth = cx1 - cx0 + 1;
        int step = agent.step16();
        int top = NONE;
        int worst = -1;
        float worstFactor = 0f;
        boolean under = false;
        int n = 0;
        for (int cz = cz0; cz <= cz1; cz++) {
            for (int cx = cx0; cx <= cx1; cx++) {
                long cell = swim ? swimCell(cx, cz, floor) : highest(cx, cz, floor + step, floor - step);
                if (cell == 0L || !crossable(cell, swim)) {
                    return NONE;
                }
                int area = NavPathfinder.areaFor(lastSection, lastIndex, agent.height16(), this.areaCost);
                // walking the bottom, as the search has it (NavPathfinder#situations): the bottom's area unless the
                // ground is dearer — a walk line crosses only water the body does not swim
                boolean bottom = !swim && NavPathfinder.waterState(cell, agent) != NavPathfinder.DRY;
                float areaCost = this.areaCost[bottom ? over(area, UNDERWATER_AREA) : area];
                if (areaCost < 0f) {
                    return NONE;
                }
                under |= bottom;
                int slow = NavPathfinder.slowFor(lastSection, lastIndex, agent.height16());
                float factor = areaCost / Math.max(0.05f, 1f - slow / 64f);
                if (factor > worstFactor) {
                    worstFactor = factor;
                    worst = area;
                }
                coverFloor[n] = lastFloor;
                coverHeadroom[n] = NavCell.headroom(cell);
                n++;
                top = Math.max(top, lastFloor);
            }
        }
        int height = agent.height16();
        for (int i = 0; i < n; i++) {
            if (coverHeadroom[i] < top - coverFloor[i] + height) {
                return NONE;
            }
        }
        entered(worst, under, worstFactor);
        return top;
    }

    /**
     * {@link #stand} for a body wider than a block, as the search has one stand ({@code NavPathfinder.Footprint}): on
     * the highest floor under the box, the columns within a step of it its footing, the lower ones hung over — room
     * over them, nothing hanging into the body, no deeper than it drops. What holds it up is a floor or the top of
     * water it swims, never a rung. The highest within a step of {@code floor}, or {@link #NONE}: a line steps, it does
     * not rise or drop further.
     */
    private int standWide(double x0, double x1, double z0, double z1, int floor) {
        int cx0 = (int) Math.floor(x0);
        int cx1 = (int) Math.floor(x1);
        int cz0 = (int) Math.floor(z0);
        int cz1 = (int) Math.floor(z1);
        int count = (cx1 - cx0 + 1) * (cz1 - cz0 + 1);
        if (coverFloor.length < count) {
            coverFloor = Arrays.copyOf(coverFloor, count);
            coverHeadroom = Arrays.copyOf(coverHeadroom, count);
            coverCell = Arrays.copyOf(coverCell, count);
            coverSection = Arrays.copyOf(coverSection, count);
            coverIndex = Arrays.copyOf(coverIndex, count);
        }
        coverX0 = cx0;
        coverZ0 = cz0;
        coverWidth = cx1 - cx0 + 1;
        int step = agent.step16();
        int hang = Math.max(agent.drop16(), step);
        int top = NONE;
        int n = 0;
        for (int cz = cz0; cz <= cz1; cz++) {
            for (int cx = cx0; cx <= cx1; cx++) {
                long cell = holding(cx, cz, floor + step, floor - hang);
                if (cell == 0L) {
                    return NONE;
                }
                coverCell[n] = cell;
                coverFloor[n] = lastFloor;
                coverHeadroom[n] = NavCell.headroom(cell);
                coverSection[n] = lastSection;
                coverIndex[n] = lastIndex;
                top = Math.max(top, lastFloor);
                n++;
            }
        }
        if (top < floor - step) {
            return NONE;
        }
        int height = agent.height16();
        int worst = -1;
        float worstFactor = -1f;
        boolean under = false;
        for (int i = 0; i < n; i++) {
            long cell = coverCell[i];
            int below = top - coverFloor[i];
            if (below > hang || coverHeadroom[i] < below + height) {
                return NONE;
            }
            int area;
            int slow;
            boolean bottom = false;
            if (below > step) {
                // hung over: only what hangs up in the body
                if (NavCell.has(cell, NavCell.DOOR)
                        || NavCell.has(cell, NavCell.GATE) && !NavCell.has(cell, NavCell.OPEN)) {
                    return NONE;
                }
                area = NavPathfinder.hazardArea(coverSection[i], coverIndex[i], below, below + height, this.areaCost);
                if (area < 0) {
                    continue;
                }
                slow = NavPathfinder.hazardSlow(coverSection[i], coverIndex[i], below, below + height);
            } else {
                if (!crossable(cell, false)) {
                    return NONE;
                }
                area = NavPathfinder.areaFor(coverSection[i], coverIndex[i], below + height, this.areaCost);
                bottom = NavPathfinder.waterState(cell, agent) != NavPathfinder.DRY;
                slow = NavPathfinder.slowFor(coverSection[i], coverIndex[i], below + height);
            }
            float areaCost = this.areaCost[bottom ? over(area, UNDERWATER_AREA) : area];
            if (areaCost < 0f) {
                return NONE;
            }
            under |= bottom;
            float factor = areaCost / Math.max(0.05f, 1f - slow / 64f);
            if (factor > worstFactor) {
                worstFactor = factor;
                worst = area;
            }
        }
        entered(worst, under, worstFactor);
        return top;
    }

    /**
     * What stepping onto the ground under the box costs on top, as the search charges it — the ground's entering when it
     * changes, the bottom's going under — and that ground, for the next.
     */
    private void entered(int worst, boolean under, float worstFactor) {
        if (lastArea >= 0) {
            if (worst != lastArea) {
                lineCost += areaEntering[worst];
            }
            if (under && !lastUnder) {
                lineCost += areaEntering[UNDERWATER_AREA];
            }
        }
        lastArea = worst;
        lastUnder = under;
        lastFactor = worstFactor;
    }

    /**
     * The floor under the body's square centred at ({@code x}, {@code z}) — the highest of its columns' — read
     * from what {@link #stand} last covered, a box the square lies in.
     */
    private int floorUnder(double x, double z, double half) {
        int floor = NONE;
        for (int cz = (int) Math.floor(z - half); cz <= (int) Math.floor(z + half); cz++) {
            for (int cx = (int) Math.floor(x - half); cx <= (int) Math.floor(x + half); cx++) {
                floor = Math.max(floor, coverFloor[(cz - coverZ0) * coverWidth + (cx - coverX0)]);
            }
        }
        return floor;
    }

    /** The search's {@code NavPathfinder#over}: the situation, unless the ground is dearer, or the one never gone onto. */
    private int over(int area, int situation) {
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

    /** Ground a straight line may cross, walking or swimming. */
    private boolean crossable(long cell, boolean swim) {
        if (swim) {
            return NavPathfinder.waterState(cell, agent) == NavPathfinder.SURFACE
                    && agent.can(NavCapabilities.SWIM)
                    && areaCost[SWIM_AREA] >= 0f;
        }
        if (NavCell.has(cell, NavCell.NO_FLOOR | NavCell.CLIMB | NavCell.SCAFFOLD | NavCell.DOOR)
                || NavCell.has(cell, NavCell.GATE) && !NavCell.has(cell, NavCell.OPEN)) {
            return false;
        }
        // walked, not swum, as the search has it (what the body does is its own; whether it may, the bottom's cost)
        return switch (NavPathfinder.waterState(cell, agent)) {
            case NavPathfinder.SURFACE ->
                !agent.can(NavCapabilities.SWIM) && agent.can(NavCapabilities.WALK_UNDERWATER);
            case NavPathfinder.SUBMERGED -> agent.can(NavCapabilities.WALK_UNDERWATER);
            default -> true;
        };
    }

    // ---- cells ----

    /** The floor of the cell {@link #highest} or {@link #swimCell} last found, and where the cell is. */
    private int lastFloor;

    private NavSection lastSection;
    private int lastIndex;

    private NavSection section(int sx, int sy, int sz) {
        long key = NavSection.key(sx, sy, sz);
        NavSection section = sections.get(key);
        if (section == null) {
            section = source.section(sx, sy, sz);
            if (section == null) {
                section = UNKNOWN;
            }
            sections.put(key, section);
        }
        return section;
    }

    /** The highest cell in column ({@code cx}, {@code cz}) with its floor in [{@code bottom}, {@code top}], or 0. */
    private long highest(int cx, int cz, int top, int bottom) {
        return highest(cx, cz, top, bottom, false);
    }

    /**
     * {@link #highest} of the cells that hold a wide body up, as the search has them ({@code NavPathfinder#holding}): a
     * floor, or the top of water it swims — not a rung, nor water it sinks through.
     */
    private long holding(int cx, int cz, int top, int bottom) {
        return highest(cx, cz, top, bottom, true);
    }

    private long highest(int cx, int cz, int top, int bottom, boolean holding) {
        int lx = cx & 15;
        int lz = cz & 15;
        boolean swims = agent.can(NavCapabilities.SWIM);
        for (int sy = top >> 8; sy >= bottom >> 8; sy--) {
            NavSection section = section(cx >> 4, sy, cz >> 4);
            if (section == UNKNOWN) {
                return 0L;
            }
            int start = section.columnStart(lx, lz);
            for (int i = section.columnEnd(lx, lz) - 1; i >= start; i--) {
                long cell = section.cell(i);
                int floor = ((sy << 4) + NavCell.y(cell)) * 16 + NavCell.floor(cell);
                if (floor > top) {
                    continue;
                }
                if (floor < bottom) {
                    return 0L;
                }
                if (holding && NavCell.has(cell, NavCell.NO_FLOOR) && !(swims && NavCell.has(cell, NavCell.SWIM))) {
                    continue;
                }
                read.add(section.key());
                lastFloor = floor;
                lastSection = section;
                lastIndex = i;
                return cell;
            }
        }
        return 0L;
    }

    /** The cell this body swims in, in column ({@code cx}, {@code cz}), level with {@code floor} — or 0. */
    private long swimCell(int cx, int cz, int floor) {
        long cell = highest(cx, cz, floor, floor);
        return cell != 0L && NavPathfinder.waterState(cell, agent) == NavPathfinder.SURFACE ? cell : 0L;
    }
}
