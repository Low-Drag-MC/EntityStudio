package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Who takes a body across a smart link</b> — Unreal's {@code INavLinkCustomInterface} (doc 60 §3.2): told when a body
 * following a path comes to the link, and when it is done with it. {@code pathFollowing} is the body's path following —
 * what Unreal hands over as its {@code PathComp}; give it back to {@code finishUsingCustomLink} once the body is across.
 *
 * <p>⚠️ While it has the body (Unreal's {@code OnLinkMoveStarted} answering true), path following asks the mover for
 * nothing, judges nothing — not stuck, not off its way — and finds no new path: the body is the link's to move, however
 * long that takes (doc 60 §6 ②). Unreal's interface says the same; its path following still steers.
 */
public interface NavLinkCustom {

    /**
     * Whether a search for {@code querier} may plan across it — Unreal's {@code IsLinkPathfindingAllowed}. Asked on the
     * search's thread, which is a worker: read nothing the server thread writes without making sure.
     */
    default boolean isLinkPathfindingAllowed(@Nullable Object querier) {
        return true;
    }

    /**
     * A body following a path has come to it, bound for ({@code destX}, …) — Unreal's {@code OnLinkMoveStarted}: true
     * when the link moves the body itself, false to have it walked across as a simple link is. Server thread.
     */
    boolean onLinkMoveStarted(Object pathFollowing, double destX, double destY, double destZ);

    /** The body is done with it — across, or its move ended or was replaced — Unreal's {@code OnLinkMoveFinished}. */
    void onLinkMoveFinished(Object pathFollowing);

    /** Whether it says itself when a body has come to it — Unreal's {@code IsLinkUsingCustomReachCondition}. */
    default boolean isLinkUsingCustomReachCondition(Object pathFollowing) {
        return false;
    }

    /**
     * When it does: whether a body whose feet are at ({@code x}, …) has come to its start, the way going from
     * {@code start} to {@code end} (x, y, z each) — Unreal's {@code HasReachedLinkStart}.
     */
    default boolean hasReachedLinkStart(Object pathFollowing, double x, double y, double z, double[] start,
                                        double[] end) {
        return false;
    }
}
