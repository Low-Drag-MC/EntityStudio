package com.lowdragmc.entitystudio.client.material;

import net.minecraft.resources.ResourceLocation;

/**
 * A texture parameter as one draw samples it: a texture the texture manager owns, and the rectangle
 * of it the mesh's 0..1 UVs are mapped onto — the whole texture, or one sprite of an atlas (vanilla's
 * {@code SpriteCoordinateExpander}: {@code u0 + (u1 - u0) * u}). A shader reads the rectangle as
 * {@code <Parameter>Rect}.
 */
public record ResolvedTexture(ResourceLocation texture, float u0, float v0, float u1, float v1) {

    /** The whole of a texture. */
    public static ResolvedTexture of(ResourceLocation texture) {
        return new ResolvedTexture(texture, 0f, 0f, 1f, 1f);
    }

    public boolean isWhole() {
        return u0 == 0f && v0 == 0f && u1 == 1f && v1 == 1f;
    }
}
