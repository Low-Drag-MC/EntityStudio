package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The curve editor's filters that matter for one curve</b> — Unreal's Bake ({@code CurveEditorBakeFilter.cpp}) and Simplify
 * ({@code CurveEditorReduceFilter.cpp}), as the asset editor runs them: no time slider, so Bake works in seconds and rounds the
 * ends to Unreal's default display rate (60000 frames a second). Each works on the keys given (the selection, else every key)
 * and every key between the earliest and the latest of them.
 */
public final class CurveEditorFilters {

    /** Unreal's {@code FFrameRate()} — what Bake reads as the display rate with no time slider. */
    private static final double DEFAULT_DISPLAY_RATE = 60000.0;
    /** Unreal's {@code FFrameTime::MaxSubframe}. */
    private static final float MAX_SUBFRAME = 0.99999994f;

    private CurveEditorFilters() {
    }

    /** Unreal's {@code UCurveEditorBakeFilter}'s settings, in seconds. */
    public static final class BakeSettings {
        /** "The interval between baked keys when there is no valid Display Rate and Tick Resolution." 0 or more. */
        public float bakeIntervalInSeconds = 0.1f;
        /** "When enabled, CustomRange will be used for the bake region. Otherwise the selected keys will be used." */
        public boolean customRangeOverride;
        public float customRangeMinInSeconds = 0.0f;
        public float customRangeMaxInSeconds = 1.0f;
    }

    /** Unreal's {@code UCurveEditorReduceFilter} ("Simplify") settings. */
    public static final class SimplifySettings {
        /** "Minimum change in values required for a key to be considered distinct enough to keep." */
        public float tolerance = 0.1f;
        /** "Flag whether or not to use SampleRate for sampling between evaluated keys, which allows for removing user-tangent keys." */
        public boolean tryRemoveUserSetTangentKeys;
        /** "Rate at which the curve should be sampled to compare against value tolerance." Frames a second. */
        public double sampleRate = 120.0;
    }

    /** A frame and a fraction of the next — Unreal's {@code FFrameTime}. */
    private record FrameTime(int frame, float subFrame) {
        boolean lessOrEqual(FrameTime other) {
            return frame < other.frame || (frame == other.frame && subFrame <= other.subFrame);
        }

        int roundToFrame() {
            return frame + (subFrame >= 0.5f ? 1 : 0);
        }
    }

