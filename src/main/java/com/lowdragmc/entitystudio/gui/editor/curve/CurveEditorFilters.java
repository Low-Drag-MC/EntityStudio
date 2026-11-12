package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <b>The curve editor's filters that matter for one curve</b> — Unreal's Bake ({@code CurveEditorBakeFilter.cpp}), Simplify
 * ({@code CurveEditorReduceFilter.cpp}), Smart Reduce and Smart Snap, as the asset editor runs them: no time slider, so Bake
 * works in seconds and rounds the ends to Unreal's default display rate (60000 frames a second). Each works on the keys given
 * (the selection, else every key) — all but Smart Snap on every key between the earliest and the latest of them too.
 */
public final class CurveEditorFilters {

    /** Unreal's {@code FFrameRate()} — what Bake reads as the display rate with no time slider. */
    private static final double DEFAULT_DISPLAY_RATE = 60000.0;
    /** Unreal's {@code FFrameTime::MaxSubframe}. */
    private static final float MAX_SUBFRAME = 0.99999994f;

    private CurveEditorFilters() {}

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

    /** Unreal's {@code FSmartReduceParams} ({@code CurveEditorSmartReduceFilter.h:20-46}). */
    public static final class SmartReduceSettings {
        /** "Tolerance threshold, set as a percentage of the value's range", 0 to 100. */
        public float tolerancePercentage = 5.0f;
        /** "Rate at which the curve should be sampled to compare against value tolerance." Frames a second. */
        public double sampleRate = 30.0;
        /** "Remove all keys from static channels, and set that value as the default." */
        public boolean deleteStaticChannels;
        /** "Only reduce static channels." */
        public boolean onlyReduceStaticChannels;
    }

