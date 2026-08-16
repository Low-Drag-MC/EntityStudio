package com.lowdragmc.entitystudio.core.material;

/**
 * Material asset payload — the non-PBR subset EntityStudio supports (design doc 02 §1).
 * Texture fields hold logical texture names; how a name maps to an actual texture resource
 * is decided by the editor project / runtime loader, not here.
 *
 * @param baseColorTex logical base color texture name, empty = untextured;
 *                     the sentinel {@code "es:player_skin"} binds the player's own skin (09)
 * @param baseColor    RGBA multiplier
 * @param emissiveTex  logical emissive texture name, empty = none
 * @param emissive     RGB emissive factor
 */
public record MaterialData(
        String name,
        String baseColorTex,
        float[] baseColor,
        String emissiveTex,
        float[] emissive,
        AlphaMode alphaMode,
        float alphaCutoff,
        boolean doubleSided
) {
    public MaterialData {
        if (baseColor.length != 4) throw new IllegalArgumentException("baseColor must be RGBA");
        if (emissive.length != 3) throw new IllegalArgumentException("emissive must be RGB");
    }

    public static MaterialData defaultMaterial(String name) {
        return new MaterialData(name, "", new float[]{1, 1, 1, 1}, "", new float[]{0, 0, 0},
                AlphaMode.OPAQUE, 0.5f, false);
    }
}
