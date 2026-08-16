package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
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
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        Clip clip = binding.clip(clipSlot);
        if (clip != null) {
            s.cursors = new SampleCursors(clip);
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
        collectEvents(instance, clip, loop, prev, raw);
        contributeRootMotion(instance, clip, loop, prev, raw, weight);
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
                instance.reportSyncCandidate(syncGroup, state(instance).lastWeight, naturalDuration(instance));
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

    /** Mirrors {@code Clip.collectEvents} with an explicit loop flag (the node may override the clip's). */
    private void collectEvents(AnimGraphInstance instance, Clip clip, boolean loop, float prev, float cur) {
        int n = clip.eventCount();
        if (n == 0 || cur <= prev) {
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
