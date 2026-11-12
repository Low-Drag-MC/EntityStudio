package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;

/**
 * What the worker sees of one montage instance — Unreal's {@code FMontageEvaluationState}
 * ({@code AnimMontageEvaluationState.h}), copied by {@link MontagePlayer#snapshotForEvaluation}
 * before the frame forks so the game thread may keep advancing the instance underneath.
 *
 * <p>Scalars are copied; the instance itself is referenced only for what does not change after it
 * was initialised: its montage and its resolved clips.
 */
public final class MontageEvalState {

    private MontageInstance instance;
    private float position;
    private float weight;
    private String blendProfile = "";
    private AlphaBlendOption blendOption = AlphaBlendOption.DEFAULT;

    @org.jetbrains.annotations.Nullable
    private com.lowdragmc.entitystudio.core.curve.RichCurve blendCurve;

    private float blendAlpha;
    private float blendDesiredValue;
    private float blendStartAlpha;

    void set(MontageInstance instance) {
        this.instance = instance;
        this.position = instance.position();
        this.weight = instance.weight();
        // ⚠️ The whole blend, not only its weight: a per-bone blend profile re-runs the easing at a
        // divided alpha, so the linear alpha, where the blend is headed and where it turned around
        // are all part of "what the worker sees" (doc 24 §4.15, AnimInstance.cpp:4664-4666).
        this.blendProfile = instance.activeBlendProfile();
        AlphaBlend blend = instance.blend();
        this.blendOption = blend.option();
        this.blendCurve = blend.customCurve();
        this.blendAlpha = blend.alpha();
        this.blendDesiredValue = blend.desiredValue();
        this.blendStartAlpha = instance.blendStartAlpha();
    }

    public MontageInstance instance() {
        return instance;
    }

    public Montage montage() {
        return instance.montage();
    }

    public int instanceId() {
        return instance.instanceId();
    }

    /** Montage seconds, as of the snapshot. */
    public float position() {
        return position;
    }

    /** The blend's value, as of the snapshot. */
    public float weight() {
        return weight;
    }

    /**
     * The per-bone table this montage's blend is scaled by, or {@code ""} for none — which is every
     * montage that named no profile, and every montage whose blend has finished.
     */
    public String blendProfile() {
        return blendProfile;
    }

    /** The blend's easing, which a Time Factor profile runs again per bone. */
    public AlphaBlendOption blendOption() {
        return blendOption;
    }

    /** The shape a {@link AlphaBlendOption#CUSTOM} easing follows, or null — linear, as Unreal's empty curve slot. */
    @org.jetbrains.annotations.Nullable
    public com.lowdragmc.entitystudio.core.curve.RichCurve blendCurve() {
        return blendCurve;
    }

    /** The blend's <b>linear</b> alpha — {@link #weight()} is this eased and scaled. */
    public float blendAlpha() {
        return blendAlpha;
    }

    /** Where the blend is headed: 1 blending in, 0 blending out. */
    public float blendDesiredValue() {
        return blendDesiredValue;
    }

    /** See {@code MontageInstance#blendStartAlpha}. */
    public float blendStartAlpha() {
        return blendStartAlpha;
    }
}
