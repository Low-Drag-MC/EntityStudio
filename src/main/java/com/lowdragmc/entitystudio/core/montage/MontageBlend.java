package com.lowdragmc.entitystudio.core.montage;

/**
 * How a montage blends in or out — Unreal's {@code FAlphaBlendArgs} plus the
 * {@code BlendProfileIn/Out} name that sits beside it on {@code UAnimMontage}.
 *
 * @param time         seconds; Unreal's montage default is 0.25 ({@code AnimMontage.cpp:73-74})
 * @param option       the curve
 * @param blendProfile a per-bone weight table on the skeleton, by name; empty for none. Carried
 *                     but not applied by the P4 slot node (doc 24 §9-16).
 */
public record MontageBlend(float time, AlphaBlendOption option, String blendProfile) {

    public static final float DEFAULT_TIME = 0.25f;
    public static final MontageBlend DEFAULT = new MontageBlend(DEFAULT_TIME, AlphaBlendOption.DEFAULT, "");

    public MontageBlend {
        if (Float.isNaN(time)) {
            throw new IllegalArgumentException("blend time is NaN");
        }
        time = Math.max(time, 0f);
        option = option == null ? AlphaBlendOption.DEFAULT : option;
        blendProfile = blendProfile == null ? "" : blendProfile;
    }

    public MontageBlend(float time) {
        this(time, AlphaBlendOption.DEFAULT, "");
    }

    public boolean hasBlendProfile() {
        return !blendProfile.isEmpty();
    }

    public MontageBlend withTime(float time) {
        return new MontageBlend(time, option, blendProfile);
    }

    public MontageBlend withOption(AlphaBlendOption option) {
        return new MontageBlend(time, option, blendProfile);
    }

    public MontageBlend withBlendProfile(String blendProfile) {
        return new MontageBlend(time, option, blendProfile);
    }
}
