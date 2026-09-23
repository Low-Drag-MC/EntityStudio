package com.lowdragmc.entitystudio.core.movement.sweep;

/**
 * <b>Where a swept box first touched something</b> — the parts of Unreal's {@code FHitResult} a
 * ground move reads: how far along the sweep ({@link #time}), which way the surface faces
 * ({@link #nx}, {@link #ny}, {@link #nz}), and whether the box was already inside it before it moved
 * ({@link #startPenetrating}, with {@link #depth} the distance out along the normal).
 */
public final class SweepHit {

    /** Fraction of the sweep travelled before touching, 0..1. 0 when {@link #startPenetrating}. */
    public double time;
    /** Unit normal of what was touched, pointing out of it — toward the box. */
    public double nx;
    public double ny;
    public double nz;
    /** Unreal's {@code bStartPenetrating}: the box overlapped it before moving at all. */
    public boolean startPenetrating;
    /** How far the box must move along the normal to be clear, when {@link #startPenetrating}. */
    public double depth;

    public SweepHit set(SweepHit other) {
        time = other.time;
        nx = other.nx;
        ny = other.ny;
        nz = other.nz;
        startPenetrating = other.startPenetrating;
        depth = other.depth;
        return this;
    }

    public void reset() {
        time = 1.0;
        nx = 0.0;
        ny = 0.0;
        nz = 0.0;
        startPenetrating = false;
        depth = 0.0;
    }

    /** The normal's component along a direction — how much of the surface faces {@code (x, y, z)}. */
    public double normalDot(double x, double y, double z) {
        return nx * x + ny * y + nz * z;
    }
}
