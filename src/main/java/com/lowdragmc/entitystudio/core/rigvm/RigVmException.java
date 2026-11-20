package com.lowdragmc.entitystudio.core.rigvm;

import org.jetbrains.annotations.Nullable;

/**
 * A run that stopped: a loop the executor would not let go round any more, or a node that threw. It says where, as
 * the instruction and the graph's node that instruction came from, which is what somebody looking at the graph needs
 * and what a node's own exception does not know.
 */
public final class RigVmException extends RuntimeException {

    private final int instruction;
    private final int node;

    RigVmException(RigProgram program, int instruction, String message, @Nullable Throwable cause) {
        super(where(program, instruction) + ": " + message, cause);
        this.instruction = instruction;
        this.node = program.instructionNode(instruction);
    }

    private static String where(RigProgram program, int instruction) {
        int node = program.instructionNode(instruction);
        return program.instructionLabel(instruction) + (node >= 0 ? " (node " + node + ")" : "");
    }

    /** The instruction the run stopped at. */
    public int instruction() {
        return instruction;
    }

    /** The graph's node that instruction came from, or -1. */
    public int node() {
        return node;
    }
}
