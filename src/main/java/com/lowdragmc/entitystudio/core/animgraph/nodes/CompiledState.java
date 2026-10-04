package com.lowdragmc.entitystudio.core.animgraph.nodes;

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

    public CompiledState(String name, AnimNode poseRoot, CompiledTransition[] transitions,
                         PhasedPlayer[] players, @org.jetbrains.annotations.Nullable java.util.UUID uid) {
        this.name = name;
        this.poseRoot = poseRoot;
        this.transitions = transitions.clone();
        this.players = players.clone();
        this.uid = uid;
    }

    public String name() {
        return name;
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
