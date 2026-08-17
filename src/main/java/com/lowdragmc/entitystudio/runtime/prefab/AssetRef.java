package com.lowdragmc.entitystudio.runtime.prefab;

import com.mojang.serialization.Codec;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to a library asset — a mesh, a material, a clip, a skeleton, a blueprint, a prefab.
 *
 * <p>A wrapper around the one string it has always been (a serialized {@code IResourcePath}, or a
 * bare display name in a tree written before that was the case). <b>The wrapper is the point:</b>
 * LDLib2 picks inspector widgets by field <i>type</i> — {@code ConfiguratorAccessors.findByType},
 * memoized forever — so a bare {@code String} field can only ever get the plain text box. The only
 * way to make an asset picker appear from an annotation is to give the field a type of its own; the
 * alternative, registering a high-priority accessor for {@code String.class}, would hijack every
 * string field in every mod in the game.
 *
 * <p>Immutable, because the accessor replaces the whole value rather than mutating it — which is
 * also what makes it safe to hand the same instance to a copy.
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
