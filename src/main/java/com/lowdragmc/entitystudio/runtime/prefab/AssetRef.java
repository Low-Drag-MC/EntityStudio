package com.lowdragmc.entitystudio.runtime.prefab;

import com.mojang.serialization.Codec;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to a library asset — a mesh, a material, a clip, a skeleton, a blueprint, a prefab.
 *
 * <p>A wrapper around one string (a serialized {@code IResourcePath}, or a bare display name in an older tree), and the
 * wrapper is the point: LDLib2 picks inspector widgets by field type ({@code ConfiguratorAccessors.findByType},
 * memoized forever), so a bare {@code String} field only ever gets the plain text box. Registering a high-priority
 * accessor for {@code String.class} instead would hijack every string field in every mod in the game.
 *
 * <p>Immutable, because the accessor replaces the whole value rather than mutating it, which also makes it safe to
 * hand the same instance to a copy.
 *
 * @param ref the raw reference; empty means "unassigned", never null
 */
public record AssetRef(String ref) {

    public static final AssetRef EMPTY = new AssetRef("");

    /** Serializes as a bare string, so the NBT is one tag and not a wrapper object. */
    public static final Codec<AssetRef> CODEC = Codec.STRING.xmap(AssetRef::new, AssetRef::ref);

    public AssetRef {
        if (ref == null) {
            ref = "";
        }
    }

    public static AssetRef of(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? EMPTY : new AssetRef(ref);
    }

    public boolean isEmpty() {
        return ref.isEmpty();
    }

    @Override
    public String toString() {
        return ref;
    }
}
