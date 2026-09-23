package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.EnumSet;
import java.util.Set;

/**
 * How {@link PrefabUtility#replacePrefabAssetOfPrefabInstance} goes about it — Unity's
 * {@code PrefabReplacingSettings}, field for field and default for default (doc 42 §8).
 *
 * @param objectMatchMode           how the two prefabs' objects are found in each other
 * @param prefabOverridesOptions    what the occurrence leaves behind of what it overrides
 * @param changeRootNameToAssetName the top takes the new prefab's root's name
 * @param logInfo                   the report is written to the log as well
 */
public record PrefabReplacingSettings(ObjectMatchMode objectMatchMode, Set<PrefabOverridesOption> prefabOverridesOptions,
                                      boolean changeRootNameToAssetName, boolean logInfo) {

    public PrefabReplacingSettings {
        prefabOverridesOptions = prefabOverridesOptions.isEmpty()
                ? EnumSet.noneOf(PrefabOverridesOption.class) : EnumSet.copyOf(prefabOverridesOptions);
    }

    /** Unity's defaults: by name, keeping every override that can be kept, the new prefab's name. */
    public static final PrefabReplacingSettings DEFAULT =
            new PrefabReplacingSettings(ObjectMatchMode.BY_NAME, PrefabOverridesOption.keepAllPossibleOverrides(), true, false);

    /**
     * What the editor's menus use ({@code PrefabReplaceUtility.GetPrefabReplacingSettingsForUI}): by
     * hierarchy, with the given overrides left behind.
     */
    public static PrefabReplacingSettings forMenu(Set<PrefabOverridesOption> options) {
        return new PrefabReplacingSettings(ObjectMatchMode.BY_HIERARCHY, options, true, false);
    }

    public boolean clears(PrefabOverridesOption option) {
        return prefabOverridesOptions.contains(option);
    }

    public PrefabReplacingSettings withObjectMatchMode(ObjectMatchMode mode) {
        return new PrefabReplacingSettings(mode, prefabOverridesOptions, changeRootNameToAssetName, logInfo);
    }

    public PrefabReplacingSettings withChangeRootNameToAssetName(boolean change) {
        return new PrefabReplacingSettings(objectMatchMode, prefabOverridesOptions, change, logInfo);
    }
}
