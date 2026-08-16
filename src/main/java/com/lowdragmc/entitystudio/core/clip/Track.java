package com.lowdragmc.entitystudio.core.clip;

/**
 * One animation curve: a single (jointName, path) channel of a {@link Clip}.
 *
 * <p>Joints are referenced by name (Unity-generic-style late binding); a {@link ClipBinding}
 * resolves names to indices of a concrete skeleton once at load time, so the sampling hot
 * path is pure index arithmetic.
 *
 * <p>Invariants (enforced here, trusted by sampling):
 * <ul>
 *   <li>{@code times} is non-empty and strictly ascending, {@code times[0] >= 0};</li>
 *   <li>{@code values.length == keyCount * components} (STEP/LINEAR) or
 *       {@code keyCount * components * 3} (CUBIC: inTangent, value, outTangent per key);</li>
 *   <li>ROTATION keys are hemisphere-corrected at import time (adjacent dot >= 0) —
 *       sampling does NOT re-check.</li>
 * </ul>
 */
public final class Track {
    private final String jointName;
    private final TrackPath path;
    private final Interpolation interp;
    private final float[] times;
    private final float[] values;

    public Track(String jointName, TrackPath path, Interpolation interp, float[] times, float[] values) {
        int comp = path.components();
        if (times.length == 0) throw new IllegalArgumentException("track has no keyframes: " + jointName + "/" + path);
        if (times[0] < 0) throw new IllegalArgumentException("negative key time in " + jointName + "/" + path);
        for (int i = 1; i < times.length; i++) {
            if (times[i] <= times[i - 1]) {
                throw new IllegalArgumentException("key times not strictly ascending in " + jointName + "/" + path
                        + " at index " + i);
            }
        }
        int expected = times.length * comp * (interp == Interpolation.CUBIC ? 3 : 1);
        if (values.length != expected) {
            throw new IllegalArgumentException("value count " + values.length + " != expected " + expected
                    + " in " + jointName + "/" + path);
        }
        this.jointName = jointName;
        this.path = path;
        this.interp = interp;
        this.times = times.clone();
        this.values = values.clone();
    }

    public String jointName() { return jointName; }
    public TrackPath path() { return path; }
    public Interpolation interp() { return interp; }
    public int keyCount() { return times.length; }
    public float startTime() { return times[0]; }
    public float endTime() { return times[times.length - 1]; }
    public float[] copyTimes() { return times.clone(); }
    public float[] copyValues() { return values.clone(); }

    /**
     * Samples this track at time {@code t} (already loop-normalized/clamped by the caller)
     * into {@code out[0..components)}. ROTATION output is normalized.
     *
     * @param cursorHint last interval index returned for this track, or {@code -1};
     *                   sequential playback makes the lookup O(1)
     * @return the interval index to pass back as the next {@code cursorHint}
     */
    public int sample(float t, int cursorHint, float[] out) {
        int comp = path.components();
        int last = times.length - 1;
        if (t <= times[0]) {
            readValue(0, comp, out);
            return 0;
        }
        if (t >= times[last]) {
            readValue(last, comp, out);
            return Math.max(0, last - 1);
        }
        int i = findInterval(t, cursorHint);
        switch (interp) {
            case STEP -> readValue(i, comp, out);
            case LINEAR -> {
                float alpha = (t - times[i]) / (times[i + 1] - times[i]);
                lerp(i, i + 1, alpha, comp, out);
            }
            case CUBIC -> hermite(i, t, comp, out);
        }
        if (path == TrackPath.ROTATION) {
            normalize4(out);
        }
        return i;
    }

    /** Finds i with {@code times[i] <= t < times[i+1]}; caller guarantees t is inside the key range. */
    private int findInterval(float t, int cursorHint) {
        int lastInterval = times.length - 2;
        int i = cursorHint;
        if (i >= 0 && i <= lastInterval && times[i] <= t) {
            // sequential playback: advance at most a few steps before falling back to binary search
            for (int step = 0; step < 3 && i <= lastInterval; step++) {
                if (t < times[i + 1]) return i;
                i++;
            }
        }
        int lo = 0, hi = times.length - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    private void readValue(int key, int comp, float[] out) {
        int base = interp == Interpolation.CUBIC ? key * comp * 3 + comp : key * comp;
        for (int c = 0; c < comp; c++) {
            out[c] = values[base + c];
        }
    }

    private void lerp(int k0, int k1, float alpha, int comp, float[] out) {
        int b0 = k0 * comp;
        int b1 = k1 * comp;
        for (int c = 0; c < comp; c++) {
            out[c] = values[b0 + c] + (values[b1 + c] - values[b0 + c]) * alpha;
        }
    }

    /** glTF CUBICSPLINE Hermite: m0 = td * outTangent(k), m1 = td * inTangent(k+1). */
    private void hermite(int k, float t, int comp, float[] out) {
        int stride = comp * 3;
        float t0 = times[k], t1 = times[k + 1];
        float td = t1 - t0;
        float s = (t - t0) / td;
        float s2 = s * s, s3 = s2 * s;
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

    private static void normalize4(float[] q) {
        float len = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (len < 1e-8f) {
            q[0] = 0; q[1] = 0; q[2] = 0; q[3] = 1;
        } else {
            float inv = 1f / len;
            q[0] *= inv; q[1] *= inv; q[2] *= inv; q[3] *= inv;
        }
    }
}
