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
            @Nullable Class<?> contextClass,
            Symbols symbols) {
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
        this.symbols = symbols;
    }

    /**
     * A value a node of the graph gave, and where it is while the program runs: what whoever watches a run reads
     * to show the value beside the node.
     *
     * @param node        the graph's node; for a node inside a function, the node of the graph that calls it
     * @param function    the function whose body the node is in, by name; empty for the graph itself
     * @param inner       the node within that function's body; the same as {@code node} for the graph itself
     * @param pin         which of the node's outputs
     * @param register    its register, in the lane of its type
     * @param instruction when the register holds it, where neither {@code copy} nor {@code frame} says: after this
     *                    instruction has run, or one of {@link #CONSTANT} and {@link #WHEN_ITS_NODE_RAN}
     * @param copy        the compiling of the node that writes it ({@link #instructionCopy}), or -1: the register
     *                    holds it on a frame in which that compiling ran. A node that only gives values is worked
     *                    out again in each block that reads it, into another register each time, and a function's
     *                    node once for each call; each has a value here, and the one to show is the one that ran.
     * @param frame       for a value that goes through one end of a call (what a function was given, what it gave
     *                    back), the call ({@link #frames}), or -1: the register holds it on a frame in which that
     *                    call ran
     */
    public record Value(
            int node,
            String function,
            int inner,
            String pin,
            RigType<?> type,
            int register,
            int instruction,
            int copy,
            int frame) {

        /** Worked out when the graph was compiled: there whether anything runs or not. */
        public static final int CONSTANT = -1;
        /** A step's: written whenever the step itself runs, by whichever of its instructions. */
        public static final int WHEN_ITS_NODE_RAN = -2;

        public Value(int node, String function, int inner, String pin, RigType<?> type, int register, int instruction) {
            this(node, function, inner, pin, type, register, instruction, -1, -1);
        }
    }

    /**
     * An event of the graph, as the program has it.
     *
     * @param node  the event's node, in the graph itself
     * @param entry the instruction the event starts at
     */
    public record Event(String name, int node, int entry) {}

    /**
     * Where a node that remembers something from one run to the next keeps it.
     *
     * @param function the function whose body the node is in, by name; empty for the graph itself
     * @param inner    the node within that body, as {@link Value#inner}
     * @param frame    for a node inside a function, the call it was compiled for ({@link #frames}); -1 for none
     * @param register the object register it is in, for a node that is not inside a loop; -1 for one that is
     * @param slot     for a node inside a loop, which keeps one a turn, where those are in the memory
     *                 ({@link RigMemory#sliceCount}); -1 for one that is not
     */
    public record State(String function, int inner, int frame, int register, int slot) {}

    /**
     * What the compiler knew about the program beyond what it takes to run it: which node of which graph each
     * instruction is for, and where each node's values and states are. Read by debuggers; nothing that runs a rig
     * looks here.
     */
    public record Symbols(
            String[] instructionFunctions,
            int[] instructionInners,
            int[] instructionFrames,
            int[] instructionCopies,
            boolean[] instructionSteps,
            List<Frame> frames,
            List<Event> events,
            List<Value> values,
            List<State> states) {}

    /**
     * Whether an instruction is one of a step's own: of a node on the execution wire, rather than of a node that
     * only gives a value, worked out where it is read. A step's instructions run together; a value's may have
     * what it reads worked out in among them (the two sides of an If).
     */
    public boolean instructionOfStep(int instruction) {
        return symbols.instructionSteps[instruction];
    }

    /** The graph's events as its nodes: each with its node and where it starts. See {@link #events} for the names. */
    public List<Event> eventNodes() {
        return symbols.events;
    }

    /**
     * One call of a function, as the compiler put it in: the node that calls, and the function's own two ends. A
     * function is compiled into each place that calls it, so the instructions of its body are there once a call,
     * and each lot belongs to its frame.
     *
     * @param function the function whose body the calling node is in, by name; empty for the graph itself
     * @param node     the calling node's id in that graph
     * @param parent   the frame the calling node is itself inside, or -1 for a call made from the graph itself
     * @param calls    the function called, by name
     * @param entry    the function's entry node, by its id in the function's body
     * @param result   the function's return node, the same
     */
    public record Frame(String function, int node, int parent, String calls, int entry, int result) {}

    private final Symbols symbols;

    /** Whether an instruction is the one an event ends on. */
    public boolean isReturn(int instruction) {
        return opcodes[instruction] == RETURN;
    }

    /** The call an instruction was compiled inside, as an index into {@link #frames}; -1 for none. */
    public int instructionFrame(int instruction) {
        return symbols.instructionFrames[instruction];
    }

    /**
     * Which compiling of its node an instruction is of. A node that only gives values is compiled again in each
     * block that reads it, and a function's nodes once for each call of it; the instructions of one compiling run
     * together, and those of two are two runs of the node. A number with no meaning beyond being the same or not.
     */
    public int instructionCopy(int instruction) {
        return symbols.instructionCopies[instruction];
    }

    /** Every call of a function in the program; see {@link Frame}. */
    public List<Frame> frames() {
        return symbols.frames;
    }

    /**
     * The function whose body the node an instruction came from is in, by name; empty for a node of the graph
     * itself and for an instruction that is nobody's.
     */
    public String instructionFunction(int instruction) {
        return symbols.instructionFunctions[instruction];
    }

    /** The node an instruction came from within {@link #instructionFunction its function's} body, or -1. */
    public int instructionInner(int instruction) {
        return symbols.instructionInners[instruction];
    }

    /** Every value a node of the graph gave; see {@link Value}. */
    public List<Value> values() {
        return symbols.values;
    }

    /** Where every node that remembers something keeps it; see {@link State}. */
    public List<State> states() {
        return symbols.states;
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

    /**
     * Whether another program is this one instruction for instruction, each for the same node: two compilings of
     * one graph are. What is said of one of them in terms of nodes (which ran, where it stopped) is then true of
     * the graph the other was compiled from.
     */
    public boolean sameStepsAs(RigProgram other) {
        if (other == this) {
            return true;
        }
        if (other.opcodes.length != opcodes.length) {
            return false;
        }
        for (int pc = 0; pc < opcodes.length; pc++) {
            if (opcodes[pc] != other.opcodes[pc]
                    || instructionNode(pc) != other.instructionNode(pc)
                    || instructionInner(pc) != other.instructionInner(pc)
                    || !instructionFunction(pc).equals(other.instructionFunction(pc))) {
                return false;
            }
        }
        return true;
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
