package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.MarkerSync;
import com.lowdragmc.entitystudio.core.clip.AdditiveSampler;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Vector3f;

/**
 * Plays one clip (referenced by asset name via a clip slot, resolved at bind time).
 * Keeps a monotonic raw playhead; loop wrapping/clamping happens at sample and event
 * collection time so the raw times stay usable for exit-time window checks.
 *
 * <p>An unresolved clip evaluates to the bind pose (a binding diagnostic was recorded).
 */
public final class SequencePlayerNode extends AnimNode implements PhasedPlayer {
    private final int clipSlot;
    /**
     * The reference lane this player takes its clip from, or {@code -1} for the ordinary kind whose
     * clip is settled at bind time — design doc 39 §8.
     *
     * <p>⚠️ A reference lane and not a parameter slot: {@code ExprProgram} is a register machine
     * over floats, so a clip cannot travel through a pin expression at all.
     */
    private final int clipRefIndex;

    private final ValuePin playRate;
    private final LoopMode loopMode;
    /**
     * Overrides {@link #loopMode} while the setting is pinned — Unreal's {@code bLoopAnimation},
     * which is a pin there too. Null for the ordinary kind, whose three-way setting (including
     * "follow the clip") is settled at compile time; a pin can only carry the two the graph can
     * decide between.
     */
    @org.jetbrains.annotations.Nullable
    private final ValuePin loopPin;
    /**
     * Where the playhead starts — Unreal's {@code StartPosition}, a pin there and here. Read on
     * reset, the only moment it means anything.
     */
    private final ValuePin startPosition;

    private final int syncGroup;
    private final SyncRole syncRole;

    public SequencePlayerNode(int clipSlot, ValuePin playRate, LoopMode loopMode, float startPosition, int stateSlot) {
        this(clipSlot, playRate, loopMode, startPosition, -1, SyncRole.DEFAULT, stateSlot);
    }

    public SequencePlayerNode(
            int clipSlot,
            ValuePin playRate,
            LoopMode loopMode,
            float startPosition,
            int syncGroup,
            SyncRole syncRole,
            int stateSlot) {
        this(clipSlot, -1, playRate, loopMode, ValuePin.constant(startPosition), syncGroup, syncRole, stateSlot);
    }

    public SequencePlayerNode(
            int clipSlot,
            int clipRefIndex,
            ValuePin playRate,
            LoopMode loopMode,
            ValuePin startPosition,
            int syncGroup,
            SyncRole syncRole,
            int stateSlot) {
        this(clipSlot, clipRefIndex, playRate, loopMode, null, startPosition, syncGroup, syncRole, stateSlot);
    }

    public SequencePlayerNode(
            int clipSlot,
            int clipRefIndex,
            ValuePin playRate,
            LoopMode loopMode,
            @org.jetbrains.annotations.Nullable ValuePin loopPin,
            ValuePin startPosition,
            int syncGroup,
            SyncRole syncRole,
            int stateSlot) {
        super(stateSlot);
        this.loopPin = loopPin;
        this.clipSlot = clipSlot;
        this.clipRefIndex = clipRefIndex;
        this.playRate = playRate;
        this.loopMode = loopMode;
        this.startPosition = startPosition;
        this.syncGroup = syncGroup;
        this.syncRole = syncRole;
    }

    /**
     * Which of the binding's clip slots this plays, or {@code -1} when the clip comes from a
     * variable — what a binding-time check needs to look it up, and what tells it there is nothing
     * to look up.
     */
    public int clipSlot() {
        return clipSlot;
    }

    /** Whether this player's clip is named by a variable rather than settled at bind time. */
    public boolean isClipDriven() {
        return clipRefIndex >= 0;
    }

    @Override
    public int syncGroup() {
        return syncGroup;
    }

    @Override
    public SyncRole syncRole() {
        return syncRole;
    }

    @Override
    public float naturalDuration(AnimGraphInstance instance) {
        Clip clip = clipOf(instance);
        return clip == null ? 0f : clip.duration() / Math.max(1e-4f, playRate.eval(instance));
    }

