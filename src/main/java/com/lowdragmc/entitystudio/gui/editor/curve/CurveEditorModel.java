package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every edit the curve asset editor makes goes through here</b> — Unreal's {@code FRichCurveEditorModel}
 * ({@code CurveEditor/Private/RichCurveEditorModel.cpp}) over one {@link RichCurve}: keys added by position and attributes,
 * removed, moved, given attributes (with Unreal's rules for what a tangent or a weight set by hand does to a key), the curve's
 * extrapolation, which interpolation a new key takes, and the points the curve is drawn through.
 */
public final class CurveEditorModel {

    /** Unreal's {@code FKeyAttributes}: each part present or not. */
    public static final class KeyAttributes {
        @Nullable
        public RichCurveInterpMode interpMode;

        @Nullable
        public RichCurveTangentMode tangentMode;

        @Nullable
        public RichCurveTangentWeightMode tangentWeightMode;

        @Nullable
        public Float arriveTangent;

        @Nullable
        public Float leaveTangent;

        @Nullable
        public Float arriveTangentWeight;

        @Nullable
        public Float leaveTangentWeight;

        public KeyAttributes interp(RichCurveInterpMode mode) {
            interpMode = mode;
            return this;
        }

        public KeyAttributes tangentMode(RichCurveTangentMode mode) {
            tangentMode = mode;
            return this;
        }

        public KeyAttributes weightMode(RichCurveTangentWeightMode mode) {
            tangentWeightMode = mode;
            return this;
        }

        public KeyAttributes arrive(float tangent) {
            arriveTangent = tangent;
            return this;
        }

        public KeyAttributes leave(float tangent) {
            leaveTangent = tangent;
            return this;
        }

        public KeyAttributes arriveWeight(float weight) {
            arriveTangentWeight = weight;
            return this;
        }

        public KeyAttributes leaveWeight(float weight) {
            leaveTangentWeight = weight;
            return this;
        }
    }

    /** What interpolation a new key takes — {@link #getInterpolationMode}. */
    public record InterpolationMode(RichCurveInterpMode interpMode, RichCurveTangentMode tangentMode) {}

    private static final float[] INTERP_TIMES = {0.25f, 0.5f, 0.6f};

    private final RichCurve curve;
    private final BooleanSupplier readOnly;

    public CurveEditorModel(RichCurve curve, BooleanSupplier readOnly) {
        this.curve = curve;
        this.readOnly = readOnly;
    }

    public RichCurve curve() {
        return curve;
    }

    /** Unreal's {@code IsReadOnly}: no position or attribute is changed. */
    public boolean isReadOnly() {
        return readOnly.getAsBoolean();
    }

    private static boolean isAuto(RichCurveTangentMode mode) {
        return mode == RichCurveTangentMode.AUTO || mode == RichCurveTangentMode.SMART_AUTO;
    }

    /**
     * Unreal's {@code GetKeyAttributes} ({@code RichCurveEditorModel.cpp:53-111}): the interpolation always; the arriving tangent
     * also when the previous key is cubic ({@code all}); for a key neither Constant nor Linear, its tangent mode, and — unless it
     * is automatic and {@code all} is off — both tangents, and for a cubic key its weight mode and, weighted, its weights.
     */
    public KeyAttributes keyAttributes(RichCurveKey key, boolean all) {
        KeyAttributes attributes = new KeyAttributes();
        int index = curve.indexOf(key);
        if (index < 0) {
            return attributes;
        }
        attributes.interpMode = key.interpMode;
        if (all && index > 0 && curve.key(index - 1).interpMode == RichCurveInterpMode.CUBIC) {
            attributes.arriveTangent = key.arriveTangent;
        }
        if (key.interpMode != RichCurveInterpMode.CONSTANT && key.interpMode != RichCurveInterpMode.LINEAR) {
            attributes.tangentMode = key.tangentMode;
            if (!all && isAuto(key.tangentMode)) {
                return attributes;
            }
            attributes.arriveTangent = key.arriveTangent;
            attributes.leaveTangent = key.leaveTangent;
            if (key.interpMode == RichCurveInterpMode.CUBIC) {
                attributes.tangentWeightMode = key.tangentWeightMode;
                if (key.tangentWeightMode != RichCurveTangentWeightMode.WEIGHTED_NONE) {
                    attributes.arriveTangentWeight = key.arriveTangentWeight;
                    attributes.leaveTangentWeight = key.leaveTangentWeight;
                }
            }
        }
        return attributes;
    }

    /**
     * Unreal's {@code AddKeys} ({@code RichCurveEditorModel.cpp:232-274}): each at its time with no tolerance —
     * {@code UpdateOrAddKey}, so a key already at exactly that time takes the value and is reused — then all of them given their
     * attributes in one go (which works the tangents out when an interpolation or mode is among them).
     *
     * @param positions each {@code {time, value}}
     */
    public List<RichCurveKey> addKeys(List<float[]> positions, List<KeyAttributes> attributes) {
        List<RichCurveKey> added = new ArrayList<>(positions.size());
        for (float[] position : positions) {
            added.add(curve.updateOrAddKey(position[0], position[1], 0.0f));
        }
        setKeyAttributes(added, attributes);
        return added;
    }

    /**
     * Unreal's {@code RemoveKeys} ({@code RichCurveEditorModel.cpp:290-317}): the value at {@code currentTime} read first, the
     * keys deleted (each working the tangents out), and — none left — that value made the curve's default.
     */
    public void removeKeys(Collection<RichCurveKey> keys, float currentTime) {
        float currentValue = curve.eval(currentTime);
        for (RichCurveKey key : keys) {
            if (curve.contains(key)) {
                curve.deleteKey(key);
            }
        }
        if (curve.numKeys() == 0) {
            curve.defaultValue = currentValue;
        }
    }

    /**
     * Unreal's {@code SetKeyPositions} ({@code RichCurveEditorModel.cpp:429-461}): each key's value, then its time
     * ({@code SetKeyTime}: the key kept); then the tangents worked out once.
     */
    public void setKeyPositions(List<RichCurveKey> keys, List<float[]> positions) {
        if (isReadOnly()) {
            return;
        }
        for (int i = 0; i < keys.size(); i++) {
            RichCurveKey key = keys.get(i);
            if (curve.contains(key)) {
                key.value = positions.get(i)[1];
                curve.setKeyTime(key, positions.get(i)[0]);
            }
        }
        curve.autoSetTangents();
    }

    /**
     * Unreal's {@code SetKeyAttributes} ({@code RichCurveEditorModel.cpp:481-630}), per key in this order: the interpolation;
     * the tangent mode (Auto drops the weights); the weight mode (weights first seeded from the tangents when there were none;
     * weighted, a key not User or Break becomes User); then each tangent and weight given — an automatic key becomes User, not
     * weighted, and a cubic key not Break has the other side set the same. The tangents are worked out at the end when an
     * interpolation or mode was among the changes.
     */
    public void setKeyAttributes(List<RichCurveKey> keys, List<KeyAttributes> attributes) {
        if (isReadOnly() || curve.numKeys() == 0) {
            return;
        }
        RichCurveKey firstKey = curve.firstKey();
        RichCurveKey lastKey = curve.lastKey();
        boolean autoSetTangents = false;
        for (int i = 0; i < keys.size(); i++) {
            RichCurveKey key = keys.get(i);
            int index = curve.indexOf(key);
            if (index < 0) {
                continue;
            }
            KeyAttributes set = attributes.size() == 1 ? attributes.getFirst() : attributes.get(i);
            if (set.interpMode != null) {
                key.interpMode = set.interpMode;
                autoSetTangents = true;
            }
            if (set.tangentMode != null) {
                key.tangentMode = set.tangentMode;
                if (key.tangentMode == RichCurveTangentMode.AUTO) {
                    key.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_NONE;
                }
                autoSetTangents = true;
            }
            if (set.tangentWeightMode != null) {
                if (key.tangentWeightMode == RichCurveTangentWeightMode.WEIGHTED_NONE) {
                    // weights from the tangents and the time to the neighbours: the plain cubic's handles
                    final float oneThird = 1.0f / 3.0f;
                    if (key != firstKey) {
                        final float x = key.time - curve.key(index - 1).time;
                        final float y = key.arriveTangent * x;
                        key.arriveTangentWeight = (float) Math.sqrt(x * x + y * y) * oneThird;
                    }
                    if (key != lastKey) {
                        final float x = curve.key(index + 1).time - key.time;
                        final float y = key.leaveTangent * x;
                        key.leaveTangentWeight = (float) Math.sqrt(x * x + y * y) * oneThird;
                    }
                }
                key.tangentWeightMode = set.tangentWeightMode;
                if (key.tangentWeightMode != RichCurveTangentWeightMode.WEIGHTED_NONE
                        && key.tangentMode != RichCurveTangentMode.USER
                        && key.tangentMode != RichCurveTangentMode.BREAK) {
                    key.tangentMode = RichCurveTangentMode.USER;
                }
            }
            if (set.arriveTangent != null) {
                makeUser(key);
                key.arriveTangent = set.arriveTangent;
                if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode != RichCurveTangentMode.BREAK) {
                    key.leaveTangent = key.arriveTangent;
                }
            }
            if (set.leaveTangent != null) {
                makeUser(key);
                key.leaveTangent = set.leaveTangent;
                if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode != RichCurveTangentMode.BREAK) {
                    key.arriveTangent = key.leaveTangent;
                }
            }
            if (set.arriveTangentWeight != null) {
                makeUser(key);
                key.arriveTangentWeight = set.arriveTangentWeight;
                if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode != RichCurveTangentMode.BREAK) {
                    key.leaveTangentWeight = key.arriveTangentWeight;
                }
            }
            if (set.leaveTangentWeight != null) {
                makeUser(key);
                key.leaveTangentWeight = set.leaveTangentWeight;
                if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode != RichCurveTangentMode.BREAK) {
                    key.arriveTangentWeight = key.leaveTangentWeight;
                }
            }
        }
        if (autoSetTangents) {
            curve.autoSetTangents();
        }
    }

    /** A tangent or weight set by hand on an Auto key: it becomes User, not weighted. */
    private static void makeUser(RichCurveKey key) {
        if (key.tangentMode == RichCurveTangentMode.AUTO) {
            key.tangentMode = RichCurveTangentMode.USER;
            key.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_NONE;
        }
    }

    /** Unreal's {@code SetCurveAttributes}: either extrapolation, when given. */
    public void setCurveAttributes(@Nullable RichCurveExtrapolation pre, @Nullable RichCurveExtrapolation post) {
        if (pre != null) {
            curve.preInfinityExtrap = pre;
        }
        if (post != null) {
            curve.postInfinityExtrap = post;
        }
    }

    /**
     * Unreal's {@code GetInterpolationMode} ({@code RichCurveEditorModel.cpp:795-847}): the last key before {@code time}, else
     * the first after; its interpolation, and its tangent mode when it has one and is cubic Auto (or Smart Auto) — otherwise the
     * defaults' mode; no keys, the defaults.
     */
    public InterpolationMode getInterpolationMode(
            double time, RichCurveInterpMode defaultInterp, RichCurveTangentMode defaultMode) {
        if (curve.isEmpty()) {
            return new InterpolationMode(defaultInterp, defaultMode);
        }
        RichCurveKey reference = null;
        for (RichCurveKey key : curve.keys()) {
            if (key.time < time) {
                reference = key;
            } else {
                if (reference == null) {
                    reference = key;
                }
                break;
            }
        }
        if (reference == null) {
            return new InterpolationMode(defaultInterp, defaultMode);
        }
        KeyAttributes attributes = keyAttributes(reference, true);
        RichCurveInterpMode interp = attributes.interpMode;
        RichCurveTangentMode mode = attributes.tangentMode != null ? attributes.tangentMode : defaultMode;
        if (interp == RichCurveInterpMode.CUBIC
                && mode != RichCurveTangentMode.AUTO
                && mode != RichCurveTangentMode.SMART_AUTO) {
            mode = defaultMode;
        }
        return new InterpolationMode(interp, mode);
    }

    /**
     * Unreal's {@code DrawCurve} ({@code RichCurveEditorModel.cpp:319-353}) with {@code RefineCurvePoints} (:115-155): the curve
     * at both edges of the view and at the keys inside it, segments split where a quarter, half or six tenths of the way along
     * is more than a pixel off the straight line, until none is — extrapolation and all, as the runtime reads it.
     *
     * @return each {@code {time, value}}
     */
    public List<double[]> drawCurve(double inputMin, double inputMax, double pixelsPerInput, double pixelsPerOutput) {
        double timeThreshold = Math.max(0.0001, 1.0 / pixelsPerInput);
        double valueThreshold = Math.max(0.0001, 1.0 / pixelsPerOutput);
        List<double[]> points = new ArrayList<>();
        points.add(new double[] {inputMin, curve.eval((float) inputMin)});
        for (RichCurveKey key : curve.keys()) {
            if (key.time > inputMin && key.time < inputMax) {
                points.add(new double[] {key.time, key.value});
            }
        }
        points.add(new double[] {inputMax, curve.eval((float) inputMax)});
        int oldSize;
        do {
            oldSize = points.size();
            refineCurvePoints(timeThreshold, valueThreshold, points);
        } while (oldSize != points.size());
        return points;
    }

    private void refineCurvePoints(double timeThreshold, double valueThreshold, List<double[]> points) {
        for (int index = 0; index < points.size() - 1; ++index) {
            double[] lower = points.get(index);
            double[] upper = points.get(index + 1);
            if (upper[0] - lower[0] >= timeThreshold) {
                boolean segmentIsLinear = true;
                double[][] evaluated = new double[INTERP_TIMES.length][];
                for (int i = 0; i < INTERP_TIMES.length; ++i) {
                    double evalTime = lower[0] + INTERP_TIMES[i] * (upper[0] - lower[0]);
                    float value = curve.eval((float) evalTime);
                    float linearValue = (float) (lower[1] + INTERP_TIMES[i] * (upper[1] - lower[1]));
                    if (segmentIsLinear) {
                        segmentIsLinear = Math.abs((double) value - linearValue) <= valueThreshold;
                    }
                    evaluated[i] = new double[] {evalTime, value};
                }
                if (!segmentIsLinear) {
                    for (int i = 0; i < evaluated.length; i++) {
                        points.add(index + 1 + i, evaluated[i]);
                    }
                    --index;
                }
            }
        }
    }
}
