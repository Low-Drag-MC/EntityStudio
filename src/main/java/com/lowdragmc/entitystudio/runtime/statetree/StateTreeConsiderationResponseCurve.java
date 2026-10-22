package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStruct;
import com.lowdragmc.entitystudio.runtime.curve.RuntimeFloatCurve;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a consideration's 0..1 input scores</b> — Unreal's {@code FStateTreeConsiderationResponseCurve}
 * ({@code StateTreeCommonConsiderations.h:44-70}): a curve the input is read through; with no keys, the input itself.
 */
@StateTreeStruct
public final class StateTreeConsiderationResponseCurve {

    /** Unreal's {@code CurveInfo}, shown as "Curve". */
    @Configurable(name = "es.state_tree.property.curve")
    public RuntimeFloatCurve curveInfo = new RuntimeFloatCurve();

    /**
     * Unreal's {@code Evaluate}: the curve at {@code normalizedInput} — the asset's when it is named and found in
     * {@code assets} — or {@code normalizedInput} itself when that curve has no keys. Its default value never matters.
     */
    public float evaluate(float normalizedInput, @Nullable ESAssets assets) {
        RichCurve curve = curveInfo.getRichCurveConst(assets);
        return curve.isEmpty() ? normalizedInput : curve.eval(normalizedInput);
    }
}
