package com.lowdragmc.entitystudio.core.material;

import org.jetbrains.annotations.Nullable;

/**
 * The parts of a {@link RenderState} a material chose to say — the rest is the shader's. Sparse
 * for the reason the parameter overrides are: a material that never spoke about two-sidedness
 * keeps following its shader when the shader's author changes their mind.
 */
public record RenderStateOverrides(
        @Nullable BlendMode blend,
        @Nullable Boolean twoSided,
        @Nullable Float cutoff,
        @Nullable Boolean backThenFront) {

    public static final RenderStateOverrides NONE = new RenderStateOverrides(null, null, null, null);

    public boolean isEmpty() {
        return blend == null && twoSided == null && cutoff == null && backThenFront == null;
    }

    /** These on top of the shader's defaults. */
    public RenderState apply(RenderState defaults) {
        return new RenderState(
                blend != null ? blend : defaults.blend(),
                twoSided != null ? twoSided : defaults.twoSided(),
                cutoff != null ? cutoff : defaults.cutoff(),
                backThenFront != null ? backThenFront : defaults.backThenFront());
    }

    /**
     * With this blend, or without an opinion when it equals the default — a value that matches the
     * shader is not an override, it is agreement, and storing it would stop following the shader.
     */
    public RenderStateOverrides withBlend(@Nullable BlendMode value, RenderState defaults) {
        return new RenderStateOverrides(
                value == null || value == defaults.blend() ? null : value, twoSided, cutoff, backThenFront);
    }

    public RenderStateOverrides withTwoSided(@Nullable Boolean value, RenderState defaults) {
        return new RenderStateOverrides(
                blend, value == null || value == defaults.twoSided() ? null : value, cutoff, backThenFront);
    }

    public RenderStateOverrides withCutoff(@Nullable Float value, RenderState defaults) {
        return new RenderStateOverrides(
                blend, twoSided, value == null || value == defaults.cutoff() ? null : value, backThenFront);
    }

    public RenderStateOverrides withBackThenFront(@Nullable Boolean value, RenderState defaults) {
        return new RenderStateOverrides(
                blend, twoSided, cutoff, value == null || value == defaults.backThenFront() ? null : value);
    }
}
