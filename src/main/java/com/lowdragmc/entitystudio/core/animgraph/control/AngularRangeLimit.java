package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * One bone's angular range — Unreal's {@code FAngularRangeLimit} ({@code AnimNode_ApplyLimits.h}),
 * one row of an Apply Limits node's list.
 *
 * <p>The angles are degrees <b>away from the bind pose</b>, about X, then Y, then Z. Unreal's
 * vector means Yaw/Pitch/Roll in that order instead; see {@code AngularLimit} for why ours is
 * spelled the way {@code Modify Bone}'s rotation pin already is.
 */
public final class AngularRangeLimit {

    /** Unreal's {@code Bone}: the bone held inside the range. */
    @Configurable(name = "es.apply_limits.bone", tips = "es.apply_limits.bone.tips")
    public BoneName bone = BoneName.EMPTY;

    /** Unreal's {@code LimitMin}, degrees about X/Y/Z. −180 is "no limit that way". */
    @Configurable(name = "es.apply_limits.limit_min", tips = "es.apply_limits.limit_min.tips")
    public Vector3f limitMin = new Vector3f(-180f, -180f, -180f);

    /** Unreal's {@code LimitMax}. */
    @Configurable(name = "es.apply_limits.limit_max", tips = "es.apply_limits.limit_max.tips")
    public Vector3f limitMax = new Vector3f(180f, 180f, 180f);

    /**
     * Unreal's {@code AngularOffsets} entry: the whole range moved, so a limit can follow something.
     *
     * <p>⚠️ <b>A row here, a pin in Unreal.</b> Unreal exposes the offsets as an array pin, so a
     * graph can drive them per frame (a limit that opens as a door opens). Our pins are single
     * values and there is no array pin; an authored offset covers the static case, which is all
     * either of the shipped examples needs. Doc 36 §4 records the gap.
     */
    @Configurable(name = "es.apply_limits.offset", tips = "es.apply_limits.offset.tips")
    public Vector3f offset = new Vector3f();

    public static AngularRangeLimit parse(String text) {
        return SettingsRowCodec.parse(text, new AngularRangeLimit());
    }

    public static String write(AngularRangeLimit limit) {
        return SettingsRowCodec.write(limit);
    }

    public AngularRangeLimit copy() {
        return parse(write(this));
    }
}
