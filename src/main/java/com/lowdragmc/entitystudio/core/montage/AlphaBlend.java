package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import org.jetbrains.annotations.Nullable;

/**
 * A value that travels from where it is to where it is asked to be over a blend time, along an
 * {@link AlphaBlendOption} — Unreal's {@code FAlphaBlend}, ported method for method from
 * {@code AlphaBlend.cpp} because a montage's weight is nothing but one of these and the notify
 * thresholds, the auto blend-out and "is it finished yet" all read it.
 *
 * <p>Two things are easy to get wrong and are kept exactly as Unreal has them:
 * <ul>
 *   <li>{@link #setValueRange} and {@link #setBlendTime} do not recompute anything; they raise a
 *       flag that the next {@link #update} consumes ({@code bNeedsToResetAlpha} /
 *       {@code bNeedsToResetBlendTime}). A caller that wants the recomputation now calls
 *       {@code update(0)} — which is what {@code FAnimMontageInstance::Stop} does
 *       ({@code AnimMontage.cpp:1586}).</li>
 *   <li>{@link #isComplete} is an exact float comparison against a cached target
 *       ({@code AlphaBlend.cpp:314}); a blend that was asked to go where it already is is complete
 *       at once.</li>
 * </ul>
 */
public final class AlphaBlend {

    /** Unreal's {@code FAlphaBlend} default constructor argument. */
    public static final float DEFAULT_BLEND_TIME = 0.2f;

    private AlphaBlendOption option = AlphaBlendOption.DEFAULT;
    /**
     * The drawn shape {@link AlphaBlendOption#CUSTOM} reads — Unreal's {@code CustomCurve}
     * ({@code AlphaBlend.h}); null or with no keys for the built-in shapes and for a Custom blend nobody drew, which
     * is linear either way ({@link AlphaBlendOption#apply(float, RichCurve)}).
     */
    @Nullable
    private RichCurve customCurve;

    private float blendTime;
    /** The linear alpha, 0..1. */
    private float alphaLerp;
    /** {@link #alphaLerp} through {@link #option}. */
    private float alphaBlend;

    private float blendTimeRemaining;
    private float blendedValue;
    private float beginValue;
    private float desiredValue;
    private boolean needsResetAlpha;
    private boolean needsResetBlendTime;
    private boolean desiredCacheDirty = true;
    private float cachedDesiredBlendedValue;

    public AlphaBlend() {
        this(DEFAULT_BLEND_TIME);
    }

    public AlphaBlend(float blendTime) {
        this(AlphaBlendOption.DEFAULT, blendTime);
    }

    /** {@code FAlphaBlend(const FAlphaBlendArgs&)}: option, curve and time from the asset. */
    public AlphaBlend(MontageBlend args) {
        this(args.option(), args.time());
        setCustomCurve(args.customCurve());
        setAlpha(alphaLerp);
    }

    public AlphaBlend(AlphaBlendOption option, float blendTime) {
        this.option = option;
        this.blendTime = Math.max(blendTime, 0f);
        this.beginValue = 0f;
        this.desiredValue = 1f;
        reset();
    }

    /** {@code FAlphaBlend::Reset}. */
    public void reset() {
        if (blendTime <= 0f) {
            setAlpha(1f);
            blendTimeRemaining = 0f;
        } else {
            setAlpha(0f);
            blendTimeRemaining = blendTime * Math.abs(1f - alphaLerp);
        }
        desiredCacheDirty = true;
        needsResetAlpha = false;
        needsResetBlendTime = false;
    }

    /**
     * {@code ResetAlpha}: re-derive the linear alpha from where the value currently sits. Public as Unreal's is — a
     * blend list calls it straight after {@link #setValueRange} to read the alpha a per-bone blend starts from
     * ({@code AnimNode_BlendListBase.cpp:194-198}).
     */
    public void resetAlpha() {
        if (beginValue == desiredValue) {
            setAlpha(1f);
        } else {
            alphaLerp = (blendedValue - beginValue) / (desiredValue - beginValue);
            setAlpha(alphaLerp);
        }
        needsResetAlpha = false;
    }

