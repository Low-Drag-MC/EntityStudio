package com.lowdragmc.entitystudio.core.blend;

import com.lowdragmc.entitystudio.core.clip.CurveSampling;
import com.lowdragmc.entitystudio.core.clip.Interpolation;

/**
 * A hand-authored blend shape: the curve {@link AlphaBlendOption#CUSTOM} reads, as <b>keys</b> —
 * as many as the author wants, in any of the three interpolation modes every other keyframed thing
 * in this project uses ({@link Interpolation}, glTF's three, sampled by {@link CurveSampling}).
 *
 * <p>Unreal's {@code CustomBlendCurve} is a {@code UCurveFloat}: an arbitrary-key float curve,
 * sampled across <i>its own</i> time range — {@code GetTimeRange(Min, Max)} then
 * {@code GetFloatValue(Min + (Max - Min) * Alpha)}, clamped to {@code [0, 1]}
 * ({@code AlphaBlend.cpp:256-265}). {@link #apply} is that, line for line, which is why <b>where</b>
 * the keys sit along x does not matter — only their shape does: the first key is the start of the
 * blend and the last is its end, whatever their x. (Non-negative, though: the shared
 * {@link CurveSampling} rejects a negative key time, and normalising the span means a negative x
 * could not express anything a positive one cannot.)
 *
 * <p><b>Two keys is the boring case, not the model.</b> An earlier version of this was a two-handle
 * cubic bezier, which is what CSS and Unity's ease field offer; it could not express "hold, then
 * move, then hold", or a bounce, or anything with a flat section in the middle. The built-in
 * {@link AlphaBlendOption}s remain the short answer for the ordinary shapes — this is the one an
 * author draws when none of them is what they meant.
 *
 * <p><b>Tangents are derived, not authored.</b> {@link Interpolation#CUBIC} keys carry an in and an
 * out tangent in the file format; here both are the Catmull-Rom slope through the key, recomputed
 * whenever a key moves. So "smooth" is one click rather than two handles per key, and the stored
 * form is the pair of x/y numbers the author actually placed. Authorable tangent handles would be a
 * UI on top of this, not a change to it.
 *
 * <p>Immutable: every edit returns a new curve, because the editor's undo snapshot and the
 * transition that is already blending must not see each other's keys.
 */
public final class BlendCurve {

    /** The fewest keys a curve can have: with one there is no shape, only a constant. */
    public static final int MIN_KEYS = 2;

    /** The x gap enforced between neighbouring keys — two keys at one x has no single answer. */
    private static final float MIN_GAP = 1e-3f;

    private final Interpolation interp;
    /** Ascending, at least {@link #MIN_KEYS} long. */
    private final float[] times;
    /** One value per key, or {@code (in, value, out)} per key when {@link #interp} is CUBIC. */
    private final float[] values;

    /**
     * The straight line {@code y = x} — what an untouched Custom curve is, so switching a
     * transition to Custom cannot change how it already looked (Unreal's {@code Custom} with an
     * empty curve slot is likewise linear).
     */
    public static final BlendCurve LINEAR = new BlendCurve(Interpolation.LINEAR,
            new float[]{0f, 1f}, new float[]{0f, 1f});

    /**
     * @param interp how to read between keys
     * @param times  key positions, ascending; defensively copied
     * @param values one per key, or three per key for CUBIC — for CUBIC the tangents given here are
     *               replaced by the derived ones, so a caller may pass {@code (0, y, 0)}
     */
    public BlendCurve(Interpolation interp, float[] times, float[] values) {
        this.interp = interp == null ? Interpolation.LINEAR : interp;
        // ⚠️ Stated by the fields and by parse, so enforced here rather than trusted: one key is a
        // constant and not a shape, and CurveSampling.validate — which checks ascending times with
        // a `<=` comparison — lets a NaN time through, because every comparison against NaN is false
        if (times.length < MIN_KEYS) {
            throw new IllegalArgumentException("a blend curve needs at least " + MIN_KEYS
                    + " keys, got " + times.length);
        }
        for (int key = 0; key < times.length; key++) {
            if (Float.isNaN(times[key]) || Float.isInfinite(times[key])) {
                throw new IllegalArgumentException("blend curve key " + key + " is at " + times[key]);
            }
        }
        float[] keyTimes = times.clone();
        float[] keyValues = extractValues(keyTimes.length, values);
        this.times = keyTimes;
        this.values = this.interp == Interpolation.CUBIC
                ? withDerivedTangents(keyTimes, keyValues) : keyValues;
        CurveSampling.validate("blend curve", this.times, this.values, this.interp, 1);
    }

    /** The plain y per key, whatever layout {@code values} arrived in. */
    private static float[] extractValues(int keyCount, float[] values) {
        boolean cubicLayout = values.length == keyCount * 3;
        float[] plain = new float[keyCount];
        for (int key = 0; key < keyCount; key++) {
            plain[key] = values[cubicLayout ? key * 3 + 1 : key];
        }
        return plain;
    }

