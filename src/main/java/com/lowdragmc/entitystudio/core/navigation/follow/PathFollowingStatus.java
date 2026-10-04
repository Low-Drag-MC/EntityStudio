package com.lowdragmc.entitystudio.core.navigation.follow;

/**
 * Where a {@link PathFollower} is — Unreal's {@code EPathFollowingStatus} (doc 50 §5.4 2).
 */
public enum PathFollowingStatus {
    /** Following nothing. */
    IDLE,
    /** Asked to move, and the path is not here yet — found on a worker (doc 50 §4.13 ②: MoveTo is asynchronous). */
    WAITING,
    /** Paused: the request is kept and can be resumed. */
    PAUSED,
    /** Following a path. */
    MOVING
}
