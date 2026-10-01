package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of {@link TextureSourceType}s — every kind of pixel source a texture parameter can be
 * bound to, the built-in ones included (design doc 48 §5.1). An add-on registers its own from common
 * setup and a resolver for it on the client; nothing in the material system names a kind.
 *
 * <p>Registering the same type twice is a no-op, so a type's own static initialiser and a bootstrap may
 * both register it in either order. The ordered list is what the editor's dropdown shows.
 */
public final class TextureSourceTypes {

    private static final Map<String, TextureSourceType<?>> BY_ID = new ConcurrentHashMap<>();
    private static final List<TextureSourceType<?>> ORDERED = new CopyOnWriteArrayList<>();

    private TextureSourceTypes() {
    }

    /**
     * Registers a type. Registering the same one again is a no-op.
     *
     * @throws IllegalArgumentException for an unknown stand-in, which is never registered
     * @throws IllegalStateException for another type under an id already taken
     */
    public static <S extends TextureSource> TextureSourceType<S> register(TextureSourceType<S> type) {
        if (type.isUnknown()) {
            throw new IllegalArgumentException("the stand-in for '" + type.id() + "' cannot be registered");
        }
        // the built-ins first, whoever registers first — the editor's dropdown is in registration order
        BuiltinTextureSources.bootstrap();
        TextureSourceType<?> existing = BY_ID.putIfAbsent(type.id(), type);
        if (existing == null) {
            ORDERED.add(type);
        } else if (existing != type) {
            throw new IllegalStateException("texture source type '" + type.id() + "' is already registered");
        }
        return type;
    }

    @Nullable
    public static TextureSourceType<?> byId(String id) {
        BuiltinTextureSources.bootstrap();
        return BY_ID.get(id);
    }

    /**
     * A fresh source of the kind an asset named, with its saved settings — or an
     * {@link UnknownTextureSource} holding them unchanged when this build has no such kind, so
     * saving the asset again does not lose them.
     */
    public static TextureSource create(String id, CompoundTag config) {
        TextureSourceType<?> type = byId(id);
        TextureSource source = type == null ? new UnknownTextureSource(id) : type.create();
        source.load(config.copy());
        return source;
    }

    /** Every registered type, in registration order. */
    public static Collection<TextureSourceType<?>> all() {
        BuiltinTextureSources.bootstrap();
        return Collections.unmodifiableList(ORDERED);
    }
}