    /**
     * The CUBIC layout with Catmull-Rom tangents: the slope of the chord through each key's
     * neighbours, one-sided at the ends. {@code CurveSampling.hermite} reads them per unit x.
     */
    private static float[] withDerivedTangents(float[] times, float[] plain) {
        int keys = plain.length;
        float[] out = new float[keys * 3];
        for (int key = 0; key < keys; key++) {
            int previous = Math.max(0, key - 1);
            int next = Math.min(keys - 1, key + 1);
            float span = times[next] - times[previous];
            float slope = span <= 0f ? 0f : (plain[next] - plain[previous]) / span;
            out[key * 3] = slope;          // in
            out[key * 3 + 1] = plain[key];
            out[key * 3 + 2] = slope;      // out
        }
        return out;
    }

    public Interpolation interp() {
        return interp;
    }

    public int keyCount() {
        return times.length;
    }

    public float keyTime(int key) {
        return times[key];
    }

    public float keyValue(int key) {
        return values[interp == Interpolation.CUBIC ? key * 3 + 1 : key];
    }

    /**
     * The blended alpha for a linear alpha in {@code [0, 1]}, clamped to {@code [0, 1]}.
     *
     * <p>The alpha is mapped onto the key range rather than read as an x — see the class note. The
     * clamp is Unreal's, on every branch of {@code AlphaToBlendOption}.
     */
    public float apply(float alpha) {
        float a = alpha < 0f ? 0f : alpha > 1f ? 1f : alpha;
        float first = times[0];
        float last = times[times.length - 1];
        // ⚠️ The one-float scratch is on purpose, rather than a scalar copy of the sampler: a
        // second Hermite basis is the one that drifts (CurveSampling's own note), and this array
        // never escapes a method that is small enough to inline, so scalar replacement removes it.
        // A per-curve field would not work — a compiled transition is shared across entities.
        float[] out = new float[1];
        // sample() holds the end keys outside the range, so a degenerate span reads as the last key
        CurveSampling.sample(times, values, interp, 1, first + (last - first) * a, -1, out);
        float value = out[0];
        return Float.isNaN(value) ? 0f : value < 0f ? 0f : value > 1f ? 1f : value;
    }

    /**
     * <b>The curve's value a fraction of the way across its own keys, not clamped</b> — a
     * {@code UCurveFloat} as Unreal's layered moves read one: {@code GetTimeRange(Min, Max)}, then
     * {@code GetFloatValue(FMath::GetRangeValue(Range, Fraction))} ({@code BasicLayeredMoves.cpp:374-381}).
     *
     * <p>⚠️ Not {@link #apply}, which is a blend's and clamps to {@code [0, 1]} as Unreal's blends do.
     * A path offset in blocks, a pace that overshoots, a height profile that dips — a move reads the
     * numbers as they were drawn. Beyond the keys the end values hold.
     */
    public float valueAcross(float fraction) {
        float first = times[0];
        float last = times[times.length - 1];
        return valueAt(first + (last - first) * fraction);
    }

    /**
     * <b>The curve's value at {@code x}</b>, not clamped — {@code UCurveFloat::GetFloatValue(x)} at an
     * x of the caller's, as {@code FLayeredMove_RadialImpulse} reads its falloff at
     * {@code Distance / Radius} ({@code BasicLayeredMoves.cpp:609, 616}). Beyond the keys the end values
     * hold.
     */
    public float valueAt(float x) {
        float[] out = new float[1];
        CurveSampling.sample(times, values, interp, 1, x, -1, out);
        return Float.isNaN(out[0]) ? 0f : out[0];
    }

    /** Whether this is still the straight line — the cheap way to say "nothing was drawn". */
    public boolean isLinearRamp() {
        return interp != Interpolation.STEP && keyCount() == 2
                && Math.abs(keyValue(0)) < 1e-3f && Math.abs(keyValue(1) - 1f) < 1e-3f;
    }

    // ---- editing (each returns a new curve; the editor holds no mutable one)

    /**
     * Moves one key. Its x is kept strictly between its neighbours — reordering keys by dragging
     * one past another turns "which key am I holding" into a question with no answer.
     */
    public BlendCurve withKeyMoved(int key, float x, float y) {
        float[] movedTimes = times.clone();
        float low = key == 0 ? 0f : times[key - 1] + MIN_GAP;
        float high = key == times.length - 1 ? Float.POSITIVE_INFINITY : times[key + 1] - MIN_GAP;
        // ⚠️ Neighbours closer together than two gaps leave no room at all (low > high), and
        // clamping into an empty interval would put the key PAST its neighbour and throw out of the
        // constructor. A curve that tight can only come from a file, but a drag must not explode.
        movedTimes[key] = low > high ? times[key] : Math.max(low, Math.min(high, x));
        float[] plain = plainValues();
        plain[key] = y;
        return new BlendCurve(interp, movedTimes, plain);
    }

