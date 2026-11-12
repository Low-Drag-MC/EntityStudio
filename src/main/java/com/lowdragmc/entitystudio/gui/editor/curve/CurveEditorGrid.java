package com.lowdragmc.entitystudio.gui.editor.curve;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Where the curve asset editor's grid lines go, and what snapping lands on</b> — Unreal's curve editor grid: the time lines
 * from the time-snap frame rate ({@code FFrameRate::ComputeGridSpacing}, {@code FrameRate.cpp:232-333};
 * {@code FCurveEditor::ConstructXGridLines}, {@code CurveEditor.cpp:1372-1399}), the value lines automatic or a fixed spacing
 * ({@code CurveEditorHelpers.cpp:85-166}), and Unreal's {@code FCurveSnapMetrics} ({@code CurveEditorSnapMetrics.h:12-45}).
 */
public final class CurveEditorGrid {

    /** Unreal's {@code ComputeGridSpacing} arguments in {@code ConstructXGridLines}. */
    static final float MIN_TICK_PX = 30.0f;

    static final float DESIRED_MAJOR_TICK_PX = 120.0f;
    /** Unreal's minor divisions of the automatic value grid. */
    static final int MINOR_DIVISIONS = 4;

    private CurveEditorGrid() {}

    /** One grid's lines in values: the major ones (each with its label, or null) and the minor ones. */
    public record Lines(List<Double> major, List<String> labels, List<Double> minor) {}

    /** {@code ComputeGridSpacing}'s answer: the major interval in seconds and the minor divisions of it. */
    record Spacing(double majorInterval, int minorDivisions) {}

    /**
     * Unreal's {@code FFrameRate::ComputeGridSpacing}: a major interval near {@code desiredMajorTickPx} — whole seconds,
     * minutes or hours past half a second a tick, else whole frames — and how many minor lines fit in it at
     * {@code minTickPx} or more apart. Null when nothing can be shown.
     */
    @Nullable
    static Spacing computeGridSpacing(double fps, float pixelsPerSecond, float minTickPx, float desiredMajorTickPx) {
        if (pixelsPerSecond <= 0.f) {
            return null;
        }
        // FMath::RoundToDouble: the floor of a half more
        int roundedFps = (int) Math.max(0.0, Math.min(Math.floor(fps + 0.5), Integer.MAX_VALUE));
        final float timeDisplayThresholdExponent = -0.169f;
        final float timeExponent = logX(60.f, minTickPx / pixelsPerSecond);
        double majorInterval;
        int minorDivisions;
        if (timeExponent >= timeDisplayThresholdExponent) {
            // hours, minutes or seconds
            final float timeOrder =
                    (float) Math.pow(60.f, (float) Math.floor(logX(60.f, desiredMajorTickPx / pixelsPerSecond)));
            final int[] desirableBases = {1, 2, 5, 10, 30, 60};
            final float scaleFloat = (float) Math.ceil(desiredMajorTickPx / pixelsPerSecond / timeOrder);
            final int scale = (int) scaleFloat;
            final int baseIndex = Math.min(lowerBound(desirableBases, scale), desirableBases.length - 1);
            final int base = desirableBases[baseIndex];
            // C's powf(1, anything) is 1; Java's pow(1, NaN) is not
            final float majorIntervalSecondsFloat =
                    base == 1 ? 1.0f : Math.round((float) Math.pow(base, (float) Math.ceil(logX(base, scaleFloat))));
            final int majorIntervalSeconds = (int) majorIntervalSecondsFloat;
            majorInterval = timeOrder * (double) majorIntervalSecondsFloat;
            minorDivisions = 0;
            for (int divIndex = 0; divIndex < baseIndex; ++divIndex) {
                if (base % desirableBases[divIndex] == 0) {
                    int divisions = majorIntervalSeconds / desirableBases[divIndex];
                    if (majorInterval / divisions * pixelsPerSecond >= minTickPx) {
                        minorDivisions = divisions;
                        break;
                    }
                }
            }
        } else if (roundedFps > 0) {
            // frames: the frame rate divided by 2s, 3s or 5s while it can be
            List<Integer> commonBases = new ArrayList<>();
            int lowestBase = roundedFps;
            while (true) {
                commonBases.add(lowestBase);
                if (lowestBase % 2 == 0) {
                    lowestBase = lowestBase / 2;
                } else if (lowestBase % 3 == 0) {
                    lowestBase = lowestBase / 3;
                } else if (lowestBase % 5 == 0) {
                    lowestBase = lowestBase / 5;
                } else {
                    break;
                }
            }
            Collections.reverse(commonBases);
            int[] bases = commonBases.stream().mapToInt(Integer::intValue).toArray();
            final float scaleFloat = (float) Math.ceil((float) (desiredMajorTickPx / pixelsPerSecond * fps));
            final int scale = (int) scaleFloat;
            final int baseIndex = Math.min(lowerBound(bases, scale), bases.length - 1);
            final int base = bases[baseIndex];
            int majorIntervalFrames = (int) Math.ceil(scaleFloat / (float) base) * base;
            majorInterval = majorIntervalFrames * (1.0 / fps);
            minorDivisions = 0;
            for (int divIndex = 0; divIndex < baseIndex; ++divIndex) {
                if (base % bases[divIndex] == 0) {
                    int divisions = majorIntervalFrames / bases[divIndex];
                    if (majorInterval / divisions * pixelsPerSecond >= minTickPx) {
                        minorDivisions = divisions;
                        break;
                    }
                }
            }
        } else {
            // milliseconds and less
            final float timeOrder =
                    (float) Math.pow(10.f, (float) Math.floor(logX(10.f, desiredMajorTickPx / pixelsPerSecond)));
            final float scale = (float) Math.ceil(desiredMajorTickPx / pixelsPerSecond / timeOrder);
            final float roundToBase = 5.f;
            majorInterval = timeOrder * Math.pow(roundToBase, Math.ceil(logX(roundToBase, scale)));
            minorDivisions = (int) roundUpToPowerOfTwo((long) (majorInterval / (minTickPx / pixelsPerSecond)));
        }
        return majorInterval != 0 ? new Spacing(majorInterval, minorDivisions) : null;
    }

