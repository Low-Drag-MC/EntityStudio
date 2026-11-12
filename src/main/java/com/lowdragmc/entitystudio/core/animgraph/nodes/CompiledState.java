package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import org.jetbrains.annotations.Nullable;

/**
 * One compiled state: its pose graph root (the state's ANIMGRAPH subgraph, rooted at its
 * OutputPose node), outgoing transitions sorted by priority (ties broken by editor order),
 * and the players found in its subtree (Sequence Player or Blend Space) — the "most-relevant player" (highest weight
 * last update) anchors exit time and Playback Ratio (design doc 06 §6.2).
 */
public final class CompiledState {
    final String name;
    final AnimNode poseRoot;
    final CompiledTransition[] transitions;
    final PhasedPlayer[] players;
    /** The editor state node it was compiled from — what a debugger matches a state box by — or null. */
    @org.jetbrains.annotations.Nullable
    final java.util.UUID uid;
    /** What it fires as it is entered, left and fully blended in — see {@link Notifies}. */
    final Notifies notifies;

    /**
     * Unreal's {@code StateEntered}, {@code StateLeft} and {@code StateFullyBlended}, baked as its are
     * ({@code AnimGraphNode_StateMachineBase.cpp:453-455}) and fired where its are: entered and left as the machine
     * goes from one state to the next ({@code AnimNode_StateMachine.cpp:1305-1306}) — entered too for the state it
     * starts in, on its first update ({@code :451}) — and fully blended as the crossfade into it completes
     * ({@code :556}).
     */
    public record Notifies(
            @Nullable NotifyEvent entered, @Nullable NotifyEvent left, @Nullable NotifyEvent fullyBlended) {

        public static final Notifies NONE = new Notifies(null, null, null);
    }

    public CompiledState(
            String name,
            AnimNode poseRoot,
            CompiledTransition[] transitions,
            PhasedPlayer[] players,
            @Nullable java.util.UUID uid) {
        this(name, poseRoot, transitions, players, uid, Notifies.NONE);
    }

    public CompiledState(
            String name,
            AnimNode poseRoot,
            CompiledTransition[] transitions,
            PhasedPlayer[] players,
            @Nullable java.util.UUID uid,
            Notifies notifies) {
        this.name = name;
        this.poseRoot = poseRoot;
        this.transitions = transitions.clone();
        this.players = players.clone();
        this.uid = uid;
        this.notifies = notifies == null ? Notifies.NONE : notifies;
    }

    public String name() {
        return name;
    }

    /** Never null. */
    public Notifies notifies() {
        return notifies;
    }

    @org.jetbrains.annotations.Nullable
    public java.util.UUID uid() {
        return uid;
    }

    public AnimNode poseRoot() {
        return poseRoot;
    }

    public int transitionCount() {
        return transitions.length;
    }

    public CompiledTransition transition(int index) {
        return transitions[index];
    }
}
