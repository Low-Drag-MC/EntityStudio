package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.BlendListChildUpdateMode;
import com.lowdragmc.entitystudio.core.animgraph.BlendListSettings;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileWeights;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.montage.AlphaBlend;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;

import java.util.function.Consumer;

/**
 * <b>A pose picked from a list, faded in over the pose's own blend time</b> — Unreal's
 * {@code FAnimNode_BlendListBase} ({@code AnimNode_BlendListBase.cpp}), ported update for update: Blend Poses by Bool
 * and by Int are this with a different answer to "which one".
 *
 * <ul>
 *   <li><b>Every pose has a weight of its own</b>, carried by an {@link AlphaBlend} of its own: the one picked
 *       travels to 1, every other to 0, along {@link BlendListSettings#blendType} (or the drawn curve). So a pick that
 *       changes again mid-fade fades three poses at once, not two — and the weights are renormalised to sum to 1.</li>
 *   <li><b>The fade takes the picked pose's own blend time</b>, scaled by how far it has to go: from no weight, the
 *       whole time; from half, half of it (Unreal's {@code RemainingBlendTime = BlendTime[Child] * WeightDifference}).
 *       </li>
 *   <li><b>The first pick snaps</b>: there was nothing to fade from.</li>
 *   <li><b>A blend profile</b> makes the fade per bone: each pose's weight on each bone through
 *       {@link BlendProfileWeights#calculateBoneWeight}, normalised per bone across the poses.</li>
 *   <li><b>What happens to the poses not shown</b> is {@link BlendListSettings#childUpdateMode}.</li>
 * </ul>
 */
public abstract class BlendListNode extends AnimNode {
    /** Unreal's {@code ZERO_ANIMWEIGHT_THRESH}: the weight under which a pose is not there. */
    private static final float ZERO_ANIMWEIGHT_THRESH = 1e-5f;

    protected final AnimNode[] poses;
    /** One per pose: how long the fade into that pose takes. Pins, as Unreal shows them by default. */
    private final ValuePin[] blendTimes;
    private final AlphaBlendOption blendType;
    private final BlendCurve customBlendCurve;
    private final BlendListChildUpdateMode childUpdateMode;
    /** The binding's blend profile slot, or −1 for a whole-skeleton fade. */
    private final int profileIndex;

    protected BlendListNode(AnimNode[] poses, ValuePin[] blendTimes, BlendListSettings settings, int profileIndex,
                            int stateSlot) {
        super(stateSlot);
        if (poses.length == 0) {
            throw new IllegalArgumentException(getClass().getSimpleName() + " needs at least one pose");
        }
        if (blendTimes.length != poses.length) {
            throw new IllegalArgumentException("one blend time per pose: " + blendTimes.length + " for "
                    + poses.length);
        }
        this.poses = poses.clone();
        this.blendTimes = blendTimes.clone();
        this.blendType = settings.blendType;
        this.customBlendCurve = settings.customBlendCurve;
        this.childUpdateMode = settings.childUpdateMode;
        this.profileIndex = profileIndex;
    }

    /** Which pose is picked now — Unreal's {@code GetActiveChildIndex}, always a valid index. */
    protected abstract int activeChildIndex(AnimGraphInstance instance);

    static final class State {
        final AlphaBlend[] blends;
        final float[] weights;
        /** Each blend's linear alpha when it was last pointed somewhere new — Unreal's {@code StartAlpha}. */
        final float[] startAlphas;
        int lastActive = -1;
        /** Per pose per joint, with a blend profile; null without one. */
        float[][] boneWeights;
        float[] accumulated;
        float[] fractions;

        State(int poses) {
            blends = new AlphaBlend[poses];
            for (int i = 0; i < poses; i++) {
                blends[i] = new AlphaBlend();
            }
            weights = new float[poses];
            startAlphas = new float[poses];
        }
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State state = new State(poses.length);
        if (profileIndex >= 0) {
            int joints = binding.profileWeights(profileIndex).length;
            state.boneWeights = new float[poses.length][joints];
            state.accumulated = new float[joints];
            state.fractions = new float[joints];
        }
        return state;
    }

