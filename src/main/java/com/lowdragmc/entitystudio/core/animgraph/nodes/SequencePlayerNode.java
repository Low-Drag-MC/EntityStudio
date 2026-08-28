package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.MarkerSync;
import com.lowdragmc.entitystudio.core.animgraph.GraphEvent;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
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
    private final ValuePin playRate;
    private final LoopMode loopMode;
    private final float startPosition;
    private final int syncGroup;
    private final SyncRole syncRole;

    public SequencePlayerNode(int clipSlot, ValuePin playRate, LoopMode loopMode, float startPosition, int stateSlot) {
        this(clipSlot, playRate, loopMode, startPosition, -1, SyncRole.DEFAULT, stateSlot);
    }

    public SequencePlayerNode(int clipSlot, ValuePin playRate, LoopMode loopMode, float startPosition,
                              int syncGroup, SyncRole syncRole, int stateSlot) {
        super(stateSlot);
        this.clipSlot = clipSlot;
        this.playRate = playRate;
        this.loopMode = loopMode;
        this.startPosition = startPosition;
        this.syncGroup = syncGroup;
        this.syncRole = syncRole;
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
        Clip clip = instance.binding().clip(clipSlot);
        return clip == null ? 0f : clip.duration() / Math.max(1e-4f, playRate.eval(instance));
    }

    static final class State {
        float prevRaw;
        float raw;
        float lastWeight;
        boolean justReset;
        SampleCursors cursors; // null when the clip is unresolved
        /** This clip's curve order → the instance's table. Resolved once; shared across the crowd. */
        int[] curveSlots = NO_CURVES;
    }

    private static final int[] NO_CURVES = new int[0];

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        Clip clip = binding.clip(clipSlot);
        if (clip != null) {
            s.cursors = new SampleCursors(clip);
            s.curveSlots = binding.curveSlotsFor(clip);
        }
        resetState(s);
        return s;
    }

    private void resetState(State s) {
        s.raw = startPosition;
        s.prevRaw = startPosition;
        s.lastWeight = 0f;
        s.justReset = true;
        if (s.cursors != null) {
            s.cursors.reset();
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
        s.lastWeight = weight;
        Clip clip = instance.binding().clip(clipSlot);
        if (clip == null) {
            return;
        }
        // just-reset: pretend prev is slightly below start so events exactly at the start fire ((prev, cur])
        float prev = s.justReset ? s.raw - 1e-4f : s.raw;
        s.justReset = false;
        boolean loop = effectiveLoop(clip);
        float raw = s.raw + advance(instance, clip, dt);
        if (!loop) {
            raw = Math.max(0f, Math.min(raw, clip.duration()));
        }
        s.prevRaw = prev;
        s.raw = raw;
        collectEvents(instance, clip, loop, prev, raw, weight);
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
        float t = sampleTime(clip, s.raw);
        for (int i = 0; i < n; i++) {
            instance.accumulateCurve(s.curveSlots[i], s.cursors.sampleCurve(clip, i, t) * weight);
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
                instance.reportSyncCandidate(syncGroup, state(instance).lastWeight,
                        naturalDuration(instance), clip);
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
     * Feeds this player's share of the frame's root motion to the instance — but only when the
     * blueprint's mode says this animation's motion drives the owner. The weight is the one this
     * node was updated with, which is exactly its share of the final pose (see
     * {@code AnimGraphInstance.accumulateRootMotion}).
     */
    private void contributeRootMotion(AnimGraphInstance instance, Clip clip, boolean loop,
                                      float prev, float raw, float weight) {
        RootMotionTrack motion = clip.rootMotion();
        if (motion == null || !instance.rootMotionMode().drivesOwner()) {
            return;
        }
        // the lifted curve is already in model space, and holds horizontal travel only
        Vector3f delta = motion.deltaBetween(prev, raw, loop, new Vector3f());
        instance.accumulateRootMotion(weight, delta.x, delta.y, delta.z,
                motion.deltaYawBetween(prev, raw, loop));
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        AnimGraphBinding binding = instance.binding();
        binding.skeleton().copyBindPoseTo(out);
        Clip clip = binding.clip(clipSlot);
        if (clip == null) {
            return;
        }
        State s = state(instance);
        ClipBinding clipBinding = binding.clipBinding(clipSlot);
        clip.sample(sampleTime(clip, s.raw), clipBinding, out, s.cursors);
        restoreRootMotionToPose(instance, clip, clipBinding, out, s.raw);
    }

    /**
     * Puts the extracted motion back on the root joint when the mode keeps it in the pose — the
     * character then travels inside the component exactly as the animator authored it, which is
     * what Unreal does for any animation the current mode does not extract from (so, with the
     * default {@code Root Motion from Montages Only} and no montages, all of them).
     */
    private void restoreRootMotionToPose(AnimGraphInstance instance, Clip clip, ClipBinding binding,
                                         LocalPose out, float raw) {
        RootMotionTrack motion = clip.rootMotion();
        if (motion == null || !instance.rootMotionMode().keepsInPose()) {
            return;
        }
        RootMotionSupport.applyTravelToPose(binding, out,
                motion.samplePosition(clip.normalizeTime(raw), new Vector3f()));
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
    private float sampleTime(Clip clip, float raw) {
        float d = clip.duration();
        if (effectiveLoop(clip)) {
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
     * Mirrors {@code Clip.collectEvents} with an explicit loop flag (the node may override the
     * clip's), and with Unreal's weight gate.
     *
     * <p><b>An animation that is not contributing to the pose does not fire its notifies</b> —
     * {@code FAnimNotifyQueue::AddAnimNotifies} keeps an event only when
     * {@code TriggerWeightThreshold <= InstanceWeight} ({@code AnimNotifyQueue.cpp:62-64}). The
     * threshold here is the graph's own {@link AnimNode#RELEVANCY_EPS} rather than Unreal's
     * {@code ZERO_ANIMWEIGHT_THRESH} (1e-5), because below that number this graph does not update
     * the branch at all: promising a finer distinction than the update rule can deliver would be a
     * number that means nothing.
     *
     * <p>Every blend, state machine and layered node already prunes below the same epsilon, and
     * {@code BlendSpaceNode} has carried this check on its own samples from the start — so the gate
     * is the node's own invariant rather than a fix for a path that reaches it today. It is stated
     * here because "did this animation matter" is a question about the player, and leaving it to
     * every parent to remember is how one of them eventually forgets.
     */
    private void collectEvents(AnimGraphInstance instance, Clip clip, boolean loop, float prev,
                               float cur, float weight) {
        int n = clip.eventCount();
        if (n == 0 || cur <= prev || weight < RELEVANCY_EPS) {
            return;
        }
        float d = clip.duration();
        if (!loop) {
            float to = Math.min(cur, d);
            if (prev >= to) return;
            for (int i = 0; i < n; i++) {
                ClipEvent event = clip.event(i);
                if (event.time() > prev && event.time() <= to) {
                    instance.pushEvent(new GraphEvent(GraphEvent.Kind.CLIP_EVENT, event.id(), event.args()));
                }
            }
            return;
        }
        long lapStart = (long) Math.floor(prev / (double) d);
        long lapEnd = (long) Math.floor(cur / (double) d);
        for (long lap = lapStart; lap <= lapEnd; lap++) {
            double base = lap * (double) d;
            for (int i = 0; i < n; i++) {
                ClipEvent event = clip.event(i);
                double abs = base + event.time();
                if (abs > prev && abs <= cur) {
                    instance.pushEvent(new GraphEvent(GraphEvent.Kind.CLIP_EVENT, event.id(), event.args()));
                }
            }
        }
    }

    // ---- most-relevant-player queries (state machine exit time / Playback Ratio, design doc 06 §6.2)

    @Override
    public float lastWeight(AnimGraphInstance instance) {
        return state(instance).lastWeight;
    }

    /** Normalized playback position: wrapped to [0,1) when looping, clamped to [0,1] otherwise. */
    @Override
    public float playbackRatio(AnimGraphInstance instance) {
        Clip clip = instance.binding().clip(clipSlot);
        if (clip == null) {
            return 0f;
        }
        return sampleTime(clip, state(instance).raw) / clip.duration();
    }

    /**
     * Exit-time window check on this player's raw times: did this frame cross
     * {@code exitNorm × duration} or a loop-equivalent of it?
     */
    @Override
    public boolean crossedExitTime(AnimGraphInstance instance, float exitNorm) {
        Clip clip = instance.binding().clip(clipSlot);
        if (clip == null) {
            return false;
        }
        State s = state(instance);
        return crossedExit(s.prevRaw, s.raw, exitNorm, clip.duration(), effectiveLoop(clip));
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
