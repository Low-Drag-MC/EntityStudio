package com.lowdragmc.entitystudio.core.material;

/**
 * How a material's pixels meet what is already drawn — Unreal's {@code EBlendMode} and Unity's
 * surface type, at the size Minecraft can honour (design doc 26 §C).
 *
 * <p>Part of a material's <b>render state</b>: declared with a default by the shader, and one of
 * the few things a material may override (Unreal's {@code FMaterialInstanceBasePropertyOverrides}
 * lets an instance change the blend mode, two-sidedness and the opacity mask clip value, and
 * nothing else about the pipeline; this follows that line).
 */
public enum BlendMode {
    /** Alpha is ignored; every pixel lands. */
    OPAQUE,
    /** Pixels under the material's cutoff are discarded, the rest land opaque — glTF's MASK. */
    CUTOUT,
    /** Alpha blends over what is behind, drawn in the translucent pass — glTF's BLEND. */
    TRANSLUCENT,
    /** Added to what is behind: glows, holograms. */
    ADDITIVE
}
