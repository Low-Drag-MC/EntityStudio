package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;

/**
 * Turns the {@link BaseRef} a {@link MoveState} travelled with back into a live {@link MovementBase} — a correction
 * says "you were on that, which was <i>here</i> then", and the client finds that again before it replays. Unreal keeps
 * a weak pointer; a pointer does not survive the wire, so the reference does and finding it is somebody else's job.
 */
@FunctionalInterface
public interface MovementBaseResolver {

    /** The base named so, or null when it is gone, not loaded here, or not something to stand on. */
    @Nullable
    MovementBase resolve(int kind, long key, int part);
}
