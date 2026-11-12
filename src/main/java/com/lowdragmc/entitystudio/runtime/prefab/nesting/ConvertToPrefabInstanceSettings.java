package com.lowdragmc.entitystudio.runtime.prefab.nesting;

/**
 * Unity's {@code ConvertToPrefabInstanceSettings}, same fields and defaults.
 *
 * @param recordPropertyOverridesOfMatches keep differing values as overrides; the top's placement is kept either way
 */
public record ConvertToPrefabInstanceSettings(
        ObjectMatchMode objectMatchMode,
        boolean componentsNotMatchedBecomesOverride,
        boolean objectsNotMatchedBecomesOverride,
        boolean recordPropertyOverridesOfMatches,
        boolean changeRootNameToAssetName,
        boolean logInfo) {

    /** Unity's defaults, also its "Replace…" ({@code GetConvertToPrefabInstanceSettingsForUI(false)}). */
    public static final ConvertToPrefabInstanceSettings DEFAULT =
            new ConvertToPrefabInstanceSettings(ObjectMatchMode.BY_HIERARCHY, false, false, false, true, false);

    /** Unity's "Reconnect Prefab…" ({@code GetConvertToPrefabInstanceSettingsForUI(true)}). */
    public static final ConvertToPrefabInstanceSettings RECONNECT =
            new ConvertToPrefabInstanceSettings(ObjectMatchMode.BY_HIERARCHY, true, true, true, true, false);

    public ConvertToPrefabInstanceSettings withObjectMatchMode(ObjectMatchMode mode) {
        return new ConvertToPrefabInstanceSettings(
                mode,
                componentsNotMatchedBecomesOverride,
                objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches,
                changeRootNameToAssetName,
                logInfo);
    }

    public ConvertToPrefabInstanceSettings withChangeRootNameToAssetName(boolean change) {
        return new ConvertToPrefabInstanceSettings(
                objectMatchMode,
                componentsNotMatchedBecomesOverride,
                objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches,
                change,
                logInfo);
    }

    public ConvertToPrefabInstanceSettings withLogInfo(boolean log) {
        return new ConvertToPrefabInstanceSettings(
                objectMatchMode,
                componentsNotMatchedBecomesOverride,
                objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches,
                changeRootNameToAssetName,
                log);
    }
}
