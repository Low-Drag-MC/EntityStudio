package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Curves on disk</b> — a curve asset is {@code <name>.es_curve.nbt} ({@link #write(CurveFloat)}); a curve held in place
 * ({@link RuntimeFloatCurve}) is saved inside whatever holds it. A curve is the nine fields of each of Unreal's keys
 * ({@code RichCurve.cpp:163-183}) as packed arrays ({@link #writeCurve}), then its default value when set and its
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

    /** More keys than this in a file is a broken or hostile file: what is read stops there. */
    public static final int MAX_KEYS = 1 << 16;

    /**
     * A curve as packed arrays, so that a dense one (an animation's) costs a few bytes a key: every key's time and value
     * ({@code t}, {@code v}, float bits), one byte of modes each ({@code m}, left out when all are Linear / Auto / unweighted),
     * the tangents ({@code at}, {@code lt}) and weights ({@code aw}, {@code lw}) only when any is not 0; then the default value
     * when set and the extrapolation when not constant. The modes are Unreal's numbers — its enums' order, which ours keep.
     */
    public static CompoundTag writeCurve(RichCurve curve) {
        CompoundTag tag = new CompoundTag();
        int count = curve.numKeys();
        if (count > 0) {
            int[] times = new int[count];
            int[] values = new int[count];
            byte[] modes = new byte[count];
            int[] arrive = new int[count];
            int[] leave = new int[count];
            int[] arriveWeight = new int[count];
            int[] leaveWeight = new int[count];
            boolean anyMode = false;
            boolean anyTangent = false;
            boolean anyWeight = false;
            for (int i = 0; i < count; i++) {
                RichCurveKey key = curve.key(i);
                times[i] = Float.floatToRawIntBits(key.time);
                values[i] = Float.floatToRawIntBits(key.value);
                modes[i] = (byte) (key.interpMode.ordinal() | key.tangentMode.ordinal() << 2
                        | key.tangentWeightMode.ordinal() << 5);
                arrive[i] = Float.floatToRawIntBits(key.arriveTangent);
                leave[i] = Float.floatToRawIntBits(key.leaveTangent);
                arriveWeight[i] = Float.floatToRawIntBits(key.arriveTangentWeight);
                leaveWeight[i] = Float.floatToRawIntBits(key.leaveTangentWeight);
                anyMode |= modes[i] != 0;
                anyTangent |= arrive[i] != 0 || leave[i] != 0;
                anyWeight |= arriveWeight[i] != 0 || leaveWeight[i] != 0;
            }
            tag.putIntArray("t", times);
            tag.putIntArray("v", values);
            if (anyMode) {
                tag.putByteArray("m", modes);
            }
            if (anyTangent) {
                tag.putIntArray("at", arrive);
                tag.putIntArray("lt", leave);
            }
            if (anyWeight) {
                tag.putIntArray("aw", arriveWeight);
                tag.putIntArray("lw", leaveWeight);
            }
        }
        if (curve.defaultValue != RichCurve.UNSET) {
            tag.putFloat("d", curve.defaultValue);
        }
        if (curve.preInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
            tag.putByte("pre", (byte) curve.preInfinityExtrap.ordinal());
        }
        if (curve.postInfinityExtrap != RichCurveExtrapolation.CONSTANT) {
            tag.putByte("post", (byte) curve.postInfinityExtrap.ordinal());
        }
        return tag;
    }

    /**
     * Reads {@code tag} into {@code curve}, its keys as they were saved — tangents and all, not worked out again (Unreal's
     * loading copies the key array as it is). What a broken file gets wrong is read the safe way: keys as far as both times and
     * values go (and no further than {@link #MAX_KEYS}), the missing modes, tangents and weights as Linear, Auto, 0; a mode
     * number Unreal has not got as the default; keys out of time order put in order, those sharing a time as they were.
     */
    public static void readCurve(@Nullable CompoundTag tag, RichCurve curve) {
        curve.reset();
        curve.defaultValue = RichCurve.UNSET;
        curve.preInfinityExtrap = RichCurveExtrapolation.CONSTANT;
        curve.postInfinityExtrap = RichCurveExtrapolation.CONSTANT;
        if (tag == null) {
            return;
        }
        int[] times = tag.getIntArray("t");
        int[] values = tag.getIntArray("v");
        byte[] modes = tag.getByteArray("m");
        int[] arrive = tag.getIntArray("at");
        int[] leave = tag.getIntArray("lt");
        int[] arriveWeight = tag.getIntArray("aw");
        int[] leaveWeight = tag.getIntArray("lw");
        int count = Math.min(MAX_KEYS, Math.min(times.length, values.length));
        List<RichCurveKey> keys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            RichCurveKey key = new RichCurveKey(Float.intBitsToFloat(times[i]), Float.intBitsToFloat(values[i]));
            int mode = i < modes.length ? modes[i] & 0xFF : 0;
            key.interpMode = enumAt(RichCurveInterpMode.values(), mode & 0b11, RichCurveInterpMode.LINEAR);
            key.tangentMode = enumAt(RichCurveTangentMode.values(), mode >> 2 & 0b111, RichCurveTangentMode.AUTO);
            key.tangentWeightMode = enumAt(RichCurveTangentWeightMode.values(), mode >> 5 & 0b11,
                    RichCurveTangentWeightMode.WEIGHTED_NONE);
            key.arriveTangent = floatAt(arrive, i);
            key.leaveTangent = floatAt(leave, i);
            key.arriveTangentWeight = floatAt(arriveWeight, i);
            key.leaveTangentWeight = floatAt(leaveWeight, i);
            keys.add(key);
        }
        // a stable sort: keys sharing a time stay in the saved order
        keys.sort((a, b) -> Float.compare(a.time, b.time));
        curve.loadKeys(keys);
        if (tag.contains("d", Tag.TAG_FLOAT)) {
            curve.defaultValue = tag.getFloat("d");
        }
        curve.preInfinityExtrap = enumAt(RichCurveExtrapolation.values(), tag.contains("pre") ? tag.getByte("pre") : -1,
                RichCurveExtrapolation.CONSTANT);
        curve.postInfinityExtrap = enumAt(RichCurveExtrapolation.values(), tag.contains("post") ? tag.getByte("post") : -1,
                RichCurveExtrapolation.CONSTANT);
    }

    private static float floatAt(int[] bits, int index) {
        return index < bits.length ? Float.intBitsToFloat(bits[index]) : 0.0f;
    }

    private static <E extends Enum<E>> E enumAt(E[] constants, int number, E fallback) {
        return number >= 0 && number < constants.length ? constants[number] : fallback;
    }
}
