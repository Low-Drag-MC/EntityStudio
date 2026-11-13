package com.lowdragmc.entitystudio.runtime.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Library curves on disk: a curve in the curve library is {@code <name>.es_curve.nbt}, holding its curve in the one
 * form curves are saved in ({@link RichCurveCodec}) and Unreal's event-curve flag.
 */
public final class CurveCodec {

    /** The file type; the library's file provider names files after it. */
    public static final String TYPE = "es_curve";

    private CurveCodec() {}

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
