package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Arrays;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * One instance's values: what a program's instructions read and write. Three arrays, one a lane ({@link RigType.Lane}),
 * indexed by the registers the compiler handed out. A program is shared by every instance running it; this is what
 * each has of its own.
 *
 * <p>The object lane's values are made once, when the memory is ({@link RigProgram#newMemory}), and written into
 * from then on. A node is handed them to read or to write its answer into and keeps none of them, so nothing aliases
 * and a run allocates nothing.
 *
 * @implNote Unreal's work memory in an {@code FRigVMExtendedExecuteContext}. Constants live here too rather than in
 *     a memory of their own shared between instances: they are a few numbers, and one kind of register keeps the
 *     generated calls to one shape.
 */
public final class RigMemory {

    /** How many number outputs one node can have through {@link FloatRef}s and the like. */
    public static final int REFS = 8;

    /**
     * How many turns of the loops around it one node can remember something for. A state is kept for every turn
     * reached, so this is what stops a loop gone wrong from filling memory with them.
     */
    public static final int MAX_SLICES = 1 << 16;

    public final float[] f;
    public final int[] i;
    public final Object[] o;

    /** Where a node with several numbers to give writes them, before they are put in their registers. */
    public final FloatRef[] fr = new FloatRef[REFS];

    public final IntRef[] ir = new IntRef[REFS];
    public final BoolRef[] br = new BoolRef[REFS];

    /** The same for values that are neither numbers nor a register's own: text, keys. */
    @SuppressWarnings("rawtypes")
    public final ValueRef[] vr = new ValueRef[REFS];

    /**
     * What stateful nodes inside loops remember: for each such node, one state a turn of the loops it is in.
     * Grown as turns are first reached.
     */
    private final Object[][] slices;

    /** How many more times this run may jump backwards before it is stopped: see {@link RigProgram#backJumpLimit}. */
    int backJumpsLeft;

    /**
     * Which run this is: another number each time an event is run from outside, the same through whatever events
     * that one runs in turn. A node that is worked out once a run knows by it whether it has been.
     */
    int run;

    RigMemory(float[] f, int[] i, Object[] o, int sliceSlots) {
        this.f = f;
        this.i = i;
        this.o = o;
        this.slices = new Object[sliceSlots][];
        for (int k = 0; k < REFS; k++) {
            fr[k] = new FloatRef();
            ir[k] = new IntRef();
            br[k] = new BoolRef();
            vr[k] = new ValueRef<>();
        }
    }

    /**
     * What a register of a type holds now, for a debugger to show: a number boxed, a flag, an enum's constant, or
     * the register's own object, which is not to be changed or kept (it is what the next run writes over).
     */
    @Nullable
    public Object read(RigType<?> type, int register) {
        switch (type.lane()) {
            case FLOAT -> {
                return register >= 0 && register < f.length ? f[register] : null;
            }
            case INT -> {
                if (register < 0 || register >= i.length) {
                    return null;
                }
                int raw = i[register];
                if (type == RigType.BOOL) {
                    return raw != 0;
                }
                if (type.isEnum()) {
                    Object[] constants = type.constants();
                    return raw >= 0 && raw < constants.length ? constants[raw] : null;
                }
                return raw;
            }
            default -> {
                return register >= 0 && register < o.length ? o[register] : null;
            }
        }
    }

    /**
     * The state of the stateful node in {@code slot} for one turn of the loops around it, made the first time that
     * turn is reached.
     *
     * @param index which turn, counted across every loop around the node
     */
    public Object slice(int slot, int index, Supplier<?> factory) {
        if (index < 0 || index >= MAX_SLICES) {
            throw new IllegalStateException("a node that remembers something for each turn of a loop ran in more than "
                    + MAX_SLICES + " turns");
        }
        Object[] states = slices[slot];
        if (states == null || index >= states.length) {
            int length = Math.max(index + 1, states == null ? 4 : states.length * 2);
            states = states == null ? new Object[length] : Arrays.copyOf(states, length);
            slices[slot] = states;
        }
        Object state = states[index];
        if (state == null) {
            state = factory.get();
            states[index] = state;
        }
        return state;
    }

    /**
     * How many turns the stateful node in {@code slot} has room for so far, for a debugger to look through with
     * {@link #sliceAt}: at least as many as it has been run in.
     */
    public int sliceCount(int slot) {
        Object[] states = slot >= 0 && slot < slices.length ? slices[slot] : null;
        return states == null ? 0 : states.length;
    }

    /** The state of the node in {@code slot} for one turn, or null for a turn it has not been run in. */
    @Nullable
    public Object sliceAt(int slot, int index) {
        Object[] states = slot >= 0 && slot < slices.length ? slices[slot] : null;
        return states == null || index < 0 || index >= states.length ? null : states[index];
    }
}
