package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * A montage's blend, bone by bone — Unreal's {@code UBlendProfile::CalculateBoneWeight} and the
 * arithmetic of {@code FAnimInstanceProxy::SlotEvaluatePoseWithBlendProfiles}, which is what makes
 * "the sword arm arrives first and the legs catch up" a blend profile rather than two montages
 * (doc 24 §4.15).
 *
 * <p>A montage's blend is one scalar travelling 0→1 (or back) along an {@link AlphaBlendOption}. A
 * blend profile turns that one number into one number per bone, in one of two ways
 * ({@link BlendProfileMode}), and nothing else about the montage changes: the position, the
 * notifies, the curves and the root motion all still see the scalar.
 *
 * <p>Why the blend needs three numbers, not just its weight: {@link BlendProfileMode#WEIGHT_FACTOR}
 * only scales the weight, but {@link BlendProfileMode#TIME_FACTOR} says a bone takes a fraction of
 * the blend's time, which means running the blend's easing curve again at a divided linear alpha. So
 * it needs the blend's linear alpha, where the blend is headed, and the linear alpha the blend
 * started from ({@code FAnimMontageInstance::BlendStartAlpha}, which Unreal keeps outside its
 * {@code FAlphaBlend} for this). Getting it wrong is silent: a Time Factor profile computed off the
 * eased weight looks like a slightly wrong ease rather than like a bug.
 *
 * <p>A blend mask is not a montage blend profile. Unreal's third mode, {@code BlendMask}, is per-bone
 * alpha for a Layered Blend Per Bone layer, and handing one to a montage is a programming error there
 * — {@code CalculateBoneWeight} ends in {@code checkf(false)} and the montage's own picker filters
 * masks out ({@code SBlendProfilePicker::GetMenuContent}). Here it is refused with a diagnostic
 * instead: the montage blends as if it named no profile at all, the one behaviour that cannot make
 * an author's rig fly apart.
 */
public final class MontageBoneBlend {

    /**
     * Unreal's {@code ZERO_ANIMWEIGHT_THRESH}, and the floor a per-bone weight is clamped to rather
     * than 0 (as {@code CalculateBoneWeight} does): a bone whose blend has finished stays just above
     * nothing, because the normalisation below divides by these.
     */
    public static final float MIN_WEIGHT = 1e-5f;

    private MontageBoneBlend() {}

    /** A profile expanded against one skeleton: what each joint's number is, and what it means. */
    public record Profile(BlendProfileMode mode, float[] scales) {}

    /**
     * The four per-joint arrays a per-bone blend works in, made once and reused — the slot node and
     * the server's graph-less path each keep one beside their clip bindings.
     *
     * <p>Nothing here is allocated per frame, and nothing is shared between the two: this runs on a
     * worker, on whatever pose a montage is being blended into.
     */
    public static final class Scratch {

        /** One montage's weight per joint — refilled for each montage, twice per frame. */
        public final float[] weights;
        /** Σ of every montage's, so a joint knows what it owes before anything is blended. */
        public final float[] totals;
        /** What each joint has taken so far, seeded with what the pose underneath keeps. */
        public final float[] accumulated;
        /** What the next pose enters at, per joint — {@code LocalPose.blendPerJoint}'s argument. */
        public final float[] alphas;

        public Scratch(int joints) {
            weights = new float[joints];
            totals = new float[joints];
            accumulated = new float[joints];
            alphas = new float[joints];
        }

        public int joints() {
            return weights.length;
        }

        /** Ready for another frame: the totals are the only thing that must not carry over. */
        public void reset() {
            Arrays.fill(totals, 0f);
        }
    }

    /** {@code scratch} if it fits {@code joints}, a new one otherwise — a rig can change under it. */
    public static Scratch scratchFor(@Nullable Scratch scratch, int joints) {
        return scratch != null && scratch.joints() == joints ? scratch : new Scratch(joints);
    }

    /**
     * The profiles a slot has resolved, expanded once per name.
     *
     * <p>Kept beside the clip bindings that {@code SlotNode} and {@link MontagePose} already cache
     * for the same reason: which montage will play — and therefore which profile will be named — is
     * not known when the graph is bound, and expanding a sparse bone list into a per-joint array is
     * not work to repeat every frame of a blend.
     */
    public static final class Cache {

        /** Name → expanded, with a null value for "asked and there is nothing usable". */
        private final Map<String, Profile> resolved = new HashMap<>();

        /**
         * The profile {@code name} means on {@code skeleton}, or null for none.
         *
         * <p>Whatever is wrong with it is reported once — this runs on the animation path, and
         * the resolution is cached either way, so a name that resolves to nothing says so on the
         * frame it was first asked for and never again.
         */
        @Nullable
        public Profile profile(Skeleton skeleton, String name) {
            return profile(
                    skeleton,
                    name,
                    SkeletonResolver.NONE,
                    message -> WarnOnce.warn("montage-blend-profile:" + name, message));
        }

        @Nullable
        public Profile resolve(Skeleton skeleton, String name, @Nullable SkeletonResolver skeletons) {
            return profile(
                    skeleton, name, skeletons, message -> WarnOnce.warn("montage-blend-profile:" + name, message));
        }

        /**
         * The profile {@code name} means on {@code skeleton}, or null for none — no such name, or a
         * blend mask, which a montage may not use (see the class note).
         */
        @Nullable
        public Profile profile(Skeleton skeleton, String name, @Nullable Consumer<String> diagnostics) {
            return profile(skeleton, name, SkeletonResolver.NONE, diagnostics);
        }

        @Nullable
        public Profile profile(
                Skeleton skeleton,
                String name,
                @Nullable SkeletonResolver skeletons,
                @Nullable Consumer<String> diagnostics) {
            if (name == null || name.isEmpty()) {
                return null;
            }
            if (resolved.containsKey(name)) {
                return resolved.get(name);
            }
            Profile profile = expand(skeleton, name, skeletons, diagnostics);
            resolved.put(name, profile);
            return profile;
        }

        @Nullable
        private static Profile expand(
                Skeleton skeleton,
                String name,
                @Nullable SkeletonResolver skeletons,
                @Nullable Consumer<String> diagnostics) {
            BlendProfile profile = skeleton.profile(name);
            if (profile == null && skeletons != null) {
                for (String compatRef : skeleton.compatibleWith()) {
                    Skeleton compat = skeletons.resolve(compatRef);
                    if (compat != null) {
                        profile = compat.profile(name);
                        if (profile != null) {
                            break;
                        }
                    }
                }
            }
            if (profile == null) {
                if (diagnostics != null) {
                    diagnostics.accept("montage blend profile '" + name + "' is not on this skeleton");
                }
                return null;
            }
            if (profile.mode().isMask()) {
                if (diagnostics != null) {
                    diagnostics.accept("montage blend profile '" + name
                            + "' is a blend mask, which describes a layer's per-bone alpha rather than a"
                            + " blend — the montage blends without it");
                }
                return null;
            }
            return new Profile(profile.mode(), profile.expand(skeleton, diagnostics));
        }

        /** Dropped when the skeleton behind it may have changed — the bindings' rule. */
        public void clear() {
            resolved.clear();
        }
    }

    /**
     * One bone's weight — {@code UBlendProfile::CalculateBoneWeight}.
     *
     * @param mode         what {@code boneFactor} means
     * @param boneFactor   this bone's number out of the profile; 1 for a bone it does not mention
     * @param option       the blend's easing, for {@link BlendProfileMode#TIME_FACTOR}
     * @param linearAlpha  the blend's linear alpha, 0..1 ({@code FAlphaBlend::GetAlpha})
     * @param desiredValue where the blend is headed — 1 blending in, 0 blending out
     * @param startAlpha   the linear alpha the blend started from ({@code BlendStartAlpha})
     * @param weight       the montage's own eased weight, which is the answer for a bone at 1
     */
    public static float boneWeight(
            BlendProfileMode mode,
            float boneFactor,
            AlphaBlendOption option,
            float linearAlpha,
            float desiredValue,
            float startAlpha,
            float weight) {
        return boneWeight(mode, boneFactor, option, null, linearAlpha, desiredValue, startAlpha, weight);
    }

    /**
     * The same, for a blend whose easing may be a drawn curve — Unreal reads the blend's {@code CustomCurve} here too
     * ({@code AlphaToBlendOption(Alpha, BlendInfo.GetBlendOption(), BlendInfo.GetCustomCurve())}).
     *
     * @param curve what a {@link AlphaBlendOption#CUSTOM} easing follows; null is linear
     */
    public static float boneWeight(
            BlendProfileMode mode,
            float boneFactor,
            AlphaBlendOption option,
            @Nullable RichCurve curve,
            float linearAlpha,
            float desiredValue,
            float startAlpha,
            float weight) {
        if (mode == BlendProfileMode.WEIGHT_FACTOR) {
            // Not clamped above 1 — a factor of 2 does mean twice the weight, and what brings it
            // back into range is the per-bone normalisation. NaN is caught, though: an authored NaN
            // would otherwise reach LocalPose.blendPerJoint, whose `w > 0` test is false for it, and
            // every joint would silently hold the pose underneath for as long as the blend ran.
            float scaled = weight * boneFactor;
            return Float.isNaN(scaled) ? MIN_WEIGHT : Math.max(scaled, MIN_WEIGHT);
        }
        if (mode != BlendProfileMode.TIME_FACTOR) {
            return weight; // a mask never reaches here; see Cache#expand
        }
        // A factor of 1 or more is the montage's own weight, exactly. Unreal's CalculateBoneWeight
        // takes this branch before anything else, so a Time Factor above 1 does not make a bone
        // arrive later than the blend — a bone can only be early. The same number does stretch the
        // duration on the inertialisation path, which is not this one.
        if (boneFactor >= 1f - MIN_WEIGHT) {
            return weight;
        }
        float factor = Math.max(0f, Math.min(1f, boneFactor));
        // the bone runs the whole blend in `factor` of its time: its own alpha is the blend's,
        // divided, saturating early — and eased again, because easing is not linear in time
        float begin = factor > MIN_WEIGHT ? clamp01(startAlpha / factor) : 1f;
        float easedBegin = option.apply(begin, curve);
        float alpha = factor > MIN_WEIGHT ? clamp01(linearAlpha / factor) : 1f;
        float eased = option.apply(alpha, curve);
        float result = easedBegin + eased * (desiredValue - easedBegin);
        return Math.max(MIN_WEIGHT, Math.min(1f, result));
    }

    /**
     * Fills {@code out} with one weight per joint for one playing montage: its profile's, or its own
     * scalar weight on every joint when it has no profile.
     *
     * <p>A montage without a profile still takes part per bone — Unreal fills its whole row with the
     * scalar ({@code SlotEvaluatePoseWithBlendProfiles}). Two montages on one slot, one of them
     * profiled, is exactly when that matters: the plain one has to be normalised against the profiled
     * one bone by bone, and it cannot be if it is not in the table.
     */
    public static void fill(float[] out, @Nullable Profile profile, MontageEvalState state) {
        float weight = state.weight();
        if (profile == null) {
            Arrays.fill(out, weight);
            return;
        }
        float[] scales = profile.scales();
        for (int joint = 0; joint < out.length; joint++) {
            out[joint] = boneWeight(
                    profile.mode(),
                    joint < scales.length ? scales[joint] : 1f,
                    state.blendOption(),
                    state.blendCurve(),
                    state.blendAlpha(),
                    state.blendDesiredValue(),
                    state.blendStartAlpha(),
                    weight);
        }
    }

    /**
     * What the pose underneath keeps, per joint: {@code 1 − Σ} of the montages' weights on that
     * joint, floored at 0 — Unreal's per-bone complement for the source pose
     * ({@code SlotEvaluatePoseWithBlendProfiles}).
     *
     * <p>Seeding the accumulators with it is what makes the incremental blend below be Unreal's
     * normalisation: joints whose montages add up to less than one keep the rest of the
     * graph's pose, and joints that add up to more than one divide themselves down, because every
     * pose enters at its share of what has accumulated so far.
     *
     * @param sourceKept false when the pose underneath was not evaluated at all, in which case the
     *                   montages own the joint outright however little they weigh
     */
    public static void seed(float[] accumulated, float[] totals, boolean sourceKept) {
        for (int joint = 0; joint < accumulated.length; joint++) {
            accumulated[joint] = sourceKept ? Math.max(0f, 1f - totals[joint]) : 0f;
        }
    }

    /**
     * Turns one montage's per-joint weights into the per-joint alphas it blends in at, and banks
     * them: {@code alpha = w / (accumulated + w)}, then {@code accumulated += w}.
     */
    public static void step(float[] alphas, float[] accumulated, float[] weights) {
        for (int joint = 0; joint < alphas.length; joint++) {
            float w = weights[joint];
            float sum = accumulated[joint] + w;
            alphas[joint] = sum <= 0f ? 0f : w / sum;
            accumulated[joint] = sum;
        }
    }

    /** Adds {@code weights} into {@code totals} — the first pass, before anything is blended. */
    public static void accumulate(float[] totals, float[] weights) {
        for (int joint = 0; joint < totals.length; joint++) {
            totals[joint] += weights[joint];
        }
    }

    private static float clamp01(float value) {
        return value < 0f ? 0f : value > 1f ? 1f : value;
    }
}
