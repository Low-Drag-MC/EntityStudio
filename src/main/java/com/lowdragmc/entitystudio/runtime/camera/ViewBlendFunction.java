package com.lowdragmc.entitystudio.runtime.camera;

/**
 * How a view moves from one camera to the next over a blend: the share of the way it has gone at each point of the
 * blend's time.
 *
 * @implNote Unreal's {@code EViewTargetBlendFunction}, by {@code FViewTargetTransitionParams::GetBlendAlpha}. Its
 *     {@code VTBlend_PreBlended} (a game camera that blends by itself) has nothing to stand for here.
 */
public enum ViewBlendFunction {
    /** At an even pace. */
    LINEAR,
    /** Sets off gently and settles gently, by a fixed amount. */
    CUBIC,
    /** Sets off slowly and arrives at full pace; the exponent says how slowly. */
    EASE_IN,
    /** Sets off at full pace and slows into the new view; the exponent says how much. */
    EASE_OUT,
    /** Sets off slowly and slows into the new view; the exponent says how much. */
    EASE_IN_OUT;

    /**
     * @param time     0..1 of the blend's time gone
     * @param exponent the shape of the ease, for the three that have one
     * @return 0..1 of the way to the new view
     */
    public float alpha(float time, float exponent) {
        float t = Math.clamp(time, 0f, 1f);
        return switch (this) {
            case LINEAR -> t;
            // FMath::CubicInterp(0, 0, 1, 0, t)
            case CUBIC -> t * t * (3f - 2f * t);
            case EASE_IN -> (float) Math.pow(t, exponent);
            case EASE_OUT -> (float) Math.pow(t, Math.abs(exponent) < 1e-8f ? 1f : 1f / exponent);
            // FMath::InterpEaseInOut: an ease in to the middle, an ease out after it
            case EASE_IN_OUT ->
                t < 0.5f
                        ? 0.5f * (float) Math.pow(2f * t, exponent)
                        : 1f - 0.5f * (float) Math.pow(2f * (1f - t), exponent);
        };
    }
}