    /** {@code ResetBlendTime}: the remaining time is what is left of the alpha, scaled. */
    private void resetBlendTime() {
        if (blendTime <= 0f) {
            blendTimeRemaining = 0f;
            setAlpha(1f);
        } else {
            blendTimeRemaining = blendTime * Math.abs(1f - alphaLerp);
        }
        needsResetBlendTime = false;
    }

    /** {@code SetAlpha}: writes the blended value at once. */
    public void setAlpha(float alpha) {
        alphaLerp = alpha < 0f ? 0f : alpha > 1f ? 1f : alpha;
        alphaBlend = option.apply(alphaLerp, customCurve);
        blendedValue = beginValue + (desiredValue - beginValue) * alphaBlend;
    }

    /**
     * {@code FAnimMontageInstance::InitializeBlend}: take the option and time of another blend
     * (an asset's blend in or out) without touching where the value is — both deferred, like the
     * setters they go through.
     */
    public void initializeBlend(MontageBlend args) {
        setBlendOption(args.option());
        setCustomCurve(args.customCurve());
        setBlendTime(args.time());
    }

    /** {@code SetValueRange}: deferred — the next {@link #update} re-derives the alpha. */
    public void setValueRange(float begin, float desired) {
        beginValue = begin;
        desiredValue = desired;
        needsResetAlpha = true;
        desiredCacheDirty = true;
    }

    /** {@code SetDesiredValue}: from wherever the value is now. */
    public void setDesiredValue(float desired) {
        setValueRange(blendedValue, desired);
    }

    /** {@code SetBlendTime}: deferred — the next {@link #update} re-derives the remaining time. */
    public void setBlendTime(float seconds) {
        blendTime = Math.max(seconds, 0f);
        needsResetBlendTime = true;
    }

    /** {@code SetBlendOption}: the shape, from the next {@link #setAlpha} on. */
    public void setBlendOption(AlphaBlendOption option) {
        this.option = option;
        desiredCacheDirty = true;
    }

    /** {@code SetCustomCurve}: what a {@link AlphaBlendOption#CUSTOM} shape reads; null is linear. */
    public void setCustomCurve(@Nullable RichCurve curve) {
        this.customCurve = curve;
        desiredCacheDirty = true;
    }

    @Nullable
    public RichCurve customCurve() {
        return customCurve;
    }

    /**
     * {@code Update}: advances by {@code deltaSeconds}.
     *
     * @return how much of {@code deltaSeconds} was left over after the blend finished, 0 while it
     *         is still going
     */
    public float update(float deltaSeconds) {
        if (needsResetAlpha) {
            resetAlpha();
        }
        if (needsResetBlendTime) {
            resetBlendTime();
        }
        if (!isComplete()) {
            if (blendTimeRemaining > deltaSeconds) {
                float blendDelta = 1f - alphaLerp;
                alphaLerp += (blendDelta / blendTimeRemaining) * deltaSeconds;
                blendTimeRemaining -= deltaSeconds;
                setAlpha(alphaLerp);
            } else {
                float overshoot = deltaSeconds - blendTimeRemaining;
                blendTimeRemaining = 0f;
                setAlpha(1f);
                return overshoot;
            }
        }
        return 0f;
    }

    /** {@code IsComplete}: the value has arrived — exact comparison, like Unreal's. */
    public boolean isComplete() {
        if (desiredCacheDirty) {
            cachedDesiredBlendedValue = beginValue + (desiredValue - beginValue) * option.apply(1f, customCurve);
            desiredCacheDirty = false;
        }
        return cachedDesiredBlendedValue == blendedValue;
    }

    public float blendedValue() {
        return blendedValue;
    }

    public float alpha() {
        return alphaLerp;
    }

    public float blendTime() {
        return blendTime;
    }

    public float blendTimeRemaining() {
        return blendTimeRemaining;
    }

    public float desiredValue() {
        return desiredValue;
    }

    public AlphaBlendOption option() {
        return option;
    }
}
