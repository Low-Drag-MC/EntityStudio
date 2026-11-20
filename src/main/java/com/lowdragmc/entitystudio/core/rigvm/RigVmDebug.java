package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Arrays;

/**
 * What a watched run ({@link RigVm#runDebug}) is told and tells: where to stop, and how often and for how long each
 * instruction ran.
 *
 * <p>Stopping keeps nothing of the run: it ends there, and the next frame's run starts from the top and stops at the
 * same place, or one further on for a step. So what the instance's memory shows after a stop is the values as they
 * were when execution reached that instruction.
 *
 * @implNote Unreal's step condition (its breakpoints went in 5.7 for the same halt-and-run-again), and the
 *     per-instruction visit counts and durations of {@code FRigVMProfilingInfo}.
 */
public final class RigVmDebug {

    /** How many times each instruction ran since {@link #reset}. */
    public final long[] visits;

    /** How long each call instruction took in all since {@link #reset}, in nanoseconds. */
    public final long[] nanos;

    /** The instruction to stop at, or -1 to run to the end. */
    public int haltAt = -1;

    /**
     * How many times to pass {@link #haltAt} before stopping there: the turn of a loop to stop in. Counted from the
     * start of each run.
     */
    public int haltAfterVisits;

    int haltVisits;
    boolean halted;
    int haltedAt = -1;

    public RigVmDebug(RigProgram program) {
        visits = new long[program.instructionCount()];
        nanos = new long[program.instructionCount()];
    }

    /** Whether the last run stopped at {@link #haltAt}. */
    public boolean halted() {
        return halted;
    }

    public int haltedAt() {
        return haltedAt;
    }

    /** Forgets the counts and the times. */
    public void reset() {
        Arrays.fill(visits, 0L);
        Arrays.fill(nanos, 0L);
    }
}
