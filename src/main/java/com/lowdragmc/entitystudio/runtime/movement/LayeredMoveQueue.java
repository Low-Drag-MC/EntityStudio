package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import org.jetbrains.annotations.Nullable;

/**
 * Where a body's layered moves are queued and cancelled: its mover's group ({@link MovementComponent}), or, on a body no
 * mover of ours drives, the same group mixed into vanilla's travel ({@link VanillaLayeredMoves}).
 */
public interface LayeredMoveQueue {

    /** Starts a move at the next tick; false when refused. */
    boolean queueLayeredMove(LayeredMove move);

    /** Ends every move of a kind. */
    boolean cancelLayeredMoves(LayeredMoveType<?> type);

    /** Ends that very move, if it is still queued or running. */
    boolean cancelLayeredMove(@Nullable LayeredMove move);
}
