package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;

/**
 * The curves a layered move carries, on the wire and on disk — each behind a presence bit.
 *
 * <p>The bit rather than an empty value for the reason {@link LayeredMove#writeBase} gives about
 * {@link FinishVelocity}: a move goes out on a channel that resends whenever any byte changes, and the
 * common move has no curve at all.
 */
final class MoveCurves {

    private MoveCurves() {
    }

    static void write(ESStateOut out, @Nullable BlendCurve curve) {
        out.bool(curve != null);
        if (curve != null) {
            out.utf(curve.encode());
        }
    }

    @Nullable
    static BlendCurve readBlend(ESStateIn in) {
        return in.bool() ? BlendCurve.parse(in.utf(), BlendCurve.LINEAR) : null;
    }

    static void write(ESStateOut out, @Nullable VectorCurve curve) {
        out.bool(curve != null);
        if (curve != null) {
            curve.write(out);
        }
    }

    @Nullable
    static VectorCurve readVector(ESStateIn in) {
        return in.bool() ? VectorCurve.read(in) : null;
    }
}
