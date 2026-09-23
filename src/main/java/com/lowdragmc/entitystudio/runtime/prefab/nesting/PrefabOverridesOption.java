package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.EnumSet;
import java.util.Set;

/**
 * What a replaced occurrence leaves behind of what it overrides — Unity's {@code PrefabOverridesOptions}
 * flags, one constant each, with its three combinations as sets (doc 42 §8).
 */
public enum PrefabOverridesOption {
    /** Changed values — all but the top's name, position and rotation, which are every occurrence's own. */
    CLEAR_NON_DEFAULT_PROPERTY_OVERRIDES,
    CLEAR_ADDED_COMPONENTS,
    CLEAR_REMOVED_COMPONENTS,
    CLEAR_ADDED_OBJECTS,
    CLEAR_REMOVED_OBJECTS;

    /** Unity's {@code KeepAllPossibleOverrides}: nothing cleared. */
    public static Set<PrefabOverridesOption> keepAllPossibleOverrides() {
        return EnumSet.noneOf(PrefabOverridesOption.class);
    }

    /** Unity's {@code ClearAllOverridesExceptPropertyOverrides}. */
    public static Set<PrefabOverridesOption> clearAllOverridesExceptPropertyOverrides() {
        return EnumSet.of(CLEAR_ADDED_COMPONENTS, CLEAR_REMOVED_COMPONENTS, CLEAR_ADDED_OBJECTS, CLEAR_REMOVED_OBJECTS);
    }

    /** Unity's {@code ClearAllNonDefaultOverrides}: everything but the top's name, position and rotation. */
    public static Set<PrefabOverridesOption> clearAllNonDefaultOverrides() {
        return EnumSet.allOf(PrefabOverridesOption.class);
    }
}
