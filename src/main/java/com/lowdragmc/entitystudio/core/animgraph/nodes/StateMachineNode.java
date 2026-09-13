package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileWeights;
import com.lowdragmc.entitystudio.core.animgraph.GraphEvent;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.blend.BlendCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * A state machine as a pose node (design doc 06 §6). v1a semantics, absorbed from the
 * shelved Animator design where noted:
 * <ul>
 *   <li>Transitions of the current state are checked after its subtree advanced this frame,
 *       in priority order; the first satisfied one fires.</li>
 *   <li>A rule fires when its program returns true AND (if hasExitTime) the most-relevant
 *       player crossed the exit-time window this frame ("crossed exitTime or a loop
 *       equivalent of it").</li>
 *   <li>Firing consumes the trigger variables the rule references, re-initializes the target
 *       subtree (re-entry always resets in v1a) and starts a linear crossfade; duration 0 is
 *       a hard cut. No new transitions are accepted while one is in flight (v1a).</li>
 *   <li>STATE_ENTER fires when the target starts blending in; STATE_EXIT when the source has
 *       fully faded out. Fade-out side events keep firing until its weight reaches 0 —
 *       both sides update during the crossfade.</li>
 * </ul>
 */
public final class StateMachineNode extends AnimNode {
    private final CompiledStateMachine sm;

    public StateMachineNode(CompiledStateMachine sm, int stateSlot) {
        super(stateSlot);
        this.sm = sm;
    }

    public CompiledStateMachine machine() {
        return sm;
    }

    static final class State {
        int current;
        boolean inTransition;
        int from;
        int to;
        float elapsed;
        float duration;
        float[] stateTime;
        /**
         * When each state was last entered, in this machine's own running seconds — Unreal's
         * {@code LastStateEntryTime}, which is what {@code MinTimeBeforeReentry} is measured against
         * ({@code AnimNode_StateMachine.cpp:798}).
         *
         * <p>⚠️ <b>Not {@link #stateTime}</b>: that one is reset on entry and only advances while
         * the state is active, so it says "how long have I been here", while a de-bounce needs "how
         * long since I was last here" — a state left two seconds ago has a frozen {@code stateTime}.
         */
        double[] lastEntry;
        /**
         * This machine's running clock, for {@link #lastEntry}. Never reset while it lives.
         *
         * <p>⚠️ {@code double}, as Unreal's {@code LastStateEntryTime} is against a {@code double}
         * world time ({@code AnimNode_StateMachine.h:223}). A {@code float} accumulator stops
         * moving once its ulp exceeds the frame time — around 2^20 seconds of updates, about a
         * fortnight for an entity nobody unloads — and from then on every de-bounce reads zero
         * elapsed and blocks its transition for ever.
         */
        double clock;
        /** Blend profile slot of the transition in flight, or -1 — see {@link CompiledTransition}. */
        int profileIndex = -1;
        /** The blend mode of the transition in flight — {@link CompiledTransition#blendMode}. */
        AlphaBlendOption blendMode = AlphaBlendOption.DEFAULT;
        /** Its drawn curve, read only when {@link #blendMode} is Custom. */
        BlendCurve blendCurve = BlendCurve.LINEAR;
        /**
         * The notify the transition in flight fires when it completes, or null.
         *
         * <p>Held here rather than looked up again at completion because the transition that is
         * finishing is not reachable from the state it is going to: a state's transitions are the
         * ones leaving it.
         */
        @Nullable
        NotifyEvent endNotify;
        /**
         * Per-joint alpha scratch for a profiled transition. Allocated with the state rather than
         * per frame, and only for machines that can actually have one: a state machine whose
         * transitions are all plain crossfades never allocates it at all.
         */
        float[] boneAlphas;
        /** The instance frame this machine was last updated in — see {@link #updatedThisFrame}. */
        int updatedFrame = -1;
    }

    /**
     * Whether this machine ran in the instance's current frame — the side of a blend that is
     * showing did, the side that is not was skipped and still holds the state it was frozen in.
     * What a tool or a test that lists the machines' states has to ask before believing one.
     */
    public boolean updatedThisFrame(AnimGraphInstance instance) {
        return state(instance).updatedFrame == instance.frame();
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        State s = new State();
        s.stateTime = new float[sm.states.length];
        s.lastEntry = new double[sm.states.length];
        if (usesBlendProfile()) {
            s.boneAlphas = new float[binding.skeleton().jointCount()];
        }
        resetState(s);
        return s;
    }

    /** Whether any transition of this machine names a blend profile. Asked once, at state creation. */
    private boolean usesBlendProfile() {
        for (CompiledState state : sm.states) {
            for (CompiledTransition transition : state.transitions) {
                if (transition.profileIndex >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void resetState(State s) {
        s.current = sm.entryState;
        s.inTransition = false;
        s.from = -1;
        s.to = -1;
        s.elapsed = 0f;
        s.duration = 0f;
        s.profileIndex = -1;
        s.blendMode = AlphaBlendOption.DEFAULT;
        s.blendCurve = BlendCurve.LINEAR;
        s.endNotify = null;
        java.util.Arrays.fill(s.stateTime, 0f);
        if (s.lastEntry != null) {
            // ⚠️ Far enough in the past that a de-bounce cannot block the FIRST entry into a state:
            // a fresh machine has never been anywhere, and "never" must not read as "just now".
            java.util.Arrays.fill(s.lastEntry, Double.NEGATIVE_INFINITY);
        }
        s.clock = 0d;
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        resetState(state(instance));
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    /**
     * The state this machine is in, by name — <b>the one it is going to</b> while a transition runs.
     *
     * <p>"Going to" rather than "coming from" because that is what the machine has decided; the
     * outgoing state is still on screen, at a falling weight, but nothing is going to bring it back.
     * The alternative reading makes every assertion about a state machine race the blend duration.
     *
     * <p>Public because it is the only way anything outside can say <i>which</i> animation is
     * playing. A test that measures the pose instead is asserting that two clips differ, which they
     * may not: an idle and a crouch-idle can agree closely enough to pass while the machine is in
     * the wrong state entirely. The editor's canvas wants the same answer to highlight the live
     * state, which is the other half of why it is here rather than in a test helper.
     */
    public String activeStateName(AnimGraphInstance instance) {
        State s = state(instance);
        int index = s.inTransition ? s.to : s.current;
        return index >= 0 && index < sm.states.length ? sm.states[index].name() : "";
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        for (CompiledState state : sm.states) {
            visitor.accept(state.poseRoot);
        }
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        s.updatedFrame = instance.frame();
        s.clock += dt;
        if (s.inTransition) {
            s.elapsed += dt;
            float alpha = transitionAlpha(s);
            s.stateTime[s.from] += dt;
            s.stateTime[s.to] += dt;
            float wf = weight * (1f - alpha);
            float wt = weight * alpha;
            // ⚠️⚠️⚠️ BOTH ends are updated for the whole crossfade, whatever the alpha says —
            // Unreal's {@code UpdateTransitionStates}, whose own comment is "update both states"
            // and which passes the weight as {@code FractionalWeight} rather than as a gate
            // (AnimNode_StateMachine.cpp:898-914). The relevancy gate that used to be here is the
            // project's rule for a BLEND, and it is wrong for a crossfade in two ways:
            //
            //   * a profiled transition reads both ends on the very first frame (at alpha 0 a bone
            //     whose Time Factor is 0 is already at the target — that is the feature), so gating
            //     on the uniform alpha EVALUATED a subtree it had not UPDATED: its players got no
            //     time and posed the head from wherever they were left;
            //   * a drawn Custom curve may sit at 0 or 1 for a stretch in the MIDDLE of the blend
            //     ("hold, then move", a bounce). The gate then froze that side's playheads for as
            //     long as the flat stretch lasted, while stateTime kept advancing — so the state's
            //     Time In State and its own clip disagreed, and the frozen side was blended back in
            //     as a stale pose.
            //
            // Only the frames of an actual transition pay for this, and it is what Unreal pays too.
            sm.states[s.from].poseRoot.update(instance, wf, dt);
            sm.states[s.to].poseRoot.update(instance, wt, dt);
            if (s.elapsed >= s.duration) {
                finishTransition(instance, s, weight);
            }
            return;
        }
        int cur = s.current;
        s.stateTime[cur] += dt;
        sm.states[cur].poseRoot.update(instance, weight, dt);
        CompiledTransition fired = findFirstSatisfied(instance, s, cur);
        if (fired != null) {
            startTransition(instance, s, cur, fired, weight);
        }
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        if (!s.inTransition) {
            sm.states[s.current].poseRoot.evaluate(instance, out);
            return;
        }
        if (s.profileIndex >= 0 && s.boneAlphas != null) {
            // the LINEAR alpha: a Time Factor divides it and eases afterwards (see boneAlpha)
            evaluateProfiled(instance, out, s, linearAlpha(s));
            return;
        }
        float alpha = transitionAlpha(s);
        if (alpha <= RELEVANCY_EPS) {
            sm.states[s.from].poseRoot.evaluate(instance, out);
        } else if (alpha >= 1f - RELEVANCY_EPS) {
            sm.states[s.to].poseRoot.evaluate(instance, out);
        } else {
            sm.states[s.from].poseRoot.evaluate(instance, out);
            LocalPose tmp = instance.pool().borrow();
            sm.states[s.to].poseRoot.evaluate(instance, tmp);
            out.blendWith(tmp, alpha);
            instance.pool().release(tmp);
        }
    }

    /**
     * The crossfade with a blend profile: one alpha per joint instead of one for the pose.
     *
     * <p>⚠️ <b>Neither end shortcut applies here</b>, and that is the point of the feature rather
     * than an oversight. At {@code alpha == 0} a bone whose Time Factor is 0 is <i>already</i> at
     * the target — that is what "instantly transition into the target state" means — so evaluating
     * the source pose alone would be wrong on the first frame. At {@code alpha == 1} a bone whose
     * Weight Factor is below 1 has still not arrived. Skipping either would put back exactly the
     * uniformity the profile exists to break.
     */
    private void evaluateProfiled(AnimGraphInstance instance, LocalPose out, State s, float alpha) {
        AnimGraphBinding binding = instance.binding();
        float[] factors = binding.profileWeights(s.profileIndex);
        var mode = binding.profileMode(s.profileIndex);
        float[] alphas = s.boneAlphas;
        for (int joint = 0; joint < alphas.length; joint++) {
            alphas[joint] = BlendProfileWeights.boneAlpha(mode, factors[joint], alpha, s.blendMode,
                    s.blendCurve);
        }
        sm.states[s.from].poseRoot.evaluate(instance, out);
        LocalPose tmp = instance.pool().borrow();
        sm.states[s.to].poseRoot.evaluate(instance, tmp);
        out.blendPerJoint(tmp, alphas);
        instance.pool().release(tmp);
    }

    /**
     * The <b>linear</b> progress of the crossfade. Kept separate from {@link #transitionAlpha}
     * because a blend profile's Time Factor divides <i>this</i> and eases afterwards, while the
     * plain crossfade eases this — Unreal's split, written out in
     * {@link com.lowdragmc.entitystudio.core.animgraph.BlendProfileWeights#boneAlpha}.
     */
    private static float linearAlpha(State s) {
        return s.duration <= 0f ? 1f : Math.min(1f, s.elapsed / s.duration);
    }

    /**
     * The crossfade's alpha with its blend mode applied — Unreal's
     * {@code Alpha = AlphaToBlendOption(ElapsedTime / CrossfadeDuration, BlendOption, CustomCurve)}
     * ({@code AnimNode_StateMachine.cpp:131-137}).
     *
     * <p>⚠️ Before this existed every transition was linear, including the ones authored expecting
     * Unreal's default — which is {@code HermiteCubic}, not linear.
     */
    private static float transitionAlpha(State s) {
        return s.blendMode.apply(linearAlpha(s), s.blendCurve);
    }

    private CompiledTransition findFirstSatisfied(AnimGraphInstance instance, State s, int cur) {
        CompiledState state = sm.states[cur];
        if (state.transitions.length == 0) {
            return null;
        }
        PhasedPlayer relevantPlayer = mostRelevantPlayer(instance, state);
        for (CompiledTransition tr : state.transitions) {
            // ⚠️ Checked before the rule, as Unreal checks it (AnimNode_StateMachine.cpp:798): a
            // de-bounce is about where the machine has recently BEEN, not about what the rule says,
            // and evaluating the rule first would let a Set Var side effect fire while blocked.
            if (tr.minTimeBeforeReentry >= 0f
                    && s.clock - s.lastEntry[tr.target] < tr.minTimeBeforeReentry) {
                continue;
            }
            if (tr.hasExitTime) {
                if (relevantPlayer == null || !relevantPlayer.crossedExitTime(instance, tr.exitTime)) {
                    continue;
                }
            }
            if (tr.rule == null) {
                if (tr.hasExitTime) {
                    return tr; // pure exit-time transition
                }
                continue; // no rule, no exit time: never fires (compiler warned)
            }
            float[] ctx = instance.exprCtx;
            ctx[0] = s.stateTime[cur];
            ctx[1] = relevantPlayer == null ? 0f : relevantPlayer.playbackRatio(instance);
            if (instance.runExprBool(tr.rule)) {
                return tr;
            }
        }
        return null;
    }

    private static PhasedPlayer mostRelevantPlayer(AnimGraphInstance instance, CompiledState state) {
        PhasedPlayer best = null;
        float bestWeight = -1f;
        for (PhasedPlayer player : state.players) {
            float w = player.lastWeight(instance);
            if (w > bestWeight) {
                bestWeight = w;
                best = player;
            }
        }
        return best;
    }

    private void startTransition(AnimGraphInstance instance, State s, int cur, CompiledTransition tr, float weight) {
        int target = tr.target;
        sm.states[target].poseRoot.initializeSubtree(instance);
        s.stateTime[target] = 0f;
        s.lastEntry[target] = s.clock;
        instance.pushEvent(new GraphEvent(GraphEvent.Kind.STATE_ENTER, sm.states[target].name));
        // Unreal fires the Start notify from TransitionToState, on the entry it has just built
        // (AnimNode_StateMachine.cpp:1406) — so it is "the transition was taken", not "the blend
        // reached somewhere", and a hard cut fires it too
        queueNotify(instance, tr.notifies.start(), target, weight);
        if (tr.duration <= 0f) {
            s.current = target;
            instance.pushEvent(new GraphEvent(GraphEvent.Kind.STATE_EXIT, sm.states[cur].name));
            // ⚠️ A hard cut fires BOTH, in that order, in one update: Unreal builds a transition
            // entry even for a crossfade of 0 and completes it, so Start and End both happen —
            // there is simply no frame in between for anything to observe.
            queueNotify(instance, tr.notifies.end(), target, weight);
            // register weights at the start position without advancing time
            sm.states[target].poseRoot.update(instance, weight, 0f);
        } else {
            s.inTransition = true;
            s.from = cur;
            s.to = target;
            s.elapsed = 0f;
            s.duration = tr.duration;
            s.blendMode = tr.blendMode;
            s.blendCurve = tr.blendCurve;
            s.endNotify = tr.notifies.end();
            // ⚠️ Only honoured when the state was created with the scratch array. A machine whose
            // transitions gained a profile after its instances existed would otherwise index a null.
            s.profileIndex = s.boneAlphas == null ? -1 : tr.profileIndex;
        }
    }

    private void finishTransition(AnimGraphInstance instance, State s, float weight) {
        instance.pushEvent(new GraphEvent(GraphEvent.Kind.STATE_EXIT, sm.states[s.from].name));
        // Unreal's End notify is the crossfade completing, not the state changing
        // (AnimNode_StateMachine.cpp:555, on the update that retires the entry)
        queueNotify(instance, s.endNotify, s.to, weight);
        // a guard rather than load-bearing: the only path back here assigns it again
        // (startTransition's crossfading branch), so a leftover cannot fire as it stands
        s.endNotify = null;
        s.current = s.to;
        s.inTransition = false;
        s.from = -1;
        s.to = -1;
        s.profileIndex = -1;
    }

    /**
     * Queues one of a transition's notifies — the same queue a clip's notifies go through, so it is
     * delivered on the game thread after the update has joined and reaches the Event Graph's
     * {@code On Anim Notify} exactly as a skeleton notify does (Unreal's
     * {@code AddAnimNotifyFromGeneratedClass} → {@code AnimNotify_<Name>}).
     *
     * @param stateIndex the state this is about — the one being entered, for both notifies
     * @param weight     this machine's share of the pose; the queue drops a notify below the
     *                   event's threshold, which is what "a transition nobody can see" means
     */
    private void queueNotify(AnimGraphInstance instance, @Nullable NotifyEvent event, int stateIndex,
                             float weight) {
        if (event == null) {
            return;
        }
        // sourceIsLeader true: a state machine is not a member of a sync group, so the "only the
        // leader's notifies fire" rule has nothing to say about it
        instance.notifyQueue().add(event, sm, sm.states[stateIndex].name(), weight, 0f, false,
                true, 0);
    }
}
