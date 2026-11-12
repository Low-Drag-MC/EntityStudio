package com.lowdragmc.entitystudio.core.material;

import java.util.function.Supplier;

/**
 * A kind of {@link TextureSource} — what the material editor's Source dropdown lists and what an
 * asset stores by id. Registered with {@link TextureSourceTypes}; the client says how it turns into
 * pixels separately ({@code client/material/TextureSourceResolvers}), because a kind is data both
 * sides read and drawing is a client consequence.
 *
 * @param <S> the instance class
 */
public final class TextureSourceType<S extends TextureSource> {

    private final String id;
    private final Supplier<S> factory;
    private final boolean unknown;

    private TextureSourceType(String id, Supplier<S> factory, boolean unknown) {
        this.id = id;
        this.factory = factory;
        this.unknown = unknown;
    }

    /** A type to hand to {@link TextureSourceTypes#register}. */
    public static <S extends TextureSource> TextureSourceType<S> of(String id, Supplier<S> factory) {
        return new TextureSourceType<>(id, factory, false);
    }

    /** A type for an id nobody registered — see {@link UnknownTextureSource}. Never registered, never offered. */
    static TextureSourceType<UnknownTextureSource> unknown(String id) {
        return new TextureSourceType<>(id, () -> new UnknownTextureSource(id), true);
    }

    /** The registry id, {@code namespace:path} — {@code es:player_skin}. Also what the asset file stores. */
    public String id() {
        return id;
    }

    public S create() {
        return factory.get();
    }

    /** Whether this stands in for a type this build does not have. */
    public boolean isUnknown() {
        return unknown;
    }

    /** The lang key of the type's display name: {@code es.texture_source.<namespace>.<path>}. */
    public String langKey() {
        return "es.texture_source." + id.replace(':', '.');
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public boolean equals(Object o) {
        return this == o
                || (o instanceof TextureSourceType<?> other && id.equals(other.id) && unknown == other.unknown);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
