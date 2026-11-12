package com.lowdragmc.entitystudio.core.navigation;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The links a level has, as searches read them</b> (doc 60 §3.2): every way each one goes, a step of its own — a link
 * both ways is two — indexed by the sections each end may land in, and by the coarsest cells of the region graph over
 * them. Immutable, made again whole when a link changes; searches on any thread read the one they began with.
 */
public final class NavLinkSet {

    public static final NavLinkSet EMPTY = new Builder().build(0L);
    private static final int[] NONE = new int[0];

    /** The sections an end is landed against: null where nobody knows. */
    @FunctionalInterface
    public interface Sections {
        @Nullable
        NavSection section(int sx, int sy, int sz);
    }

    /** Where an end lands ({@link #landFrom}, {@link #landTo}). */
    public static final class Landing {
        @Nullable
        public NavSection section;
        /** The cell's index in {@link #section}; −1 for none. */
        public int index = -1;
        /** Some of the ground it looks at is not known: where it lands is not known either. */
        public boolean unknown;
    }

    private final long version;
    private final int count;
    private final int[] ids;
    /** Per step, six: the end it leaves from, x y z, and the end it comes to. */
    private final double[] ends;
    /** Per step, six: the end it leaves from's radius, up and down, and the end it comes to's. */
    private final float[] windows;

    private final int[] areas;
    private final boolean[] cheapest;
    private final NavLinkCustom[] customs;
    /** Per step, twelve: the sections each end may land in, x y z low and high, the end it leaves and the one it comes to. */
    private final int[] reach;

    private final Long2ObjectOpenHashMap<int[]> fromSections;
    private final Long2ObjectOpenHashMap<int[]> toSections;
    private final Long2ObjectOpenHashMap<int[]> fromTops;
    private final Long2ObjectOpenHashMap<int[]> toTops;

    private NavLinkSet(Builder builder, long version) {
        this.version = version;
        this.count = builder.count;
        this.ids = Arrays.copyOf(builder.ids, count);
        this.ends = Arrays.copyOf(builder.ends, count * 6);
        this.windows = Arrays.copyOf(builder.windows, count * 6);
        this.areas = Arrays.copyOf(builder.areas, count);
        this.cheapest = Arrays.copyOf(builder.cheapest, count);
        this.customs = Arrays.copyOf(builder.customs, count);
        this.reach = new int[count * 12];
        fromSections = new Long2ObjectOpenHashMap<>();
        toSections = new Long2ObjectOpenHashMap<>();
        fromTops = new Long2ObjectOpenHashMap<>();
        toTops = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<IntArrayList> fs = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<IntArrayList> ts = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<IntArrayList> ft = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<IntArrayList> tt = new Long2ObjectOpenHashMap<>();
        for (int e = 0; e < count; e++) {
            index(e, 0, fs, ft);
            index(e, 3, ts, tt);
        }
        fs.forEach((key, list) -> fromSections.put((long) key, list.toIntArray()));
        ts.forEach((key, list) -> toSections.put((long) key, list.toIntArray()));
        ft.forEach((key, list) -> fromTops.put((long) key, list.toIntArray()));
        tt.forEach((key, list) -> toTops.put((long) key, list.toIntArray()));
    }

    /** Step {@code e} under every section its end at {@code at} (0 the one it leaves, 3 the one it comes to) may land in. */
    private void index(
            int e, int at, Long2ObjectOpenHashMap<IntArrayList> sections, Long2ObjectOpenHashMap<IntArrayList> tops) {
        double x = ends[e * 6 + at];
        double y = ends[e * 6 + at + 1];
        double z = ends[e * 6 + at + 2];
        float radius = windows[e * 6 + at];
        int sx0 = (int) Math.floor(x - radius) >> 4;
        int sx1 = (int) Math.floor(x + radius) >> 4;
        int sz0 = (int) Math.floor(z - radius) >> 4;
        int sz1 = (int) Math.floor(z + radius) >> 4;
        int sy0 = (int) Math.floor(y - windows[e * 6 + at + 2]) >> 4;
        int sy1 = (int) Math.floor(y + windows[e * 6 + at + 1]) >> 4;
        int r = e * 12 + at * 2;
        reach[r] = sx0;
        reach[r + 1] = sx1;
        reach[r + 2] = sy0;
        reach[r + 3] = sy1;
        reach[r + 4] = sz0;
        reach[r + 5] = sz1;
        int shift = NavRegionHierarchy.TOP - 1;
        for (int sy = sy0; sy <= sy1; sy++) {
            for (int sz = sz0; sz <= sz1; sz++) {
                for (int sx = sx0; sx <= sx1; sx++) {
                    add(sections, NavSection.key(sx, sy, sz), e);
                    add(tops, NavSection.key(sx >> shift, sy >> shift, sz >> shift), e);
                }
            }
        }
    }

