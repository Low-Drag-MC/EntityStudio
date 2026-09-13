package com.lowdragmc.entitystudio.core.clip;

/**
 * The keyframe sampling core: interval search plus the three glTF interpolation modes, over a
 * packed {@code (times, values)} pair of any component count.
 *
 * <p>Extracted because there are now three kinds of curve — a {@link Track}, which is one joint's
 * 3- or 4-component channel, a {@link ClipCurve}, which is one named float, and
 * {@code montage.BlendCurve}, which is a blend's drawn shape. They carry different data and mean
 * different things, but "where does {@code t} sit between the keys" and "what does a CUBICSPLINE
 * segment evaluate to" are the same question for all of them, and a second copy of a Hermite basis
 * is the copy that drifts.
 *
 * <p>Static, and {@code public} for that third one, which lives in another package: this is
 * arithmetic over arrays the callers already own, so it allocates nothing and has nothing to be an
 * instance of.
 */
public final class CurveSampling {

    private CurveSampling() {
    }

    /**
     * The invariants every sampler here trusts and therefore does not re-check: at least one key,
     * no negative times, strictly ascending times, and a value count matching the interpolation.
     *
     * @param what what to name in the exception — a track's {@code joint/path}, a curve's name
     */
    public static void validate(String what, float[] times, float[] values, Interpolation interp, int comp) {
        if (times.length == 0) {
            throw new IllegalArgumentException("no keyframes: " + what);
        }
        if (times[0] < 0) {
            throw new IllegalArgumentException("negative key time in " + what);
        }
        for (int i = 1; i < times.length; i++) {
            if (times[i] <= times[i - 1]) {
                throw new IllegalArgumentException("key times not strictly ascending in " + what
                        + " at index " + i);
            }
        }
        int expected = times.length * comp * (interp == Interpolation.CUBIC ? 3 : 1);
        if (values.length != expected) {
            throw new IllegalArgumentException("value count " + values.length + " != expected " + expected
                    + " in " + what);
        }
    }

    /**
     * Samples into {@code out[0..comp)}, holding the end keys outside the key range.
     *
     * @param cursorHint the interval index this returned last time, or {@code -1}
     * @return the interval index to hand back next time
     */
    public static int sample(float[] times, float[] values, Interpolation interp, int comp,
                             float t, int cursorHint, float[] out) {
        int last = times.length - 1;
        if (t <= times[0]) {
            readValue(values, 0, comp, interp, out);
            return 0;
        }
        if (t >= times[last]) {
            readValue(values, last, comp, interp, out);
            return Math.max(0, last - 1);
        }
        return interpolate(times, values, interp, comp, t, cursorHint, out);
    }

    /**
     * The inside-the-range half of {@link #sample}: find the segment and evaluate it.
     *
     * <p>Separate because {@link Track} does something of its own afterwards (re-normalising a
     * rotation) that only applies when a segment was actually evaluated.
     *
     * <p>The caller guarantees {@code times[0] < t < times[last]}.
     */
    static int interpolate(float[] times, float[] values, Interpolation interp, int comp,
                           float t, int cursorHint, float[] out) {
        int i = findInterval(times, t, cursorHint);
        switch (interp) {
            case STEP -> readValue(values, i, comp, interp, out);
            case LINEAR -> lerp(values, i, i + 1, (t - times[i]) / (times[i + 1] - times[i]), comp, out);
            case CUBIC -> hermite(times, values, i, t, comp, out);
        }
        return i;
    }

    /** Finds i with {@code times[i] <= t < times[i+1]}; caller guarantees t is inside the key range. */
    static int findInterval(float[] times, float t, int cursorHint) {
        int lastInterval = times.length - 2;
        int i = cursorHint;
        if (i >= 0 && i <= lastInterval && times[i] <= t) {
            // sequential playback: advance at most a few steps before falling back to binary search
            for (int step = 0; step < 3 && i <= lastInterval; step++) {
                if (t < times[i + 1]) {
                    return i;
                }
                i++;
            }
        }
        int lo = 0;
        int hi = times.length - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** A key's value, skipping past the in-tangent when the layout is CUBIC's {@code (in, value, out)}. */
    static void readValue(float[] values, int key, int comp, Interpolation interp, float[] out) {
        int base = interp == Interpolation.CUBIC ? key * comp * 3 + comp : key * comp;
        for (int c = 0; c < comp; c++) {
            out[c] = values[base + c];
        }
    }

    static void lerp(float[] values, int k0, int k1, float alpha, int comp, float[] out) {
        int b0 = k0 * comp;
        int b1 = k1 * comp;
        for (int c = 0; c < comp; c++) {
            out[c] = values[b0 + c] + (values[b1 + c] - values[b0 + c]) * alpha;
        }
    }

    /** glTF CUBICSPLINE Hermite: m0 = td * outTangent(k), m1 = td * inTangent(k+1). */
    static void hermite(float[] times, float[] values, int k, float t, int comp, float[] out) {
        int stride = comp * 3;
        float t0 = times[k];
        float t1 = times[k + 1];
        float td = t1 - t0;
        float s = (t - t0) / td;
        float s2 = s * s;
        float s3 = s2 * s;
        float h00 = 2 * s3 - 3 * s2 + 1;
        float h10 = s3 - 2 * s2 + s;
        float h01 = -2 * s3 + 3 * s2;
        float h11 = s3 - s2;
        int b0 = k * stride;
        int b1 = (k + 1) * stride;
        for (int c = 0; c < comp; c++) {
            float p0 = values[b0 + comp + c];
            float m0 = values[b0 + 2 * comp + c];  // out tangent of k (per second)
            float p1 = values[b1 + comp + c];
            float m1 = values[b1 + c];             // in tangent of k+1 (per second)
            out[c] = h00 * p0 + h10 * td * m0 + h01 * p1 + h11 * td * m1;
        }
    }
}
