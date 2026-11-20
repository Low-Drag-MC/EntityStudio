package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigUnit;

/**
 * Numbers: arithmetic on floats and whole numbers, comparisons, and the logic of yes and no.
 *
 * <p>Angles are in degrees, as everywhere an author types one.
 *
 * @implNote Unreal's {@code RigVMFunction_MathFloat}, {@code _MathInt} and {@code _MathBool}. Only the float
 *     family: there is no double here.
 */
public final class RigMathUnits {

    private RigMathUnits() {}

    // ------------------------------------------------------------------------------------------------- floats

    /** The sum of two numbers. */
    @RigUnit(id = "math.float.add", name = "Add", category = "Math|Float", keywords = "sum,plus,+", pure = true)
    public static float add(float a, float b) {
        return a + b;
    }

    /** One number less another. */
    @RigUnit(id = "math.float.subtract", name = "Subtract", category = "Math|Float", keywords = "minus,-", pure = true)
    public static float subtract(float a, float b) {
        return a - b;
    }

    /** Two numbers multiplied. */
    @RigUnit(id = "math.float.multiply", name = "Multiply", category = "Math|Float", keywords = "times,*", pure = true)
    public static float multiply(@RigUnit.Pin(value = "1") float a, @RigUnit.Pin(value = "1") float b) {
        return a * b;
    }

    /**
     * One number divided by another. Divided by nothing it is nothing, rather than an infinity that would spread
     * through everything it touched.
     */
    @RigUnit(id = "math.float.divide", name = "Divide", category = "Math|Float", keywords = "over,/", pure = true)
    public static float divide(float a, @RigUnit.Pin(value = "1") float b) {
        return b == 0f ? 0f : a / b;
    }

    /** What is left of one number after taking another out of it as many whole times as it goes. */
    @RigUnit(id = "math.float.modulo", name = "Modulo", category = "Math|Float", keywords = "remainder,%", pure = true)
    public static float modulo(float a, @RigUnit.Pin(value = "1") float b) {
        return b <= 0f ? 0f : a % b;
    }

    /** A number with its sign turned round. */
    @RigUnit(id = "math.float.negate", name = "Negate", category = "Math|Float", pure = true)
    public static float negate(float value) {
        return -value;
    }

    /** A number without its sign. */
    @RigUnit(id = "math.float.abs", name = "Absolute", category = "Math|Float", pure = true)
    public static float abs(float value) {
        return Math.abs(value);
    }

    /** The smaller of two numbers. */
    @RigUnit(id = "math.float.min", name = "Minimum", category = "Math|Float", pure = true)
    public static float min(float a, float b) {
        return Math.min(a, b);
    }

    /** The larger of two numbers. */
    @RigUnit(id = "math.float.max", name = "Maximum", category = "Math|Float", pure = true)
    public static float max(float a, float b) {
        return Math.max(a, b);
    }