    /** Unreal's {@code Initialize_AnyThread} and {@code Initialize}: full weight on the first pose, nothing picked. */
    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = (State) instance.nodeState(stateSlot);
        s.lastActive = -1;
        for (int i = 0; i < poses.length; i++) {
            AlphaBlend blend = s.blends[i];
            blend.setBlendTime(0f);
            blend.setBlendOption(blendType);
            blend.setCustomCurve(customBlendCurve);
            s.weights[i] = 0f;
            s.startAlphas[i] = 0f;
        }
        s.weights[0] = 1f;
        s.blends[0].setAlpha(1f);
        s.startAlphas[0] = 1f;
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        for (AnimNode pose : poses) {
            visitor.accept(pose);
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = (State) instance.nodeState(stateSlot);
        int child = activeChildIndex(instance);
        int cut = child != s.lastActive ? pick(instance, s, child, dt) : -1;
        // advance the weights — even on the frame the targets moved, as Unreal does
        float sum = 0f;
        for (int i = 0; i < poses.length; i++) {
            s.blends[i].update(dt);
            s.weights[i] = s.blends[i].blendedValue();
            sum += s.weights[i];
        }
        if (sum > ZERO_ANIMWEIGHT_THRESH && Math.abs(sum - 1f) > ZERO_ANIMWEIGHT_THRESH) {
            float reciprocal = 1f / sum;
            for (int i = 0; i < poses.length; i++) {
                s.weights[i] *= reciprocal;
            }
        }
        for (int i = 0; i < poses.length; i++) {
            float poseWeight = s.weights[i];
            if (poseWeight > ZERO_ANIMWEIGHT_THRESH) {
                poses[i].update(instance, weight * poseWeight, dt);
            } else if (childUpdateMode == BlendListChildUpdateMode.AlwaysTickChildren && i != cut) {
                // Unreal's FAnimWeight::GetSmallestRelevantWeight: ticked, at a weight nothing reads.
                // ⚠️ Not the pose a cut left behind this frame: it had its update in pick, and Unreal updating it again
                // here (AnimNode_BlendListBase.cpp:181 and :258) plays it a second frame's worth in one
                poses[i].update(instance, RELEVANCY_EPS, dt);
            }
        }
        if (s.boneWeights != null) {
            boneWeights(instance, s, child);
        }
    }

    /**
     * Unreal's handling of a change of the active child ({@code AnimNode_BlendListBase.cpp:123-221}).
     *
     * @return the pose a cut left behind and updated here, or −1
     */
    private int pick(AnimGraphInstance instance, State s, int child, float dt) {
        boolean firstPick = s.lastActive < 0;
        float current = s.weights[child];
        float difference = Math.min(1f, Math.abs(1f - current));
        // from no weight the whole blend time; from half, half of it
        float remaining = firstPick ? 0f : Math.max(0f, blendTimes[child].eval(instance)) * difference;
        int cut = -1;
        if (remaining == 0f && !firstPick) {
            // a cut: the pose left behind is updated once more, at no weight — Unreal's FractionalWeight(0.0f)
            cut = s.lastActive;
            poses[cut].update(instance, 0f, dt);
        }
        boolean profiled = s.boneWeights != null;
        for (int i = 0; i < poses.length; i++) {
            AlphaBlend blend = s.blends[i];
            blend.setBlendTime(remaining);
            if (i == child) {
                blend.setValueRange(s.weights[i], 1f);
                if (profiled) {
                    blend.resetAlpha();
                }
            } else {
                blend.setValueRange(s.weights[i], 0f);
            }
            if (profiled) {
                s.startAlphas[i] = blend.alpha();
            }
        }
        if (childUpdateMode == BlendListChildUpdateMode.ResetChildOnActivate && current <= ZERO_ANIMWEIGHT_THRESH) {
            poses[child].initializeSubtree(instance);
        }
        s.lastActive = child;
        return cut;
    }

