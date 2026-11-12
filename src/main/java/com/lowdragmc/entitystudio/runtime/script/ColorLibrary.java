package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.Colors;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>The colour maths</b> — Unreal's {@code Math|Color} ({@code KismetMathLibrary.h:3000-3230}, bodies in
 * {@code KismetMathLibrary.inl:3431-3780} and {@code Color.cpp}) and its colour conversions, on the colour pin a script
 * carries: an {@code HDRColor}, read and made as Unreal's {@code FLinearColor} — four floats, red green blue past 1
 * where the colour is brighter than white (doc 49).
 *
 * <p>Not here: the seven {@code LinearColor_Set…} — each changes a colour variable in place ({@code UPARAM(ref)}), which
 * a script's pins cannot yet name; and whatever takes or makes an 8-bit {@code FColor} ({@code To RGBE},
 * {@code Quantize}, {@code To Color}), a type a script has no pin for — a colour an API keeps as an int is converted on
 * its own pin.
 */
@ScriptClass(category = "math/es_color", threadSafe = true)
public final class ColorLibrary {

    private ColorLibrary() {}

    // ---- the colours with names: FLinearColor::White … Transparent ----

    /** White, 1 1 1 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorWhite() {
        return make(1f, 1f, 1f, 1f);
    }

    /** Gray, 0.5 0.5 0.5 1. */
    @ScriptCallable(pure = true, keywords = "grey")
    public static HDRColor linearColorGray() {
        return make(0.5f, 0.5f, 0.5f, 1f);
    }

    /** Black, 0 0 0 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorBlack() {
        return make(0f, 0f, 0f, 1f);
    }

    /** Red, 1 0 0 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorRed() {
        return make(1f, 0f, 0f, 1f);
    }

    /** Green, 0 1 0 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorGreen() {
        return make(0f, 1f, 0f, 1f);
    }

    /** Blue, 0 0 1 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorBlue() {
        return make(0f, 0f, 1f, 1f);
    }

    /** Yellow, 1 1 0 1. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorYellow() {
        return make(1f, 1f, 0f, 1f);
    }

    /** Nothing at all, 0 0 0 0. */
    @ScriptCallable(pure = true)
    public static HDRColor linearColorTransparent() {
        return make(0f, 0f, 0f, 0f);
    }

    // ---- made and taken apart ----

    /**
     * A colour from its four channels — Unreal's {@code Make Color}. Red, green or blue past 1 is brighter than white.
     *
     * @param r red
     * @param g green
     * @param b blue
     * @param a alpha: 1 opaque, 0 not there
     */
    @ScriptCallable(
            pure = true,
            keywords = {"construct", "build"})
    public static HDRColor makeColor(float r, float g, float b, @ScriptPin(defaultValue = "1") float a) {
        return make(r, g, b, a);
    }

    /**
     * A colour's four channels — Unreal's {@code Break Color}.
     *
     * @param inColor the colour
     */
    @ScriptCallable(pure = true)
    @ScriptPin(split = true)
    public static ColorChannels breakColor(HDRColor inColor) {
        float[] c = channels(inColor);
        return new ColorChannels(c[0], c[1], c[2], c[3]);
    }

    /**
     * A colour's channels, each its own pin.
     *
     * @param r red
     * @param g green
     * @param b blue
     * @param a alpha
     */
    @ScriptStruct
    @ScriptClass(category = "math/es_color")
    public record ColorChannels(
            @ScriptProperty float r, @ScriptProperty float g, @ScriptProperty float b, @ScriptProperty float a) {}

    // ---- HSV ----

    /**
     * A colour from a hue, a saturation and a value — Unreal's {@code HSV to RGB}.
     *
     * @param h hue, degrees around the colour wheel: 0 red, 120 green, 240 blue
     * @param s saturation, 0 grey to 1 the pure hue
     * @param v value — brightness; past 1 brighter than white
     * @param a alpha
     */
    @ScriptCallable(pure = true, displayName = "HSV to RGB")
    public static HDRColor hsvToRgb(float h, float s, float v, @ScriptPin(defaultValue = "1") float a) {
        return fromHsv(h, s, v, a);
    }

