package com.lowdragmc.entitystudio.runtime.prefab.nesting;

/**
 * Unity's {@code ConvertToPrefabInstanceSettings}, same fields and defaults, plus one of ours.
 *
 * @param recordPropertyOverridesOfMatches      keep differing values as overrides; the top's placement is kept either way
 * @param prefabObjectsNotMatchedBecomesOverride <b>ours, off in every preset</b>: what the prefab has and the tree
 *                                               lacks becomes a removal instead of appearing. Only the migration
 *                                               tool turns it on, so a former copy of a model reads back unchanged
 */
public record ConvertToPrefabInstanceSettings(ObjectMatchMode objectMatchMode,
                                              boolean componentsNotMatchedBecomesOverride,
                                              boolean objectsNotMatchedBecomesOverride,
                                              boolean recordPropertyOverridesOfMatches,
                                              boolean changeRootNameToAssetName,
                                              boolean logInfo,
                                              boolean prefabObjectsNotMatchedBecomesOverride) {

    /** Unity's defaults, also its "Replace…" ({@code GetConvertToPrefabInstanceSettingsForUI(false)}). */
    public static final ConvertToPrefabInstanceSettings DEFAULT =
            new ConvertToPrefabInstanceSettings(ObjectMatchMode.BY_HIERARCHY, false, false, false, true, false, false);

    /** Unity's "Reconnect Prefab…" ({@code GetConvertToPrefabInstanceSettingsForUI(true)}). */
    public static final ConvertToPrefabInstanceSettings RECONNECT =
            new ConvertToPrefabInstanceSettings(ObjectMatchMode.BY_HIERARCHY, true, true, true, true, false, false);

    public ConvertToPrefabInstanceSettings withObjectMatchMode(ObjectMatchMode mode) {
        return new ConvertToPrefabInstanceSettings(mode, componentsNotMatchedBecomesOverride, objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches, changeRootNameToAssetName, logInfo, prefabObjectsNotMatchedBecomesOverride);
    }

    public ConvertToPrefabInstanceSettings withChangeRootNameToAssetName(boolean change) {
        return new ConvertToPrefabInstanceSettings(objectMatchMode, componentsNotMatchedBecomesOverride, objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches, change, logInfo, prefabObjectsNotMatchedBecomesOverride);
    }

    public ConvertToPrefabInstanceSettings withLogInfo(boolean log) {
        return new ConvertToPrefabInstanceSettings(objectMatchMode, componentsNotMatchedBecomesOverride, objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches, changeRootNameToAssetName, log, prefabObjectsNotMatchedBecomesOverride);
    }

    public ConvertToPrefabInstanceSettings withPrefabObjectsNotMatchedBecomesOverride(boolean leaveOut) {
        return new ConvertToPrefabInstanceSettings(objectMatchMode, componentsNotMatchedBecomesOverride, objectsNotMatchedBecomesOverride,
                recordPropertyOverridesOfMatches, changeRootNameToAssetName, logInfo, leaveOut);
    }
}
