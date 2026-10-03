package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.montage.AlphaBlend;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a blend's single alpha into one alpha per bone — Unreal's
 * {@code UBlendProfile::CalculateBoneWeight} ({@code BlendProfile.cpp:415-477}), twice:
 * <ul>
 *   <li>{@link #calculateBoneWeight}, <b>whole</b> — start alpha, inverse and all — for a blend list, whose pick can
 *       change again mid-fade and whose weights the caller normalises per bone;</li>
 *   <li>{@link #boneAlpha}, <b>specialised</b> to a state machine's transition, which is what the rest of this note
 *       is about.</li>
 * </ul>
 *
 * <h2>What "specialised" removes, and why it is safe</h2>
 *
 * <p>Unreal's version is written against an {@code FAlphaBlend}, so it carries a
 * {@code BlendStartAlpha} for a transition interrupted part-way through. That is the only thing
 * {@link #boneAlpha} drops: {@code StateMachineNode} refuses a new transition while one is in flight (v1a), so
 * {@code BlendStartAlpha} is always 0 there.
 *
 * <p>⚠️⚠️ <b>It does NOT drop Unreal's begin-value term.</b> With {@code BlendStartAlpha == 0} the
 * term is {@code AlphaToBlendOption(0)}, which is 0 for all fourteen built-in easings — and
 * <i>not</i> 0 for a drawn curve whose first key sits above the floor. An earlier version of this
 * file collapsed the Time Factor branch to {@code ease(alpha / factor)} on the strength of the
 * built-ins; the term is spelled out in {@link #boneAlpha} instead, so a curve that starts at 0.3
 * starts there for every bone rather than only for the ones the profile does not mention.
 *
 * <p>⚠️ If interruptible transitions ever land, the state machine moves to {@link #calculateBoneWeight}, which
 * already has the {@code BlendStartAlpha} half — not a third copy in the caller. The specialisation is stated here
 * so that it is one place to check rather than a silent assumption in a state machine.
 */
public final class BlendProfileWeights {

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}.
     *
     * <p>Used for two different things there. As a <b>test</b> for "is this factor effectively
     * zero / one" it matters: a factor of 0 means the bone snaps to the target instantly, and that
     * has to be a branch rather than a division. As a <b>floor</b> on the returned weight it exists
     * because Unreal normalises N per-bone weights downstream and a zero would divide by zero there
     * — which a blend list does here too ({@link #calculateBoneWeight}); a transition lerps exactly
     * two poses, so in {@link #boneAlpha} the floor changes no pixel and is kept so it reads as the
     * function it is quoting.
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
     * @param curve  the shape {@link AlphaBlendOption#CUSTOM} reads; null is linear, which is
     *               Unreal's behaviour for an empty curve slot
     *
     * <p>⚠️⚠️ <b>Which alpha each mode eases is not the same, and it is Unreal's arrangement rather
     * than a choice.</b> A transition hands {@code UBlendProfile::UpdateBoneWeights} both its eased
     * alpha (as {@code MainWeight}) and its {@code FAlphaBlend} (which still knows the linear one),
     * and {@code CalculateBoneWeight} ({@code BlendProfile.cpp:415-477}) reads a different one per
     * mode: a <b>Time Factor</b> divides the <i>linear</i> alpha by the factor and eases the result
     * — that is what "this bone takes half the time" means, a shorter blend with the same shape —
     * while a <b>Weight Factor</b> scales the <i>eased</i> weight. Easing first and then dividing
     * would give a bone that arrives early on a curve nobody authored.
     */
    public static float boneAlpha(BlendProfileMode mode, float factor, float alpha,
                                  AlphaBlendOption easing, @Nullable BlendCurve curve) {
        AlphaBlendOption option = easing == null ? AlphaBlendOption.LINEAR : easing;
        return switch (mode) {
            case TIME_FACTOR -> timeFactorWeight(factor, alpha, option, curve);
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
     * <p>Unreal's Time Factor branch with {@code BlendStartAlpha == 0}
     * ({@code BlendProfile.cpp:420-450}), term for term:
     * {@code RealBeginValue + ease(alpha / factor) * (Desired - RealBeginValue)}, where
     * {@code Desired} is 1 and {@code RealBeginValue} is {@code ease(0)}.
     *
     * <p>⚠️ The {@code factor >= 1} fast path is not only an optimisation, it is the correct answer
     * <b>and Unreal's own</b>: it returns {@code MainWeight} — the transition's eased alpha — with
     * no begin term at all, and short-circuits it because <i>"most bones will have a bone factor of
     * 1"</i>, which for a sparse profile means every bone the author never mentioned.
     *
     * <p>⚠️⚠️ {@code ease(0)} is 0 for every built-in easing, so this reads as
     * {@code ease(alpha / factor)} for all of them — and it is <b>not</b> 0 for a drawn curve whose
     * first key is above the floor. Dropping the term would leave such a curve starting from 0 on
     * the profiled bones and from its first key everywhere else.
     */
    private static float timeFactorWeight(float factor, float alpha, AlphaBlendOption option,
                                          @Nullable BlendCurve curve) {
        if (factor >= 1f - ZERO_ANIMWEIGHT_THRESH) {
            return option.apply(clamp01(alpha), curve);
        }
        float begin = option.apply(0f, curve);
        float boneAlpha = option.apply(timeFactor(factor, alpha), curve);
        return clamp(begin + boneAlpha * (1f - begin), ZERO_ANIMWEIGHT_THRESH, 1f);
    }

    /** The <b>un-eased</b> time-factor alpha; {@link #timeFactorWeight} eases the result. */
    private static float timeFactor(float factor, float alpha) {
        float clampedFactor = clamp01(factor);
        if (clampedFactor <= ZERO_ANIMWEIGHT_THRESH) {
            return 1f;   // no time at all: this bone is already there
        }
        return clamp01(alpha / clampedFactor);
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

    /**
     * <b>One pose's weight on one bone, for a blend of any number of poses</b> — Unreal's
     * {@code UBlendProfile::CalculateBoneWeight} ({@code BlendProfile.cpp:415-476}) whole, start alpha and inverse
     * included: what a blend list hands every pose it holds ({@code AnimNode_BlendListBase.cpp:267-280}), each through
     * its own {@link AlphaBlend}. The caller normalises the weights per bone across the poses afterwards, as Unreal's
     * {@code FBlendSampleData::NormalizeDataWeight} does — which is why, unlike {@link #boneAlpha}, nothing here is
     * clamped to 1.
     *
     * @param factor      this bone's number out of the profile; 1 for a bone the profile does not name
     * @param blend       the pose's own blend, travelling to 1 for the pose being shown and to 0 for the others
     * @param startAlpha  the blend's linear alpha when it was last pointed somewhere new
     * @param mainWeight  the pose's whole-skeleton weight
     * @param inverse     a Weight Factor's for every pose but the one being shown
     */
    public static float calculateBoneWeight(float factor, BlendProfileMode mode, AlphaBlend blend, float startAlpha,
                                            float mainWeight, boolean inverse) {
        switch (mode) {
            case TIME_FACTOR -> {
                // most bones have a factor of 1: they follow the main weight
                if (factor >= 1f - ZERO_ANIMWEIGHT_THRESH) {
                    return !inverse ? mainWeight : 1f - mainWeight;
                }
                float clampedFactor = clamp01(factor);
                // where this bone's blend began — further on than the pose's, for a bone that runs ahead
                float begin = clampedFactor > ZERO_ANIMWEIGHT_THRESH ? clamp01(startAlpha / clampedFactor) : 1f;
                float realBegin = blend.option().apply(begin, blend.customCurve());
                float linear = clampedFactor > ZERO_ANIMWEIGHT_THRESH ? clamp01(blend.alpha() / clampedFactor) : 1f;
                float realAlpha = blend.option().apply(linear, blend.customCurve());
                float boneWeight = clamp(realBegin + realAlpha * (blend.desiredValue() - realBegin),
                        ZERO_ANIMWEIGHT_THRESH, 1f);
                return !inverse ? boneWeight : 1f - boneWeight;
            }
            case WEIGHT_FACTOR -> {
                if (!inverse) {
                    return Math.max(mainWeight * factor, ZERO_ANIMWEIGHT_THRESH);
                }
                float weight = factor > ZERO_ANIMWEIGHT_THRESH ? mainWeight / factor : 1f;
                return Math.max(weight, ZERO_ANIMWEIGHT_THRESH);
            }
            // a mask is no crossfade modifier, and Unreal's switch has no case for it either: the main weight
            default -> {
                return mainWeight;
            }
        }
    }

    private static float clamp01(float value) {
        return clamp(value, 0f, 1f);
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }
}
