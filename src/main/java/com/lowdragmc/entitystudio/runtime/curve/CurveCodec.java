package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Library curves on disk</b> — a curve in the curve library is {@code <name>.es_curve.nbt}: its curve in the one form a
 * curve is saved in ({@link RichCurveCodec}), and Unreal's event-curve flag.
 */
public final class CurveCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_curve";

    private CurveCodec() {
    }

    public static CompoundTag write(@Nullable CurveFloat asset) {
        CompoundTag tag = new CompoundTag();
        if (asset == null) {
            return tag;
        }
        tag.put("curve", RichCurveCodec.writeCurve(asset.floatCurve));
        if (asset.isEventCurve) {
            tag.putBoolean("event_curve", true);
        }
        return tag;
    }

    public static CurveFloat read(@Nullable CompoundTag tag) {
        CurveFloat asset = new CurveFloat();
        if (tag != null) {
            RichCurveCodec.readCurve(tag.getCompound("curve"), asset.floatCurve);
            asset.isEventCurve = tag.getBoolean("event_curve");
        }
        return asset;
    }
}
