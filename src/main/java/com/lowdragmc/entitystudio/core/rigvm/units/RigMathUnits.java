package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.FloatRef;
import com.lowdragmc.entitystudio.core.rigvm.IntRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigClock;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;

/**
 * Numbers: arithmetic on floats and whole numbers, comparisons, and the logic of yes and no.
 *
 * <p>An angle here is in radians, as a sine takes it; {@link #degrees} and {@link #radians} go between. (A rotation
 * typed as three angles is in degrees: that is the spatial nodes' affair.)
 *
 * <p>Asked for what has no answer (a number divided by nothing, the root of a number below nothing), a node gives
 * nothing rather than an infinity or a not-a-number that would spread through everything it touched.
 *
 * @implNote Unreal's {@code RigVMFunction_MathFloat}, {@code _MathInt} and {@code _MathBool}, node for node, and
 *     only the float family: there is no double here. Unreal also warns when it gives nothing for want of an
 *     answer; these, which ask for no context so that they can be worked out when a graph is compiled, do not.
 */
public final class RigMathUnits {

    private RigMathUnits() {}

    /** What Unreal calls {@code SMALL_NUMBER}: the least a tolerance is taken to be. */
    private static final float SMALL = 1e-8f;

    // ------------------------------------------------------------------------------------------------- floats

    /** The ratio of a circle's circumference to its diameter. */
    @RigUnit(id = "math.float.pi", name = "Pi", category = "Math|Float", keywords = "3.14", pure = true)
    public static float pi() {
        return (float) Math.PI;
    }

    /** Half of pi: a quarter turn in radians. */
    @RigUnit(id = "math.float.half_pi", name = "Half Pi", category = "Math|Float", pure = true)
    public static float halfPi() {
        return (float) (Math.PI * 0.5);
    }

    /** Twice pi: a whole turn in radians. */
    @RigUnit(id = "math.float.two_pi", name = "Two Pi", category = "Math|Float", keywords = "tau", pure = true)
    public static float twoPi() {
        return (float) (Math.PI * 2.0);
    }

    /** The base of the natural logarithm. */
    @RigUnit(id = "math.float.e", name = "E", category = "Math|Float", keywords = "euler,2.718", pure = true)
    public static float e() {
        return (float) Math.E;
    }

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

    /** One number divided by another; nothing when divided by nothing. */
    @RigUnit(id = "math.float.divide", name = "Divide", category = "Math|Float", keywords = "over,/", pure = true)
    public static float divide(float a, @RigUnit.Pin(value = "1") float b) {
        return Math.abs(b) <= SMALL ? 0f : a / b;
    }

