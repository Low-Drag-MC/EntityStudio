package com.lowdragmc.entitystudio.core.material;

/**
 * The fixed-function half of a material — how its pixels meet the frame — resolved: what a
 * draw actually runs with.
 *
 * <p>Three things, on purpose. They are what Unreal lets a material instance override on top of
 * its parent ({@code FMaterialInstanceBasePropertyOverrides}: blend mode, two sided, opacity mask
 * clip value) and what Unity exposes as a URP material's surface options. Depth test, depth write,
 * output target and the like belong to the shader, which knows what it is drawing.
 *
 * @param cutoff the alpha under which a {@link BlendMode#CUTOUT} pixel is discarded
 */
public record RenderState(BlendMode blend, boolean twoSided, float cutoff) {

    public RenderState {
        if (blend == null) {
            throw new IllegalArgumentException("a render state has a blend mode");
        }
    }
}
