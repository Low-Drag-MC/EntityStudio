package com.lowdragmc.entitystudio.core.animgraph.nodes;

/** The compiled body of a state machine node. */
public final class CompiledStateMachine {
    final CompiledState[] states;
    final int entryState;
    /** What its author called it — the state machine node's title — for a debugger to name it by. */
    final String name;

    public CompiledStateMachine(CompiledState[] states, int entryState) {
        this(states, entryState, "State Machine");
    }

    public CompiledStateMachine(CompiledState[] states, int entryState, String name) {
        if (entryState < 0 || entryState >= states.length) {
            throw new IllegalArgumentException("entry state " + entryState + " outside states array");
        }
        this.states = states.clone();
        this.entryState = entryState;
        this.name = name;
    }

    public String name() {
        return name;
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

    /** The index of the state compiled from that editor state node, or {@code -1}. */
    public int indexOf(java.util.UUID editorStateUid) {
        for (int i = 0; i < states.length; i++) {
            if (editorStateUid.equals(states[i].uid())) {
                return i;
            }
        }
        return -1;
    }
}
