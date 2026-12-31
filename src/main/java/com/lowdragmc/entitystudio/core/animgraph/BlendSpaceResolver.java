package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves a blend space asset name to a {@link BlendSpace} at bind time — {@link ClipResolver}'s counterpart for the
 * other shared asset a graph can reference.
 *
 * <p>Resolved here rather than baked into the compiled graph because blend spaces are shared: several blueprints point
 * at one locomotion set, and editing it has to reach all of them without re-saving each.
 */
@FunctionalInterface
public interface BlendSpaceResolver {
    /** @return the blend space for the given asset name, or {@code null} (recorded as a diagnostic). */
    BlendSpace resolve(String name);

    /** As {@link ClipResolver#savedAgain}. */
    default boolean savedAgain(String name, @Nullable BlendSpace held) {
        return false;
    }
}
