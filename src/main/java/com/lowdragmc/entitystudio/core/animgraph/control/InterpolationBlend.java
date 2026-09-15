package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code EInterpolationBlend} ({@code AnimNode_LookAt.h:20-33}): the shape of Look At's
 * swing from one target to the next, over its interpolation time. The maths is Unreal's
 * {@code AlphaToBlendType} ({@code AnimNode_LookAt.cpp:67-80}).
 */
public enum InterpolationBlend {
    Linear,
    Cubic,
    Sinusoidal,
    EaseInOutExponent2,
    EaseInOutExponent3,
    EaseInOutExponent4,
    EaseInOutExponent5;

    /** The eased alpha for a linear one in {@code [0, 1]}. */
    public float apply(float alpha) {
        return switch (this) {
            case Linear -> alpha;
            // FMath::CubicInterp(0, 0, 1, 0, a): the Hermite step, -2a³ + 3a²
            case Cubic -> clamp01(alpha * alpha * (3f - 2f * alpha));
            case Sinusoidal -> clamp01((float) ((Math.sin(alpha * Math.PI - Math.PI / 2) + 1.0) / 2.0));
            case EaseInOutExponent2 -> easeInOut(alpha, 2f);
            case EaseInOutExponent3 -> easeInOut(alpha, 3f);
            case EaseInOutExponent4 -> easeInOut(alpha, 4f);
            case EaseInOutExponent5 -> easeInOut(alpha, 5f);
        };
    }

    /** {@code FMath::InterpEaseInOut(0, 1, alpha, exp)}: ease in to the middle, ease out from it. */
    private static float easeInOut(float alpha, float exp) {
        float eased = alpha < 0.5f
                ? (float) Math.pow(alpha * 2f, exp) * 0.5f
                : (1f - (float) Math.pow(1f - (alpha * 2f - 1f), exp)) * 0.5f + 0.5f;
        return clamp01(eased);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }
}
