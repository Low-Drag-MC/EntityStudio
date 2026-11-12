package com.lowdragmc.entitystudio.core.curve;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A float curve of keys</b> — Unreal's {@code FRichCurve} with its {@code FRealCurve} base and the evaluation in
 * {@code CurveEvaluation.cpp}, ported operation for operation in float as Unreal works it out: each key says how it goes on
 * to the next ({@link RichCurveInterpMode}), a cubic key's tangents are worked out ({@link RichCurveTangentMode#AUTO}) or set
 * by hand and may be weighted, and the curve says what it does before its first key and after its last
 * ({@link RichCurveExtrapolation}).
 *
 * <p>The keys are in time order, but not strictly: two keys may share a time (a new one goes before those already there), and
 * times may be negative. A key is its own handle ({@link RichCurveKey}). Which operations work the automatic tangents out again
 * is Unreal's, call for call: adding a key ({@link #addKey}, {@link #updateOrAddKey}) does not, nor does moving one in time
 * apart from the pass taking it out ({@link #setKeyTime}); setting its value, modes or the whole key list does.
 *
 * <p>Unreal's quirks kept: {@link RichCurveExtrapolation#NONE} cycles, {@link RichCurveInterpMode#NONE} is cubic,
 * {@link RichCurveTangentMode#SMART_AUTO} is never worked out, linear extrapolation follows the end segment's straight line
 * whatever its interpolation, and a User or Break key next to a Constant one loses its leaving tangent on every automatic pass.
 */
public final class RichCurve {

    /** Unreal's {@code MAX_flt}: what {@link #defaultValue} holds when it is not set. */
    public static final float UNSET = Float.MAX_VALUE;
    /** Unreal's {@code UE_KINDA_SMALL_NUMBER}: how close in time keys are taken to be at the same time. */
    public static final float KEY_TIME_TOLERANCE = 1e-4f;

    private static final float SMALL_NUMBER = 1e-8f;
    private static final double DOUBLE_SMALL_NUMBER = 1e-8;
    private static final float INV_PI = 0.31830988618f;
    private static final float PI = 3.1415926535897932f;
    private static final float HALF_PI = 1.57079632679f;
    private static final float TWO_PI = 6.28318530717f;
    /** {@link #weightedEvalForTwoKeys}'s coefficients and roots, one pair a thread. */
    private static final ThreadLocal<double[][]> WEIGHTED_SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[4], new double[3]});

    private final ArrayList<RichCurveKey> keys = new ArrayList<>();
    /** Unreal's {@code DefaultValue}: what the curve reads with no keys; {@link #UNSET} reads the caller's default. */
    public float defaultValue = UNSET;
    /** Unreal's {@code PreInfinityExtrap}: before the first key. */
    public RichCurveExtrapolation preInfinityExtrap = RichCurveExtrapolation.CONSTANT;
    /** Unreal's {@code PostInfinityExtrap}: after the last key. */
    public RichCurveExtrapolation postInfinityExtrap = RichCurveExtrapolation.CONSTANT;

    /** A curve's extent in time or in value — Unreal's {@code GetTimeRange} / {@code GetValueRange} out-parameters. */
    public record Range(float min, float max) {}

    public RichCurve() {}

    /** Another curve with copies of these keys, the same default value and extrapolation. */
    public RichCurve copy() {
        RichCurve copy = new RichCurve();
        copy.set(this);
        return copy;
    }

    /** Takes copies of {@code other}'s keys, its default value and extrapolation — Unreal's struct assignment. */
    public void set(RichCurve other) {
        if (other == this) {
            return;
        }
        keys.clear();
        for (RichCurveKey key : other.keys) {
            keys.add(key.copy());
        }
        defaultValue = other.defaultValue;
        preInfinityExtrap = other.preInfinityExtrap;
        postInfinityExtrap = other.postInfinityExtrap;
    }

    /**
     * The same curve, field for field: the keys in the same order with all they hold — weights too — the default value and
     * the extrapolation. Stricter than Unreal's {@code ==} ({@code RichCurve.cpp:1256-1277}, which leaves the weights and the
     * default value out), so that a change to either is a change. A key itself is a handle and compares as itself.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RichCurve other)
                || keys.size() != other.keys.size()
                || Float.compare(defaultValue, other.defaultValue) != 0
                || preInfinityExtrap != other.preInfinityExtrap
                || postInfinityExtrap != other.postInfinityExtrap) {
            return false;
        }
        for (int i = 0; i < keys.size(); i++) {
            RichCurveKey a = keys.get(i);
            RichCurveKey b = other.keys.get(i);
            if (a.interpMode != b.interpMode
                    || a.tangentMode != b.tangentMode
                    || a.tangentWeightMode != b.tangentWeightMode
                    || Float.compare(a.time, b.time) != 0
                    || Float.compare(a.value, b.value) != 0
                    || Float.compare(a.arriveTangent, b.arriveTangent) != 0
                    || Float.compare(a.arriveTangentWeight, b.arriveTangentWeight) != 0
                    || Float.compare(a.leaveTangent, b.leaveTangent) != 0
                    || Float.compare(a.leaveTangentWeight, b.leaveTangentWeight) != 0) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int hash = Float.hashCode(defaultValue);
        hash = 31 * hash + preInfinityExtrap.ordinal();
        hash = 31 * hash + postInfinityExtrap.ordinal();
        for (RichCurveKey key : keys) {
            hash = 31 * hash + Float.hashCode(key.time);
            hash = 31 * hash + Float.hashCode(key.value);
            hash = 31 * hash + key.interpMode.ordinal();
            hash = 31 * hash + key.tangentMode.ordinal();
            hash = 31 * hash + key.tangentWeightMode.ordinal();
            hash = 31 * hash + Float.hashCode(key.arriveTangent);
            hash = 31 * hash + Float.hashCode(key.leaveTangent);
            hash = 31 * hash + Float.hashCode(key.arriveTangentWeight);
            hash = 31 * hash + Float.hashCode(key.leaveTangentWeight);
        }
        return hash;
    }

    @Override
    public String toString() {
        return "RichCurve" + keys;
    }

    // ------------------------------------------------------------------------------------------------------------ the
    // keys

    /** The keys in time order — Unreal's {@code GetConstRefOfKeys}: change them through the curve. */
    public List<RichCurveKey> keys() {
        return Collections.unmodifiableList(keys);
    }

    public int numKeys() {
        return keys.size();
    }

    public RichCurveKey key(int index) {
        return keys.get(index);
    }

    /** Unreal's {@code GetFirstKey}; there must be one. */
    public RichCurveKey firstKey() {
        return keys.getFirst();
    }

    /** Unreal's {@code GetLastKey}; there must be one. */
    public RichCurveKey lastKey() {
        return keys.getLast();
    }

    /** Where {@code key} is among the keys, or -1 when it is not one of them. */
    public int indexOf(RichCurveKey key) {
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i) == key) {
                return i;
            }
        }
        return -1;
    }

    /** Whether {@code key} is one of this curve's — Unreal's {@code IsKeyHandleValid}. */
    public boolean contains(RichCurveKey key) {
        return indexOf(key) >= 0;
    }

    /** Unreal's {@code IsEmpty}: no keys (whatever the default value). */
    public boolean isEmpty() {
        return keys.isEmpty();
    }

    /** Unreal's {@code HasAnyData}: a default value or a key. */
    public boolean hasAnyData() {
        return defaultValue != UNSET || !keys.isEmpty();
    }

    /** Unreal's {@code ClearDefaultValue}. */
    public void clearDefaultValue() {
        defaultValue = UNSET;
    }

    /**
     * Adds a key at {@code time} — Unreal's {@code AddKey} ({@code RichCurve.cpp:303-339}): Linear, Auto, not weighted, tangents
     * 0, before any key already at that time. The tangents are not worked out again.
     */
    public RichCurveKey addKey(float time, float value) {
        RichCurveKey key = new RichCurveKey(time, value);
        keys.add(insertionIndex(time), key);
        return key;
    }

    /** Before the first key not earlier than {@code time} — Unreal's {@code AddKey} search. */
    private int insertionIndex(float time) {
        if (keys.isEmpty() || keys.getLast().time < time) {
            return keys.size();
        }
        int index = 0;
        while (index < keys.size() && keys.get(index).time < time) {
            index++;
        }
        return index;
    }

    /**
     * Replaces the keys with copies of {@code keys}, which must be in time order, and works the tangents out — Unreal's
     * {@code SetKeys} ({@code RichCurve.cpp:349-362}). The default value and extrapolation stay.
     */
    public void setKeys(List<RichCurveKey> keys) {
        this.keys.clear();
        for (RichCurveKey key : keys) {
            this.keys.add(key.copy());
        }
        autoSetTangents();
    }

    /**
     * Makes {@code keys} — these objects, in this order — the curve's keys, nothing worked out: what Unreal's loading does to
     * its {@code Keys} array, as saved. For a reader; they should be in time order.
     */
    public void loadKeys(List<RichCurveKey> keys) {
        this.keys.clear();
        this.keys.addAll(keys);
    }

    /** Takes {@code key} out and works the tangents out — Unreal's {@code DeleteKey} ({@code RichCurve.cpp:365-373}). */
    public void deleteKey(RichCurveKey key) {
        int index = indexOf(key);
        if (index < 0) {
            throw new IllegalArgumentException(key + " is not a key of this curve");
        }
        keys.remove(index);
        autoSetTangents();
    }

    /** {@link #updateOrAddKey(float, float, float)} within {@link #KEY_TIME_TOLERANCE}. */
    public RichCurveKey updateOrAddKey(float time, float value) {
        return updateOrAddKey(time, value, KEY_TIME_TOLERANCE);
    }

    /**
     * Gives the first key within {@code keyTimeTolerance} of {@code time} this value (nothing else of it changes), or adds one
     * — Unreal's {@code UpdateOrAddKey} ({@code RichCurve.cpp:376-400}). The tangents are not worked out again.
     */
    public RichCurveKey updateOrAddKey(float time, float value, float keyTimeTolerance) {
        for (RichCurveKey key : keys) {
            if (isNearlyEqual(key.time, time, keyTimeTolerance)) {
                key.value = value;
                return key;
            }
            if (key.time > time) {
                break;
            }
        }
        return addKey(time, value);
    }

    /**
     * Moves {@code key} to {@code newTime} — Unreal's {@code SetKeyTime} ({@code RichCurve.cpp:403-417}): taken out (the
     * tangents worked out without it), put back where that time goes, everything else of it as it was. So it keeps its old
     * tangents and its new neighbours' are not worked out again.
     */
    public void setKeyTime(RichCurveKey key, float newTime) {
        if (!contains(key)) {
            return;
        }
        deleteKey(key);
        keys.add(insertionIndex(newTime), key);
        key.time = newTime;
    }

    /** {@link #setKeyValue(RichCurveKey, float, boolean)}, working the tangents out. */
    public void setKeyValue(RichCurveKey key, float newValue) {
        setKeyValue(key, newValue, true);
    }

    /** Unreal's {@code SetKeyValue} ({@code RichCurve.cpp:459-472}). */
    public void setKeyValue(RichCurveKey key, float newValue, boolean autoSetTangents) {
        if (!contains(key)) {
            return;
        }
        key.value = newValue;
        if (autoSetTangents) {
            autoSetTangents();
        }
    }

    /** {@link #setKeyInterpMode(RichCurveKey, RichCurveInterpMode, boolean)}, working the tangents out. */
    public void setKeyInterpMode(RichCurveKey key, RichCurveInterpMode mode) {
        setKeyInterpMode(key, mode, true);
    }

    /** Unreal's {@code SetKeyInterpMode} ({@code RichCurve.cpp:515-532}). */
    public void setKeyInterpMode(RichCurveKey key, RichCurveInterpMode mode, boolean autoSetTangents) {
        if (!contains(key)) {
            return;
        }
        key.interpMode = mode;
        if (autoSetTangents) {
            autoSetTangents();
        }
    }

    /** {@link #setKeyTangentMode(RichCurveKey, RichCurveTangentMode, boolean)}, working the tangents out. */
    public void setKeyTangentMode(RichCurveKey key, RichCurveTangentMode mode) {
        setKeyTangentMode(key, mode, true);
    }

    /** Unreal's {@code SetKeyTangentMode} ({@code RichCurve.cpp:535-547}). */
    public void setKeyTangentMode(RichCurveKey key, RichCurveTangentMode mode, boolean autoSetTangents) {
        if (!contains(key)) {
            return;
        }
        key.tangentMode = mode;
        if (autoSetTangents) {
            autoSetTangents();
        }
    }

    /** {@link #setKeyTangentWeightMode(RichCurveKey, RichCurveTangentWeightMode, boolean)}, working the tangents out. */
    public void setKeyTangentWeightMode(RichCurveKey key, RichCurveTangentWeightMode mode) {
        setKeyTangentWeightMode(key, mode, true);
    }

    /** Unreal's {@code SetKeyTangentWeightMode} ({@code RichCurve.cpp:550-562}). */
    public void setKeyTangentWeightMode(RichCurveKey key, RichCurveTangentWeightMode mode, boolean autoSetTangents) {
        if (!contains(key)) {
            return;
        }
        key.tangentWeightMode = mode;
        if (autoSetTangents) {
            autoSetTangents();
        }
    }

    /** {@link #findKey(float, float)} within {@link #KEY_TIME_TOLERANCE}. */
    @Nullable
    public RichCurveKey findKey(float time) {
        return findKey(time, KEY_TIME_TOLERANCE);
    }

    /**
     * A key within {@code keyTimeTolerance} of {@code time}, or null — Unreal's {@code FindKey}: a binary search, so with
     * several in reach it is whichever the search meets first ({@code RichCurve.cpp:431-457}).
     */
    @Nullable
    public RichCurveKey findKey(float time, float keyTimeTolerance) {
        int index = keyIndex(time, keyTimeTolerance);
        return index >= 0 ? keys.get(index) : null;
    }

    /** {@link #keyExistsAtTime(float, float)} within {@link #KEY_TIME_TOLERANCE}. */
    public boolean keyExistsAtTime(float time) {
        return keyExistsAtTime(time, KEY_TIME_TOLERANCE);
    }

    /** Unreal's {@code KeyExistsAtTime}. */
    public boolean keyExistsAtTime(float time, float keyTimeTolerance) {
        return keyIndex(time, keyTimeTolerance) >= 0;
    }

    /** Unreal's {@code GetKeyIndex} ({@code RichCurve.cpp:431-457}). */
    private int keyIndex(float time, float keyTimeTolerance) {
        int start = 0;
        int end = keys.size() - 1;
        while (start <= end) {
            int testPos = start + (end - start) / 2;
            float testKeyTime = keys.get(testPos).time;
            if (isNearlyEqual(testKeyTime, time, keyTimeTolerance)) {
                return testPos;
            } else if (testKeyTime < time) {
                start = testPos + 1;
            } else {
                end = testPos - 1;
            }
        }
        return -1;
    }

    /** Unreal's {@code Reset}: no keys; the default value and extrapolation stay. */
    public void reset() {
        keys.clear();
    }

    /** {@link #isConstant(float)} within Unreal's {@code UE_SMALL_NUMBER}. */
    public boolean isConstant() {
        return isConstant(SMALL_NUMBER);
    }

    /**
     * Unreal's {@code IsConstant} ({@code RichCurve.cpp:485-502}): at most one key, or every value within {@code tolerance} of
     * the first's and none cubic.
     */
    public boolean isConstant(float tolerance) {
        if (keys.size() <= 1) {
            return true;
        }
        RichCurveKey refKey = keys.getFirst();
        for (RichCurveKey key : keys) {
            if (!isNearlyEqual(key.value, refKey.value, tolerance) || key.interpMode == RichCurveInterpMode.CUBIC) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------------------
    // reading

    /** {@link #eval(float, float)} with 0 as the default. */
    public float eval(float time) {
        return eval(time, 0.0f);
    }

    /**
     * The curve's value at {@code time} — Unreal's {@code FRichCurve::Eval} ({@code RichCurve.cpp:1163-1253}) after its
     * {@code RemapTimeValue} ({@code RichCurve.cpp:1104-1161}). With no keys, the default value, or {@code inDefaultValue}
     * when that is not set.
     */
    public float eval(float time, float inDefaultValue) {
        float inTime = time;
        float cycleValueOffset = 0;
        int numKeys = keys.size();

        if (numKeys >= 2) {
            float minTime = keys.getFirst().time;
            float maxTime = keys.get(numKeys - 1).time;
            if (inTime <= minTime) {
                if (preInfinityExtrap != RichCurveExtrapolation.LINEAR
                        && preInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
                    int cycleCount = cycleCount(minTime, maxTime, inTime);
                    inTime = cycleTime(minTime, maxTime, inTime, cycleCount);
                    cycleCount = Math.abs(cycleCount);
                    if (preInfinityExtrap == RichCurveExtrapolation.CYCLE_WITH_OFFSET) {
                        float dv = keys.getFirst().value - keys.get(numKeys - 1).value;
                        cycleValueOffset = dv * cycleCount;
                    } else if (preInfinityExtrap == RichCurveExtrapolation.OSCILLATE) {
                        if (cycleCount % 2 == 1) {
                            inTime = minTime + (maxTime - inTime);
                        }
                    }
                }
            } else if (inTime >= maxTime) {
                if (postInfinityExtrap != RichCurveExtrapolation.LINEAR
                        && postInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
                    int cycleCount = cycleCount(minTime, maxTime, inTime);
                    inTime = cycleTime(minTime, maxTime, inTime, cycleCount);
                    cycleCount = Math.abs(cycleCount);
                    if (postInfinityExtrap == RichCurveExtrapolation.CYCLE_WITH_OFFSET) {
                        float dv = keys.get(numKeys - 1).value - keys.getFirst().value;
                        cycleValueOffset = dv * cycleCount;
                    } else if (postInfinityExtrap == RichCurveExtrapolation.OSCILLATE) {
                        if (cycleCount % 2 == 1) {
                            inTime = minTime + (maxTime - inTime);
                        }
                    }
                }
            }
        }

        float interpVal = defaultValue == UNSET ? inDefaultValue : defaultValue;

        if (numKeys == 0) {
            // no keys: the default value
        } else if (numKeys < 2 || inTime < keys.getFirst().time) {
            if (preInfinityExtrap == RichCurveExtrapolation.LINEAR && numKeys > 1) {
                float dt = keys.get(1).time - keys.getFirst().time;
                if (isNearlyZero(dt)) {
                    interpVal = keys.getFirst().value;
                } else {
                    float dv = keys.get(1).value - keys.getFirst().value;
                    float slope = dv / dt;
                    interpVal = slope * (inTime - keys.getFirst().time) + keys.getFirst().value;
                }
            } else {
                // constant, or what a cycle leaves over: the first key's value
                interpVal = keys.getFirst().value;
            }
        } else if (inTime <= keys.get(numKeys - 1).time) {
            // the second key of the segment: an upper bound over [1, numKeys - 1)
            int first = 1;
            int last = numKeys - 1;
            int count = last - first;
            while (count > 0) {
                int step = count / 2;
                int middle = first + step;
                if (inTime >= keys.get(middle).time) {
                    first = middle + 1;
                    count -= step + 1;
                } else {
                    count = step;
                }
            }
            interpVal = evalForTwoKeys(keys.get(first - 1), keys.get(first), inTime);
        } else {
            if (postInfinityExtrap == RichCurveExtrapolation.LINEAR) {
                float dt = keys.get(numKeys - 2).time - keys.get(numKeys - 1).time;
                if (isNearlyZero(dt)) {
                    interpVal = keys.get(numKeys - 1).value;
                } else {
                    float dv = keys.get(numKeys - 2).value - keys.get(numKeys - 1).value;
                    float slope = dv / dt;
                    interpVal = slope * (inTime - keys.get(numKeys - 1).time) + keys.get(numKeys - 1).value;
                }
            } else {
                // constant, or what a cycle leaves over: the last key's value
                interpVal = keys.get(numKeys - 1).value;
            }
        }

        return interpVal + cycleValueOffset;
    }

    /**
     * How many whole cycles {@code inTime} is outside [{@code minTime}, {@code maxTime}], not yet made positive — Unreal's
     * {@code FRealCurve::CycleTime} ({@code RealCurve.cpp:7-34}) up to its {@code Abs}.
     */
    private static int cycleCount(float minTime, float maxTime, float inTime) {
        float duration = maxTime - minTime;
        if (inTime > maxTime) {
            return floorToInt((maxTime - inTime) / duration);
        } else if (inTime < minTime) {
            return floorToInt((inTime - minTime) / duration);
        }
        return 0;
    }

    /** Where {@code inTime} falls in [{@code minTime}, {@code maxTime}] — the rest of Unreal's {@code CycleTime}. */
    private static float cycleTime(float minTime, float maxTime, float inTime, int cycleCount) {
        float initTime = inTime;
        float duration = maxTime - minTime;
        if (inTime > maxTime) {
            inTime = inTime + duration * cycleCount;
        } else if (inTime < minTime) {
            inTime = inTime - duration * cycleCount;
        }
        if (inTime == maxTime && initTime < minTime) {
            inTime = minTime;
        }
        if (inTime == minTime && initTime > maxTime) {
            inTime = maxTime;
        }
        return inTime;
    }

    /** Unreal's {@code GetTimeRange} ({@code RichCurve.cpp:587-599}): the first and last keys' times; (0, 0) with none. */
    public Range timeRange() {
        if (keys.isEmpty()) {
            return new Range(0.0f, 0.0f);
        }
        return new Range(keys.getFirst().time, keys.getLast().time);
    }

    /**
     * Unreal's {@code GetValueRange} ({@code RichCurve.cpp:643-670}): the keys' values, and for each cubic segment where its
     * value turns, looked for by stepping along it and closer in where the slope changes sign ({@code FeaturePointMethod},
     * {@code RichCurve.cpp:604-640}); (0, 0) with no keys.
     */
    public Range valueRange() {
        if (keys.isEmpty()) {
            return new Range(0.0f, 0.0f);
        }
        int lastKeyIndex = keys.size() - 1;
        float[] minMax = {keys.getFirst().value, keys.getFirst().value};
        for (int i = 0; i < keys.size(); i++) {
            RichCurveKey key = keys.get(i);
            minMax[0] = min(minMax[0], key.value);
            minMax[1] = max(minMax[1], key.value);
            if (key.interpMode == RichCurveInterpMode.CUBIC && i != lastKeyIndex) {
                RichCurveKey nextKey = keys.get(i + 1);
                float timeStep = (nextKey.time - key.time) * 0.2f;
                featurePoints(key.time, nextKey.time, key.value, timeStep, 0, 3, minMax);
            }
        }
        return new Range(minMax[0], minMax[1]);
    }

    /** Unreal's {@code FeaturePointMethod}; {@code minMax} is its {@code MinVal} and {@code MaxV}. */
    private void featurePoints(
            float startTime, float endTime, float startValue, float mu, int depth, int maxDepth, float[] minMax) {
        if (depth >= maxDepth) {
            return;
        }
        float prevValue = startValue;
        float prevTangent = startValue - eval(startTime - mu);
        endTime += mu;
        // Unreal keeps the stepping relative, so that a small step on a large time still moves
        final float relativeEndTime = endTime - startTime;
        for (float f = mu; f < relativeEndTime; f += mu) {
            final float currentTime = startTime + f;
            float value = eval(currentTime);
            minMax[1] = max(value, minMax[1]);
            minMax[0] = min(value, minMax[0]);
            float curTangent = value - prevValue;
            if (sign(curTangent) != sign(prevTangent)) {
                float featurePointTime = currentTime - mu * 2.0f;
                featurePoints(
                        featurePointTime, currentTime, eval(featurePointTime), mu * 0.4f, depth + 1, maxDepth, minMax);
            }
            prevTangent = curTangent;
            prevValue = value;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // tangents

    /** {@link #autoSetTangents(float)} with no tension, as every caller of Unreal's passes. */
    public void autoSetTangents() {
        autoSetTangents(0.0f);
    }

    /**
     * Works the tangents of the Auto keys out — Unreal's {@code AutoSetTangents} ({@code RichCurve.cpp:680-755}): an inner cubic
     * Auto key's are the slope from its previous key to its next ({@code ComputeCurveTangent}, {@code InterpCurvePoint.h:200-301},
     * no clamping), both the same; the first Auto key leaves flat and the last cubic Auto key arrives flat; an inner key that is
     * not cubic Auto next to a Constant segment leaves flat — whatever its mode — and arrives flat unless the previous key is
     * cubic.
     */
    public void autoSetTangents(float tension) {
        for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
            RichCurveKey key = keys.get(keyIndex);
            float arriveTangent = key.arriveTangent;
            float leaveTangent = key.leaveTangent;

            boolean needsComputeTangent = false;
            RichCurveKey prevKey = key;
            RichCurveKey nextKey = key;

            if (keyIndex == 0) {
                if (keyIndex < keys.size() - 1 && key.tangentMode == RichCurveTangentMode.AUTO) {
                    leaveTangent = 0.0f;
                }
            } else {
                if (keyIndex < keys.size() - 1) {
                    prevKey = keys.get(keyIndex - 1);
                    if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode == RichCurveTangentMode.AUTO) {
                        nextKey = keys.get(keyIndex + 1);
                        needsComputeTangent = true;
                    } else if (prevKey.interpMode == RichCurveInterpMode.CONSTANT
                            || key.interpMode == RichCurveInterpMode.CONSTANT) {
                        leaveTangent = 0.0f;
                        if (prevKey.interpMode != RichCurveInterpMode.CUBIC) {
                            arriveTangent = 0.0f;
                        }
                    }
                } else {
                    if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode == RichCurveTangentMode.AUTO) {
                        arriveTangent = 0.0f;
                    }
                }
            }

            if (needsComputeTangent) {
                // AutoCalcTangent, then over the time from the previous key to the next
                arriveTangent = (1.0f - tension) * ((key.value - prevKey.value) + (nextKey.value - key.value));
                arriveTangent /= max(KEY_TIME_TOLERANCE, nextKey.time - prevKey.time);
                // "In 'auto' mode, arrive and leave tangents are always the same"
                leaveTangent = arriveTangent;
            }

            key.arriveTangent = arriveTangent;
            key.leaveTangent = leaveTangent;
        }
    }

    // ------------------------------------------------------------------------------------------------------------ one
    // segment

    /**
     * The value at {@code inTime} between two neighbouring keys — Unreal's {@code UE::Curves::EvalForTwoKeys}
     * ({@code CurveEvaluation.cpp:205-250}): the first key's value when they share a time; a step for Constant; a line for
     * Linear; otherwise the cubic through their tangents, weighted when either side is.
     */
    public static float evalForTwoKeys(RichCurveKey key1, RichCurveKey key2, float inTime) {
        final float diff = key2.time - key1.time;
        if (diff > 0.f) {
            if (key1.interpMode != RichCurveInterpMode.CONSTANT) {
                final float alpha = (inTime - key1.time) / diff;
                final float p0 = key1.value;
                final float p3 = key2.value;
                if (key1.interpMode == RichCurveInterpMode.LINEAR) {
                    return lerp(p0, p3, alpha);
                }
                if (isItNotWeighted(key1, key2)) {
                    final float oneThird = 1.0f / 3.0f;
                    final float p1 = p0 + (key1.leaveTangent * diff * oneThird);
                    final float p2 = p3 - (key2.arriveTangent * diff * oneThird);
                    return bezierInterp(p0, p1, p2, p3, alpha);
                }
                return weightedEvalForTwoKeys(
                        key1.value,
                        key1.time,
                        key1.leaveTangent,
                        key1.leaveTangentWeight,
                        key1.tangentWeightMode,
                        key2.value,
                        key2.time,
                        key2.arriveTangent,
                        key2.arriveTangentWeight,
                        key2.tangentWeightMode,
                        inTime);
            }
            return inTime < key2.time ? key1.value : key2.value;
        }
        return key1.value;
    }

    /** Unreal's {@code IsItNotWeighted} ({@code CurveEvaluation.cpp:193-197}): the first key's leaving side and the second's arriving side both plain. */
    private static boolean isItNotWeighted(RichCurveKey key1, RichCurveKey key2) {
        return (key1.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_NONE
                        || key1.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_ARRIVE)
                && (key2.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_NONE
                        || key2.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_LEAVE);
    }

    /** Unreal's {@code BezierInterp} ({@code CurveEvaluation.h:25-36}): de Casteljau. */
    static float bezierInterp(float p0, float p1, float p2, float p3, float alpha) {
        final float p01 = lerp(p0, p1, alpha);
        final float p12 = lerp(p1, p2, alpha);
        final float p23 = lerp(p2, p3, alpha);
        final float p012 = lerp(p01, p12, alpha);
        final float p123 = lerp(p12, p23, alpha);
        return lerp(p012, p123, alpha);
    }

    /**
     * A weighted cubic segment — Unreal's {@code WeightedEvalForTwoKeys} ({@code CurveEvaluation.cpp:93-191}): each handle
     * points along its tangent, as long as its weight (a third of the chord along the tangent when that side is not weighted);
     * the time {@code inTime} is solved for on the time cubic, and the value cubic read there.
     */
    static float weightedEvalForTwoKeys(
            float key1Value,
            float key1Time,
            float key1LeaveTangent,
            float key1LeaveTangentWeight,
            RichCurveTangentWeightMode key1TangentWeightMode,
            float key2Value,
            float key2Time,
            float key2ArriveTangent,
            float key2ArriveTangentWeight,
            RichCurveTangentWeightMode key2TangentWeightMode,
            float inTime) {
        final float diff = key2Time - key1Time;
        final float alpha = (inTime - key1Time) / diff;
        final float oneThird = 1.0f / 3.0f;
        final double time1 = key1Time;
        final double time2 = key2Time;
        final float x = (float) (time2 - time1);
        float angle = (float) Math.atan(key1LeaveTangent);
        float cosAngle = cos(angle);
        float sinAngle = sin(angle);
        float leaveWeight;
        if (key1TangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_NONE
                || key1TangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_ARRIVE) {
            final float y = key1LeaveTangent * x;
            leaveWeight = (float) Math.sqrt(x * x + y * y) * oneThird;
        } else {
            leaveWeight = key1LeaveTangentWeight;
        }
        final float key1TanX = (float) (cosAngle * leaveWeight + time1);
        final float key1TanY = sinAngle * leaveWeight + key1Value;

        angle = (float) Math.atan(key2ArriveTangent);
        cosAngle = cos(angle);
        sinAngle = sin(angle);
        float arriveWeight;
        if (key2TangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_NONE
                || key2TangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_LEAVE) {
            final float y = key2ArriveTangent * x;
            arriveWeight = (float) Math.sqrt(x * x + y * y) * oneThird;
        } else {
            arriveWeight = key2ArriveTangentWeight;
        }
        final float key2TanX = (float) (-cosAngle * arriveWeight + time2);
        final float key2TanY = -sinAngle * arriveWeight + key2Value;

        // the time range made 0..1
        final float rangeX = (float) (time2 - time1);
        final float dx1 = (float) (key1TanX - time1);
        final float dx2 = (float) (key2TanX - time1);
        final float normalizedX1 = dx1 / rangeX;
        final float normalizedX2 = dx2 / rangeX;

        // in double, for the root finding — into this thread's scratch, so that a weighted key read every frame
        // allocates
        // nothing (a pose is worked out on worker threads, each with its own)
        double[][] scratch = WEIGHTED_SCRATCH.get();
        double[] coeff = scratch[0];
        double[] results = scratch[1];
        // the roots not solved for read 0, as a fresh array's do
        Arrays.fill(results, 0.0);
        bezierToPower(0.0, normalizedX1, normalizedX2, 1.0, coeff);
        coeff[0] = coeff[0] - alpha;

        final int numResults = solveCubic(coeff, results);
        double newInterp;
        if (numResults == 1) {
            newInterp = results[0];
        } else {
            // Unreal reads all three slots, the ones not solved for too (left as they were in C++, 0 here)
            newInterp = -Double.MAX_VALUE;
            for (double result : results) {
                if ((result > 0.0 || isNearlyEqual(result, 0.0)) && (result < 1.0 || isNearlyEqual(result, 1.0))) {
                    if (newInterp < 0.0 || result > newInterp) {
                        newInterp = result;
                    }
                }
            }
            if (newInterp == -Double.MAX_VALUE) {
                newInterp = 0.0;
            }
        }
        return bezierInterp(key1Value, key1TanY, key2TanY, key2Value, (float) newInterp);
    }

    /**
     * Unreal's {@code BezierToPower} ({@code CurveEvaluation.cpp:81-91}): a cubic's Bezier control values as power
     * coefficients, {@code coeff[i]} the one of {@code t^i}.
     */
    static void bezierToPower(double a1, double b1, double c1, double d1, double[] coeff) {
        double a = b1 - a1;
        double b = c1 - b1;
        double c = d1 - c1;
        double d = b - a;
        coeff[3] = c - b - d;
        coeff[2] = 3.0 * d;
        coeff[1] = 3.0 * a;
        coeff[0] = a1;
    }

    /**
     * The real roots of {@code coeff[3] t^3 + coeff[2] t^2 + coeff[1] t + coeff[0]} — Unreal's {@code SolveCubic}
     * ({@code CurveEvaluation.cpp:10-79}, Cardano after Graphics Gems); how many it wrote into {@code solution}.
     */
    static int solveCubic(double[] coeff, double[] solution) {
        int numSolutions;
        // normal form: x^3 + Ax^2 + Bx + C = 0
        double denominator = coeff[3] != 0.0 ? coeff[3] : DOUBLE_SMALL_NUMBER * DOUBLE_SMALL_NUMBER;
        double a = coeff[2] / denominator;
        double b = coeff[1] / denominator;
        double c = coeff[0] / denominator;

        // x = y - A/3 takes the square term away: x^3 + px + q = 0
        double sqOfA = a * a;
        double p = 1.0 / 3 * (-1.0 / 3 * sqOfA + b);
        double q = 1.0 / 2 * (2.0 / 27 * a * sqOfA - 1.0 / 3 * a * b + c);

        double cubeOfP = p * p * p;
        double d = q * q + cubeOfP;
        if (isNearlyZero(d)) {
            if (isNearlyZero(q)) {
                // one triple root
                solution[0] = 0;
                numSolutions = 1;
            } else {
                // one single and one double
                double u = cbrt(-q);
                solution[0] = 2 * u;
                solution[1] = -u;
                numSolutions = 2;
            }
        } else if (d < 0) {
            // three real
            double phi = 1.0 / 3 * Math.acos(-q / Math.sqrt(-cubeOfP));
            double t = 2 * Math.sqrt(-p);
            solution[0] = t * Math.cos(phi);
            solution[1] = -t * Math.cos(phi + Math.PI / 3);
            solution[2] = -t * Math.cos(phi - Math.PI / 3);
            numSolutions = 3;
        } else {
            // one real
            double sqrtD = Math.sqrt(d);
            double u = cbrt(sqrtD - q);
            double v = -cbrt(sqrtD + q);
            solution[0] = u + v;
            numSolutions = 1;
        }

        double sub = 1.0 / 3 * a;
        for (int index = 0; index < numSolutions; ++index) {
            solution[index] -= sub;
        }
        return numSolutions;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Unreal's FMath

    /** {@code SolveCubic}'s cube root: {@code pow} with a third, sign kept. */
    private static double cbrt(double x) {
        return x > 0.0 ? Math.pow(x, 1.0 / 3.0) : (x < 0.0 ? -Math.pow(-x, 1.0 / 3.0) : 0.0);
    }

    /** {@code FMath::Lerp}. */
    private static float lerp(float a, float b, float alpha) {
        return a + alpha * (b - a);
    }

    /** {@code FMath::Max}: {@code (b < a) ? a : b}. */
    private static float max(float a, float b) {
        return (b < a) ? a : b;
    }

    /** {@code FMath::Min}: {@code (a < b) ? a : b}. */
    private static float min(float a, float b) {
        return (a < b) ? a : b;
    }

    /** {@code FMath::Sign}: 1, -1, or 0 for zero and not-a-number. */
    private static float sign(float a) {
        return (a > 0) ? 1 : ((a < 0) ? -1 : 0);
    }

    private static boolean isNearlyZero(float value) {
        return Math.abs(value) <= SMALL_NUMBER;
    }

    private static boolean isNearlyZero(double value) {
        return Math.abs(value) <= DOUBLE_SMALL_NUMBER;
    }

    private static boolean isNearlyEqual(float a, float b, float tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static boolean isNearlyEqual(double a, double b) {
        return Math.abs(a - b) <= DOUBLE_SMALL_NUMBER;
    }

    /**
     * {@code FMath::FloorToInt} for a float as Unreal's Windows build works it out ({@code UnrealPlatformMathSSE.h:86-91}): the
     * doubled value less a half, rounded to nearest even, halved — the floor for any time a curve meets; out of range (an
     * infinite or not-a-number cycle count) the instruction's integer indefinite, halved.
     */
    static int floorToInt(float f) {
        double rounded = Math.rint(f + f - 0.5f);
        int i = rounded >= Integer.MIN_VALUE && rounded <= Integer.MAX_VALUE ? (int) rounded : Integer.MIN_VALUE;
        return i >> 1;
    }

    /** {@code FMath::SinCos}'s sine for a float ({@code UnrealMathUtility.h:760-799}): Unreal's polynomial, not the library's. */
    static float sin(float value) {
        float y = reducedAngle(value);
        float y2 = y * y;
        // 11-degree minimax approximation
        return (((((-2.3889859e-08f * y2 + 2.7525562e-06f) * y2 - 0.00019840874f) * y2 + 0.0083333310f) * y2
                                        - 0.16666667f)
                                * y2
                        + 1.0f)
                * y;
    }

    /** {@code FMath::SinCos}'s cosine for a float: Unreal's polynomial. */
    static float cos(float value) {
        float y = reducedAngle(value);
        float sign = reducedSign(value);
        float y2 = y * y;
        // 10-degree minimax approximation
        float p =
                ((((-2.6051615e-07f * y2 + 2.4760495e-05f) * y2 - 0.0013888378f) * y2 + 0.041666638f) * y2 - 0.5f) * y2
                        + 1.0f;
        return sign * p;
    }

    /** {@code SinCos}'s range reduction: into [-pi, pi], then [-pi/2, pi/2] with the same sine. */
    private static float reducedAngle(float value) {
        float y = value - TWO_PI * reducedQuotient(value);
        if (y > HALF_PI) {
            y = PI - y;
        } else if (y < -HALF_PI) {
            y = -PI - y;
        }
        return y;
    }

    /** {@code SinCos}'s sign for the cosine: -1 when the reduction folded the angle. */
    private static float reducedSign(float value) {
        float y = value - TWO_PI * reducedQuotient(value);
        return y > HALF_PI || y < -HALF_PI ? -1.0f : 1.0f;
    }

    private static float reducedQuotient(float value) {
        float quotient = (INV_PI * 0.5f) * value;
        if (value >= 0.0f) {
            return (float) (long) (quotient + 0.5f);
        }
        return (float) (long) (quotient - 0.5f);
    }
}