    /** Unreal's {@code FFrameRate::AsFrameTime} ({@code FrameRate.h:240-255}). */
    private static FrameTime asFrameTime(double seconds, double fps) {
        double timeAsFrame = seconds * fps;
        double floor = Math.floor(timeAsFrame);
        int frame = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, floor));
        float subFrame = (float) (timeAsFrame - floor);
        int truncated = (int) subFrame;
        subFrame -= truncated;
        frame += truncated;
        if (subFrame > 0.f) {
            subFrame = Math.min(subFrame, MAX_SUBFRAME);
        }
        return new FrameTime(frame, subFrame);
    }

    private static double asSeconds(FrameTime time, double fps) {
        return (time.frame() + (double) time.subFrame()) / fps;
    }

    /**
     * {@code FMath::RoundToInt} for a double as Unreal's Windows build works it out ({@code UnrealPlatformMathSSE.h:283}): a
     * 64-bit doubled-and-halved rounding, then kept to 32 bits where it is used — so an interval of 0 (an infinite or
     * not-a-number count) counts 0 keys.
     */
    private static int roundToInt(double value) {
        double rounded = Math.rint(value + value + 0.5);
        long i = rounded >= Long.MIN_VALUE && rounded < 9.223372036854775807E18 ? (long) rounded : Long.MIN_VALUE;
        return (int) (i >> 1);
    }

    /** The curve's keys from the earliest of {@code keySet} to the latest, both included — Unreal's {@code GetKeys}. */
    private static List<RichCurveKey> keysBetween(RichCurve curve, double min, double max) {
        List<RichCurveKey> keys = new ArrayList<>();
        for (RichCurveKey key : curve.keys()) {
            if (key.time >= min && key.time <= max) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * Unreal's Bake ({@code CurveEditorBakeFilter.cpp:66-257}, seconds): keys every interval between the earliest and latest of
     * {@code keySet} — or the custom range — valued from the curve as it was, Cubic and Smart Auto unless the key before is
     * cubic Auto (so on a rich curve their tangents stay flat), the keys between replaced. An end not on a whole display frame is
     * replaced too, the new keys starting from it rounded; the range's own ends kept otherwise. What to select afterwards is
     * returned: the kept ends and the new keys.
     */
    public static List<RichCurveKey> bake(CurveEditorModel model, List<RichCurveKey> keySet, BakeSettings settings) {
        RichCurve curve = model.curve();
        double displayRate = DEFAULT_DISPLAY_RATE;
        double minKey = Double.MAX_VALUE;
        double maxKey = -Double.MAX_VALUE;
        double sampleMinKey = minKey;
        double sampleMaxKey = maxKey;
        boolean deleteFirstKey = false;
        boolean deleteLastKey = false;
        if (settings.customRangeOverride) {
            deleteFirstKey = true;
            deleteLastKey = true;
            minKey = settings.customRangeMinInSeconds;
            maxKey = settings.customRangeMaxInSeconds;
            if (maxKey < minKey) {
                double swap = minKey;
                minKey = maxKey;
                maxKey = swap;
            }
            sampleMinKey = minKey;
            sampleMaxKey = maxKey;
        } else {
            for (RichCurveKey key : keySet) {
                sampleMinKey = minKey = Math.min(key.time, minKey);
                sampleMaxKey = maxKey = Math.max(key.time, maxKey);
            }
            FrameTime minFrames = asFrameTime(sampleMinKey, displayRate);
            if (minFrames.subFrame() > 0.0) {
                deleteFirstKey = true;
                sampleMinKey = asSeconds(new FrameTime(minFrames.roundToFrame(), 0.0f), displayRate);
            }
            FrameTime maxFrames = asFrameTime(sampleMaxKey, displayRate);
            if (maxFrames.subFrame() > 0.0) {
                deleteLastKey = true;
                sampleMaxKey = asSeconds(new FrameTime(maxFrames.roundToFrame(), 0.0f), displayRate);
            }
        }
        List<RichCurveKey> inRange = keysBetween(curve, minKey, maxKey);
        double interval = settings.bakeIntervalInSeconds;
        int keyIndex = deleteFirstKey ? 0 : 1;
        int numKeysToAdd = roundToInt((sampleMaxKey - sampleMinKey) / interval) + 1;
        CurveEditorModel.InterpolationMode modes = model.getInterpolationMode(minKey, RichCurveInterpMode.CUBIC,
                RichCurveTangentMode.SMART_AUTO);
        List<float[]> positions = new ArrayList<>();
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>();
        for (; keyIndex < numKeysToAdd; ++keyIndex) {
            double newTime = sampleMinKey + keyIndex * interval;
            if (newTime > sampleMaxKey) {
                break;
            }
            positions.add(new float[]{(float) newTime, curve.eval((float) newTime)});
            attributes.add(new CurveEditorModel.KeyAttributes().interp(modes.interpMode()).tangentMode(modes.tangentMode()));
        }
        List<RichCurveKey> out = new ArrayList<>();
        if (!deleteFirstKey && !inRange.isEmpty()) {
            out.add(inRange.getFirst());
        }
        if (!deleteLastKey && inRange.size() > 1) {
            out.add(inRange.getLast());
        }
        if (!deleteFirstKey && !inRange.isEmpty()) {
            inRange.removeFirst();
        }
        if (!deleteLastKey && inRange.size() > 1) {
            inRange.removeLast();
        }
        model.removeKeys(inRange, 0.0f);
        out.addAll(model.addKeys(positions, attributes));
        return out;
    }

    /**
     * Unreal's Simplify ({@code CurveEditorReduceFilter.cpp:60-186}): each key between the earliest and latest of
     * {@code keySet} (the ends kept) dropped when the segment from the last key kept to the next one reads within the tolerance
     * of it at its time — only among automatic keys — or, sampling at the sample rate, everywhere between them. The keys of
     * {@code keySet} still there are returned.
     */
    public static List<RichCurveKey> simplify(CurveEditorModel model, List<RichCurveKey> keySet, SimplifySettings settings) {
        RichCurve curve = model.curve();
        double minKey = Double.MAX_VALUE;
        double maxKey = -Double.MAX_VALUE;
        for (RichCurveKey key : keySet) {
            minKey = Math.min(key.time, minKey);
            maxKey = Math.max(key.time, maxKey);
        }
        List<RichCurveKey> keys = keysBetween(curve, minKey, maxKey);
        if (keys.size() <= 2) {
            return keySet;
        }
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>(keys.size());
        for (RichCurveKey key : keys) {
            attributes.add(model.keyAttributes(key, true));
        }
        int mostRecentKeepKeyIndex = 0;
        List<RichCurveKey> remove = new ArrayList<>();
        boolean sampleRateValid = settings.sampleRate > 0;
        for (int testIndex = 1; testIndex < keys.size() - 1; ++testIndex) {
            boolean keepKey = false;
            RichCurveKey kept = keys.get(mostRecentKeepKeyIndex);
            RichCurveKey test = keys.get(testIndex);
            RichCurveKey next = keys.get(testIndex + 1);
            CurveEditorModel.KeyAttributes keptAttributes = attributes.get(mostRecentKeepKeyIndex);
            CurveEditorModel.KeyAttributes testAttributes = attributes.get(testIndex);
            CurveEditorModel.KeyAttributes nextAttributes = attributes.get(testIndex + 1);
            if (settings.tryRemoveUserSetTangentKeys && sampleRateValid) {
                FrameTime frame = asFrameTime(kept.time, settings.sampleRate);
                FrameTime end = asFrameTime(next.time, settings.sampleRate);
                double toRemoveKeyTime = test.time;
                while (frame.lessOrEqual(end)) {
                    double sampleSeconds = asSeconds(frame, settings.sampleRate);
                    float withoutKey = evalForTwoKeys(kept, keptAttributes, next, nextAttributes, (float) sampleSeconds);
                    float withKey = sampleSeconds <= toRemoveKeyTime
                            ? evalForTwoKeys(kept, keptAttributes, test, testAttributes, (float) sampleSeconds)
                            : evalForTwoKeys(test, testAttributes, next, nextAttributes, (float) sampleSeconds);
                    if (Math.abs(withoutKey - withKey) > settings.tolerance) {
                        keepKey = true;
                        break;
                    }
                    frame = new FrameTime(frame.frame() + 1, frame.subFrame());
                }
            } else {
                keepKey = true;
                if (isNonUserTangentKey(keptAttributes) && isNonUserTangentKey(testAttributes)
                        && isNonUserTangentKey(nextAttributes)) {
                    float withoutKey = evalForTwoKeys(kept, keptAttributes, next, nextAttributes, test.time);
                    keepKey = Math.abs(withoutKey - test.value) > settings.tolerance;
                }
            }
            if (keepKey) {
                mostRecentKeepKeyIndex = testIndex;
            } else {
                remove.add(test);
            }
        }
        model.removeKeys(remove, 0.0f);
        List<RichCurveKey> left = new ArrayList<>(keySet);
        left.removeIf(key -> !curve.contains(key));
        return left;
    }

    private static boolean isNonUserTangentKey(CurveEditorModel.KeyAttributes attributes) {
        return attributes.tangentMode == null
                || (attributes.tangentMode != RichCurveTangentMode.USER && attributes.tangentMode != RichCurveTangentMode.BREAK);
    }

    /**
     * The Simplify filter's own segment read ({@code CurveEditorReduceFilter.cpp:29-58}): from the keys' attributes, weights not
     * looked at; a tangent the attributes do not have is the end's value.
     */
    private static float evalForTwoKeys(RichCurveKey key1, CurveEditorModel.KeyAttributes attributes1, RichCurveKey key2,
                                        CurveEditorModel.KeyAttributes attributes2, float time) {
        final float diff = key2.time - key1.time;
        if (diff > 0.f && attributes1.interpMode != null && attributes1.interpMode != RichCurveInterpMode.CONSTANT) {
            final float alpha = (time - key1.time) / diff;
            final float p0 = key1.value;
            final float p3 = key2.value;
            if (attributes1.interpMode == RichCurveInterpMode.LINEAR) {
                return p0 + alpha * (p3 - p0);
            }
            final float oneThird = 1.0f / 3.0f;
            final float p1 = attributes1.leaveTangent != null ? p0 + (attributes1.leaveTangent * diff * oneThird) : p0;
            final float p2 = attributes2.arriveTangent != null ? p3 - (attributes2.arriveTangent * diff * oneThird) : p3;
            final float p01 = p0 + alpha * (p1 - p0);
            final float p12 = p1 + alpha * (p2 - p1);
            final float p23 = p2 + alpha * (p3 - p2);
            final float p012 = p01 + alpha * (p12 - p01);
            final float p123 = p12 + alpha * (p23 - p12);
            return p012 + alpha * (p123 - p012);
        }
        return key1.value;
    }
}
