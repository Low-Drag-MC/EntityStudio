package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.RigVm;
import com.lowdragmc.entitystudio.core.rigvm.RigVmDebug;
import org.jetbrains.annotations.Nullable;

/**
 * A rig's logic that is a compiled graph: each event runs the program from where that event starts in it. What a
 * graph built in Java or drawn in an editor becomes, and to the rig no different from a logic written as methods.
 *
 * <p>One per rig instance, with that instance's memory: what the graph's nodes remember between frames. The program
 * is every instance's.
 */
public final class RigGraphLogic implements RigLogic {

    private final RigProgram program;
    private final RigMemory memory;
    private final int construction;
    private final int postConstruction;
    private final int preForwardsSolve;
    private final int forwardsSolve;
    private final int postForwardsSolve;
    private final int backwardsSolve;
    private final int interaction;

    /** Set by whoever is looking at this rig: its runs are then counted, timed, and stopped where asked. */
    @Nullable
    private RigVmDebug debug;

    public RigGraphLogic(RigProgram program) {
        this.program = program;
        this.memory = program.newMemory();
        construction = program.entry(RigEvents.CONSTRUCTION);
        postConstruction = program.entry(RigEvents.POST_CONSTRUCTION);
        preForwardsSolve = program.entry(RigEvents.PRE_FORWARDS_SOLVE);
        forwardsSolve = program.entry(RigEvents.FORWARDS_SOLVE);
        postForwardsSolve = program.entry(RigEvents.POST_FORWARDS_SOLVE);
        backwardsSolve = program.entry(RigEvents.BACKWARDS_SOLVE);
        interaction = program.entry(RigEvents.INTERACTION);
    }

    public RigProgram program() {
        return program;
    }

    /** This instance's values, for a debugger to read. Not to be read while the rig is being evaluated. */
    public RigMemory memory() {
        return memory;
    }

    /**
     * Watches this rig's runs, or stops watching with null: see {@link RigVmDebug}. While watched, a run that is
     * stopped leaves the rest of its event undone, and the rig runs no event after it that frame, so that what the
     * rig holds is what it held when execution got there.
     */
    public void setDebug(@Nullable RigVmDebug debug) {
        this.debug = debug;
        halted = false;
    }

    @Nullable
    public RigVmDebug debug() {
        return debug;
    }

    private boolean halted;

    @Override
    public void beginEvaluation() {
        halted = false;
        RigVmDebug watching = debug;
        if (watching != null) {
            // an evaluation's events are stepped through as one run
            watching.beginFrame();
        }
    }

    @Override
    public boolean isHalted() {
        return halted;
    }

    private void run(int entry, RigContext context) {
        if (entry < 0) {
            return;
        }
        RigVmDebug watching = debug;
        if (watching == null) {
            RigVm.run(program, memory, entry, context);
        } else {
            // while it is watched, what a node says is said with the instruction it was said from
            context.watching = watching;
            try {
                halted = RigVm.runDebug(program, memory, entry, context, watching);
            } finally {
                context.watching = null;
            }
        }
    }

    @Override
    public void construction(RigContext context) {
        run(construction, context);
    }

    @Override
    public void postConstruction(RigContext context) {
        run(postConstruction, context);
    }

    @Override
    public void preForwardsSolve(RigContext context) {
        run(preForwardsSolve, context);
    }

    @Override
    public void forwardsSolve(RigContext context) {
        run(forwardsSolve, context);
    }

    @Override
    public void postForwardsSolve(RigContext context) {
        run(postForwardsSolve, context);
    }

    @Override
    public void backwardsSolve(RigContext context) {
        run(backwardsSolve, context);
    }

    @Override
    public void interaction(RigContext context) {
        run(interaction, context);
    }

    @Override
    public boolean userEvent(String name, RigContext context) {
        int entry = program.entry(name);
        if (entry < 0) {
            return false;
        }
        run(entry, context);
        return true;
    }

    @Override
    public boolean supports(String event) {
        return program.entry(event) >= 0;
    }
}
