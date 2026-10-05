package com.lowdragmc.entitystudio.runtime.navigation;

/**
 * How a query about a path went — Unreal's {@code ENavigationQueryResult} ({@code NavigationTypes.h:637-647}), what
 * Get Path Length and Get Path Cost answer beside their value (doc 50 §5.11).
 */
public enum NavigationQueryResult {
    /** Nothing was asked. */
    INVALID,
    /** It could not be asked: no navigation here — a client, a level being let go of. */
    ERROR,
    /** No way all the way: the value is the partial path's, to as near as it gets. */
    FAIL,
    /** A way all the way. */
    SUCCESS
}
