package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.BlendProfileWeights;
import com.lowdragmc.entitystudio.core.animgraph.GraphEvent;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * A state machine as a pose node (design doc 06 §6) — Unreal's {@code FAnimNode_StateMachine}
 * ({@code AnimNode_StateMachine.cpp}) where it matters:
 * <ul>
 *   <li>Transitions of the current state are checked after its subtree advanced this frame, in
 *       priority order; the first satisfied one fires. A rule fires when its program returns true
 *       AND (if hasExitTime) the most-relevant player crossed the exit-time window this frame
 *       ("crossed exitTime or a loop equivalent of it").</li>
 *   <li>⭐ <b>Checked mid-blend too</b> — Unreal's {@code ActiveTransitionArray}: the moment a
 *       transition is taken the machine is in its target, and that state's own transitions are
 *       asked on every update after, whether the crossfade into it has finished or not. A new
 *       transition is pushed onto the stack of the ones in flight and blends from whatever they
 *       make together, so turning back halfway is a blend from halfway, not a wait for the first
 *       crossfade to finish ({@code :457-501}, {@code TransitionToState :1293-1408}).</li>
 *   <li>Firing consumes the trigger variables the rule references and re-initializes the target
 *       subtree — <b>unless the target still has weight</b>, from a crossfade it is leaving or one
 *       it is coming back through: Unreal's {@code bAlreadyActive} ({@code SetState :1218, :1264}),
 *       which keeps it playing where it is. A target that still has weight is also crossfaded into
 *       sooner, by what it already has ({@code CalculateInverseAlpha}). Duration 0 is a hard cut.
 *       A transition into the state the machine is already in is never taken ({@code :483}).</li>
 *   <li>A newer transition finishing retires every older one ({@code :603-612}); the End notify is
 *       the newest one's alone, and a transition a newer one replaces fires its Interrupt notify.
 *       ⚠️ One frame differs, from the order in the first item: Unreal asks the rules before it
 *       advances the crossfades, so a crossfade that would finish on the very update a new one is
 *       taken is interrupted there; here it has finished — End, no Interrupt.</li>
 *   <li>STATE_ENTER fires when a state starts blending in; STATE_EXIT when it has fully faded out
 *       of every transition in flight. A state with weight keeps updating — every state a
 *       transition in flight holds is updated once a frame, at its share.</li>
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

    /** One crossfade in flight — Unreal's {@code FAnimationActiveTransitionEntry}. */
    static final class Transition {
        int previous;
        int next;
        float elapsed;
        /** The crossfade's length — the authored one, shortened by any weight the target already had. */
        float duration;
        /** The linear progress, 0..1. */
        float linear;
        /** And eased, by {@link #blendMode} — Unreal's {@code Alpha}. */
        float alpha;
        /** Blend profile slot of this crossfade, or -1 — see {@link CompiledTransition}. */
        int profileIndex = -1;
        AlphaBlendOption blendMode = AlphaBlendOption.DEFAULT;
        /** Its drawn curve, read only when {@link #blendMode} is Custom; none is linear. */
        @Nullable
        RichCurve blendCurve;
        /**
         * The notifies this crossfade fires as it completes and if a newer one replaces it, or null.
         *
         * <p>Held here rather than looked up again because the transition is not reachable from the
         * state it is going to: a state's transitions are the ones leaving it.
         */
        @Nullable
        NotifyEvent endNotify;
        @Nullable
        NotifyEvent interruptNotify;
    }

    static final class State {
        /** The state the machine is in — the target of the newest transition while any are in flight. */
        int current;
        /** Whether it has updated since it was reset — Unreal's {@code bFirstUpdate}, the start state's entering. */
        boolean started;
        /** The crossfades in flight, oldest first; {@link #transitionCount} of them are live. */
        Transition[] transitions = new Transition[4];
        int transitionCount;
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
        /**
         * Scratch over the states, for one pass at a time: which ones this frame's update has
         * reached already (Unreal's {@code StatesUpdated}), and, before that, which ones a retiring
         * or cut stack has already let go of or is keeping.
         */
        boolean[] marks;
        /**
         * Which states were last entered <b>without</b> being restarted, because they still had
         * weight (Unreal's {@code bAlreadyActive}).
         *
         * <p>⚠️ What it is for: an exit time is a <i>crossing</i> here (§6.2), and a state resumed
         * with a non-looping clip already past its exit point — a Land turned back to before it had
         * faded out — would never cross it again and would hold its last frame for ever. Unreal's
         * own exit rule reads time <i>remaining</i>, a level, and leaves such a state at once; so
         * for a resumed state, standing past the point counts ({@link PhasedPlayer#pastExitTime}).
         * A state entered fresh keeps the crossing rule unchanged.
         */
        boolean[] resumed;
        /**
         * Each state's pose for the evaluation in progress, or null before it is asked for —
         * Unreal's {@code StateCachedPoses} ({@code AnimNode_StateMachine.cpp:990},
         * {@code EvaluateState :1588-1604}). Borrowed from the instance's pool and handed back at the
         * end of the same evaluation.
         */
        LocalPose[] poseCache;
        /**
         * Per-joint alpha scratch for a profiled transition. Allocated with the state rather than
         * per frame, and only for machines that can actually have one: a state machine whose
         * transitions are all plain crossfades never allocates it at all.
         */
        float[] boneAlphas;
        /** The instance frame this machine was last updated in — see {@link #updatedThisFrame}. */
        int updatedFrame = -1;

        State() {
            for (int i = 0; i < transitions.length; i++) {
                transitions[i] = new Transition();
            }
        }

        Transition push() {
            if (transitionCount == transitions.length) {
                transitions = java.util.Arrays.copyOf(transitions, transitions.length * 2);
                for (int i = transitionCount; i < transitions.length; i++) {
                    transitions[i] = new Transition();
                }
            }
            return transitions[transitionCount++];
        }

        /** Drops the oldest {@code n}, keeping the rest in order — the pooled entries go to the back. */
        void retireOldest(int n) {
            for (int i = 0; i + n < transitionCount; i++) {
                Transition retired = transitions[i];
                transitions[i] = transitions[i + n];
                transitions[i + n] = retired;
            }
            transitionCount -= n;
        }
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
        s.marks = new boolean[sm.states.length];
        s.resumed = new boolean[sm.states.length];
        s.poseCache = new LocalPose[sm.states.length];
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
        s.started = false;
        s.transitionCount = 0;
        java.util.Arrays.fill(s.stateTime, 0f);
        if (s.resumed != null) {
            java.util.Arrays.fill(s.resumed, false);
        }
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
        return s.current >= 0 && s.current < sm.states.length ? sm.states[s.current].name() : "";
    }

    /**
     * How much of the machine's pose a state is right now, 0..1 — Unreal's {@code GetStateWeight}
     * ({@code AnimNode_StateMachine.cpp:1414-1450}), term for term: the first crossfade's source
     * counts its {@code 1 − alpha}, every target its alpha, and each newer crossfade scales what came
     * before it by its own {@code 1 − alpha}.
     */
    public float stateWeight(AnimGraphInstance instance, String name) {
        State s = state(instance);
        for (int i = 0; i < sm.states.length; i++) {
            if (sm.states[i].name().equals(name)) {
                return stateWeight(s, i);
            }
        }
        return 0f;
    }

    // ---- for a debugger: read-only, between frames

    /**
     * One crossfade in flight, as a tool sees it — Unreal's {@code FAnimationActiveTransitionEntry}, read
     * only. {@code from} and {@code to} are state indices ({@link CompiledStateMachine#state}).
     */
    public record ActiveTransition(int from, int to, float alpha, float elapsed, float duration) {
    }

    /** The index of the state the machine is in — the target of the newest crossfade while any run. */
    public int currentState(AnimGraphInstance instance) {
        return state(instance).current;
    }

    /** How much of the machine's pose a state is right now, by index — {@link #stateWeight(AnimGraphInstance, String)}. */
    public float stateWeight(AnimGraphInstance instance, int index) {
        return index < 0 || index >= sm.states.length ? 0f : stateWeight(state(instance), index);
    }

    /**
     * How long a state has been active, in seconds — Unreal's {@code ElapsedTime} on a state's debug
     * record ({@code RecordStateData}), what the state's popup says as "Active for Ns".
     */
    public float stateTime(AnimGraphInstance instance, int index) {
        State s = state(instance);
        return index < 0 || index >= s.stateTime.length ? 0f : s.stateTime[index];
    }

    /**
     * The crossfades in flight, oldest first — what a state machine canvas lights up, Unreal's
     * {@code IsTransitionActive} ({@code SGraphNodeAnimTransition.cpp:411}).
     */
    public java.util.List<ActiveTransition> activeTransitions(AnimGraphInstance instance) {
        State s = state(instance);
        if (s.transitionCount == 0) {
            return java.util.List.of();
        }
        java.util.List<ActiveTransition> active = new java.util.ArrayList<>(s.transitionCount);
        for (int i = 0; i < s.transitionCount; i++) {
            Transition t = s.transitions[i];
            active.add(new ActiveTransition(t.previous, t.next, t.alpha, t.elapsed, t.duration));
        }
        return active;
    }

    private static float stateWeight(State s, int index) {
        if (s.transitionCount == 0) {
            return index == s.current ? 1f : 0f;
        }
        float total = 0f;
        for (int i = 0; i < s.transitionCount; i++) {
            Transition t = s.transitions[i];
            float source = 1f - t.alpha;
            if (i > 0) {
                total *= source;
            } else if (t.previous == index) {
                total += source;
            }
            if (t.next == index) {
                total += t.alpha;
            }
        }
        return clamp01(total);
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
        if (!s.started) {
            s.started = true;
            // the state it starts in is entered too, on its first update (AnimNode_StateMachine.cpp:447-452)
            queueNotify(instance, sm.states[s.current].notifies.entered(), s.current, weight);
        }
        if (s.transitionCount > 0) {
            advanceTransitions(instance, s, weight, dt);
        }
        if (s.transitionCount > 0) {
            // ⚠️⚠️⚠️ EVERY state a crossfade holds is updated, whatever its share — Unreal's
            // UpdateTransitionStates, whose own comment is "update both states" and which passes the
            // weight as FractionalWeight rather than as a gate (AnimNode_StateMachine.cpp:898-914).
            // A relevancy gate here is wrong for a crossfade in two ways:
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
            // Once a frame each, as Unreal's StatesUpdated keeps it: a state two crossfades hold —
            // the one turned back to — would otherwise play twice as fast.
            java.util.Arrays.fill(s.marks, false);
            for (int i = 0; i < s.transitionCount; i++) {
                Transition t = s.transitions[i];
                updateOnce(instance, s, t.previous, weight, dt);
                updateOnce(instance, s, t.next, weight, dt);
            }
        } else {
            s.stateTime[s.current] += dt;
            sm.states[s.current].poseRoot.update(instance, weight, dt);
        }
        CompiledTransition fired = findFirstSatisfied(instance, s, s.current);
        if (fired != null) {
            startTransition(instance, s, s.current, fired, weight);
        }
    }

    private void updateOnce(AnimGraphInstance instance, State s, int index, float weight, float dt) {
        if (s.marks[index]) {
            return;
        }
        s.marks[index] = true;
        s.stateTime[index] += dt;
        sm.states[index].poseRoot.update(instance, weight * stateWeight(s, index), dt);
    }

    /**
     * Advances every crossfade in flight, then retires the finished: a crossfade finishing retires
     * every older one with it ({@code :603-612}) — once the newest has arrived, everything it blended
     * from is gone. Only the newest one's End notify fires ({@code :553-555}).
     */
    private void advanceTransitions(AnimGraphInstance instance, State s, float weight, float dt) {
        int newestFinished = -1;
        for (int i = 0; i < s.transitionCount; i++) {
            Transition t = s.transitions[i];
            t.elapsed += dt;
            t.linear = t.duration <= 0f ? 1f : Math.min(1f, t.elapsed / t.duration);
            // Unreal's Alpha = AlphaToBlendOption(ElapsedTime / CrossfadeDuration, BlendOption, CustomCurve)
            // (AnimNode_StateMachine.cpp:131-137) — eased, where the profiled path reads the linear one
            t.alpha = t.blendMode.apply(t.linear, t.blendCurve);
            if (t.linear >= 1f) {
                newestFinished = i;
            }
        }
        if (newestFinished < 0) {
            return;
        }
        if (newestFinished == s.transitionCount - 1) {
            // Unreal's End notify is the crossfade completing, not the state changing — and only the
            // newest's, on the update that retires it (AnimNode_StateMachine.cpp:553-555)
            queueNotify(instance, s.transitions[newestFinished].endNotify, s.current, weight);
            queueNotify(instance, sm.states[s.current].notifies.fullyBlended(), s.current, weight);
        }
        int retiring = newestFinished + 1;
        // the states that leave with them — every one they held but the one the machine is in and
        // the ones a crossfade still running holds (Unreal's "Fully Blended Out", :535-546, :561-577)
        java.util.Arrays.fill(s.marks, false);
        s.marks[s.current] = true;
        for (int i = retiring; i < s.transitionCount; i++) {
            s.marks[s.transitions[i].previous] = true;
            s.marks[s.transitions[i].next] = true;
        }
        for (int i = 0; i < retiring; i++) {
            exitOnce(instance, s, s.transitions[i].previous);
            exitOnce(instance, s, s.transitions[i].next);
        }
        s.retireOldest(retiring);
    }

    /** STATE_EXIT for a state not {@link State#marks marked} as staying or as already sent, and marks it. */
    private void exitOnce(AnimGraphInstance instance, State s, int index) {
        if (s.marks[index]) {
            return;
        }
        s.marks[index] = true;
        instance.pushEvent(new GraphEvent(GraphEvent.Kind.STATE_EXIT, sm.states[index].name));
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        if (s.transitionCount == 0) {
            sm.states[s.current].poseRoot.evaluate(instance, out);
            return;
        }
        // Unreal's Evaluate_AnyThread (AnimNode_StateMachine.cpp:987-1022): each crossfade blends its
        // target into what the ones before it made, the first one from its source. Started from the
        // newest crossfade that is all target, as nothing older than it shows.
        int first = 0;
        for (int i = s.transitionCount - 1; i >= 0; i--) {
            if (fullyIn(s.transitions[i])) {
                first = i;
                break;
            }
        }
        Transition head = s.transitions[first];
        if (fullyIn(head)) {
            out.copyFrom(statePose(instance, s, head.next));
            first++;
        } else {
            out.copyFrom(statePose(instance, s, head.previous));
        }
        for (int i = first; i < s.transitionCount; i++) {
            Transition t = s.transitions[i];
            boolean profiled = t.profileIndex >= 0;
            if (!profiled && t.alpha <= RELEVANCY_EPS) {
                continue;
            }
            LocalPose next = statePose(instance, s, t.next);
            if (profiled) {
                // the LINEAR alpha: a Time Factor divides it and eases afterwards (see boneAlpha)
                profileAlphas(instance, s, t);
                out.blendPerJoint(next, s.boneAlphas);
            } else {
                out.blendWith(next, t.alpha);
            }
        }
        LocalPose[] cache = s.poseCache;
        for (int i = 0; i < cache.length; i++) {
            if (cache[i] != null) {
                instance.pool().release(cache[i]);
                cache[i] = null;
            }
        }
    }

    /**
     * A state's pose for this evaluation, evaluated the first time it is asked for — Unreal's
     * {@code EvaluateState} ({@code AnimNode_StateMachine.cpp:1588-1604}).
     *
     * <p>⚠️ Once, however many crossfades hold the state: a state turned back to is both the first
     * crossfade's source and the second's target, and evaluating its subtree twice is not only twice
     * the cost. Some evaluates step something — an Anim Dynamics chain simulates by the time its
     * update handed it, an Orientation Warping interpolates — and would run at double speed for as
     * long as the stack held the state twice.
     */
    private LocalPose statePose(AnimGraphInstance instance, State s, int index) {
        LocalPose pose = s.poseCache[index];
        if (pose == null) {
            pose = instance.pool().borrow();
            sm.states[index].poseRoot.evaluate(instance, pose);
            s.poseCache[index] = pose;
        }
        return pose;
    }

    /**
     * Whether a crossfade shows its target alone. Never for a profiled one — see
     * {@link #profileAlphas}: its bones arrive at their own times, whatever the uniform alpha says.
     */
    private static boolean fullyIn(Transition t) {
        return t.profileIndex < 0 && t.alpha >= 1f - RELEVANCY_EPS;
    }

    /**
     * A profiled crossfade's alpha per joint.
     *
     * <p>⚠️ <b>Neither end shortcut applies here</b>, and that is the point of the feature rather
     * than an oversight. At {@code alpha == 0} a bone whose Time Factor is 0 is <i>already</i> at
     * the target — that is what "instantly transition into the target state" means — so evaluating
     * the source pose alone would be wrong on the first frame. At {@code alpha == 1} a bone whose
     * Weight Factor is below 1 has still not arrived. Skipping either would put back exactly the
     * uniformity the profile exists to break.
     */
    private static void profileAlphas(AnimGraphInstance instance, State s, Transition t) {
        AnimGraphBinding binding = instance.binding();
        float[] factors = binding.profileWeights(t.profileIndex);
        var mode = binding.profileMode(t.profileIndex);
        float[] alphas = s.boneAlphas;
        for (int joint = 0; joint < alphas.length; joint++) {
            alphas[joint] = BlendProfileWeights.boneAlpha(mode, factors[joint], t.linear, t.blendMode, t.blendCurve);
        }
    }

    private CompiledTransition findFirstSatisfied(AnimGraphInstance instance, State s, int cur) {
        CompiledState state = sm.states[cur];
        if (state.transitions.length == 0) {
            return null;
        }
        PhasedPlayer relevantPlayer = mostRelevantPlayer(instance, state);
        for (CompiledTransition tr : state.transitions) {
            // a transition back into the state the machine is in is never taken — Unreal's
            // CanTransition (AnimNode_StateMachine.cpp:483), short of the self-inertialization this
            // project has no counterpart for. The canvas refuses to draw one; a graph built in code
            // can still hold one, and would otherwise cut to itself every frame its rule is true.
            if (tr.target == cur) {
                continue;
            }
            // ⚠️ Checked before the rule, as Unreal checks it (AnimNode_StateMachine.cpp:798): a
            // de-bounce is about where the machine has recently BEEN, not about what the rule says,
            // and evaluating the rule first would let a Set Var side effect fire while blocked.
            if (tr.minTimeBeforeReentry >= 0f
                    && s.clock - s.lastEntry[tr.target] < tr.minTimeBeforeReentry) {
                continue;
            }
            if (tr.hasExitTime) {
                if (relevantPlayer == null || !(relevantPlayer.crossedExitTime(instance, tr.exitTime)
                        || s.resumed[cur] && relevantPlayer.pastExitTime(instance, tr.exitTime))) {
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

    /** Unreal's {@code TransitionToState} ({@code AnimNode_StateMachine.cpp:1293-1408}) and {@code SetState}. */
    private void startTransition(AnimGraphInstance instance, State s, int cur, CompiledTransition tr, float weight) {
        int target = tr.target;
        // the newest crossfade still running learns it has been interrupted (:1296-1299)
        if (s.transitionCount > 0) {
            queueNotify(instance, s.transitions[s.transitionCount - 1].interruptNotify, cur, weight);
        }
        // then the state left and the one entered, before the transition's own Start (:1305-1306, :1406)
        queueNotify(instance, sm.states[cur].notifies.left(), cur, weight);
        queueNotify(instance, sm.states[target].notifies.entered(), target, weight);
        // a target with weight is part of a crossfade still in flight: it keeps playing where it is
        // (SetState's bAlreadyActive, :1218 and :1264), and the crossfade into it is shorter by what
        // it already has (read at :1335, applied in the entry's constructor :69-70)
        float existing = stateWeight(s, target);
        boolean resumed = existing > 0f;
        if (!resumed) {
            sm.states[target].poseRoot.initializeSubtree(instance);
        }
        s.resumed[target] = resumed;
        s.stateTime[target] = 0f;
        s.lastEntry[target] = s.clock;
        instance.pushEvent(new GraphEvent(GraphEvent.Kind.STATE_ENTER, sm.states[target].name));
        // Unreal fires the Start notify from TransitionToState, on the entry it has just built
        // (AnimNode_StateMachine.cpp:1406) — so it is "the transition was taken", not "the blend
        // reached somewhere", and a hard cut fires it too
        queueNotify(instance, tr.notifies.start(), target, weight);
        float duration = tr.duration * inverseAlpha(tr.blendMode, 1f - existing);
        if (duration <= 0f) {
            // a hard cut: everything in flight goes with it, now — Unreal builds an entry of 0 and
            // completes it on the same update, and the newest completing retires every older one
            java.util.Arrays.fill(s.marks, false);
            s.marks[target] = true;
            for (int i = 0; i < s.transitionCount; i++) {
                exitOnce(instance, s, s.transitions[i].previous);
                exitOnce(instance, s, s.transitions[i].next);
            }
            exitOnce(instance, s, cur);
            s.transitionCount = 0;
            s.current = target;
            // ⚠️ A hard cut fires BOTH, in that order, in one update: Unreal builds a transition
            // entry even for a crossfade of 0 and completes it, so Start and End both happen —
            // there is simply no frame in between for anything to observe.
            queueNotify(instance, tr.notifies.end(), target, weight);
            queueNotify(instance, sm.states[target].notifies.fullyBlended(), target, weight);
            // register weights at the start position without advancing time — for a target that was
            // just restarted. One that kept its weight was held by the stack, so this frame's update
            // already reached it; Unreal updates a state once a frame (StatesUpdated), and a second
            // pass is not free here either: a synced player steps by the group's delta, not by dt,
            // so it would play and pay out its root motion twice.
            if (!resumed) {
                sm.states[target].poseRoot.update(instance, weight, 0f);
            }
            return;
        }
        Transition t = s.push();
        t.previous = cur;
        t.next = target;
        t.elapsed = 0f;
        t.duration = duration;
        t.linear = 0f;
        t.blendMode = tr.blendMode;
        t.blendCurve = tr.blendCurve;
        t.alpha = t.blendMode.apply(0f, t.blendCurve);
        t.endNotify = tr.notifies.end();
        t.interruptNotify = tr.notifies.interrupt();
        // ⚠️ Only honoured when the state was created with the scratch array. A machine whose
        // transitions gained a profile after its instances existed would otherwise index a null.
        t.profileIndex = s.boneAlphas == null ? -1 : tr.profileIndex;
        s.current = target;
    }

    /**
     * How much of a crossfade is left when its target already has some of the pose — Unreal's
     * {@code CalculateInverseAlpha} ({@code AnimNode_StateMachine.cpp:78-96}): for Hermite Cubic a
     * cubic fit of the curve's inverse, for anything else the fraction itself.
     */
    private static float inverseAlpha(AlphaBlendOption mode, float fraction) {
        if (mode == AlphaBlendOption.HERMITE_CUBIC) {
            float a = 4f / 3f;
            float b = -2f;
            float c = 5f / 3f;
            return fraction * fraction * fraction * a + fraction * fraction * b + fraction * c;
        }
        return clamp01(fraction);
    }

    /**
     * Queues one of a transition's notifies — the same queue a clip's notifies go through, so it is
     * delivered on the game thread after the update has joined and reaches the Event Graph's
     * {@code On Anim Notify} exactly as a skeleton notify does (Unreal's
     * {@code AddAnimNotifyFromGeneratedClass} → {@code AnimNotify_<Name>}).
     *
     * @param stateIndex the state this is about — the one being entered, for the start and end
     *                   notifies; the one the interrupted crossfade was going to, for an interrupt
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
