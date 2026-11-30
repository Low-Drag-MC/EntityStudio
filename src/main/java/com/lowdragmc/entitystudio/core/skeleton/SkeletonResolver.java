package com.lowdragmc.entitystudio.core.skeleton;

import org.jetbrains.annotations.Nullable;

/**
 * Resolves a skeleton asset reference to a {@link Skeleton} at bind time, used for cross-skeleton retargeting and
 * compatible-skeleton blend profile lookup (doc 23). Lives in {@code core.skeleton} so clip, montage and animgraph
 * layers can all consume it without upward dependencies.
 */
@FunctionalInterface
public interface SkeletonResolver {
    SkeletonResolver NONE = ref -> null;

    @Nullable
    Skeleton resolve(String ref);
}
