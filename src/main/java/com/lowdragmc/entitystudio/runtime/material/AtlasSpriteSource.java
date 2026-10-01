package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.resources.ResourceLocation;

/**
 * One sprite of a texture atlas — the block atlas, the armor trims sheet. The mesh's UVs, 0 to 1,
 * are mapped onto the sprite's rectangle, which is exactly what vanilla's
 * {@code TextureAtlasSprite.wrap} does to a model drawn with a sprite (an armor trim is drawn that
 * way). Unreal has no atlas; this is the Minecraft half of a texture reference.
 */
public final class AtlasSpriteSource extends ConfiguredTextureSource {

    public static final TextureSourceType<AtlasSpriteSource> TYPE = TextureSourceTypes.register(
            TextureSourceType.of("es:atlas_sprite", AtlasSpriteSource::new));

    /** The atlas's texture location — {@code minecraft:textures/atlas/blocks.png}. */
    @Configurable(name = "es.texture_source.atlas", tips = "es.texture_source.atlas.tip")
    private ResourceLocation atlas = ResourceLocation.withDefaultNamespace("textures/atlas/blocks.png");

    /** The sprite's name in that atlas — {@code minecraft:block/stone}. */
    @Configurable(name = "es.texture_source.sprite", tips = "es.texture_source.sprite.tip")
    private ResourceLocation sprite = ResourceLocation.withDefaultNamespace("block/stone");

    public AtlasSpriteSource() {
    }

    public AtlasSpriteSource(ResourceLocation atlas, ResourceLocation sprite) {
        this.atlas = atlas;
        this.sprite = sprite;
    }

    @Override
    public TextureSourceType<?> type() {
        return TYPE;
    }

    public ResourceLocation atlas() {
        return atlas;
    }

    public ResourceLocation sprite() {
        return sprite;
    }
}
