package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;

/**
 * How a montage blends in or out — Unreal's {@code FAlphaBlendArgs} ({@code AlphaBlend.h}: {@code CustomCurve},
 * {@code BlendTime}, {@code BlendOption}) plus the {@code BlendProfileIn/Out} name that sits beside it on
 * {@code UAnimMontage}.
 *
 * @param time         seconds; Unreal's montage default is 0.25 (the {@code UAnimMontage} constructor)
 * @param option       the shape of the blend
 * @param customCurve  the shape a {@link AlphaBlendOption#CUSTOM} blend follows, drawn — Unreal's {@code CustomCurve},
 *                     held here (doc 53); no keys is linear. Kept whatever the option, so choosing another shape and back
 *                     does not lose it. Shared by everything holding the blend: an edit is made on a copy
 * @param blendProfile a per-bone weight table on the skeleton, by name; empty for none. Applied by
 *                     {@link MontageBoneBlend} wherever a montage's pose is blended — the slot node
 *                     and the server's graph-less path both (doc 24 §4.15). Resolved against the
 *                     skeleton the pose is evaluated on, never against an asset, which is Unreal's
 *                     own rule for a profile name.
 */
public record MontageBlend(float time, AlphaBlendOption option, RichCurve customCurve, String blendProfile) {

    public static final float DEFAULT_TIME = 0.25f;
    public static final MontageBlend DEFAULT = new MontageBlend(DEFAULT_TIME, AlphaBlendOption.DEFAULT, "");

    public MontageBlend {
        if (Float.isNaN(time)) {
            throw new IllegalArgumentException("blend time is NaN");
        }
        time = Math.max(time, 0f);
        option = option == null ? AlphaBlendOption.DEFAULT : option;
        customCurve = customCurve == null ? new RichCurve() : customCurve;
        blendProfile = blendProfile == null ? "" : blendProfile;
    }

    /** A built-in shape: no curve drawn. */
    public MontageBlend(float time, AlphaBlendOption option, String blendProfile) {
        this(time, option, null, blendProfile);
    }

    public MontageBlend(float time) {
        this(time, AlphaBlendOption.DEFAULT, "");
    }

    public boolean hasBlendProfile() {
        return !blendProfile.isEmpty();
    }

    /** The blended alpha for a linear one — {@link #option} with {@link #customCurve} for {@code Custom}. */
    public float apply(float alpha) {
        return option.apply(alpha, customCurve);
    }

    public MontageBlend withTime(float time) {
        return new MontageBlend(time, option, customCurve, blendProfile);
    }

    public MontageBlend withOption(AlphaBlendOption option) {
        return new MontageBlend(time, option, customCurve, blendProfile);
    }

    public MontageBlend withCustomCurve(RichCurve customCurve) {
        return new MontageBlend(time, option, customCurve, blendProfile);
    }

    public MontageBlend withProfile(String blendProfile) {
        return new MontageBlend(time, option, customCurve, blendProfile);
    }
}
