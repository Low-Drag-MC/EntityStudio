package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * What a watched run ({@link RigVm#runDebug}) is told and tells: where to stop, and how often and for how long each
 * instruction ran.
 *
 * <p>A stop is after an instruction: that instruction has run, and nothing after it. Stopping keeps nothing of the
 * run: it ends there, and the next frame's run starts from the top and stops at the same place, or one further on
 * for a step. So what the instance's memory shows after a stop is the values as they were when the instruction had
 * just run.
 *
 * <p>Four ways of saying where, each for what it is good at: after an instruction on one of its passes
 * ({@link #haltAfter}), which is the same place every frame whatever ran before it; on leaving a set of instructions
 * ({@link #haltLeaving}), for stopping after a node whichever way execution goes out of it; before an instruction
 * ({@link #haltBefore}), for stopping where an event or the inside of a function begins; and after a count of
 * instructions ({@link #haltAfterInstructions}), for going one further than last time.
 *
 * @implNote Unreal's step condition ({@code FRigVMDebugInfo::ShouldStop}, {@code RigVMDebugInfo.cpp:8-143}), which
 *     is asked as execution moves off an instruction ({@code URigVM::SetInstructionIndex}, {@code RigVM.h:869-881}):
 *     Unreal's run-to stops after its instruction too. Its breakpoints went in 5.7 for the same
 *     halt-and-run-again. The per-instruction visit counts are its {@code FRigVMInstructionVisitInfo}
 *     ({@code RigVMProfilingInfo.h:15}), the durations its {@code FRigVMProfilingInfo}.
 */
public final class RigVmDebug {

    /** How many times each instruction ran since {@link #reset} or {@link #beginFrame}. */
    public final long[] visits;

    /** How long each call instruction took in all since {@link #reset} or {@link #beginFrame}, in nanoseconds. */
    public final long[] nanos;

    /** The instruction to stop after, or -1 for none. */
    public int haltAfter = -1;

    /**
     * How many times {@link #haltAfter} is let run before the stop after it: the turn of a loop to stop in. Counted
     * by {@link #visits}, so from the start of the frame.
     */
    public int haltAfterVisits;

    /**
     * The instructions to stop on leaving, one flag an instruction, or null for none: the run stops the first time
     * it has run one of them and the next it would run is not one. For stopping after a node, or after a call of a
     * function, by whichever of the ways out of it execution takes.
     */
    @Nullable
    public boolean[] haltLeaving;

    /**
     * How many instructions to run in a frame before stopping, or -1 for no such count: the way to stop one
     * instruction further than last time. A frame's events are counted through as one (see {@link #beginFrame}),
     * and a frame that runs the same instructions as the last stops at the same place for the same number.
     */
    public long haltAfterInstructions = -1;

    /**
     * The instructions to stop before, one flag an instruction, or null for none: the run stops the first time it
     * comes to one of them, which then has not run. For stopping where something begins that has no instruction of
     * its own to stop after: an event, the inside of a function.
     */
    @Nullable
    public boolean[] haltBefore;

    boolean halted;
    int haltedAfter = -1;
    int next = -1;
    /** The instruction that ran last in this frame, or -1 before any has. */
    int last = -1;
    /** Instructions run since {@link #beginFrame}. */
    long executed;
    /** The instruction whose node is running now: where whatever that node says is said from. */
    int at = -1;

    private long frames;

    public RigVmDebug(RigProgram program) {
        visits = new long[program.instructionCount()];
        nanos = new long[program.instructionCount()];
    }

    /** Whether execution is to stop now, having just run {@code ran} with {@code next} to run after it. */
    boolean stopsAfter(int ran, int next) {
        // At the count or past it: an instruction that runs an event is counted before the event's own are, and
        // is done with only after them, by when the count has gone past.
        if ((ran == haltAfter && visits[ran] > haltAfterVisits)
                || (haltAfterInstructions >= 0 && executed >= haltAfterInstructions)) {
            return true;
        }
        boolean[] leaving = haltLeaving;
        return leaving != null && leaving[ran] && (next < 0 || !leaving[next]);
    }

    /** Whether the last run stopped partway. */
    public boolean halted() {
        return halted;
    }

    /**
     * The instruction the last run stopped after: the last it ran. -1 when it did not stop, and when it stopped
     * before anything had run.
     */
    public int haltedAfter() {
        return haltedAfter;
    }

    /**
     * The instruction the last run would have gone on to; -1 when it did not stop, and when it stopped after an
     * event's last.
     */
    public int nextInstruction() {
        return next;
    }

    /**
     * Starts a frame: the count {@link #haltAfterInstructions} goes by, and the counts and times, which are then
     * of this frame alone. Whoever runs several events in a frame says so once before the first of them.
     */
    public void beginFrame() {
        executed = 0;
        halted = false;
        haltedAfter = -1;
        next = -1;
        last = -1;
        at = -1;
        frames++;
        reset();
    }

    /** How many frames have begun: another number means there is another frame's counts to read. */
    public long frames() {
        return frames;
    }

    /** How many instructions have run since {@link #beginFrame}: where a run that stopped had got to. */
    public long executed() {
        return executed;
    }

    /** The instruction of the node that is running now, or that ran last; -1 before any has. */
    public int runningInstruction() {
        return at;
    }

    /** Forgets the counts and the times. */
    public void reset() {
        Arrays.fill(visits, 0L);
        Arrays.fill(nanos, 0L);
    }
}
