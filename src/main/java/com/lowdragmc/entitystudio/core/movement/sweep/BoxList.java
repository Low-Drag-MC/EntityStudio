package com.lowdragmc.entitystudio.core.movement.sweep;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The boxes in a body's way: what the world put in the region a move can reach, gathered once and swept against as
 * many times as the move needs (the slide, the step up, the floor check).
 *
 * <p>Axis-aligned, because the world's are: block collision shapes are unions of them, and so are the few entities
 * vanilla lets a body stand on. Relative to wherever the caller measures from, like everything in this package.
 */
public final class BoxList {

    private double[] bounds = new double[6 * 32];
    private int size;
    /** What else is in the way — a physics mod's rigid bodies — or null. */
    @Nullable
    private ObstacleSource extra;
    /** The boxes in the way that lie turned — ships' blocks. */
    private final List<TurnedBoxes> turned = new ArrayList<>(0);

    /** Empties the list, and lets go of its {@link #extra} source. */
    public void clear() {
        size = 0;
        extra = null;
        turned.clear();
    }

    /** More boxes in the way, turned one way together, about the same point. */
    public void add(TurnedBoxes boxes) {
        turned.add(boxes);
    }

    public List<TurnedBoxes> turned() {
        return turned;
    }

    /** What else is in the way of this move besides the boxes, swept with them: rigid bodies. */
    public void setExtra(@Nullable ObstacleSource extra) {
        this.extra = extra;
    }

    @Nullable
    public ObstacleSource extra() {
        return extra;
    }

    public int size() {
        return size;
    }

    public void add(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if ((size + 1) * 6 > bounds.length) {
            bounds = Arrays.copyOf(bounds, bounds.length * 2);
        }
        int at = size * 6;
        bounds[at] = minX;
        bounds[at + 1] = minY;
        bounds[at + 2] = minZ;
        bounds[at + 3] = maxX;
        bounds[at + 4] = maxY;
        bounds[at + 5] = maxZ;
        size++;
    }

    public double minX(int i) {
        return bounds[i * 6];
    }

    public double minY(int i) {
        return bounds[i * 6 + 1];
    }

    public double minZ(int i) {
        return bounds[i * 6 + 2];
    }

    public double maxX(int i) {
        return bounds[i * 6 + 3];
    }

    public double maxY(int i) {
        return bounds[i * 6 + 4];
    }

    public double maxZ(int i) {
        return bounds[i * 6 + 5];
    }

    /**
     * The first thing a box touches, sweeping by {@code (dx, dy, dz)}, over every box here — Unreal's sweep in
     * {@code MoveComponent}, with the world reduced to this list.
     *
     * <p>A box it is already inside wins over anything it would touch later, and among those the deepest: resolving
     * the worst overlap first gets a body out of a crevice in the fewest steps.
     *
     * @return whether anything was touched; {@code out} is the first, when so
     */
    public boolean sweep(OrientedBox box, double dx, double dy, double dz, SweepHit out) {
        SweepHit probe = PROBE.get();
        boolean touched = false;
        for (int i = 0; i < size; i++) {
            int at = i * 6;
            if (!BoxCast.cast(
                    box,
                    dx,
                    dy,
                    dz,
                    bounds[at],
                    bounds[at + 1],
                    bounds[at + 2],
                    bounds[at + 3],
                    bounds[at + 4],
                    bounds[at + 5],
                    probe)) {
                continue;
            }
            probe.canStepUpOn = true;
            if (!touched || earlier(probe, out)) {
                out.set(probe);
                touched = true;
            }
        }
        for (int i = 0; i < turned.size(); i++) {
            if (turned.get(i).sweep(box, dx, dy, dz, false, probe) && (!touched || earlier(probe, out))) {
                out.set(probe);
                touched = true;
            }
        }
        probe.turn = null;
        if (extra != null && extra.sweep(box, dx, dy, dz, false, probe) && (!touched || earlier(probe, out))) {
            out.set(probe);
            touched = true;
        }
        return touched;
    }

    /** Whether {@code a} comes before {@code b}: starting inside first, deepest first; then soonest. */
    static boolean earlier(SweepHit a, SweepHit b) {
        if (a.startPenetrating != b.startPenetrating) {
            return a.startPenetrating;
        }
        if (a.startPenetrating) {
            return a.depth > b.depth;
        }
        return a.time < b.time;
    }

    private static final ThreadLocal<SweepHit> PROBE = ThreadLocal.withInitial(SweepHit::new);
}
