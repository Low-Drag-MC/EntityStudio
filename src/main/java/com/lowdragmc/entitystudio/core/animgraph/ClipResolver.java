package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.Clip;

/**
 * Resolves a clip asset name to a {@link Clip} at bind time. Injected by the caller —
 * the editor backs it with its asset lookup, a future runtime with its own registry;
 * core knows neither (same late-binding split as {@code ClipBinding}).
 */
@FunctionalInterface
public interface ClipResolver {
    /** @return the clip for the given asset name, or {@code null} if absent (recorded as a binding diagnostic). */
    Clip resolve(String name);
}
