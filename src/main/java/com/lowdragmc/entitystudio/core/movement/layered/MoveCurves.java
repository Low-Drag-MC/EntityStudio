package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The curves a layered move carries: how a move reads one, and how it goes on the wire and on disk, each behind a
 * presence bit for the reason {@link LayeredMove#writeBase} gives about {@link FinishVelocity} (the common move has no
 * curve).
 *
 * <p>A move's curve stands for Unreal's curve asset pointer: null, or a curve with no keys, is no curve. Copies of the
 * move share it, so it is not edited while the move runs.
 */
final class MoveCurves {
    private MoveCurves() {}

    static boolean has(@Nullable RichCurve curve) {
        return curve != null && !curve.isEmpty();
    }

    static boolean has(@Nullable VectorCurve curve) {
        return curve != null && !curve.isEmpty();
    }

    /**
     * Unreal's {@code EvaluateFloatCurveAtFraction}: the curve a fraction of the way across its own keys, not clamped —
     * a path offset in blocks, a pace that overshoots, a height that dips are read as drawn.
     */
    static float across(RichCurve curve, float fraction) {
        RichCurve.Range range = curve.timeRange();
        return curve.eval(range.min() + (range.max() - range.min()) * fraction);
    }

    /** The same for three components, into {@code dest}. */
    static Vector3f across(VectorCurve curve, float fraction, Vector3f dest) {
        RichCurve.Range range = curve.timeRange();
        return curve.eval(range.min() + (range.max() - range.min()) * fraction, dest);
    }

    static void write(ESStateOut out, @Nullable RichCurve curve) {
        boolean present = has(curve);
        out.bool(present);
        if (present) {
            RichCurveCodec.write(out, curve);
        }
    }

    @Nullable
    static RichCurve readCurve(ESStateIn in) {
        return in.bool() ? RichCurveCodec.read(in) : null;
    }

    static void write(ESStateOut out, @Nullable VectorCurve curve) {
        boolean present = has(curve);
        out.bool(present);
        if (present) {
            curve.write(out);
        }
    }

    @Nullable
    static VectorCurve readVector(ESStateIn in) {
        return in.bool() ? VectorCurve.read(in) : null;
    }
}
