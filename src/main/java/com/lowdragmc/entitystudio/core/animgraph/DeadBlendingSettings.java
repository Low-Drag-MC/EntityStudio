package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What an author sets on a Dead Blending node besides its default blend profile and its filters — Unreal's
 * {@code FAnimNode_DeadBlending} ({@code AnimNode_DeadBlending.h:51–166}) under Unreal's names and defaults, with one
 * change of unit: lengths are in blocks, so the translation speed limit is Unreal's 500 cm/s as 5 blocks/s.
 *
 * <p>Not here, for the reasons {@link InertializationSettings} gives: {@code bForwardRequestsThroughSkippedCachedPoseNodes}
 * and {@code Tag}; nor the editor-only {@code bShowExtrapolations}.
 */
public final class DeadBlendingSettings {

    /** Unreal's {@code bAlwaysUseDefaultBlendSettings}: every request blends for the defaults below, not its own. */
    @Configurable(
            name = "es.dead_blending.always_use_default_blend_settings",
            tips = "es.dead_blending.always_use_default_blend_settings.tips")
    public boolean alwaysUseDefaultBlendSettings = false;

    /** Unreal's {@code DefaultBlendDuration}, read only with the flag above. */
    @Configurable(
            name = "es.dead_blending.default_blend_duration",
            tips = "es.dead_blending.default_blend_duration.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float defaultBlendDuration = 0.25f;

    /** Unreal's {@code DefaultBlendMode}, default {@code UE::Anim::DefaultBlendOption} — Hermite cubic. */
    @Configurable(name = "es.dead_blending.default_blend_mode", tips = "es.dead_blending.default_blend_mode.tips")
    public AlphaBlendOption defaultBlendMode = AlphaBlendOption.DEFAULT;

    /** Unreal's {@code DefaultCustomBlendCurve}: what a {@code Custom} blend mode follows. */
    @Configurable(
            name = "es.dead_blending.default_custom_blend_curve",
            tips = "es.dead_blending.default_custom_blend_curve.tips")
    public RichCurve defaultCustomBlendCurve = new RichCurve();

    /** Unreal's {@code BlendTimeMultiplier}: every request's duration times this. */
    @Configurable(name = "es.dead_blending.blend_time_multiplier", tips = "es.dead_blending.blend_time_multiplier.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float blendTimeMultiplier = 1f;

    /** Unreal's {@code bLinearlyInterpolateScales}; off, scales move exponentially. */
    @Configurable(
            name = "es.dead_blending.linearly_interpolate_scales",
            tips = "es.dead_blending.linearly_interpolate_scales.tips")
    public boolean linearlyInterpolateScales = false;

    /** Unreal's {@code ExtrapolationHalfLife}. */
    @Configurable(
            name = "es.dead_blending.extrapolation_half_life",
            tips = "es.dead_blending.extrapolation_half_life.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float extrapolationHalfLife = 1f;

    /** Unreal's {@code ExtrapolationHalfLifeMin}. */
    @Configurable(
            name = "es.dead_blending.extrapolation_half_life_min",
            tips = "es.dead_blending.extrapolation_half_life_min.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.01)
    public float extrapolationHalfLifeMin = 0.05f;

    /** Unreal's {@code ExtrapolationHalfLifeMax}. */
    @Configurable(
            name = "es.dead_blending.extrapolation_half_life_max",
            tips = "es.dead_blending.extrapolation_half_life_max.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float extrapolationHalfLifeMax = 1f;

    /** Unreal's {@code MaximumTranslationVelocity}, 500 cm/s there: blocks per second here. */
    @Configurable(
            name = "es.dead_blending.maximum_translation_velocity",
            tips = "es.dead_blending.maximum_translation_velocity.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    public float maximumTranslationVelocity = 5f;

    /** Unreal's {@code MaximumRotationVelocity}, degrees per second. */
    @Configurable(
            name = "es.dead_blending.maximum_rotation_velocity",
            tips = "es.dead_blending.maximum_rotation_velocity.tips")
    @ConfigNumber(
            range = {0, 3600},
            wheel = 10)
    public float maximumRotationVelocity = 360f;

    /** Unreal's {@code MaximumScaleVelocity}. */
    @Configurable(
            name = "es.dead_blending.maximum_scale_velocity",
            tips = "es.dead_blending.maximum_scale_velocity.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    public float maximumScaleVelocity = 4f;

    /** Unreal's {@code MaximumCurveVelocity}. */
    @Configurable(
            name = "es.dead_blending.maximum_curve_velocity",
            tips = "es.dead_blending.maximum_curve_velocity.tips")
    @ConfigNumber(
            range = {0, 1000},
            wheel = 5)
    public float maximumCurveVelocity = 100f;

    /** Unreal's {@code bResetOnBecomingRelevant}, on by default here as there. */
    @Configurable(
            name = "es.dead_blending.reset_on_becoming_relevant",
            tips = "es.dead_blending.reset_on_becoming_relevant.tips")
    public boolean resetOnBecomingRelevant = true;
}
