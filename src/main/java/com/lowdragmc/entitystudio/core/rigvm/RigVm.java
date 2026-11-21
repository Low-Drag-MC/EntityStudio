package com.lowdragmc.entitystudio.core.rigvm;

/**
 * Runs a {@link RigProgram}'s instructions over an instance's {@link RigMemory}.
 *
 * <p>Two loops. {@link #run} is the one the game runs: nothing in it but the instructions. {@link #runDebug} is for
 * a rig somebody is looking at: it counts and times each instruction and can stop at one.
 *
 * <p>What a node throws comes out as a {@link RigVmException} that says which node. Knowing that costs a run
 * nothing: the loop is inside one {@code try}, and where it had got to is a local the handler reads.
 *
 * @implNote Unreal's {@code URigVM::ExecuteVM}. Its loop has the profiling and halting checks behind flags in the
 *     one loop; here they are in a loop of their own, so the game's has none.
 */
public final class RigVm {

    private RigVm() {}

    /**
     * Runs from an instruction to the return that ends its event.
     *
     * @param entry   where to start: {@link RigProgram#entry}
     * @param context what the program runs in ({@link RigProgram#contextClass})
     * @throws RigVmException when a node throws, or a loop goes round more than the program allows
     */
    public static void run(RigProgram program, RigMemory memory, int entry, Object context) {
        memory.backJumpsLeft = program.backJumpLimit();
        memory.run++;
        execute(program, memory, entry, context);
    }

    private static void execute(RigProgram program, RigMemory m, int entry, Object context) {
        final byte[] opcodes = program.opcodes;
        final RigOp[] ops = program.ops;
        final int[][] args = program.args;
        final float[] f = m.f;
        final int[] i = m.i;
        int pc = entry;
        try {
            for (; ; ) {
                final int[] a = args[pc];
                switch (opcodes[pc]) {
                    case RigProgram.CALL -> {
                        ops[pc].run(m, a, context);
                        pc++;
                    }
                    case RigProgram.COPY_F -> {
                        f[a[0]] = f[a[1]];
                        pc++;
                    }
                    case RigProgram.COPY_I -> {
                        i[a[0]] = i[a[1]];
                        pc++;
                    }
                    case RigProgram.JUMP -> pc = a[0];
                    case RigProgram.JUMP_BACK -> {
                        if (--m.backJumpsLeft < 0) {
                            throw tooManyTurns(program, pc);
                        }
                        pc = a[0];
                    }
                    case RigProgram.JUMP_IF_ZERO -> pc = i[a[0]] == 0 ? a[1] : pc + 1;
                    case RigProgram.JUMP_IF_NOT_ZERO -> pc = i[a[0]] != 0 ? a[1] : pc + 1;
                    case RigProgram.JUMP_IF_GE -> pc = i[a[0]] >= i[a[1]] ? a[2] : pc + 1;
                    case RigProgram.JUMP_IF_NOT -> pc = i[a[0]] != a[1] ? a[2] : pc + 1;
                    case RigProgram.INT_SET -> {
                        i[a[0]] = a[1];
                        pc++;
                    }
                    case RigProgram.INT_INC -> {
                        i[a[0]]++;
                        pc++;
                    }
                    case RigProgram.INVOKE -> {
                        execute(program, m, a[0], context);
                        pc++;
                    }
                    case RigProgram.RETURN -> {
                        return;
                    }
                    default -> throw new RigVmException(program, pc, "no such instruction as " + opcodes[pc], null);
                }
            }
        } catch (RigVmException stopped) {
            // said already, here or in an event this one ran
            throw stopped;
        } catch (RuntimeException | StackOverflowError thrown) {
            // a node that calls itself without end is a broken node like any other, and the rig's to stop for
            throw new RigVmException(program, pc, thrown.toString(), thrown);
        }
    }

    private static RigVmException tooManyTurns(RigProgram program, int pc) {
        return new RigVmException(
                program,
                pc,
                "the loops of this run went round more than " + program.backJumpLimit()
                        + " times between them and it was stopped",
                null);
    }

