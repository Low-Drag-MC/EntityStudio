package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.clip.AdditiveSampler;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAdditive;
import com.lowdragmc.entitystudio.core.montage.MontageBoneBlend;
import com.lowdragmc.entitystudio.core.montage.MontageEvalState;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Where montages enter the pose graph — Unreal's {@code FAnimNode_Slot} with
 * {@code FAnimInstanceProxy::SlotEvaluatePose} folded in (doc 24 §4.3, §4.9.2).
 *
 * <p>Reads the {@link MontagePlayer}'s evaluation snapshot, never the live instances: the game thread advances
 * montages before the frame forks and this runs on a worker afterwards. Every montage playing on this node's slot is
 * sampled at its snapshot position and blended over the source by weight; the source is updated only for the weight
 * the non-additive montages leave it (renormalised by the total when that exceeds 1, so additives raise its share), and
 * not at all once they own the pose, unless the node is set to always update it.
 *
 * <p>Left out on purpose: sync groups (doc 24 §9). A montage's clip is bound to the skeleton here, lazily and per
 * clip, because which clips will play is not known when the graph is bound; so is the per-bone table a montage's blend
 * names ({@link MontageBoneBlend}, doc 24 §4.15).
 */
public final class SlotNode extends AnimNode {

    /** Unreal's {@code FAnimWeight::GetSmallestRelevantWeight}. */
    private static final float SMALLEST_RELEVANT = 2f * RELEVANCY_EPS;

    private final String slotName;
    private final AnimNode source;

    /** One montage clip against this graph's skeleton — {@code ClipBinding} plus its cursors. */
    static final class Bound {
        final ClipBinding binding;
        final SampleCursors cursors;
        final int[] curveSlots;
        /** Null unless the clip is additive — then this is how it becomes a delta (doc 30 §3.4). */
        @Nullable
        final AdditiveSampler additive;

        Bound(ClipBinding binding, SampleCursors cursors, int[] curveSlots, @Nullable AdditiveSampler additive) {
            this.binding = binding;
            this.cursors = cursors;
            this.curveSlots = curveSlots;
            this.additive = additive;
        }
    }

    /** One montage's own curves against this instance: where each lands, and where each was last read. */
    static final class MontageCurves {
        final int[] slots;
        final int[] cursors;

        MontageCurves(int count) {
            slots = new int[count];
            cursors = new int[count];
            Arrays.fill(cursors, -1);
        }
    }

    static final class State {
        float slotWeight;
        float sourceWeight;
        /**
         * The slot's total montage weight, additives included and not clamped — Unreal's {@code out_TotalNodeWeight}.
         * Over 1 it is what every pose's weight is divided by in the scalar path.
         */
        float totalWeight;

        final Map<Clip, Bound> bound = new HashMap<>();
        /** Each montage's own curves, resolved to this instance's curve table. Same cap as {@link #bound}. */
        final Map<Montage, MontageCurves> montageCurves = new HashMap<>();
        /** The blend profiles the playing montages named, expanded against this graph's skeleton. */
        final MontageBoneBlend.Cache profiles = new MontageBoneBlend.Cache();
        /** Made on the first blend that names a table, and never again — see {@link #evaluatePerBone}. */
        @Nullable
        MontageBoneBlend.Scratch perBone;
        /** Scratch for one curve sample — this runs every update and must not allocate. */
        final float[] curveSample = new float[1];

        final Vector3f travel = new Vector3f();
    }

    /**
     * Whether this slot shows the main blueprint's montages rather than this graph's own: a weapon's blueprint showing
     * the body's attack on the weapon's bones (doc 76 §10.4). Their notifies fire on the main, and this slot does not
     * count toward their relevance.
     */
    private final boolean fromMain;

    /** Whether the source goes on while a montage covers all of it — Unreal's {@code bAlwaysUpdateSourcePose}. */
    private final boolean alwaysUpdateSource;

    public SlotNode(String slotName, AnimNode source, int stateSlot) {
        this(slotName, source, false, stateSlot);
    }

    public SlotNode(String slotName, AnimNode source, boolean fromMain, int stateSlot) {
        this(slotName, source, fromMain, false, stateSlot);
    }

    public SlotNode(String slotName, AnimNode source, boolean fromMain, boolean alwaysUpdateSource, int stateSlot) {
        super(stateSlot);
        this.slotName = slotName;
        this.source = source;
        this.fromMain = fromMain;
        this.alwaysUpdateSource = alwaysUpdateSource;
    }

