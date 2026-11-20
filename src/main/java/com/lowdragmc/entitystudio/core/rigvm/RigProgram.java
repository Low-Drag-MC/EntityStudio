package com.lowdragmc.entitystudio.core.rigvm;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A compiled graph: a flat list of instructions, where each event starts in it, and what an instance's memory starts
 * out as. Immutable, and shared by every instance that runs it; what an instance has of its own is a
 * {@link RigMemory}.
 *
 * <p>An instruction is an opcode, the registers it works on, and for a call the {@link RigOp} to run. There is no
 * graph left in it: no node objects, no names looked up, no order worked out while it runs.
 *
 * @implNote Unreal's {@code URigVM}: byte code, a function table and literal memory, shared by the instances of a
 *     rig class.
 */
public final class RigProgram {

    /** Runs {@link #ops} at this instruction on {@link #args}. */
    public static final byte CALL = 0;
    /** {@code f[a0] = f[a1]} */
    public static final byte COPY_F = 1;
    /** {@code i[a0] = i[a1]} */
    public static final byte COPY_I = 2;
    /** Goes to instruction {@code a0}, which is further on. */
    public static final byte JUMP = 3;
    /** Goes back to instruction {@code a0}; counted against {@link #backJumpLimit}. */
    public static final byte JUMP_BACK = 4;
    /** Goes to {@code a1} when {@code i[a0]} is zero. */
    public static final byte JUMP_IF_ZERO = 5;
    /** Goes to {@code a1} when {@code i[a0]} is not zero. */
    public static final byte JUMP_IF_NOT_ZERO = 6;
    /** Goes to {@code a2} when {@code i[a0] >= i[a1]}. */
    public static final byte JUMP_IF_GE = 7;
    /** Goes to {@code a2} when {@code i[a0]} is not the number {@code a1}. */
    public static final byte JUMP_IF_NOT = 8;
    /** {@code i[a0] = a1}, the number itself. */
    public static final byte INT_SET = 9;
    /** {@code i[a0]++} */
    public static final byte INT_INC = 10;
    /** Runs the instructions from {@code a0} to their return, then goes on: one event run from inside another. */
    public static final byte INVOKE = 11;
    /** Ends the run, or the {@link #INVOKE} it is in. */
    public static final byte RETURN = 12;

    /** How one object register starts out. */
    record ObjectInit(@Nullable RigType<?> type, @Nullable Object value, @Nullable Supplier<?> factory) {

        @SuppressWarnings({"unchecked", "rawtypes"})
        Object make() {
            if (factory != null) {
                return factory.get();
            }
            if (type == null) {
                return null;
            }
            if (type.isImmutable()) {
                return value != null ? value : type.create();
            }
            Object made = type.create();
            if (value != null) {
                ((RigType) type).copy(made, value);
            }
            return made;
        }
    }

    final byte[] opcodes;
    final RigOp[] ops;
    final int[][] args;
    private final Map<String, Integer> entries;
    private final float[] floatImage;
    private final int[] intImage;
    private final ObjectInit[] objectImage;
    private final int sliceSlots;
    private final int[] instructionNodes;
    private final String[] instructionLabels;
    private final int backJumpLimit;

    @Nullable
    private final Class<?> contextClass;

    RigProgram(
            byte[] opcodes,
            RigOp[] ops,
            int[][] args,
            Map<String, Integer> entries,
            float[] floatImage,
            int[] intImage,
            ObjectInit[] objectImage,
            int sliceSlots,
            int[] instructionNodes,
            String[] instructionLabels,
            int backJumpLimit,
            @Nullable Class<?> contextClass) {
        this.opcodes = opcodes;
        this.ops = ops;
        this.args = args;
        this.entries = Map.copyOf(entries);
        this.floatImage = floatImage;
        this.intImage = intImage;
        this.objectImage = objectImage;
        this.sliceSlots = sliceSlots;
        this.instructionNodes = instructionNodes;
        this.instructionLabels = instructionLabels;
        this.backJumpLimit = backJumpLimit;
        this.contextClass = contextClass;
    }

    /** A memory for one instance, with every constant in place and every object made. */
    public RigMemory newMemory() {
        Object[] objects = new Object[objectImage.length];
        for (int k = 0; k < objects.length; k++) {
            objects[k] = objectImage[k].make();
        }
        return new RigMemory(floatImage.clone(), intImage.clone(), objects, sliceSlots);
    }

    /** The instruction an event starts at, or -1 when the program has no such event. */
    public int entry(String event) {
        Integer at = entries.get(event);
        return at == null ? -1 : at;
    }

    /** The events the program has. */
    public java.util.Set<String> events() {
        return entries.keySet();
    }

    public int instructionCount() {
        return opcodes.length;
    }

    /** The graph's node an instruction came from, or -1 for one the compiler added of its own. */
    public int instructionNode(int instruction) {
        return instructionNodes[instruction];
    }

    /** What an instruction is, for a list a person reads: a node's id, or the name of the step. */
    public String instructionLabel(int instruction) {
        return instructionLabels[instruction];
    }

    /**
     * How many times one run may jump backwards, which is to say go round a loop, before it is stopped as a loop
     * that will not end.
     */
    public int backJumpLimit() {
        return backJumpLimit;
    }

    /** What the program has to be run in, or null for one whose nodes ask for nothing. */
    @Nullable
    public Class<?> contextClass() {
        return contextClass;
    }

    public int floatRegisters() {
        return floatImage.length;
    }

    public int intRegisters() {
        return intImage.length;
    }

    public int objectRegisters() {
        return objectImage.length;
    }

    /** The instructions as text, one a line: what a test or a person looks at to see what a graph compiled to. */
    public String dump() {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> entry : new java.util.TreeMap<>(entries).entrySet()) {
            text.append(entry.getKey()).append(" @").append(entry.getValue()).append('\n');
        }
        for (int pc = 0; pc < opcodes.length; pc++) {
            text.append(pc).append(": ").append(instructionLabels[pc]);
            for (int arg : args[pc]) {
                text.append(' ').append(arg);
            }
            text.append('\n');
        }
        return text.toString();
    }

    static List<String> opcodeNames() {
        return List.of(
                "call",
                "copy_f",
                "copy_i",
                "jump",
                "jump_back",
                "jump_if_zero",
                "jump_if_not_zero",
                "jump_if_ge",
                "jump_if_not",
                "int_set",
                "int_inc",
                "invoke",
                "return");
    }
}
