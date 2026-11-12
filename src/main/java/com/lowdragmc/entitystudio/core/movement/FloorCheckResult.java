package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>What a look for the floor found</b> — Unreal's {@code FFloorCheckResult}
 * ({@code FloorQueryUtils.h:46-76}), as much of it as a Minecraft floor has.
 *
 * <p>Unreal sweeps a capsule and then, when that is inconclusive, traces a line, and keeps both
 * distances and the full hit. Here the floor is whatever {@code Entity.move} stood the body on — a
 * block's top face — so what there is to report is whether something was there, whether it can be
 * walked on, which way it faces and where the body stood on it. The two trace-specific fields
 * ({@code bLineTrace}, {@code LineDist}) have nothing to describe and are not here.
 *
 * <p>⚠️ <b>Updated in place</b> on the blackboard every tick the body walks, rather than replaced —
 * a thousand walking bodies allocating one each twenty times a second is the garbage the solver is
 * written to avoid. Read it when you need it; {@link #copyFrom copy} it to keep it.
 */
public final class FloorCheckResult {

    /** Something was under the body — Unreal's {@code bBlockingHit}. */
    public boolean blockingHit;
    /** It can be stood on — Unreal's {@code bWalkableFloor}. */
    public boolean walkableFloor;
    /** How far below the body it is, blocks; 0 for a body standing on it — Unreal's {@code FloorDist}. */
    public float floorDist;
    /** Which way the floor faces — Unreal's {@code HitResult.ImpactNormal}. */
    public final Vector3f normal = new Vector3f();
    /** Where the body stood when it was found, world space — the hit's location. */
    public double x;

    public double y;
    public double z;

    /** A walkable floor directly under a body standing at {@code (x, y, z)}. */
    public FloorCheckResult standingOn(Vector3fc normal, double x, double y, double z) {
        this.blockingHit = true;
        this.walkableFloor = true;
        this.floorDist = 0f;
        this.normal.set(normal);
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    public FloorCheckResult copyFrom(FloorCheckResult other) {
        blockingHit = other.blockingHit;
        walkableFloor = other.walkableFloor;
        floorDist = other.floorDist;
        normal.set(other.normal);
        x = other.x;
        y = other.y;
        z = other.z;
        return this;
    }
}
