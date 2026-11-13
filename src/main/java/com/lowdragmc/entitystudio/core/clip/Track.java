package com.lowdragmc.entitystudio.core.clip;

/**
 * One animation curve: a single (jointName, path) channel of a {@link Clip}.
 *
 * <p>Joints are referenced by name (Unity-generic-style late binding); a {@link ClipBinding}
 * resolves names to indices of a concrete skeleton once at load time, so the sampling hot
 * path is pure index arithmetic.
 *
 * <p>Invariants trusted by sampling (the first two checked here):
 * <ul>
 *   <li>{@code times} is non-empty and strictly ascending, {@code times[0] >= 0};</li>
 *   <li>{@code values.length == keyCount * components} (STEP/LINEAR) or
 *       {@code keyCount * components * 3} (CUBIC: inTangent, value, outTangent per key);</li>
 *   <li>ROTATION keys are hemisphere-corrected at import time (adjacent dot >= 0) —
 *       sampling does not re-check.</li>
 * </ul>
 *
 * <p>The interval search and the three interpolation modes live in {@link CurveSampling}, shared
 * with {@link ClipCurve}.
 */
public final class Track {
    private final String jointName;
    private final TrackPath path;
    private final Interpolation interp;
    private final float[] times;
    private final float[] values;

    public Track(String jointName, TrackPath path, Interpolation interp, float[] times, float[] values) {
        CurveSampling.validate(jointName + "/" + path, times, values, interp, path.components());
        this.jointName = jointName;
        this.path = path;
        this.interp = interp;
        this.times = times.clone();
        this.values = values.clone();
    }

    public String jointName() {
        return jointName;
    }

    public TrackPath path() {
        return path;
    }

    public Interpolation interp() {
        return interp;
    }

    public int keyCount() {
        return times.length;
    }

    public float startTime() {
        return times[0];
    }

    public float endTime() {
        return times[times.length - 1];
    }

    public float[] copyTimes() {
        return times.clone();
    }

    public float[] copyValues() {
        return values.clone();
    }

    /**
     * Samples this track at time {@code t} (already loop-normalized/clamped by the caller)
     * into {@code out[0..components)}. An interpolated ROTATION is normalized.
     *
     * @param cursorHint last interval index returned for this track, or {@code -1};
     *                   sequential playback makes the lookup O(1)
     * @return the interval index to pass back as the next {@code cursorHint}
     */
    public int sample(float t, int cursorHint, float[] out) {
        int comp = path.components();
        int last = times.length - 1;
        // The two clamp cases hand back a stored key verbatim, without the re-normalise below:
        // a key is unit-length as it was authored, and a rotation only leaves the unit sphere by
        // being blended between two of them.
        if (t <= times[0]) {
            CurveSampling.readValue(values, 0, comp, interp, out);
            return 0;
        }
        if (t >= times[last]) {
            CurveSampling.readValue(values, last, comp, interp, out);
            return Math.max(0, last - 1);
        }
        int i = CurveSampling.interpolate(times, values, interp, comp, t, cursorHint, out);
        if (path == TrackPath.ROTATION) {
            normalize4(out);
        }
        return i;
    }

    private static void normalize4(float[] q) {
        float len = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (len < 1e-8f) {
            q[0] = 0;
            q[1] = 0;
            q[2] = 0;
            q[3] = 1;
        } else {
            float inv = 1f / len;
            q[0] *= inv;
            q[1] *= inv;
            q[2] *= inv;
            q[3] *= inv;
        }
    }
}
