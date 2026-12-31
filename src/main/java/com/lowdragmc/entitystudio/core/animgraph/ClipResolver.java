package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.Clip;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves a clip asset name to a {@link Clip} at bind time. Injected by the caller, which owns the asset lookup; core
 * knows none (the same late-binding split as {@code ClipBinding}).
 */
@FunctionalInterface
public interface ClipResolver {
    /** @return the clip for the given asset name, or {@code null} if absent (recorded as a binding diagnostic). */
    Clip resolve(String name);

    /**
     * Whether the clip was saved again since the name resolved to {@code held}, null for nothing. Asked again and again;
     * no from a resolver that cannot tell.
     */
    default boolean savedAgain(String name, @Nullable Clip held) {
        return false;
    }
}