    /**
     * A colour holding a hue, saturation and value in its red, green and blue, made into the colour they name —
     * Unreal's {@code HSV to RGB (Vector)}.
     *
     * @param hsv hue in red, saturation in green, value in blue
     * @return the colour
     */
    @ScriptCallable(
            pure = true,
            displayName = "HSV to RGB (Vector)",
            keywords = {"cast", "convert"})
    @ScriptPin(name = "RGB")
    public static HDRColor hsvToRgbVector(@ScriptPin(name = "HSV") HDRColor hsv) {
        float[] c = channels(hsv);
        return fromHsv(c[0], c[1], c[2], c[3]);
    }

    /**
     * Unreal's {@code HSV to RGB linear color}: the same as HSV to RGB (Vector), handed back as its result.
     *
     * @param hsv hue in red, saturation in green, value in blue
     */
    @ScriptCallable(
            pure = true,
            displayName = "HSV to RGB linear color",
            keywords = {"cast", "convert"})
    public static HDRColor hsvToRgbLinear(@ScriptPin(name = "HSV") HDRColor hsv) {
        return hsvToRgbVector(hsv);
    }

    /**
     * A colour's hue, saturation and value — Unreal's {@code RGB to HSV}.
     *
     * @param inColor the colour
     */
    @ScriptCallable(pure = true, displayName = "RGB to HSV")
    @ScriptPin(split = true)
    public static HsvChannels rgbToHsv(HDRColor inColor) {
        float[] hsv = toHsv(channels(inColor));
        return new HsvChannels(hsv[0], hsv[1], hsv[2], hsv[3]);
    }

    /**
     * A colour's hue, saturation and value, each its own pin.
     *
     * @param h hue, degrees: 0 to 360
     * @param s saturation, 0 to 1
     * @param v value — the brightest channel
     * @param a alpha
     */
    @ScriptStruct
    @ScriptClass(category = "math/es_color")
    public record HsvChannels(
            @ScriptProperty float h, @ScriptProperty float s, @ScriptProperty float v, @ScriptProperty float a) {}

    /**
     * A colour's hue, saturation and value in the red, green and blue of a colour — Unreal's {@code RGB to HSV (Vector)}.
     *
     * @param rgb the colour
     * @return hue in red, saturation in green, value in blue
     */
    @ScriptCallable(
            pure = true,
            displayName = "RGB to HSV (Vector)",
            keywords = {"cast", "convert"})
    @ScriptPin(name = "HSV")
    public static HDRColor rgbToHsvVector(@ScriptPin(name = "RGB") HDRColor rgb) {
        float[] hsv = toHsv(channels(rgb));
        return make(hsv[0], hsv[1], hsv[2], hsv[3]);
    }

    /**
     * Unreal's {@code RGB to HSV (LinearColor)}: the same as RGB to HSV (Vector), handed back as its result.
     *
     * @param rgb the colour
     */
    @ScriptCallable(
            pure = true,
            displayName = "RGB to HSV (LinearColor)",
            keywords = {"cast", "convert"})
    public static HDRColor rgbLinearToHsv(@ScriptPin(name = "RGB") HDRColor rgb) {
        return rgbToHsvVector(rgb);
    }

    // ---- conversions — what a wire does by itself (PinTypes.colorWire), as nodes, and to and from text ----

    /**
     * A grey as bright as a number, alpha 1 — Unreal's {@code To LinearColor (Float)}. A number wired straight into a
     * colour is read the same way.
     *
     * @param inFloat the brightness of each of red, green and blue
     */
    @ScriptCallable(
            pure = true,
            displayName = "To LinearColor (Float)",
            keywords = {"cast", "convert"})
    public static HDRColor convFloatToLinearColor(float inFloat) {
        return make(inFloat, inFloat, inFloat, 1f);
    }

    /**
     * A vector's x y z as a colour's red green blue, alpha 1 — Unreal's {@code To LinearColor (Vector)}. A vector wired
     * straight into a colour is read the same way.
     *
     * @param inVec the vector
     */
    @ScriptCallable(
            pure = true,
            displayName = "To LinearColor (Vector)",
            keywords = {"cast", "convert"})
    public static HDRColor convVectorToLinearColor(Vector3fc inVec) {
        return make(inVec.x(), inVec.y(), inVec.z(), 1f);
    }