    /**
     * More samples than this — nine minutes at the default rate — and Smart Reduce leaves the curve alone: each key it adds works
     * every key's tangents out again, so a curve keyed at most samples costs their square.
     */
    static final int MAX_SMART_REDUCE_SAMPLES = 1 << 14;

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
        CurveEditorModel.InterpolationMode modes =
                model.getInterpolationMode(minKey, RichCurveInterpMode.CUBIC, RichCurveTangentMode.SMART_AUTO);
        List<float[]> positions = new ArrayList<>();
        List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>();
        for (; keyIndex < numKeysToAdd; ++keyIndex) {
            double newTime = sampleMinKey + keyIndex * interval;
            if (newTime > sampleMaxKey) {
                break;
            }
            positions.add(new float[] {(float) newTime, curve.eval((float) newTime)});
            attributes.add(new CurveEditorModel.KeyAttributes()
                    .interp(modes.interpMode())
                    .tangentMode(modes.tangentMode()));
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
    public static List<RichCurveKey> simplify(
            CurveEditorModel model, List<RichCurveKey> keySet, SimplifySettings settings) {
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
                    float withoutKey =
                            evalForTwoKeys(kept, keptAttributes, next, nextAttributes, (float) sampleSeconds);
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
                if (isNonUserTangentKey(keptAttributes)
                        && isNonUserTangentKey(testAttributes)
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

    /**
     * Unreal's Smart Snap ({@code SmartSnap.cpp:48-191}) at {@code fps}: of {@code keys}, the one nearest each whole frame they
     * round to (the first of equals) moved onto it at the curve's value there, the others rounding to that frame deleted. The
     * moved keys are returned.
     */
    public static List<RichCurveKey> smartSnap(CurveEditorModel model, List<RichCurveKey> keys, double fps) {
        if (keys.isEmpty()) {
            return List.of();
        }
        RichCurve curve = model.curve();
        Map<Integer, RichCurveKey> closest = new LinkedHashMap<>();
        Map<Integer, Double> distance = new HashMap<>();
        for (RichCurveKey key : keys) {
            FrameTime subFrame = asFrameTime(key.time, fps);
            int frame = subFrame.roundToFrame();
            double away = Math.abs(subFrame.frame() + (double) subFrame.subFrame() - frame);
            Double nearest = distance.get(frame);
            if (nearest == null || away < nearest) {
                closest.put(frame, key);
                distance.put(frame, away);
            }
        }
        List<RichCurveKey> moved = new ArrayList<>(closest.size());
        List<float[]> positions = new ArrayList<>(closest.size());
        for (Map.Entry<Integer, RichCurveKey> entry : closest.entrySet()) {
            float time = (float) (entry.getKey() / fps);
            moved.add(entry.getValue());
            positions.add(new float[] {time, curve.eval(time)});
        }
        List<RichCurveKey> removed = new ArrayList<>();
        for (RichCurveKey key : keys) {
            if (!moved.contains(key)) {
                removed.add(key);
            }
        }
        model.removeKeys(removed, 0.0f);
        model.setKeyPositions(moved, positions);
        return moved;
    }

    /**
     * Unreal's Smart Reduce ({@code CurveEditorSmartReduceFilter.cpp:113-341}) over every key between the earliest and latest of
     * {@code keySet}: the curve sampled at the sample rate, its keys replaced by cubic Smart Auto ones — at the ends, where the
     * sampled slope turns, and by bisection wherever the new curve strays from the samples by more than the tolerance (a
     * percentage of the sampled range) — keeping the keys with tangents of their own. The new keys are returned.
     *
     * <p>Unlike Unreal: the samples are counted from the start rather than summed, and the last is the last key's own time, so
     * the range keeps its end (Unreal's sum can stop a sample short); a kept key in the last step, or in a range under two
     * steps, is kept (Unreal drops it); a range of one instant is left alone (Unreal reads past its one sample).
     */
    public static List<RichCurveKey> smartReduce(
            CurveEditorModel model, List<RichCurveKey> keySet, SmartReduceSettings settings) {
        RichCurve curve = model.curve();
        if (keySet.isEmpty() || !(settings.sampleRate > 0) || !Double.isFinite(settings.sampleRate)) {
            return List.of();
        }
        if (settings.onlyReduceStaticChannels) {
            RichCurve.Range values = curve.valueRange();
            if (Math.abs(values.max() - values.min()) > KINDA_SMALL_NUMBER) {
                return List.of();
            }
        }
        double minKey = Double.MAX_VALUE;
        double maxKey = -Double.MAX_VALUE;
        for (RichCurveKey key : keySet) {
            minKey = Math.min(key.time, minKey);
            maxKey = Math.max(key.time, maxKey);
        }
        List<RichCurveKey> keys = keysBetween(curve, minKey, maxKey);
        if (keys.size() <= 2 || !(maxKey > minKey)) {
            return List.of();
        }
        double step = 1.0 / settings.sampleRate;
        double steps = Math.floor((maxKey - minKey) / step + DOUBLE_SMALL_NUMBER);
        if (!(steps < MAX_SMART_REDUCE_SAMPLES)) {
            return List.of();
        }
        int count = (int) steps + 1;
        boolean endOffGrid = maxKey - (minKey + steps * step) > RichCurve.KEY_TIME_TOLERANCE;
        double[] times = new double[endOffGrid ? count + 1 : count];
        if (times.length < 2) {
            return List.of();
        }
        for (int i = 0; i < count; i++) {
            times[i] = minKey + i * step;
        }
        times[times.length - 1] = maxKey;
        double[] samples = new double[times.length];
        double sampledMin = Double.MAX_VALUE;
        double sampledMax = -Double.MAX_VALUE;
        for (int i = 0; i < times.length; i++) {
            samples[i] = curve.eval((float) times[i]);
            sampledMin = Math.min(sampledMin, samples[i]);
            sampledMax = Math.max(sampledMax, samples[i]);
        }

        // the keys with tangents of their own, by time (one per time, the last read winning, as Unreal's sorted map
        // keeps them)
        TreeMap<Double, Integer> kept = new TreeMap<>();
        List<CurveEditorModel.KeyAttributes> keyAttributes = new ArrayList<>(keys.size());
        boolean keptFirstKey = false;
        boolean keptLastKey = false;
        for (int i = 0; i < keys.size(); i++) {
            CurveEditorModel.KeyAttributes attributes = model.keyAttributes(keys.get(i), true);
            keyAttributes.add(attributes);
            if (isUserSpecifiedTangentKey(attributes)) {
                keptFirstKey |= i == 0;
                keptLastKey |= i == keys.size() - 1;
                kept.put((double) keys.get(i).time, i);
            }
        }
        List<float[]> keptPositions = new ArrayList<>(kept.size());
        List<CurveEditorModel.KeyAttributes> keptAttributes = new ArrayList<>(kept.size());
        for (int index : kept.values()) {
            keptPositions.add(new float[] {keys.get(index).time, keys.get(index).value});
            keptAttributes.add(keyAttributes.get(index));
        }

        double[] velocities = difference(samples);
        model.removeKeys(keys, 0.0f);
        CurveEditorModel.KeyAttributes smartAuto = new CurveEditorModel.KeyAttributes()
                .interp(RichCurveInterpMode.CUBIC)
                .tangentMode(RichCurveTangentMode.SMART_AUTO);
        List<float[]> newPositions = new ArrayList<>();
        List<CurveEditorModel.KeyAttributes> newAttributes = new ArrayList<>();
        if (!keptFirstKey) {
            newPositions.add(new float[] {(float) times[0], (float) samples[0]});
            newAttributes.add(smartAuto);
        }
        int keptIndex = 0;
        double previousSign = Math.signum(velocities[0]);
        double previousSample = samples[0];
        int last = times.length - 1;
        for (int index = 1; index < last; ++index) {
            boolean keyWasAdded = false;
            while (keptIndex < keptPositions.size()
                    && keptPositions.get(keptIndex)[0] <= times[index] + DOUBLE_SMALL_NUMBER) {
                newPositions.add(keptPositions.get(keptIndex));
                newAttributes.add(keptAttributes.get(keptIndex));
                keyWasAdded |= Math.abs(keptPositions.get(keptIndex)[0] - times[index]) <= DOUBLE_SMALL_NUMBER;
                ++keptIndex;
            }
            double sign = Math.signum(velocities[index]);
            if (!keyWasAdded
                    && sign != previousSign
                    && Math.abs(samples[index] - previousSample) > DOUBLE_SMALL_NUMBER) {
                newPositions.add(new float[] {(float) times[index], (float) samples[index]});
                newAttributes.add(smartAuto);
            }
            previousSign = sign;
            previousSample = samples[index];
        }
        int keptBeforeEnd = keptLastKey ? keptPositions.size() - 1 : keptPositions.size();
        for (; keptIndex < keptBeforeEnd; ++keptIndex) {
            newPositions.add(keptPositions.get(keptIndex));
            newAttributes.add(keptAttributes.get(keptIndex));
        }
        if (keptLastKey) {
            newPositions.add(keptPositions.getLast());
            newAttributes.add(keptAttributes.getLast());
        } else {
            newPositions.add(new float[] {(float) times[last], (float) samples[last]});
            newAttributes.add(smartAuto);
        }

        List<RichCurveKey> out = new ArrayList<>();
        addOnce(out, model.addKeys(newPositions, newAttributes));
        double tolerance = (float) (settings.tolerancePercentage / 100.0 * (sampledMax - sampledMin));
        for (int index = 0; index < newPositions.size() - 1; ++index) {
            bisect(
                    model,
                    times,
                    samples,
                    tolerance,
                    smartAuto,
                    nearestSample(times, newPositions.get(index)[0]),
                    nearestSample(times, newPositions.get(index + 1)[0]),
                    out);
        }
        if (settings.deleteStaticChannels
                && curve.numKeys() == 2
                && Math.abs(curve.key(0).value - curve.key(1).value) <= KINDA_SMALL_NUMBER) {
            List<RichCurveKey> both = List.copyOf(curve.keys());
            model.removeKeys(both, both.getFirst().time);
            out.removeAll(both);
        }
        return out;
    }

    /** Unreal's {@code UE_KINDA_SMALL_NUMBER} and {@code UE_DOUBLE_SMALL_NUMBER}. */
    private static final float KINDA_SMALL_NUMBER = 1e-4f;

    private static final double DOUBLE_SMALL_NUMBER = 1e-8;

    /** Unreal's {@code IsUserSpecifiedTangentKey}: cubic, with a tangent mode that is not Auto or Smart Auto. */
    private static boolean isUserSpecifiedTangentKey(CurveEditorModel.KeyAttributes attributes) {
        return attributes.tangentMode != null
                && attributes.interpMode == RichCurveInterpMode.CUBIC
                && attributes.tangentMode != RichCurveTangentMode.AUTO
                && attributes.tangentMode != RichCurveTangentMode.SMART_AUTO;
    }

    /** Unreal's {@code Difference}: each sample's step to the next, the last repeating the one before. */
    private static double[] difference(double[] samples) {
        double[] steps = new double[samples.length];
        for (int i = 0; i < samples.length - 1; i++) {
            steps[i] = samples[i + 1] - samples[i];
        }
        steps[samples.length - 1] = steps[samples.length - 2];
        return steps;
    }

    /** The sample nearest {@code time} — Unreal's {@code FCurveCache::GetIndex}, for samples not all a step apart. */
    private static int nearestSample(double[] times, double time) {
        int index = Arrays.binarySearch(times, time);
        if (index >= 0) {
            return index;
        }
        int after = -index - 1;
        if (after <= 0) {
            return 0;
        }
        if (after >= times.length) {
            return times.length - 1;
        }
        return time - times[after - 1] <= times[after] - time ? after - 1 : after;
    }

    /**
     * Unreal's {@code Bisect}: the sample halfway between two, keyed at its sampled value when the curve as it now stands strays
     * from it by more than the tolerance; then each half the same.
     */
    private static void bisect(
            CurveEditorModel model,
            double[] times,
            double[] samples,
            double tolerance,
            CurveEditorModel.KeyAttributes attributes,
            int start,
            int end,
            List<RichCurveKey> added) {
        if (end > start + 1) {
            int evalIndex = (int) ((double) (end + start) * 0.5);
            double curveValue = model.curve().eval((float) times[evalIndex]);
            if (Math.abs(curveValue - samples[evalIndex]) > tolerance) {
                addOnce(
                        added,
                        model.addKeys(
                                List.of(new float[] {(float) times[evalIndex], (float) samples[evalIndex]}),
                                List.of(attributes)));
            }
            bisect(model, times, samples, tolerance, attributes, start, evalIndex, added);
            bisect(model, times, samples, tolerance, attributes, evalIndex, end, added);
        }
    }

    /** Unreal's {@code FKeyHandleSet::Add}: a key already there is not there twice. */
    private static void addOnce(List<RichCurveKey> into, List<RichCurveKey> keys) {
        for (RichCurveKey key : keys) {
            if (!into.contains(key)) {
                into.add(key);
            }
        }
    }

    private static boolean isNonUserTangentKey(CurveEditorModel.KeyAttributes attributes) {
        return attributes.tangentMode == null
                || (attributes.tangentMode != RichCurveTangentMode.USER
                        && attributes.tangentMode != RichCurveTangentMode.BREAK);
    }

    /**
     * The Simplify filter's own segment read ({@code CurveEditorReduceFilter.cpp:29-58}): from the keys' attributes, weights not
     * looked at; a tangent the attributes do not have is the end's value.
     */
    private static float evalForTwoKeys(
            RichCurveKey key1,
            CurveEditorModel.KeyAttributes attributes1,
            RichCurveKey key2,
            CurveEditorModel.KeyAttributes attributes2,
            float time) {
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
            final float p2 =
                    attributes2.arriveTangent != null ? p3 - (attributes2.arriveTangent * diff * oneThird) : p3;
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
