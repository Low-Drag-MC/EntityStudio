package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3d;

/**
 * <b>Where another entity is</b> — what a layered move that follows one asks: Unreal's
 * {@code LocationActor} on {@code FLayeredMove_MoveToDynamic} and {@code FLayeredMove_RadialImpulse}
 * ({@code BasicLayeredMoves.h:323-325, 364-366}).
 *
 * <p>An id rather than a reference, for {@link MovementBaseResolver}'s reason: a move crosses the wire
 * and is saved, and {@code core.movement} does not know what an entity is. The runtime answers.
 *
 * <p>⚠️ Asked inside the simulation, so a replay reads where the entity is <b>now</b>, not where it was
 * on the frame being replayed — as Unreal's {@code GetActorLocation()} does during a resimulation.
 */
@FunctionalInterface
public interface EntityLocator {

    /** An id no entity has — Unreal's null {@code LocationActor}. */
    int NONE = -1;

    /**
     * Puts where the entity with this id is, world space, into {@code dest}.
     *
     * @return false when this side cannot find it — gone, unloaded, never sent here
     */
    boolean locate(int entityId, Vector3d dest);
}
