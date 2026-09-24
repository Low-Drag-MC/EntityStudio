package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.EnumSet;
import java.util.Set;

/** Unity's {@code PrefabOverridesOptions}: what a replaced occurrence drops of its overrides. */
public enum PrefabOverridesOption {
    /** Changed values, except the top's default overrides. */
    CLEAR_NON_DEFAULT_PROPERTY_OVERRIDES,
    CLEAR_ADDED_COMPONENTS,
    CLEAR_REMOVED_COMPONENTS,
    CLEAR_ADDED_OBJECTS,
    CLEAR_REMOVED_OBJECTS;

    public static Set<PrefabOverridesOption> keepAllPossibleOverrides() {
        return EnumSet.noneOf(PrefabOverridesOption.class);
    }

    public static Set<PrefabOverridesOption> clearAllOverridesExceptPropertyOverrides() {
        return EnumSet.of(CLEAR_ADDED_COMPONENTS, CLEAR_REMOVED_COMPONENTS, CLEAR_ADDED_OBJECTS, CLEAR_REMOVED_OBJECTS);
    }

    public static Set<PrefabOverridesOption> clearAllNonDefaultOverrides() {
        return EnumSet.allOf(PrefabOverridesOption.class);
    }
}