    static final class State {
        float prevRaw;
        float raw;
        float lastWeight;
        boolean justReset;
        Clip clip; // null when the clip is unresolved
        ClipBinding clipBinding;
        AdditiveSampler additive;
        SampleCursors cursors; // null when the clip is unresolved
        /** This clip's curve order → the instance's table. Resolved once; shared across the crowd. */
        int[] curveSlots = NO_CURVES;
        /** The reference this state's clip was resolved from, for the driven kind. */
        String boundRef = "";
        /**
         * ⚠️ The start position is a pin, and {@code createState} has no instance to evaluate it
         * against — so the seeding is finished on the first update, before anything reads the head.
         */
        boolean startPending = true;
    }

    private static final int[] NO_CURVES = new int[0];

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        // a driven player has nothing to resolve yet: the first update binds it
        if (clipRefIndex < 0) {
            bindTo(
                    s,
                    binding.clip(clipSlot),
                    binding.clipBinding(clipSlot),
                    binding.additiveSampler(clipSlot),
                    binding.curveSlotsFor(binding.clip(clipSlot)));
        }
        resetState(null, s); // no instance to evaluate the start position against yet
        return s;
    }

    private static void bindTo(
            State s, Clip clip, ClipBinding clipBinding, AdditiveSampler additive, int[] curveSlots) {
        s.clip = clip;
        s.clipBinding = clipBinding;
        s.additive = additive;
        s.curveSlots = curveSlots == null ? NO_CURVES : curveSlots;
        s.cursors = clip == null ? null : new SampleCursors(clip);
    }

    /**
     * This player's clip right now: the one bound to its slot, or the one the variable names.
     *
     * <p>⚠️ Changing the variable re-seeds the playhead — a clip swapped under a running one would
     * otherwise come in at whatever second the old one had reached. Unreal reinitialises too.
     */
    @org.jetbrains.annotations.Nullable
    private Clip clipOf(AnimGraphInstance instance) {
        return clipOf(instance, state(instance));
    }

    /**
     * The same, for a caller that already has the state — which the per-frame ones do. An ordinary
     * player then costs a field read and a branch here, and touches nothing else.
     */
    @org.jetbrains.annotations.Nullable
    private Clip clipOf(AnimGraphInstance instance, State s) {
        if (clipRefIndex < 0) {
            return s.clip;
        }
        Object ref = instance.getRef(clipRefIndex);
        String name = ref instanceof String text ? text : "";
        if (name.equals(s.boundRef)) {
            return s.clip;
        }
        s.boundRef = name;
        AnimGraphBinding.BoundClip bound = instance.binding().dynamicClip(name);
        if (bound == null) {
            bindTo(s, null, null, null, NO_CURVES);
        } else {
            bindTo(s, bound.clip(), bound.binding(), bound.additive(), bound.curveSlots());
        }
        resetState(instance, s);
        return s.clip;
    }

    private void resetState(@org.jetbrains.annotations.Nullable AnimGraphInstance instance, State s) {
        s.startPending = instance == null;
        float start = instance == null ? 0f : startPosition.eval(instance);
        s.raw = start;
        s.prevRaw = start;
        s.lastWeight = 0f;
        s.justReset = true;
        if (s.cursors != null) {
            s.cursors.reset();
        }
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        resetState(instance, state(instance));
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (s.startPending) {
            resetState(instance, s);
        }
        s.lastWeight = weight;
        if (clip == null) {
            return;
        }
        // just-reset: the notifies' first crossing takes the start itself — (prev, cur] would miss a
        // point there. The exit test and the root motion still read the start as a hair behind it
        boolean placed = s.justReset;
        float from = s.raw;
        float prev = placed ? s.raw - 1e-4f : s.raw;
        s.justReset = false;
        boolean loop = effectiveLoop(instance, clip);
        float raw = s.raw + advance(instance, clip, dt);
        if (!loop) {
            raw = Math.max(0f, Math.min(raw, clip.duration()));
        }
        s.prevRaw = prev;
        s.raw = raw;
        collectNotifies(instance, clip, loop, from, raw, weight, placed);
        contributeRootMotion(instance, clip, loop, prev, raw, weight);
        contributeCurves(instance, clip, s, weight);
    }

    /**
     * Adds this player's share of every named curve the clip carries: {@code weight × value}.
     *
     * <p>The weight is the one {@code update} handed this node, which is exactly its share of the
     * final pose — the same argument root motion above rests on, and the same rule Unreal's
     * {@code BlendCurves} applies ({@code AnimationRuntime.cpp:230-241}). No blend node has to
     * cooperate and a pruned branch contributes nothing without a special case.
     *
     * <p>No relevancy gate here, unlike {@code collectEvents}: a notify either fires or it does not,
     * so a threshold is a decision, whereas {@code 0.0001 × v} is simply a contribution of about
     * nothing. Adding one would be a second, differently-shaped answer to the same question.
     */
    private void contributeCurves(AnimGraphInstance instance, Clip clip, State s, float weight) {
        int n = s.curveSlots.length;
        if (n == 0) {
            return;
        }
        float t = sampleTime(instance, clip, s.raw);
        AdditiveSampler additive = s.additive;
        for (int i = 0; i < n; i++) {
            // -1 = a curve the graph's table has no column for, which only a run-time clip can
            // produce (the table is sized at bind time). See AnimGraphBinding#dynamicClip.
            if (s.curveSlots[i] < 0) {
                continue;
            }
            // an additive clip's curves are deltas too — Unreal subtracts them alongside the pose
            // (AnimSequence.cpp:1922), or a curve on an additive clip would carry its base's value
            float value = additive != null ? additive.curveDelta(i, t, s.cursors) : s.cursors.sampleCurve(clip, i, t);
            instance.accumulateCurve(s.curveSlots[i], value * weight);
        }
    }

    /**
     * How far the playhead moves this frame: normally {@code dt × play rate}, but a member of a
     * sync group takes the group's phase delta scaled to its own cycle instead, which is what locks
     * a walk and a run to each other. The result is still a forward step rather than an absolute
     * position, so the raw playhead stays monotonic and the exit-time / event windows keep working.
     */
    private float advance(AnimGraphInstance instance, Clip clip, float dt) {
        if (syncGroup >= 0) {
            if (syncRole == SyncRole.CAN_BE_LEADER) {
                instance.reportSyncCandidate(syncGroup, state(instance).lastWeight, naturalDuration(instance), clip);
            }
            float marker = markerDelta(instance, clip);
            if (!Float.isNaN(marker)) {
                return marker;
            }
            float delta = instance.syncPhaseDelta(syncGroup);
            if (delta >= 0f) {
                return delta * clip.duration();
            }
            // no rate yet (first frame of the group): run free until a leader is picked
        }
        return dt * playRate.eval(instance);
    }

    /**
     * The step that puts this player where the group's leader says it should be, in <b>marker</b>
     * terms — or {@code NaN} when this frame has no such answer and phase sync should run.
     *
     * <p>Phase sync keeps two clips at the same fraction of their own cycles, which is only the same
     * thing as "in step" when both cycles have the same internal shape. A walk whose left foot lands
     * at 8% and a run whose left foot lands at 15% are both "18% through" and their feet are
     * nowhere near each other. Markers name the instants instead, so this player finds <i>its own</i>
     * {@code LeftFoot} and sits the same fraction of the way past it.
     *
     * <p><b>Still returned as a delta</b>, like every other branch of {@code advance}, because the
     * raw playhead has to stay a running total: the exit-time windows and the notify collection
     * window both ask "did I cross X since last frame", and a player that assigned an absolute time
     * would answer that question wrongly for ever after.
     *
     * <p>⚠️ The delta is the <b>shortest signed</b> way round, so it can be slightly negative when
     * this player has drifted ahead of where the leader now says it should be. A negative step means
     * {@code collectEvents} sees {@code cur <= prev} and emits nothing for that frame, so a notify
     * sitting exactly in the overshoot can be skipped. That is the same trade Unreal makes for a
     * follower, and it is the right one: a foot that lands in the wrong place is visible, and one
     * skipped footstep sound is not.
     */
    private float markerDelta(AnimGraphInstance instance, Clip clip) {
        if (clip.syncMarkerCount() == 0) {
            return Float.NaN;
        }
        var position = instance.syncMarkerPosition(syncGroup);
        if (position.isEmpty()) {
            return Float.NaN;
        }
        float current = clip.normalizeTime(state(instance).raw);
        float target = MarkerSync.timeFor(clip, position, current);
        if (target < 0f) {
            // this clip has no marker of one of those names — it cannot honour the position, and
            // guessing would look synced and be wrong. Phase sync is the honest weaker answer.
            return Float.NaN;
        }
        float delta = target - current;
        if (clip.loop()) {
            float half = clip.duration() * 0.5f;
            if (delta > half) {
                delta -= clip.duration();
            } else if (delta < -half) {
                delta += clip.duration();
            }
        }
        return delta;
    }

    /**
     * Feeds this player's share of the frame's root motion to the instance. Under a mode that drives
     * the owner, every clip's (the graph-wide rule, as before). Under the others, a clip whose own
     * {@link Clip#enableRootMotion} is on: Unreal samples a root motion delta into the pose's attributes
     * for every sequence that has root motion enabled, whatever the mode ({@code HasRootMotion},
     * {@code AnimSequence.cpp:1702-1712}), so the warping nodes downstream can read it — and the mode
     * decides only whether the owner takes it ({@code AnimGraphInstance.consumeRootMotion}). The
     * weight is the one this node was updated with, which is exactly its share of the final pose (see
     * {@code AnimGraphInstance.accumulateRootMotion}).
     */
    private void contributeRootMotion(
            AnimGraphInstance instance, Clip clip, boolean loop, float prev, float raw, float weight) {
        RootMotionTrack motion = clip.rootMotion();
        if (motion == null
                || !(clip.enableRootMotion() || instance.rootMotionMode().drivesOwner())) {
            return;
        }
        // in the root's heading, as Unreal extracts it: the owner turns by the yaw too, and a
        // displacement in the clip's space would be turned twice (RootMotionTrack.localDeltaBetween)
        Vector3f delta = motion.localDeltaBetween(prev, raw, loop, new Vector3f());
        instance.accumulateRootMotion(weight, delta.x, delta.y, delta.z, motion.deltaYawBetween(prev, raw, loop));
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        AnimGraphBinding binding = instance.binding();
        binding.skeleton().copyBindPoseTo(out);
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null) {
            return;
        }
        ClipBinding clipBinding = s.clipBinding;
        AdditiveSampler additive = s.additive;
        if (additive != null) {
            // An additive clip's poses are deltas, so this player outputs a delta — which only
            // means anything under an Apply Additive (doc 30 §3.3). Root motion is deliberately not
            // put back: travel added to a delta would be applied on top of the base pose's own.
            additive.sample(sampleTime(instance, clip, s.raw), out, s.cursors);
            return;
        }
        float time = sampleTime(instance, clip, s.raw);
        clip.sample(time, clipBinding, out, s.cursors);
        restoreRootMotionToPose(instance, clip, clipBinding, out, time);
    }

    /**
     * Puts the extracted motion back on the root joint when the mode keeps it in the pose — the
     * character then travels inside the component exactly as the animator authored it, which is
     * what Unreal does for any animation the current mode does not extract from (so, with the
     * default {@code Root Motion from Montages Only} and no montages, all of them).
     *
     * <p>⚠️ At the time the pose was sampled at, which is the node's loop mode's and not the clip's:
     * a looping clip held at its end by a Once player samples its last frame, and the clip's own
     * wrap put the travel back from its first — the root jumped back to where the clip began.
     *
     * <p>Not for a {@link Clip#forceRootLock() locked} clip, whatever the mode: its root is held at the
     * first frame instead, as Unreal's {@code bForceRootLock} holds it.
     */
    private void restoreRootMotionToPose(
            AnimGraphInstance instance, Clip clip, ClipBinding binding, LocalPose out, float time) {
        RootMotionTrack motion = clip.rootMotion();
        if (motion == null) {
            return;
        }
        if (clip.forceRootLock()) {
            binding.lockRoot(out, motion);
            return;
        }
        if (!instance.rootMotionMode().keepsInPose()) {
            return;
        }
        RootMotionSupport.applyToPose(
                binding, out, RootMotionSupport.travelInPose(motion, time, new Vector3f()), motion.turnAt(time));
    }

    boolean effectiveLoop(@org.jetbrains.annotations.Nullable AnimGraphInstance instance, Clip clip) {
        if (loopPin != null && instance != null) {
            return loopPin.eval(instance) > 0.5f;
        }
        return effectiveLoop(clip);
    }

    boolean effectiveLoop(Clip clip) {
        return switch (loopMode) {
            case USE_CLIP -> clip.loop();
            case LOOP -> true;
            case ONCE -> false;
        };
    }

    /**
     * Normalizes the raw playhead for sampling under the effective loop mode. When the node
     * overrides a looping clip to one-shot, the end time is nudged below the duration so the
     * clip's own wrap ({@code Clip.normalizeTime}) cannot fold it back to the start.
     */
    private float sampleTime(@org.jetbrains.annotations.Nullable AnimGraphInstance instance, Clip clip, float raw) {
        float d = clip.duration();
        if (effectiveLoop(instance, clip)) {
            float t = raw % d;
            return t < 0 ? t + d : t;
        }
        float t = Math.max(0f, Math.min(raw, d));
        if (clip.loop() && t >= d) {
            t = d - Math.min(1e-5f, d * 0.5f);
        }
        return t;
    }

    /**
     * Hands this update's crossings to the instance's queue, over the raw {@code (prev, cur]} and
     * with the loop flag this node decided (it may override the clip's).
     *
     * <p><b>An animation that is not contributing to the pose does not fire its notifies</b> —
     * Unreal's {@code TriggerWeightThreshold}, checked where the queue takes the crossing
     * ({@code AnimNotifyQueue.cpp:64}). Every blend, state machine and layered node already prunes
     * below {@link AnimNode#RELEVANCY_EPS}, and the event's default threshold is that same number,
     * so the gate is stated once in the queue rather than remembered by every parent.
     *
     * <p>Whether this player leads its sync group is what decides if its notifies fire at all by
     * default — a follower's do not, unless the notify says otherwise.
     */
    private void collectNotifies(
            AnimGraphInstance instance, Clip clip, boolean loop, float prev, float cur, float weight, boolean placed) {
        if (clip.notifyCount() == 0) {
            return;
        }
        boolean leader = syncGroup < 0 || instance.isSyncLeader(syncGroup, clip);
        instance.notifyQueue().collectFrom(clip, prev, cur, loop, weight, leader, 0, placed);
    }

    // ---- most-relevant-player queries (state machine exit time / Playback Ratio, design doc 06 §6.2)

    @Override
    public float lastWeight(AnimGraphInstance instance) {
        return state(instance).lastWeight;
    }

    /** Normalized playback position: wrapped to [0,1) when looping, clamped to [0,1] otherwise. */
    @Override
    public float playbackRatio(AnimGraphInstance instance) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null) {
            return 0f;
        }
        return sampleTime(instance, clip, s.raw) / clip.duration();
    }

    /**
     * Exit-time window check on this player's raw times: did this frame cross
     * {@code exitNorm × duration} or a loop-equivalent of it?
     */
    @Override
    public boolean crossedExitTime(AnimGraphInstance instance, float exitNorm) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null) {
            return false;
        }
        return crossedExit(s.prevRaw, s.raw, exitNorm, clip.duration(), effectiveLoop(instance, clip));
    }

    @Override
    public boolean pastExitTime(AnimGraphInstance instance, float exitNorm) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null || effectiveLoop(instance, clip)) {
            return false;
        }
        return s.raw >= (double) exitNorm * clip.duration();
    }

    public static boolean crossedExit(float prevRaw, float raw, float exitNorm, float duration, boolean loop) {
        if (raw <= prevRaw) {
            return false;
        }
        double e = (double) exitNorm * duration;
        if (!loop) {
            return prevRaw < e && raw >= e;
        }
        // does any integer k ≥ 0 satisfy prevRaw < k·duration + e ≤ raw?
        long k = (long) Math.floor((prevRaw - e) / duration) + 1;
        if (k < 0) k = 0;
        return k * (double) duration + e <= raw;
    }
}
