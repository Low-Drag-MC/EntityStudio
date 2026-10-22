package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Curves on disk</b> — a curve asset is {@code <name>.es_curve.nbt} ({@link #write(CurveFloat)}); a curve held in place
 * ({@link RuntimeFloatCurve}) is saved inside whatever holds it. A curve is its keys in order, each with the nine fields of
 * Unreal's key ({@code RichCurve.cpp:163-183}) — those at their defaults left out — then its default value when set and its
 * extrapolation when not constant.
 */
public final class CurveCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_curve";

    private CurveCodec() {
    }

    // ---- an asset ----

    public static CompoundTag write(@Nullable CurveFloat asset) {
        CompoundTag tag = new CompoundTag();
        if (asset == null) {
            return tag;
        }
        tag.put("curve", writeCurve(asset.floatCurve));
        if (asset.isEventCurve) {
            tag.putBoolean("event_curve", true);
        }
        return tag;
    }

    public static CurveFloat read(@Nullable CompoundTag tag) {
        CurveFloat asset = new CurveFloat();
        if (tag != null) {
            readCurve(tag.getCompound("curve"), asset.floatCurve);
            asset.isEventCurve = tag.getBoolean("event_curve");
        }
        return asset;
    }

    // ---- a curve held in place ----

    public static CompoundTag writeRuntime(@Nullable RuntimeFloatCurve curve) {
        CompoundTag tag = new CompoundTag();
        if (curve == null) {
            return tag;
        }
        CompoundTag drawn = writeCurve(curve.editorCurveData);
        if (!drawn.isEmpty()) {
            tag.put("curve", drawn);
        }
        if (!curve.externalCurve.isEmpty()) {
            tag.putString("external", curve.externalCurve.ref());
        }
        return tag;
    }

    public static RuntimeFloatCurve readRuntime(@Nullable CompoundTag tag) {
        RuntimeFloatCurve curve = new RuntimeFloatCurve();
        if (tag != null) {
            readCurve(tag.getCompound("curve"), curve.editorCurveData);
            curve.externalCurve = AssetRef.of(tag.getString("external"));
        }
        return curve;
    }

    // ---- a curve ----

    public static CompoundTag writeCurve(RichCurve curve) {
        CompoundTag tag = new CompoundTag();
        if (!curve.isEmpty()) {
            ListTag keys = new ListTag();
            for (RichCurveKey key : curve.keys()) {
                keys.add(writeKey(key));
            }
            tag.put("keys", keys);
        }
        if (curve.defaultValue != RichCurve.UNSET) {
            tag.putFloat("default", curve.defaultValue);
        }
        if (curve.preInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
            tag.putString("pre", curve.preInfinityExtrap.name());
        }
        if (curve.postInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
            tag.putString("post", curve.postInfinityExtrap.name());
        }
        return tag;
    }

    /**
     * Reads {@code tag} into {@code curve}, its keys as they were saved — in order, tangents and all, not worked out again
     * (Unreal's loading copies the key array as it is).
     */
    public static void readCurve(@Nullable CompoundTag tag, RichCurve curve) {
        curve.reset();
        curve.defaultValue = RichCurve.UNSET;
        curve.preInfinityExtrap = RichCurveExtrapolation.CONSTANT;
        curve.postInfinityExtrap = RichCurveExtrapolation.CONSTANT;
        if (tag == null) {
            return;
        }
        List<RichCurveKey> keys = new ArrayList<>();
        for (Tag row : tag.getList("keys", Tag.TAG_COMPOUND)) {
            keys.add(readKey((CompoundTag) row));
        }
        // in the saved order: keys sharing a time stay as they were
        curve.loadKeys(keys);
        if (tag.contains("default", Tag.TAG_FLOAT)) {
            curve.defaultValue = tag.getFloat("default");
        }
        curve.preInfinityExtrap = enumOf(RichCurveExtrapolation.class, tag.getString("pre"), RichCurveExtrapolation.CONSTANT);
        curve.postInfinityExtrap = enumOf(RichCurveExtrapolation.class, tag.getString("post"), RichCurveExtrapolation.CONSTANT);
    }

    private static CompoundTag writeKey(RichCurveKey key) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("time", key.time);
        tag.putFloat("value", key.value);
        if (key.interpMode != RichCurveInterpMode.LINEAR) {
            tag.putString("interp", key.interpMode.name());
        }
        if (key.tangentMode != RichCurveTangentMode.AUTO) {
            tag.putString("tangent", key.tangentMode.name());
        }
        if (key.tangentWeightMode != RichCurveTangentWeightMode.WEIGHTED_NONE) {
            tag.putString("weight", key.tangentWeightMode.name());
        }
        putIfSet(tag, "arrive", key.arriveTangent);
        putIfSet(tag, "arrive_weight", key.arriveTangentWeight);
        putIfSet(tag, "leave", key.leaveTangent);
        putIfSet(tag, "leave_weight", key.leaveTangentWeight);
        return tag;
    }

    private static RichCurveKey readKey(CompoundTag tag) {
        RichCurveKey key = new RichCurveKey(tag.getFloat("time"), tag.getFloat("value"));
        key.interpMode = enumOf(RichCurveInterpMode.class, tag.getString("interp"), RichCurveInterpMode.LINEAR);
        key.tangentMode = enumOf(RichCurveTangentMode.class, tag.getString("tangent"), RichCurveTangentMode.AUTO);
        key.tangentWeightMode = enumOf(RichCurveTangentWeightMode.class, tag.getString("weight"),
                RichCurveTangentWeightMode.WEIGHTED_NONE);
        key.arriveTangent = tag.getFloat("arrive");
        key.arriveTangentWeight = tag.getFloat("arrive_weight");
        key.leaveTangent = tag.getFloat("leave");
        key.leaveTangentWeight = tag.getFloat("leave_weight");
        return key;
    }

    private static void putIfSet(CompoundTag tag, String name, float value) {
        if (value != 0f) {
            tag.putFloat(name, value);
        }
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(name)) {
                return constant;
            }
        }
        return fallback;
    }
}
