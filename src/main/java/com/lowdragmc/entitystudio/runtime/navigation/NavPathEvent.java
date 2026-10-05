package com.lowdragmc.entitystudio.runtime.navigation;

/**
 * What happened to a path a script holds — Unreal's {@code ENavPathEvent} ({@code NavigationTypes.h:329-342}), what a
 * {@link NavigationPath}'s Path Updated says (doc 50 §5.11). Unreal's in their order; not its {@code Cleared},
 * {@code NewPath} or {@code MetaPathUpdate}, which nothing here sends: a script's path is never cleared from under it,
 * its first way is the one it was made with ({@code NewPath} fires inside {@code SetPath}, before a Blueprint could bind,
 * {@code NavigationPath.cpp:609}), and there are no meta paths.
 */
public enum NavPathEvent {
    /** Found again to the body it goes to, which went further than the path's tether from where it ended. */
    UPDATED_DUE_TO_GOAL_MOVED,
    /** Found again after the ground under it changed. */
    UPDATED_DUE_TO_NAVIGATION_CHANGED,
    /** The ground under it changed: not valid until it is found again, if it is to be. */
    INVALIDATED,
    /** Found again, and there is no way now. */
    RE_PATH_FAILED,
    /**
     * Found again for a reason of its own — Unreal's {@code Custom}: the way a move shares, found again for the body
     * having left it.
     */
    CUSTOM
}
