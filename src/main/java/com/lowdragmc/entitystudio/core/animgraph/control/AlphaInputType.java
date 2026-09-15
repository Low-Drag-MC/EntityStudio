package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * How a skeletal control's strength is driven — Unreal's {@code EAnimAlphaInputType}
 * ({@code Animation/InputScaleBias.h:277-282}), under Unreal's names.
 *
 * <p>Three because they answer three different questions an author asks. A number on a pin is the
 * ordinary case. A switch on a pin ("is the hand holding the rail") wants a timed fade so the arm
 * does not snap, which is {@link #Bool}'s blend in and out. And the weight of a foot's IK is
 * something the <b>animation</b> knows — the animator keyed a {@code FootIK} curve that is 1 while
 * the foot is planted and 0 while it swings — which is {@link #Curve}: the node reads a named curve
 * off the pose flowing into it and no wiring is needed at all.
 */
public enum AlphaInputType {
    /** A float on the {@code alpha} pin, through {@link SkeletalControlAlpha#alphaScaleBiasClamp} then {@link SkeletalControlAlpha#alphaScaleBias}. */
    Float,
    /** A switch on the {@code enabled} pin, faded by {@link SkeletalControlAlpha#alphaBoolBlend}. */
    Bool,
    /** The named curve {@link SkeletalControlAlpha#alphaCurveName}, through {@link SkeletalControlAlpha#alphaScaleBiasClamp}. */
    Curve
}
