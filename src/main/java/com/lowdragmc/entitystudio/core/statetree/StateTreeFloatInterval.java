package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A range of numbers</b> — Unreal's {@code FFloatInterval} ({@code TInterval<float>}, {@code Math/Interval.h}): a lower and
 * an upper bound, valid while the lower is not above the upper. What Make Interval works out, and what a Float Input
 * consideration maps its input through. A new one is not valid, as Unreal's: the lower bound the largest number, the upper the
 * lowest.
 */
@StateTreeStruct
public final class StateTreeFloatInterval {

    @Configurable(name = "es.state_tree.property.min")
    public float min = Float.MAX_VALUE;
    @Configurable(name = "es.state_tree.property.max")
    public float max = -Float.MAX_VALUE;

    public StateTreeFloatInterval() {
    }

    public StateTreeFloatInterval(float min, float max) {
        this.min = min;
        this.max = max;
    }

    /** Unreal's {@code Size}. */
    public float size() {
        return max - min;
    }

    /** Unreal's {@code IsValid}: the lower bound not above the upper. */
    public boolean isValid() {
        return min <= max;
    }

    /** Unreal's {@code Contains}: valid, and {@code x} within both bounds. */
    public boolean contains(float x) {
        return isValid() && x >= min && x <= max;
    }

    /** Unreal's {@code Interpolate}: {@code alpha} of the way from the lower bound to the upper; 0 when not valid. */
    public float interpolate(float alpha) {
        return isValid() ? min + alpha * size() : 0.0f;
    }

    /** Unreal's {@code Clamp}: {@code x} kept within the bounds; 0 when not valid. */
    public float clamp(float x) {
        return isValid() ? Math.max(min, Math.min(x, max)) : 0.0f;
    }

    /**
     * Unreal's {@code GetRangePct} ({@code UnrealMathUtility.h:1054-1066}): how far {@code x} is from the lower bound to the
     * upper, not clamped; for bounds about the same, 1 at or past the upper and 0 before; 0 when not valid.
     */
    public float getRangePct(float x) {
        if (!isValid()) {
            return 0.0f;
        }
        float divisor = max - min;
        if (Math.abs(divisor) <= 1.e-8f) {
            return x >= max ? 1.0f : 0.0f;
        }
        return (x - min) / divisor;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StateTreeFloatInterval other && min == other.min && max == other.max;
    }

    @Override
    public int hashCode() {
        return 31 * Float.hashCode(min) + Float.hashCode(max);
    }

    /** Unreal's {@code GetIntervalText} ({@code StateTreeNodeDescriptionHelpers.cpp:95-124}): {@code [min, max]}. */
    @Override
    public String toString() {
        return "[" + StateTreeText.number(min, 1, 2) + ", " + StateTreeText.number(max, 1, 2) + "]";
    }
}
