package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * Remap, scale and bias, clamp, then ease — Unreal's {@code FInputScaleBiasClamp}
 * ({@code InputScaleBias.cpp:119-148}), the inner modifier of a {@link AlphaInputType#Float} alpha
 * and the only one of a {@link AlphaInputType#Curve} alpha.
 *
 * <p>Four stages, each behind its own switch and in Unreal's order:
 * <ol>
 *   <li>{@link #mapRange}: {@code [inRangeMin, inRangeMax] → [outRangeMin, outRangeMax]},
 *       <b>unclamped</b> — a value outside the in-range maps outside the out-range;</li>
 *   <li>{@code × scale + bias};</li>
 *   <li>{@link #clampResult}: into {@code [clampMin, clampMax]};</li>
 *   <li>{@link #interpResult}: {@code FInterpTo} towards the result at one of two speeds, the
 *       rising one when the target is above where the value was and the falling one otherwise —
 *       which is how "foot IK fades in slowly and snaps off" is written.</li>
 * </ol>
 *
 * <p>The easing is the one stage with memory, and the memory is <b>per graph instance</b>
 * ({@link State}) rather than on these settings: a compiled node is shared by every entity running
 * the blueprint, and Unreal's 5.8 split of the same struct into {@code Constants} + {@code State}
 * exists for exactly that reason.
 */
public final class InputScaleBiasClamp {

    @Configurable(name = "es.skeletal_control.map_range", tips = "es.skeletal_control.map_range.tips")
    public boolean mapRange = false;

    @Configurable(name = "es.skeletal_control.in_range_min", tips = "es.skeletal_control.in_range_min.tips")
    @ConfigNumber(range = {-1000, 1000}, wheel = 0.1)
    public float inRangeMin = 0f;

    @Configurable(name = "es.skeletal_control.in_range_max", tips = "es.skeletal_control.in_range_max.tips")
    @ConfigNumber(range = {-1000, 1000}, wheel = 0.1)
    public float inRangeMax = 1f;

    @Configurable(name = "es.skeletal_control.out_range_min", tips = "es.skeletal_control.out_range_min.tips")
    @ConfigNumber(range = {-1000, 1000}, wheel = 0.1)
    public float outRangeMin = 0f;

    @Configurable(name = "es.skeletal_control.out_range_max", tips = "es.skeletal_control.out_range_max.tips")
    @ConfigNumber(range = {-1000, 1000}, wheel = 0.1)
    public float outRangeMax = 1f;

    @Configurable(name = "es.skeletal_control.scale", tips = "es.skeletal_control.clamp_scale.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float scale = 1f;

    @Configurable(name = "es.skeletal_control.bias", tips = "es.skeletal_control.clamp_bias.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float bias = 0f;

    @Configurable(name = "es.skeletal_control.clamp_result", tips = "es.skeletal_control.clamp_result.tips")
    public boolean clampResult = false;

    @Configurable(name = "es.skeletal_control.clamp_min", tips = "es.skeletal_control.clamp_min.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float clampMin = 0f;

    @Configurable(name = "es.skeletal_control.clamp_max", tips = "es.skeletal_control.clamp_max.tips")
    @ConfigNumber(range = {-10, 10}, wheel = 0.1)
    public float clampMax = 1f;

    @Configurable(name = "es.skeletal_control.interp_result", tips = "es.skeletal_control.interp_result.tips")
    public boolean interpResult = false;

    @Configurable(name = "es.skeletal_control.interp_speed_increasing", tips = "es.skeletal_control.interp_speed_increasing.tips")
    @ConfigNumber(range = {0, 100}, wheel = 1)
    public float interpSpeedIncreasing = 10f;

    @Configurable(name = "es.skeletal_control.interp_speed_decreasing", tips = "es.skeletal_control.interp_speed_decreasing.tips")
    @ConfigNumber(range = {0, 100}, wheel = 1)
    public float interpSpeedDecreasing = 10f;

    /** The easing's memory, one per graph instance — Unreal's {@code FInputScaleBiasClampState}. */
    public static final class State {
        float interpolatedResult;
        boolean initialized;

        /** {@code Reinitialize}: the next value is taken as-is rather than eased from the last. */
        public void reinitialize() {
            initialized = false;
        }
    }

    /** {@code ApplyTo(Value, DeltaTime)}, with the memory handed in. */
    public float applyTo(State state, float value, float deltaSeconds) {
        float result = value;
        if (mapRange) {
            result = mappedRangeValueUnclamped(inRangeMin, inRangeMax, outRangeMin, outRangeMax, result);
        }
        result = result * scale + bias;
        if (clampResult) {
            result = result < clampMin ? clampMin : Math.min(result, clampMax);
        }
        if (interpResult) {
            if (state.initialized) {
                float speed = result >= state.interpolatedResult ? interpSpeedIncreasing : interpSpeedDecreasing;
                result = interpTo(state.interpolatedResult, result, deltaSeconds, speed);
            }
            state.interpolatedResult = result;
        }
        state.initialized = true;
        return result;
    }

    /**
     * {@code FMath::GetMappedRangeValueUnclamped}: {@code GetRangePct} then a lerp across the out
     * range. ⚠️ {@code GetRangePct} on an empty in-range does not divide by zero: it answers 1 for a
     * value at or past the end and 0 otherwise ({@code UnrealMathUtility.h}).
     */
    static float mappedRangeValueUnclamped(float inMin, float inMax, float outMin, float outMax, float value) {
        float divisor = inMax - inMin;
        float pct = Math.abs(divisor) < 1e-8f ? (value >= inMax ? 1f : 0f) : (value - inMin) / divisor;
        return outMin + (outMax - outMin) * pct;
    }

    /**
     * {@code FMath::FInterpTo}: move a fraction {@code dt × speed} of the way, arriving at once when
     * the speed is zero or the gap is already negligible.
     */
    static float interpTo(float current, float target, float deltaSeconds, float speed) {
        if (speed <= 0f) {
            return target;
        }
        float distance = target - current;
        if (distance * distance < 1e-8f) {
            return target;
        }
        float step = deltaSeconds * speed;
        float move = distance * (step < 0f ? 0f : Math.min(step, 1f));
        return current + move;
    }

    public void copyInto(InputScaleBiasClamp into) {
        into.mapRange = mapRange;
        into.inRangeMin = inRangeMin;
        into.inRangeMax = inRangeMax;
        into.outRangeMin = outRangeMin;
        into.outRangeMax = outRangeMax;
        into.scale = scale;
        into.bias = bias;
        into.clampResult = clampResult;
        into.clampMin = clampMin;
        into.clampMax = clampMax;
        into.interpResult = interpResult;
        into.interpSpeedIncreasing = interpSpeedIncreasing;
        into.interpSpeedDecreasing = interpSpeedDecreasing;
    }
}
