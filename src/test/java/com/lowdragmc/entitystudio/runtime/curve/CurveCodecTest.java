package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Curves on disk</b> ({@link CurveCodec}) — a curve asset and a curve held in place, every field of every key — and which
 * curve a {@link RuntimeFloatCurve} reads (Unreal's {@code GetRichCurveConst}).
 */
class CurveCodecTest {

    private static RichCurveKey everyField() {
        RichCurveKey key = new RichCurveKey(0.5f, 2.0f, -1.5f, 3.0f, RichCurveInterpMode.CUBIC);
        key.tangentMode = RichCurveTangentMode.BREAK;
        key.tangentWeightMode = RichCurveTangentWeightMode.WEIGHTED_BOTH;
        key.arriveTangentWeight = 0.25f;
        key.leaveTangentWeight = 0.75f;
        return key;
    }

    private static void assertSameKeys(RichCurve expected, RichCurve actual) {
        assertEquals(expected.numKeys(), actual.numKeys());
        for (int i = 0; i < expected.numKeys(); i++) {
            RichCurveKey a = expected.key(i);
            RichCurveKey b = actual.key(i);
            assertTrue(a.isSame(b), "key " + i + ": " + a + " / " + b);
            assertEquals(a.arriveTangent, b.arriveTangent, "key " + i);
            assertEquals(a.leaveTangent, b.leaveTangent, "key " + i);
            assertEquals(a.arriveTangentWeight, b.arriveTangentWeight, "key " + i);
            assertEquals(a.leaveTangentWeight, b.leaveTangentWeight, "key " + i);
        }
    }

    @Test
    void anAssetComesBackWithEveryFieldOfEveryKey() {
        CurveFloat asset = new CurveFloat();
        RichCurve curve = asset.floatCurve;
        curve.addKey(-1.0f, 0.0f);
        curve.addKey(0.5f, 0.0f).set(everyField());
        curve.addKey(2.0f, 4.0f).interpMode = RichCurveInterpMode.CONSTANT;
        curve.defaultValue = 7.0f;
        curve.preInfinityExtrap = RichCurveExtrapolation.OSCILLATE;
        curve.postInfinityExtrap = RichCurveExtrapolation.CYCLE_WITH_OFFSET;
        asset.isEventCurve = true;

        CurveFloat read = CurveCodec.read(CurveCodec.write(asset));
        assertSameKeys(curve, read.floatCurve);
        assertEquals(7.0f, read.floatCurve.defaultValue);
        assertEquals(RichCurveExtrapolation.OSCILLATE, read.floatCurve.preInfinityExtrap);
        assertEquals(RichCurveExtrapolation.CYCLE_WITH_OFFSET, read.floatCurve.postInfinityExtrap);
        assertTrue(read.isEventCurve);
    }

    /** A new asset is Unreal's bare object: nothing written, and read back the same. */
    @Test
    void aNewAssetWritesNothingAndReadsBackNew() {
        CompoundTag written = CurveCodec.write(new CurveFloat());
        assertEquals(1, written.size(), "only the empty curve: " + written);
        assertTrue(written.getCompound("curve").isEmpty(), written.toString());
        CurveFloat read = CurveCodec.read(written);
        assertTrue(read.floatCurve.isEmpty());
        assertFalse(read.floatCurve.hasAnyData(), "no default value");
        assertEquals(RichCurveExtrapolation.CONSTANT, read.floatCurve.preInfinityExtrap);
        assertFalse(read.isEventCurve);
    }

    /** Read as saved — in order, two at one time as they were, tangents as they were and not worked out again. */
    @Test
    void keysAreReadInTheirSavedOrderWithTheirSavedTangents() {
        RichCurve curve = new RichCurve();
        curve.addKey(1.0f, 5.0f);
        curve.addKey(1.0f, 7.0f);
        curve.addKey(2.0f, 9.0f);
        // (1,7) (1,5) (2,9) — what adding at a taken time makes; read back with addKey it would come out (1,5) (1,7)
        RichCurveKey cubic = curve.key(1);
        cubic.interpMode = RichCurveInterpMode.CUBIC;
        cubic.leaveTangent = 40.0f;
        RichCurve read = new RichCurve();
        CurveCodec.readCurve(CurveCodec.writeCurve(curve), read);
        assertEquals(7.0f, read.key(0).value);
        assertEquals(5.0f, read.key(1).value);
        assertEquals(40.0f, read.key(1).leaveTangent, "an Auto key's tangent as saved, not worked out on reading");
    }

    /**
     * Packed arrays, not a compound a key: a dense Linear curve is its times and values alone — no modes, tangents or weights
     * written while all are the defaults — and comes back the same curve.
     */
    @Test
    void aDenseCurveIsWrittenAsItsTimesAndValuesAlone() {
        RichCurve curve = new RichCurve();
        for (int i = 0; i < 600; i++) {
            curve.addKey(i / 60f, (float) Math.sin(i / 60f));
        }
        CompoundTag tag = CurveCodec.writeCurve(curve);
        assertEquals(java.util.Set.of("t", "v"), tag.getAllKeys(), tag.getAllKeys().toString());
        RichCurve read = new RichCurve();
        CurveCodec.readCurve(tag, read);
        assertEquals(curve, read);
        // a key is two ints, where a compound a key was over forty bytes
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(bytes)) {
            tag.write(out);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        assertTrue(bytes.size() < 600 * 8 + 64, bytes.size() + " bytes");

        RichCurve every = new RichCurve();
        every.addKey(-1.0f, 0.0f);
        every.addKey(0.5f, 0.0f).set(everyField());
        every.key(0).leaveTangent = -0.0f;
        every.defaultValue = -3f;
        every.preInfinityExtrap = RichCurveExtrapolation.NONE;
        RichCurve back = new RichCurve();
        CurveCodec.readCurve(CurveCodec.writeCurve(every), back);
        assertEquals(every, back, "every field, a negative zero too");
    }

    /**
     * A broken file reads what it can, the safe way: as many keys as both times and values give, modes, tangents and weights
     * missing read as Linear / Auto / 0, a number Unreal has not got as the default, keys put back in time order.
     */
    @Test
    void aBrokenCurveReadsWhatItCan() {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("t", new int[]{Float.floatToRawIntBits(2f), Float.floatToRawIntBits(1f), Float.floatToRawIntBits(3f)});
        tag.putIntArray("v", new int[]{Float.floatToRawIntBits(20f), Float.floatToRawIntBits(10f)});
        tag.putByteArray("m", new byte[]{(byte) 0x7F});
        tag.putIntArray("at", new int[]{Float.floatToRawIntBits(5f)});
        tag.putByte("pre", (byte) 42);
        RichCurve read = new RichCurve();
        CurveCodec.readCurve(tag, read);
        assertEquals(2, read.numKeys(), "as far as the values go");
        assertEquals(1f, read.key(0).time, "in time order");
        assertEquals(10f, read.key(0).value);
        assertEquals(RichCurveInterpMode.LINEAR, read.key(0).interpMode, "no mode byte: Linear");
        assertEquals(RichCurveTangentMode.AUTO, read.key(0).tangentMode);
        RichCurveKey first = read.key(1);
        assertEquals(RichCurveInterpMode.NONE, first.interpMode, "0x7F: interp 3");
        assertEquals(RichCurveTangentMode.AUTO, first.tangentMode, "tangent 7: none such, the default");
        assertEquals(RichCurveTangentWeightMode.WEIGHTED_BOTH, first.tangentWeightMode, "weight 3");
        assertEquals(5f, first.arriveTangent);
        assertEquals(0f, read.key(0).arriveTangent, "past the tangents saved: 0");
        assertEquals(RichCurveExtrapolation.CONSTANT, read.preInfinityExtrap, "42: none such");
    }

    @Test
    void aCurveHeldInPlaceComesBackWithItsKeysAndTheAssetItNames() {
        RuntimeFloatCurve held = new RuntimeFloatCurve();
        held.editorCurveData.addKey(0.0f, 1.0f).set(everyField());
        held.externalCurve = AssetRef.of("estest:curve");
        RuntimeFloatCurve read = CurveCodec.readRuntime(CurveCodec.writeRuntime(held));
        assertSameKeys(held.editorCurveData, read.editorCurveData);
        assertEquals("estest:curve", read.externalCurve.ref());
        assertTrue(CurveCodec.writeRuntime(new RuntimeFloatCurve()).isEmpty(), "nothing held: nothing written");
        assertTrue(CurveCodec.readRuntime(new CompoundTag()).externalCurve.isEmpty());
    }

    /** Unreal's {@code GetRichCurveConst}: the asset's curve when named and found, else the drawn one — never nothing. */
    @Test
    void theNamedAssetIsReadWhenFoundElseTheDrawnCurve() {
        CurveFloat asset = new CurveFloat();
        ESAssets assets = ESAssets.builder().put(ESAssetKinds.CURVE, "estest:curve", asset).build();
        RuntimeFloatCurve held = new RuntimeFloatCurve();
        assertSame(held.editorCurveData, held.getRichCurveConst(assets), "none named");
        held.externalCurve = AssetRef.of("estest:curve");
        assertSame(asset.floatCurve, held.getRichCurveConst(assets), "named and found: even with no keys");
        assertSame(held.editorCurveData, held.getRichCurveConst(null), "no library");
        held.externalCurve = AssetRef.of("estest:missing");
        assertSame(held.editorCurveData, held.getRichCurveConst(assets), "not found");
    }

    @Test
    void aCopyHasCurvesOfItsOwn() {
        RuntimeFloatCurve held = new RuntimeFloatCurve();
        held.editorCurveData.addKey(0.0f, 1.0f);
        held.externalCurve = AssetRef.of("estest:curve");
        RuntimeFloatCurve copy = held.copy();
        copy.editorCurveData.key(0).value = 2.0f;
        assertEquals(1.0f, held.editorCurveData.key(0).value);
        assertEquals(held.externalCurve, copy.externalCurve);

        CurveFloat asset = new CurveFloat();
        asset.floatCurve.addKey(0.0f, 1.0f);
        asset.isEventCurve = true;
        CurveFloat assetCopy = asset.copy();
        assetCopy.floatCurve.key(0).value = 3.0f;
        assertEquals(1.0f, asset.getFloatValue(0.0f));
        assertTrue(assetCopy.isEventCurve);
    }
}
