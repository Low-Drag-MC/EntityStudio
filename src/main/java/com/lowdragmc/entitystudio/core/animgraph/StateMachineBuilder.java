package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CompiledState;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CompiledStateMachine;
import com.lowdragmc.entitystudio.core.animgraph.nodes.CompiledTransition;
import com.lowdragmc.entitystudio.core.animgraph.nodes.PhasedPlayer;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * A state machine assembled in Java ({@link AnimGraphBuilder#stateMachine}), into the same {@link StateMachineNode}
 * the compiler makes of an editor's machine: states with a pose each, transitions between them by name, and the
 * defaults an editor transition starts with.
 *
 * <pre>{@code
 * StateMachineBuilder locomotion = graph.stateMachine("Locomotion");
 * locomotion.state("Idle", idlePose);                    // the first state is the entry unless entry() says
 * locomotion.state("Walk", walkPose);
 * locomotion.transition("Idle", "Walk").rule(moving.pin());
 * locomotion.transition("Walk", "Idle").rule(ValuePin.condition(i -> !moving.get(i))).duration(0.3f);
 * AnimNode node = locomotion.build();
 * }</pre>
 */
public final class StateMachineBuilder {

    private final AnimGraphBuilder graph;
    private final String name;
    private final Map<String, State> states = new LinkedHashMap<>();
    private final List<Transition> transitions = new ArrayList<>();

    @Nullable
    private String entry;

    private boolean built;

    StateMachineBuilder(AnimGraphBuilder graph, String name) {
        this.graph = graph;
        this.name = name;
    }

    private record State(String name, AnimNode pose, CompiledState.Notifies notifies) {}

    public StateMachineBuilder state(String name, AnimNode pose) {
        return state(name, pose, CompiledState.Notifies.NONE);
    }

    /** @param notifies what entering, leaving and fully blending into the state fire */
    public StateMachineBuilder state(String name, AnimNode pose, CompiledState.Notifies notifies) {
        if (states.containsKey(name)) {
            throw new IllegalArgumentException(this.name + ": a state is already called '" + name + "'");
        }
        states.put(name, new State(name, pose, notifies));
        return this;
    }

    /** The state the machine starts in; the first one added when not said. */
    public StateMachineBuilder entry(String state) {
        this.entry = state;
        return this;
    }

    /**
     * A transition, checked in the order added among those of one source state with the same {@link
     * Transition#priority}; it starts as an editor transition does: {@value AnimGraphCompiler#DEFAULT_TRANSITION_DURATION}
     * seconds, the default blend mode, no exit time.
     */
    public Transition transition(String from, String to) {
        Transition transition = new Transition(from, to);
        transitions.add(transition);
        return transition;
    }

    /**
     * The machine, as a node with a slot of its own.
     *
     * @throws IllegalStateException for no states, a transition naming a state there is not, or one that can never
     *     fire (no rule and no exit time)
     */
    public StateMachineNode build() {
        if (built) {
            throw new IllegalStateException(name + ": already built");
        }
        built = true;
        if (states.isEmpty()) {
            throw new IllegalStateException(name + ": a state machine needs a state");
        }
        List<String> order = new ArrayList<>(states.keySet());
        String entryState = entry != null ? entry : order.getFirst();
        int entryIndex = indexOf(order, entryState, "the entry");
        List<List<Transition>> perState = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            perState.add(new ArrayList<>());
        }
        for (Transition transition : transitions) {
            if (transition.rule == null && !transition.hasExitTime) {
                throw new IllegalStateException(
                        name + ": " + transition.from + " -> " + transition.to + " has no rule and no exit time");
            }
            perState.get(indexOf(order, transition.from, "a transition's source"))
                    .add(transition);
        }
        CompiledState[] compiled = new CompiledState[order.size()];
        for (int i = 0; i < compiled.length; i++) {
            State state = states.get(order.get(i));
            List<Transition> outgoing = perState.get(i);
            outgoing.sort(Comparator.comparingInt(t -> t.priority)); // stable: ties keep the order added
            CompiledTransition[] out = new CompiledTransition[outgoing.size()];
            for (int t = 0; t < out.length; t++) {
                out[t] = outgoing.get(t).compile(indexOf(order, outgoing.get(t).to, "a transition's target"));
            }
            // the players exit time and Playback Ratio anchor to, as the compiler collects them
            List<PhasedPlayer> players = new ArrayList<>();
            state.pose.visitSubtree(node -> {
                if (node instanceof PhasedPlayer player) {
                    players.add(player);
                }
            });
            compiled[i] = new CompiledState(
                    state.name, state.pose, out, players.toArray(new PhasedPlayer[0]), null, state.notifies);
        }
        return new StateMachineNode(new CompiledStateMachine(compiled, entryIndex, name), graph.nextStateSlot());
    }

    private int indexOf(List<String> order, String state, String what) {
        int index = order.indexOf(state);
        if (index < 0) {
            throw new IllegalStateException(name + ": " + what + " names no state '" + state + "'");
        }
        return index;
    }

    /** One transition's settings, each as the editor's transition details name it. */
    public final class Transition {
        private final String from;
        private final String to;

        @Nullable
        private ValuePin rule;

        private float duration = AnimGraphCompiler.DEFAULT_TRANSITION_DURATION;
        private boolean hasExitTime;
        private float exitTime = 1f;
        private int priority;

        @Nullable
        private String blendProfile;

        private AlphaBlendOption blendMode = AlphaBlendOption.DEFAULT;
        private RichCurve blendCurve = new RichCurve();
        private float minTimeBeforeReentry = -1f;
        private CompiledTransition.Notifies notifies = CompiledTransition.Notifies.NONE;

        private Transition(String from, String to) {
            this.from = from;
            this.to = to;
        }

        /** Fires the transition while it reads above 0.5: a bool variable's pin, or {@link ValuePin#condition}. */
        public Transition rule(ValuePin rule) {
            this.rule = rule;
            return this;
        }

        /** Crossfade seconds; 0 is a cut. */
        public Transition duration(float seconds) {
            this.duration = seconds;
            return this;
        }

        /** Fires once the source state's most relevant player is past this fraction of its clip (and the rule, if any). */
        public Transition exitTime(float fraction) {
            this.hasExitTime = true;
            this.exitTime = fraction;
            return this;
        }

        /** Lower is asked first. */
        public Transition priority(int priority) {
            this.priority = priority;
            return this;
        }

        /** Crossfades per bone by the skeleton's blend profile of this name. */
        public Transition blendProfile(String profileRef) {
            this.blendProfile = profileRef;
            return this;
        }

        public Transition blendMode(AlphaBlendOption mode) {
            this.blendMode = mode;
            return this;
        }

        /** The shape {@link AlphaBlendOption#CUSTOM} follows. */
        public Transition blendCurve(RichCurve curve) {
            this.blendCurve = curve;
            return this;
        }

        /** Seconds the target state must have been left for before this transition may enter it again. */
        public Transition minTimeBeforeReentry(float seconds) {
            this.minTimeBeforeReentry = seconds;
            return this;
        }

        public Transition notifies(
                @Nullable NotifyEvent start, @Nullable NotifyEvent end, @Nullable NotifyEvent interrupt) {
            this.notifies = new CompiledTransition.Notifies(start, end, interrupt);
            return this;
        }

        private CompiledTransition compile(int target) {
            int profileIndex = blendProfile == null
                    ? -1
                    : graph.profileSlot(BlendProfileSlot.named(blendProfile, BlendProfileSlot.Usage.TRANSITION));
            return new CompiledTransition(
                    target,
                    rule,
                    duration,
                    hasExitTime,
                    exitTime,
                    profileIndex,
                    blendMode,
                    minTimeBeforeReentry,
                    blendCurve,
                    notifies);
        }
    }
}