    /**
     * Unreal's {@code ConstructXGridLines}: from the major line at or before the view's start, up to (not including) the one at
     * or after its end, each labelled with its time, and its minor lines.
     */
    public static Lines timeLines(double inputMin, double inputMax, double pixelsPerInput, double fps) {
        List<Double> major = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Double> minor = new ArrayList<>();
        Spacing spacing = computeGridSpacing(fps, (float) pixelsPerInput, MIN_TICK_PX, DESIRED_MAJOR_TICK_PX);
        if (spacing != null) {
            double step = spacing.majorInterval();
            double first = Math.floor(inputMin / step) * step;
            double last = Math.ceil(inputMax / step) * step;
            for (double line = first; line < last; line += step) {
                major.add(line);
                labels.add(asNumber(line, 3));
                for (int i = 1; i < spacing.minorDivisions(); ++i) {
                    minor.add((double) (float) (line + i * step / spacing.minorDivisions()));
                }
            }
        }
        return new Lines(major, labels, minor);
    }

    /**
     * Unreal's automatic {@code ConstructYGridLines} ({@code CurveEditorHelpers.cpp:85-125}): a major step of 1, 2 or 5 times a
     * power of ten near a fifth of the view's height, four minor divisions, from the major line at or below the view's bottom to
     * the one at or above its top.
     */
    public static Lines valueLines(double outputMin, double outputMax, double height, double pixelsPerOutput) {
        List<Double> major = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Double> minor = new ArrayList<>();
        double gridPixelSpacing = height / 5.0;
        double order = Math.pow(10.0, Math.floor(Math.log10(gridPixelSpacing / pixelsPerOutput)));
        int scale = (int) Math.floor(gridPixelSpacing / pixelsPerOutput / order + 0.5);
        int base = 2;
        if (Math.abs(scale - 5) < Math.abs(scale - base)) {
            base = 5;
        }
        double majorStep = (float) Math.pow(base, (float) Math.floor(logX(base, scale))) * order;
        if (!(majorStep > 0) || Double.isInfinite(majorStep)) {
            return new Lines(major, labels, minor);
        }
        double first = Math.floor(outputMin / majorStep) * majorStep;
        double last = Math.ceil(outputMax / majorStep) * majorStep;
        for (double line = first; line <= last; line += majorStep) {
            major.add(line);
            labels.add(asNumber(line, 6));
            for (int i = 1; i < MINOR_DIVISIONS; ++i) {
                minor.add(line + i * majorStep / MINOR_DIVISIONS);
            }
        }
        return new Lines(major, labels, minor);
    }

