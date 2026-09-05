package com.lowdragmc.entitystudio.core.material;

/**
 * Material asset payload — the non-PBR subset EntityStudio supports (design doc 02 §1).
 * Texture fields hold logical texture names; how a name maps to an actual texture resource
 * is decided by the editor project / runtime loader, not here.
 *
 * @param baseColorTex logical base color texture name, empty = untextured;
 *                     the sentinel {@link #PLAYER_SKIN} binds the skin of whoever is wearing the mesh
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
    /**
     * The base color texture that means "the host's own player skin" rather than a file: a body
     * mapped on the 64×64 skin layout dresses in whatever skin the player wearing it has, and in the
     * default skin on anything that is not a player. Resolved by the client's {@code PlayerSkinTexture};
     * the codec carries it as the plain string it is.
     */
    public static final String PLAYER_SKIN = "es:player_skin";

    public MaterialData {
        if (baseColor.length != 4) throw new IllegalArgumentException("baseColor must be RGBA");
        if (emissive.length != 3) throw new IllegalArgumentException("emissive must be RGB");
    }

    /** Whether {@link #baseColorTex} is {@link #PLAYER_SKIN}. */
    public boolean usesPlayerSkin() {
        return PLAYER_SKIN.equals(baseColorTex);
    }

    /** This material with another base color texture. */
    public MaterialData withBaseColorTex(String texture) {
        return new MaterialData(name, texture, baseColor, emissiveTex, emissive, alphaMode, alphaCutoff, doubleSided);
    }

    public static MaterialData defaultMaterial(String name) {
        return new MaterialData(name, "", new float[]{1, 1, 1, 1}, "", new float[]{0, 0, 0},
                AlphaMode.OPAQUE, 0.5f, false);
    }
}
