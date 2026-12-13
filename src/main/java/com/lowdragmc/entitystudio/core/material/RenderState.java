package com.lowdragmc.entitystudio.core.material;

/**
 * The fixed-function half of a material — how its pixels meet the frame — resolved: what a
 * draw actually runs with.
 *
 * <p>Blend, two sided and cutoff are what Unreal lets a material instance override on top of its
 * parent ({@code FMaterialInstanceBasePropertyOverrides}: blend mode, two sided, opacity mask clip
 * value) and what Unity exposes as a URP material's surface options; back then front is HDRP's
 * surface option of that name. Depth test, depth write, output target and the like belong to the
 * shader, which knows what it is drawing.
 *
 * @param cutoff        the alpha under which a {@link BlendMode#CUTOUT} pixel is discarded
 * @param backThenFront a two-sided {@link BlendMode#TRANSLUCENT} pass drawn its back faces first, then its front
 *                      ones: a closed shell's near side over its far side, for a second draw call
 */
public record RenderState(BlendMode blend, boolean twoSided, float cutoff, boolean backThenFront) {

    public RenderState {
        if (blend == null) {
            throw new IllegalArgumentException("a render state has a blend mode");
        }
    }

    public RenderState(BlendMode blend, boolean twoSided, float cutoff) {
        this(blend, twoSided, cutoff, false);
    }
}
