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

    /**
     * Where this is <b>looking</b>. On a Minecraft entity that is {@code yRot}/{@code xRot}, which is
     * what every vanilla system means by "which way is it facing": ray casts, mob aggro,
     * {@code getLookAngle}, the camera.
     */
    void setRotation(float yaw, float pitch);

    /**
     * Where the <b>body</b> points, when that is a different question.
     *
     * <p>It is a different question exactly when something is steering: a third-person character
     * runs where the stick points while the camera looks somewhere else, and the angle between the
     * two is what an aim offset is made of. Minecraft already has both — {@code LivingEntity} keeps
     * {@code yBodyRot} beside {@code yHeadRot} and turns one toward the other in
     * {@code tickHeadTurn} — so this maps onto vanilla's own concept rather than inventing one.
     *
     * <p>Default no-op, because a plain {@code Entity} has no body/head distinction to express and a
     * target that is not an entity at all has neither.
     */
    default void setBodyRotation(float yaw) {
    }

    /** Position without a sweep — teleports and server corrections, never ordinary movement. */
    void teleportTo(double x, double y, double z);
}
