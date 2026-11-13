package com.lowdragmc.entitystudio.core.script;

/**
 * Where a script call runs at all. A script runs on every copy of its entity; these say which copies skip the call
 * — silently, as Unreal's {@code AActor::GetFunctionCallspace} absorbs them.
 */
public enum ScriptSide {

    /** Everywhere the script runs. */
    BOTH,

    /** Only where the copy has authority — Unreal's {@code BlueprintAuthorityOnly}. A client skips it. */
    AUTHORITY_ONLY,

    /** Not on a dedicated server, where nobody sees anything — Unreal's {@code BlueprintCosmetic}. */
    COSMETIC
}