    /**
     * A colour's red green blue as a vector's x y z — Unreal's {@code To Vector (LinearColor)}. A colour wired
     * straight into a vector is read the same way.
     *
     * @param inLinearColor the colour
     */
    @ScriptCallable(
            pure = true,
            displayName = "To Vector (LinearColor)",
            keywords = {"cast", "convert"})
    public static Vector3f convLinearColorToVector(HDRColor inLinearColor) {
        float[] c = channels(inLinearColor);
        return new Vector3f(c[0], c[1], c[2]);
    }

    /**
     * A colour as text, {@code (R=…,G=…,B=…,A=…)} — Unreal's {@code To String (LinearColor)}, which String To Color
     * reads back.
     *
     * @param inColor the colour
     */
    @ScriptCallable(
            pure = true,
            displayName = "To String (LinearColor)",
            keywords = {"cast", "convert", "text"})
    public static String convColorToString(HDRColor inColor) {
        float[] c = channels(inColor);
        return String.format(Locale.ROOT, "(R=%f,G=%f,B=%f,A=%f)", c[0], c[1], c[2], c[3]);
    }

    /**
     * A colour read out of text holding {@code R=}, {@code G=} and {@code B=}, and {@code A=} or not — Unreal's
     * {@code String To Color}.
     *
     * @param inString the text
     */
    @ScriptCallable(
            pure = true,
            displayName = "String To Color",
            keywords = {"cast", "convert", "parse", "text"})
    @ScriptPin(split = true)
    public static ColorFromString convStringToColor(String inString) {
        Float r = valueAfter(inString, "R=");
        Float g = valueAfter(inString, "G=");
        Float b = valueAfter(inString, "B=");
        Float a = valueAfter(inString, "A=");
        boolean valid = r != null && g != null && b != null;
        return new ColorFromString(
                make(r == null ? 0f : r, g == null ? 0f : g, b == null ? 0f : b, a == null ? 1f : a), valid);
    }

    /**
     * What String To Color read.
     *
     * @param outConvertedColor the colour; black when the text did not hold one
     * @param outIsValid        whether it held red, green and blue
     */
    @ScriptStruct
    @ScriptClass(category = "math/es_color")
    public record ColorFromString(@ScriptProperty HDRColor outConvertedColor, @ScriptProperty boolean outIsValid) {}

    /**
     * A colour as the hex a colour picker shows, {@code RRGGBBAA} — Unreal's {@code ToHex}. Each channel is rounded to
     * a byte as the picker rounds it, not turned to sRGB first: Minecraft draws the numbers as they are.
     *
     * @param inColor the colour
     */
    @ScriptCallable(
            pure = true,
            displayName = "ToHex",
            keywords = {"hex", "text"})
    public static String toHexLinearColor(HDRColor inColor) {
        float[] c = channels(inColor);
        return String.format(
                Locale.ROOT,
                "%02X%02X%02X%02X",
                Colors.channel(c[0]),
                Colors.channel(c[1]),
                Colors.channel(c[2]),
                Colors.channel(c[3]));
    }

    // ---- reading one ----

    /**
     * A colour moved toward grey by its own brightness — Unreal's {@code Desaturate (LinearColor)}: 0 leaves it, 1 is
     * the grey; the alpha goes toward 0 with it, as Unreal's does.
     *
     * @param inColor        the colour
     * @param inDesaturation how far: 0 none, 1 all the way
     */
    @ScriptCallable(pure = true, displayName = "Desaturate (LinearColor)")
    public static HDRColor linearColorDesaturated(HDRColor inColor, float inDesaturation) {
        float[] c = channels(inColor);
        float lum = luminance(c);
        return make(
                lerp(c[0], lum, inDesaturation),
                lerp(c[1], lum, inDesaturation),
                lerp(c[2], lum, inDesaturation),
                lerp(c[3], 0f, inDesaturation));
    }

    /**
     * How far apart two colours are, alpha included — Unreal's {@code Distance (LinearColor)}.
     *
     * @param c1 one colour
     * @param c2 the other
     */
    @ScriptCallable(pure = true, displayName = "Distance (LinearColor)", keywords = "magnitude")
    public static float linearColorDistance(HDRColor c1, HDRColor c2) {
        float[] a = channels(c1);
        float[] b = channels(c2);
        float dr = b[0] - a[0], dg = b[1] - a[1], db = b[2] - a[2], da = b[3] - a[3];
        return (float) Math.sqrt(dr * dr + dg * dg + db * db + da * da);
    }

