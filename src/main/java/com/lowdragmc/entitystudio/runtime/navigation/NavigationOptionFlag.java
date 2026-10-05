package com.lowdragmc.entitystudio.runtime.navigation;

/**
 * Yes, no, or leave it — Unreal's {@code ENavigationOptionFlag} ({@code NavigationTypes.h:59-66}), what a
 * {@link NavigationPath}'s Enable Recalculation On Invalidation takes (doc 50 §5.11).
 */
public enum NavigationOptionFlag {
    /** As it is: a path starts out recalculated, as Unreal's does. */
    DEFAULT,
    /** On. */
    ENABLE,
    /** Off. */
    DISABLE
}
