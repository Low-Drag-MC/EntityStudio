package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * How a skeletal control's strength, or a Two Way Blend's alpha, is driven — Unreal's {@code EAnimAlphaInputType},
 * under Unreal's names.
 *
 * <p>A number on a pin is the ordinary case. A switch on a pin ("is the hand holding the rail") wants
 * a timed fade so the arm does not snap: {@link #Bool}'s blend in and out. And the weight of a foot's
 * IK is something the animation knows (a {@code FootIK} curve keyed 1 while the foot is planted, 0
 * while it swings): {@link #Curve} reads a named curve off the pose flowing in, with no wiring.
 */
public enum AlphaInputType {
    /** A float on the {@code alpha} pin, through {@link AlphaSettings#alphaScaleBiasClamp} then {@link AlphaSettings#alphaScaleBias}. */
    Float,
    /** A switch on the {@code enabled} pin, faded by {@link AlphaSettings#alphaBoolBlend}. */
    Bool,
    /** The named curve {@link AlphaSettings#alphaCurveName}, through {@link AlphaSettings#alphaScaleBiasClamp}. */
    Curve
}