    /** A number kept between a least and a most. */
    @RigUnit(id = "math.float.clamp", name = "Clamp", category = "Math|Float", keywords = "limit,range", pure = true)
    public static float clamp(float value, float minimum, @RigUnit.Pin(value = "1") float maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /**
     * A number between two others.
     *
     * @param t how far from {@code a} to {@code b}: 0 is {@code a}, 1 is {@code b}; not limited to between them
     */
    @RigUnit(
            id = "math.float.lerp",
            name = "Interpolate",
            category = "Math|Float",
            keywords = "lerp,mix,blend",
            pure = true)
    public static float lerp(float a, @RigUnit.Pin(value = "1") float b, float t) {
        return a + (b - a) * t;
    }

    /**
     * A number moved from one range to another.
     *
     * @param clamp whether the answer stays inside the target range when the number is outside the source's
     */
    @RigUnit(id = "math.float.remap", name = "Remap", category = "Math|Float", keywords = "range,map", pure = true)
    public static float remap(
            float value,
            float sourceMinimum,
            @RigUnit.Pin(value = "1") float sourceMaximum,
            float targetMinimum,
            @RigUnit.Pin(value = "1") float targetMaximum,
            boolean clamp) {
        float span = sourceMaximum - sourceMinimum;
        float t = span == 0f ? 0f : (value - sourceMinimum) / span;
        if (clamp) {
            t = Math.max(0f, Math.min(1f, t));
        }
        return targetMinimum + (targetMaximum - targetMinimum) * t;
    }

    /** A number's square root; nothing for a number below nothing. */
    @RigUnit(id = "math.float.sqrt", name = "Square Root", category = "Math|Float", pure = true)
    public static float sqrt(float value) {
        return value <= 0f ? 0f : (float) Math.sqrt(value);
    }

    /** A number raised to a power. */
    @RigUnit(id = "math.float.pow", name = "Power", category = "Math|Float", keywords = "exponent", pure = true)
    public static float pow(@RigUnit.Pin(value = "1") float value, @RigUnit.Pin(value = "1") float exponent) {
        return (float) Math.pow(value, exponent);
    }

    /** The whole number at or below a number. */
    @RigUnit(id = "math.float.floor", name = "Floor", category = "Math|Float", pure = true)
    public static int floor(float value) {
        return (int) Math.floor(value);
    }

    /** The whole number at or above a number. */
    @RigUnit(id = "math.float.ceil", name = "Ceiling", category = "Math|Float", pure = true)
    public static int ceil(float value) {
        return (int) Math.ceil(value);
    }

    /** The whole number nearest a number. */
    @RigUnit(id = "math.float.round", name = "Round", category = "Math|Float", pure = true)
    public static int round(float value) {
        return Math.round(value);
    }

    /** -1, 0 or 1: which side of nothing a number is on. */
    @RigUnit(id = "math.float.sign", name = "Sign", category = "Math|Float", pure = true)
    public static float sign(float value) {
        return Math.signum(value);
    }

    /** The sine of an angle in degrees. */
    @RigUnit(id = "math.float.sin", name = "Sine", category = "Math|Float|Trigonometry", pure = true)
    public static float sin(float degrees) {
        return (float) Math.sin(Math.toRadians(degrees));
    }

    /** The cosine of an angle in degrees. */
    @RigUnit(id = "math.float.cos", name = "Cosine", category = "Math|Float|Trigonometry", pure = true)
    public static float cos(float degrees) {
        return (float) Math.cos(Math.toRadians(degrees));
    }

    /** The angle in degrees of the direction {@code (x, y)}, from the x axis towards the y. */
    @RigUnit(id = "math.float.atan2", name = "Arc Tangent 2", category = "Math|Float|Trigonometry", pure = true)
    public static float atan2(float y, @RigUnit.Pin(value = "1") float x) {
        return (float) Math.toDegrees(Math.atan2(y, x));
    }

    /** Whether one number is more than another. */
    @RigUnit(id = "math.float.greater", name = "Greater", category = "Math|Float|Compare", keywords = ">", pure = true)
    public static boolean greater(float a, float b) {
        return a > b;
    }

    /** Whether one number is less than another. */
    @RigUnit(id = "math.float.less", name = "Less", category = "Math|Float|Compare", keywords = "<", pure = true)
    public static boolean less(float a, float b) {
        return a < b;
    }

    /** Whether one number is another or more. */
    @RigUnit(
            id = "math.float.greater_equal",
            name = "Greater or Equal",
            category = "Math|Float|Compare",
            keywords = ">=",
            pure = true)
    public static boolean greaterEqual(float a, float b) {
        return a >= b;
    }

    /** Whether one number is another or less. */
    @RigUnit(
            id = "math.float.less_equal",
            name = "Less or Equal",
            category = "Math|Float|Compare",
            keywords = "<=",
            pure = true)
    public static boolean lessEqual(float a, float b) {
        return a <= b;
    }

    /**
     * Whether two numbers are the same, near enough.
     *
     * @param tolerance how far apart they may be and still count
     */
    @RigUnit(
            id = "math.float.equals",
            name = "Equals",
            category = "Math|Float|Compare",
            keywords = "==,same",
            pure = true)
    public static boolean nearlyEquals(float a, float b, @RigUnit.Pin(value = "0.0001") float tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    /**
     * A number that follows another over time instead of jumping to it: each call it covers a share of what is left,
     * the same share a second whatever the frame rate.
     *
     * @param target       where it is going
     * @param speed        how fast it closes: at 1, about two thirds of the way in a second
     * @param deltaSeconds how long since the last call
     * @param state        where it has got to
     */
    @RigUnit(
            id = "math.float.ease_to",
            name = "Ease To",
            category = "Math|Float",
            keywords = "interp,smooth,follow",
            result = "value")
    public static float easeTo(
            float target, @RigUnit.Pin(value = "5") float speed, float deltaSeconds, @RigUnit.State EaseState state) {
        if (!state.started) {
            state.started = true;
            state.value = target;
        } else if (deltaSeconds > 0f && speed > 0f) {
            state.value += (target - state.value) * (1f - (float) Math.exp(-speed * deltaSeconds));
        }
        return state.value;
    }

    /** What {@link #easeTo} remembers. */
    public static final class EaseState {
        boolean started;
        float value;
    }

    // --------------------------------------------------------------------------------------------- whole numbers

    /** The sum of two whole numbers. */
    @RigUnit(id = "math.int.add", name = "Add", category = "Math|Integer", keywords = "sum,plus,+", pure = true)
    public static int addInt(int a, int b) {
        return a + b;
    }

    /** One whole number less another. */
    @RigUnit(id = "math.int.subtract", name = "Subtract", category = "Math|Integer", keywords = "minus,-", pure = true)
    public static int subtractInt(int a, int b) {
        return a - b;
    }

    /** Two whole numbers multiplied. */
    @RigUnit(id = "math.int.multiply", name = "Multiply", category = "Math|Integer", keywords = "times,*", pure = true)
    public static int multiplyInt(@RigUnit.Pin(value = "1") int a, @RigUnit.Pin(value = "1") int b) {
        return a * b;
    }

    /** How many whole times one number goes into another; nothing when divided by nothing. */
    @RigUnit(id = "math.int.divide", name = "Divide", category = "Math|Integer", keywords = "over,/", pure = true)
    public static int divideInt(int a, @RigUnit.Pin(value = "1") int b) {
        return b == 0 ? 0 : a / b;
    }

    /** What is left over when one whole number is divided by another; nothing when divided by nothing or less. */
    @RigUnit(id = "math.int.modulo", name = "Modulo", category = "Math|Integer", keywords = "remainder,%", pure = true)
    public static int moduloInt(int a, @RigUnit.Pin(value = "1") int b) {
        return b <= 0 ? 0 : a % b;
    }

    /** A whole number as a number. */
    @RigUnit(
            id = "math.int.to_float",
            name = "To Float",
            category = "Math|Integer",
            keywords = "convert,cast",
            pure = true)
    public static float toFloat(int value) {
        return value;
    }

    /** Whether two whole numbers are the same. */
    @RigUnit(
            id = "math.int.equals",
            name = "Equals",
            category = "Math|Integer|Compare",
            keywords = "==,same",
            pure = true)
    public static boolean equalsInt(int a, int b) {
        return a == b;
    }

    /** Whether one whole number is more than another. */
    @RigUnit(id = "math.int.greater", name = "Greater", category = "Math|Integer|Compare", keywords = ">", pure = true)
    public static boolean greaterInt(int a, int b) {
        return a > b;
    }

    /** Whether one whole number is less than another. */
    @RigUnit(id = "math.int.less", name = "Less", category = "Math|Integer|Compare", keywords = "<", pure = true)
    public static boolean lessInt(int a, int b) {
        return a < b;
    }

    // ------------------------------------------------------------------------------------------------ yes and no

    /** Whether both are so. */
    @RigUnit(id = "math.bool.and", name = "And", category = "Math|Boolean", keywords = "&&,both", pure = true)
    public static boolean and(boolean a, boolean b) {
        return a && b;
    }

    /** Whether either is so. */
    @RigUnit(id = "math.bool.or", name = "Or", category = "Math|Boolean", keywords = "||,either", pure = true)
    public static boolean or(boolean a, boolean b) {
        return a || b;
    }

    /** The other answer. */
    @RigUnit(id = "math.bool.not", name = "Not", category = "Math|Boolean", keywords = "!,invert", pure = true)
    public static boolean not(boolean value) {
        return !value;
    }

    /** One as a number: 1 for so, 0 for not. */
    @RigUnit(
            id = "math.bool.to_float",
            name = "To Float",
            category = "Math|Boolean",
            keywords = "convert,cast",
            pure = true)
    public static float boolToFloat(boolean value) {
        return value ? 1f : 0f;
    }
}