    /** Each pose's weight on each bone, normalised per bone — Unreal's {@code UpdateBoneWeights} and {@code NormalizeDataWeight}. */
    private void boneWeights(AnimGraphInstance instance, State s, int child) {
        AnimGraphBinding binding = instance.binding();
        float[] factors = binding.profileWeights(profileIndex);
        BlendProfileMode mode = binding.profileMode(profileIndex);
        float[] sums = s.accumulated;
        java.util.Arrays.fill(sums, 0f);
        for (int i = 0; i < poses.length; i++) {
            boolean inverse = mode == BlendProfileMode.WEIGHT_FACTOR && child != i;
            float[] perBone = s.boneWeights[i];
            for (int joint = 0; joint < perBone.length; joint++) {
                perBone[joint] = BlendProfileWeights.calculateBoneWeight(factors[joint], mode, s.blends[i],
                        s.startAlphas[i], s.weights[i], inverse);
                sums[joint] += perBone[joint];
            }
        }
        for (int joint = 0; joint < sums.length; joint++) {
            float sum = sums[joint];
            if (sum > ZERO_ANIMWEIGHT_THRESH) {
                if (Math.abs(sum - 1f) > ZERO_ANIMWEIGHT_THRESH) {
                    for (int i = 0; i < poses.length; i++) {
                        s.boneWeights[i][joint] /= sum;
                    }
                }
            } else {
                for (int i = 0; i < poses.length; i++) {
                    s.boneWeights[i][joint] = 1f / poses.length;
                }
            }
        }
    }

    /**
     * Unreal's {@code Evaluate_AnyThread}: the poses with weight, blended — one at full weight passed straight
     * through when there is no profile. Blended as the blend space blends its samples: each into the running result at
     * its share of what has been blended so far, which for weights summing to 1 is the weighted average.
     */
    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = (State) instance.nodeState(stateSlot);
        int first = -1;
        int count = 0;
        for (int i = 0; i < poses.length; i++) {
            if (s.weights[i] > ZERO_ANIMWEIGHT_THRESH) {
                if (first < 0) {
                    first = i;
                }
                count++;
            }
        }
        if (first < 0) {
            // weights that sum to nothing, which the renormalisation above never leaves: Unreal shows the reference
            // pose here; the picked pose is the nearer answer to what was asked for
            poses[Math.max(0, s.lastActive)].evaluate(instance, out);
            return;
        }
        boolean profiled = s.boneWeights != null;
        if (count == 1 && !profiled && s.weights[first] >= 1f - ZERO_ANIMWEIGHT_THRESH) {
            poses[first].evaluate(instance, out);
            return;
        }
        poses[first].evaluate(instance, out);
        if (count == 1 && !profiled) {
            return;
        }
        LocalPose tmp = instance.pool().borrow();
        if (profiled) {
            float[] accumulated = s.accumulated;
            System.arraycopy(s.boneWeights[first], 0, accumulated, 0, accumulated.length);
            for (int i = first + 1; i < poses.length; i++) {
                if (s.weights[i] <= ZERO_ANIMWEIGHT_THRESH) {
                    continue;
                }
                poses[i].evaluate(instance, tmp);
                float[] perBone = s.boneWeights[i];
                for (int joint = 0; joint < perBone.length; joint++) {
                    accumulated[joint] += perBone[joint];
                    s.fractions[joint] = accumulated[joint] > 0f ? perBone[joint] / accumulated[joint] : 0f;
                }
                out.blendPerJoint(tmp, s.fractions);
            }
        } else {
            float accumulated = s.weights[first];
            for (int i = first + 1; i < poses.length; i++) {
                float poseWeight = s.weights[i];
                if (poseWeight <= ZERO_ANIMWEIGHT_THRESH) {
                    continue;
                }
                poses[i].evaluate(instance, tmp);
                accumulated += poseWeight;
                out.blendWith(tmp, poseWeight / accumulated);
            }
        }
        instance.pool().release(tmp);
    }

    /** A pose's weight now — for tests and the editor's overlay. */
    public float weight(AnimGraphInstance instance, int pose) {
        return ((State) instance.nodeState(stateSlot)).weights[pose];
    }
}
