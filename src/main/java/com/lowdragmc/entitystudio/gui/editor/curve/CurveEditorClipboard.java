package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Keys on the clipboard</b> — Unreal's {@code UCurveEditorCopyBuffer} with one {@code UCurveEditorCopyableCurveKeys}
 * ({@code CurveEditorCopyBuffer.h}), as text: each key's position and the attributes it was given, and where the earliest
 * was ({@code TimeOffset}) when the keys were stored from 0, or that they are where they were ({@code bAbsolutePosition}).
 */
final class CurveEditorClipboard {

    private static final String MARK = "es_curve_keys";

    /**
     * @param positions each {@code {time, value}}; the time a double, as Unreal's {@code FKeyPosition}, so that a key copied
     *                  from 0 and put back at its offset is at its own float time again
     */
    record Buffer(
            List<double[]> positions,
            List<CurveEditorModel.KeyAttributes> attributes,
            double timeOffset,
            boolean absolute) {}

    private CurveEditorClipboard() {}

    static String write(Buffer buffer) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(MARK, true);
        tag.putDouble("offset", buffer.timeOffset());
        tag.putBoolean("absolute", buffer.absolute());
        ListTag keys = new ListTag();
        for (int i = 0; i < buffer.positions().size(); i++) {
            CompoundTag key = new CompoundTag();
            key.putDouble("t", buffer.positions().get(i)[0]);
            key.putFloat("v", (float) buffer.positions().get(i)[1]);
            CurveEditorModel.KeyAttributes attributes = buffer.attributes().get(i);
            if (attributes.interpMode != null) {
                key.putByte("i", (byte) attributes.interpMode.ordinal());
            }
            if (attributes.tangentMode != null) {
                key.putByte("m", (byte) attributes.tangentMode.ordinal());
            }
            if (attributes.tangentWeightMode != null) {
                key.putByte("w", (byte) attributes.tangentWeightMode.ordinal());
            }
            putIfSet(key, "at", attributes.arriveTangent);
            putIfSet(key, "lt", attributes.leaveTangent);
            putIfSet(key, "aw", attributes.arriveTangentWeight);
            putIfSet(key, "lw", attributes.leaveTangentWeight);
            keys.add(key);
        }
        tag.put("keys", keys);
        return tag.toString();
    }

    /** What {@link #write} wrote; null for anything else — someone else's text, no keys, a number that is none. */
    @Nullable
    static Buffer read(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            CompoundTag tag = TagParser.parseTag(text);
            if (!tag.getBoolean(MARK) || !tag.contains("keys", Tag.TAG_LIST)) {
                return null;
            }
            double offset = tag.getDouble("offset");
            ListTag keys = tag.getList("keys", Tag.TAG_COMPOUND);
            if (!Double.isFinite(offset) || keys.isEmpty() || keys.size() > RichCurveCodec.MAX_KEYS) {
                return null;
            }
            List<double[]> positions = new ArrayList<>(keys.size());
            List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>(keys.size());
            for (int i = 0; i < keys.size(); i++) {
                CompoundTag key = keys.getCompound(i);
                if (!key.contains("t", Tag.TAG_DOUBLE) || !key.contains("v", Tag.TAG_FLOAT)) {
                    return null;
                }
                double time = key.getDouble("t");
                float value = key.getFloat("v");
                if (!Double.isFinite(time) || !Float.isFinite(value)) {
                    return null;
                }
                CurveEditorModel.KeyAttributes read = new CurveEditorModel.KeyAttributes();
                read.interpMode = mode(key, "i", RichCurveInterpMode.values());
                read.tangentMode = mode(key, "m", RichCurveTangentMode.values());
                read.tangentWeightMode = mode(key, "w", RichCurveTangentWeightMode.values());
                read.arriveTangent = number(key, "at");
                read.leaveTangent = number(key, "lt");
                read.arriveTangentWeight = number(key, "aw");
                read.leaveTangentWeight = number(key, "lw");
                positions.add(new double[] {time, value});
                attributes.add(read);
            }
            return new Buffer(positions, attributes, offset, tag.getBoolean("absolute"));
        } catch (Exception notOurs) {
            return null;
        }
    }

    private static void putIfSet(CompoundTag tag, String name, @Nullable Float value) {
        if (value != null) {
            tag.putFloat(name, value);
        }
    }

    @Nullable
    private static <E extends Enum<E>> E mode(CompoundTag key, String name, E[] values) {
        if (!key.contains(name, Tag.TAG_BYTE)) {
            return null;
        }
        int ordinal = key.getByte(name);
        if (ordinal < 0 || ordinal >= values.length) {
            throw new IllegalArgumentException(name + " " + ordinal);
        }
        return values[ordinal];
    }

    @Nullable
    private static Float number(CompoundTag key, String name) {
        if (!key.contains(name, Tag.TAG_FLOAT)) {
            return null;
        }
        float value = key.getFloat(name);
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " " + value);
        }
        return value;
    }
}