    /**
     * The same run with someone watching: each instruction's visits and time are added to {@code debug}, and the run
     * stops after the instruction {@code debug} asks it to stop after.
     *
     * @return whether the run stopped there rather than reaching its end
     */
    public static boolean runDebug(RigProgram program, RigMemory memory, int entry, Object context, RigVmDebug debug) {
        memory.backJumpsLeft = program.backJumpLimit();
        memory.run++;
        debug.halted = false;
        debug.haltedAfter = -1;
        debug.next = -1;
        return executeDebug(program, memory, entry, context, debug);
    }

    /** Stops a watched run, having just run {@code ran} with {@code next} to run after it. */
    private static boolean halt(RigVmDebug debug, int ran, int next) {
        debug.halted = true;
        debug.haltedAfter = ran;
        debug.next = next;
        return true;
    }

    private static boolean executeDebug(RigProgram program, RigMemory m, int entry, Object context, RigVmDebug debug) {
        final byte[] opcodes = program.opcodes;
        final RigOp[] ops = program.ops;
        final int[][] args = program.args;
        final float[] f = m.f;
        final int[] i = m.i;
        int pc = entry;
        try {
            for (; ; ) {
                final boolean[] before = debug.haltBefore;
                if (before != null && before[pc]) {
                    // a stop where something begins: what begins here has not run
                    return halt(debug, debug.last, pc);
                }
                // the instruction this turn runs: a stop is after it, once it has run
                final int ran = pc;
                debug.executed++;
                debug.visits[pc]++;
                debug.last = pc;
                final int[] a = args[pc];
                switch (opcodes[pc]) {
                    case RigProgram.CALL -> {
                        debug.at = pc;
                        long started = System.nanoTime();
                        ops[pc].run(m, a, context);
                        debug.nanos[pc] += System.nanoTime() - started;
                        pc++;
                    }
                    case RigProgram.COPY_F -> {
                        f[a[0]] = f[a[1]];
                        pc++;
                    }
                    case RigProgram.COPY_I -> {
                        i[a[0]] = i[a[1]];
                        pc++;
                    }
                    case RigProgram.JUMP -> pc = a[0];
                    case RigProgram.JUMP_BACK -> {
                        if (--m.backJumpsLeft < 0) {
                            throw tooManyTurns(program, pc);
                        }
                        pc = a[0];
                    }
                    case RigProgram.JUMP_IF_ZERO -> pc = i[a[0]] == 0 ? a[1] : pc + 1;
                    case RigProgram.JUMP_IF_NOT_ZERO -> pc = i[a[0]] != 0 ? a[1] : pc + 1;
                    case RigProgram.JUMP_IF_GE -> pc = i[a[0]] >= i[a[1]] ? a[2] : pc + 1;
                    case RigProgram.JUMP_IF_NOT -> pc = i[a[0]] != a[1] ? a[2] : pc + 1;
                    case RigProgram.INT_SET -> {
                        i[a[0]] = a[1];
                        pc++;
                    }
                    case RigProgram.INT_INC -> {
                        i[a[0]]++;
                        pc++;
                    }
                    case RigProgram.INVOKE -> {
                        if (executeDebug(program, m, a[0], context, debug)) {
                            return true;
                        }
                        pc++;
                    }
                    case RigProgram.RETURN -> {
                        // a stop after an event's last instruction: nothing of this event is left to run, and
                        // the events after it are not run
                        return debug.stopsAfter(ran, -1) && halt(debug, ran, -1);
                    }
                    default -> throw new RigVmException(program, pc, "no such instruction as " + opcodes[pc], null);
                }
                if (debug.stopsAfter(ran, pc)) {
                    return halt(debug, ran, pc);
                }
            }
        } catch (RigVmException stopped) {
            throw stopped;
        } catch (RuntimeException | StackOverflowError thrown) {
            // a node that calls itself without end is a broken node like any other, and the rig's to stop for
            throw new RigVmException(program, pc, thrown.toString(), thrown);
        }
    }
}
