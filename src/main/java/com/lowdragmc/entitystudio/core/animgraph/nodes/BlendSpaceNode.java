package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.clip.BlendAxisFilter;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.BlendSpaceBinding;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Plays a {@link BlendSpace}: the X (and Y) inputs pick a point in the space, the samples around it
 * get barycentric weights, and their poses are blended (design doc 06 §5.7).
 *
 * <p>The part that makes it a blend space rather than "a blend of players" is the <b>shared
 * normalized phase</b>: every sample plays at the same fraction of its own cycle, and that fraction
 * advances at a rate set by the weighted blend of the samples' durations. A 1.2s walk and a 0.7s
 * run therefore stay foot-locked to each other through the whole transition — blending them at
 * independent rates is exactly what produces sliding feet.
 *
 * <p>Inputs are smoothed per axis before they are used ({@link BlendSpace.Axis#smoothing}, run by a
 * {@link BlendAxisFilter} per axis — Unreal's {@code FBlendFilter}); a gameplay speed that snaps
 * from 0 to 6 would otherwise pop the blend. The smoothed point is then clamped to the axes, or
 * folded round the ones that wrap, and that is where the space is sampled.
 */
public final class BlendSpaceNode extends AnimNode implements PhasedPlayer {

    private final String blendSpaceName;
    private final ValuePin x;
    private final ValuePin y;
    /**
     * <b>How fast the shared phase advances</b>, 1 = the blended cycle length.
     * {@code FAnimNode_BlendSpacePlayer::PlayRate}, and the twin of {@link SequencePlayerNode}'s.
     *
     * <p>⚠️ It scales the <b>phase</b>, not the samples' own times: everything downstream — sampling,
     * notifies, root motion, curves — is already expressed against the shared phase, so playing the
     * space faster speeds all of them up together and the foot-lock the shared phase exists for is
     * untouched. Scaling per-sample times instead is the thing this node is built not to do.
     *
     * <p>Why a locomotion set needs it: in-place walk cycles carry no stride, so nothing relates the
     * speed the body travels at to the speed its legs move at. Without this pin the only knob is how
     * fast the character <i>travels</i>, which slides the feet rather than moving them.
     */
    private final ValuePin playRate;
    /**
     * The instance reference lane this player takes its asset from, or {@code -1} for the ordinary
     * kind named at compile time — the twin of {@link SequencePlayerNode}'s clip lane, and there
     * for the same reason: an asset cannot travel through a float register machine.
     */
    private final int spaceRefIndex;

    private final int syncGroup;
    private final SyncRole syncRole;

    public BlendSpaceNode(String blendSpaceName, ValuePin x, ValuePin y, int stateSlot) {
        this(blendSpaceName, x, y, ValuePin.constant(1f), -1, SyncRole.DEFAULT, stateSlot);
    }

    public BlendSpaceNode(
            String blendSpaceName,
            ValuePin x,
            ValuePin y,
            ValuePin playRate,
            int syncGroup,
            SyncRole syncRole,
            int stateSlot) {
        this(blendSpaceName, -1, x, y, playRate, syncGroup, syncRole, stateSlot);
    }

    public BlendSpaceNode(
            String blendSpaceName,
            int spaceRefIndex,
            ValuePin x,
            ValuePin y,
            ValuePin playRate,
            int syncGroup,
            SyncRole syncRole,
            int stateSlot) {
        super(stateSlot);
        this.blendSpaceName = blendSpaceName;
        this.spaceRefIndex = spaceRefIndex;
        this.x = x;
        this.y = y;
        this.playRate = playRate;
        this.syncGroup = syncGroup;
        this.syncRole = syncRole;
    }

    public String blendSpaceName() {
        return blendSpaceName;
    }

    /** Whether this player's asset is named by a variable rather than settled at bind time. */
    public boolean isAssetDriven() {
        return spaceRefIndex >= 0;
    }

    static final class State {
        BlendSpaceBinding binding; // null when the asset did not resolve
        /** The reference this state's blend space was resolved from, for the driven kind. */
        String boundRef = "";

        float[] weights;
        SampleCursors[] cursors;
        float phase; // normalized [0, 1)
        float prevPhase;
        float duration; // blended, this frame
        final BlendAxisFilter filterX = new BlendAxisFilter();
        final BlendAxisFilter filterY = new BlendAxisFilter();
        float lastWeight;
        boolean justReset;
        /** Per sample: that clip's curve order → the instance's table. Shared arrays, resolved once. */
        int[][] curveSlots;
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        // A driven player has nothing to resolve yet — the variable is only readable once the
        // instance is running, so the first update binds it.
        bindTo(s, binding, spaceRefIndex < 0 ? binding.blendSpace(blendSpaceName) : null);
        resetState(s);
        return s;
    }

    /** (Re)sizes the per-sample arrays for whichever blend space this player is now playing. */
    private static void bindTo(State s, AnimGraphBinding binding, BlendSpaceBinding space) {
        s.binding = space;
        int samples = space == null ? 0 : space.sampleCount();
        s.weights = new float[samples];
        s.cursors = new SampleCursors[samples];
        s.curveSlots = new int[samples][];
        for (int i = 0; i < samples; i++) {
            Clip clip = space.clip(i);
            // runtimeCurveSlotsFor, not curveSlotsFor: a space bound at run time has clips the
            // bind-time table never saw, and the ones it has no column for come back as -1
            s.curveSlots[i] = binding.runtimeCurveSlotsFor(clip);
            if (clip != null) {
                s.cursors[i] = new SampleCursors(clip);
            }
        }
    }

    /**
     * Re-resolves the asset when the variable driving it has moved — see
     * {@code SequencePlayerNode#clipOf}, which this mirrors, including re-seeding the phase: a
     * blend space swapped under a running phase would come in part-way through its own cycle.
     */
    private void refreshDrivenAsset(AnimGraphInstance instance, State s) {
        if (spaceRefIndex < 0) {
            return;
        }
        Object ref = instance.getRef(spaceRefIndex);
        String name = ref instanceof String text ? text : "";
        if (name.equals(s.boundRef)) {
            return;
        }
        s.boundRef = name;
        bindTo(s, instance.binding(), instance.binding().dynamicBlendSpace(name));
        resetState(s);
    }

    private void resetState(State s) {
        s.phase = 0f;
        s.prevPhase = 0f;
        s.lastWeight = 0f;
        s.justReset = true;
        // the next input is taken as it is: easing in from a stale one would walk the blend across
        // the whole space every time a state is re-entered (Unreal re-initialises its filter here too)
        s.filterX.reset();
        s.filterY.reset();
        Arrays.fill(s.weights, 0f);
        for (SampleCursors cursors : s.cursors) {
            if (cursors != null) {
                cursors.reset();
            }
        }
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        resetState(state(instance));
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        refreshDrivenAsset(instance, s);
        s.lastWeight = weight;
        if (s.binding == null || s.weights.length == 0) {
            return;
        }
        BlendSpace space = s.binding.space();
        float targetX = x.eval(instance);
        float targetY = y == null ? 0f : y.eval(instance);
        float filteredX = s.filterX.update(targetX, space.axisX(), dt);
        float filteredY = space.axisY() == null ? targetY : s.filterY.update(targetY, space.axisY(), dt);

        // the solver clamps each axis, or folds a wrapping one round, before it looks for a triangle
        s.binding.solve(filteredX, filteredY, s.weights);
        s.duration = s.binding.blendedDuration(s.weights);

        boolean placed = s.justReset;
        float from = s.phase;
        float prev = placed ? s.phase - 1e-6f : s.phase;
        s.justReset = false;
        float phase = s.phase;
        if (syncGroup >= 0 && syncRole == SyncRole.CAN_BE_LEADER) {
            // ⚠️ The rate-scaled length, not the blended one: a group led by a blend space playing at
            // twice speed has to run at twice speed, or the leader's own followers would contradict
            // the leader. SequencePlayerNode reports naturalDuration for the same reason.
            instance.reportSyncCandidate(syncGroup, weight, naturalDuration(instance));
        }
        float groupDelta = syncGroup < 0 ? -1f : instance.syncPhaseDelta(syncGroup);
        if (groupDelta >= 0f) {
            // the group sets the rate; this node is already normalized, so it IS the phase delta —
            // and the play rate is deliberately NOT applied on top, because a follower that ran at
            // its own rate would be exactly the unsynced node the group exists to prevent
            phase = wrap(s.phase + groupDelta);
        } else if (s.duration > 1e-6f) {
            phase = wrap(s.phase + dt * playRate.eval(instance) / s.duration);
        }
        s.prevPhase = prev;
        s.phase = phase;
        // the notifies' first crossing takes the start itself rather than a hair behind it — a
        // window that ends there is over (Clip.collectNotifies)
        collectNotifies(instance, s, weight, from, phase, placed);
        contributeRootMotion(instance, s, weight, prev, phase);
        contributeCurves(instance, s, weight, phase);
    }

    /**
     * The node's share of each named curve is the weighted sum of its samples' — so a walk and a run
     * that both carry {@code FootIK} produce the blended value at the blend the character is
     * actually at, not one clip's or the other's.
     *
     * <p>Each sample is read at the shared phase mapped onto its own seconds, which is the same
     * mapping sampling, events and root motion already use (§7 follower rule).
     */
    private void contributeCurves(AnimGraphInstance instance, State s, float weight, float phase) {
        for (int i = 0; i < s.weights.length; i++) {
            int[] slots = s.curveSlots[i];
            if (slots.length == 0) {
                continue;
            }
            Clip clip = s.binding.clip(i);
            float share = weight * s.weights[i];
            float t = phase * clip.duration();
            for (int c = 0; c < slots.length; c++) {
                instance.accumulateCurve(slots[c], s.cursors[i].sampleCurve(clip, c, t) * share);
            }
        }
    }

    /**
     * The node's share of the frame's root motion is the weighted sum of its samples' shares — a
     * walk↔run blend moves the owner at the blended speed rather than at either clip's.
     *
     * <p>Each sample's delta is taken over its own {@code (prev, cur]} in its own seconds, which is
     * the same mapping the shared phase already imposes on sampling and events (§7 follower rule).
     */
    private void contributeRootMotion(AnimGraphInstance instance, State s, float weight, float prevPhase, float phase) {
        // the sequence player's rule: every sample under a mode that drives the owner, else the samples
        // whose own Enable Root Motion is on (Unreal's HasRootMotion) — for a Stride Warping in Graph
        // mode to read; whether the owner takes it is AnimGraphInstance.consumeRootMotion's call
        boolean drives = instance.rootMotionMode().drivesOwner();
        boolean wrapped = phase < prevPhase;
        float to = wrapped ? phase + 1f : phase;
        Vector3f delta = new Vector3f();
        for (int i = 0; i < s.weights.length; i++) {
            Clip clip = s.binding.clip(i);
            float share = s.weights[i];
            if (clip == null
                    || share < RELEVANCY_EPS
                    || clip.rootMotion() == null
                    || !(drives || clip.enableRootMotion())) {
                continue;
            }
            RootMotionTrack motion = clip.rootMotion();
            float duration = clip.duration();
            // looping is forced here: a phase that wrapped means the sample cycled, whatever the
            // clip's own loop flag says — the blend space is what owns the playhead. In the root's
            // heading, as the sequence player takes it (RootMotionTrack.localDeltaBetween).
            motion.localDeltaBetween(prevPhase * duration, to * duration, true, delta);
            instance.accumulateRootMotion(
                    weight * share,
                    delta.x,
                    delta.y,
                    delta.z,
                    motion.deltaYawBetween(prevPhase * duration, to * duration, true));
        }
    }

    private static float wrap(float phase) {
        float p = phase % 1f;
        return p < 0 ? p + 1f : p;
    }

    /**
     * Notifies come from the samples that are actually contributing, each over its own
     * {@code (prev, cur]} in its own time — the same rule a sync-group follower uses (§7).
     *
     * <p>A sample's weight for the queue's threshold is {@code weight × share}: its real share of
     * the final pose, the same number its root motion is accumulated at. Whether the blend space
     * leads its sync group is asked with no clip, because a blend space reports none as leader
     * (see {@code reportSyncCandidate}).
     */
    private void collectNotifies(
            AnimGraphInstance instance, State s, float weight, float prevPhase, float phase, boolean placed) {
        boolean wrapped = phase < prevPhase;
        boolean leader = syncGroup < 0 || instance.isSyncLeader(syncGroup, null);
        for (int i = 0; i < s.weights.length; i++) {
            Clip clip = s.binding.clip(i);
            if (clip == null || s.weights[i] < RELEVANCY_EPS || clip.notifyCount() == 0) {
                continue;
            }
            float from = prevPhase * clip.duration();
            float to = (wrapped ? phase + 1f : phase) * clip.duration();
            // looping is forced: the blend space owns the playhead and it cycles, whatever the
            // clip's own flag says — the same word contributeRootMotion gives
            instance.notifyQueue().collectFrom(clip, from, to, true, weight * s.weights[i], leader, 0, placed);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        AnimGraphBinding binding = instance.binding();
        binding.skeleton().copyBindPoseTo(out);
        State s = state(instance);
        if (s.binding == null) {
            return;
        }
        LocalPose scratch = null;
        float accumulated = 0f;
        for (int i = 0; i < s.weights.length; i++) {
            float weight = s.weights[i];
            Clip clip = s.binding.clip(i);
            if (clip == null || weight < RELEVANCY_EPS) {
                continue;
            }
            float time = clip.normalizeTime(s.phase * clip.duration());
            if (accumulated <= 0f) {
                // first contributor lands straight in the output; the rest blend into it, so a
                // single-sample query costs exactly one sample and no blend
                binding.skeleton().copyBindPoseTo(out);
                clip.sample(time, s.binding.clipBinding(i), out, s.cursors[i]);
                lockRoot(clip, s.binding.clipBinding(i), out);
                accumulated = weight;
                continue;
            }
            if (scratch == null) {
                scratch = instance.pool().borrow();
            }
            binding.skeleton().copyBindPoseTo(scratch);
            clip.sample(time, s.binding.clipBinding(i), scratch, s.cursors[i]);
            lockRoot(clip, s.binding.clipBinding(i), scratch);
            accumulated += weight;
            out.blendWith(scratch, weight / accumulated);
        }
        if (scratch != null) {
            instance.pool().release(scratch);
        }
        restoreRootMotionToPose(instance, s, out);
    }

    /** A {@link Clip#forceRootLock() locked} sample's root held at its first frame, before it is blended. */
    private static void lockRoot(Clip clip, ClipBinding clipBinding, LocalPose pose) {
        if (clip.forceRootLock() && clip.rootMotion() != null) {
            clipBinding.lockRoot(pose, clip.rootMotion());
        }
    }

    /**
     * Puts the blended travel back on the root joint when the mode keeps motion in the pose.
     *
     * <p>The travel is blended, not the per-sample poses' roots: each sample's clip plays in place
     * after import, so there is nothing on the root to blend. Summing the samples' own travel curves
     * at the shared phase is the direct analogue of what the pose blend does everywhere else.
     *
     * <p>A {@link Clip#forceRootLock() locked} sample adds its first frame's: it was held there as it
     * was sampled, and its share of the blend stays there.
     */
    private void restoreRootMotionToPose(AnimGraphInstance instance, State s, LocalPose out) {
        if (!instance.rootMotionMode().keepsInPose()) {
            return;
        }
        Vector3f travel = new Vector3f();
        Vector3f scratch = new Vector3f();
        float turn = 0f;
        ClipBinding rootBinding = null;
        for (int i = 0; i < s.weights.length; i++) {
            Clip clip = s.binding.clip(i);
            float weight = s.weights[i];
            if (clip == null || weight < RELEVANCY_EPS || clip.rootMotion() == null) {
                continue;
            }
            // all samples share the skeleton, so any contributor's binding gives the same root frame
            if (rootBinding == null) {
                rootBinding = s.binding.clipBinding(i);
            }
            float time = clip.forceRootLock() ? 0f : clip.normalizeTime(s.phase * clip.duration());
            travel.add(RootMotionSupport.travelInPose(clip.rootMotion(), time, scratch)
                    .mul(weight));
            turn += clip.rootMotion().turnAt(time) * weight;
        }
        if (rootBinding != null) {
            RootMotionSupport.applyToPose(rootBinding, out, travel, turn);
        }
    }

    // ---- PhasedPlayer

    @Override
    public float lastWeight(AnimGraphInstance instance) {
        return state(instance).lastWeight;
    }

    @Override
    public float playbackRatio(AnimGraphInstance instance) {
        return state(instance).phase;
    }

    @Override
    public boolean crossedExitTime(AnimGraphInstance instance, float exitNorm) {
        State s = state(instance);
        if (s.duration <= 1e-6f) {
            return false;
        }
        float from = s.prevPhase;
        float to = s.phase;
        if (to < from) { // wrapped this frame
            return exitNorm > from || exitNorm <= to;
        }
        return exitNorm > from && exitNorm <= to;
    }

    /** Never: a blend space's phase always wraps, so its next lap crosses the point. */
    @Override
    public boolean pastExitTime(AnimGraphInstance instance, float exitNorm) {
        return false;
    }

    @Override
    public int syncGroup() {
        return syncGroup;
    }

    @Override
    public SyncRole syncRole() {
        return syncRole;
    }

    /**
     * The blended cycle length as it is actually being played — what the group adopts as its rate
     * when this node leads. {@link SequencePlayerNode#naturalDuration} divides by the rate the same
     * way, and clamps the same way: a rate at or below zero would otherwise report a negative or
     * infinite cycle to the group.
     */
    @Override
    public float naturalDuration(AnimGraphInstance instance) {
        return state(instance).duration / Math.max(1e-4f, playRate.eval(instance));
    }

    // ---- tooling

    /**
     * <b>Where the space is actually being sampled</b>, in axis units: the input after its smoothing,
     * clamped to the axes or folded round the ones that wrap — the second, dimmer marker Unreal's
     * blend space editor draws beside the preview point ({@code SAnimationBlendSpaceGridWidget.cpp:675-680},
     * clamped and wrapped the same way at {@code :2628-2631}). {@code y} is 0 on a 1D space.
     *
     * @return {@code {x, y}}, or null while the node has no blend space to play
     */
    @Nullable
    public float[] debugFilteredPosition(AnimGraphInstance instance) {
        State s = state(instance);
        if (s.binding == null) {
            return null;
        }
        BlendSpace space = s.binding.space();
        float y = space.axisY() == null ? 0f : space.axisY().clampOrWrap(s.filterY.output());
        return new float[] {space.axisX().clampOrWrap(s.filterX.output()), y};
    }

    /** Every sample's share of the pose this frame, in the asset's sample order; a copy. */
    public float[] debugSampleWeights(AnimGraphInstance instance) {
        State s = state(instance);
        return s.weights == null ? new float[0] : s.weights.clone();
    }

    /**
     * Where each contributing sample currently sits in <b>its own</b> cycle, as a fraction.
     *
     * <p>These must all be equal — that is the shared-phase property this node exists for, and the
     * only directly observable form of "the feet do not slide". Computed from each clip's own
     * duration rather than read off the shared phase, so it would actually catch a sample being
     * advanced independently.
     */
    public float[] debugSamplePhases(AnimGraphInstance instance) {
        State s = state(instance);
        if (s.binding == null) {
            return new float[0];
        }
        float[] phases = new float[s.weights.length];
        int n = 0;
        for (int i = 0; i < s.weights.length; i++) {
            Clip clip = s.binding.clip(i);
            if (clip == null || s.weights[i] < RELEVANCY_EPS || clip.duration() <= 1e-6f) {
                continue;
            }
            phases[n++] = clip.normalizeTime(s.phase * clip.duration()) / clip.duration();
        }
        return Arrays.copyOf(phases, n);
    }
}
