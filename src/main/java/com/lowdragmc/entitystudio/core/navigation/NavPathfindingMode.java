package com.lowdragmc.entitystudio.core.navigation;

/**
 * <b>How a path is looked for</b> — Unreal's {@code EPathFindingMode} ({@code NavigationSystemTypes.h}).
 */
public enum NavPathfindingMode {
    /** Cell by cell. */
    REGULAR,
    /**
     * Over the region graph where the question allows (doc 50 §5.12): for finding a path the same as
     * {@link #REGULAR}, as Recast's hierarchical find is its regular one; for testing one, from the region graph
     * alone ({@link NavPathfinder#test}).
     */
    HIERARCHICAL
}
