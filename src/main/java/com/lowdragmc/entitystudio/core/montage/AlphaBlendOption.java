package com.lowdragmc.entitystudio.core.montage;

/**
 * The shape of a blend's alpha over time — Unreal's {@code EAlphaBlendOption}, every formula
 * copied from {@code AlphaBlend.cpp:239} ({@code AlphaToBlendOption}) and
 * {@code UnrealMathUtility.h} ({@code InterpEaseInOut}, {@code InterpCircular*}, {@code InterpExpo*}).
 *
 * <p>{@code Custom} (a float curve asset) is deliberately not here: there is no curve asset for it
 * to point at, and a montage author picks from this list (doc 24 §4.9.1).
 */
public enum AlphaBlendOption {
    LINEAR,
    CUBIC,
    /** Unreal's default: {@code SmoothStep}, which is the same curve as {@link #CUBIC} on [0, 1]. */
    HERMITE_CUBIC,
    SINUSOIDAL,
    QUADRATIC_IN_OUT,
    CUBIC_IN_OUT,
    QUARTIC_IN_OUT,
    QUINTIC_IN_OUT,
    CIRCULAR_IN,
    CIRCULAR_OUT,
    CIRCULAR_IN_OUT,
    EXP_IN,
    EXP_OUT,
    EXP_IN_OUT;

    /** Unreal's {@code UE::Anim::DefaultBlendOption}. */
    public static final AlphaBlendOption DEFAULT = HERMITE_CUBIC;

    /**
     * The blended alpha for a linear alpha in [0, 1]. The result is clamped to [0, 1] the way
     * {@code AlphaToBlendOption} clamps every branch.
     */
    public float apply(float alpha) {
        float a = alpha;
        float result = switch (this) {
            case LINEAR -> a;
            case SINUSOIDAL -> (float) ((Math.sin(a * Math.PI - Math.PI / 2) + 1) / 2);
            // CubicInterp(P0=0, T0=0, P1=1, T1=0, a) collapses to the (-2a³ + 3a²) term
            case CUBIC -> 3f * a * a - 2f * a * a * a;
            case HERMITE_CUBIC -> a < 0f ? 0f : a >= 1f ? 1f : a * a * (3f - 2f * a);
            case QUADRATIC_IN_OUT -> easeInOut(a, 2f);
            case CUBIC_IN_OUT -> easeInOut(a, 3f);
            case QUARTIC_IN_OUT -> easeInOut(a, 4f);
            case QUINTIC_IN_OUT -> easeInOut(a, 5f);
            case CIRCULAR_IN -> circularIn(a);
            case CIRCULAR_OUT -> circularOut(a);
            case CIRCULAR_IN_OUT -> a < 0.5f ? circularIn(a * 2f) * 0.5f : circularOut(a * 2f - 1f) * 0.5f + 0.5f;
            case EXP_IN -> expIn(a);
            case EXP_OUT -> expOut(a);
            case EXP_IN_OUT -> a < 0.5f ? expIn(a * 2f) * 0.5f : expOut(a * 2f - 1f) * 0.5f + 0.5f;
        };
        return clamp01(result);
    }

    /** {@code FMath::InterpEaseInOut(0, 1, a, exp)}. */
    private static float easeInOut(float a, float exp) {
        if (a < 0.5f) {
            return (float) (Math.pow(a * 2f, exp) * 0.5f);
        }
        return (float) ((1f - Math.pow(1f - (a * 2f - 1f), exp)) * 0.5f + 0.5f);
    }

    private static float circularIn(float a) {
        return (float) -(Math.sqrt(1f - a * a) - 1f);
    }

    private static float circularOut(float a) {
        float b = a - 1f;
        return (float) Math.sqrt(1f - b * b);
    }

    private static float expIn(float a) {
        return a == 0f ? 0f : (float) Math.pow(2f, 10f * (a - 1f));
    }

    private static float expOut(float a) {
        return a == 1f ? 1f : (float) (-Math.pow(2f, -10f * a) + 1f);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    /** The option a file names, or {@code fallback} for a name from a newer or older build. */
    public static AlphaBlendOption parse(String name, AlphaBlendOption fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        for (AlphaBlendOption option : values()) {
            if (option.name().equalsIgnoreCase(name)) {
                return option;
            }
        }
        return fallback;
    }
}
