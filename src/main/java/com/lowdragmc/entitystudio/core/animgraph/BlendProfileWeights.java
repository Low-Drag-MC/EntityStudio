package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.BlendCurve;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a transition's single alpha into one alpha per bone — Unreal's
 * {@code UBlendProfile::CalculateBoneWeight} ({@code BlendProfile.cpp:415-470}), specialised to the
 * one blend this project has.
 *
 * <h2>What "specialised" removes, and why it is safe</h2>
 *
 * <p>Unreal's version is written against an {@code FAlphaBlend}, so it samples a blend <i>option</i>
 * curve twice and carries a {@code BlendStartAlpha} for a transition interrupted part-way through.
 * The curve is here — {@code easing} plus its optional drawn {@link BlendCurve}, applied per mode
 * exactly where Unreal applies it (see {@link #boneAlpha}). {@code BlendStartAlpha} is not:
 * {@code StateMachineNode} refuses a new transition while one is in flight (v1a), so it is always 0,
 * which drops Unreal's Time Factor branch to {@code alpha / factor} — also exactly what its own
 * comment says it computes: <i>"we basically scale the current blend's alpha by the bone's
 * factor"</i>.
 *
 * <p>⚠️ If interruptible transitions ever land, this is the file that has to grow that term back —
 * not the caller. The specialisation is stated here so that it is one place to check rather than a
 * silent assumption in a state machine.
 */
public final class BlendProfileWeights {

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}.
     *
     * <p>Used for two different things there, and only one of them survives here. As a
     * <b>test</b> for "is this factor effectively zero / one" it matters: a factor of 0 means the
     * bone snaps to the target instantly, and that has to be a branch rather than a division.
     * As a <b>floor</b> on the returned weight it exists because Unreal normalises N per-bone
     * weights downstream and a zero would divide by zero there; we lerp exactly two poses, so the
     * floor changes no pixel. It is kept anyway, so this reads as the function it is quoting.
     */
    private static final float ZERO_ANIMWEIGHT_THRESH = 1e-5f;

    private BlendProfileWeights() {
    }

    /**
     * @param mode   how to read {@code factor}
     * @param factor this bone's number out of the profile
     * @param alpha  the transition's <b>linear</b> 0..1 progress
     * @param easing the transition's blend mode, applied where Unreal applies it — see below
     * @return this bone's blend alpha, always in {@code [0, 1]}
     *
     * <p>⚠️⚠️ <b>Which alpha each mode eases is not the same, and it is Unreal's arrangement rather
     * than a choice.</b> A transition hands {@code UBlendProfile::UpdateBoneWeights} both its eased
     * alpha (as {@code MainWeight}) and its {@code FAlphaBlend} (which still knows the linear one),
     * and {@code CalculateBoneWeight} ({@code BlendProfile.cpp:415-476}) reads a different one per
     * mode: a <b>Time Factor</b> divides the <i>linear</i> alpha by the factor and eases the result
     * — that is what "this bone takes half the time" means, a shorter blend with the same shape —
     * while a <b>Weight Factor</b> scales the <i>eased</i> weight. Easing first and then dividing
     * would give a bone that arrives early on a curve nobody authored.
     */
    public static float boneAlpha(BlendProfileMode mode, float factor, float alpha,
                                  AlphaBlendOption easing) {
        return boneAlpha(mode, factor, alpha, easing, null);
    }

    /**
     * The same, for an easing that can be {@link AlphaBlendOption#CUSTOM} — {@code curve} is the
     * shape it reads, and a null one is linear (Unreal's behaviour for an empty curve slot).
     */
    public static float boneAlpha(BlendProfileMode mode, float factor, float alpha,
                                  AlphaBlendOption easing, @Nullable BlendCurve curve) {
        AlphaBlendOption option = easing == null ? AlphaBlendOption.LINEAR : easing;
        return switch (mode) {
            case TIME_FACTOR -> option.apply(timeFactor(factor, alpha), curve);
            case WEIGHT_FACTOR -> weightFactor(factor, option.apply(alpha, curve));
            // A mask is not a transition modifier — its number IS the weight, and it is read
            // directly by the layered blend. Answering with the transition's alpha is the
            // no-opinion answer, so a profile pointed at the wrong slot degrades to "no profile"
            // rather than to a mask being reinterpreted as a timing table.
            case BLEND_MASK -> option.apply(alpha, curve);
        };
    }

    /**
     * <i>"0.5 means it takes half the time of the transition [...] A bone value of 0 means the bone
     * will instantly transition into the target state."</i>
     *
     * <p>⚠️ The {@code factor >= 1} fast path is not only an optimisation, it is the correct answer:
     * dividing by a factor of exactly 1 gives {@code alpha} back, and Unreal short-circuits it
     * because <i>"most bones will have a bone factor of 1"</i> — which for a sparse profile means
     * every bone the author never mentioned.
     */
    /** The <b>un-eased</b> time-factor alpha; the caller eases the result (see {@link #boneAlpha}). */
    private static float timeFactor(float factor, float alpha) {
        if (factor >= 1f - ZERO_ANIMWEIGHT_THRESH) {
            return clamp01(alpha);
        }
        float clampedFactor = clamp01(factor);
        if (clampedFactor <= ZERO_ANIMWEIGHT_THRESH) {
            return 1f;   // no time at all: this bone is already there
        }
        return clamp(clamp01(alpha / clampedFactor), ZERO_ANIMWEIGHT_THRESH, 1f);
    }

    /**
     * <i>"2.0 means the bone's blend weight is twice as high as the transition's blend weight."</i>
     *
     * <p>⚠️ <b>Clamped to 1, where Unreal does not clamp.</b> Unreal returns the raw product because
     * it normalises a whole set of per-bone weights afterwards; {@code LocalPose.blendPerJoint}
     * lerps exactly two poses, where a weight above 1 does not mean "more of the target", it means
     * <i>past</i> the target — an extrapolated pose that overshoots and snaps back as the transition
     * completes. Clamping is what "twice as fast" has to mean for a two-pose lerp.
     */
    private static float weightFactor(float factor, float alpha) {
        return clamp(alpha * factor, ZERO_ANIMWEIGHT_THRESH, 1f);
    }

    private static float clamp01(float value) {
        return clamp(value, 0f, 1f);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }
}
