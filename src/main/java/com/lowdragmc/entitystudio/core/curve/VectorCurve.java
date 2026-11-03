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

    public final RichCurve x = new RichCurve();
    public final RichCurve y = new RichCurve();
    public final RichCurve z = new RichCurve();

    /** Whether none of the three has anything to say. */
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
        return new RichCurve.Range(Math.min(rx.min(), Math.min(ry.min(), rz.min())),
                Math.max(rx.max(), Math.max(ry.max(), rz.max())));
    }

    public void set(VectorCurve other) {
        x.set(other.x);
        y.set(other.y);
        z.set(other.z);
    }

    /** The three curves on a state stream — {@link RichCurveCodec#write(ESStateOut, RichCurve)} each. */
    public void write(ESStateOut out) {
        RichCurveCodec.write(out, x);
        RichCurveCodec.write(out, y);
        RichCurveCodec.write(out, z);
    }

    /** @return the curve, or null when one of the three is not — see {@link RichCurveCodec#read(ESStateIn)} */
    @Nullable
    public static VectorCurve read(ESStateIn in) {
        VectorCurve curve = new VectorCurve();
        for (RichCurve component : new RichCurve[]{curve.x, curve.y, curve.z}) {
            RichCurve read = RichCurveCodec.read(in);
            if (read == null) {
                return null;
            }
            component.set(read);
        }
        return curve;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof VectorCurve other && x.equals(other.x) && y.equals(other.y) && z.equals(other.z);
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
