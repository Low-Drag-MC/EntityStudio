package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A curve held in place, or a curve asset named</b> — Unreal's {@code FRuntimeFloatCurve} ({@code CurveFloat.h:11-27}): the
 * curve drawn where it is used ({@link #editorCurveData}), and a {@link CurveFloat} asset that, whenever it is set and
 * found, is read instead ({@link #externalCurve}). Setting the asset leaves the drawn curve as it was — saved, unread, and
 * back when the asset is cleared.
 *
 * <p>The asset is looked up each time it is read, as Unreal's object pointer reads whatever the asset is now: a saved edit to
 * it is what the next read gets.
 */
public final class RuntimeFloatCurve {

    /** Unreal's {@code EditorCurveData} — saved and read at run time despite the name, whenever there is no asset. */
    public final RichCurve editorCurveData = new RichCurve();
    /** Unreal's {@code ExternalCurve}: a {@link ESAssetKinds#CURVE} asset, or empty. */
    public AssetRef externalCurve = AssetRef.EMPTY;

    public RuntimeFloatCurve() {
    }

    /** Another with copies of the drawn keys and the same asset named. */
    public RuntimeFloatCurve copy() {
        RuntimeFloatCurve copy = new RuntimeFloatCurve();
        copy.editorCurveData.set(editorCurveData);
        copy.externalCurve = externalCurve;
        return copy;
    }

    /** The asset named, from {@code assets}, or null — none named, no library, or not found there. */
    @Nullable
    public CurveFloat externalCurve(@Nullable ESAssets assets) {
        if (externalCurve.isEmpty() || assets == null) {
            return null;
        }
        return assets.get(ESAssetKinds.CURVE, externalCurve.ref());
    }

    /**
     * The curve to read — Unreal's {@code GetRichCurveConst} ({@code CurveFloat.cpp:28-38}): the asset's when it is named and
     * found in {@code assets}, else the drawn one. Never null; not to be changed.
     */
    public RichCurve getRichCurveConst(@Nullable ESAssets assets) {
        CurveFloat external = externalCurve(assets);
        return external != null ? external.floatCurve : editorCurveData;
    }
}
