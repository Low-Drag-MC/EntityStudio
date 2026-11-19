package com.lowdragmc.entitystudio.runtime.script;

/**
 * Whether a prefab script's variable is sent to clients, and to which — Unreal's {@code Replicated} with its
 * {@code Replication Condition}, as one setting: the two conditions the component state carries
 * ({@code ESStateField.NET}, {@code ESStateField.OWNER}). A RepNotify is not a third value here but an
 * {@code On Rep Notify} entry naming the variable.
 */
public enum VariableReplication {
    /** Each copy keeps its own. */
    NONE,
    /** Every client that has the entity — Unreal's {@code COND_None}. */
    WATCHERS,
    /** Only the client of the player who owns the entity — Unreal's {@code COND_OwnerOnly}. */
    OWNER
}
