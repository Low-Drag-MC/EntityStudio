package com.lowdragmc.entitystudio.core.animgraph.nodes;

/** The compiled body of a state machine node. */
public final class CompiledStateMachine {
    final CompiledState[] states;
    final int entryState;

    public CompiledStateMachine(CompiledState[] states, int entryState) {
        if (entryState < 0 || entryState >= states.length) {
            throw new IllegalArgumentException("entry state " + entryState + " outside states array");
        }
        this.states = states.clone();
        this.entryState = entryState;
    }

    public int stateCount() {
        return states.length;
    }

    public CompiledState state(int index) {
        return states[index];
    }

    public int entryState() {
        return entryState;
    }
}
