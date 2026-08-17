package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;

/**
 * The thing a {@link MovementComponent} actually moves — Unreal's {@code UpdatedComponent}.
 *
 * <p>An interface so the solver's output has somewhere to land that is not necessarily an entity:
 * the editor previews a prefab with no entity anywhere, and a projectile or a moving part inside a
 * tree is the same problem again. In the world it wraps a Minecraft {@code Entity}.
 *
 * <p>It extends {@link MoveExecutor} because "attempt this displacement and tell me what you hit" is
 * the one thing the solver needs from the world, and whatever owns the position is what can answer
 * it.
 */
public interface IMovementTarget extends MoveExecutor {

    double x();

    double y();

    double z();

    float yaw();

    float pitch();

    void setRotation(float yaw, float pitch);

    /** Position without a sweep — teleports and server corrections, never ordinary movement. */
    void teleportTo(double x, double y, double z);
}
