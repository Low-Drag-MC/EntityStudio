package com.lowdragmc.entitystudio.core.curve;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import java.util.List;
import java.util.function.Supplier;

/**
 * <b>The curve library's built-in shapes</b> (doc 53 §4) — what a curve field offers to copy in before an author has saved any
 * curve of their own, as Photon's curve library does ({@code CurveResource.buildBuiltin}): rising and falling lines, smooth
 * steps, ease in / out, a bump and a dip, and the shapes of Unreal's blend options ({@link AlphaBlendOption}) over 0–1 — so a
 * Custom blend can start from the built-in shape it is replacing.
 *
 * <p>Each is a fresh curve each time ({@link Preset#curve()}): a preset is copied into whatever takes it, never shared. The
 * polynomial shapes are exact (a cubic key pair is any polynomial up to the third degree); Unreal's other blend shapes are read
 * off the formula at a few keys, their tangents its slope there, and come within a hundredth of it.
 */
public final class CurvePresets {

    /** A built-in shape: its name in the library, and a new curve of it. */
    public record Preset(String name, Supplier<RichCurve> curve) {}

    /** The slope at an end key past which the key takes the slope to its neighbour instead: a circle's end is upright. */
    private static final float STEEPEST_END = 8.0f;

    private static final float SLOPE_STEP = 1e-4f;

    public static final List<Preset> ALL = List.of(
            new Preset("Linear", () -> line(0, 1)),
            new Preset("Linear Down", () -> line(1, 0)),
            new Preset("Smooth", () -> cubic(new float[] {0, 1}, new float[] {0, 1}, new float[] {0, 0})),
            new Preset("Smooth Down", () -> cubic(new float[] {0, 1}, new float[] {1, 0}, new float[] {0, 0})),
            new Preset("Ease In", () -> cubic(new float[] {0, 1}, new float[] {0, 1}, new float[] {0, 2})),
            new Preset("Ease Out", () -> cubic(new float[] {0, 1}, new float[] {0, 1}, new float[] {2, 0})),
            new Preset("Sinusoidal", () -> sampled(AlphaBlendOption.SINUSOIDAL, 0, 0.25f, 0.5f, 0.75f, 1)),
            new Preset(
                    "Quadratic In Out",
                    () -> cubic(new float[] {0, 0.5f, 1}, new float[] {0, 0.5f, 1}, new float[] {0, 2, 0})),
            new Preset(
                    "Cubic In Out",
                    () -> cubic(new float[] {0, 0.5f, 1}, new float[] {0, 0.5f, 1}, new float[] {0, 3, 0})),
            new Preset("Quartic In Out", () -> sampled(AlphaBlendOption.QUARTIC_IN_OUT, 0, 0.25f, 0.5f, 0.75f, 1)),
            new Preset("Quintic In Out", () -> sampled(AlphaBlendOption.QUINTIC_IN_OUT, 0, 0.25f, 0.5f, 0.75f, 1)),
            // a circle's end is upright: keys closer and closer to it
            new Preset(
                    "Circular In", () -> sampled(AlphaBlendOption.CIRCULAR_IN, 0, 0.5f, 0.8f, 0.95f, 0.99f, 0.998f, 1)),
            new Preset(
                    "Circular Out",
                    () -> sampled(AlphaBlendOption.CIRCULAR_OUT, 0, 0.002f, 0.01f, 0.05f, 0.2f, 0.5f, 1)),
            new Preset(
                    "Circular In Out",
                    () -> sampled(
                            AlphaBlendOption.CIRCULAR_IN_OUT,
                            0,
                            0.25f,
                            0.4f,
                            0.475f,
                            0.495f,
                            0.499f,
                            0.501f,
                            0.505f,
                            0.525f,
                            0.6f,
                            0.75f,
                            1)),
            new Preset("Exp In", () -> sampled(AlphaBlendOption.EXP_IN, 0, 0.5f, 0.75f, 0.9f, 1)),
            new Preset("Exp Out", () -> sampled(AlphaBlendOption.EXP_OUT, 0, 0.1f, 0.25f, 0.5f, 1)),
            new Preset(
                    "Exp In Out",
                    () -> sampled(AlphaBlendOption.EXP_IN_OUT, 0, 0.25f, 0.375f, 0.45f, 0.5f, 0.55f, 0.625f, 0.75f, 1)),
            new Preset("Bump", () -> cubic(new float[] {0, 0.5f, 1}, new float[] {0, 1, 0}, new float[] {0, 0, 0})),
            new Preset("Dip", () -> cubic(new float[] {0, 0.5f, 1}, new float[] {1, 0, 1}, new float[] {0, 0, 0})));

    private CurvePresets() {}

    /** A new Linear: (0, 0) to (1, 1) — what a blend's curve of no keys is shown as, the line it plays. */
    public static RichCurve linear() {
        return line(0, 1);
    }

    /** Two Linear keys, (0, {@code from}) and (1, {@code to}). */
    private static RichCurve line(float from, float to) {
        RichCurve curve = new RichCurve();
        curve.addKey(0, from);
        curve.addKey(1, to);
        return curve;
    }

    /** Cubic User keys at {@code times}, through {@code values}, the slope there {@code slopes} on both sides. */
    private static RichCurve cubic(float[] times, float[] values, float[] slopes) {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < times.length; i++) {
            RichCurveKey key = curve.addKey(times[i], values[i]);
            key.interpMode = RichCurveInterpMode.CUBIC;
            key.tangentMode = RichCurveTangentMode.USER;
            key.arriveTangent = slopes[i];
            key.leaveTangent = slopes[i];
        }
        return curve;
    }

    /**
     * Cubic User keys on {@code option}'s shape at {@code times}, each taking its slope there. An end key's slope is read just
     * inside the end, not across it (Unreal's exponential shapes jump by a thousandth right at 0 and 1); where the shape is
     * upright there, it takes the slope to the neighbouring key instead.
     */
    private static RichCurve sampled(AlphaBlendOption option, float... times) {
        float[] values = new float[times.length];
        float[] slopes = new float[times.length];
        for (int i = 0; i < times.length; i++) {
            values[i] = option.apply(times[i]);
        }
        int last = times.length - 1;
        for (int i = 0; i <= last; i++) {
            float t = times[i];
            float slope;
            if (i == 0) {
                slope = (option.apply(t + 2 * SLOPE_STEP) - option.apply(t + SLOPE_STEP)) / SLOPE_STEP;
            } else if (i == last) {
                slope = (option.apply(t - SLOPE_STEP) - option.apply(t - 2 * SLOPE_STEP)) / SLOPE_STEP;
            } else {
                slope = (option.apply(t + SLOPE_STEP) - option.apply(t - SLOPE_STEP)) / (2 * SLOPE_STEP);
            }
            if ((i == 0 || i == last) && Math.abs(slope) > STEEPEST_END) {
                int neighbour = i == 0 ? 1 : i - 1;
                slope = (values[neighbour] - values[i]) / (times[neighbour] - t);
            }
            slopes[i] = slope;
        }
        return cubic(times, values, slopes);
    }
}