    /**
     * What is left of one number after taking another out of it as many whole times as it goes; its sign is the
     * first number's. Nothing unless the second number is above nothing.
     */
    @RigUnit(id = "math.float.modulo", name = "Modulo", category = "Math|Float", keywords = "remainder,%", pure = true)
    public static float modulo(float a, @RigUnit.Pin(value = "1") float b) {
        return b <= SMALL ? 0f : a % b;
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

    /** A number raised to a power. */
    @RigUnit(id = "math.float.pow", name = "Power", category = "Math|Float", keywords = "exponent,^", pure = true)
    public static float pow(@RigUnit.Pin(value = "1") float a, @RigUnit.Pin(value = "1") float b) {
        return (float) Math.pow(a, b);
    }

    /** A number's square root; nothing for a number below nothing. */
    @RigUnit(id = "math.float.sqrt", name = "Sqrt", category = "Math|Float", keywords = "root,square", pure = true)
    public static float sqrt(float value) {
        return value < 0f ? 0f : (float) Math.sqrt(value);
    }

    /** A number with its sign turned round. */
    @RigUnit(id = "math.float.negate", name = "Negate", category = "Math|Float", keywords = "invert,-", pure = true)
    public static float negate(float value) {
        return -value;
    }

    /** A number without its sign. */
    @RigUnit(id = "math.float.abs", name = "Absolute", category = "Math|Float", pure = true)
    public static float abs(float value) {
        return Math.abs(value);
    }

    /** One less a number: what is left of a whole when a share is taken. */
    @RigUnit(id = "math.float.one_minus", name = "One Minus", category = "Math|Float", keywords = "1-", pure = true)
    public static float oneMinus(float value) {
        return 1f - value;
    }

    /**
     * The whole number at or below a number.
     *
     * @param whole the same as a whole number
     */
    @RigUnit(id = "math.float.floor", name = "Floor", category = "Math|Float", keywords = "round", pure = true)
    public static float floor(float value, @RigUnit.Out @RigUnit.Pin(name = "int") IntRef whole) {
        float result = (float) Math.floor(value);
        whole.value = (int) result;
        return result;
    }

    /**
     * The whole number at or above a number.
     *
     * @param whole the same as a whole number
     */
    @RigUnit(id = "math.float.ceil", name = "Ceiling", category = "Math|Float", keywords = "round", pure = true)
    public static float ceil(float value, @RigUnit.Out @RigUnit.Pin(name = "int") IntRef whole) {
        float result = (float) Math.ceil(value);
        whole.value = (int) result;
        return result;
    }

    /**
     * The whole number nearest a number; a number halfway between two goes up.
     *
     * @param whole the same as a whole number
     */
    @RigUnit(id = "math.float.round", name = "Round", category = "Math|Float", pure = true)
    public static float round(float value, @RigUnit.Out @RigUnit.Pin(name = "int") IntRef whole) {
        float result = (float) Math.floor(value + 0.5f);
        whole.value = (int) result;
        return result;
    }

    /** A number as a whole number: the one at or below it. */
    @RigUnit(id = "math.float.to_int", name = "To Int", category = "Math|Float", keywords = "convert,cast", pure = true)
    public static int toInt(float value) {
        return (int) Math.floor(value);
    }

    /** -1 for a number below nothing, and 1 for any other: nothing itself counts as above. */
    @RigUnit(id = "math.float.sign", name = "Sign", category = "Math|Float", pure = true)
    public static float sign(float value) {
        return value < 0f ? -1f : 1f;
    }

    /** A number kept between a least and a most. */
    @RigUnit(id = "math.float.clamp", name = "Clamp", category = "Math|Float", keywords = "limit,range", pure = true)
    public static float clamp(float value, float minimum, @RigUnit.Pin(value = "1") float maximum) {
        return value < minimum ? minimum : Math.min(value, maximum);
    }

    /**
     * A number brought into a range by going round it: past the most it comes in again at the least.
     *
     * @param minimum where the range starts
     * @param maximum where it ends; a number exactly here stays here
     */
    @RigUnit(
            id = "math.float.wrap",
            name = "Wrap",
            category = "Math|Float",
            keywords = "loop,cycle,repeat",
            pure = true)
    public static float wrap(
            float value, @RigUnit.Pin(value = "-1") float minimum, @RigUnit.Pin(value = "1") float maximum) {
        float size = maximum - minimum;
        if (!(size > 0f)) {
            return maximum;
        }
        if (value < minimum) {
            value += size * (float) Math.ceil((minimum - value) / size);
        }
        if (value > maximum) {
            value -= size * (float) Math.ceil((value - maximum) / size);
        }
        return value;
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
     * A number moved from one range to another. A source range with no width gives the start of the target.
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
        float t = Math.abs(span) <= SMALL ? 0f : (value - sourceMinimum) / span;
        if (clamp) {
            t = Math.max(0f, Math.min(1f, t));
        }
        return targetMinimum + (targetMaximum - targetMinimum) * t;
    }

    /** Whether one number is more than another. */
    @RigUnit(id = "math.float.greater", name = "Greater", category = "Math|Float", keywords = ">", pure = true)
    public static boolean greater(float a, float b) {
        return a > b;
    }

    /** Whether one number is less than another. */
    @RigUnit(id = "math.float.less", name = "Less", category = "Math|Float", keywords = "<", pure = true)
    public static boolean less(float a, float b) {
        return a < b;
    }

    /** Whether one number is another or more. */
    @RigUnit(
            id = "math.float.greater_equal",
            name = "Greater Equal",
            category = "Math|Float",
            keywords = ">=",
            pure = true)
    public static boolean greaterEqual(float a, float b) {
        return a >= b;
    }

    /** Whether one number is another or less. */
    @RigUnit(id = "math.float.less_equal", name = "Less Equal", category = "Math|Float", keywords = "<=", pure = true)
    public static boolean lessEqual(float a, float b) {
        return a <= b;
    }

    /**
     * Whether a number is nothing, near enough.
     *
     * @param tolerance how far from nothing it may be and still count
     */
    @RigUnit(id = "math.float.is_nearly_zero", name = "Is Nearly Zero", category = "Math|Float", pure = true)
    public static boolean isNearlyZero(float value, float tolerance) {
        return Math.abs(value) <= Math.max(tolerance, SMALL);
    }

    /**
     * Whether two numbers are the same, near enough.
     *
     * @param tolerance how far apart they may be and still count
     */
    @RigUnit(
            id = "math.float.is_nearly_equal",
            name = "Is Nearly Equal",
            category = "Math|Float",
            keywords = "==,same",
            pure = true)
    public static boolean isNearlyEqual(float a, float b, float tolerance) {
        return Math.abs(a - b) <= Math.max(tolerance, SMALL);
    }

    /** An angle in radians as degrees. */
    @RigUnit(
            id = "math.float.degrees",
            name = "Degrees",
            category = "Math|Float",
            keywords = "angle,convert",
            pure = true)
    public static float degrees(float value) {
        return (float) Math.toDegrees(value);
    }

    /** An angle in degrees as radians. */
    @RigUnit(
            id = "math.float.radians",
            name = "Radians",
            category = "Math|Float",
            keywords = "angle,convert",
            pure = true)
    public static float radians(float value) {
        return (float) Math.toRadians(value);
    }

    /** The sine of an angle in radians. */
    @RigUnit(id = "math.float.sin", name = "Sin", category = "Math|Float", keywords = "sine", pure = true)
    public static float sin(float value) {
        return (float) Math.sin(value);
    }

    /** The cosine of an angle in radians. */
    @RigUnit(id = "math.float.cos", name = "Cos", category = "Math|Float", keywords = "cosine", pure = true)
    public static float cos(float value) {
        return (float) Math.cos(value);
    }

    /** The tangent of an angle in radians. */
    @RigUnit(id = "math.float.tan", name = "Tan", category = "Math|Float", keywords = "tangent", pure = true)
    public static float tan(float value) {
        return (float) Math.tan(value);
    }

    /** The angle in radians whose sine a number is; nothing for a number no sine can be. */
    @RigUnit(id = "math.float.asin", name = "Asin", category = "Math|Float", keywords = "arcsine", pure = true)
    public static float asin(float value) {
        return value < -1f || value > 1f ? 0f : (float) Math.asin(value);
    }

    /** The angle in radians whose cosine a number is; nothing for a number no cosine can be. */
    @RigUnit(id = "math.float.acos", name = "Acos", category = "Math|Float", keywords = "arccosine", pure = true)
    public static float acos(float value) {
        return value < -1f || value > 1f ? 0f : (float) Math.acos(value);
    }

    /** The angle in radians whose tangent a number is. */
    @RigUnit(id = "math.float.atan", name = "Atan", category = "Math|Float", keywords = "arctangent", pure = true)
    public static float atan(float value) {
        return (float) Math.atan(value);
    }

    /**
     * The angle in radians of a direction, from the axis {@code b} is along towards the one {@code a} is along.
     *
     * @param a how far along the second axis: the y of a point
     * @param b how far along the first: its x
     */
    @RigUnit(
            id = "math.float.atan2",
            name = "Atan2",
            category = "Math|Float",
            keywords = "arctangent,angle",
            pure = true)
    public static float atan2(float a, float b) {
        return (float) Math.atan2(a, b);
    }

    /**
     * The angles of a triangle from the lengths of its sides, in radians.
     *
     * @param a          one side
     * @param b          another
     * @param c          the third
     * @param alphaAngle the angle opposite {@code a}
     * @param betaAngle  the angle opposite {@code b}
     * @param gammaAngle the angle opposite {@code c}
     * @param valid      whether the three lengths make a triangle; the angles are nothing when they do not
     */
    @RigUnit(
            id = "math.float.law_of_cosine",
            name = "Law Of Cosine",
            category = "Math|Float",
            keywords = "triangle,angle,sides",
            pure = true)
    public static void lawOfCosine(
            float a,
            float b,
            float c,
            @RigUnit.Out FloatRef alphaAngle,
            @RigUnit.Out FloatRef betaAngle,
            @RigUnit.Out FloatRef gammaAngle,
            @RigUnit.Out BoolRef valid) {
        if (a <= 0f || b <= 0f || c <= 0f || a + b < c || a + c < b || b + c < a) {
            alphaAngle.value = 0f;
            betaAngle.value = 0f;
            gammaAngle.value = 0f;
            valid.value = false;
            return;
        }
        gammaAngle.value = (float) Math.acos(clampUnit((a * a + b * b - c * c) / (2f * a * b)));
        betaAngle.value = (float) Math.acos(clampUnit((a * a + c * c - b * b) / (2f * a * c)));
        alphaAngle.value = (float) Math.PI - gammaAngle.value - betaAngle.value;
        valid.value = true;
    }

    /** A cosine that rounding has left a hair outside what a cosine can be, brought back in. */
    private static float clampUnit(float value) {
        return value < -1f ? -1f : Math.min(value, 1f);
    }

    /** E raised to a number. */
    @RigUnit(
            id = "math.float.exponential",
            name = "Exponential",
            category = "Math|Float",
            keywords = "exp",
            pure = true)
    public static float exponential(float value) {
        return (float) Math.exp(value);
    }

    /** All the numbers of an array added up. */
    @RigUnit(
            id = "math.float.array_sum",
            name = "Array Sum",
            category = "Math|Float",
            keywords = "total",
            pure = true,
            result = "sum")
    public static float arraySum(@RigUnit.Pin(elements = float.class) RigArray array) {
        float sum = 0f;
        for (int i = 0, n = array.size(); i < n; i++) {
            sum += array.getFloat(i);
        }
        return sum;
    }

    /** The mean of the numbers of an array; nothing for an empty one. */
    @RigUnit(
            id = "math.float.array_average",
            name = "Array Average",
            category = "Math|Float",
            keywords = "mean",
            pure = true,
            result = "average")
    public static float arrayAverage(@RigUnit.Pin(elements = float.class) RigArray array) {
        int n = array.size();
        return n == 0 ? 0f : arraySum(array) / n;
    }

    // --------------------------------------------------------------------------------------------- whole numbers

    /** The sum of two whole numbers. */
    @RigUnit(id = "math.int.add", name = "Add", category = "Math|Int", keywords = "sum,plus,+", pure = true)
    public static int addInt(int a, int b) {
        return a + b;
    }

    /** One whole number less another. */
    @RigUnit(id = "math.int.subtract", name = "Subtract", category = "Math|Int", keywords = "minus,-", pure = true)
    public static int subtractInt(int a, int b) {
        return a - b;
    }

    /** Two whole numbers multiplied. */
    @RigUnit(id = "math.int.multiply", name = "Multiply", category = "Math|Int", keywords = "times,*", pure = true)
    public static int multiplyInt(@RigUnit.Pin(value = "1") int a, @RigUnit.Pin(value = "1") int b) {
        return a * b;
    }

    /** How many whole times one number goes into another; nothing when divided by nothing. */
    @RigUnit(id = "math.int.divide", name = "Divide", category = "Math|Int", keywords = "over,/", pure = true)
    public static int divideInt(int a, @RigUnit.Pin(value = "1") int b) {
        return b == 0 ? 0 : a / b;
    }

    /**
     * What is left over when one whole number is divided by another; its sign is the first number's. Nothing unless
     * the second number is above nothing.
     */
    @RigUnit(id = "math.int.modulo", name = "Modulo", category = "Math|Int", keywords = "remainder,%", pure = true)
    public static int moduloInt(int a, @RigUnit.Pin(value = "1") int b) {
        return b <= 0 ? 0 : a % b;
    }

    /** The smaller of two whole numbers. */
    @RigUnit(id = "math.int.min", name = "Minimum", category = "Math|Int", pure = true)
    public static int minInt(int a, int b) {
        return Math.min(a, b);
    }

    /** The larger of two whole numbers. */
    @RigUnit(id = "math.int.max", name = "Maximum", category = "Math|Int", pure = true)
    public static int maxInt(int a, int b) {
        return Math.max(a, b);
    }

    /**
     * A whole number raised to a whole power. A power below nothing gives a fraction, which as a whole number is
     * nothing; except of 1 and -1, whose powers are themselves, and of nothing, which has none: the largest number
     * there is stands for it.
     */
    @RigUnit(id = "math.int.pow", name = "Power", category = "Math|Int", keywords = "exponent,^", pure = true)
    public static int powInt(@RigUnit.Pin(value = "1") int a, @RigUnit.Pin(value = "1") int b) {
        if (b >= 0) {
            int result = 1;
            int power = a;
            for (int n = b; ; ) {
                if ((n & 1) != 0) {
                    result *= power;
                }
                n >>>= 1;
                if (n == 0) {
                    return result;
                }
                power *= power;
            }
        }
        if (a == 0) {
            return Integer.MAX_VALUE;
        }
        if (a == 1) {
            return 1;
        }
        if (a == -1) {
            return (b & 1) != 0 ? -1 : 1;
        }
        return 0;
    }

    /** A whole number with its sign turned round. */
    @RigUnit(id = "math.int.negate", name = "Negate", category = "Math|Int", keywords = "invert,-", pure = true)
    public static int negateInt(int value) {
        return -value;
    }

    /** A whole number without its sign. */
    @RigUnit(id = "math.int.abs", name = "Absolute", category = "Math|Int", pure = true)
    public static int absInt(int value) {
        return Math.abs(value);
    }

    /** A whole number as a number. */
    @RigUnit(id = "math.int.to_float", name = "To Float", category = "Math|Int", keywords = "convert,cast", pure = true)
    public static float toFloat(int value) {
        return value;
    }

    /** -1 for a whole number below nothing, and 1 for any other: nothing itself counts as above. */
    @RigUnit(id = "math.int.sign", name = "Sign", category = "Math|Int", pure = true)
    public static int signInt(int value) {
        return value < 0 ? -1 : 1;
    }

    /** A whole number kept between a least and a most. */
    @RigUnit(id = "math.int.clamp", name = "Clamp", category = "Math|Int", keywords = "limit,range", pure = true)
    public static int clampInt(int value, int minimum, @RigUnit.Pin(value = "1") int maximum) {
        return value < minimum ? minimum : Math.min(value, maximum);
    }

    /** Whether one whole number is more than another. */
    @RigUnit(id = "math.int.greater", name = "Greater", category = "Math|Int", keywords = ">", pure = true)
    public static boolean greaterInt(int a, int b) {
        return a > b;
    }

    /** Whether one whole number is less than another. */
    @RigUnit(id = "math.int.less", name = "Less", category = "Math|Int", keywords = "<", pure = true)
    public static boolean lessInt(int a, int b) {
        return a < b;
    }

    /** Whether one whole number is another or more. */
    @RigUnit(id = "math.int.greater_equal", name = "Greater Equal", category = "Math|Int", keywords = ">=", pure = true)
    public static boolean greaterEqualInt(int a, int b) {
        return a >= b;
    }

    /** Whether one whole number is another or less. */
    @RigUnit(id = "math.int.less_equal", name = "Less Equal", category = "Math|Int", keywords = "<=", pure = true)
    public static boolean lessEqualInt(int a, int b) {
        return a <= b;
    }

    /** All the whole numbers of an array added up. */
    @RigUnit(
            id = "math.int.array_sum",
            name = "Array Sum",
            category = "Math|Int",
            keywords = "total",
            pure = true,
            result = "sum")
    public static int arraySumInt(@RigUnit.Pin(elements = int.class) RigArray array) {
        int sum = 0;
        for (int i = 0, n = array.size(); i < n; i++) {
            sum += array.getInt(i);
        }
        return sum;
    }

    /** The mean of the whole numbers of an array, as a whole number; nothing for an empty one. */
    @RigUnit(
            id = "math.int.array_average",
            name = "Array Average",
            category = "Math|Int",
            keywords = "mean",
            pure = true,
            result = "average")
    public static int arrayAverageInt(@RigUnit.Pin(elements = int.class) RigArray array) {
        int n = array.size();
        return n == 0 ? 0 : arraySumInt(array) / n;
    }

    /**
     * A whole number as text.
     *
     * @param number     the number
     * @param paddedSize how many digits it is to have at least, zeroes going in front; no more than eight are
     *                   added, and none to a number below nothing
     */
    @RigUnit(
            id = "math.int.to_string",
            name = "Int to String",
            category = "Math|Int",
            keywords = "convert,text,pad",
            pure = true)
    public static String intToString(int number, int paddedSize) {
        String text = Integer.toString(number);
        if (number < 0) {
            return text;
        }
        int size = Math.min(8, paddedSize);
        return text.length() >= size ? text : "0".repeat(size - text.length()) + text;
    }

    // ------------------------------------------------------------------------------------------------ yes and no

    /** Yes. */
    @RigUnit(id = "math.bool.true", name = "True", category = "Math|Boolean", pure = true, result = "value")
    public static boolean constTrue() {
        return true;
    }

    /** No. */
    @RigUnit(id = "math.bool.false", name = "False", category = "Math|Boolean", pure = true, result = "value")
    public static boolean constFalse() {
        return false;
    }

    /** The other answer. */
    @RigUnit(id = "math.bool.not", name = "Not", category = "Math|Boolean", keywords = "!,invert", pure = true)
    public static boolean not(boolean value) {
        return !value;
    }

    /** Whether both are so. */
    @RigUnit(id = "math.bool.and", name = "And", category = "Math|Boolean", keywords = "&&,both", pure = true)
    public static boolean and(boolean a, boolean b) {
        return a && b;
    }

    /** Whether not both are so. */
    @RigUnit(id = "math.bool.nand", name = "Nand", category = "Math|Boolean", pure = true)
    public static boolean nand(boolean a, boolean b) {
        return !(a && b);
    }

    /** Whether either is so. */
    @RigUnit(id = "math.bool.or", name = "Or", category = "Math|Boolean", keywords = "||,either", pure = true)
    public static boolean or(boolean a, boolean b) {
        return a || b;
    }

    /** What {@link #toggled} remembers. */
    public static final class ToggledState {
        boolean initialized;
        boolean lastValue;
    }

    /** Whether an answer is another than it was the last time this was asked; not so the first time. */
    @RigUnit(
            id = "math.bool.toggled",
            name = "Toggled",
            category = "Math|Boolean",
            keywords = "changed,edge",
            pure = true,
            varying = true,
            result = "toggled")
    public static boolean toggled(boolean value, @RigUnit.State ToggledState state) {
        boolean toggled = state.initialized && state.lastValue != value;
        state.initialized = true;
        state.lastValue = value;
        return toggled;
    }

    /** What {@link #flipFlop} remembers. */
    public static final class FlipFlopState {
        boolean started;
        boolean lastValue;
        float timeLeft;
    }

    /**
     * An answer that turns to the other each time a length of time has gone by.
     *
     * @param startValue what it is to begin with
     * @param duration   how long it stays one answer, in seconds
     */
    @RigUnit(
            id = "math.bool.flip_flop",
            name = "FlipFlop",
            category = "Math|Boolean",
            keywords = "alternate,blink,timer",
            pure = true,
            varying = true)
    public static boolean flipFlop(
            @RigUnit.Pin(constant = true) boolean startValue,
            float duration,
            @RigUnit.State FlipFlopState state,
            @RigUnit.Context RigClock clock) {
        if (!state.started) {
            state.started = true;
            state.lastValue = !startValue;
        }
        state.timeLeft -= clock.deltaTime();
        if (state.timeLeft <= 0f) {
            state.lastValue = !state.lastValue;
            state.timeLeft = duration;
        }
        return state.lastValue;
    }

    /** What {@link #once} remembers. */
    public static final class OnceState {
        boolean lastValue = true;
        boolean result;
        float timeLeft;
    }

    /**
     * Yes for a length of time from when it is first asked, and no ever after.
     *
     * @param duration how long it is yes, in seconds: with none, the one time it is first asked
     */
    @RigUnit(
            id = "math.bool.once",
            name = "Once",
            category = "Math|Boolean",
            keywords = "first,start,pulse",
            pure = true,
            varying = true)
    public static boolean once(
            @RigUnit.Pin(constant = true) float duration,
            @RigUnit.State OnceState state,
            @RigUnit.Context RigClock clock) {
        if (!state.result && state.lastValue) {
            state.timeLeft = duration;
        }
        state.result = state.lastValue;
        state.timeLeft -= clock.deltaTime();
        if (state.timeLeft <= 0f) {
            state.lastValue = false;
        }
        return state.result;
    }

    /** An answer as a number: 1 for yes, 0 for no. */
    @RigUnit(
            id = "math.bool.to_float",
            name = "To Float",
            category = "Math|Boolean",
            keywords = "convert,cast",
            pure = true)
    public static float boolToFloat(boolean value) {
        return value ? 1f : 0f;
    }

    /** An answer as a whole number: 1 for yes, 0 for no. */
    @RigUnit(
            id = "math.bool.to_int",
            name = "To Integer",
            category = "Math|Boolean",
            keywords = "convert,cast",
            pure = true)
    public static int boolToInt(boolean value) {
        return value ? 1 : 0;
    }

    /**
     * Whether any answer of an array is yes.
     *
     * @param isEmpty whether the array has nothing in it
     */
    @RigUnit(id = "math.bool.any", name = "Any", category = "Math|Boolean", keywords = "or,some", pure = true)
    public static boolean any(@RigUnit.Pin(elements = boolean.class) RigArray array, @RigUnit.Out BoolRef isEmpty) {
        isEmpty.value = array.isEmpty();
        for (int i = 0, n = array.size(); i < n; i++) {
            if (array.getInt(i) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether every answer of an array is yes; so for an empty one.
     *
     * @param isEmpty whether the array has nothing in it
     */
    @RigUnit(id = "math.bool.all", name = "All", category = "Math|Boolean", keywords = "and,every", pure = true)
    public static boolean all(@RigUnit.Pin(elements = boolean.class) RigArray array, @RigUnit.Out BoolRef isEmpty) {
        isEmpty.value = array.isEmpty();
        for (int i = 0, n = array.size(); i < n; i++) {
            if (array.getInt(i) == 0) {
                return false;
            }
        }
        return true;
    }
}
