package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;

/**
 * Turns the id a {@link MoveState} travelled with back into a live {@link MovementBase}.
 *
 * <p>Needed because a state crosses the wire and comes back: a correction says "you were standing
 * on entity 57, whose transform was <i>this</i>", and the client has to find 57 again before it can
 * replay. Unreal keeps a weak object pointer and gets this for free — a pointer is not a thing that
 * survives serialisation here, so the id is stored and the lookup is somebody else's job.
 */
@FunctionalInterface
public interface MovementBaseResolver {

    /** The base with that id, or null when it is gone, unloaded, or not something to stand on. */
    @Nullable
    MovementBase resolve(int id);
}
