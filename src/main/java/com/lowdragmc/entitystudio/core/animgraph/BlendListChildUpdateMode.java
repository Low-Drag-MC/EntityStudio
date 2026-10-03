package com.lowdragmc.entitystudio.core.animgraph;

/**
 * What a blend list does with the poses it is not showing — Unreal's {@code EBlendListChildUpdateMode}
 * ({@code AnimNode_BlendListBase.h:23-33}), which replaced its {@code bResetChildOnActivation} flag in 5.6.
 */
public enum BlendListChildUpdateMode {
    /** A pose with no weight is not updated, and picks up where it froze when it comes back. */
    Default,
    /** A pose that comes back from no weight at all starts again from its beginning. */
    ResetChildOnActivate,
    /** Every pose is updated every frame, weighted or not, so none of them freezes. */
    AlwaysTickChildren
}