    @Nullable
    private MontagePlayer montagesOf(AnimGraphInstance instance) {
        return fromMain ? instance.mainMontages() : instance.montages();
    }

    public String slotName() {
        return slotName;
    }

    public boolean fromMain() {
        return fromMain;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State();
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    /**
     * {@code Update_AnyThread} + {@code GetSlotWeight}: how much of this pose the montages take, the source updated
     * for the rest, and the slot's relevance reported for the notify gate.
     */
    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        MontagePlayer montages = montagesOf(instance);
        float total = totalWeight(montages);
        s.totalWeight = total;
        s.slotWeight = Math.min(1f, total);
        // 1 - NonAdditiveTotalWeight, renormalised when the slot's total went over 1, as Unreal's GetSlotWeight
        s.sourceWeight = 1f - nonAdditiveWeight(montages) / Math.max(1f, total);
        if (montages != null && montages == instance.montages()) {
            // the slot's weight, not this node's, as Unreal reports SlotNodeWeight: the node's own weight says whether
            // it is asked for a pose, which is true of a slot with nothing playing on it
            montages.noteSlotRelevance(slotName, relevant(weight) && relevant(s.slotWeight));
        }
        float share = alwaysUpdateSource ? Math.max(SMALLEST_RELEVANT, s.sourceWeight) : s.sourceWeight;
        if (relevant(share)) {
            source.update(instance, weight * share, dt);
        }
        if (montages != null && s.slotWeight > RELEVANCY_EPS) {
            contributeCurves(instance, s, montages, weight, total);
        }
    }

