package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.resources.ResourceLocation;

/**
 * A texture the game's resource manager knows, by location — anything a resource pack supplies:
 * {@code minecraft:textures/misc/enchanted_glint_entity.png}, a vanilla armor layer, a mod's own
 * texture. Unreal's {@code UTexture2D} asset reference; what an imported texture is to a model, this
 * is to the game's own pictures.
 */
public final class GameTextureSource extends ConfiguredTextureSource {

    public static final TextureSourceType<GameTextureSource> TYPE =
            TextureSourceTypes.register(TextureSourceType.of("es:game_texture", GameTextureSource::new));

    @Configurable(name = "es.texture_source.location", tips = "es.texture_source.location.tip")
    private ResourceLocation location = ResourceLocation.withDefaultNamespace("textures/block/stone.png");
    /**
     * Linear filtering — what vanilla's blurred render types ask of theirs (the enchantment glint); off is its entities'
     * pixels.
     */
    @Configurable(name = "es.texture_source.blur", tips = "es.texture_source.blur.tip")
    private boolean blur;

    public GameTextureSource() {}

    public GameTextureSource(ResourceLocation location) {
        this.location = location;
    }

    public GameTextureSource(ResourceLocation location, boolean blur) {
        this.location = location;
        this.blur = blur;
    }

    @Override
    public TextureSourceType<?> type() {
        return TYPE;
    }

    public ResourceLocation location() {
        return location;
    }

    public boolean blur() {
        return blur;
    }
}
