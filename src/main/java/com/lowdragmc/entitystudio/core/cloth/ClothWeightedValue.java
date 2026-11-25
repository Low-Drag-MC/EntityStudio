package com.lowdragmc.entitystudio.core.cloth;

/**
 * A parameter a mask can vary over the cloth — UE's {@code FChaosClothWeightedValue}: a particle painted 0 gets
 * {@link #low}, painted 1 gets {@link #high}. Without an enabled mask for its target only {@code low} counts; with one,
 * a pair whose two ends are equal ignores it too (UE's {@code HasWeightMap}). Low may exceed High, which inverts the
 * mask.
 */
public final class ClothWeightedValue {

    public float low;
    public float high;

    public ClothWeightedValue(float low, float high) {
        this.low = low;
        this.high = high;
    }

    public ClothWeightedValue set(float low, float high) {
        this.low = low;
        this.high = high;
        return this;
    }

    public ClothWeightedValue set(ClothWeightedValue other) {
        return set(other.low, other.high);
    }

    /**
     * UE's {@code FPBDFlatWeightMapView}: continuous, neither quantised nor clamped — what masses, max distances and
     * backstops read.
     *
     * @param weights the target's mask, or null for none
     */
    float value(float[] weights, int particle) {
        return weights != null && varies() ? low + (high - low) * weights[particle] : low;
    }

    /** Whether a mask changes anything: UE's {@code |High - Low| > KINDA_SMALL_NUMBER}. */
    boolean varies() {
        return Math.abs(high - low) > 1.0e-4f;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ClothWeightedValue other
                && Float.compare(low, other.low) == 0
                && Float.compare(high, other.high) == 0;
    }

    @Override
    public int hashCode() {
        return 31 * Float.hashCode(low) + Float.hashCode(high);
    }

    @Override
    public String toString() {
        return "{" + low + ", " + high + "}";
    }
}
