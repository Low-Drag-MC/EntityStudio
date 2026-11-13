package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * A path a search found — Unreal's {@code FNavigationPath}, for a voxel world (doc 50 §5.2). Immutable.
 *
 * <p>Points are where a body stands — the centre of its footprint, on the floor it rests on (for a body wider than a
 * block, the highest floor under it; flown or dived, where the body's bottom is, with no floor under it) — and each
 * carries how it is reached from the one before: walked, jumped onto, dropped to, climbed, swum, through a door that
 * has to be opened, flown, dived or across a link. Path following executes them by that kind; {@code NavPathSmoother}
 * never merges across anything but walking or swimming (a flown or dived path comes already cut down).
 *
 * <p>Each point also carries what the path has cost by the time it gets there, so a straightened line can be held to
 * never costing more than the stretch it replaces.
 *
 * <p>It remembers every section its cells came from and the version it read, so a later change to any of them is
 * known to touch it; without that, "did the world change under this path" is a guess. A section read that was not
 * built yet is remembered as {@link #UNBUILT}, so its being built is a change too.
 *
 * <p>A frontier path stops where the built ground does, its way going on into ground not built yet: the search took
 * what nobody knows as walkable, and found the goal that way (doc 50 §5.8).
 */
public final class NavPath {

    public static final byte START = 0;
    public static final byte WALK = 1;
    public static final byte JUMP = 2;
    public static final byte DROP = 3;
    public static final byte CLIMB = 4;
    public static final byte SWIM = 5;
    /** Into a doorway whose door or gate is shut: opened first, then walked through. An open one is walked. */
    public static final byte DOOR = 6;
    /** Flown, straight, through the air (doc 59): no floor under it, up and down as much as along. */
    public static final byte FLY = 7;
    /** Swum, straight, through water (doc 59 §11): under its top as much as at it, up and down as much as along. */
    public static final byte DIVE = 8;
    /**
     * Across a navigation link (doc 60 §3.2), from the point before — its start — to this one, its end: walked straight
     * at for a simple link, the link's to take the body across for a smart one ({@link #link}).
     */
    public static final byte LINK = 9;

    /** Whether a move of {@code kind} is through a volume — flown or dived — not over ground. */
    public static boolean throughVolume(byte kind) {
        return kind == FLY || kind == DIVE;
    }

    /**
     * How far a body walking or swimming a segment may be below the lower of its two ends, and above the higher, and
     * still be on it — a block's fall off a ledge is off it. Path following holds the body to it (doc 50 §5.5 5), and
     * so straightening holds a line to it: one over a dip a block deep, between two ends level with each other, is a
     * body off its path half way along (doc 50 §5.7).
     */
    public static final double BELOW_SEGMENT = 0.9;

    public static final double ABOVE_SEGMENT = 1.5;

    /** The version of a section read that was not built yet. */
    public static final long UNBUILT = -1L;

    private final double[] points;
    private final byte[] kinds;
    private final float[] costs;
    private final boolean partial;
    private final boolean frontier;
    private final int explored;
    private final long[] sections;
    private final long[] versions;
    /** Per point, the link it is reached across ({@link #LINK}), −1 for none; null when none is. */
    @Nullable
    private final int[] links;

    public NavPath(
            double[] points,
            byte[] kinds,
            float[] costs,
            boolean partial,
            int explored,
            long[] sections,
            long[] versions) {
        this(points, kinds, costs, partial, false, explored, sections, versions);
    }

    public NavPath(
            double[] points,
            byte[] kinds,
            float[] costs,
            boolean partial,
            boolean frontier,
            int explored,
            long[] sections,
            long[] versions) {
        this(points, kinds, costs, partial, frontier, explored, sections, versions, null);
    }

    public NavPath(
            double[] points,
            byte[] kinds,
            float[] costs,
            boolean partial,
            boolean frontier,
            int explored,
            long[] sections,
            long[] versions,
            @Nullable int[] links) {
        this.points = points;
        this.kinds = kinds;
        this.costs = costs;
        this.partial = partial || frontier;
        this.frontier = frontier;
        this.explored = explored;
        this.sections = sections;
        this.versions = versions;
        this.links = links;
    }

    /** The registry's number of the link point {@code i} is reached across; −1 for one that is not. */
    public int link(int i) {
        return links == null ? -1 : links[i];
    }

    public int size() {
        return kinds.length;
    }

    public double x(int i) {
        return points[i * 3];
    }

    public double y(int i) {
        return points[i * 3 + 1];
    }

    public double z(int i) {
        return points[i * 3 + 2];
    }

    /** How point {@code i} is reached from point {@code i − 1}; {@link #START} for the first. */
    public byte kind(int i) {
        return kinds[i];
    }

    /** What the path has cost by point {@code i}, in ticks by the filter it was found with; 0 at the start. */
    public float costAt(int i) {
        return costs[i];
    }

    /**
     * Whether it stops short of the goal: the goal was out of reach, or the search ran out of nodes or cost — or the
     * way on is through ground not built yet ({@link #isFrontier}).
     */
    public boolean isPartial() {
        return partial;
    }

    /**
     * Whether it stops where the built ground does, the way going on into ground not built yet — found by taking that
     * ground as walkable (doc 50 §5.8). Its {@link #UNBUILT} sections are where it goes on; built, they are a change.
     */
    public boolean isFrontier() {
        return frontier;
    }

    /** What it costs, in ticks, by the filter it was found with — Unreal's {@code GetCost}. */
    public float cost() {
        return costs[costs.length - 1];
    }

    /** How long it is, point to point, in blocks — Unreal's {@code GetLength}. */
    public double length() {
        double length = 0;
        for (int i = 1; i < kinds.length; i++) {
            double dx = x(i) - x(i - 1);
            double dy = y(i) - y(i - 1);
            double dz = z(i) - z(i - 1);
            length += Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        return length;
    }

    /** How many nodes the search expanded to find it. */
    public int explored() {
        return explored;
    }

    /** Every section this path's cells are in, and every one straightening read. */
    public long[] sections() {
        return sections.clone();
    }

    /** Their versions when read, index for index with {@link #sections()}. */
    public long[] versions() {
        return versions.clone();
    }

    /** How many sections it depends on — {@link #sectionKey} and {@link #sectionVersion} without the copies. */
    public int sectionCount() {
        return sections.length;
    }

    public long sectionKey(int i) {
        return sections[i];
    }

    public long sectionVersion(int i) {
        return versions[i];
    }

    /** The number of points reached by {@code kind}. */
    public int count(byte kind) {
        int n = 0;
        for (byte each : kinds) {
            if (each == kind) {
                n++;
            }
        }
        return n;
    }

    public static String kindName(byte kind) {
        return switch (kind) {
            case START -> "start";
            case WALK -> "walk";
            case JUMP -> "jump";
            case DROP -> "drop";
            case CLIMB -> "climb";
            case SWIM -> "swim";
            case DOOR -> "door";
            case FLY -> "fly";
            case DIVE -> "dive";
            case LINK -> "link";
            default -> "kind " + kind;
        };
    }
}
