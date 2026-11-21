package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.ik.SpringInterp;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Values that go on from frame to frame: sums and products kept running, values that follow a target, the value a
 * while ago, clocks, noise and chance.
 *
 * <p>Each remembers where it has got to, in a state of its own for each place it stands in a graph. All but the
 * spring dampers are worked out when something reads them and move on once a run however many read them
 * ({@link RigUnit#varying}); none moves on in a frame nothing reads it in.
 *
 * @implNote Unreal's {@code RigVMFunction_Accumulate}, {@code _AlphaInterp}, {@code _DeltaFromPrevious},
 *     {@code _Kalman}, {@code _TimeOffset}, {@code _Timeline}, {@code _Verlet}, {@code _Noise}, {@code _Random} and
 *     {@code _SpringMath}, node for node, and Control Rig's {@code RigUnit_SpringInterp} (the three Spring
 *     Interpolate nodes, which ask nothing of a rig). What differs on purpose:
 *     <ul>
 *       <li>Spring Interpolate of a vector gives its velocity; there that pin is never written.</li>
 *       <li>Critical Spring Damp changes the value and velocity wired to it there; here it takes them in and
 *           gives the new ones out, to be written back where they are kept.</li>
 *       <li>Accumulate Mul of transforms, integrating over time, starts the place of its factor from one, one,
 *           one there; here from nothing, as the factor of a place that does not move is.</li>
 *       <li>Alpha Interpolate of a vector runs its three numbers through one remembered value there, so that
 *           each follows the last; here each has its own.</li>
 *       <li>Value Over Time, asked for further back than the newest value it remembers, there gives the value
 *           one remembered step older than the time asked for, and with only one value remembered goes on in a
 *           straight line past it; here it is the value at the time asked for, and the oldest there is when
 *           that is not far enough back.</li>
 *     </ul>
 */
public final class RigSimulationUnits {

    private RigSimulationUnits() {}

    private static final String ACCUMULATE = "Simulation|Accumulate";
    private static final String TIME = "Simulation|Time";
    private static final String SPRINGS = "Simulation|Springs";
    private static final String DAMP = "Math|Damp";
    private static final String NOISE = "Math|Noise";
    private static final String RANDOM = "Math|Random";
    private static final float SMALL = 1e-8f;

    private static float clamp01(float value) {
        return value < 0f ? 0f : Math.min(value, 1f);
    }

    /** One over e to a power, near enough: what a value that closes on a target by a share a second has left. */
    static float invExp(float x) {
        return 1f / (1f + 1.00746054f * x + 0.45053901f * x * x + 0.25724632f * x * x * x);
    }

    // ---------------------------------------------------------------------------------------------- accumulate

    /** What an accumulator of a number remembers. */
    public static final class FloatState {
        boolean initialized;
        float value;
    }

    /** What an accumulator of a vector remembers. */
    public static final class VectorState {
        boolean initialized;
        final Vector3f value = new Vector3f();
    }

    /** What an accumulator of a rotation remembers. */
    public static final class QuatState {
        boolean initialized;
        final Quaternionf value = new Quaternionf();
        final Quaternionf scratch = new Quaternionf();
    }

    /** What an accumulator of a transform remembers. */
    public static final class TransformState {
        boolean initialized;
        final Trs value = new Trs();
        final Trs scratch = new Trs();
    }

    /**
     * A sum kept running: each time, the increment more than the last.
     *
     * @param initialValue       what it starts from; the first answer is already this and the increment
     * @param integrateDeltaTime whether the increment is an amount a second, rather than an amount each time
     */
    @RigUnit(
            id = "sim.accumulate_add_float",
            name = "Accumulate Add (Float)",
            category = ACCUMULATE,
            keywords = "sum,integrate,counter",
            pure = true,
            varying = true)
    public static float accumulateAdd(
            float increment,
            float initialValue,
            boolean integrateDeltaTime,
            @RigUnit.State FloatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value = initialValue;
        }
        state.value += integrateDeltaTime ? increment * clock.deltaTime() : increment;
        return state.value;
    }

    /**
     * A sum of vectors kept running.
     *
     * @param initialValue       what it starts from
     * @param integrateDeltaTime whether the increment is an amount a second, rather than an amount each time
     */
    @RigUnit(
            id = "sim.accumulate_add_vector",
            name = "Accumulate Add (Vector)",
            category = ACCUMULATE,
            keywords = "sum,integrate",
            pure = true,
            varying = true)
    public static void accumulateAddVector(
            Vector3fc increment,
            Vector3fc initialValue,
            boolean integrateDeltaTime,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        float scale = integrateDeltaTime ? clock.deltaTime() : 1f;
        state.value.add(increment.x() * scale, increment.y() * scale, increment.z() * scale);
        result.set(state.value);
    }

    /**
     * A product kept running: each time, the last multiplied by the multiplier.
     *
     * @param initialValue       what it starts from
     * @param integrateDeltaTime whether the multiplier is what it grows by in a second, rather than each time
     */
    @RigUnit(
            id = "sim.accumulate_mul_float",
            name = "Accumulate Mul (Float)",
            category = ACCUMULATE,
            keywords = "product,grow",
            pure = true,
            varying = true)
    public static float accumulateMul(
            @RigUnit.Pin(value = "1") float multiplier,
            @RigUnit.Pin(value = "1") float initialValue,
            boolean integrateDeltaTime,
            @RigUnit.State FloatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value = initialValue;
        }
        state.value *= integrateDeltaTime ? 1f + (multiplier - 1f) * clock.deltaTime() : multiplier;
        return state.value;
    }

    /**
     * A product of vectors kept running, number by number.
     *
     * @param initialValue       what it starts from
     * @param integrateDeltaTime whether the multiplier is what it grows by in a second, rather than each time
     */
    @RigUnit(
            id = "sim.accumulate_mul_vector",
            name = "Accumulate Mul (Vector)",
            category = ACCUMULATE,
            keywords = "product,grow",
            pure = true,
            varying = true)
    public static void accumulateMulVector(
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc multiplier,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc initialValue,
            boolean integrateDeltaTime,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        float t = integrateDeltaTime ? clock.deltaTime() : 1f;
        state.value.mul(1f + (multiplier.x() - 1f) * t, 1f + (multiplier.y() - 1f) * t, 1f + (multiplier.z() - 1f) * t);
        result.set(state.value);
    }

    /**
     * A rotation kept turning: each time, the last turned by the multiplier.
     *
     * @param initialValue       what it starts from
     * @param flipOrder          whether the multiplier turns what is there in the rig's space, rather than being
     *                           done in the space what is there has turned to
     * @param integrateDeltaTime whether the multiplier is the turn of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_mul_quat",
            name = "Accumulate Mul (Quaternion)",
            category = ACCUMULATE,
            keywords = "spin,rotate",
            pure = true,
            varying = true)
    public static void accumulateMulQuat(
            Quaternionfc multiplier,
            Quaternionfc initialValue,
            boolean flipOrder,
            boolean integrateDeltaTime,
            @RigUnit.Out Quaternionf result,
            @RigUnit.State QuatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        Quaternionf factor = state.scratch.set(multiplier);
        if (integrateDeltaTime) {
            factor.identity().slerp(multiplier, clock.deltaTime());
        }
        if (flipOrder) {
            factor.mul(state.value, state.value);
        } else {
            state.value.mul(factor);
        }
        result.set(state.value);
    }

    /**
     * A transform kept moving: each time, the last with the multiplier applied.
     *
     * @param initialValue       what it starts from
     * @param flipOrder          whether the multiplier is applied first and what is there after it, rather than
     *                           the other way
     * @param integrateDeltaTime whether the multiplier is the change of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_mul_transform",
            name = "Accumulate Mul (Transform)",
            category = ACCUMULATE,
            pure = true,
            varying = true)
    public static void accumulateMulTransform(
            Trs multiplier,
            Trs initialValue,
            boolean flipOrder,
            boolean integrateDeltaTime,
            @RigUnit.Out Trs result,
            @RigUnit.State TransformState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        Trs factor = state.scratch.set(multiplier);
        if (integrateDeltaTime) {
            float t = clock.deltaTime();
            factor.translation.mul(t);
            factor.rotation.identity().slerp(multiplier.rotation, t);
            factor.scale.set(
                    1f + (multiplier.scale.x - 1f) * t,
                    1f + (multiplier.scale.y - 1f) * t,
                    1f + (multiplier.scale.z - 1f) * t);
        }
        if (flipOrder) {
            // the factor first, then what is there
            state.value.mul(state.value, factor);
        } else {
            state.value.mul(factor, state.value);
        }
        result.set(state.value);
    }

    /**
     * A number that closes on a target: each time, a share of what is left.
     *
     * @param initialValue       what it starts from
     * @param blend              the share, from none to all
     * @param integrateDeltaTime whether the share is of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_lerp_float",
            name = "Accumulate Lerp (Float)",
            category = ACCUMULATE,
            keywords = "follow,smooth,ease",
            pure = true,
            varying = true)
    public static float accumulateLerp(
            float targetValue,
            float initialValue,
            float blend,
            boolean integrateDeltaTime,
            @RigUnit.State FloatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value = initialValue;
        }
        float t = clamp01(integrateDeltaTime ? clock.deltaTime() * blend : blend);
        state.value += (targetValue - state.value) * t;
        return state.value;
    }

    /**
     * A vector that closes on a target: each time, a share of what is left.
     *
     * @param initialValue       what it starts from
     * @param blend              the share, from none to all
     * @param integrateDeltaTime whether the share is of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_lerp_vector",
            name = "Accumulate Lerp (Vector)",
            category = ACCUMULATE,
            keywords = "follow,smooth,ease",
            pure = true,
            varying = true)
    public static void accumulateLerpVector(
            Vector3fc targetValue,
            Vector3fc initialValue,
            float blend,
            boolean integrateDeltaTime,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        state.value.lerp(targetValue, clamp01(integrateDeltaTime ? clock.deltaTime() * blend : blend));
        result.set(state.value);
    }

    /**
     * A rotation that closes on a target: each time, a share of what is left, the short way round.
     *
     * @param initialValue       what it starts from
     * @param blend              the share, from none to all
     * @param integrateDeltaTime whether the share is of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_lerp_quat",
            name = "Accumulate Lerp (Quaternion)",
            category = ACCUMULATE,
            keywords = "follow,smooth,ease",
            pure = true,
            varying = true)
    public static void accumulateLerpQuat(
            Quaternionfc targetValue,
            Quaternionfc initialValue,
            float blend,
            boolean integrateDeltaTime,
            @RigUnit.Out Quaternionf result,
            @RigUnit.State QuatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        state.value.slerp(targetValue, clamp01(integrateDeltaTime ? clock.deltaTime() * blend : blend));
        result.set(state.value);
    }

    /**
     * A transform that closes on a target: each time, a share of what is left.
     *
     * @param initialValue       what it starts from
     * @param blend              the share, from none to all
     * @param integrateDeltaTime whether the share is of a second, rather than of each time
     */
    @RigUnit(
            id = "sim.accumulate_lerp_transform",
            name = "Accumulate Lerp (Transform)",
            category = ACCUMULATE,
            keywords = "follow,smooth,ease",
            pure = true,
            varying = true)
    public static void accumulateLerpTransform(
            Trs targetValue,
            Trs initialValue,
            float blend,
            boolean integrateDeltaTime,
            @RigUnit.Out Trs result,
            @RigUnit.State TransformState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(initialValue);
        }
        float t = clamp01(integrateDeltaTime ? clock.deltaTime() * blend : blend);
        RigTransformUnits.lerpTransforms(state.value, targetValue, t, state.value);
        result.set(state.value);
    }

    /** What {@link #accumulateRange} remembers. */
    public static final class RangeState {
        boolean initialized;
        float minimum;
        float maximum;
    }

    /**
     * The least and the most a number has been.
     *
     * @param minimum the least so far
     * @param maximum the most so far
     */
    @RigUnit(
            id = "sim.accumulate_range_float",
            name = "Accumulate Range (Float)",
            category = ACCUMULATE,
            keywords = "min,max,extent",
            pure = true,
            varying = true)
    public static void accumulateRange(
            float value,
            @RigUnit.Out FloatRef minimum,
            @RigUnit.Out FloatRef maximum,
            @RigUnit.State RangeState state) {
        if (!state.initialized) {
            state.initialized = true;
            state.minimum = value;
            state.maximum = value;
        }
        minimum.value = state.minimum = Math.min(state.minimum, value);
        maximum.value = state.maximum = Math.max(state.maximum, value);
    }

    /** What {@link #accumulateRangeVector} remembers. */
    public static final class VectorRangeState {
        boolean initialized;
        final Vector3f minimum = new Vector3f();
        final Vector3f maximum = new Vector3f();
    }

    /**
     * The least and the most each number of a vector has been.
     *
     * @param minimum the least so far
     * @param maximum the most so far
     */
    @RigUnit(
            id = "sim.accumulate_range_vector",
            name = "Accumulate Range (Vector)",
            category = ACCUMULATE,
            keywords = "min,max,bounds",
            pure = true,
            varying = true)
    public static void accumulateRangeVector(
            Vector3fc value,
            @RigUnit.Out Vector3f minimum,
            @RigUnit.Out Vector3f maximum,
            @RigUnit.State VectorRangeState state) {
        if (!state.initialized) {
            state.initialized = true;
            state.minimum.set(value);
            state.maximum.set(value);
        }
        minimum.set(state.minimum.min(value));
        maximum.set(state.maximum.max(value));
    }

    // --------------------------------------------------------------------------------------- from the last time

    /**
     * How a number has changed since it was last read.
     *
     * @param delta         what it was the last time less what it is now; nothing the first time
     * @param previousValue what it was the last time
     */
    @RigUnit(
            id = "sim.delta_from_previous_float",
            name = "DeltaFromPrevious (Float)",
            category = TIME,
            keywords = "change,difference,velocity",
            pure = true,
            varying = true)
    public static void deltaFromPrevious(
            float value,
            @RigUnit.Out FloatRef delta,
            @RigUnit.Out FloatRef previousValue,
            @RigUnit.State FloatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value = value;
        }
        previousValue.value = state.value;
        delta.value = state.value - value;
        if (Math.abs(clock.deltaTime()) > SMALL) {
            state.value = value;
        }
    }

    /**
     * How a vector has changed since it was last read.
     *
     * @param delta         what it was the last time less what it is now; nothing the first time
     * @param previousValue what it was the last time
     */
    @RigUnit(
            id = "sim.delta_from_previous_vector",
            name = "DeltaFromPrevious (Vector)",
            category = TIME,
            keywords = "change,difference,velocity",
            pure = true,
            varying = true)
    public static void deltaFromPreviousVector(
            Vector3fc value,
            @RigUnit.Out Vector3f delta,
            @RigUnit.Out Vector3f previousValue,
            @RigUnit.State VectorState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(value);
        }
        previousValue.set(state.value);
        state.value.sub(value, delta);
        if (Math.abs(clock.deltaTime()) > SMALL) {
            state.value.set(value);
        }
    }

    /**
     * How a rotation has changed since it was last read.
     *
     * @param delta         the turn from what it was the last time to what it is now, in the space of what it was
     * @param previousValue what it was the last time
     */
    @RigUnit(
            id = "sim.delta_from_previous_quat",
            name = "DeltaFromPrevious (Quaternion)",
            category = TIME,
            keywords = "change,difference",
            pure = true,
            varying = true)
    public static void deltaFromPreviousQuat(
            Quaternionfc value,
            @RigUnit.Out Quaternionf delta,
            @RigUnit.Out Quaternionf previousValue,
            @RigUnit.State QuatState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(value);
        }
        previousValue.set(state.value);
        float vx = value.x(), vy = value.y(), vz = value.z(), vw = value.w();
        state.value.invert(delta).mul(vx, vy, vz, vw);
        if (Math.abs(clock.deltaTime()) > SMALL) {
            state.value.set(vx, vy, vz, vw);
        }
    }

    /**
     * How a transform has changed since it was last read.
     *
     * @param delta         what it is now as seen from what it was the last time
     * @param previousValue what it was the last time
     */
    @RigUnit(
            id = "sim.delta_from_previous_transform",
            name = "DeltaFromPrevious (Transform)",
            category = TIME,
            keywords = "change,difference",
            pure = true,
            varying = true)
    public static void deltaFromPreviousTransform(
            Trs value,
            @RigUnit.Out Trs delta,
            @RigUnit.Out Trs previousValue,
            @RigUnit.State TransformState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.value.set(value);
        }
        previousValue.set(state.value);
        delta.relativeTo(value, state.value);
        if (Math.abs(clock.deltaTime()) > SMALL) {
            state.value.set(value);
        }
    }

    // ---------------------------------------------------------------------------------------- alpha interpolate

    /** What Alpha Interpolate remembers: the value it has got to. */
    public static final class AlphaState {
        boolean initialized;
        float interpolated;

        float apply(
                float value,
                float scale,
                float bias,
                boolean mapRange,
                float inMin,
                float inMax,
                float outMin,
                float outMax,
                boolean clampResult,
                float clampMin,
                float clampMax,
                boolean interpResult,
                float speedIncreasing,
                float speedDecreasing,
                float deltaTime) {
            float result = value;
            if (mapRange) {
                float span = inMax - inMin;
                float share = Math.abs(span) <= SMALL ? (value >= inMax ? 1f : 0f) : (value - inMin) / span;
                result = outMin + (outMax - outMin) * share;
            }
            result = result * scale + bias;
            if (clampResult) {
                result = result < clampMin ? clampMin : Math.min(result, clampMax);
            }
            if (interpResult) {
                if (initialized) {
                    float speed = result >= interpolated ? speedIncreasing : speedDecreasing;
                    float distance = result - interpolated;
                    if (speed > 0f && distance * distance >= SMALL) {
                        result = interpolated + distance * clamp01(deltaTime * speed);
                    }
                }
                interpolated = result;
            }
            initialized = true;
            return result;
        }
    }

    /** What Alpha Interpolate of a vector remembers: one for each of its numbers. */
    public static final class AlphaVectorState {
        final AlphaState x = new AlphaState();
        final AlphaState y = new AlphaState();
        final AlphaState z = new AlphaState();
    }

    /**
     * A number made ready to be a weight: moved from one range to another, scaled and offset, kept in bounds, and
     * eased towards where it is going, whichever of those are asked for, in that order.
     *
     * @param scale                 what it is multiplied by
     * @param bias                  what is then added
     * @param mapRange              whether to move it from the in range to the out range first; not kept inside
     * @param inRangeMin            the in range's start
     * @param inRangeMax            its end
     * @param outRangeMin           the out range's start
     * @param outRangeMax           its end
     * @param clampResult           whether to keep the answer between the least and the most
     * @param clampMin              the least
     * @param clampMax              the most
     * @param interpResult          whether the answer eases towards where it is going instead of jumping there; it
     *                              starts where it is first asked to be
     * @param interpSpeedIncreasing how fast it eases upwards: the share of what is left it covers in a second
     * @param interpSpeedDecreasing how fast it eases downwards
     */
    @RigUnit(
            id = "sim.alpha_interp_float",
            name = "Alpha Interpolate",
            category = TIME,
            keywords = "scale,bias,clamp,map,weight",
            pure = true,
            varying = true)
    public static float alphaInterp(
            float value,
            @RigUnit.Pin(value = "1") float scale,
            float bias,
            @RigUnit.Pin(constant = true) boolean mapRange,
            float inRangeMin,
            @RigUnit.Pin(value = "1") float inRangeMax,
            float outRangeMin,
            @RigUnit.Pin(value = "1") float outRangeMax,
            @RigUnit.Pin(constant = true) boolean clampResult,
            float clampMin,
            @RigUnit.Pin(value = "1") float clampMax,
            @RigUnit.Pin(constant = true) boolean interpResult,
            @RigUnit.Pin(value = "10") float interpSpeedIncreasing,
            @RigUnit.Pin(value = "10") float interpSpeedDecreasing,
            @RigUnit.State AlphaState state,
            @RigUnit.Context RigClock clock) {
        return state.apply(
                value,
                scale,
                bias,
                mapRange,
                inRangeMin,
                inRangeMax,
                outRangeMin,
                outRangeMax,
                clampResult,
                clampMin,
                clampMax,
                interpResult,
                interpSpeedIncreasing,
                interpSpeedDecreasing,
                clock.deltaTime());
    }

    /**
     * The same done to each number of a vector, each eased on its own.
     *
     * @param scale                 what each is multiplied by
     * @param bias                  what is then added
     * @param mapRange              whether to move each from the in range to the out range first
     * @param inRangeMin            the in range's start
     * @param inRangeMax            its end
     * @param outRangeMin           the out range's start
     * @param outRangeMax           its end
     * @param clampResult           whether to keep each answer between the least and the most
     * @param clampMin              the least
     * @param clampMax              the most
     * @param interpResult          whether the answers ease towards where they are going instead of jumping there
     * @param interpSpeedIncreasing how fast they ease upwards
     * @param interpSpeedDecreasing how fast they ease downwards
     */
    @RigUnit(
            id = "sim.alpha_interp_vector",
            name = "Alpha Interpolate (Vector)",
            category = TIME,
            keywords = "scale,bias,clamp,map",
            pure = true,
            varying = true)
    public static void alphaInterpVector(
            Vector3fc value,
            @RigUnit.Pin(value = "1") float scale,
            float bias,
            @RigUnit.Pin(constant = true) boolean mapRange,
            float inRangeMin,
            @RigUnit.Pin(value = "1") float inRangeMax,
            float outRangeMin,
            @RigUnit.Pin(value = "1") float outRangeMax,
            @RigUnit.Pin(constant = true) boolean clampResult,
            float clampMin,
            @RigUnit.Pin(value = "1") float clampMax,
            @RigUnit.Pin(constant = true) boolean interpResult,
            @RigUnit.Pin(value = "10") float interpSpeedIncreasing,
            @RigUnit.Pin(value = "10") float interpSpeedDecreasing,
            @RigUnit.Out Vector3f result,
            @RigUnit.State AlphaVectorState state,
            @RigUnit.Context RigClock clock) {
        float dt = clock.deltaTime();
        float x = state.x.apply(
                value.x(),
                scale,
                bias,
                mapRange,
                inRangeMin,
                inRangeMax,
                outRangeMin,
                outRangeMax,
                clampResult,
                clampMin,
                clampMax,
                interpResult,
                interpSpeedIncreasing,
                interpSpeedDecreasing,
                dt);
        float y = state.y.apply(
                value.y(),
                scale,
                bias,
                mapRange,
                inRangeMin,
                inRangeMax,
                outRangeMin,
                outRangeMax,
                clampResult,
                clampMin,
                clampMax,
                interpResult,
                interpSpeedIncreasing,
                interpSpeedDecreasing,
                dt);
        float z = state.z.apply(
                value.z(),
                scale,
                bias,
                mapRange,
                inRangeMin,
                inRangeMax,
                outRangeMin,
                outRangeMax,
                clampResult,
                clampMin,
                clampMax,
                interpResult,
                interpSpeedIncreasing,
                interpSpeedDecreasing,
                dt);
        result.set(x, y, z);
    }

    /**
     * A rotation done by a share: the share is 1 put through the same scaling, bounds and easing as a number, so
     * that with nothing asked for the rotation is as it was, and a scale of a half is half the turn.
     *
     * @param scale                 what the share is multiplied by
     * @param bias                  what is then added
     * @param mapRange              whether to move the share from the in range to the out range first
     * @param inRangeMin            the in range's start
     * @param inRangeMax            its end
     * @param outRangeMin           the out range's start
     * @param outRangeMax           its end
     * @param clampResult           whether to keep the share between the least and the most
     * @param clampMin              the least
     * @param clampMax              the most
     * @param interpResult          whether the share eases towards where it is going instead of jumping there
     * @param interpSpeedIncreasing how fast it eases upwards
     * @param interpSpeedDecreasing how fast it eases downwards
     */
    @RigUnit(
            id = "sim.alpha_interp_quat",
            name = "Alpha Interpolate (Quaternion)",
            category = TIME,
            keywords = "scale,bias,clamp,map",
            pure = true,
            varying = true)
    public static void alphaInterpQuat(
            Quaternionfc value,
            @RigUnit.Pin(value = "1") float scale,
            float bias,
            @RigUnit.Pin(constant = true) boolean mapRange,
            float inRangeMin,
            @RigUnit.Pin(value = "1") float inRangeMax,
            float outRangeMin,
            @RigUnit.Pin(value = "1") float outRangeMax,
            @RigUnit.Pin(constant = true) boolean clampResult,
            float clampMin,
            @RigUnit.Pin(value = "1") float clampMax,
            @RigUnit.Pin(constant = true) boolean interpResult,
            @RigUnit.Pin(value = "10") float interpSpeedIncreasing,
            @RigUnit.Pin(value = "10") float interpSpeedDecreasing,
            @RigUnit.Out Quaternionf result,
            @RigUnit.State AlphaState state,
            @RigUnit.Context RigClock clock) {
        float t = state.apply(
                1f,
                scale,
                bias,
                mapRange,
                inRangeMin,
                inRangeMax,
                outRangeMin,
                outRangeMax,
                clampResult,
                clampMin,
                clampMax,
                interpResult,
                interpSpeedIncreasing,
                interpSpeedDecreasing,
                clock.deltaTime());
        // from no rotation towards the value by the share: the same as from the value back by what is left
        result.set(value).slerp(NO_ROTATION, 1f - t);
    }

    private static final Quaternionfc NO_ROTATION = new Quaternionf();

    // ---------------------------------------------------------------------------------------- average over time

    /** What Average Over Time of a number remembers: the last so many values. */
    public static final class AverageState {
        float[] buffer = new float[0];
        int count;
        int last = -1;
    }

    /**
     * The mean of the last so many values a number has had: one for each time this is read, however long apart.
     *
     * @param bufferSize how many, from 1 to 512; with none, the answer is the number itself
     */
    @RigUnit(
            id = "sim.average_over_time_float",
            name = "Average Over Time (Float)",
            category = TIME,
            keywords = "smooth,filter,kalman,mean",
            pure = true,
            varying = true)
    public static float averageOverTime(
            float value,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.State AverageState state) {
        if (bufferSize <= 0) {
            return value;
        }
        int size = Math.min(bufferSize, 512);
        if (state.buffer.length != size) {
            state.buffer = new float[size];
            state.count = 0;
            state.last = -1;
        }
        state.last = (state.last + 1) % size;
        state.buffer[state.last] = value;
        state.count = Math.min(state.count + 1, size);
        float sum = 0f;
        for (int i = 0; i < state.count; i++) {
            sum += state.buffer[i];
        }
        return sum / state.count;
    }

    /** What Average Over Time of a vector remembers. */
    public static final class VectorAverageState {
        Vector3f[] buffer = new Vector3f[0];
        int count;
        int last = -1;
    }

    /**
     * The mean of the last so many values a vector has had.
     *
     * @param bufferSize how many, from 1 to 512; with none, the answer is the vector itself
     */
    @RigUnit(
            id = "sim.average_over_time_vector",
            name = "Average Over Time (Vector)",
            category = TIME,
            keywords = "smooth,filter,kalman,mean",
            pure = true,
            varying = true)
    public static void averageOverTimeVector(
            Vector3fc value,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorAverageState state) {
        if (bufferSize <= 0) {
            result.set(value);
            return;
        }
        int size = Math.min(bufferSize, 512);
        if (state.buffer.length != size) {
            state.buffer = new Vector3f[size];
            for (int i = 0; i < size; i++) {
                state.buffer[i] = new Vector3f();
            }
            state.count = 0;
            state.last = -1;
        }
        state.last = (state.last + 1) % size;
        state.buffer[state.last].set(value);
        state.count = Math.min(state.count + 1, size);
        float x = 0f, y = 0f, z = 0f;
        for (int i = 0; i < state.count; i++) {
            x += state.buffer[i].x;
            y += state.buffer[i].y;
            z += state.buffer[i].z;
        }
        result.set(x / state.count, y / state.count, z / state.count);
    }

    /** What Average Over Time of a transform remembers. */
    public static final class TransformAverageState {
        Trs[] buffer = new Trs[0];
        int count;
        int last = -1;
        final RigSpatialMath.Scratch scratch = new RigSpatialMath.Scratch();
    }

    /**
     * The mean of the last so many values a transform has had: of their places, of their sizes, and for their
     * rotations of where each puts its x and y axes.
     *
     * @param bufferSize how many, from 1 to 512; with none, the answer is the transform itself
     */
    @RigUnit(
            id = "sim.average_over_time_transform",
            name = "Average Over Time (Transform)",
            category = TIME,
            keywords = "smooth,filter,kalman,mean",
            pure = true,
            varying = true)
    public static void averageOverTimeTransform(
            Trs value,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.Out Trs result,
            @RigUnit.State TransformAverageState state) {
        if (bufferSize <= 0) {
            result.set(value);
            return;
        }
        int size = Math.min(bufferSize, 512);
        if (state.buffer.length != size) {
            state.buffer = new Trs[size];
            for (int i = 0; i < size; i++) {
                state.buffer[i] = new Trs();
            }
            state.count = 0;
            state.last = -1;
        }
        state.last = (state.last + 1) % size;
        state.buffer[state.last].set(value);
        state.count = Math.min(state.count + 1, size);
        Vector3f axisX = state.scratch.a.zero();
        Vector3f axisY = state.scratch.b.zero();
        Vector3f axis = state.scratch.c;
        float tx = 0f, ty = 0f, tz = 0f, sx = 0f, sy = 0f, sz = 0f;
        for (int i = 0; i < state.count; i++) {
            Trs t = state.buffer[i];
            tx += t.translation.x;
            ty += t.translation.y;
            tz += t.translation.z;
            sx += t.scale.x;
            sy += t.scale.y;
            sz += t.scale.z;
            axisX.add(t.rotation.transform(axis.set(1f, 0f, 0f)));
            axisY.add(t.rotation.transform(axis.set(0f, 1f, 0f)));
        }
        float n = state.count;
        result.translation.set(tx / n, ty / n, tz / n);
        result.scale.set(sx / n, sy / n, sz / n);
        if (axisX.lengthSquared() < SMALL || axisY.lengthSquared() < SMALL) {
            result.rotation.set(value.rotation);
            return;
        }
        // x as it averaged, y as near its average as a right angle to x allows
        axisX.normalize();
        axisX.cross(axisY, axis).normalize();
        axis.cross(axisX, axisY).normalize();
        RigSpatialMath.fromAxes(axisX, axisY, axis, state.scratch.m, result.rotation);
    }

    // ------------------------------------------------------------------------------------------ value over time

    /** Where in what a Value Over Time node remembers the value some seconds ago lies. */
    public static class HistoryState {
        /** For each remembered value, how long after the one remembered before it it was. */
        float[] gaps = new float[0];
        /** How long ago the newest of them was when the last frame ended. */
        float sinceNewest;

        int last;
        int upperBound;
        /** The entry the answer is at when {@link #t} is 1; the current value when -1. */
        int older = -1;
        /** The entry the answer is at when {@link #t} is 0; the current value when -1. */
        int newer = -1;

        float t;

        /**
         * Finds the two remembered values the one asked for lies between. The current value is now. The newest
         * remembered was as its frame ended: this frame's time ago, and whatever went by since without another
         * being remembered. Each one before it is its gap further back. So the times are what they were however
         * the frames' lengths change.
         *
         * @param deltaTime this frame's time
         * @return whether the answer is anything other than the current value
         */
        boolean find(float secondsAgo, float deltaTime) {
            newer = -1;
            older = -1;
            t = 0f;
            if (upperBound == 0 || secondsAgo <= 0f) {
                return false;
            }
            float back = sinceNewest + Math.max(deltaTime, 0f);
            older = last;
            if (secondsAgo < back) {
                t = secondsAgo / back;
                return true;
            }
            int index = last;
            for (int k = 1; k < upperBound; k++) {
                float span = gaps[index];
                newer = index;
                index = (index - 1 + upperBound) % upperBound;
                older = index;
                if (secondsAgo < back + span) {
                    t = span <= SMALL ? 0f : (secondsAgo - back) / span;
                    return true;
                }
                back += span;
            }
            // further back than anything remembered: the oldest there is
            newer = older;
            return true;
        }

        /**
         * @return the entry this frame's value goes in, or -1 when the frame only adds to how long ago the newest
         *     was
         */
        int record(float deltaTime, float timeRange, int size) {
            if (deltaTime <= SMALL) {
                return -1;
            }
            if (upperBound == 0) {
                last = 0;
                upperBound = 1;
                gaps[0] = 0f;
                sinceNewest = 0f;
                return 0;
            }
            float elapsed = sinceNewest + deltaTime;
            float secondsPerEntry = timeRange / (size - 1);
            if (elapsed > secondsPerEntry - deltaTime * 0.5f) {
                if (upperBound < size) {
                    last = upperBound++;
                } else {
                    last = (last + 1) % upperBound;
                }
                gaps[last] = elapsed;
                sinceNewest = 0f;
                return last;
            }
            sinceNewest = elapsed;
            return -1;
        }

        boolean resize(int size) {
            if (gaps.length == size) {
                return false;
            }
            gaps = new float[size];
            sinceNewest = 0f;
            last = 0;
            upperBound = 0;
            return true;
        }
    }

    /** What Value Over Time of a number remembers. */
    public static final class FloatHistoryState extends HistoryState {
        float[] buffer = new float[0];
    }

    /**
     * What a number was some seconds ago.
     *
     * @param secondsAgo how long ago
     * @param bufferSize how many values are remembered, from 2 to 512
     * @param timeRange  how many seconds they are spread over: the furthest back that can be asked for
     */
    @RigUnit(
            id = "sim.value_over_time_float",
            name = "Value Over Time (Float)",
            category = TIME,
            keywords = "delay,history,offset,lag",
            pure = true,
            varying = true)
    public static float valueOverTime(
            float value,
            @RigUnit.Pin(value = "0.5") float secondsAgo,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.Pin(value = "1", constant = true) float timeRange,
            @RigUnit.State FloatHistoryState state,
            @RigUnit.Context RigClock clock) {
        if (bufferSize <= 0 || timeRange <= 0f) {
            return value;
        }
        int size = Math.max(2, Math.min(bufferSize, 512));
        if (state.resize(size)) {
            state.buffer = new float[size];
        }
        float result = value;
        if (state.find(secondsAgo, clock.deltaTime())) {
            float newer = state.newer < 0 ? value : state.buffer[state.newer];
            float older = state.buffer[state.older];
            result = newer + (older - newer) * state.t;
        }
        int at = state.record(clock.deltaTime(), timeRange, size);
        if (at >= 0) {
            state.buffer[at] = value;
        }
        return result;
    }

    /** What Value Over Time of a vector remembers. */
    public static final class VectorHistoryState extends HistoryState {
        Vector3f[] buffer = new Vector3f[0];
    }

    /**
     * What a vector was some seconds ago.
     *
     * @param secondsAgo how long ago
     * @param bufferSize how many values are remembered, from 2 to 512
     * @param timeRange  how many seconds they are spread over: the furthest back that can be asked for
     */
    @RigUnit(
            id = "sim.value_over_time_vector",
            name = "Value Over Time (Vector)",
            category = TIME,
            keywords = "delay,history,offset,lag",
            pure = true,
            varying = true)
    public static void valueOverTimeVector(
            Vector3fc value,
            @RigUnit.Pin(value = "0.5") float secondsAgo,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.Pin(value = "1", constant = true) float timeRange,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorHistoryState state,
            @RigUnit.Context RigClock clock) {
        if (bufferSize <= 0 || timeRange <= 0f) {
            result.set(value);
            return;
        }
        int size = Math.max(2, Math.min(bufferSize, 512));
        if (state.resize(size)) {
            state.buffer = new Vector3f[size];
            for (int i = 0; i < size; i++) {
                state.buffer[i] = new Vector3f();
            }
        }
        float vx = value.x(), vy = value.y(), vz = value.z();
        if (state.find(secondsAgo, clock.deltaTime())) {
            Vector3f older = state.buffer[state.older];
            if (state.newer < 0) {
                result.set(vx, vy, vz).lerp(older, state.t);
            } else {
                state.buffer[state.newer].lerp(older, state.t, result);
            }
        } else {
            result.set(vx, vy, vz);
        }
        int at = state.record(clock.deltaTime(), timeRange, size);
        if (at >= 0) {
            state.buffer[at].set(vx, vy, vz);
        }
    }

    /** What Value Over Time of a transform remembers. */
    public static final class TransformHistoryState extends HistoryState {
        Trs[] buffer = new Trs[0];
        final Trs current = new Trs();
    }

    /**
     * What a transform was some seconds ago.
     *
     * @param secondsAgo how long ago
     * @param bufferSize how many values are remembered, from 2 to 512
     * @param timeRange  how many seconds they are spread over: the furthest back that can be asked for
     */
    @RigUnit(
            id = "sim.value_over_time_transform",
            name = "Value Over Time (Transform)",
            category = TIME,
            keywords = "delay,history,offset,lag",
            pure = true,
            varying = true)
    public static void valueOverTimeTransform(
            Trs value,
            @RigUnit.Pin(value = "0.5") float secondsAgo,
            @RigUnit.Pin(value = "16", constant = true) int bufferSize,
            @RigUnit.Pin(value = "1", constant = true) float timeRange,
            @RigUnit.Out Trs result,
            @RigUnit.State TransformHistoryState state,
            @RigUnit.Context RigClock clock) {
        if (bufferSize <= 0 || timeRange <= 0f) {
            result.set(value);
            return;
        }
        int size = Math.max(2, Math.min(bufferSize, 512));
        if (state.resize(size)) {
            state.buffer = new Trs[size];
            for (int i = 0; i < size; i++) {
                state.buffer[i] = new Trs();
            }
        }
        state.current.set(value);
        if (state.find(secondsAgo, clock.deltaTime())) {
            Trs newer = state.newer < 0 ? state.current : state.buffer[state.newer];
            RigTransformUnits.lerpTransforms(newer, state.buffer[state.older], state.t, result);
        } else {
            result.set(state.current);
        }
        int at = state.record(clock.deltaTime(), timeRange, size);
        if (at >= 0) {
            state.buffer[at].set(state.current);
        }
    }

    // --------------------------------------------------------------------------------------------------- clocks

    /**
     * Time added up: how long this has been read for, at a speed.
     *
     * @param speed how many of its seconds go by in one: 0 stops it, below nothing runs it back
     */
    @RigUnit(
            id = "sim.accumulated_time",
            name = "Accumulated Time",
            category = TIME,
            keywords = "timeline,clock,elapsed",
            pure = true,
            varying = true,
            result = "time")
    public static float accumulatedTime(
            @RigUnit.Pin(value = "1") float speed, @RigUnit.State FloatState state, @RigUnit.Context RigClock clock) {
        state.initialized = true;
        state.value += clock.deltaTime() * speed;
        return state.value;
    }

    /** What {@link #timeLoop} remembers. */
    public static final class LoopState {
        float absolute;
        float relative;
        int iterations;
    }

    /**
     * Time going round: counting up to a duration and starting again.
     *
     * @param speed     how many of its seconds go by in one
     * @param duration  how long one round is
     * @param normalize whether the time within the round is given as a share of it, from 0 to 1, instead of in
     *                  seconds
     * @param absolute  all the time so far
     * @param relative  the time within this round
     * @param flipFlop  the same, but counting back down every other round: there and back
     * @param even      whether this round is one of those counting up
     */
    @RigUnit(
            id = "sim.time_loop",
            name = "Time Loop",
            category = TIME,
            keywords = "cycle,repeat,ping pong",
            pure = true,
            varying = true)
    public static void timeLoop(
            @RigUnit.Pin(value = "1") float speed,
            @RigUnit.Pin(value = "1") float duration,
            boolean normalize,
            @RigUnit.Out FloatRef absolute,
            @RigUnit.Out FloatRef relative,
            @RigUnit.Out FloatRef flipFlop,
            @RigUnit.Out BoolRef even,
            @RigUnit.State LoopState state,
            @RigUnit.Context RigClock clock) {
        float clamped = Math.max(duration, 0.0001f);
        float increment = clock.deltaTime() * speed;
        state.absolute += increment;
        state.relative += increment;
        if (state.relative > clamped) {
            int rounds = (int) Math.ceil(state.relative / clamped) - 1;
            state.relative -= rounds * clamped;
            state.iterations += rounds;
        }
        absolute.value = state.absolute;
        even.value = (state.iterations & 1) == 0;
        float within = state.relative;
        float back = even.value ? within : duration - within;
        relative.value = normalize ? within / clamped : within;
        flipFlop.value = normalize ? back / clamped : back;
    }

    /** What {@link #timerValue} remembers. */
    public static final class TimerState {
        boolean initialized;
        boolean running;
        float accumulated;
    }

    /**
     * A timer: counts up to a duration and says when it starts, while it runs and when it is done.
     *
     * @param reset        whether to start it again from nothing
     * @param speed        how many of its seconds go by in one
     * @param duration     how long it runs
     * @param repeats      whether it starts again when it is done
     * @param justStarted  whether this is the first time it is read since it started
     * @param isRunning    whether it is running
     * @param justFinished whether it has this time reached its duration
     * @param time         how far it has got, in seconds
     * @param ratio        how far it has got, as a share of its duration from 0 to 1
     */
    @RigUnit(
            id = "sim.timer_value",
            name = "Timer Value",
            category = TIME,
            keywords = "countdown,stopwatch,delay",
            pure = true,
            varying = true)
    public static void timerValue(
            boolean reset,
            @RigUnit.Pin(value = "1") float speed,
            @RigUnit.Pin(value = "1") float duration,
            boolean repeats,
            @RigUnit.Out BoolRef justStarted,
            @RigUnit.Out BoolRef isRunning,
            @RigUnit.Out BoolRef justFinished,
            @RigUnit.Out FloatRef time,
            @RigUnit.Out FloatRef ratio,
            @RigUnit.State TimerState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized || reset) {
            state.initialized = true;
            state.accumulated = 0f;
            state.running = true;
        }
        float length = Math.abs(duration);
        justStarted.value = false;
        justFinished.value = false;
        if (state.running && length >= SMALL) {
            justStarted.value = state.accumulated < SMALL;
            state.running = state.accumulated < length + SMALL;
            state.accumulated += clock.deltaTime() * speed;
            justFinished.value = state.accumulated > length - SMALL;
            if (justFinished.value) {
                state.running = false;
            }
        }
        time.value = Math.max(0f, Math.min(state.accumulated, length));
        ratio.value = length < SMALL ? 0f : clamp01(time.value / length);
        if (justFinished.value && repeats) {
            state.accumulated = 0f;
            state.running = true;
        }
        isRunning.value = state.running;
    }

    // -------------------------------------------------------------------------------------------------- springs

    /** What {@link #verlet} remembers: a point that is where it is and going as it goes. */
    public static final class PointState {
        boolean initialized;
        final Vector3f position = new Vector3f();
        final Vector3f velocity = new Vector3f();
    }

    /**
     * A point drawn to a target as if by a spring, with a speed of its own that carries it past.
     *
     * @param target       where it is drawn to; where it starts
     * @param strength     how hard
     * @param damp         how much of its speed it loses each time, from none to all
     * @param blend        how quickly its speed turns to what the pull asks for: the share of the change in a
     *                     second
     * @param force        something else pushing it
     * @param position     where it is
     * @param velocity     how fast it is going, a second
     * @param acceleration how its speed changed, a second each second
     */
    @RigUnit(
            id = "sim.verlet_vector",
            name = "Verlet (Vector)",
            category = SPRINGS,
            keywords = "spring,overshoot,wobble,simulate",
            pure = true,
            varying = true)
    public static void verlet(
            Vector3fc target,
            @RigUnit.Pin(value = "64") float strength,
            @RigUnit.Pin(value = "0.01") float damp,
            @RigUnit.Pin(value = "5") float blend,
            Vector3fc force,
            @RigUnit.Out Vector3f position,
            @RigUnit.Out Vector3f velocity,
            @RigUnit.Out Vector3f acceleration,
            @RigUnit.State PointState state,
            @RigUnit.Context RigClock clock) {
        if (!state.initialized) {
            state.initialized = true;
            state.position.set(target);
            state.velocity.zero();
            acceleration.zero();
        }
        float dt = clock.deltaTime();
        if (dt > SMALL) {
            float pull = Math.max(strength, 0.0001f);
            float push = dt * 60f;
            float fx = (target.x() - state.position.x) * pull + force.x() * push;
            float fy = (target.y() - state.position.y) * pull + force.y() * push;
            float fz = (target.z() - state.position.z) * pull + force.z() * push;
            float share = clamp01(blend * dt);
            float keep = clamp01(1f - damp);
            float px = state.velocity.x, py = state.velocity.y, pz = state.velocity.z;
            state.velocity.set(
                    (px + (fx - px) * share) * keep, (py + (fy - py) * share) * keep, (pz + (fz - pz) * share) * keep);
            state.position.fma(dt, state.velocity);
            acceleration.set((state.velocity.x - px) / dt, (state.velocity.y - py) / dt, (state.velocity.z - pz) / dt);
        }
        position.set(state.position);
        velocity.set(state.velocity);
    }

    /** What Spring Interpolate remembers of a number: where it has got to, and the spring's own state. */
    public static final class FloatSpringState {
        final SpringInterp.FloatState spring = new SpringInterp.FloatState();
        float value;
    }

    /** What Spring Interpolate remembers of a vector. */
    public static final class VectorSpringState {
        final SpringInterp.VectorState spring = new SpringInterp.VectorState();
        final Vector3f value = new Vector3f();
        final Vector3f pulled = new Vector3f();
    }

    /** What Spring Interpolate remembers of a rotation. */
    public static final class QuatSpringState {
        final SpringInterp.QuatState spring = new SpringInterp.QuatState();
        final Quaternionf value = new Quaternionf();
    }

    /** How stiff a spring of mass one is that swings so many times a second when nothing damps it. */
    private static float stiffness(float strength) {
        float omega = strength * (float) (2.0 * Math.PI);
        return omega * omega;
    }

    /**
     * A number that follows its target as if on a spring: it sets off towards it, and with little damping swings
     * past and back before it settles. Worked out exactly for the frame, however long the frame was.
     *
     * @param target               where it is drawn to
     * @param strength             how many times a second it would swing with nothing to damp it
     * @param criticalDamping      1 comes to rest as fast as can be without swinging past; less swings past, more
     *                             creeps
     * @param force                something else pushing it; the spring's mass is one, so this is how fast its
     *                             speed changes
     * @param useCurrentInput      whether where it is comes from {@code current}, to be kept in a variable of the
     *                             graph's own, rather than being remembered here
     * @param current              where it is, when that is not remembered here
     * @param targetVelocityAmount how much of the target's own speed it is given: with all of it, it keeps up with
     *                             a target that moves steadily, and jumps when the target jumps
     * @param initializeFromTarget whether it starts out on its target, when where it is comes from {@code current}
     * @param result               where it is now
     * @param velocity             how fast it is going, a second
     */
    @RigUnit(
            id = "sim.spring_interp_float",
            name = "Spring Interpolate",
            category = "Simulation|Springs",
            keywords = "follow,smooth,overshoot,bounce",
            pure = true,
            varying = true)
    public static void springInterpFloat(
            float target,
            @RigUnit.Pin(value = "4") float strength,
            @RigUnit.Pin(value = "1") float criticalDamping,
            float force,
            @RigUnit.Pin(constant = true) boolean useCurrentInput,
            float current,
            float targetVelocityAmount,
            @RigUnit.Pin(constant = true) boolean initializeFromTarget,
            @RigUnit.Out FloatRef result,
            @RigUnit.Out FloatRef velocity,
            @RigUnit.State FloatSpringState state,
            @RigUnit.Context RigClock clock) {
        float stiffness = stiffness(strength);
        float dt = clock.deltaTime();
        if (stiffness > SMALL) {
            // a steady push on a spring is the same as a target further off
            target += force / stiffness;
        } else {
            state.spring.addVelocity(force * dt);
        }
        float from = useCurrentInput ? current : state.value;
        if (!state.spring.isStarted() && (!useCurrentInput || initializeFromTarget)) {
            from = target;
        }
        state.value = SpringInterp.interp(
                from, target, state.spring, stiffness, criticalDamping, dt, 1f, targetVelocityAmount);
        result.value = state.value;
        velocity.value = state.spring.velocity();
    }

    /**
     * A vector that follows its target as if on a spring.
     *
     * @param target               where it is drawn to
     * @param strength             how many times a second it would swing with nothing to damp it
     * @param criticalDamping      1 comes to rest as fast as can be without swinging past; less swings past, more
     *                             creeps
     * @param force                something else pushing it
     * @param useCurrentInput      whether where it is comes from {@code current} rather than being remembered here
     * @param current              where it is, when that is not remembered here
     * @param targetVelocityAmount how much of the target's own speed it is given
     * @param initializeFromTarget whether it starts out on its target, when where it is comes from {@code current}
     * @param result               where it is now
     * @param velocity             how fast it is going, a second
     */
    @RigUnit(
            id = "sim.spring_interp_vector",
            name = "Spring Interpolate (Vector)",
            category = "Simulation|Springs",
            keywords = "follow,smooth,overshoot,bounce",
            pure = true,
            varying = true)
    public static void springInterpVector(
            Vector3fc target,
            @RigUnit.Pin(value = "4") float strength,
            @RigUnit.Pin(value = "1") float criticalDamping,
            Vector3fc force,
            @RigUnit.Pin(constant = true) boolean useCurrentInput,
            Vector3fc current,
            float targetVelocityAmount,
            @RigUnit.Pin(constant = true) boolean initializeFromTarget,
            @RigUnit.Out Vector3f result,
            @RigUnit.Out Vector3f velocity,
            @RigUnit.State VectorSpringState state,
            @RigUnit.Context RigClock clock) {
        float stiffness = stiffness(strength);
        float dt = clock.deltaTime();
        Vector3f pulled = state.pulled.set(target);
        if (stiffness > SMALL) {
            pulled.fma(1f / stiffness, force);
        } else {
            state.spring.addVelocity(force.x() * dt, force.y() * dt, force.z() * dt);
        }
        if (useCurrentInput) {
            state.value.set(current);
        }
        if (!state.spring.isStarted() && (!useCurrentInput || initializeFromTarget)) {
            state.value.set(pulled);
        }
        SpringInterp.interp(
                state.value, pulled, state.spring, stiffness, criticalDamping, dt, 1f, targetVelocityAmount);
        result.set(state.value);
        state.spring.velocity(velocity);
    }

    /**
     * A rotation that follows its target as if on a spring, the short way round.
     *
     * @param target               the rotation it is drawn to
     * @param strength             how many times a second it would swing with nothing to damp it
     * @param criticalDamping      1 comes to rest as fast as can be without swinging past; less swings past, more
     *                             creeps
     * @param torque               something else turning it, about its own axes
     * @param useCurrentInput      whether how it is turned comes from {@code current} rather than being remembered
     *                             here
     * @param current              how it is turned, when that is not remembered here
     * @param targetVelocityAmount how much of the target's own turning it is given
     * @param initializeFromTarget whether it starts out on its target, when how it is turned comes from
     *                             {@code current}
     * @param result               how it is turned now
     * @param angularVelocity      how fast it is turning about its own axes, in radians a second
     */
    @RigUnit(
            id = "sim.spring_interp_quat",
            name = "Spring Interpolate (Quaternion)",
            category = "Simulation|Springs",
            keywords = "follow,smooth,overshoot,bounce,rotation",
            pure = true,
            varying = true)
    public static void springInterpQuat(
            Quaternionfc target,
            @RigUnit.Pin(value = "4") float strength,
            @RigUnit.Pin(value = "1") float criticalDamping,
            Vector3fc torque,
            @RigUnit.Pin(constant = true) boolean useCurrentInput,
            Quaternionfc current,
            float targetVelocityAmount,
            @RigUnit.Pin(constant = true) boolean initializeFromTarget,
            @RigUnit.Out Quaternionf result,
            @RigUnit.Out Vector3f angularVelocity,
            @RigUnit.State QuatSpringState state,
            @RigUnit.Context RigClock clock) {
        float dt = clock.deltaTime();
        state.spring.addAngularVelocity(torque.x() * dt, torque.y() * dt, torque.z() * dt);
        if (useCurrentInput) {
            state.value.set(current);
        }
        if (!state.spring.isStarted() && (!useCurrentInput || initializeFromTarget)) {
            state.value.set(target);
        }
        SpringInterp.interp(
                state.value, target, state.spring, stiffness(strength), criticalDamping, dt, 1f, targetVelocityAmount);
        result.set(state.value);
        state.spring.angularVelocity(angularVelocity);
    }

    // ----------------------------------------------------------------------------------------------------- damp

    /**
     * A number moved towards a target by the share of the way this frame's time covers. It remembers nothing:
     * wire what it gives back to where the number is kept, and it follows the target.
     *
     * @param smoothingTime how long it lags behind a target that moves steadily, in seconds; with none it is the
     *                      target
     */
    @RigUnit(
            id = "math.damp.float",
            name = "Damp (Float)",
            category = DAMP,
            keywords = "smooth,follow,ease",
            pure = true)
    public static float damp(
            float value,
            float target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime <= 1e-4f) {
            return target;
        }
        return target + (value - target) * invExp(clock.deltaTime() / smoothingTime);
    }

    /**
     * A vector moved towards a target by the share of the way this frame's time covers.
     *
     * @param smoothingTime how long it lags behind a target that moves steadily, in seconds; with none it is the
     *                      target
     */
    @RigUnit(
            id = "math.damp.vector",
            name = "Damp (Vector)",
            category = DAMP,
            keywords = "smooth,follow,ease",
            pure = true)
    public static void dampVector(
            Vector3fc value,
            Vector3fc target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Out Vector3f result,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime <= 1e-4f) {
            result.set(target);
            return;
        }
        // from the target back towards the value by what is left
        target.lerp(value, invExp(clock.deltaTime() / smoothingTime), result);
    }

    /**
     * A rotation moved towards a target by the share of the way this frame's time covers, the short way round.
     *
     * @param smoothingTime how long it lags behind a target that turns steadily, in seconds; with none it is the
     *                      target
     */
    @RigUnit(
            id = "math.damp.quat",
            name = "Damp (Quaternion)",
            category = DAMP,
            keywords = "smooth,follow,ease",
            pure = true)
    public static void dampQuat(
            Quaternionfc value,
            Quaternionfc target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Out Quaternionf result,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime <= SMALL) {
            result.set(target);
            return;
        }
        value.slerp(target, 1f - invExp(clock.deltaTime() / smoothingTime), result);
    }

    /**
     * A number moved towards a target as a spring that never overshoots would move it. It remembers nothing: what
     * it gives is to be written back to where the number and its speed are kept.
     *
     * @param valueVelocity how fast the number is going
     * @param smoothingTime how long it lags behind a target that moves steadily, in seconds; with none it is the
     *                      target, and still
     * @param velocity      how fast it is going now
     * @return where it has got to
     */
    @RigUnit(
            id = "math.damp.spring_float",
            name = "Critical Spring Damp (Float)",
            category = DAMP,
            keywords = "smooth,follow,spring")
    public static float springDamp(
            float value,
            float valueVelocity,
            float target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Out FloatRef velocity,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime < SMALL) {
            velocity.value = 0f;
            return target;
        }
        float dt = clock.deltaTime();
        float y = 2f / smoothingTime;
        float j0 = value - target;
        float j1 = valueVelocity + j0 * y;
        float decay = invExp(y * dt);
        velocity.value = decay * (valueVelocity - j1 * y * dt);
        return decay * (j0 + j1 * dt) + target;
    }

    /**
     * A vector moved towards a target as a spring that never overshoots would move it.
     *
     * @param valueVelocity how fast the vector is going
     * @param smoothingTime how long it lags behind a target that moves steadily, in seconds
     * @param result        where it has got to
     * @param velocity      how fast it is going now
     */
    @RigUnit(
            id = "math.damp.spring_vector",
            name = "Critical Spring Damp (Vector)",
            category = DAMP,
            keywords = "smooth,follow,spring")
    public static void springDampVector(
            Vector3fc value,
            Vector3fc valueVelocity,
            Vector3fc target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Out Vector3f result,
            @RigUnit.Out Vector3f velocity,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime < SMALL) {
            result.set(target);
            velocity.zero();
            return;
        }
        float dt = clock.deltaTime();
        float y = 2f / smoothingTime;
        float decay = invExp(y * dt);
        float j0x = value.x() - target.x(), j0y = value.y() - target.y(), j0z = value.z() - target.z();
        float j1x = valueVelocity.x() + j0x * y, j1y = valueVelocity.y() + j0y * y, j1z = valueVelocity.z() + j0z * y;
        float vx = decay * (valueVelocity.x() - j1x * y * dt);
        float vy = decay * (valueVelocity.y() - j1y * y * dt);
        float vz = decay * (valueVelocity.z() - j1z * y * dt);
        result.set(
                decay * (j0x + j1x * dt) + target.x(),
                decay * (j0y + j1y * dt) + target.y(),
                decay * (j0z + j1z * dt) + target.z());
        velocity.set(vx, vy, vz);
    }

    /**
     * A rotation moved towards a target as a spring that never overshoots would move it.
     *
     * @param valueVelocity how fast the rotation is turning: an axis, as long as the radians a second about it
     * @param smoothingTime how long it lags behind a target that turns steadily, in seconds
     * @param result        where it has got to
     * @param velocity      how fast it is turning now
     */
    @RigUnit(
            id = "math.damp.spring_quat",
            name = "Critical Spring Damp (Quat)",
            category = DAMP,
            keywords = "smooth,follow,spring")
    public static void springDampQuat(
            Quaternionfc value,
            Vector3fc valueVelocity,
            Quaternionfc target,
            @RigUnit.Pin(value = "0.2") float smoothingTime,
            @RigUnit.Out Quaternionf result,
            @RigUnit.Out Vector3f velocity,
            @RigUnit.Context RigClock clock) {
        if (smoothingTime < SMALL) {
            result.set(target);
            velocity.zero();
            return;
        }
        float dt = clock.deltaTime();
        float y = 2f / smoothingTime;
        float decay = invExp(y * dt);
        // how far the value is from the target, as an axis as long as the angle about it, the short way round
        float tx = target.x(), ty = target.y(), tz = target.z(), tw = target.w();
        float vx = value.x(), vy = value.y(), vz = value.z(), vw = value.w();
        // value times the target undone
        float dx = vw * -tx + vx * tw + vy * -tz - vz * -ty;
        float dy = vw * -ty - vx * -tz + vy * tw + vz * -tx;
        float dz = vw * -tz + vx * -ty - vy * -tx + vz * tw;
        float dw = vw * tw - vx * -tx - vy * -ty - vz * -tz;
        if (dw < 0f) {
            dx = -dx;
            dy = -dy;
            dz = -dz;
            dw = -dw;
        }
        float sine = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float angle = 2f * (float) Math.atan2(sine, dw);
        float toVector = sine < 1e-6f ? 2f : angle / sine;
        float j0x = dx * toVector, j0y = dy * toVector, j0z = dz * toVector;
        float j1x = valueVelocity.x() + j0x * y, j1y = valueVelocity.y() + j0y * y, j1z = valueVelocity.z() + j0z * y;
        float rx = decay * (j0x + j1x * dt), ry = decay * (j0y + j1y * dt), rz = decay * (j0z + j1z * dt);
        float ox = decay * (valueVelocity.x() - j1x * y * dt);
        float oy = decay * (valueVelocity.y() - j1y * y * dt);
        float oz = decay * (valueVelocity.z() - j1z * y * dt);
        float turned = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (turned < 1e-6f) {
            result.set(tx, ty, tz, tw);
        } else {
            result.fromAxisAngleRad(rx / turned, ry / turned, rz / turned, turned)
                    .mul(tx, ty, tz, tw);
        }
        velocity.set(ox, oy, oz);
    }

    // ---------------------------------------------------------------------------------------- noise and chance

    /** What {@link #noise} remembers: how far along the noise it has moved. */
    public static final class NoiseState {
        float time;
    }

    /**
     * A number that wanders smoothly between a least and a most: the same place in the noise always gives the same
     * number, and the place moves on with time.
     *
     * @param value     where in the noise to read
     * @param speed     how fast the place moves on by itself, a second
     * @param frequency how quickly the number changes as the place moves
     * @param minimum   the least it comes to
     * @param maximum   the most
     */
    @RigUnit(
            id = "math.noise.float",
            name = "Noise (Float)",
            category = NOISE,
            keywords = "perlin,wander,jitter",
            pure = true,
            varying = true)
    public static float noise(
            float value,
            @RigUnit.Pin(value = "0.1") float speed,
            @RigUnit.Pin(value = "1") float frequency,
            float minimum,
            @RigUnit.Pin(value = "1") float maximum,
            @RigUnit.State NoiseState state,
            @RigUnit.Context RigClock clock) {
        float share = perlin(value * frequency + state.time) + 0.5f;
        state.time += speed * clock.deltaTime();
        return minimum + (maximum - minimum) * share;
    }

    /**
     * A vector each of whose numbers wanders smoothly between a least and a most, each on its own.
     *
     * @param value     where in the noise to read, for each
     * @param speed     how fast each place moves on by itself, a second
     * @param frequency how quickly each number changes as its place moves
     * @param minimum   the least each comes to
     * @param maximum   the most
     */
    @RigUnit(
            id = "math.noise.vector",
            name = "Noise (Vector)",
            category = NOISE,
            keywords = "perlin,wander,jitter",
            pure = true,
            varying = true)
    public static void noiseVector(
            Vector3fc value,
            @RigUnit.Pin(value = "0.1, 0.1, 0.1") Vector3fc speed,
            @RigUnit.Pin(value = "1, 1, 1") Vector3fc frequency,
            float minimum,
            @RigUnit.Pin(value = "1") float maximum,
            @RigUnit.Out Vector3f result,
            @RigUnit.State VectorState state,
            @RigUnit.Context RigClock clock) {
        Vector3f time = state.value;
        float x = perlin(value.x() * frequency.x() + time.x) + 0.5f;
        float y = perlin(value.y() * frequency.y() + time.y) + 0.5f;
        float z = perlin(value.z() * frequency.z() + time.z) + 0.5f;
        float dt = clock.deltaTime();
        time.add(speed.x() * dt, speed.y() * dt, speed.z() * dt);
        float span = maximum - minimum;
        result.set(minimum + span * x, minimum + span * y, minimum + span * z);
    }

    private static final float[] GRADIENTS = {
        -1f, -0.875f, -0.75f, -0.625f, -0.5f, -0.375f, -0.25f, -0.125f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f,
        0.875f, 1f
    };

    private static final int[] PERMUTATION = {
        63, 9, 212, 205, 31, 128, 72, 59, 137, 203, 195, 170, 181, 115, 165, 40, 116, 139, 175, 225, 132, 99, 222, 2,
        41, 15, 197, 93, 169, 90, 228, 43, 221, 38, 206, 204, 73, 17, 97, 10, 96, 47, 32, 138, 136, 30, 219, 78, 224,
        13, 193, 88, 134, 211, 7, 112, 176, 19, 106, 83, 75, 217, 85, 0, 98, 140, 229, 80, 118, 151, 117, 251, 103, 242,
        81, 238, 172, 82, 110, 4, 227, 77, 243, 46, 12, 189, 34, 188, 200, 161, 68, 76, 171, 194, 57, 48, 247, 233, 51,
        105, 5, 23, 42, 50, 216, 45, 239, 148, 249, 84, 70, 125, 108, 241, 62, 66, 64, 240, 173, 185, 250, 49, 6, 37,
        26, 21, 244, 60, 223, 255, 16, 145, 27, 109, 58, 102, 142, 253, 120, 149, 160, 124, 156, 79, 186, 135, 127, 14,
        121, 22, 65, 54, 153, 91, 213, 174, 24, 252, 131, 192, 190, 202, 208, 35, 94, 231, 56, 95, 183, 163, 111, 147,
        25, 67, 36, 92, 236, 71, 166, 1, 187, 100, 130, 143, 237, 178, 158, 104, 184, 159, 177, 52, 214, 230, 119, 87,
        114, 201, 179, 198, 3, 248, 182, 39, 11, 152, 196, 113, 20, 232, 69, 141, 207, 234, 53, 86, 180, 226, 74, 150,
        218, 29, 133, 8, 44, 123, 28, 146, 89, 101, 154, 220, 126, 155, 122, 210, 168, 254, 162, 129, 33, 18, 209, 61,
        191, 199, 157, 245, 55, 164, 167, 215, 246, 144, 107, 235
    };

    /**
     * Noise along a line, between minus a half and a half or thereabouts: nothing at every whole number, and
     * smooth between.
     *
     * @implNote Unreal's {@code FMath::PerlinNoise1D}, with its table.
     */
    public static float perlin(float x) {
        float floor = (float) Math.floor(x);
        int at = (int) floor & 255;
        x -= floor;
        float a = GRADIENTS[PERMUTATION[at] & 15] * x;
        float b = GRADIENTS[PERMUTATION[(at + 1) & 255] & 15] * (x - 1f);
        float u = x * x * x * (x * (x * 6f - 15f) + 10f);
        return 2f * (a + u * (b - a));
    }

    /** What a Random node remembers: the number it last drew, and where in its run of numbers it is. */
    public static final class RandomState {
        float lastFloat;
        int lastInt;
        final Vector3f lastVector = new Vector3f();
        int lastSeed = 217;
        int baseSeed = 217;
        float timeLeft;

        /** @return whether the number last drawn still stands */
        boolean holds(int seed, float duration, float deltaTime) {
            if (seed != baseSeed) {
                lastSeed = baseSeed = seed;
            }
            timeLeft -= deltaTime;
            if (timeLeft > 0f) {
                return true;
            }
            timeLeft = duration < -SMALL ? Float.MAX_VALUE : duration;
            return false;
        }

        int next() {
            lastSeed = lastSeed * 196314165 + 907633515;
            return lastSeed;
        }

        /** The next number of the run, from 0 up to but not 1. */
        float nextFloat() {
            return Float.intBitsToFloat(0x3f800000 | (next() & 0x007fffff)) - 1f;
        }
    }

    /**
     * A whole number drawn by chance, from a least to a most, both included. The same seed draws the same run of
     * numbers every time.
     *
     * @param seed     what the run of numbers starts from; changed, the run starts again
     * @param duration how long a number stands before another is drawn, in seconds: none for a new one each time
     *                 this is read, below nothing for the first one for ever
     */
    @RigUnit(
            id = "math.random.int",
            name = "Random (Int)",
            category = RANDOM,
            keywords = "chance,dice",
            pure = true,
            varying = true)
    public static int randomInt(
            @RigUnit.Pin(value = "217") int seed,
            int minimum,
            @RigUnit.Pin(value = "1") int maximum,
            float duration,
            @RigUnit.State RandomState state,
            @RigUnit.Context RigClock clock) {
        if (!state.holds(seed, duration, clock.deltaTime())) {
            state.lastInt = minimum + Integer.remainderUnsigned(state.next(), Math.max(maximum - minimum, 0) + 1);
        }
        return state.lastInt;
    }

    /**
     * A number drawn by chance, from a least up to a most. The same seed draws the same run of numbers every time.
     *
     * @param seed     what the run of numbers starts from; changed, the run starts again
     * @param duration how long a number stands before another is drawn, in seconds: none for a new one each time
     *                 this is read, below nothing for the first one for ever
     */
    @RigUnit(
            id = "math.random.float",
            name = "Random (Float)",
            category = RANDOM,
            keywords = "chance",
            pure = true,
            varying = true)
    public static float randomFloat(
            @RigUnit.Pin(value = "217") int seed,
            float minimum,
            @RigUnit.Pin(value = "1") float maximum,
            float duration,
            @RigUnit.State RandomState state,
            @RigUnit.Context RigClock clock) {
        if (!state.holds(seed, duration, clock.deltaTime())) {
            state.lastFloat = minimum + (maximum - minimum) * state.nextFloat();
        }
        return state.lastFloat;
    }

    /**
     * A vector each of whose numbers is drawn by chance, from a least up to a most.
     *
     * @param seed     what the run of numbers starts from; changed, the run starts again
     * @param duration how long a vector stands before another is drawn, in seconds: none for a new one each time
     *                 this is read, below nothing for the first one for ever
     */
    @RigUnit(
            id = "math.random.vector",
            name = "Random (Vector)",
            category = RANDOM,
            keywords = "chance",
            pure = true,
            varying = true)
    public static void randomVector(
            @RigUnit.Pin(value = "217") int seed,
            float minimum,
            @RigUnit.Pin(value = "1") float maximum,
            float duration,
            @RigUnit.Out Vector3f result,
            @RigUnit.State RandomState state,
            @RigUnit.Context RigClock clock) {
        if (!state.holds(seed, duration, clock.deltaTime())) {
            float span = maximum - minimum;
            float x = minimum + span * state.nextFloat();
            float y = minimum + span * state.nextFloat();
            float z = minimum + span * state.nextFloat();
            state.lastVector.set(x, y, z);
        }
        result.set(state.lastVector);
    }
}
