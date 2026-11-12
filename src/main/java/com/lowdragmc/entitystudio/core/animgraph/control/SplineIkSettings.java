package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a Spline IK node is told besides its two bones and its control points — Unreal's
 * {@code FAnimNode_SplineIK} ({@code AnimNode_SplineIK.h}), under Unreal's names.
 */
public final class SplineIkSettings {

    /** Unreal's {@code BoneAxis}: which of a bone's own axes runs down the chain. */
    @Configurable(name = "es.spline_ik.bone_axis", tips = "es.spline_ik.bone_axis.tips")
    public BoneAxis boneAxis = BoneAxis.X;

    /**
     * Unreal's {@code bAutoCalculateSpline}: one control point per bone.
     *
     * <p>Off, the chain is approximated by {@link #pointCount} points instead — fewer handles for
     * an author to move, and a smoother curve through a long chain.
     */
    @Configurable(name = "es.spline_ik.auto_calculate_spline", tips = "es.spline_ik.auto_calculate_spline.tips")
    public boolean autoCalculateSpline = true;

    /** Unreal's {@code PointCount}: how many control points when not auto-calculating. At least 2. */
    @Configurable(name = "es.spline_ik.point_count", tips = "es.spline_ik.point_count.tips")
    @ConfigNumber(
            range = {2, 32},
            wheel = 1)
    public int pointCount = 2;

    /** Unreal's {@code Roll}: a constant twist along the whole chain, degrees. */
    @Configurable(name = "es.spline_ik.roll", tips = "es.spline_ik.roll.tips")
    @ConfigNumber(
            range = {-360, 360},
            wheel = 1)
    @PinHiddenByDefault
    public float roll = 0f;

    /** Unreal's {@code TwistStart}: the twist at the start bone, degrees. */
    @Configurable(name = "es.spline_ik.twist_start", tips = "es.spline_ik.twist_start.tips")
    @ConfigNumber(
            range = {-360, 360},
            wheel = 1)
    @PinHiddenByDefault
    public float twistStart = 0f;

    /** Unreal's {@code TwistEnd}: the twist at the end bone, degrees. */
    @Configurable(name = "es.spline_ik.twist_end", tips = "es.spline_ik.twist_end.tips")
    @ConfigNumber(
            range = {-360, 360},
            wheel = 1)
    @PinHiddenByDefault
    public float twistEnd = 0f;

    /**
     * Unreal's {@code TwistBlend}, an {@code FAlphaBlend}'s option: how the twist is spread between the two ends.
     */
    @Configurable(name = "es.spline_ik.twist_blend", tips = "es.spline_ik.twist_blend.tips")
    public AlphaBlendOption twistBlend = AlphaBlendOption.LINEAR;

    /**
     * And that {@code FAlphaBlend}'s {@code CustomCurve}: what a {@link AlphaBlendOption#CUSTOM} twist blend follows —
     * drawn under Custom, where the option row offers it.
     */
    @Configurable(name = "es.spline_ik.twist_blend_curve", tips = "es.spline_ik.twist_blend_curve.tips")
    public RichCurve twistBlendCurve = new RichCurve();

    /**
     * Unreal's {@code Stretch}: 0 keeps every bone its authored length, 1 scales them so the chain
     * covers the whole curve.
     */
    @Configurable(name = "es.spline_ik.stretch", tips = "es.spline_ik.stretch.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @PinHiddenByDefault
    public float stretch = 0f;

    /** Unreal's {@code Offset}: how far along the curve the first bone starts, in blocks. */
    @Configurable(name = "es.spline_ik.offset", tips = "es.spline_ik.offset.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @PinHiddenByDefault
    public float offset = 0f;
}
