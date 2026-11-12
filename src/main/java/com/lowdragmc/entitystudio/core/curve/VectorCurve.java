package com.lowdragmc.entitystudio.core.curve;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Three curves read together</b> — Unreal's {@code UCurveVector}: one {@link RichCurve} a component ({@code FloatCurves[3]}),
 * keyed apart if the author likes.
 */
public final class VectorCurve {

    public final RichCurve x;
    public final RichCurve y;
    public final RichCurve z;

    public VectorCurve() {
        this(new RichCurve(), new RichCurve(), new RichCurve());
    }

    private VectorCurve(RichCurve x, RichCurve y, RichCurve z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public boolean isEmpty() {
        return x.isEmpty() && y.isEmpty() && z.isEmpty();
    }

    /** Unreal's {@code GetVectorValue}: each component's curve at {@code time}, into {@code dest}. */
    public Vector3f eval(float time, Vector3f dest) {
        return dest.set(x.eval(time), y.eval(time), z.eval(time));
    }

    /**
     * Unreal's {@code UCurveBase::GetTimeRange} ({@code CurveBase.cpp:21-40}): from the earliest to the latest of the three — a
     * component with no keys counting as (0, 0), as there.
     */
    public RichCurve.Range timeRange() {
        RichCurve.Range rx = x.timeRange();
        RichCurve.Range ry = y.timeRange();
        RichCurve.Range rz = z.timeRange();
        return new RichCurve.Range(
                Math.min(rx.min(), Math.min(ry.min(), rz.min())), Math.max(rx.max(), Math.max(ry.max(), rz.max())));
    }

    public void set(VectorCurve other) {
        x.set(other.x);
        y.set(other.y);
        z.set(other.z);
    }

    public void write(ESStateOut out) {
        RichCurveCodec.write(out, x);
        RichCurveCodec.write(out, y);
        RichCurveCodec.write(out, z);
    }

    /**
     * @return null when one of the three is refused ({@link RichCurveCodec#read(ESStateIn)}) or their time ranges together are
     *         not one; all three are read first, so what follows is read as itself
     */
    @Nullable
    public static VectorCurve read(ESStateIn in) {
        RichCurve x = RichCurveCodec.read(in);
        RichCurve y = RichCurveCodec.read(in);
        RichCurve z = RichCurveCodec.read(in);
        if (x == null || y == null || z == null) {
            return null;
        }
        VectorCurve curve = new VectorCurve(x, y, z);
        RichCurve.Range range = curve.timeRange();
        // each component's range can be one while their union is not
        return Float.isFinite(range.max() - range.min()) ? curve : null;
    }

    @Override
    public boolean equals(Object o) {
        return this == o
                || o instanceof VectorCurve other && x.equals(other.x) && y.equals(other.y) && z.equals(other.z);
    }

    @Override
    public int hashCode() {
        return (x.hashCode() * 31 + y.hashCode()) * 31 + z.hashCode();
    }

    @Override
    public String toString() {
        return "VectorCurve[" + x + ", " + y + ", " + z + "]";
    }
}