    /**
     * Adds a key at {@code (x, y)}, in x order.
     *
     * @return the curve with the key, or {@code this} when {@code x} lands on an existing key
     */
    public BlendCurve withKeyAdded(float x, float y) {
        int at = 0;
        while (at < times.length && times[at] < x) {
            at++;
        }
        if (at < times.length && times[at] - x < MIN_GAP) {
            return this;
        }
        if (at > 0 && x - times[at - 1] < MIN_GAP) {
            return this;
        }
        float[] newTimes = new float[times.length + 1];
        float[] newValues = new float[times.length + 1];
        float[] plain = plainValues();
        System.arraycopy(times, 0, newTimes, 0, at);
        System.arraycopy(plain, 0, newValues, 0, at);
        newTimes[at] = x;
        newValues[at] = y;
        System.arraycopy(times, at, newTimes, at + 1, times.length - at);
        System.arraycopy(plain, at, newValues, at + 1, times.length - at);
        return new BlendCurve(interp, newTimes, newValues);
    }

    /** Removes a key, or returns {@code this} when that would leave fewer than {@link #MIN_KEYS}. */
    public BlendCurve withKeyRemoved(int key) {
        if (times.length <= MIN_KEYS) {
            return this;
        }
        float[] newTimes = new float[times.length - 1];
        float[] newValues = new float[times.length - 1];
        float[] plain = plainValues();
        for (int i = 0, out = 0; i < times.length; i++) {
            if (i == key) {
                continue;
            }
            newTimes[out] = times[i];
            newValues[out] = plain[i];
            out++;
        }
        return new BlendCurve(interp, newTimes, newValues);
    }

    public BlendCurve withInterp(Interpolation mode) {
        return mode == interp ? this : new BlendCurve(mode, times, plainValues());
    }

    private float[] plainValues() {
        float[] plain = new float[times.length];
        for (int key = 0; key < times.length; key++) {
            plain[key] = keyValue(key);
        }
        return plain;
    }

    // ---- storage
    //
    // A packed String, which is how this project's node options already carry a list (a layered
    // blend's filters and masks, LayeredBlendPerBoneEditorNode). LDLib2's option types are
    // bool/float/int/String, so a list is a packed one of those or a custom type with a codec —
    // and a String cannot later "change type" and take an author's curve with it.

    /** {@code MODE|x,y;x,y;...} — {@link Float#toString} per number, which round-trips exactly. */
    public String encode() {
        StringBuilder packed = new StringBuilder(interp.name());
        packed.append('|');
        for (int key = 0; key < times.length; key++) {
            if (key > 0) {
                packed.append(';');
            }
            packed.append(times[key]).append(',').append(keyValue(key));
        }
        return packed.toString();
    }

    /**
     * Reads {@link #encode}'s form.
     *
     * @return {@code fallback} for anything it cannot read — a curve from a newer build, a
     *         truncated file, a hand-edited line. A blend shape is a look; refusing to play at all
     *         because one is malformed would be the worse failure.
     */
    public static BlendCurve parse(String packed, BlendCurve fallback) {
        if (packed == null || packed.isBlank()) {
            return fallback;
        }
        int split = packed.indexOf('|');
        if (split <= 0) {
            return fallback;
        }
        Interpolation mode;
        try {
            mode = Interpolation.valueOf(packed.substring(0, split).trim().toUpperCase(
                    java.util.Locale.ROOT));
        } catch (IllegalArgumentException malformed) {
            return fallback;
        }
        String[] keys = packed.substring(split + 1).split(";", -1);
        if (keys.length < MIN_KEYS) {
            return fallback;
        }
        float[] times = new float[keys.length];
        float[] values = new float[keys.length];
        float previous = Float.NEGATIVE_INFINITY;
        for (int key = 0; key < keys.length; key++) {
            int comma = keys[key].indexOf(',');
            if (comma <= 0) {
                return fallback;
            }
            try {
                times[key] = Float.parseFloat(keys[key].substring(0, comma).trim());
                values[key] = Float.parseFloat(keys[key].substring(comma + 1).trim());
            } catch (NumberFormatException malformed) {
                return fallback;
            }
            if (Float.isNaN(times[key]) || Float.isNaN(values[key])
                    || Float.isInfinite(times[key]) || times[key] <= previous
                    || times[key] < 0f) {
                // ⚠️ The negative check is not decoration: CurveSampling.validate THROWS on a
                // negative key time, and this method promises a fallback rather than an exception.
                // Without it, one hand-edited attr took the whole blueprint's compile down with it.
                return fallback;
            }
            previous = times[key];
        }
        return new BlendCurve(mode, times, values);
    }

    @Override
    public String toString() {
        return "BlendCurve[" + encode() + "]";
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof BlendCurve curve && interp == curve.interp
                && java.util.Arrays.equals(times, curve.times)
                && java.util.Arrays.equals(values, curve.values);
    }

    @Override
    public int hashCode() {
        // every field equals() looks at, or two curves through the same keys with different values
        // would share a bucket for no reason
        return (java.util.Arrays.hashCode(times) * 31 + java.util.Arrays.hashCode(values)) * 31
                + interp.hashCode();
    }
}
