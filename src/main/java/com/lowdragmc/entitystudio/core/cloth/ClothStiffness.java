package com.lowdragmc.entitystudio.core.cloth;

/**
 * A stiffness as the solver uses it — UE's {@code FPBDStiffness} on its {@code FPBDWeightMap}: the authored 0..1 is not a
 * projection factor. It is first bent into {@code (1000^v - 1) / 999} and then raised to the substep's share of a
 * 60 Hz, two-iteration step, so the cloth feels the same at any frame rate or iteration count; 0.5 ends up near 0.06.
 *
 * <p>A mask picks one of sixteen precomputed values per particle or constraint, its weight truncated to sixteenths
 * (averaged over the constraint's particles first). Holds the sixteen; {@link #update} recomputes them, which costs
 * sixteen exponentials and allocates nothing.
 */
final class ClothStiffness {

    /** UE's {@code DefaultTableSize} */
    static final int TABLE = 16;
    /** UE's {@code ParameterFrequency}: 60 Hz at 2 iterations */
    static final float FREQUENCY = 120;
    /** UE's {@code DefaultParameterFitBase} */
    private static final float FIT_BASE = 1000;

    private static final float LOG_FIT_BASE = (float) Math.log(FIT_BASE);

    final float[] table = new float[TABLE];
    private boolean varies;

    /**
     * UE's {@code ApplyPBDValues} mapping ({@code PBDStiffness.h:115-162}).
     *
     * @param dt         the substep
     * @param iterations this frame's iterations per substep (1 for the long range attachments)
     */
    static float map(float value, float dt, int iterations) {
        float v = Math.clamp(value, 0f, 1f);
        if (v <= 1.0e-8f) {
            return 0;
        }
        if (v >= 1 - 1.0e-8f) {
            return 1;
        }
        float fit = (float) ((Math.exp(LOG_FIT_BASE * v) - 1) / (FIT_BASE - 1));
        float exponent = dt * FREQUENCY / iterations;
        return (float) (1 - Math.exp(Math.log(1 - fit) * exponent));
    }

    /** UE clamps the pair to [0, 1] before building the table; a mask only counts when the clamped ends differ. */
    void update(ClothWeightedValue value, float dt, int iterations) {
        float low = Math.clamp(value.low, 0f, 1f), high = Math.clamp(value.high, 0f, 1f);
        varies = Math.abs(high - low) > 1.0e-4f;
        for (int i = 0; i < TABLE; i++) {
            table[i] = map(low + i / (float) (TABLE - 1) * (high - low), dt, iterations);
        }
    }

    /** Without the stiffness mapping: UE's plain {@code FPBDWeightMap}, as tether scales use. */
    void updateLinear(float low, float high) {
        varies = Math.abs(high - low) > 1.0e-4f;
        for (int i = 0; i < TABLE; i++) {
            table[i] = low + i / (float) (TABLE - 1) * (high - low);
        }
    }

    /** @param indices the mask's sixteenths, or null for none */
    float get(byte[] indices, int i) {
        return varies && indices != null ? table[indices[i]] : table[0];
    }

    /** Whether it is zero everywhere, so the constraint it drives can be skipped. */
    boolean zero(byte[] indices) {
        return varies && indices != null ? table[0] == 0 && table[TABLE - 1] == 0 : table[0] == 0;
    }

    /** UE's {@code uint8(clamp(w, 0, 1) * 15)}, truncated, of the mean of the constraint's particles' clamped weights. */
    static byte quantise(float meanOfClamped) {
        return (byte) (int) (meanOfClamped * (TABLE - 1));
    }

    static float clamp01(float w) {
        return Math.clamp(w, 0f, 1f);
    }
}