    /**
     * The colour with another alpha — Unreal's {@code New Opacity (LinearColor)}.
     *
     * @param inColor   the colour
     * @param inOpacity its new alpha
     */
    @ScriptCallable(
            pure = true,
            displayName = "New Opacity (LinearColor)",
            keywords = {"alpha", "opacity"})
    public static HDRColor linearColorToNewOpacity(HDRColor inColor, float inOpacity) {
        float[] c = channels(inColor);
        return make(c[0], c[1], c[2], inOpacity);
    }

    /**
     * How bright a colour looks — Unreal's {@code Luminance (LinearColor)}, weighted by its working colour space's
     * factors (sRGB's: 0.2126, 0.7152, 0.0722).
     *
     * @param inColor the colour
     */
    @ScriptCallable(pure = true, displayName = "Luminance (LinearColor)", keywords = "brightness")
    public static float linearColorGetLuminance(HDRColor inColor) {
        return luminance(channels(inColor));
    }

    /**
     * The largest of a colour's four channels — Unreal's {@code Max (LinearColor)}.
     *
     * @param inColor the colour
     */
    @ScriptCallable(pure = true, displayName = "Max (LinearColor)")
    public static float linearColorGetMax(HDRColor inColor) {
        float[] c = channels(inColor);
        return Math.max(Math.max(Math.max(c[0], c[1]), c[2]), c[3]);
    }

    /**
     * The smallest of a colour's four channels — Unreal's {@code Min (LinearColor)}.
     *
     * @param inColor the colour
     */
    @ScriptCallable(pure = true, displayName = "Min (LinearColor)")
    public static float linearColorGetMin(HDRColor inColor) {
        float[] c = channels(inColor);
        return Math.min(Math.min(Math.min(c[0], c[1]), c[2]), c[3]);
    }

    // ---- between two ----

    /**
     * Part of the way from one colour to another, channel by channel — Unreal's {@code Lerp (LinearColor)}.
     *
     * @param a     where it starts, at 0
     * @param b     where it ends, at 1
     * @param alpha how far
     */
    @ScriptCallable(
            pure = true,
            displayName = "Lerp (LinearColor)",
            keywords = {"blend", "mix"})
    public static HDRColor linearColorLerp(HDRColor a, HDRColor b, float alpha) {
        float[] x = channels(a);
        float[] y = channels(b);
        return make(
                x[0] + alpha * (y[0] - x[0]),
                x[1] + alpha * (y[1] - x[1]),
                x[2] + alpha * (y[2] - x[2]),
                x[3] + alpha * (y[3] - x[3]));
    }

    /**
     * Part of the way from one colour to another round the colour wheel — Unreal's {@code Lerp Using HSV
     * (LinearColor)}: the hue the short way, saturation, value and alpha straight.
     *
     * @param a     where it starts, at 0
     * @param b     where it ends, at 1
     * @param alpha how far
     */
    @ScriptCallable(
            pure = true,
            displayName = "Lerp Using HSV (LinearColor)",
            keywords = {"blend", "mix", "hue"})
    public static HDRColor linearColorLerpUsingHSV(HDRColor a, HDRColor b, float alpha) {
        float[] from = channels(a);
        float[] to = channels(b);
        float[] fromHsv = toHsv(from);
        float[] toHsv = toHsv(to);
        float fromHue = fromHsv[0];
        float toHue = toHsv[0];
        // the shortest way to the new hue (Color.cpp:445-480)
        if (Math.abs(fromHue - toHue) > 180f) {
            if (toHue > fromHue) {
                fromHue += 360f;
            } else {
                toHue += 360f;
            }
        }
        float hue = lerp(fromHue, toHue, alpha) % 360f;
        if (hue < 0f) {
            hue += 360f;
        }
        float[] rgb = hsvToRgbChannels(hue, lerp(fromHsv[1], toHsv[1], alpha), lerp(fromHsv[2], toHsv[2], alpha));
        return make(rgb[0], rgb[1], rgb[2], lerp(from[3], to[3], alpha));
    }

