package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Where the trees a tree links are found</b> — what stands for Unreal's {@code UStateTree*} on a Linked Asset state: the
 * asset, by its reference, asked for the tree it compiles to now each time (doc 52 §4.19.2). An asset compiled again is then
 * picked up by whatever links it, as Unreal's object is compiled in place (L.29).
 */
@FunctionalInterface
public interface StateTreeAssets {

    /** Nothing linked can be found — a tree no asset library holds. */
    StateTreeAssets NONE = ref -> null;

    /** The tree the asset {@code ref} compiles to now, or null: no such asset, or it does not compile. */
    @Nullable
    StateTree get(String ref);
}
