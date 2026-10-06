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

    /**
     * The coarser levels of the region graph kept over these sections (doc 50 §5.12), or null when there are none — a
     * question then goes by the sections' own regions only.
     */
    @Nullable
    default NavRegionHierarchy hierarchy() {
        return null;
    }

    /**
     * The lowest section height inside the world. Below it, and above {@link #maxSectionY}, nothing is ever built and
     * nothing is there: {@link #section} answers with an empty section, and the region graph's coarser levels take a
     * cell made only of such as known to hold nothing, not as ground nobody knows.
     */
    default int minSectionY() {
        return Integer.MIN_VALUE;
    }

    /** The highest section height inside the world ({@link #minSectionY}). */
    default int maxSectionY() {
        return Integer.MAX_VALUE;
    }
}
