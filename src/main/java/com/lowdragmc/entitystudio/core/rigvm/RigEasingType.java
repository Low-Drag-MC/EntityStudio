package com.lowdragmc.entitystudio.core.rigvm;

/**
 * The shapes a value can go from nothing to all in: {@link #ease}. "In" starts slowly, "out" ends slowly, "in out"
 * does both.
 *
 * @implNote Unreal's {@code ERigVMAnimEasingType}, in its order, with the curves of the AHEasing library it uses.
 */
public enum RigEasingType {
    LINEAR,
    QUADRATIC_EASE_IN,
    QUADRATIC_EASE_OUT,
    QUADRATIC_EASE_IN_OUT,
    CUBIC_EASE_IN,
    CUBIC_EASE_OUT,
    CUBIC_EASE_IN_OUT,
    QUARTIC_EASE_IN,
    QUARTIC_EASE_OUT,
    QUARTIC_EASE_IN_OUT,
    QUINTIC_EASE_IN,
    QUINTIC_EASE_OUT,
    QUINTIC_EASE_IN_OUT,
    SINE_EASE_IN,
    SINE_EASE_OUT,
    SINE_EASE_IN_OUT,
    CIRCULAR_EASE_IN,
    CIRCULAR_EASE_OUT,
    CIRCULAR_EASE_IN_OUT,
    EXPONENTIAL_EASE_IN,
    EXPONENTIAL_EASE_OUT,
    EXPONENTIAL_EASE_IN_OUT,
    ELASTIC_EASE_IN,
    ELASTIC_EASE_OUT,
    ELASTIC_EASE_IN_OUT,
    BACK_EASE_IN,
    BACK_EASE_OUT,
    BACK_EASE_IN_OUT,
    BOUNCE_EASE_IN,
    BOUNCE_EASE_OUT,
    BOUNCE_EASE_IN_OUT;

    private static final float HALF_PI = (float) (Math.PI / 2);
    private static final float PI = (float) Math.PI;

    /**
     * Where along this shape a share of the way is.
     *
     * @param p how far through, from 0 to 1
     * @return how much of the whole that is: 0 at 0 and 1 at 1, and for the elastic and back shapes outside those
     *     on the way
     */
    public float ease(float p) {
        switch (this) {
            case QUADRATIC_EASE_IN:
                return p * p;
            case QUADRATIC_EASE_OUT:
                return -(p * (p - 2f));
            case QUADRATIC_EASE_IN_OUT:
                return p < 0.5f ? 2f * p * p : -2f * p * p + 4f * p - 1f;
            case CUBIC_EASE_IN:
                return p * p * p;
            case CUBIC_EASE_OUT: {
                float f = p - 1f;
                return f * f * f + 1f;
            }
            case CUBIC_EASE_IN_OUT: {
                if (p < 0.5f) {
                    return 4f * p * p * p;
                }
                float f = 2f * p - 2f;
                return 0.5f * f * f * f + 1f;
            }
            case QUARTIC_EASE_IN:
                return p * p * p * p;
            case QUARTIC_EASE_OUT: {
                float f = p - 1f;
                return f * f * f * (1f - p) + 1f;
            }
            case QUARTIC_EASE_IN_OUT: {
                if (p < 0.5f) {
                    return 8f * p * p * p * p;
                }
                float f = p - 1f;
                return -8f * f * f * f * f + 1f;
            }
            case QUINTIC_EASE_IN:
                return p * p * p * p * p;
            case QUINTIC_EASE_OUT: {
                float f = p - 1f;
                return f * f * f * f * f + 1f;
            }
            case QUINTIC_EASE_IN_OUT: {
                if (p < 0.5f) {
                    return 16f * p * p * p * p * p;
                }
                float f = 2f * p - 2f;
                return 0.5f * f * f * f * f * f + 1f;
            }
            case SINE_EASE_IN:
                return (float) Math.sin((p - 1f) * HALF_PI) + 1f;
            case SINE_EASE_OUT:
                return (float) Math.sin(p * HALF_PI);
            case SINE_EASE_IN_OUT:
                return 0.5f * (1f - (float) Math.cos(p * PI));
            case CIRCULAR_EASE_IN:
                return 1f - (float) Math.sqrt(1f - p * p);
            case CIRCULAR_EASE_OUT:
                return (float) Math.sqrt((2f - p) * p);
            case CIRCULAR_EASE_IN_OUT:
                return p < 0.5f
                        ? 0.5f * (1f - (float) Math.sqrt(1f - 4f * p * p))
                        : 0.5f * ((float) Math.sqrt(-(2f * p - 3f) * (2f * p - 1f)) + 1f);
            case EXPONENTIAL_EASE_IN:
                return p == 0f ? p : (float) Math.pow(2.0, 10.0 * (p - 1f));
            case EXPONENTIAL_EASE_OUT:
                return p == 1f ? p : 1f - (float) Math.pow(2.0, -10.0 * p);
            case EXPONENTIAL_EASE_IN_OUT:
                if (p == 0f || p == 1f) {
                    return p;
                }
                return p < 0.5f
                        ? 0.5f * (float) Math.pow(2.0, 20.0 * p - 10.0)
                        : -0.5f * (float) Math.pow(2.0, -20.0 * p + 10.0) + 1f;
            case ELASTIC_EASE_IN:
                return (float) (Math.sin(13.0 * HALF_PI * p) * Math.pow(2.0, 10.0 * (p - 1f)));
            case ELASTIC_EASE_OUT:
                return (float) (Math.sin(-13.0 * HALF_PI * (p + 1f)) * Math.pow(2.0, -10.0 * p)) + 1f;
            case ELASTIC_EASE_IN_OUT:
                return p < 0.5f
                        ? 0.5f * (float) (Math.sin(13.0 * HALF_PI * (2f * p)) * Math.pow(2.0, 10.0 * (2f * p - 1f)))
                        : 0.5f
                                * ((float) (Math.sin(-13.0 * HALF_PI * (2f * p - 1f + 1f))
                                                * Math.pow(2.0, -10.0 * (2f * p - 1f)))
                                        + 2f);
            case BACK_EASE_IN:
                return p * p * p - p * (float) Math.sin(p * PI);
            case BACK_EASE_OUT: {
                float f = 1f - p;
                return 1f - (f * f * f - f * (float) Math.sin(f * PI));
            }
            case BACK_EASE_IN_OUT: {
                if (p < 0.5f) {
                    float f = 2f * p;
                    return 0.5f * (f * f * f - f * (float) Math.sin(f * PI));
                }
                float f = 1f - (2f * p - 1f);
                return 0.5f * (1f - (f * f * f - f * (float) Math.sin(f * PI))) + 0.5f;
            }
            case BOUNCE_EASE_IN:
                return 1f - bounceOut(1f - p);
            case BOUNCE_EASE_OUT:
                return bounceOut(p);
            case BOUNCE_EASE_IN_OUT:
                return p < 0.5f ? 0.5f * (1f - bounceOut(1f - 2f * p)) : 0.5f * bounceOut(2f * p - 1f) + 0.5f;
            default:
                return p;
        }
    }

    private static float bounceOut(float p) {
        if (p < 4f / 11f) {
            return 121f * p * p / 16f;
        }
        if (p < 8f / 11f) {
            return 363f / 40f * p * p - 99f / 10f * p + 17f / 5f;
        }
        if (p < 9f / 10f) {
            return 4356f / 361f * p * p - 35442f / 1805f * p + 16061f / 1805f;
        }
        return 54f / 5f * p * p - 513f / 25f * p + 268f / 25f;
    }
}