    /**
     * Σ weight of every snapshot montage that has segments on this slot, additive ones included — Unreal's
     * {@code NewSlotNodeWeight} / {@code out_TotalNodeWeight}. It says whether the slot is relevant at all, and
     * normalises the curve shares.
     */
    private float totalWeight(MontagePlayer montages) {
        if (montages == null) {
            return 0f;
        }
        float total = 0f;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.montage().isValidSlot(slotName)) {
                total += state.weight();
            }
        }
        return total;
    }

    /**
     * Σ weight of the non-additive montages on this slot — Unreal's {@code NonAdditiveTotalWeight}; the source's weight
     * is one minus it.
     *
     * <p>An additive montage does not replace what the graph is doing, it is added on top, so a recoil at full weight
     * must leave the run underneath at full weight too. Counting it against the source would fade the graph out and
     * add the recoil to the bind pose ({@code AdditiveSlotTest} covers this).
     */
    private float nonAdditiveWeight(MontagePlayer montages) {
        if (montages == null) {
            return 0f;
        }
        float total = 0f;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.montage().isValidSlot(slotName)
                    && !MontageAdditive.kindOf(state, slotName).isAdditive()) {
                total += state.weight();
            }
        }
        return total;
    }

    /**
     * The named curves each montage contributes, by its share of this node's weight: the segment clip's, and the
     * montage's own on top of them.
     *
     * <p>On top of, not beside: Unreal extracts the slot's pose (carrying the segment clip's curves) and then folds the
     * montage's own in with {@code FBlendedCurve::Combine}, in the additive pass too, and Combine overwrites an element
     * it already has rather than adding to it. So a montage curve called {@code FootIK} replaces what the clip under it
     * says {@code FootIK} is, while two montages still blend against each other by weight, each contributing its share.
     *
     * <p>The montage's own curves do not depend on there being a segment here: Unreal's Combine sits outside the pose
     * extraction and runs for any valid slot, and the gap between two segments is a hole in the animation, not in the
     * montage's curve. Nested inside the segment lookup, a curve went silent for the length of the gap.
     */
    private void contributeCurves(
            AnimGraphInstance instance, State s, MontagePlayer montages, float weight, float total) {
        float normalise = total > 1f ? 1f / total : 1f;
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            Montage montage = state.montage();
            int slotIndex = montage.slotIndex(slotName);
            if (slotIndex < 0 || !montage.isValidSlot(slotName)) {
                continue;
            }
            float share = weight * state.weight() * normalise;
            MontageSlotTrack track = montage.slotTrack(slotIndex);
            float position = clampToTrack(state.position(), track);
            int segmentIndex = track.segmentIndexAt(position);
            if (segmentIndex >= 0) {
                Clip clip = state.instance().clip(slotIndex, segmentIndex);
                if (clip != null && clip.curveCount() > 0) {
                    Bound bound = bind(instance, s, clip, state.instance().baseClip(slotIndex, segmentIndex));
                    float time = MontagePose.sampleTime(
                            clip, track.segments().get(segmentIndex).animPositionAt(position));
                    for (int c = 0; c < bound.curveSlots.length; c++) {
                        if (montage.curve(clip.curve(c).name()) != null) {
                            continue; // the montage overrides this one — Combine, not accumulate
                        }
                        // an additive segment's curves are deltas, as its pose is and as a Sequence Player's are
                        float value = bound.additive != null
                                ? bound.additive.curveDelta(c, time, bound.cursors)
                                : bound.cursors.sampleCurve(clip, c, time);
                        instance.accumulateCurve(bound.curveSlots[c], share * value);
                    }
                }
            }
            contributeMontageCurves(instance, s, montage, state.position(), share);
        }
    }

    /**
     * One montage's own curves, sampled in montage time, the timeline they are authored against.
     *
     * <p>Allocates nothing, as it runs per playing montage per update: the slot table and the sample cursors are cached
     * per montage beside the clip bindings ({@link Bound}), and the sampler writes into the state's own float. The
     * cursors make a curve sample O(1) rather than a scan from the first key, as {@code SampleCursors} does for a
     * clip's curves.
     */
    private void contributeMontageCurves(
            AnimGraphInstance instance, State s, Montage montage, float position, float share) {
        if (montage.curveCount() == 0) {
            return;
        }
        MontageCurves bound = s.montageCurves.get(montage);
        if (bound == null) {
            if (s.montageCurves.size() >= MAX_BOUND_CLIPS) {
                s.montageCurves.clear();
            }
            bound = new MontageCurves(montage.curveCount());
            for (int c = 0; c < bound.slots.length; c++) {
                bound.slots[c] = instance.internCurve(montage.curve(c).name());
            }
            s.montageCurves.put(montage, bound);
        }
        float at = Math.max(0f, position);
        for (int c = 0; c < bound.slots.length; c++) {
            bound.cursors[c] = montage.curve(c).sample(at, bound.cursors[c], s.curveSample);
            instance.accumulateCurve(bound.slots[c], share * s.curveSample[0]);
        }
    }

    /**
     * {@code Evaluate_AnyThread} → {@code SlotEvaluatePose}: the source for what weight it kept, then each montage's
     * pose folded in by weight. Weights over 1 in total normalise themselves: every pose is blended in at its share of
     * what has been accumulated so far.
     */
    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        MontagePlayer montages = montagesOf(instance);
        if (montages == null || s.slotWeight <= RELEVANCY_EPS) {
            source.evaluate(instance, out);
            return;
        }
        float sourceWeight = clamp01(s.sourceWeight);
        boolean sourceKept = sourceWeight > RELEVANCY_EPS;
        if (sourceKept) {
            source.evaluate(instance, out);
        } else {
            // the first montage pose replaces this outright (alpha 1); it only shows through when every montage on the
            // slot is weightless, the reference pose Unreal shows too
            instance.binding().skeleton().copyBindPoseTo(out);
        }
        if (anyBlendProfile(instance, s, montages)) {
            evaluatePerBone(instance, s, montages, out, sourceKept);
            return;
        }
        // over a total of 1 every pose's weight is divided by the total, additives included, as Unreal re-normalises:
        // an additive beside an ordinary montage does dilute it. The per-bone path deliberately differs (see its note)
        float scale = 1f / Math.max(1f, s.totalWeight);
        float accumulated = sourceKept ? sourceWeight : 0f;
        LocalPose sample = instance.pool().borrow();
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            float w = state.weight() * scale;
            if (w <= RELEVANCY_EPS
                    || !contributes(state)
                    || MontageAdditive.kindOf(state, slotName).isAdditive()) {
                continue;
            }
            samplePose(instance, s, state, sample);
            out.blendWith(sample, w / (accumulated + w));
            accumulated += w;
        }
        accumulateAdditives(instance, s, montages, out, sample, null, scale);
        instance.pool().release(sample);
    }

    /**
     * The second pass: every additive montage on this slot, added on top of what the first pass blended, as in
     * Unreal's two passes.
     *
     * <p>After the normalisation, never inside it: an additive pose is a delta applied to the result, not one of the
     * poses being blended between, and taking part in "everybody's share of one" would dilute it by whatever else
     * happened to be playing.
     *
     * @param perJoint per-joint weights when a blend profile is running, else null for the scalar weight — the same
     * asymmetry as the non-additive path
     * @param scale what the scalar path divides every weight by; the per-bone path passes 1, because Unreal explicitly
     * does not normalise additives there ("we don't normalize the additive poses")
     */
    private void accumulateAdditives(
            AnimGraphInstance instance,
            State s,
            MontagePlayer montages,
            LocalPose out,
            LocalPose sample,
            @Nullable MontageBoneBlend.Scratch perJoint,
            float scale) {
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            AdditiveType kind = MontageAdditive.kindOf(state, slotName);
            if (state.weight() <= RELEVANCY_EPS || !contributes(state) || !kind.isAdditive()) {
                continue;
            }
            samplePose(instance, s, state, sample);
            Skeleton rig = instance.binding().skeleton();
            if (kind.isMeshSpaceRotation()) {
                out.toMeshRotation(rig);
            }
            if (perJoint != null) {
                MontageBoneBlend.fill(perJoint.weights, profileOf(instance, s, state), state);
                out.accumulateAdditivePerJoint(sample, perJoint.weights);
            } else {
                out.accumulateAdditive(sample, state.weight() * scale);
            }
            if (kind.isMeshSpaceRotation()) {
                out.meshRotationToLocal(rig);
            }
        }
    }

    /**
     * Whether any montage on this slot is blending under a per-bone profile, which sends the whole slot down the
     * per-bone path, as in Unreal.
     *
     * <p>Asked before anything is evaluated, and false in every frame with no profile in play: a montage's blend is one
     * number per bone for at most the length of its blend in and out, and the scalar path must stay as it was for
     * everything else.
     */
    private boolean anyBlendProfile(AnimGraphInstance instance, State s, MontagePlayer montages) {
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (state.weight() <= RELEVANCY_EPS
                    || !state.montage().isValidSlot(slotName)
                    || state.blendProfile().isEmpty()) {
                continue;
            }
            if (s.profiles.resolve(
                            instance.binding().skeleton(),
                            state.blendProfile(),
                            instance.binding().skeletonResolver())
                    != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * The same blend, one weight per joint — {@code SlotEvaluatePoseWithBlendProfiles}.
     *
     * <p>Two passes, because a joint's share is not known until every montage has said what it wants of that joint:
     * the first adds up each montage's per-joint weights, the second blends each pose in at its share of what has
     * accumulated, seeded with what the pose underneath keeps ({@link MontageBoneBlend#seed}). A montage with no
     * profile takes part with its scalar weight on every joint, so a profiled montage beside it still normalises
     * against it.
     *
     * <p>Curves are not touched here; they are accumulated in {@code updateNode} at the scalar weight, Unreal's own
     * asymmetry: a curve has no bones to be weighted per.
     *
     * <p>Each montage's weights are computed once per pass rather than kept in a row per pose as Unreal does
     * ({@code PerBoneWeights[pose][bone]}): one multiply, or two easing curves, per joint per montage while a profile
     * runs, against a second dimension to grow and bound. The trade to revisit if this shows up in a profile.
     */
    private void evaluatePerBone(
            AnimGraphInstance instance, State s, MontagePlayer montages, LocalPose out, boolean sourceKept) {
        MontageBoneBlend.Scratch bone = MontageBoneBlend.scratchFor(
                s.perBone, instance.binding().skeleton().jointCount());
        s.perBone = bone;
        bone.reset();
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (!blendsPerJoint(state)) {
                continue;
            }
            MontageBoneBlend.fill(bone.weights, profileOf(instance, s, state), state);
            MontageBoneBlend.accumulate(bone.totals, bone.weights);
        }
        MontageBoneBlend.seed(bone.accumulated, bone.totals, sourceKept);
        LocalPose sample = instance.pool().borrow();
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            if (!blendsPerJoint(state)) {
                continue;
            }
            MontageBoneBlend.fill(bone.weights, profileOf(instance, s, state), state);
            MontageBoneBlend.step(bone.alphas, bone.accumulated, bone.weights);
            samplePose(instance, s, state, sample);
            out.blendPerJoint(sample, bone.alphas);
        }
        // and the additives on top, with their own per-bone weights, as in Unreal
        accumulateAdditives(instance, s, montages, out, sample, bone, 1f);
        instance.pool().release(sample);
    }

    private boolean contributes(MontageEvalState state) {
        return state.weight() > RELEVANCY_EPS && state.montage().isValidSlot(slotName);
    }

    /** Contributes to the normalised blend — that is, contributes and is not additive. */
    private boolean blendsPerJoint(MontageEvalState state) {
        return contributes(state) && !MontageAdditive.kindOf(state, slotName).isAdditive();
    }

    @Nullable
    private MontageBoneBlend.Profile profileOf(AnimGraphInstance instance, State s, MontageEvalState state) {
        return s.profiles.resolve(
                instance.binding().skeleton(),
                state.blendProfile(),
                instance.binding().skeletonResolver());
    }

    /** {@code FAnimTrack::GetAnimationPose}: the segment under the position, sampled in clip time. */
    private void samplePose(AnimGraphInstance instance, State s, MontageEvalState state, LocalPose dest) {
        AnimGraphBinding binding = instance.binding();
        binding.skeleton().copyBindPoseTo(dest);
        Montage montage = state.montage();
        int slotIndex = montage.slotIndex(slotName);
        MontageSlotTrack track = montage.slotTrack(slotIndex);
        float position = clampToTrack(state.position(), track);
        int segmentIndex = track.segmentIndexAt(position);
        if (segmentIndex < 0) {
            return;
        }
        Clip clip = state.instance().clip(slotIndex, segmentIndex);
        if (clip == null) {
            return;
        }
        MontageSegment segment = track.segments().get(segmentIndex);
        float time = MontagePose.sampleTime(clip, segment.animPositionAt(position));
        Bound bound = bind(instance, s, clip, state.instance().baseClip(slotIndex, segmentIndex));
        // The root's travel stays in the pose unless this montage takes it as movement, which only the first slot
        // track can: it is the only one MontagePlayer extracts from (Unreal's ExtractRootMotionFromTrackRange).
        // Stripping it from a second slot's clip too would lose the travel entirely, from the pose and the owner.
        // A locked clip's root is held at its first frame whether or not the travel is taken (Unreal: extracting,
        // or bForceRootLock). A preview playing in place takes it whatever the mode, as Ignore Root Motion would.
        // The main's montages go by the main's mode: the travel it takes is out of its pose and so out of this one.
        RootMotionTrack motion = clip.rootMotion();
        boolean taken = slotIndex == 0
                && clip.enableRootMotion()
                && (instance.rootsHeldInPlace()
                        || instance.montageRootMotionMode(montagesOf(instance))
                                != RootMotionMode.NO_ROOT_MOTION_EXTRACTION);
        if (bound.additive != null) {
            // an additive segment contributes a delta, its travel by the same rule
            bound.additive.sample(time, dest, bound.cursors, !taken);
            return;
        }
        clip.sample(time, bound.binding, dest, bound.cursors);
        if (motion != null && clip.forceRootLock()) {
            bound.binding.lockRoot(dest, motion);
        } else if (motion != null && !taken) {
            RootMotionSupport.applyToPose(
                    bound.binding, dest, RootMotionSupport.travelInPose(motion, time, s.travel), motion.turnAt(time));
        }
    }

    private static float clampToTrack(float position, MontageSlotTrack track) {
        return Math.max(0f, Math.min(position, track.length()));
    }

    /**
     * How many montage clips one slot keeps bindings for. A cap, because the map is keyed by clip and a character
     * playing fifty different montages over its life would otherwise hold fifty bindings until its graph is rebuilt.
     * Cleared wholesale rather than evicted one by one: a miss costs one bind, and a slot showing more distinct clips
     * than this in one session is not worth optimising. The graph-less server path ({@link MontagePose.Cache}) keeps
     * the same cap by the same rule, deliberately.
     */
    private static final int MAX_BOUND_CLIPS = 16;

    private Bound bind(AnimGraphInstance instance, State s, Clip clip, @Nullable Clip baseClip) {
        Bound bound = s.bound.get(clip);
        if (bound == null) {
            if (s.bound.size() >= MAX_BOUND_CLIPS) {
                s.bound.clear();
            }
            int[] curveSlots = new int[clip.curveCount()];
            for (int c = 0; c < curveSlots.length; c++) {
                curveSlots[c] = instance.internCurve(clip.curve(c).name());
            }
            Skeleton rig = instance.binding().skeleton();
            ClipBinding clipBinding =
                    ClipBinding.bind(clip, rig, instance.binding().skeletonResolver());
            AdditiveSampler additive = AdditiveSampler.of(clip, clipBinding, rig, baseClip);
            if (additive != null && !additive.issue().isEmpty()) {
                // a montage's clips are resolved per play, so this cannot go in the graph's binding diagnostics; once
                // per cause, as the rest of the runtime does
                WarnOnce.warn("montage-additive:" + clip.name(), "{}", additive.issue());
            }
            bound = new Bound(clipBinding, new SampleCursors(clip), curveSlots, additive);
            s.bound.put(clip, bound);
        }
        return bound;
    }
}
