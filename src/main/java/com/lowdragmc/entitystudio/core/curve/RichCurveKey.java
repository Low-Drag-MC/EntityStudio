package com.lowdragmc.entitystudio.core.curve;

/**
 * <b>One key of a {@link RichCurve}</b> — Unreal's {@code FRichCurveKey} ({@code RichCurve.h:79-172}): where it is, its value,
 * how it goes on to the next key, and its tangents. A key is its own handle: a curve's operations take the key, and a key moved
 * in time ({@link RichCurve#setKeyTime}) stays the same key — Unreal's {@code FKeyHandle}, which survives the re-sort.
 *
 * <p>Tangents are value per unit of time (a cubic's control point is a third of the segment along them); weights are lengths in
 * (time, value), read only on the sides {@link #tangentWeightMode} names.
 */
public final class RichCurveKey {

    /** How the curve goes from this key to the next. */
    public RichCurveInterpMode interpMode = RichCurveInterpMode.LINEAR;
    /** How the tangents are set when cubic. */
    public RichCurveTangentMode tangentMode = RichCurveTangentMode.AUTO;
    /** Which tangents are weighted. */
    public RichCurveTangentWeightMode tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_NONE;

    public float time;
    public float value;
    /** The arriving tangent, when the previous key is cubic. */
    public float arriveTangent;
    /** The arriving tangent's length, when weighted. */
    public float arriveTangentWeight;
    /** The leaving tangent, when cubic. */
    public float leaveTangent;
    /** The leaving tangent's length, when weighted. */
    public float leaveTangentWeight;

    /** Unreal's default: at 0, value 0, Linear, Auto, not weighted. */
    public RichCurveKey() {}

    /** Unreal's {@code FRichCurveKey(Time, Value)}: Linear, Auto, not weighted, tangents 0. */
    public RichCurveKey(float time, float value) {
        this.time = time;
        this.value = value;
    }

    /** Unreal's {@code FRichCurveKey(Time, Value, Arrive, Leave, InterpMode)}: Auto, not weighted. */
    public RichCurveKey(
            float time, float value, float arriveTangent, float leaveTangent, RichCurveInterpMode interpMode) {
        this.time = time;
        this.value = value;
        this.arriveTangent = arriveTangent;
        this.leaveTangent = leaveTangent;
        this.interpMode = interpMode;
    }

    /** Another key with all of this one's fields. */
    public RichCurveKey copy() {
        RichCurveKey copy = new RichCurveKey();
        copy.set(this);
        return copy;
    }

    /** Takes all of {@code other}'s fields — Unreal's struct assignment. */
    public void set(RichCurveKey other) {
        interpMode = other.interpMode;
        tangentMode = other.tangentMode;
        tangentWeightMode = other.tangentWeightMode;
        time = other.time;
        value = other.value;
        arriveTangent = other.arriveTangent;
        arriveTangentWeight = other.arriveTangentWeight;
        leaveTangent = other.leaveTangent;
        leaveTangentWeight = other.leaveTangentWeight;
    }

    /**
     * Unreal's {@code FRichCurveKey ==} ({@code RichCurve.cpp:222-229}): time, value and the three modes, and the tangents only
     * when cubic; the weights are not compared. Not {@code equals}: a key is a handle, compared by identity.
     */
    public boolean isSame(RichCurveKey other) {
        return time == other.time
                && value == other.value
                && interpMode == other.interpMode
                && tangentMode == other.tangentMode
                && tangentWeightMode == other.tangentWeightMode
                && (interpMode != RichCurveInterpMode.CUBIC
                        || (arriveTangent == other.arriveTangent && leaveTangent == other.leaveTangent));
    }

    @Override
    public String toString() {
        return "(" + time + ", " + value + " " + interpMode + ")";
    }
}
