package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.MarkerSync;
import com.lowdragmc.entitystudio.core.clip.AdditiveRootMotion;
import com.lowdragmc.entitystudio.core.clip.AdditiveSampler;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Plays one clip (referenced by asset name via a clip slot, resolved at bind time, or named by a variable). Keeps an
 * unwrapped raw playhead; loop wrapping and clamping happen at sample and event collection time, so the raw times stay
 * usable for exit-time window checks.
 *
 * <p>In a sync group (design doc 06 §7) the leader advances on its own clock, as an ungrouped player would, and the
 * group takes its position from it. The rest follow it: by marker when their clip carries the leader's markers, else at
 * its rate, and never against their own play rate.
 *
 * <p>An unresolved clip evaluates to the bind pose (a binding diagnostic was recorded).
 */
public final class SequencePlayerNode extends AnimNode implements PhasedPlayer {
    private final int clipSlot;
    /**
     * The reference lane this player takes its clip from, or {@code -1} for the ordinary kind whose clip is settled at
     * bind time (design doc 39 §8). A reference lane, not a parameter slot: {@code ExprProgram} is a register machine
     * over floats, so a clip cannot travel through a pin expression.
     */
    private final int clipRefIndex;

    private final ValuePin playRate;
    private final LoopMode loopMode;
    /**
     * Overrides {@link #loopMode} while the setting is pinned — Unreal's {@code bLoopAnimation}, a pin there too. Null
     * for the ordinary kind, whose three-way setting (including "follow the clip") is settled at compile time; a pin
     * can only carry the two the graph can decide between.
     */
    @Nullable
    private final ValuePin loopPin;
    /** Where the playhead starts — Unreal's {@code StartPosition}, a pin there and here. Read on reset. */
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
            @Nullable ValuePin loopPin,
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
     * Which of the binding's clip slots this plays, or {@code -1} when the clip comes from a variable and a
     * binding-time check has nothing to look up.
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
        return clip == null ? 0f : cycleLength(clip, playRate.eval(instance));
    }

    /** At the rate's magnitude: which way it plays the group is told separately, and a rate of 0 is a long cycle. */
    private static float cycleLength(Clip clip, float rate) {
        return clip.duration() / Math.max(1e-4f, Math.abs(rate));
    }

    static final class State {
        float prevRaw;
        float raw;
        /** The last update's play rate was negative: the exit time is measured from the clip's end. */
        boolean backwards;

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
         * The start position is a pin and {@code createState} has no instance to evaluate it against, so the seeding
         * is finished on the first update, before anything reads the head.
         */
        boolean startPending = true;
        /**
         * Whether the last update left this player where the group's marker position says: it led, or followed by
         * marker. A follower that was not, or was not updated last frame, is placed at the group's position rather
         * than stepped there.
         */
        boolean markerSynced;
        /** The instance frame this was last updated in. */
        int updatedFrame;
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
     * This player's clip right now: the one bound to its slot, or the one the variable names. Changing the variable
     * re-seeds the playhead, as Unreal reinitialises; otherwise the new clip would come in at whatever second the old
     * one had reached.
     */
    @Nullable
    private Clip clipOf(AnimGraphInstance instance) {
        return clipOf(instance, state(instance));
    }

    /** The same, for a caller that already has the state; an ordinary player costs a field read and a branch. */
    @Nullable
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

    private void resetState(@Nullable AnimGraphInstance instance, State s) {
        s.startPending = instance == null;
        float start = instance == null ? 0f : startPosition.eval(instance);
        s.raw = start;
        s.prevRaw = start;
        s.lastWeight = 0f;
        s.justReset = true;
        s.markerSynced = false;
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
        // just-reset: the notifies' first crossing takes the start itself, which (prev, cur] would miss. The exit test
        // and the root motion still read the start as a hair behind it
        boolean placed = s.justReset;
        s.justReset = false;
        float rate = playRate.eval(instance);
        s.backwards = rate < 0f;
        float step = dt * rate;
        if (syncGroup >= 0) {
            boolean inStep = s.markerSynced && instance.frame() - s.updatedFrame <= 1;
            s.updatedFrame = instance.frame();
            s.markerSynced = false;
            if (instance.leadsSyncGroup(syncGroup, s)) {
                // its own clock, as Unreal's leader ticks by its own delta; the group takes its position from here.
                // Not in step if it was just reset: should it lose the lead this frame, the group re-anchors elsewhere
                // and it is placed there next frame rather than stepped up to half a cycle
                s.markerSynced = !placed;
            } else {
                float marker = markerDelta(instance, clip, s);
                if (!Float.isNaN(marker)) {
                    s.markerSynced = true;
                    if (placed || !inStep) {
                        // joining, or back after a frame out of step: placed at the group's position rather than moved
                        // there, so nothing in between fires or travels, as Unreal's follower resync takes its
                        // previous time after the jump
                        s.raw += marker;
                        placed = true;
                        step = 0f;
                    } else {
                        step = followStep(marker, instance.syncPlaysBackwards(syncGroup));
                    }
                } else {
                    float delta = instance.syncPhaseDelta(syncGroup);
                    if (!Float.isNaN(delta)) {
                        step = delta * clip.duration();
                    }
                    // no rate yet (first frame of the group): run free until a leader is picked
                }
            }
        }
        float from = s.raw;
        // a hair behind the start in the direction of play, so a crossing at the very start is still one
        float prev = placed ? s.raw - (s.backwards ? -1e-4f : 1e-4f) : s.raw;
        boolean loop = effectiveLoop(instance, clip);
        float raw = s.raw + step;
        if (!loop) {
            raw = Math.max(0f, Math.min(raw, clip.duration()));
        }
        s.prevRaw = prev;
        s.raw = raw;
        if (syncGroup >= 0 && syncRole == SyncRole.CAN_BE_LEADER) {
            float duration = clip.duration();
            instance.reportSyncCandidate(
                    syncGroup,
                    s,
                    weight,
                    cycleLength(clip, rate),
                    rate < 0f,
                    clip,
                    sampleTime(instance, clip, raw) / duration,
                    (raw - from) / duration);
        }
        collectNotifies(instance, clip, loop, from, raw, weight, placed);
        contributeRootMotion(instance, clip, s.additive, loop, prev, raw, weight);
        contributeCurves(instance, clip, s, weight);
    }

    /**
     * Adds this player's share of every named curve the clip carries: {@code weight × value}. The weight is the one
     * {@code update} handed this node, exactly its share of the final pose (as for root motion, and the rule Unreal's
     * {@code BlendCurves} applies), so no blend node has to cooperate and a pruned branch contributes nothing.
     *
     * <p>No relevancy gate, unlike the notifies: a notify fires or not, so a threshold is a decision, whereas
     * {@code 0.0001 × v} is simply a contribution of about nothing.
     */
    private void contributeCurves(AnimGraphInstance instance, Clip clip, State s, float weight) {
        int n = s.curveSlots.length;
        if (n == 0) {
            return;
        }
        float t = sampleTime(instance, clip, s.raw);
        AdditiveSampler additive = s.additive;
        for (int i = 0; i < n; i++) {
            // -1 = a curve the graph's table has no column for, which only a run-time clip can produce (the table is
            // sized at bind time; see AnimGraphBinding#dynamicClip)
            if (s.curveSlots[i] < 0) {
                continue;
            }
            // an additive clip's curves are deltas too, as Unreal subtracts them alongside the pose; otherwise a curve
            // on an additive clip would carry its base's value
            float value = additive != null ? additive.curveDelta(i, t, s.cursors) : s.cursors.sampleCurve(clip, i, t);
            instance.accumulateCurve(s.curveSlots[i], value * weight);
        }
    }

    /**
     * How far this player is from where the group's leader says it should be, in marker terms, or {@code NaN} when
     * this frame has no such answer and phase sync should run.
     *
     * <p>Phase sync keeps two clips at the same fraction of their own cycles, which is "in step" only when both cycles
     * have the same internal shape: a walk whose left foot lands at 8% and a run whose left foot lands at 15% are both
     * "18% through" with their feet nowhere near each other. Markers name the instants, so this player finds its own
     * {@code LeftFoot} and sits the same fraction of the way past it.
     *
     * <p>A delta rather than an absolute time: the exit-time and notify windows both ask "did I cross X since last
     * frame", which an assigned absolute time would answer wrongly for ever after.
     *
     * <p>The shortest signed way round a looping clip, so a follower crossing its loop seam gets the small step across
     * it rather than most of a lap back. Whether an answer against the play rate is taken (a join) or held
     * ({@link #followStep}) is the caller's decision.
     */
    private float markerDelta(AnimGraphInstance instance, Clip clip, State s) {
        if (clip.syncMarkerCount() == 0) {
            return Float.NaN;
        }
        var position = instance.syncMarkerPosition(syncGroup);
        if (position.isEmpty()) {
            return Float.NaN;
        }
        float current = clip.normalizeTime(s.raw);
        float target = MarkerSync.timeFor(clip, position, current);
        if (target < 0f) {
            // this clip lacks one of those markers: guessing would look synced and be wrong, so phase sync instead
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
     * A follower's step to the leader's marker position, only ever in the leader's direction of play, whatever the
     * follower's own play rate, as Unreal's follower takes the leader's move. A position behind it (it ran ahead of a
     * leader that slowed after the group expected its step) holds it where it is until the leader catches up, rather
     * than stepping back over notifies and root motion it already took.
     *
     * <p>Unreal re-reads a follower position that came out against the play rate as one play length further on
     * ({@code UAnimSequenceBase::TickAssetPlayer}). That is for the loop seam, where a time read off the markers comes
     * out numerically behind, and {@link #markerDelta}'s shortest way round already makes it the small forward step it
     * is. Read the same way, a real overshoot would fire a whole lap of notifies and travel while the pose stepped
     * back.
     */
    private static float followStep(float marker, boolean backwards) {
        return backwards ? Math.min(0f, marker) : Math.max(0f, marker);
    }

    /**
     * Feeds this player's share of the frame's root motion to the instance: only a clip whose own
     * {@link Clip#enableRootMotion} is on, under every mode, Root Motion from Everything included. Unreal samples a
     * root motion delta into the pose's attributes for every sequence with root motion enabled whatever the mode
     * ({@code HasRootMotion}), so the warping nodes downstream can read it; the mode decides only whether the owner
     * takes it ({@code AnimGraphInstance.consumeRootMotion}). The weight is the one this node was updated with,
     * exactly its share of the final pose ({@code AnimGraphInstance.accumulateRootMotion}).
     *
     * <p>An additive clip by the travel of its delta ({@link AdditiveRootMotion}).
     *
     * @implNote Unreal's asset player extracts only for {@code bEnableRootMotion} ({@code AnimSequence.cpp:1550}),
     *     and Root Motion from Everything takes what was extracted ({@code AnimSync.cpp:395-397}).
     */
    private void contributeRootMotion(
            AnimGraphInstance instance,
            Clip clip,
            @Nullable AdditiveSampler additive,
            boolean loop,
            float prev,
            float raw,
            float weight) {
        RootMotionTrack motion = clip.rootMotion();
        if (motion == null || !clip.enableRootMotion()) {
            return;
        }
        // in the root's heading, as Unreal extracts it: the owner turns by the yaw too, and a displacement in the
        // clip's space would be turned twice (RootMotionTrack.localDeltaBetween)
        Vector3f delta = motion.localDeltaBetween(prev, raw, loop, new Vector3f());
        float yaw = motion.deltaYawBetween(prev, raw, loop);
        RootMotionTrack base = additive == null ? null : additive.movingBaseMotion();
        if (base != null) {
            yaw = AdditiveRootMotion.subtractBase(base, clip.duration(), prev, raw, loop, delta, yaw);
        }
        instance.accumulateRootMotion(weight, delta.x, delta.y, delta.z, yaw);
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
            // an additive clip's poses are deltas, so this outputs a delta, meaningful only under an Apply Additive
            // (doc 30 §3.3). Its travel follows an ordinary clip's rule: in the delta unless taken out
            additive.sample(
                    sampleTime(instance, clip, s.raw),
                    out,
                    s.cursors,
                    !instance.travelHeldOutOfPose(clip.enableRootMotion()));
            return;
        }
        float time = sampleTime(instance, clip, s.raw);
        clip.sample(time, clipBinding, out, s.cursors);
        restoreRootMotionToPose(instance, clip, clipBinding, out, time);
    }

    /**
     * Puts the extracted motion back on the root joint unless it is taken out of the pose, so the character travels
     * inside the component as authored — what Unreal does for any animation it does not extract from: everything the
     * graph plays under {@code Root Motion from Montages Only}, and a clip without Enable Root Motion under any mode
     * ({@code RootMotionMode.takesOutOfPose}).
     *
     * <p>At the time the pose was sampled at, which follows the node's loop mode, not the clip's: a looping clip held
     * at its end by a Once player samples its last frame, and the clip's own wrap would put back the travel from its
     * first (the root jumped back to where the clip began).
     *
     * <p>Not for a {@link Clip#forceRootLock() locked} clip, whatever the mode: its root is held at the first frame
     * instead, as Unreal's {@code bForceRootLock} holds it.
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
        if (instance.travelHeldOutOfPose(clip.enableRootMotion())) {
            return;
        }
        RootMotionSupport.applyToPose(
                binding, out, RootMotionSupport.travelInPose(motion, time, new Vector3f()), motion.turnAt(time));
    }

    boolean effectiveLoop(@Nullable AnimGraphInstance instance, Clip clip) {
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
     * Normalizes the raw playhead for sampling under the effective loop mode. When the node overrides a looping clip to
     * one-shot, the end time is nudged below the duration so the clip's own wrap ({@code Clip.normalizeTime}) cannot
     * fold it back to the start.
     */
    private float sampleTime(@Nullable AnimGraphInstance instance, Clip clip, float raw) {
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
     * Hands this update's crossings to the instance's queue, over the raw {@code (prev, cur]} and with the loop flag
     * this node decided (it may override the clip's).
     *
     * <p>An animation not contributing to the pose does not fire its notifies — Unreal's
     * {@code TriggerWeightThreshold}, checked where the queue takes the crossing. Every blend, state machine and
     * layered node already prunes below {@link AnimNode#RELEVANCY_EPS}, the event's default threshold, so the gate is
     * stated once in the queue rather than remembered by every parent.
     *
     * <p>By default a sync group follower's notifies do not fire, unless the notify says otherwise.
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
     * Exit-time window check: did this frame cross {@code exitNorm × duration} or a loop-equivalent of it, in time
     * played — measured from the end for a player running backwards ({@link #played}).
     */
    @Override
    public boolean crossedExitTime(AnimGraphInstance instance, float exitNorm) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null) {
            return false;
        }
        float duration = clip.duration();
        return crossedExit(
                played(s, s.prevRaw, duration),
                played(s, s.raw, duration),
                exitNorm,
                duration,
                effectiveLoop(instance, clip));
    }

    @Override
    public boolean pastExitTime(AnimGraphInstance instance, float exitNorm) {
        State s = state(instance);
        Clip clip = clipOf(instance, s);
        if (clip == null || effectiveLoop(instance, clip)) {
            return false;
        }
        return played(s, s.raw, clip.duration()) >= (double) exitNorm * clip.duration();
    }

    /**
     * How far a raw time is through the clip in the direction it plays: the time itself forwards, the time left to its
     * start backwards — so an exit time of 0.9 on a clip played from its end is reached near its start.
     *
     * @implNote Unreal's {@code GetCurrentAssetTimePlayRateAdjusted} ({@code AnimNode_SequencePlayer.cpp:29-38}):
     *     {@code EffectivePlayrate < 0 ? Length - InternalTimeAccumulator : InternalTimeAccumulator}.
     */
    private static float played(State s, float raw, float duration) {
        return s.backwards ? duration - raw : raw;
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
