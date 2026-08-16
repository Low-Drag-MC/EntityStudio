package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;

/**
 * Resolves a blend space asset name to a {@link BlendSpace} at bind time — the clip-side
 * {@link ClipResolver} for the other shared asset a graph can reference.
 *
 * <p>Blend spaces resolve here rather than being baked into the compiled graph precisely because
 * they are shared: several blueprints (and, later, several weapon layers) point at one locomotion
 * set, and editing it has to reach all of them without re-saving each.
 */
@FunctionalInterface
public interface BlendSpaceResolver {
    /** @return the blend space for the given asset name, or {@code null} (recorded as a diagnostic). */
    BlendSpace resolve(String name);
}
