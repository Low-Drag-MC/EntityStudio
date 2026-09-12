package com.lowdragmc.entitystudio.core.clip;

/**
 * What an additive clip's deltas are measured <b>from</b> — Unreal's {@code EAdditiveBasePoseType}
 * ({@code AnimEnums.h:49-62}, {@code UAnimSequence::RefPoseType}). Design doc 30 §2.2/§3.2.
 *
 * <p>⭐ Three of the four give a <b>constant</b> base pose, so the delta needs one extra sample per
 * frame only for {@link #ANIM_SCALED} — see {@link AdditiveSampler}.
 */
public enum AdditiveBasePose {
    /** The rig's bind pose. Unreal's {@code ABPT_RefPose}, and the default. */
    REF_POSE(false, false),
    /**
     * Another clip sampled at the <b>same normalized time</b> ({@code base.duration × t / duration}).
     * Unreal's {@code ABPT_AnimScaled} ({@code AnimSequence.cpp:1943-1954}) — for "this is the walk,
     * but leaning", where the base moves with the clip.
     */
    ANIM_SCALED(true, false),
    /** One frame of another clip. Unreal's {@code ABPT_AnimFrame}. */
    ANIM_FRAME(true, true),
    /** One frame of this clip itself. Unreal's {@code ABPT_LocalAnimFrame}. */
    LOCAL_ANIM_FRAME(false, true);

    private final boolean needsBaseClip;
    private final boolean needsFrame;

    AdditiveBasePose(boolean needsBaseClip, boolean needsFrame) {
        this.needsBaseClip = needsBaseClip;
        this.needsFrame = needsFrame;
    }

    /** Whether {@link AdditiveSettings#baseClipRef()} has to name something. */
    public boolean needsBaseClip() {
        return needsBaseClip;
    }

    /** Whether {@link AdditiveSettings#baseFrame()} is read. */
    public boolean needsFrame() {
        return needsFrame;
    }

    /** Whether the base pose changes as the clip plays — the one case that costs a sample per frame. */
    public boolean variesOverTime() {
        return this == ANIM_SCALED;
    }
}
