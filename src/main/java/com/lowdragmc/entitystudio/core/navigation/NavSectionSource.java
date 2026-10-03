package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Where a search reads sections from</b>: a level's published ones, or a test's.
 *
 * <p>Null means nobody knows — not built yet, or not loaded — and a search stops there and says so with a
 * partial path. An empty section means known, and nowhere to stand.
 */
@FunctionalInterface
public interface NavSectionSource {

    @Nullable
    NavSection section(int sx, int sy, int sz);
}
