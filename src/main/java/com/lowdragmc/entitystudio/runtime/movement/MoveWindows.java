package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveInputLocks;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Where a body's move windows bite: the locks on its movement input and what a request to move ends — its driving
 * mover's ({@link MovementComponent}), or for a body Minecraft moves, its own ({@link VanillaMoveWindows}). One shape,
 * so an Input Lock Window means the same on the built-in player and a mob as on a character.
 */
public interface MoveWindows {

    /** The locks on this body's movement input — see {@link MoveInputLocks}. */
    MoveInputLocks inputLocks();

    /** Ends {@code ending} the first time this body is asked to move — see {@link MovementComponent#endOnMove}. */
    void endOnMove(MovementComponent.EndOnMove ending);

    /**
     * The move windows of {@code body} on this copy, or null where none bite: its driving mover's; else, for a body
     * Minecraft moves, its own on the copy that reads its input ({@link VanillaMoveWindows#bites}) — a player's on
     * their client, a mob's on the server.
     */
    @Nullable
    static MoveWindows of(@Nullable Entity body) {
        if (body == null) {
            return null;
        }
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        if (mover != null) {
            return mover;
        }
        return body instanceof LivingEntity living && VanillaMoveWindows.bites(living)
                ? VanillaMoveWindows.of(living)
                : null;
    }
}
