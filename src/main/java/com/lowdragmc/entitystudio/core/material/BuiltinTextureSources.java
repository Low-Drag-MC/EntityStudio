package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;

/**
 * The texture sources that have no settings — the ones {@code core}'s own built-in materials bind,
 * which is why they live here rather than with the configured kinds in {@code runtime/material}.
 * They are registered like any other kind and resolved like any other kind: the material system has
 * no branch for them (design doc 48 §5.1).
 */
public final class BuiltinTextureSources {

    private BuiltinTextureSources() {
    }

    /**
     * The skin of whoever is wearing the mesh — a player's own on a player, the local player's on
     * anything else, so the same prefab on a mob or in the editor shows the person looking.
     */
    public static final TextureSourceType<Fixed> PLAYER_SKIN = fixed("es:player_skin");

    /**
     * The picture of the World UI on the renderer's own object — the mesh shows the interface, as an
     * Unreal widget render target on a material does.
     */
    public static final TextureSourceType<Fixed> WORLD_UI = fixed("es:world_ui");

    /**
     * Plain white — a material whose colour is its {@code Tint} alone, as an Unreal material with a
     * constant for its base colour: a reticle a script turns green or red.
     */
    public static final TextureSourceType<Fixed> WHITE = fixed("es:white");

    /** Touches this class, so the three are registered before anything reads an asset. */
    public static void bootstrap() {
    }

    private static TextureSourceType<Fixed> fixed(String id) {
        return TextureSourceTypes.register(TextureSourceType.of(id, () -> new Fixed(id)));
    }

    /** A source whose kind is the whole of what it says. */
    public static final class Fixed extends TextureSource {

        private final String typeId;

        private Fixed(String typeId) {
            this.typeId = typeId;
        }

        /** Only ever made by its own registered type's factory, so the lookup always finds that type. */
        @Override
        public TextureSourceType<?> type() {
            return TextureSourceTypes.byId(typeId);
        }

        @Override
        public CompoundTag save() {
            return new CompoundTag();
        }

        @Override
        public void load(CompoundTag tag) {
        }
    }
}
