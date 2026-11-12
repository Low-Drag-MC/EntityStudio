package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Unity's {@code PrefabReplacingSettings}, same fields and defaults. */
public record PrefabReplacingSettings(
        ObjectMatchMode objectMatchMode,
        Set<PrefabOverridesOption> prefabOverridesOptions,
        boolean changeRootNameToAssetName,
        boolean logInfo) {

    public PrefabReplacingSettings {
        prefabOverridesOptions = Collections.unmodifiableSet(
                prefabOverridesOptions.isEmpty()
                        ? EnumSet.noneOf(PrefabOverridesOption.class)
                        : EnumSet.copyOf(prefabOverridesOptions));
    }

    public static final PrefabReplacingSettings DEFAULT = new PrefabReplacingSettings(
            ObjectMatchMode.BY_NAME, PrefabOverridesOption.keepAllPossibleOverrides(), true, false);

    /** {@code PrefabReplaceUtility.GetPrefabReplacingSettingsForUI}. */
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
