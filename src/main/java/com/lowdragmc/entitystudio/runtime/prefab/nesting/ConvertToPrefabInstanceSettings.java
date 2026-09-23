package com.lowdragmc.entitystudio.runtime.prefab.nesting;

/**
 * How {@link PrefabUtility#convertToPrefabInstance} goes about it — Unity's
 * {@code ConvertToPrefabInstanceSettings}, field for field and default for default, and one field of
 * ours (doc 42 §8).
 *
 * @param objectMatchMode                     how the tree's objects are found in the prefab
 * @param componentsNotMatchedBecomesOverride a component the prefab's object does not have is kept as an
 *                                            added one; otherwise it is dropped
 * @param objectsNotMatchedBecomesOverride    an object the prefab does not have is kept as an added one,
 *                                            with what is under it; otherwise it is dropped
 * @param recordPropertyOverridesOfMatches    a value of a found object that differs from the prefab's is
 *                                            kept, as an override; otherwise the prefab's value is taken.
 *                                            The top's position, rotation and scale are its own either way
 * @param changeRootNameToAssetName           the top takes the prefab's root's name
 * @param logInfo                             the report is written to the log as well
 * @param prefabObjectsNotMatchedBecomesOverride <b>ours, not Unity's</b>, and off in every preset here:
 *                                            an object or component of the prefab's that the tree does not
 *                                            have is left out, as a removal; otherwise it appears. Unity
 *                                            has no such setting — its conversion always lets them appear —
 *                                            so a tree converted there can gain what its author took out.
 *                                            Turning it on is what makes a prefab that was a copy of a model
 *                                            read back the same once it is a variant of it, which is what
 *                                            the tool that does that turns it on for
 */
public record ConvertToPrefabInstanceSettings(ObjectMatchMode objectMatchMode,
                                              boolean componentsNotMatchedBecomesOverride,
                                              boolean objectsNotMatchedBecomesOverride,
                                              boolean recordPropertyOverridesOfMatches,
                                              boolean changeRootNameToAssetName,
                                              boolean logInfo,
                                              boolean prefabObjectsNotMatchedBecomesOverride) {

    /**
     * Unity's defaults: by hierarchy, the prefab's values, nothing unmatched kept, the prefab's name —
     * which is also what its "Replace…" on a plain object uses
     * ({@code PrefabReplaceUtility.GetConvertToPrefabInstanceSettingsForUI(false)}).
     */
    public static final ConvertToPrefabInstanceSettings DEFAULT =
            new ConvertToPrefabInstanceSettings(ObjectMatchMode.BY_HIERARCHY, false, false, false, true, false, false);

    /**
     * Unity's "Reconnect Prefab…" ({@code GetConvertToPrefabInstanceSettingsForUI(true)}): everything the
     * tree says is kept — differing values as overrides, what the prefab lacks as added. What the tree
     * lacks appears, as it does there.
     */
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