    /**
     * Unreal's {@code ConstructFixedYGridLines} ({@code CurveEditorHelpers.cpp:127-166}): a line every {@code minorStep}, every
     * fourth major; a major line labelled only where the labels have room ({@code fontHeight} + 3 pixels apart).
     */
    public static Lines fixedValueLines(
            double outputMin, double outputMax, double pixelsPerOutput, double minorStep, float fontHeight) {
        List<Double> major = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Double> minor = new ArrayList<>();
        if (!(minorStep > 0)) {
            // Unreal loops for ever on a spacing of 0 or less; refused here
            return new Lines(major, labels, minor);
        }
        double majorStep = minorStep * MINOR_DIVISIONS;
        double first = Math.floor(outputMin / minorStep) * minorStep;
        double last = Math.ceil(outputMax / minorStep) * minorStep;
        double labelDist = (1 / pixelsPerOutput) * (fontHeight + 3.0);
        double lineSkip = Math.ceil(labelDist / majorStep) * majorStep;
        lineSkip = Math.abs(lineSkip) <= 1e-8 ? 1e-4 : lineSkip;
        for (double line = first; line <= last; line += minorStep) {
            if (Math.abs(Math.abs(line) % majorStep) <= 1e-8) {
                major.add(line);
                labels.add(Math.abs(Math.abs(line) % lineSkip) <= 1e-8 ? asNumber(line, 6) : null);
            } else {
                minor.add(line);
            }
        }
        return new Lines(major, labels, minor);
    }

    /**
     * Unreal's time snap ({@code FCurveSnapMetrics::SnapInputSeconds}): the nearest frame of {@code fps} — the frame below,
     * rounded up from half a frame ({@code FFrameTime::RoundToFrame}).
     */
    public static float snapTime(double time, double fps) {
        double frames = time * fps;
        double frame = Math.floor(frames);
        double sub = frames - frame;
        if ((float) sub >= 0.5f) {
            frame += 1;
        }
        return (float) (frame / fps);
    }

    /** Unreal's value snap: the grid line nearest {@code value}, the first of two as near; the value itself with no lines. */
    public static float snapValue(double value, Lines lines) {
        double best = value;
        double bestDistance = Double.MAX_VALUE;
        boolean found = false;
        for (List<Double> set : List.of(lines.major(), lines.minor())) {
            for (double line : set) {
                double distance = Math.abs(line - value);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = line;
                    found = true;
                }
            }
        }
        return (float) (found ? best : value);
    }

    /**
     * Unreal's {@code FText::AsNumber} ({@code Text.cpp:127-138}): grouped, half to even, no trailing zeros, at most
     * {@code maxFractionDigits} decimals.
     */
    public static String asNumber(double value, int maxFractionDigits) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return String.valueOf(value);
        }
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setMaximumFractionDigits(maxFractionDigits);
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        String text = format.format(new BigDecimal(Double.toString(value)));
        return text.equals("-0") ? "0" : text;
    }

    /** {@code FMath::LogX} in float. */
    private static float logX(float base, float value) {
        return (float) (Math.log(value) / Math.log(base));
    }

    /** {@code Algo::LowerBound}: the first element not less than {@code value}. */
    private static int lowerBound(int[] values, int value) {
        int index = 0;
        while (index < values.length && values[index] < value) {
            index++;
        }
        return index;
    }

    private static long roundUpToPowerOfTwo(long value) {
        if (value <= 1) {
            return 1;
        }
        return Long.highestOneBit(value - 1) << 1;
    }
}