    private static void add(Long2ObjectOpenHashMap<IntArrayList> map, long key, int e) {
        IntArrayList list = map.computeIfAbsent(key, any -> new IntArrayList());
        if (list.isEmpty() || list.getInt(list.size() - 1) != e) {
            list.add(e);
        }
    }

    /** What the registry's clock said when it was made: a later set has a larger one. */
    public long version() {
        return version;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    /** How many steps it has — a link both ways is two. */
    public int size() {
        return count;
    }

    /** The registry's number for the link step {@code e} is a way of. */
    public int id(int e) {
        return ids[e];
    }

    public double fromX(int e) {
        return ends[e * 6];
    }

    public double fromY(int e) {
        return ends[e * 6 + 1];
    }

    public double fromZ(int e) {
        return ends[e * 6 + 2];
    }

    public double toX(int e) {
        return ends[e * 6 + 3];
    }

    public double toY(int e) {
        return ends[e * 6 + 4];
    }

    public double toZ(int e) {
        return ends[e * 6 + 5];
    }

    public int area(int e) {
        return areas[e];
    }

    @Nullable
    public NavLinkCustom custom(int e) {
        return customs[e];
    }

    /** The steps whose end they leave from may land in the section of {@code key}. */
    public int[] from(long key) {
        int[] found = fromSections.get(key);
        return found == null ? NONE : found;
    }

    /** The steps whose end they come to may land in the section of {@code key}. */
    public int[] to(long key) {
        int[] found = toSections.get(key);
        return found == null ? NONE : found;
    }

    /** {@link #from}, under the region graph's coarsest cell of {@code key}. */
    public int[] fromUnder(long topKey) {
        int[] found = fromTops.get(topKey);
        return found == null ? NONE : found;
    }

    public int[] toUnder(long topKey) {
        int[] found = toTops.get(topKey);
        return found == null ? NONE : found;
    }

    /**
     * Whether the end of step {@code e} it leaves from ({@code from}) or comes to may land in the sections from
     * ({@code sx0}, {@code sy0}, {@code sz0}) to ({@code sx1}, {@code sy1}, {@code sz1}) — its whole window, as indexed.
     */
    public boolean mayLandIn(int e, boolean from, int sx0, int sy0, int sz0, int sx1, int sy1, int sz1) {
        int r = e * 12 + (from ? 0 : 6);
        return reach[r] <= sx1
                && reach[r + 1] >= sx0
                && reach[r + 2] <= sy1
                && reach[r + 3] >= sy0
                && reach[r + 4] <= sz1
                && reach[r + 5] >= sz0;
    }

    /** Lands the end step {@code e} leaves from, against {@code sections}. */
    public void landFrom(int e, Sections sections, Landing out) {
        land(
                sections,
                ends[e * 6],
                ends[e * 6 + 1],
                ends[e * 6 + 2],
                windows[e * 6],
                windows[e * 6 + 1],
                windows[e * 6 + 2],
                cheapest[e],
                out);
    }

    /** Lands the end step {@code e} comes to. */
    public void landTo(int e, Sections sections, Landing out) {
        land(
                sections,
                ends[e * 6 + 3],
                ends[e * 6 + 4],
                ends[e * 6 + 5],
                windows[e * 6 + 3],
                windows[e * 6 + 4],
                windows[e * 6 + 5],
                cheapest[e],
                out);
    }

    /**
     * <b>The cell an end at ({@code x}, {@code y}, {@code z}) lands on</b>: of the columns within {@code radius} across,
     * the cells whose floor is from {@code down} under it to {@code up} over it — the cheapest area by its own cost first
     * when {@code cheapest} (Unreal's {@code bSnapToCheapestArea}), then the nearest, then the higher. Unknown when any of
     * that ground is not known: the same answer for every search, or none.
     */
    static void land(
            Sections sections,
            double x,
            double y,
            double z,
            float radius,
            float up,
            float down,
            boolean cheapest,
            Landing out) {
        out.section = null;
        out.index = -1;
        out.unknown = false;
        int top = (int) Math.floor((y + up) * 16.0);
        int bottom = (int) Math.ceil((y - down) * 16.0);
        float bestCost = Float.POSITIVE_INFINITY;
        double bestDistance = Double.MAX_VALUE;
        int bestFloor = Integer.MIN_VALUE;
        boolean any = false;
        for (int gx = (int) Math.floor(x - radius); gx <= (int) Math.floor(x + radius); gx++) {
            for (int gz = (int) Math.floor(z - radius); gz <= (int) Math.floor(z + radius); gz++) {
                int lx = gx & 15;
                int lz = gz & 15;
                for (int sy = top >> 8; sy >= bottom >> 8; sy--) {
                    NavSection section = sections.section(gx >> 4, sy, gz >> 4);
                    if (section == null) {
                        out.unknown = true;
                        continue;
                    }
                    for (int i = section.columnStart(lx, lz), end = section.columnEnd(lx, lz); i < end; i++) {
                        long cell = section.cell(i);
                        int floor = ((sy << 4) + NavCell.y(cell)) * 16 + NavCell.floor(cell);
                        if (floor < bottom || floor > top) {
                            continue;
                        }
                        float cost =
                                cheapest ? NavAreas.byIndex(NavCell.area(cell)).defaultCost() : 0f;
                        double dx = gx + 0.5 - x;
                        double dy = floor / 16.0 - y;
                        double dz = gz + 0.5 - z;
                        double distance = dx * dx + dy * dy + dz * dz;
                        if (!any
                                || cost < bestCost
                                || cost == bestCost
                                        && (distance < bestDistance || distance == bestDistance && floor > bestFloor)) {
                            any = true;
                            bestCost = cost;
                            bestDistance = distance;
                            bestFloor = floor;
                            out.section = section;
                            out.index = i;
                        }
                    }
                }
            }
        }
        if (out.unknown) {
            out.section = null;
            out.index = -1;
        }
    }

    /**
     * How long a step from ({@code dx}, {@code dy}, {@code dz}) away is, as its cost counts it: never under the octile
     * distance across the search's estimate measures, so a link never makes that estimate too much — and never under the
     * straight line, Detour's measure of an off-mesh connection.
     */
    public static double length(double dx, double dy, double dz) {
        double ax = Math.abs(dx);
        double az = Math.abs(dz);
        double octile = Math.max(ax, az) + (Math.sqrt(2.0) - 1) * Math.min(ax, az);
        return Math.max(octile, Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    /** Puts links in a set, numbered by whoever registered them. */
    public static final class Builder {
        private int count;
        private int[] ids = new int[16];
        private double[] ends = new double[96];
        private float[] windows = new float[96];
        private int[] areas = new int[16];
        private boolean[] cheapest = new boolean[16];
        private NavLinkCustom[] customs = new NavLinkCustom[16];

        /** {@code link} under number {@code id}: each way it goes, a step. */
        public Builder add(int id, NavLink link) {
            if (link.direction() != NavLink.Direction.RIGHT_TO_LEFT) {
                step(
                        id,
                        link,
                        link.leftX(),
                        link.leftY(),
                        link.leftZ(),
                        link.leftDown(),
                        link.rightX(),
                        link.rightY(),
                        link.rightZ(),
                        link.rightDown());
            }
            if (link.direction() != NavLink.Direction.LEFT_TO_RIGHT) {
                step(
                        id,
                        link,
                        link.rightX(),
                        link.rightY(),
                        link.rightZ(),
                        link.rightDown(),
                        link.leftX(),
                        link.leftY(),
                        link.leftZ(),
                        link.leftDown());
            }
            return this;
        }

        private void step(
                int id,
                NavLink link,
                double fx,
                double fy,
                double fz,
                float fromDown,
                double tx,
                double ty,
                double tz,
                float toDown) {
            if (count == ids.length) {
                int grown = count * 2;
                ids = Arrays.copyOf(ids, grown);
                ends = Arrays.copyOf(ends, grown * 6);
                windows = Arrays.copyOf(windows, grown * 6);
                areas = Arrays.copyOf(areas, grown);
                cheapest = Arrays.copyOf(cheapest, grown);
                customs = Arrays.copyOf(customs, grown);
            }
            int e = count++;
            ids[e] = id;
            ends[e * 6] = fx;
            ends[e * 6 + 1] = fy;
            ends[e * 6 + 2] = fz;
            ends[e * 6 + 3] = tx;
            ends[e * 6 + 4] = ty;
            ends[e * 6 + 5] = tz;
            windows[e * 6] = link.snapRadius();
            windows[e * 6 + 1] = link.snapUp();
            windows[e * 6 + 2] = fromDown;
            windows[e * 6 + 3] = link.snapRadius();
            windows[e * 6 + 4] = link.snapUp();
            windows[e * 6 + 5] = toDown;
            areas[e] = link.area();
            cheapest[e] = link.snapToCheapestArea();
            customs[e] = link.custom();
        }

        public NavLinkSet build(long version) {
            return new NavLinkSet(this, version);
        }
    }
}
