package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageEvalState;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontagePose;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Where montages enter the pose graph — Unreal's {@code FAnimNode_Slot} with
 * {@code FAnimInstanceProxy::SlotEvaluatePose} folded in (doc 24 §4.3, §4.9.2).
 *
 * <p>Reads the {@link MontagePlayer}'s evaluation snapshot, never the live instances: the game
 * thread advances montages before the frame forks and this runs on a worker afterwards. Every
 * montage playing on this node's slot is sampled at its snapshot position and blended over the
 * source by weight; the source is updated only for the weight it has left
 * ({@code SourceWeight = 1 − Σ montage weight}), and not at all once the montages own the pose.
 *
 * <p><b>What is left out</b>, on purpose: additive slots and the per-bone blend-profile path
 * (§9-16); sync groups (§9-10). A montage's clip is bound to the skeleton here, lazily and per
 * clip, because which clips will play is not known when the graph is bound.
 */
public final class SlotNode extends AnimNode {

    private final String slotName;
    private final AnimNode source;

    /** One montage clip against this graph's skeleton — {@code ClipBinding} plus its cursors. */
    static final class Bound {
        final ClipBinding binding;
        final SampleCursors cursors;
        final int[] curveSlots;

        Bound(ClipBinding binding, SampleCursors cursors, int[] curveSlots) {
            this.binding = binding;
            this.cursors = cursors;
            this.curveSlots = curveSlots;
        }
    }

    /** One montage's own curves against this instance: where each lands, and where each was last read. */
    static final class MontageCurves {
        final int[] slots;
        final int[] cursors;

        MontageCurves(int count) {
            slots = new int[count];
            cursors = new int[count];
            java.util.Arrays.fill(cursors, -1);
        }
    }

    static final class State {
        float slotWeight;
        float sourceWeight;
        final Map<Clip, Bound> bound = new HashMap<>();
        /** Each montage's own curves, resolved to this instance's curve table. Same cap as {@link #bound}. */
        final Map<Montage, MontageCurves> montageCurves = new HashMap<>();
        /** Scratch for one curve sample — this runs every update and must not allocate. */
        final float[] curveSample = new float[1];
        final Vector3f travel = new Vector3f();
    }

    public SlotNode(String slotName, AnimNode source, int stateSlot) {
        super(stateSlot);
        this.slotName = slotName;
        this.source = source;
    }

    public String slotName() {
        return slotName;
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
     * {@code Update_AnyThread} + {@code GetSlotWeight}: how much of this pose the montages take,
     * the source updated for the rest, and the slot's relevance reported for the notify gate.
     */
    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        MontagePlayer montages = instance.montages();
        float total = totalWeight(montages);
        s.slotWeight = Math.min(1f, total);
        s.sourceWeight = 1f - s.slotWeight;
        if (montages != null) {
            // ⚠️ The SLOT's weight, not this node's. Unreal reports SlotNodeWeight
            // (AnimNode_Slot.cpp:58); the node's own weight says whether the node is being asked
            // for a pose, which is true of a slot with nothing playing on it.
            montages.noteSlotRelevance(slotName, relevant(weight) && relevant(s.slotWeight));
        }
        if (relevant(s.sourceWeight)) {
            source.update(instance, weight * s.sourceWeight, dt);
        }
        if (montages != null && s.slotWeight > RELEVANCY_EPS) {
            contributeCurves(instance, s, montages, weight, total);
        }
    }

