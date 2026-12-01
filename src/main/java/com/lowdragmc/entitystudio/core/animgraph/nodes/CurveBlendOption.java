package com.lowdragmc.entitystudio.core.animgraph.nodes;

import java.util.Locale;

/**
 * How a {@link LayeredBlendPerBoneNode} combines the named curves its base and its layers play: Unreal's
 * {@code ECurveBlendOption}, every value, with its default.
 *
 * @implNote Unreal's {@code BlendCurves} ({@code AnimationRuntime.cpp:276-348}) over the base at weight 1 and each layer
 *     at its largest per-bone weight ({@code :2392-2411}); {@code Combine} / {@code CombinePreserved} /
 *     {@code UseMaxValue} / {@code UseMinValue} take a layer's value whole, whatever its weight
 *     ({@code AnimCurveTypes.h:835-913}).
 */
public enum CurveBlendOption {
    /** The last layer that plays a curve sets it, at its full value; the base keeps the ones no layer plays. */
    OVERRIDE,
    /** The base keeps every curve it plays; a layer only adds the ones nothing before it played. */
    DO_NOT_OVERRIDE,
    /** The base at 1 and each layer at its weight, divided by the sum of those weights. */
    NORMALIZE_BY_WEIGHT,
    /** The base at 1 plus each layer at its weight, not divided: a curve both play is summed. */
    BLEND_BY_WEIGHT,
    /** The base's curves only; the layers' are dropped. */
    USE_BASE_POSE,
    /** The largest value any of them plays. */
    USE_MAX_VALUE,
    /** The smallest value any of them plays. */
    USE_MIN_VALUE;

    public static final CurveBlendOption DEFAULT = OVERRIDE;

    /** Any case; blank or unknown is the default, so a graph written by a newer build still plays. */
    public static CurveBlendOption parse(String raw) {
        if (raw != null && !raw.isEmpty()) {
            try {
                return valueOf(raw.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // fall through to the default
            }
        }
        return DEFAULT;
    }
}
