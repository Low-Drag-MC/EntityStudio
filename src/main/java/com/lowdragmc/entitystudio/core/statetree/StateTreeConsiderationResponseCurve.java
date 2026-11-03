package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.curve.ReadAsLinearWhenEmpty;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>What a consideration's 0..1 input scores</b> — Unreal's {@code FStateTreeConsiderationResponseCurve}
 * ({@code StateTreeCommonConsiderations.h:44-70}): a curve the input is read through; with no keys, the input itself.
 *
 * <p>The curve is held here, always (doc 53): Unreal's {@code FRuntimeFloatCurve} may name a curve asset to read instead; here a
 * library curve is copied in, not named.
 */
@StateTreeStruct
public final class StateTreeConsiderationResponseCurve {

    /** Unreal's {@code CurveInfo}, shown as "Curve". */
    @Configurable(name = "es.state_tree.property.curve")
    @ReadAsLinearWhenEmpty
    public RichCurve curveInfo = new RichCurve();

    /**
     * Unreal's {@code Evaluate}: the curve at {@code normalizedInput}, or {@code normalizedInput} itself when the curve has no
     * keys. Its default value never matters.
     */
    public float evaluate(float normalizedInput) {
        return curveInfo.isEmpty() ? normalizedInput : curveInfo.eval(normalizedInput);
    }
}