    /** Σ weight of every snapshot montage that has segments on this slot. */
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
     * The named curves each montage contributes, by its share of this node's weight — the segment
     * clip's, and the montage's own on top of them.
     *
     * <p>⚠️ <b>On top of, not beside.</b> Unreal extracts the slot's pose — which carries the segment
     * clip's curves — and then folds the montage's own in with {@code FBlendedCurve::Combine}
     * ({@code AnimInstanceProxy.cpp:1636-1641}, and again at {@code :1969-1973} for the additive
     * pass), and Combine <i>overwrites</i> an element it already has rather than adding to it. So a
     * montage curve called {@code FootIK} replaces what the clip playing under it says {@code FootIK}
     * is, for as long as that montage is the one being asked — and two montages still blend against
     * each other by weight, because each contributes its own share.
     *
     * <p>⚠️ <b>The montage's own curves do not depend on there being a segment here.</b> Unreal's
     * Combine sits outside the pose extraction and runs for any valid slot; the gap between two
     * segments is a hole in the <i>animation</i>, not in the montage's curve. Nesting it inside the
     * segment lookup made a curve go silent for the length of the gap.
     */
    private void contributeCurves(AnimGraphInstance instance, State s, MontagePlayer montages, float weight,
                                  float total) {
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
                    Bound bound = bind(instance, s, clip);
                    float time = MontagePose.sampleTime(clip,
                            track.segments().get(segmentIndex).animPositionAt(position));
                    for (int c = 0; c < bound.curveSlots.length; c++) {
                        if (montage.curve(clip.curve(c).name()) != null) {
                            continue;   // the montage overrides this one — Combine, not accumulate
                        }
                        instance.accumulateCurve(bound.curveSlots[c], share * bound.cursors.sampleCurve(clip, c, time));
                    }
                }
            }
            contributeMontageCurves(instance, s, montage, state.position(), share);
        }
    }

    /**
     * One montage's own curves, sampled in MONTAGE time — they are authored against its timeline.
     *
     * <p>⚠️ Nothing here allocates. This runs once per playing montage per update, on the animation
     * path: the slot table and the sample cursors are cached per montage beside the clip bindings
     * ({@link Bound}), and the one float the sampler writes into is the state's own. The cursors are
     * what make a curve sample O(1) rather than a scan from the first key — the same trick
     * {@code SampleCursors} plays for a clip's curves.
     */
    private void contributeMontageCurves(AnimGraphInstance instance, State s, Montage montage,
                                         float position, float share) {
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
     * {@code Evaluate_AnyThread} → {@code SlotEvaluatePose}: the source for what weight it kept,
     * then each montage's pose folded in by weight. Weights over 1 in total normalise themselves:
     * every pose is blended in at its share of what has been accumulated so far.
     */
    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        MontagePlayer montages = instance.montages();
        if (montages == null || s.slotWeight <= RELEVANCY_EPS) {
            source.evaluate(instance, out);
            return;
        }
        float sourceWeight = clamp01(s.sourceWeight);
        float accumulated;
        if (sourceWeight > RELEVANCY_EPS) {
            source.evaluate(instance, out);
            accumulated = sourceWeight;
        } else {
            // the first montage pose replaces this outright (alpha 1); it only shows through when
            // every montage on the slot is weightless, which is the reference pose Unreal shows too
            instance.binding().skeleton().copyBindPoseTo(out);
            accumulated = 0f;
        }
        LocalPose sample = instance.pool().borrow();
        for (int i = 0; i < montages.evalCount(); i++) {
            MontageEvalState state = montages.evalState(i);
            float w = state.weight();
            if (w <= RELEVANCY_EPS || !state.montage().isValidSlot(slotName)) {
                continue;
            }
            samplePose(instance, s, state, sample);
            out.blendWith(sample, w / (accumulated + w));
            accumulated += w;
        }
        instance.pool().release(sample);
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
        Bound bound = bind(instance, s, clip);
        clip.sample(time, bound.binding, dest, bound.cursors);
        // The root's travel stays in the pose unless this montage is actually taking it as
        // movement. ⚠️ "Taking it" means the FIRST slot track: that is the only one
        // MontagePlayer extracts from (Unreal's ExtractRootMotionFromTrackRange). Stripping it
        // from a second slot's clip as well would lose the travel entirely — not in the pose,
        // not on the owner.
        RootMotionTrack motion = clip.rootMotion();
        boolean taken = slotIndex == 0 && clip.enableRootMotion()
                && instance.rootMotionMode() != RootMotionMode.NO_ROOT_MOTION_EXTRACTION;
        if (motion != null && !taken) {
            RootMotionSupport.applyTravelToPose(bound.binding, dest, motion.samplePosition(time, s.travel));
        }
    }

    private static float clampToTrack(float position, MontageSlotTrack track) {
        return Math.max(0f, Math.min(position, track.length()));
    }

    /**
     * How many montage clips one slot keeps bindings for. ⚠️ A cap, because the map is keyed by
     * clip and a character that plays fifty different montages over its life would otherwise hold
     * fifty bindings until its graph is rebuilt. Cleared wholesale rather than evicted one by one:
     * the cost of a miss is one bind, and a slot showing more than this many distinct clips inside
     * one session is not the case worth optimising.
     *
     * <p>The graph-less server path keeps the same cap for the same reason and by the same rule —
     * see {@link MontagePose.Cache}, whose copy of this number is deliberately the same one.
     */
    private static final int MAX_BOUND_CLIPS = 16;

    private Bound bind(AnimGraphInstance instance, State s, Clip clip) {
        Bound bound = s.bound.get(clip);
        if (bound == null) {
            if (s.bound.size() >= MAX_BOUND_CLIPS) {
                s.bound.clear();
            }
            int[] curveSlots = new int[clip.curveCount()];
            for (int c = 0; c < curveSlots.length; c++) {
                curveSlots[c] = instance.internCurve(clip.curve(c).name());
            }
            bound = new Bound(ClipBinding.bind(clip, instance.binding().skeleton()), new SampleCursors(clip), curveSlots);
            s.bound.put(clip, bound);
        }
        return bound;
    }
}
