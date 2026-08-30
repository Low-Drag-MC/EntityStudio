package com.lowdragmc.entitystudio.core.animgraph;

/**
 * Resolves a blend profile asset name to a {@link BlendProfile} at bind time — the third of the
 * shared assets a graph can reference, beside {@link ClipResolver} and {@link BlendSpaceResolver}.
 *
 * <p>Resolved here rather than baked into the compiled graph for the reason the asset exists at all:
 * an upper-body mask is written once and used by several layers in several blueprints, and editing
 * it has to reach all of them without re-saving each one.
 */
@FunctionalInterface
public interface BlendProfileResolver {
    /** @return the profile for the given asset name, or {@code null} (recorded as a diagnostic). */
    BlendProfile resolve(String name);
}