    /**
     * Whether two colours are within a tolerance of each other in every channel — Unreal's {@code Near Equal
     * (LinearColor)}.
     *
     * @param a         one colour
     * @param b         the other
     * @param tolerance how far apart a channel may be
     */
    @ScriptCallable(
            pure = true,
            displayName = "Near Equal (LinearColor)",
            keywords = {"==", "equal"})
    public static boolean linearColorIsNearEqual(
            HDRColor a, HDRColor b, @ScriptPin(defaultValue = "1.e-4") float tolerance) {
        float[] x = channels(a);
        float[] y = channels(b);
        return Math.abs(x[0] - y[0]) < tolerance
                && Math.abs(x[1] - y[1]) < tolerance
                && Math.abs(x[2] - y[2]) < tolerance
                && Math.abs(x[3] - y[3]) < tolerance;
    }

    /**
     * Whether two colours are the same in every channel — Unreal's {@code Equal (LinearColor)}.
     *
     * @param a one colour
     * @param b the other
     */
    @ScriptCallable(
            pure = true,
            displayName = "Equal (LinearColor)",
            keywords = {"==", "equal"})
    public static boolean equalEqualLinearColorLinearColor(HDRColor a, HDRColor b) {
        float[] x = channels(a);
        float[] y = channels(b);
        return x[0] == y[0] && x[1] == y[1] && x[2] == y[2] && x[3] == y[3];
    }

    /**
     * Whether two colours differ in any channel — Unreal's {@code Not Equal (LinearColor)}.
     *
     * @param a one colour
     * @param b the other
     */
    @ScriptCallable(
            pure = true,
            displayName = "Not Equal (LinearColor)",
            keywords = {"!=", "not equal"})
    public static boolean notEqualLinearColorLinearColor(HDRColor a, HDRColor b) {
        return !equalEqualLinearColorLinearColor(a, b);
    }

    /**
     * Channel by channel, alpha included — Unreal's {@code LinearColor + LinearColor}.
     *
     * @param a one colour
     * @param b the other
     */
    @ScriptCallable(
            pure = true,
            displayName = "LinearColor + LinearColor",
            keywords = {"+", "add", "plus"})
    public static HDRColor addLinearColorLinearColor(HDRColor a, HDRColor b) {
        float[] x = channels(a);
        float[] y = channels(b);
        return make(x[0] + y[0], x[1] + y[1], x[2] + y[2], x[3] + y[3]);
    }

    /**
     * Channel by channel, alpha included — Unreal's {@code LinearColor - LinearColor}.
     *
     * @param a the colour taken from
     * @param b the colour taken
     */
    @ScriptCallable(
            pure = true,
            displayName = "LinearColor - LinearColor",
            keywords = {"-", "subtract", "minus"})
    public static HDRColor subtractLinearColorLinearColor(HDRColor a, HDRColor b) {
        float[] x = channels(a);
        float[] y = channels(b);
        return make(x[0] - y[0], x[1] - y[1], x[2] - y[2], x[3] - y[3]);
    }

    /**
     * Channel by channel, alpha included — Unreal's {@code LinearColor * LinearColor}: a tint.
     *
     * @param a one colour
     * @param b the other
     */
    @ScriptCallable(
            pure = true,
            displayName = "LinearColor * LinearColor",
            keywords = {"*", "multiply", "tint"})
    public static HDRColor multiplyLinearColorLinearColor(HDRColor a, HDRColor b) {
        float[] x = channels(a);
        float[] y = channels(b);
        return make(x[0] * y[0], x[1] * y[1], x[2] * y[2], x[3] * y[3]);
    }

    /**
     * Every channel, alpha included, by a number — Unreal's {@code LinearColor * Float}.
     *
     * @param a the colour
     * @param b the number
     */
    @ScriptCallable(
            pure = true,
            displayName = "LinearColor * Float",
            keywords = {"*", "multiply"})
    public static HDRColor multiplyLinearColorFloat(HDRColor a, float b) {
        float[] x = channels(a);
        return make(x[0] * b, x[1] * b, x[2] * b, x[3] * b);
    }

    /**
     * Channel by channel, alpha included — Unreal's {@code LinearColor / LinearColor}.
     *
     * @param a the colour divided
     * @param b the colour divided by
     */
    @ScriptCallable(
            pure = true,
            displayName = "LinearColor / LinearColor",
            keywords = {"/", "divide"})
    public static HDRColor divideLinearColorLinearColor(HDRColor a, HDRColor b) {
        float[] x = channels(a);
        float[] y = channels(b);
        return make(x[0] / y[0], x[1] / y[1], x[2] / y[2], x[3] / y[3]);
    }

