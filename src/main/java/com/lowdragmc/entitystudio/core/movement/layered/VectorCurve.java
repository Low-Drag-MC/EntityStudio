package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.CurveSampling;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Three numbers along a move</b> — a {@code UCurveVector} as Unreal's layered moves read one:
 * sampled a fraction of the way across its own key range, not clamped
 * ({@code FLayeredMove_MoveTo::GetPathOffsetInWorldSpace}, {@code BasicLayeredMoves.cpp:409-426}).
 *
 * <p>One set of keys for the three, which is how a path is drawn — a key is a point on it. Unreal's
 * holds three float curves that may be keyed apart; one keyed at the union of their times is the same
 * path.
 *
 * <p>Keys in {@link CurveSampling}'s layout: three values per key, or {@code (in, value, out)} per
 * component per key for {@link Interpolation#CUBIC}. Immutable, so a move and its copy may share one.
 */
public final class VectorCurve {

    /** More keys than this off a wire or a disk is a bug or a hostile packet. */
    public static final int MAX_KEYS = 256;

    private final Interpolation interp;
    private final float[] times;
    private final float[] values;

    public VectorCurve(Interpolation interp, float[] times, float[] values) {
        this.interp = interp == null ? Interpolation.LINEAR : interp;
        if (!fits(times.length)) {
            throw new IllegalArgumentException("a vector curve takes 1 to " + MAX_KEYS + " keys, got "
                    + times.length);
        }
        CurveSampling.validate("vector curve", times, values, this.interp, 3);
        this.times = times.clone();
        this.values = values.clone();
    }

    /**
     * Whether a curve of this many keys can exist — the one rule, so that one that could not cross the
     * wire cannot be built either, and a count read off one is refused before anything is allocated.
     */
    private static boolean fits(int keys) {
        return keys >= 1 && keys <= MAX_KEYS;
    }

    /** The value a fraction of the way across the keys, into {@code dest}. Beyond them the ends hold. */
    public Vector3f valueAcross(float fraction, Vector3f dest) {
        float first = times[0];
        float last = times[times.length - 1];
        float[] out = new float[3];
        CurveSampling.sample(times, values, interp, 3, first + (last - first) * fraction, -1, out);
        return dest.set(out[0], out[1], out[2]);
    }

    public void write(ESStateOut out) {
        out.varInt(interp.ordinal());
        out.varInt(times.length);
        for (float time : times) {
            out.f32(time);
        }
        for (float value : values) {
            out.f32(value);
        }
    }

    /** @return the curve, or null when what was read is not one — see {@link #MAX_KEYS} */
    @Nullable
    public static VectorCurve read(ESStateIn in) {
        int ordinal = in.varInt();
        int keys = in.varInt();
        Interpolation[] modes = Interpolation.values();
        Interpolation interp = ordinal >= 0 && ordinal < modes.length ? modes[ordinal] : Interpolation.LINEAR;
        if (!fits(keys)) {
            return null;
        }
        float[] times = new float[keys];
        for (int i = 0; i < keys; i++) {
            times[i] = in.f32();
        }
        float[] values = new float[keys * 3 * (interp == Interpolation.CUBIC ? 3 : 1)];
        for (int i = 0; i < values.length; i++) {
            values[i] = in.f32();
        }
        try {
            return new VectorCurve(interp, times, values);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
