package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/**
 * Somewhere assets of some kinds come from: the editor's library, the asset files, code.
 *
 * <p>⚠️ Hand back the same instance until the asset changes. Callers notice an edit by identity — a
 * re-saved blueprint, script or input action — so a fresh copy per call is an edit on every call.
 */
public interface AssetSource {

    /** The asset {@code ref} names, or null when this source has none of that kind. Never given a blank ref. */
    @Nullable
    <T> T find(ESAssetKind<T> kind, String ref);

    /**
     * Every reference this source answers for {@code kind} — for what is found by something other than its reference,
     * as a cue notify is found by its tag. None for a source that cannot list what it holds.
     */
    default List<String> refs(ESAssetKind<?> kind) {
        return List.of();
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
