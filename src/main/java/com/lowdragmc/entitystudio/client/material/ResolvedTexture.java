package com.lowdragmc.entitystudio.client.material;

import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;

/**
 * A texture parameter as one draw samples it: a texture the texture manager owns, the rectangle of it
 * the mesh's 0..1 UVs are mapped onto — the whole texture, or one sprite of an atlas (vanilla's
 * {@code SpriteCoordinateExpander}: {@code u0 + (u1 - u0) * u}) — and how it is filtered. A shader
 * reads the rectangle as {@code <Parameter>Rect}.
 */
public record ResolvedTexture(ResourceLocation texture, float u0, float v0, float u1, float v1, Filter filter) {

    /**
     * How the texture is filtered when it is sampled. Vanilla sets a texture's filter each time a render
     * type uses it ({@code TextureStateShard}); a source that knows what its texture wants says so here,
     * and one that does not leaves the texture as it was made.
     */
    public enum Filter {
        AS_IS,
        NEAREST,
        LINEAR
    }

    /** The whole of a texture, filtered as it was made. */
    public static ResolvedTexture of(ResourceLocation texture) {
        return new ResolvedTexture(texture, 0f, 0f, 1f, 1f, Filter.AS_IS);
    }

    /** The whole of a texture, filtered as asked. */
    public static ResolvedTexture of(ResourceLocation texture, Filter filter) {
        return new ResolvedTexture(texture, 0f, 0f, 1f, 1f, filter);
    }

    public boolean isWhole() {
        return u0 == 0f && v0 == 0f && u1 == 1f && v1 == 1f;
    }

    /** The texture, with its filter set as this asks — before it is bound for a draw. */
    public AbstractTexture prepare(TextureManager textures) {
        AbstractTexture made = textures.getTexture(texture);
        if (filter != Filter.AS_IS) {
            made.setFilter(filter == Filter.LINEAR, false);
        }
        return made;
    }
}
