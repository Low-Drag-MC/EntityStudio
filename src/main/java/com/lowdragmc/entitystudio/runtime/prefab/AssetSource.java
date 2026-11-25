package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * Somewhere assets of some kinds come from: the editor's library, the asset files, code.
 *
 * <p>Hand back the same instance until the asset changes: callers notice an edit (a re-saved blueprint, script or input
 * action) by identity, so a fresh copy per call is an edit on every call.
 */
public interface AssetSource {

    /** The asset {@code ref} names, or null when this source has none of that kind. Never given a blank ref. */
    @Nullable
    <T> T find(ESAssetKind<T> kind, String ref);

    /**
     * {@link #find}, from what this source holds already: nothing looked at on disk to notice a change made behind its
     * back. For a caller asking again and again only to notice a re-save, which a save through the source shows at
     * once. The same as {@link #find} for a source that does not look.
     */
    @Nullable
    default <T> T findKnown(ESAssetKind<T> kind, String ref) {
        return find(kind, ref);
    }

    /**
     * Every reference this source answers for {@code kind} — for what is found by something other than its reference,
     * as a cue notify is found by its tag. None for a source that cannot list what it holds.
     */
    default List<String> refs(ESAssetKind<?> kind) {
        return List.of();
    }

    /**
     * Stops holding what this source handed out for {@code ref}: still handed out while anything else holds it, read
     * again once nothing does. Nothing, for a source that builds its assets in code.
     */
    default void release(ESAssetKind<?> kind, String ref) {}

    /** Holds what {@link #release} let go of again, if it is still around. */
    default void keep(ESAssetKind<?> kind, String ref) {}

    /**
     * Whether only a client's library asks this source: for what client code builds, which a server, an integrated one
     * included, must not see (the built-in player's blueprint, which editor code assembles).
     */
    default boolean isClientOnly() {
        return false;
    }

    /** A source of one kind. */
    static <T> AssetSource of(ESAssetKind<T> kind, Function<String, ? extends T> lookup) {
        return new AssetSource() {
            @Nullable
            @Override
            public <K> K find(ESAssetKind<K> asked, String ref) {
                return asked == kind ? asked.cast(lookup.apply(ref)) : null;
            }
        };
    }
}
