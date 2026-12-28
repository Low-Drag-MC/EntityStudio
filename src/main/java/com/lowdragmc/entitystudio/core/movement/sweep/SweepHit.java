package com.lowdragmc.entitystudio.core.movement.sweep;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;

/**
 * Where a swept box first touched something — the parts of Unreal's {@code FHitResult} a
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
    /**
     * The normal is the surface's own — a rigid body's ({@link ObstacleSource}) — not a separating axis of two boxes,
     * whose face {@code OrientedMover.impactNormal} picks.
     */
    public boolean exactNormal;
    /** Whether the mover may step up onto what was touched — Unreal's {@code CanStepUpOnHitSurface}; a block always. */
    public boolean canStepUpOn = true;
    /** What turned the box that was touched, whose faces lie along its own axes ({@link TurnedBoxes}); null for a block's. */
    @Nullable
    public Quaterniondc turn;

    public SweepHit set(SweepHit other) {
        time = other.time;
        nx = other.nx;
        ny = other.ny;
        nz = other.nz;
        startPenetrating = other.startPenetrating;
        depth = other.depth;
        exactNormal = other.exactNormal;
        canStepUpOn = other.canStepUpOn;
        turn = other.turn;
        return this;
    }

    public void reset() {
        time = 1.0;
        nx = 0.0;
        ny = 0.0;
        nz = 0.0;
        startPenetrating = false;
        depth = 0.0;
        exactNormal = false;
        canStepUpOn = true;
        turn = null;
    }
}
