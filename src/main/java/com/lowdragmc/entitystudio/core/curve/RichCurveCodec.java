package com.lowdragmc.entitystudio.core.curve;

import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A curve saved</b> — the one form a {@link RichCurve} takes wherever it is kept (doc 53): the nine fields of each of
 * Unreal's keys ({@code RichCurve.cpp:163-183}) as packed arrays, then its default value when set and its extrapolation when
 * not constant ({@link #writeCurve}); and that same compound as text ({@link #toText}) where only a string can be kept — an
 * animation graph node's option.
 */
public final class RichCurveCodec {

    /** More keys than this in a file is a broken or hostile file: what is read stops there. */
    public static final int MAX_KEYS = 1 << 16;

    /** A key on a state stream: its time, value and modes. */
    private static final int MIN_KEY_BYTES = 4 + 4 + 1;

    private RichCurveCodec() {}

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
                modes[i] = (byte) (key.interpMode.ordinal()
                        | key.tangentMode.ordinal() << 2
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

    /** {@link #readCurve(CompoundTag, RichCurve)} into a new curve. */
    public static RichCurve readCurve(@Nullable CompoundTag tag) {
        RichCurve curve = new RichCurve();
        readCurve(tag, curve);
        return curve;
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
            key.tangentWeightMode = enumAt(
                    RichCurveTangentWeightMode.values(), mode >> 5 & 0b11, RichCurveTangentWeightMode.WEIGHTED_NONE);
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
        curve.preInfinityExtrap = enumAt(
                RichCurveExtrapolation.values(),
                tag.contains("pre") ? tag.getByte("pre") : -1,
                RichCurveExtrapolation.CONSTANT);
        curve.postInfinityExtrap = enumAt(
                RichCurveExtrapolation.values(),
                tag.contains("post") ? tag.getByte("post") : -1,
                RichCurveExtrapolation.CONSTANT);
    }

    /** {@link #writeCurve} as text (SNBT), for where only a string is kept; empty for a curve of nothing. */
    public static String toText(RichCurve curve) {
        CompoundTag tag = writeCurve(curve);
        return tag.isEmpty() ? "" : tag.toString();
    }

    /** {@link #toText} read back; a curve of nothing for empty or broken text. */
    public static RichCurve fromText(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return new RichCurve();
        }
        try {
            return readCurve(TagParser.parseTag(text));
        } catch (CommandSyntaxException broken) {
            return new RichCurve();
        }
    }

    /**
     * A curve on a state stream (a layered move's, on the wire and in a save): its key count and whether any key has a
     * tangent or a weight that is not 0; then per key the time, value and modes ({@link #writeCurve}'s byte), and the
     * tangents and weights when there are any (a key's arrive tangent is read by the cubic segment before it, whatever its
     * own mode); then the default value when set and both extrapolations.
     */
    public static void write(ESStateOut out, RichCurve curve) {
        // no more than read takes back: past that the fields after the curve would be read out of its keys
        int count = Math.min(curve.numKeys(), MAX_KEYS);
        boolean anyTangent = false;
        boolean anyWeight = false;
        for (int i = 0; i < count; i++) {
            RichCurveKey key = curve.key(i);
            // by bits, so that a -0 comes back as -0
            anyTangent |=
                    Float.floatToRawIntBits(key.arriveTangent) != 0 || Float.floatToRawIntBits(key.leaveTangent) != 0;
            anyWeight |= Float.floatToRawIntBits(key.arriveTangentWeight) != 0
                    || Float.floatToRawIntBits(key.leaveTangentWeight) != 0;
        }
        out.varInt(count);
        out.i8((anyTangent ? 1 : 0) | (anyWeight ? 2 : 0));
        for (int i = 0; i < count; i++) {
            RichCurveKey key = curve.key(i);
            out.f32(key.time);
            out.f32(key.value);
            out.i8(key.interpMode.ordinal() | key.tangentMode.ordinal() << 2 | key.tangentWeightMode.ordinal() << 5);
            if (anyTangent) {
                out.f32(key.arriveTangent);
                out.f32(key.leaveTangent);
            }
            if (anyWeight) {
                out.f32(key.arriveTangentWeight);
                out.f32(key.leaveTangentWeight);
            }
        }
        boolean hasDefault = curve.defaultValue != RichCurve.UNSET;
        out.bool(hasDefault);
        if (hasDefault) {
            out.f32(curve.defaultValue);
        }
        out.i8(curve.preInfinityExtrap.ordinal());
        out.i8(curve.postInfinityExtrap.ordinal());
    }

    /**
     * @return null for a broken or hostile stream: a key count past {@link #MAX_KEYS} or past what the frame's bytes can hold
     *         (refused before anything is allocated), or a number that is not finite, or keys too far apart for their time
     *         range to be one — what reads the curve would turn any of these into a NaN velocity. A curve refused for its
     *         numbers is read to its end first, so what follows it is read as itself.
     */
    @Nullable
    public static RichCurve read(ESStateIn in) {
        int count = in.varInt();
        if (count < 0 || count > MAX_KEYS || count > in.remaining() / MIN_KEY_BYTES) {
            return null;
        }
        int present = in.i8();
        boolean anyTangent = (present & 1) != 0;
        boolean anyWeight = (present & 2) != 0;
        boolean finite = true;
        List<RichCurveKey> keys = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            RichCurveKey key = new RichCurveKey(in.f32(), in.f32());
            int mode = in.i8() & 0xFF;
            key.interpMode = enumAt(RichCurveInterpMode.values(), mode & 0b11, RichCurveInterpMode.LINEAR);
            key.tangentMode = enumAt(RichCurveTangentMode.values(), mode >> 2 & 0b111, RichCurveTangentMode.AUTO);
            key.tangentWeightMode = enumAt(
                    RichCurveTangentWeightMode.values(), mode >> 5 & 0b11, RichCurveTangentWeightMode.WEIGHTED_NONE);
            if (anyTangent) {
                key.arriveTangent = in.f32();
                key.leaveTangent = in.f32();
            }
            if (anyWeight) {
                key.arriveTangentWeight = in.f32();
                key.leaveTangentWeight = in.f32();
            }
            finite &= Float.isFinite(key.time)
                    && Float.isFinite(key.value)
                    && Float.isFinite(key.arriveTangent)
                    && Float.isFinite(key.leaveTangent)
                    && Float.isFinite(key.arriveTangentWeight)
                    && Float.isFinite(key.leaveTangentWeight);
            keys.add(key);
        }
        float defaultValue = in.bool() ? in.f32() : RichCurve.UNSET;
        RichCurveExtrapolation pre = enumAt(RichCurveExtrapolation.values(), in.i8(), RichCurveExtrapolation.CONSTANT);
        RichCurveExtrapolation post = enumAt(RichCurveExtrapolation.values(), in.i8(), RichCurveExtrapolation.CONSTANT);
        if (!finite || !Float.isFinite(defaultValue)) {
            return null;
        }
        keys.sort((a, b) -> Float.compare(a.time, b.time));
        if (count > 0 && !Float.isFinite(keys.getLast().time - keys.getFirst().time)) {
            return null;
        }
        RichCurve curve = new RichCurve();
        curve.loadKeys(keys);
        curve.defaultValue = defaultValue;
        curve.preInfinityExtrap = pre;
        curve.postInfinityExtrap = post;
        return curve;
    }

    private static float floatAt(int[] bits, int index) {
        return index < bits.length ? Float.intBitsToFloat(bits[index]) : 0.0f;
    }

    private static <E extends Enum<E>> E enumAt(E[] constants, int number, E fallback) {
        return number >= 0 && number < constants.length ? constants[number] : fallback;
    }
}
