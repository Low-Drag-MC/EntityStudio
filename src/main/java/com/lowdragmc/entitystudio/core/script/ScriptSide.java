package com.lowdragmc.entitystudio.core.script;

/**
 * Where a script call runs at all. A script runs on every copy of its entity; these say which copies skip
 * the call — silently, as Unreal absorbs them ({@code Actor.cpp:5486-5487}, {@code :5533-5538}).
 */
public enum ScriptSide {

    /** Everywhere the script runs. */
    BOTH,

    /** Only where the copy has authority — Unreal's {@code BlueprintAuthorityOnly}. A client skips it. */
    AUTHORITY_ONLY,

    /** Not on a dedicated server, where nobody sees anything — Unreal's {@code BlueprintCosmetic}. */
    COSMETIC
}
