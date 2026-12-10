package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import net.minecraft.world.entity.Entity;

/**
 * Where a body ended a move, as the two ends of a prediction compare it ({@link MovementComponent#endedAlike}): the
 * client's claim on the server, the server's correction on the client.
 *
 * @param x         in the world
 * @param yaw       which way the body faces
 * @param mode      the movement mode it ended in
 * @param modifiers which modifiers it was under ({@link MoveBatch#modifiersOf})
 * @param base      what it was measured against, and where on it; {@link MoveBatch.BaseClaim#NONE} for nothing
 */
public record MoveEnd(double x, double y, double z, float yaw, String mode, int modifiers, MoveBatch.BaseClaim base) {

    /** Where {@code state} ended. */
    public static MoveEnd of(MoveState state) {
        return of(state, state.locationX(), state.locationY(), state.locationZ());
    }

    /** Where the server's {@code mover} ended a move: its body where it stands, and its state. */
    public static MoveEnd of(MovementComponent mover, Entity entity) {
        return of(mover.state(), entity.getX(), entity.getY(), entity.getZ());
    }

    private static MoveEnd of(MoveState state, double x, double y, double z) {
        MoveBatch.BaseClaim base = state.hasMovementBase()
                ? new MoveBatch.BaseClaim(
                        state.movementBaseKind(),
                        state.movementBaseKey(),
                        state.movementBasePart(),
                        state.relativeX(),
                        state.relativeY(),
                        state.relativeZ())
                : MoveBatch.BaseClaim.NONE;
        return new MoveEnd(x, y, z, state.yaw, state.modeId, MoveBatch.modifiersOf(state), base);
    }

    /**
     * How far apart, squared: in the frame of the base both were measured against, standing on it or in the air off it
     * (Unreal reconciles a based body's relative location); in the world when they are on different things, or one on
     * nothing.
     */
    public double distanceSquared(MoveEnd other) {
        double dx, dy, dz;
        if (!base.isNone()
                && !other.base.isNone()
                && base.kind() == other.base.kind()
                && base.key() == other.base.key()
                && base.part() == other.base.part()) {
            dx = base.x() - other.base.x();
            dy = base.y() - other.base.y();
            dz = base.z() - other.base.z();
        } else {
            dx = x - other.x;
            dy = y - other.y;
            dz = z - other.z;
        }
        return dx * dx + dy * dy + dz * dz;
    }
}