    /**
     * One of two colours — Unreal's {@code Select Color}.
     *
     * @param a       the colour when Select A
     * @param b       the colour otherwise
     * @param selectA which
     */
    @ScriptCallable(
            pure = true,
            keywords = {"choose", "pick"})
    public static HDRColor selectColor(HDRColor a, HDRColor b, boolean selectA) {
        return new HDRColor(selectA ? a : b);
    }

    // ---- the maths, on FLinearColor's four floats ----

    /** Unreal's working-colour-space luminance factors, sRGB primaries ({@code Color.cpp:301-306}). */
    private static final float LUMINANCE_R = 0.2126390059f;

    private static final float LUMINANCE_G = 0.7151686788f;
    private static final float LUMINANCE_B = 0.0721923154f;

    /** The colour as FLinearColor's four floats: the intensity folded into red green blue. */
    static float[] channels(HDRColor color) {
        float intensity = color.getIntensity();
        return new float[] {color.getR() * intensity, color.getG() * intensity, color.getB() * intensity, color.getA()};
    }

    /** FLinearColor's four floats as a colour. */
    static HDRColor make(float r, float g, float b, float a) {
        return HDRColor.fromPremultiplied(r, g, b, a);
    }

    private static float luminance(float[] c) {
        return c[0] * LUMINANCE_R + c[1] * LUMINANCE_G + c[2] * LUMINANCE_B;
    }

    private static float lerp(float a, float b, float alpha) {
        return a + (b - a) * alpha;
    }

    /** {@code FLinearColor::LinearRGBToHSV} ({@code Color.cpp:383-408}): hue, saturation, value, alpha. */
    private static float[] toHsv(float[] c) {
        float min = Math.min(Math.min(c[0], c[1]), c[2]);
        float max = Math.max(Math.max(c[0], c[1]), c[2]);
        float range = max - min;
        if (max <= 0f) {
            return new float[] {0f, 0f, 0f, c[3]};
        }
        float hue = max == min
                ? 0f
                : max == c[0]
                        ? ((c[1] - c[2]) / range * 60f + 360f) % 360f
                        : max == c[1]
                                ? (c[2] - c[0]) / range * 60f + 120f
                                : max == c[2] ? (c[0] - c[1]) / range * 60f + 240f : 0f;
        return new float[] {hue, range / max, max, c[3]};
    }

    private static HDRColor fromHsv(float h, float s, float v, float a) {
        float[] rgb = hsvToRgbChannels(h, s, v);
        return make(rgb[0], rgb[1], rgb[2], a);
    }

    /** {@code FLinearColor::HSVToLinearRGB} ({@code Color.cpp:411-443}): the hue wrapped, saturation clamped, value as it is. */
    private static float[] hsvToRgbChannels(float h, float s, float v) {
        float hue = h % 360f;
        if (hue < 0f) {
            hue += 360f;
        }
        float saturation = Math.max(0f, Math.min(1f, s));
        float hDiv60 = hue / 60f;
        int floor = (int) hDiv60;
        float fraction = hDiv60 - floor;
        float[] values = {
            v, v * (1f - saturation), v * (1f - fraction * saturation), v * (1f - (1f - fraction) * saturation)
        };
        int[][] swizzle = {{0, 3, 1}, {2, 0, 1}, {1, 0, 3}, {1, 2, 0}, {3, 1, 0}, {0, 1, 2}};
        int[] pick = swizzle[floor % 6];
        return new float[] {values[pick[0]], values[pick[1]], values[pick[2]]};
    }

    /**
     * {@code FParse::Value}: the number after the first {@code key} in {@code text}, any case — 0 when what follows is
     * not one, as {@code Atof} reads it; null only when the key is not there.
     */
    private static Float valueAfter(String text, String key) {
        int at = text.toUpperCase(Locale.ROOT).indexOf(key);
        if (at < 0) {
            return null;
        }
        Matcher number = NUMBER.matcher(text);
        int from = at + key.length();
        return number.find(from) && number.start() == from
                ? Float.parseFloat(number.group().strip())
                : 0f;
    }

    private static final Pattern NUMBER = Pattern.compile("\\s*[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?");
}
