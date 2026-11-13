package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.montage.AlphaBlend;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a blend's single alpha into one alpha per bone — Unreal's {@code UBlendProfile::CalculateBoneWeight}, twice:
 * <ul>
 *   <li>{@link #calculateBoneWeight}, whole (start alpha, inverse and all), for a blend list, whose pick can change
 *       again mid-fade and whose weights the caller normalises per bone;</li>
 *   <li>{@link #boneAlpha}, specialised to a state machine's transition.</li>
 * </ul>
 *
 * <p>The specialisation drops only Unreal's {@code BlendStartAlpha} (for a blend re-aimed part-way through), and
 * Unreal's state machine drops it too: it always passes 0 there, because a transition taken mid-blend is a new entry
 * on the stack that starts from 0, not the running one re-aimed. It does not drop the begin-value term, which is not 0
 * for a drawn curve (see {@code timeFactorWeight}). Stated here so it is one place to check rather than a silent
 * assumption in a state machine.
 */
public final class BlendProfileWeights {

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}, used for two things there. As a test for "is this factor effectively
     * zero / one": a factor of 0 means the bone snaps to the target instantly, which has to be a branch rather than a
     * division. As a floor on the returned weight, because Unreal normalises N per-bone weights downstream and a zero
     * would divide by zero there — as a blend list does here ({@link #calculateBoneWeight}). A transition lerps exactly
     * two poses, so in {@link #boneAlpha} the floor changes no pixel and is kept so it reads as the function it quotes.
     */
    private static final float ZERO_ANIMWEIGHT_THRESH = 1e-5f;

    private BlendProfileWeights() {}

    /**
     * One bone's alpha in a state machine transition.
     *
     * <p>Which alpha each mode eases differs, and that is Unreal's arrangement rather than a choice. A transition hands
     * {@code UBlendProfile::UpdateBoneWeights} both its eased alpha (as {@code MainWeight}) and its
     * {@code FAlphaBlend}, which still knows the linear one, and {@code CalculateBoneWeight} reads a different one per
     * mode: a Time Factor divides the linear alpha by the factor and eases the result (that is what "this bone takes
     * half the time" means: a shorter blend with the same shape), while a Weight Factor scales the eased weight.
     * Easing first and then dividing would give a bone that arrives early on a curve nobody authored.
     *
     * @param mode   how to read {@code factor}
     * @param factor this bone's number out of the profile
     * @param alpha  the transition's linear 0..1 progress
     * @param easing the transition's blend mode, applied where Unreal applies it (above)
     * @param curve  the shape {@link AlphaBlendOption#CUSTOM} reads; null is linear, which is Unreal's behaviour for an
     *               empty curve slot
     * @return this bone's blend alpha, always in {@code [0, 1]}
     */
    public static float boneAlpha(
            BlendProfileMode mode, float factor, float alpha, AlphaBlendOption easing, @Nullable RichCurve curve) {
        AlphaBlendOption option = easing == null ? AlphaBlendOption.LINEAR : easing;
        return switch (mode) {
            case TIME_FACTOR -> timeFactorWeight(factor, alpha, option, curve);
            case WEIGHT_FACTOR -> weightFactor(factor, option.apply(alpha, curve));
            // A mask is not a transition modifier: its number is the weight, read directly by the
            // layered blend. The transition's own alpha is the no-opinion answer, so a profile in the
            // wrong slot degrades to "no profile" rather than being reinterpreted as a timing table.
            case BLEND_MASK -> option.apply(alpha, curve);
        };
    }

    /**
     * <i>"0.5 means it takes half the time of the transition [...] A bone value of 0 means the bone will instantly
     * transition into the target state."</i>
     *
     * <p>Unreal's Time Factor branch with {@code BlendStartAlpha == 0} ({@code BlendProfile.cpp:420-450}), term for
     * term: {@code RealBeginValue + ease(alpha / factor) * (Desired - RealBeginValue)}, where {@code Desired} is 1 and
     * {@code RealBeginValue} is {@code ease(0)}.
     *
     * <p>The {@code factor >= 1} fast path is the correct answer and Unreal's own, not only an optimisation: it returns
     * {@code MainWeight} (the transition's eased alpha) with no begin term, short-circuited because "most bones will
     * have a bone factor of 1" — for a sparse profile, every bone the author never mentioned.
     *
     * <p>{@code ease(0)} is 0 for every built-in easing, but not for a drawn curve whose first key is above the floor.
     * Dropping the term (as an earlier version did) would start such a curve from 0 on the profiled bones and from its
     * first key everywhere else.
     */
    private static float timeFactorWeight(
            float factor, float alpha, AlphaBlendOption option, @Nullable RichCurve curve) {
        if (factor >= 1f - ZERO_ANIMWEIGHT_THRESH) {
            return option.apply(clamp01(alpha), curve);
        }
        float begin = option.apply(0f, curve);
        float boneAlpha = option.apply(timeFactor(factor, alpha), curve);
        return clamp(begin + boneAlpha * (1f - begin), ZERO_ANIMWEIGHT_THRESH, 1f);
    }

    /** The un-eased time-factor alpha; {@link #timeFactorWeight} eases the result. */
    private static float timeFactor(float factor, float alpha) {
        float clampedFactor = clamp01(factor);
        if (clampedFactor <= ZERO_ANIMWEIGHT_THRESH) {
            return 1f; // no time at all: this bone is already there
        }
        return clamp01(alpha / clampedFactor);
    }

    /**
     * <i>"2.0 means the bone's blend weight is twice as high as the transition's blend weight."</i>
     *
     * <p>Clamped to 1, where Unreal does not clamp: Unreal returns the raw product because it normalises a whole set of
     * per-bone weights afterwards. {@code LocalPose.blendPerJoint} lerps exactly two poses, where a weight above 1
     * means past the target — a pose that overshoots and snaps back as the transition completes. Clamping is what
     * "twice as fast" has to mean for a two-pose lerp.
     */
    private static float weightFactor(float factor, float alpha) {
        return clamp(alpha * factor, ZERO_ANIMWEIGHT_THRESH, 1f);
    }

    /**
     * One pose's weight on one bone, for a blend of any number of poses — Unreal's
     * {@code UBlendProfile::CalculateBoneWeight} ({@code BlendProfile.cpp:415-476}) whole, start alpha and inverse
     * included: what a blend list hands every pose it holds, each through its own {@link AlphaBlend}. The caller
     * normalises the weights per bone across the poses afterwards, as Unreal's
     * {@code FBlendSampleData::NormalizeDataWeight} does, which is why, unlike {@link #boneAlpha}, nothing here is
     * clamped to 1.
     *
     * @param factor      this bone's number out of the profile; 1 for a bone the profile does not name
     * @param blend       the pose's own blend, travelling to 1 for the pose being shown and to 0 for the others
     * @param startAlpha  the blend's linear alpha when it was last pointed somewhere new
     * @param mainWeight  the pose's whole-skeleton weight
     * @param inverse     a Weight Factor's for every pose but the one being shown
     */
    public static float calculateBoneWeight(
            float factor,
            BlendProfileMode mode,
            AlphaBlend blend,
            float startAlpha,
            float mainWeight,
            boolean inverse) {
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
                float boneWeight =
                        clamp(realBegin + realAlpha * (blend.desiredValue() - realBegin), ZERO_ANIMWEIGHT_THRESH, 1f);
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
