package com.lowdragmc.entitystudio.core.rigvm;

import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a {@link RigGraph} into a {@link RigProgram}.
 *
 * <p>What it decides, once, so that running decides nothing:
 *
 * <ul>
 *   <li><b>Order.</b> A node that is a step runs where the execution wire puts it. A node that only works a value
 *       out runs just before the first node of a block that reads it, once for each run of that block: a block being
 *       an event's body, one side of a branch, one turn of a loop, or one side of a lazy choice. Blocks do not share
 *       such a value, so one read both outside a loop and inside it is worked out in both places. The one kind of
 *       value that is not left to each block is one that would be another each time it was worked out
 *       ({@link RigUnit#varying}: it counts, eases, draws a random number): every block that reads it checks
 *       whether it has been worked out in this run, or in this turn of the loop it is in, and they share the
 *       answer.</li>
 *   <li><b>Registers.</b> Every output gets a register of its type's lane, and a wire is both ends naming the same
 *       register: handing a value on costs nothing. A value typed on a pin is a register that starts with it.</li>
 *   <li><b>Constants.</b> A node that depends on nothing but its inputs, given nothing but constants, is run here and
 *       its answer becomes a constant too.</li>
 *   <li><b>Functions.</b> A call is replaced by the function's nodes, so each call has its own registers and its own
 *       remembered state, and calling costs nothing. A function that reaches itself is refused.</li>
 *   <li><b>State.</b> A node that remembers something has one state where it stands; inside loops, one for each
 *       turn.</li>
 * </ul>
 *
 * <p>Everything wrong with a graph is said with the node it is about ({@link Message}); a graph with an error has
 * no program.
 *
 * @implNote Unreal's {@code URigVMCompiler}, without its AST in between: a graph is walked along its execution wires
 *     and its instructions written as it goes. Two things differ on purpose. Unreal works a value read in several
 *     blocks out once and remembers it per run; here each block works it out for itself, which needs no remembering
 *     while running, and only a node that says it varies is remembered Unreal's way. And Unreal folds no constants.
 */
public final class RigCompiler {

    /**
     * One thing said about a graph.
     *
     * @param node     the graph's node it is about, or -1: for something wrong inside a function, the node that
     *                 calls it (the outermost call, when functions call functions)
     * @param function the function whose body the thing is in, by name; empty for the graph itself
     * @param inner    the node it is about within that function's body; the same as {@code node} for the graph
     *                 itself
     */
    public record Message(boolean error, int node, String text, String function, int inner) {

        public Message(boolean error, int node, String text) {
            this(error, node, text, "", node);
        }

        @Override
        public String toString() {
            return (error ? "error" : "warning") + (node >= 0 ? " at node " + node : "") + ": " + text;
        }
    }

    /** What compiling came to. */
    public record Result(@Nullable RigProgram program, List<Message> messages) {

        public boolean ok() {
            return program != null;
        }

        public List<Message> errors() {
            return messages.stream().filter(Message::error).toList();
        }
    }

    /**
     * What a graph is compiled for.
     *
     * @param variables     the variables its nodes may get and set; null for none
     * @param contextClass  what its program will be run in; null for nothing, in which case no node may ask for
     *                      anything and there are no variables
     * @param backJumpLimit how many turns all the loops of one run may take together before it is stopped
     */
    public record Settings(
            @Nullable RigVmHost.VariableLayout variables, @Nullable Class<?> contextClass, int backJumpLimit) {

        public static final int DEFAULT_BACK_JUMP_LIMIT = 100_000;

        public static final Settings NONE = new Settings(null, null, DEFAULT_BACK_JUMP_LIMIT);
    }

    public static Result compile(RigGraph graph, Settings settings) {
        com.lowdragmc.entitystudio.core.rigvm.units.RigCoreUnits.ensureRegistered();
        RigCompiler compiler = new RigCompiler(graph, settings);
        RigProgram program = null;
        try {
            program = compiler.run();
        } catch (Stop stop) {
            // said already
        } catch (RuntimeException | StackOverflowError | LinkageError broken) {
            // A graph comes out of a file or an editor and may be anything. Whatever it is, compiling it says
            // something about it and hands nothing back; it does not take down whoever asked.
            Inst at = compiler.current;
            String text = "the graph could not be compiled: " + broken;
            compiler.messages.add(
                    at == null
                            ? new Message(true, -1, text)
                            : new Message(true, at.origin, text, at.function, at.inner));
        }
        boolean failed = compiler.messages.stream().anyMatch(Message::error);
        return new Result(failed ? null : program, List.copyOf(compiler.messages));
    }

    /** Thrown to leave a node that cannot be compiled; its message is already in the list. */
    private static final class Stop extends RuntimeException {
        Stop() {
            super(null, null, false, false);
        }
    }

    // ------------------------------------------------------------------------------------------ the flat graph

    /** A node as it is compiled: the graph's own, or one of a function's for one call of it. */
    private static final class Inst {
        final int id;
        /** The graph's node this came from, for messages: the call's, for a node inside a function. */
        final int origin;

        /** The function whose body this is a node of, by name; empty for a node of the graph itself. */
        String function = "";

        /** The node this is within that function's body; the graph's own node for one of the graph itself. */
        int inner;

        /** The call this is a node of, among {@link RigCompiler#frames}; -1 for a node of the graph itself. */
        int frame = -1;

        /** For a step, which compiling its instructions are of ({@link RigCompiler#copy}); -1 before it is one. */
        int compiled = -1;

        final String kind;
        final String ref;
        final List<String> types;
        final int count;
        final Map<String, String> values;
        /** For the entry and the return of an inlined function: its parameters, which they pass through. */
        @Nullable
        List<RigGraph.Parameter> passes;

        /** For the entry of an inlined call: the return of the same call, where the call's own next step hangs. */
        int returns = -1;

        /** Whether this is the return of an inlined call: where a path through the function's body ends. */
        boolean isReturn;

        Inst(int id, int origin, String kind, String ref, List<String> types, int count, Map<String, String> values) {
            this.id = id;
            this.origin = origin;
            this.inner = origin;
            this.kind = kind;
            this.ref = ref;
            this.types = types;
            this.count = count;
            this.values = values;
        }
    }

    private record PinKey(int inst, String pin) {}

    /**
     * A node's state inside a loop. The loop is part of it: a node worked out once a turn may be read in several
     * loops, each numbers its turns from nothing, and what the node remembers of one loop's turns is not what it
     * remembers of another's.
     */
    private record SliceKey(int inst, String pin, Loop loop) {}

    /** A node worked out once a run, and the loop it is read in: inside a loop it is another node, once a turn. */
    private record OnceKey(int inst, @Nullable Loop loop) {}

    /**
     * What every place that reads such a node shares: the registers its answer is in, and those that say which run
     * (or, in a loop, which turn) it was last worked out in.
     */
    private record Once(Map<String, Reg> regs, int stamp, int turn) {}

    private static final String PASS = "pass";

    // ---------------------------------------------------------------------------------------------- registers

    private static final class Reg {
        final RigType<?> type;
        final int index;
        boolean constant;

        Reg(RigType<?> type, int index, boolean constant) {
            this.type = type;
            this.index = index;
            this.constant = constant;
        }
    }

    /** One block: what has been worked out in it so far. */
    private static final class Scope {
        final Map<Integer, Map<String, Reg>> pure = new HashMap<>();

        @Nullable
        final Loop loop;

        Scope(@Nullable Loop loop) {
            this.loop = loop;
        }
    }

    /** A loop being compiled: where its turns are counted, and the jumps out of it still to be aimed. */
    private static final class Loop {
        /**
         * The register that says which turn this is among all the turns of this loop and the loops around it: what a
         * node that remembers something for each turn finds its memory by. See {@link RigCompiler#loop}.
         */
        final int sliceReg;
        /** For the outermost loop: a number that is another each time that loop starts. */
        final int startsReg;

        final List<Integer> breaks = new ArrayList<>();
        final List<Integer> continues = new ArrayList<>();

        Loop(int sliceReg, int startsReg) {
            this.sliceReg = sliceReg;
            this.startsReg = startsReg;
        }
    }

    private final RigGraph graph;
    private final Settings settings;
    private final List<Message> messages = new ArrayList<>();

    private final Map<Integer, Inst> insts = new LinkedHashMap<>();
    private final Map<PinKey, PinKey> dataSource = new HashMap<>();
    private final Map<PinKey, Integer> execTarget = new HashMap<>();
    private int nextInst;

    private final List<Byte> opcodes = new ArrayList<>();
    private final List<RigOp> ops = new ArrayList<>();
    private final List<int[]> args = new ArrayList<>();
    private final List<Integer> instructionNodes = new ArrayList<>();
    private final List<String> instructionFunctions = new ArrayList<>();
    private final List<Integer> instructionInners = new ArrayList<>();
    private final List<String> instructionLabels = new ArrayList<>();
    private final Map<String, Integer> entries = new LinkedHashMap<>();
    private final List<int[]> invokes = new ArrayList<>();
    private final List<String> invokeNames = new ArrayList<>();
    /** For each invoke: the event it is in, and the node it is. */
    private final List<String> invokeFrom = new ArrayList<>();

    private final List<Integer> invokeOrigins = new ArrayList<>();
    private String currentEvent = "";

    private float[] floatImage = new float[16];
    private int floatCount;
    private int[] intImage = new int[16];
    private int intCount;
    private final List<RigProgram.ObjectInit> objectImage = new ArrayList<>();
    private final Map<String, Reg> constants = new HashMap<>();
    private int sliceSlots;

    private final Map<Integer, Map<String, Reg>> stepOutputs = new HashMap<>();
    private final Map<Integer, Map<String, Reg>> folded = new HashMap<>();
    private final Map<PinKey, Reg> states = new HashMap<>();
    private final Map<SliceKey, Integer> sliceSlotOf = new HashMap<>();
    private final Map<OnceKey, Once> onces = new HashMap<>();
    private final Set<Integer> evaluating = new HashSet<>();
    private final Set<Integer> onPath = new HashSet<>();
    private final Set<Integer> reached = new HashSet<>();
    private final Map<String, RigOp> copyOps = new HashMap<>();
    /** The node being compiled: whose the instructions written now are. */
    @Nullable
    private Inst current;

    /**
     * Which compiling of a node the instructions written now are of. A node that only gives values is compiled
     * again in each block that reads it, and a function's nodes once for each call of it: whoever counts how often
     * a node ran counts each of those apart.
     */
    private int copy;

    private int nextCopy = 1;
    private final List<Integer> instructionCopies = new ArrayList<>();
    private final List<Boolean> instructionSteps = new ArrayList<>();
    private final List<RigProgram.Event> events = new ArrayList<>();

    /** For whoever watches the program run: each value a node gave, and the register it is in. */
    private final List<RigProgram.Value> values = new ArrayList<>();

    /** For whoever watches the program run: where each node that remembers something keeps it. */
    private final List<RigProgram.State> stateSymbols = new ArrayList<>();

    /** Every call of a function put in, for whoever watches the program run: see {@link RigProgram.Frame}. */
    private final List<RigProgram.Frame> frames = new ArrayList<>();

    private final List<Integer> instructionFrames = new ArrayList<>();

    private record Noted(int inst, String pin, int register) {}

    private final Set<Noted> passedNoted = new HashSet<>();

    private RigCompiler(RigGraph graph, Settings settings) {
        this.graph = graph;
        this.settings = settings;
    }

    private Stop error(int origin, String text) {
        messages.add(new Message(true, origin, text));
        return new Stop();
    }

    private void warn(int origin, String text) {
        messages.add(new Message(false, origin, text));
    }

    /** About a node as it is compiled: said of the node it is in its own graph, a function's body included. */
    private Stop error(Inst inst, String text) {
        messages.add(new Message(true, inst.origin, text, inst.function, inst.inner));
        return new Stop();
    }

    private void warn(Inst inst, String text) {
        messages.add(new Message(false, inst.origin, text, inst.function, inst.inner));
    }

    private RigProgram run() {
        flatten(graph, -1, new ArrayDeque<>(), -1);
        checkPins();
        for (Inst inst : List.copyOf(insts.values())) {
            if (!inst.kind.equals(RigNodeKinds.EVENT)) {
                continue;
            }
            if (inst.ref.isEmpty()) {
                error(inst, "an event needs a name");
                continue;
            }
            if (entries.containsKey(inst.ref)) {
                error(inst, "there are two events called " + inst.ref);
                continue;
            }
            entries.put(inst.ref, opcodes.size());
            events.add(new RigProgram.Event(inst.ref, inst.origin, opcodes.size()));
            currentEvent = inst.ref;
            try {
                reached.add(inst.id);
                chain(next(inst, RigNodeKinds.THEN), new Scope(null));
            } catch (Stop stop) {
                // said already; the other events are still looked at, for whatever else is wrong with them
            }
            emit(RigProgram.RETURN, null, new int[0], inst, "return");
        }
        for (int k = 0; k < invokes.size(); k++) {
            Integer at = entries.get(invokeNames.get(k));
            if (at != null) {
                invokes.get(k)[0] = at;
            }
            // An event run from inside itself, straight or by way of others, would never come back. Refused here,
            // whatever branch the running of it is behind: nothing while it runs keeps count of how deep it is.
            if (runsEvent(invokeNames.get(k), invokeFrom.get(k), new HashSet<>())) {
                error(
                        invokeOrigins.get(k),
                        "the event " + invokeNames.get(k) + " would be run from inside itself, and never end");
            }
        }
        for (Inst inst : insts.values()) {
            if (!reached.contains(inst.id) && isStep(inst)) {
                warn(inst, "this node is on no event's execution wire, and never runs");
            }
        }
        int size = opcodes.size();
        byte[] code = new byte[size];
        int[] nodes = new int[size];
        boolean[] steps = new boolean[size];
        for (int k = 0; k < size; k++) {
            code[k] = opcodes.get(k);
            nodes[k] = instructionNodes.get(k);
            steps[k] = instructionSteps.get(k);
        }
        return new RigProgram(
                code,
                ops.toArray(RigOp[]::new),
                args.toArray(int[][]::new),
                entries,
                Arrays.copyOf(floatImage, floatCount),
                Arrays.copyOf(intImage, intCount),
                objectImage.toArray(RigProgram.ObjectInit[]::new),
                sliceSlots,
                nodes,
                instructionLabels.toArray(String[]::new),
                settings.backJumpLimit(),
                settings.contextClass(),
                new RigProgram.Symbols(
                        instructionFunctions.toArray(String[]::new),
                        instructionInners.stream().mapToInt(Integer::intValue).toArray(),
                        instructionFrames.stream().mapToInt(Integer::intValue).toArray(),
                        instructionCopies.stream().mapToInt(Integer::intValue).toArray(),
                        steps,
                        List.copyOf(frames),
                        List.copyOf(events),
                        List.copyOf(values),
                        List.copyOf(stateSymbols)));
    }

    /**
     * Says so for each wire, and each value typed, that goes to a pin its node has not got. Left unsaid, the node
     * would run with that pin's default and nothing would tell why: a pin's name misspelt, or a node whose pins
     * have been renamed since the graph was made.
     */
    private void checkPins() {
        Map<Integer, Set<String>> known = new HashMap<>();
        for (PinKey to : dataSource.keySet()) {
            Inst inst = insts.get(to.inst());
            if (inst == null) {
                continue;
            }
            Set<String> pins = known.computeIfAbsent(inst.id, id -> inputPins(inst));
            if (pins != null && !pins.contains(to.pin())) {
                error(inst, "a wire goes to the pin " + to.pin() + ", which this node has not got");
            }
        }
        for (Inst inst : insts.values()) {
            if (inst.values.isEmpty()) {
                continue;
            }
            Set<String> pins = known.computeIfAbsent(inst.id, id -> inputPins(inst));
            if (pins == null) {
                continue;
            }
            for (String pin : inst.values.keySet()) {
                if (!pins.contains(pin)) {
                    error(inst, "a value is typed on the pin " + pin + ", which this node has not got");
                }
            }
        }
    }

    /** The pins of a node a value can be wired to or typed on; null for a node whose pins cannot be told here. */
    @Nullable
    private Set<String> inputPins(Inst inst) {
        Set<String> pins = new HashSet<>();
        switch (inst.kind) {
            case RigNodeKinds.UNIT -> {
                RigUnitInfo unit = unitOrNull(inst);
                if (unit == null) {
                    // no such node: said where it is compiled
                    return null;
                }
                for (RigUnitInfo.Pin pin : unit.pins()) {
                    if (pin.isInput()) {
                        pins.add(pin.name());
                    }
                }
            }
            case PASS -> {
                if (inst.passes != null) {
                    for (RigGraph.Parameter parameter : inst.passes) {
                        pins.add(parameter.name());
                    }
                }
            }
            case RigNodeKinds.BRANCH -> pins.add(RigNodeKinds.CONDITION);
            case RigNodeKinds.FOR_LOOP -> pins.add(RigNodeKinds.COUNT);
            case RigNodeKinds.FOR_EACH -> pins.add(RigNodeKinds.ARRAY);
            case RigNodeKinds.IF -> {
                pins.add(RigNodeKinds.CONDITION);
                pins.add(RigNodeKinds.TRUE);
                pins.add(RigNodeKinds.FALSE);
            }
            case RigNodeKinds.SELECT -> {
                pins.add(RigNodeKinds.INDEX);
                for (int k = 0; k < inst.count; k++) {
                    pins.add(Integer.toString(k));
                }
            }
            case RigNodeKinds.SWITCH -> pins.add(RigNodeKinds.INDEX);
            case RigNodeKinds.TIMER -> {
                pins.add(RigNodeKinds.RESET);
                pins.add(RigNodeKinds.SPEED);
                pins.add(RigNodeKinds.DURATION);
                pins.add(RigNodeKinds.REPEATS);
            }
            case RigNodeKinds.RUN_ONCE -> {}
            case RigNodeKinds.SET_VARIABLE -> pins.add(RigNodeKinds.VALUE);
            case RigNodeKinds.MAKE_ARRAY -> {
                for (int k = 0; k < inst.count; k++) {
                    pins.add(Integer.toString(k));
                }
            }
            case RigNodeKinds.EVENT,
                    RigNodeKinds.SEQUENCE,
                    RigNodeKinds.BREAK,
                    RigNodeKinds.CONTINUE,
                    RigNodeKinds.GET_VARIABLE,
                    RigNodeKinds.INVOKE -> {}
            default -> {
                return null;
            }
        }
        return pins;
    }

    /** Whether running the event {@code from} runs the event {@code target}, itself or through others it runs. */
    private boolean runsEvent(String from, String target, Set<String> seen) {
        if (from.equals(target)) {
            return true;
        }
        if (!seen.add(from)) {
            return false;
        }
        for (int k = 0; k < invokes.size(); k++) {
            if (invokeFrom.get(k).equals(from) && runsEvent(invokeNames.get(k), target, seen)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------- functions put where called

    /**
     * Copies a graph's nodes and wires into the flat graph, each call replaced by the called function's own.
     *
     * @param origin the node of the top graph all of this is on behalf of, or -1 for the top graph itself
     * @return the ids the graph's nodes got, and for a call the entry and return that stand in for it
     */
    private Map<Integer, int[]> flatten(RigGraph g, int origin, Deque<String> calling, int frame) {
        // for each node of g: {its instance}, or for a call {entry instance, return instance}
        Map<Integer, int[]> placed = new HashMap<>();
        for (RigGraph.Node node : g.nodes()) {
            int from = origin >= 0 ? origin : node.id();
            if (!node.kind().equals(RigNodeKinds.CALL)) {
                String kind = node.kind();
                Inst inst = new Inst(nextInst++, from, kind, node.ref(), node.types(), node.count(), node.values());
                if (!calling.isEmpty()) {
                    // of the innermost function being put in: that is the graph the node is drawn in
                    inst.function = calling.peek();
                }
                inst.inner = node.id();
                inst.frame = frame;
                insts.put(inst.id, inst);
                placed.put(node.id(), new int[] {inst.id});
                continue;
            }
            RigGraph.Function function = graph.functions().get(node.ref());
            if (function == null) {
                error(from, "there is no function called " + node.ref());
                continue;
            }
            if (calling.contains(function.name())) {
                error(from, "the function " + function.name() + " reaches itself, which a function may not");
                continue;
            }
            // the call's frame: named before the body is put in, whose nodes are told which call they are of
            int called = frames.size();
            String drawnIn = calling.isEmpty() ? "" : calling.peek();
            frames.add(new RigProgram.Frame(drawnIn, node.id(), frame, function.name(), -1, -1));
            calling.push(function.name());
            Map<Integer, int[]> inside = flatten(function.body(), from, calling, called);
            calling.pop();
            int entry = -1;
            int result = -1;
            for (RigGraph.Node bodyNode : function.body().nodes()) {
                int[] at = inside.get(bodyNode.id());
                if (at == null) {
                    continue;
                }
                if (bodyNode.kind().equals(RigNodeKinds.FUNCTION_ENTRY)) {
                    entry = at[0];
                } else if (bodyNode.kind().equals(RigNodeKinds.FUNCTION_RETURN)) {
                    result = at[0];
                }
            }
            if (entry >= 0 && result >= 0) {
                frames.set(
                        called,
                        new RigProgram.Frame(
                                drawnIn,
                                node.id(),
                                frame,
                                function.name(),
                                insts.get(entry).inner,
                                insts.get(result).inner));
            }
            if (entry < 0 || result < 0) {
                error(from, "the function " + function.name() + " needs one entry and one return");
                continue;
            }
            // the entry stands for the call's inputs and the return for its outputs: each passes its pins through.
            // What is typed on the call's pins is the entry's; what is typed on the return's own pins stays there.
            Inst entryInst = pass(entry, function.inputs(), node.values());
            Inst returnInst = pass(result, function.outputs(), insts.get(result).values);
            entryInst.returns = returnInst.id;
            returnInst.isReturn = true;
            if (function.pure() && hasStep(inside)) {
                error(from, "the function " + function.name() + " is pure and has a node that is a step");
            }
            placed.put(node.id(), new int[] {entryInst.id, result});
        }
        for (RigGraph.Link link : g.links()) {
            int[] from = placed.get(link.fromNode());
            int[] to = placed.get(link.toNode());
            if (from == null || to == null) {
                continue;
            }
            // out of a call is out of its return; into a call is into its entry
            int source = from[from.length - 1];
            int target = to[0];
            boolean execution = isExecutionOutput(insts.get(source), link.fromPin());
            if (execution) {
                Integer before = execTarget.put(new PinKey(source, link.fromPin()), target);
                if (before != null && before != target) {
                    error(insts.get(source), "the execution pin " + link.fromPin() + " goes to two nodes");
                }
            } else {
                PinKey before = dataSource.put(new PinKey(target, link.toPin()), new PinKey(source, link.fromPin()));
                if (before != null) {
                    error(insts.get(target), "the pin " + link.toPin() + " has two wires into it");
                }
            }
        }
        return placed;
    }

    private Inst pass(int id, List<RigGraph.Parameter> parameters, Map<String, String> values) {
        Inst old = insts.get(id);
        Inst inst = new Inst(id, old.origin, PASS, "", List.of(), 0, values);
        inst.function = old.function;
        inst.inner = old.inner;
        inst.frame = old.frame;
        inst.passes = parameters;
        insts.put(id, inst);
        return inst;
    }

    private boolean hasStep(Map<Integer, int[]> placed) {
        for (int[] at : placed.values()) {
            for (int id : at) {
                Inst inst = insts.get(id);
                if (inst != null && !inst.kind.equals(PASS) && isStep(inst)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a pin a wire comes out of is an execution pin rather than a value's. */
    private boolean isExecutionOutput(Inst inst, String pin) {
        return switch (inst.kind) {
            case RigNodeKinds.EVENT, RigNodeKinds.SET_VARIABLE, RigNodeKinds.INVOKE -> pin.equals(RigNodeKinds.THEN);
            case RigNodeKinds.BRANCH ->
                pin.equals(RigNodeKinds.TRUE) || pin.equals(RigNodeKinds.FALSE) || pin.equals(RigNodeKinds.COMPLETED);
            case RigNodeKinds.SEQUENCE -> true;
            case RigNodeKinds.FOR_LOOP, RigNodeKinds.FOR_EACH ->
                pin.equals(RigNodeKinds.BODY) || pin.equals(RigNodeKinds.COMPLETED);
            case RigNodeKinds.SWITCH -> true;
            case RigNodeKinds.RUN_ONCE -> pin.equals(RigNodeKinds.ONCE) || pin.equals(RigNodeKinds.COMPLETED);
            case RigNodeKinds.TIMER ->
                pin.equals(RigNodeKinds.JUST_STARTED)
                        || pin.equals(RigNodeKinds.IS_RUNNING)
                        || pin.equals(RigNodeKinds.JUST_FINISHED)
                        || pin.equals(RigNodeKinds.COMPLETED);
            case RigNodeKinds.UNIT, PASS, RigNodeKinds.FUNCTION_ENTRY, RigNodeKinds.FUNCTION_RETURN ->
                pin.equals(RigNodeKinds.THEN);
            default -> false;
        };
    }

    /** Whether a node runs where the execution wire puts it, rather than when its value is read. */
    private boolean isStep(Inst inst) {
        return switch (inst.kind) {
            case RigNodeKinds.IF, RigNodeKinds.SELECT, RigNodeKinds.GET_VARIABLE, RigNodeKinds.MAKE_ARRAY, PASS ->
                false;
            case RigNodeKinds.UNIT -> {
                RigUnitInfo unit = unitOrNull(inst);
                yield unit != null && !unit.isPure();
            }
            case RigNodeKinds.EVENT -> false;
            default -> true;
        };
    }

    // ------------------------------------------------------------------------------------------------- lookups

    @Nullable
    private Inst next(Inst inst, String pin) {
        Integer target = execTarget.get(new PinKey(inst.id, pin));
        return target == null ? null : insts.get(target);
    }

    @Nullable
    private RigUnitInfo unitOrNull(Inst inst) {
        try {
            return RigUnits.resolve(inst.ref, typesOrNull(inst));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private RigUnitInfo unit(Inst inst) {
        List<RigType<?>> types = types(inst);
        RigUnitInfo unit;
        try {
            unit = RigUnits.resolve(inst.ref, types);
        } catch (IllegalArgumentException e) {
            throw error(inst, e.getMessage());
        }
        if (unit == null) {
            throw error(inst, "there is no node called " + inst.ref);
        }
        Class<?> needs = unit.contextClass();
        if (needs != null && (settings.contextClass() == null || !needs.isAssignableFrom(settings.contextClass()))) {
            throw error(
                    inst, inst.ref + " needs a " + needs.getSimpleName() + " to run in, which this graph is not given");
        }
        return unit;
    }

    private List<RigType<?>> typesOrNull(Inst inst) {
        List<RigType<?>> types = new ArrayList<>();
        for (String id : inst.types) {
            RigType<?> type = RigType.byId(id);
            if (type == null) {
                throw new IllegalArgumentException();
            }
            types.add(type);
        }
        return types;
    }

    private List<RigType<?>> types(Inst inst) {
        List<RigType<?>> types = new ArrayList<>();
        for (String id : inst.types) {
            types.add(type(inst, id));
        }
        return types;
    }

    private RigType<?> type(Inst inst, String id) {
        RigType<?> type = RigType.byId(id);
        if (type == null) {
            throw error(inst, "there is no type called " + id);
        }
        return type;
    }

    /** The one type a node over any type is used with. */
    private RigType<?> typeArgument(Inst inst) {
        if (inst.types.size() != 1) {
            throw error(inst, "this node needs to be told the one type it is of");
        }
        return type(inst, inst.types.get(0));
    }

    private int variable(Inst inst) {
        RigVmHost.VariableLayout variables = settings.variables();
        int index = variables == null ? -1 : variables.index(inst.ref);
        if (index < 0) {
            throw error(inst, "there is no variable called " + inst.ref);
        }
        if (settings.contextClass() == null || !RigVmHost.class.isAssignableFrom(settings.contextClass())) {
            throw error(inst, "this graph is not run in anything that has variables");
        }
        return index;
    }

    // ----------------------------------------------------------------------------------------------- registers

    private Reg fresh(RigType<?> type) {
        return switch (type.lane()) {
            case FLOAT -> {
                if (floatCount == floatImage.length) {
                    floatImage = Arrays.copyOf(floatImage, floatCount * 2);
                }
                yield new Reg(type, floatCount++, false);
            }
            case INT -> {
                if (intCount == intImage.length) {
                    intImage = Arrays.copyOf(intImage, intCount * 2);
                }
                yield new Reg(type, intCount++, false);
            }
            case OBJECT -> {
                objectImage.add(new RigProgram.ObjectInit(type, null, null));
                yield new Reg(type, objectImage.size() - 1, false);
            }
        };
    }

    private int freshInt() {
        return fresh(RigType.INT).index;
    }

    /** A register that starts out holding a value and is never written. */
    private Reg constant(RigType<?> type, @Nullable Object value) {
        // values that can be written as text are shared; the rest (a default made by the type) get their own
        String key = value != null && type.hasText() ? type.id() + "|" + type.format(value) : null;
        if (value == null && type.lane() != RigType.Lane.OBJECT) {
            key = type.id() + "|";
        }
        Reg known = key == null ? null : constants.get(key);
        if (known != null) {
            return known;
        }
        Reg reg = fresh(type);
        reg.constant = true;
        store(reg, value);
        if (key != null) {
            constants.put(key, reg);
        }
        return reg;
    }

    /** Puts a value in the image every instance's memory starts as. */
    private void store(Reg reg, @Nullable Object value) {
        switch (reg.type.lane()) {
            case FLOAT -> floatImage[reg.index] = value == null ? 0f : ((Number) value).floatValue();
            case INT -> intImage[reg.index] = value == null ? 0 : asInt(reg.type, value);
            case OBJECT -> objectImage.set(reg.index, new RigProgram.ObjectInit(reg.type, value, null));
        }
    }

    private static int asInt(RigType<?> type, Object value) {
        if (value instanceof Boolean flag) {
            return flag ? 1 : 0;
        }
        if (value instanceof Enum<?> constant) {
            return constant.ordinal();
        }
        return ((Number) value).intValue();
    }

    // -------------------------------------------------------------------------------------------- instructions

    /**
     * @param from the node the instruction is written for, or null for one that is nobody's
     */
    private int emit(byte opcode, @Nullable RigOp op, int[] arguments, @Nullable Inst from, String label) {
        opcodes.add(opcode);
        ops.add(op);
        args.add(arguments);
        instructionNodes.add(from == null ? -1 : from.origin);
        instructionFunctions.add(from == null ? "" : from.function);
        instructionInners.add(from == null ? -1 : from.inner);
        instructionFrames.add(from == null ? -1 : from.frame);
        instructionCopies.add(copy);
        instructionSteps.add(from != null && (isStep(from) || from.kind.equals(RigNodeKinds.EVENT)));
        instructionLabels.add(label);
        return opcodes.size() - 1;
    }

    /**
     * Writes down where a node's values are, for whoever watches the program run. The instruction is the last one
     * written for the node: a value is what the node gave only on a run that reached it.
     */
    private void noteValues(Inst inst, Map<String, Reg> regs) {
        int written = here() - 1;
        // of this compiling of the node: a node whose value is worked out in several blocks has one of these for
        // each, and which of them the register of holds a value is which of them ran
        int compiling = copy;
        regs.forEach((pin, reg) -> values.add(new RigProgram.Value(
                inst.origin,
                inst.function,
                inst.inner,
                pin,
                reg.type,
                reg.index,
                reg.constant ? RigProgram.Value.CONSTANT : written,
                reg.constant ? -1 : compiling,
                -1)));
    }

    /**
     * Writes down a value that goes through one end of a call, for whoever watches: what a function was given is
     * its entry's, in the function's own graph, and what it gave back is the calling node's, where it is called
     * from. It is there once the call has run.
     */
    private void notePassed(Inst inst, String pin, Reg reg) {
        // read once by each node the pin is wired to: written down the first time
        if (!passedNoted.add(new Noted(inst.id, pin, reg.index))) {
            return;
        }
        int when = reg.constant ? RigProgram.Value.CONSTANT : RigProgram.Value.WHEN_ITS_NODE_RAN;
        // of this call, which is one of however many the function has: the value is there when this one ran
        int call = reg.constant ? -1 : inst.frame;
        if (!inst.isReturn) {
            values.add(new RigProgram.Value(
                    inst.origin, inst.function, inst.inner, pin, reg.type, reg.index, when, -1, call));
        } else if (inst.frame >= 0) {
            RigProgram.Frame from = frames.get(inst.frame);
            values.add(new RigProgram.Value(
                    inst.origin, from.function(), from.node(), pin, reg.type, reg.index, when, -1, call));
        }
    }

    private int emitJump(byte opcode, int[] arguments) {
        return emit(opcode, null, arguments, current, RigProgram.opcodeNames().get(opcode));
    }

    private int here() {
        return opcodes.size();
    }

    /** Aims a jump written earlier at the next instruction. */
    private void aim(int jump) {
        int[] a = args.get(jump);
        a[a.length - 1] = here();
    }

    private void copy(Reg to, Reg from) {
        if (to == from) {
            return;
        }
        switch (to.type.lane()) {
            case FLOAT -> emit(RigProgram.COPY_F, null, new int[] {to.index, from.index}, current, "copy_f");
            case INT -> emit(RigProgram.COPY_I, null, new int[] {to.index, from.index}, current, "copy_i");
            case OBJECT ->
                emit(
                        RigProgram.CALL,
                        copyOps.computeIfAbsent(to.type.id(), id -> RigBuiltinOps.copyObject(to.type)),
                        new int[] {to.index, from.index},
                        current,
                        "copy " + to.type.id());
        }
    }

    private void call(RigOp op, String label, int... arguments) {
        emit(RigProgram.CALL, op, arguments, current, label);
    }

    // ------------------------------------------------------------------------------------------------- values

    /** The register an input pin reads: its wire's other end, or a constant of what is typed on it. */
    private Reg input(Inst inst, String pin, RigType<?> type, @Nullable Object fallback, Scope scope) {
        PinKey source = dataSource.get(new PinKey(inst.id, pin));
        if (source == null) {
            return typed(inst, pin, type, fallback);
        }
        Reg reg = output(insts.get(source.inst()), source.pin(), scope);
        if (reg.type != type) {
            throw error(inst, "a " + reg.type + " cannot be wired to the pin " + pin + ", which is a " + type);
        }
        return reg;
    }

    private Reg typed(Inst inst, String pin, RigType<?> type, @Nullable Object fallback) {
        String text = inst.values.get(pin);
        if (text == null) {
            return constant(type, fallback);
        }
        try {
            return constant(type, type.parse(text));
        } catch (IllegalArgumentException e) {
            throw error(inst, "what is typed on the pin " + pin + " is no " + type + ": " + text);
        }
    }

    /** The register an output pin's value is in, working it out here if it is a node that works a value out. */
    private Reg output(Inst inst, String pin, Scope scope) {
        Map<String, Reg> regs;
        if (inst.kind.equals(PASS)) {
            for (RigGraph.Parameter parameter : inst.passes) {
                if (parameter.name().equals(pin)) {
                    Reg passed = input(inst, pin, type(inst, parameter.type()), null, scope);
                    notePassed(inst, pin, passed);
                    return passed;
                }
            }
            throw error(inst, "the function has no pin called " + pin);
        }
        if (isStep(inst) || inst.kind.equals(RigNodeKinds.EVENT)) {
            regs = stepOutputs(inst);
        } else {
            regs = evaluate(inst, scope);
        }
        Reg reg = regs.get(pin);
        if (reg == null) {
            throw error(inst, "this node has no output called " + pin);
        }
        return reg;
    }

    /** The registers of a step's outputs: the same wherever it is read from. */
    private Map<String, Reg> stepOutputs(Inst inst) {
        Map<String, Reg> known = stepOutputs.get(inst.id);
        if (known != null) {
            return known;
        }
        Map<String, Reg> regs = new HashMap<>();
        switch (inst.kind) {
            case RigNodeKinds.UNIT -> {
                for (RigUnitInfo.Pin pin : unit(inst).pins()) {
                    // what a node changes in place is a value of the node's own, like any other it gives
                    if (pin.isOutput()) {
                        regs.put(pin.name(), fresh(pin.type()));
                    }
                }
            }
            case RigNodeKinds.FOR_LOOP -> {
                regs.put(RigNodeKinds.INDEX, fresh(RigType.INT));
                regs.put(RigNodeKinds.RATIO, fresh(RigType.FLOAT));
            }
            case RigNodeKinds.FOR_EACH -> {
                regs.put(RigNodeKinds.ELEMENT, fresh(typeArgument(inst)));
                regs.put(RigNodeKinds.INDEX, fresh(RigType.INT));
                regs.put(RigNodeKinds.COUNT, fresh(RigType.INT));
                regs.put(RigNodeKinds.RATIO, fresh(RigType.FLOAT));
            }
            case RigNodeKinds.TIMER -> {
                regs.put(RigNodeKinds.TIME, fresh(RigType.FLOAT));
                regs.put(RigNodeKinds.RATIO, fresh(RigType.FLOAT));
            }
            default -> {}
        }
        stepOutputs.put(inst.id, regs);
        // A step's values are in the same registers wherever they are read, written whenever the step runs: this
        // compiling of it, where it has been compiled by now (a function's step is compiled once for each call).
        int compiling = inst.compiled;
        regs.forEach((pin, reg) -> values.add(new RigProgram.Value(
                inst.origin,
                inst.function,
                inst.inner,
                pin,
                reg.type,
                reg.index,
                RigProgram.Value.WHEN_ITS_NODE_RAN,
                compiling,
                -1)));
        return regs;
    }

    /** Works out a node that only gives values, in this block if it has not been already. */
    private Map<String, Reg> evaluate(Inst inst, Scope scope) {
        Map<String, Reg> known = folded.get(inst.id);
        if (known == null) {
            known = scope.pure.get(inst.id);
        }
        if (known != null) {
            return known;
        }
        if (!evaluating.add(inst.id)) {
            throw error(inst, "this node's value depends on itself");
        }
        Inst before = current;
        int copyBefore = copy;
        current = inst;
        copy = nextCopy++;
        try {
            Map<String, Reg> regs = new HashMap<>();
            boolean constant =
                    switch (inst.kind) {
                        case RigNodeKinds.UNIT -> pureUnit(inst, scope, regs);
                        case RigNodeKinds.IF -> choose(inst, scope, regs);
                        case RigNodeKinds.SELECT -> select(inst, scope, regs);
                        case RigNodeKinds.MAKE_ARRAY -> makeArray(inst, scope, regs);
                        case RigNodeKinds.GET_VARIABLE -> {
                            int index = variable(inst);
                            RigType<?> type = settings.variables().type(index);
                            Reg reg = fresh(type);
                            call(RigBuiltinOps.variableGet(type), "get " + inst.ref, index, reg.index);
                            regs.put(RigNodeKinds.VALUE, reg);
                            yield false;
                        }
                        default -> throw error(inst, "a " + inst.kind + " gives no value");
                    };
            if (constant) {
                folded.put(inst.id, regs);
            } else {
                scope.pure.put(inst.id, regs);
            }
            noteValues(inst, regs);
            return regs;
        } finally {
            current = before;
            copy = copyBefore;
            evaluating.remove(inst.id);
        }
    }

    /** @return whether the unit was worked out here and now, its outputs constants */
    private boolean pureUnit(Inst inst, Scope scope, Map<String, Reg> regs) {
        RigUnitInfo unit = unit(inst);
        if (!unit.isPure()) {
            throw error(inst, "this node is a step and has not run where its value is read");
        }
        if (unit.isVarying()) {
            regs.putAll(onceARun(inst, unit, scope));
            return false;
        }
        int[] arguments = new int[unit.pins().size()];
        boolean allConstant = unit.isFoldable();
        List<Reg> outputs = new ArrayList<>();
        // what it reads first, as for a step: the node's own instructions then run together
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = unit.pins().get(k);
            if (pin.direction() == RigUnitInfo.Direction.INPUT) {
                Reg reg = input(inst, pin.name(), pin.type(), pin.defaultValue(), scope);
                allConstant &= reg.constant;
                arguments[k] = reg.index;
            }
        }
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = unit.pins().get(k);
            switch (pin.direction()) {
                case INPUT -> {}
                case OUTPUT -> {
                    Reg reg = fresh(pin.type());
                    regs.put(pin.name(), reg);
                    outputs.add(reg);
                    arguments[k] = reg.index;
                }
                case IN_OUT -> throw error(inst, "a node that only gives values cannot have a pin it changes in place");
                case STATE -> {
                    allConstant = false;
                    arguments[k] = state(inst, pin, scope);
                }
            }
        }
        if (allConstant) {
            fold(inst, unit, arguments, outputs);
            return true;
        }
        call(unit.op(), unit.id(), arguments);
        return false;
    }

    /**
     * A node that would give another answer each time it was worked out ({@link RigUnit#varying}): worked out here
     * unless it already has been in this run, or inside a loop in this turn. Every block that reads it has these
     * instructions, and they all share its registers and what it remembers, so whichever is reached first works it
     * out and the rest find the answer there. What it reads is worked out only when it is, so in a block of its own.
     */
    private Map<String, Reg> onceARun(Inst inst, RigUnitInfo unit, Scope scope) {
        Once once = onces.get(new OnceKey(inst.id, scope.loop));
        if (once == null) {
            Map<String, Reg> outputs = new HashMap<>();
            for (RigUnitInfo.Pin pin : unit.pins()) {
                if (pin.direction() == RigUnitInfo.Direction.OUTPUT) {
                    outputs.put(pin.name(), fresh(pin.type()));
                }
            }
            once = new Once(outputs, freshInt(), freshInt());
            onces.put(new OnceKey(inst.id, scope.loop), once);
        }
        int done = freshInt();
        if (scope.loop == null) {
            call(RigBuiltinOps.ONCE_A_RUN, "once a run", done, once.stamp);
        } else {
            call(
                    RigBuiltinOps.ONCE_A_TURN,
                    "once a turn",
                    done,
                    once.stamp,
                    once.turn,
                    scope.loop.startsReg,
                    scope.loop.sliceReg);
        }
        int skip = emitJump(RigProgram.JUMP_IF_NOT_ZERO, new int[] {done, 0});
        Scope own = new Scope(scope.loop);
        int[] arguments = new int[unit.pins().size()];
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = unit.pins().get(k);
            arguments[k] = switch (pin.direction()) {
                case INPUT -> input(inst, pin.name(), pin.type(), pin.defaultValue(), own).index;
                case OUTPUT -> once.regs.get(pin.name()).index;
                case IN_OUT -> throw error(inst, "a node that only gives values cannot have a pin it changes in place");
                case STATE -> state(inst, pin, scope);
            };
        }
        call(unit.op(), unit.id(), arguments);
        aim(skip);
        return once.regs;
    }

    /** Runs a node now, on the values the registers start with, and makes its answer what they start with. */
    private void fold(Inst inst, RigUnitInfo unit, int[] arguments, List<Reg> outputs) {
        Object[] objects = new Object[objectImage.size()];
        for (int k = 0; k < objects.length; k++) {
            // not the states: a node being worked out here has none, and making one may be no small thing
            RigProgram.ObjectInit init = objectImage.get(k);
            objects[k] = init.factory() != null ? null : init.make();
        }
        RigMemory memory =
                new RigMemory(Arrays.copyOf(floatImage, floatCount), Arrays.copyOf(intImage, intCount), objects, 0);
        try {
            unit.op().run(memory, arguments, null);
        } catch (RuntimeException e) {
            throw error(inst, unit.id() + " could not be worked out from its constants: " + e);
        }
        for (Reg reg : outputs) {
            reg.constant = true;
            switch (reg.type.lane()) {
                case FLOAT -> floatImage[reg.index] = memory.f[reg.index];
                case INT -> intImage[reg.index] = memory.i[reg.index];
                case OBJECT ->
                    objectImage.set(reg.index, new RigProgram.ObjectInit(reg.type, memory.o[reg.index], null));
            }
        }
    }

    /** The register a stateful node's state is in, with the instructions that choose it inside a loop. */
    private int state(Inst inst, RigUnitInfo.Pin pin, Scope scope) {
        return state(inst, pin.name(), pin.stateFactory(), scope);
    }

    private int state(Inst inst, String name, Supplier<?> factory, Scope scope) {
        if (scope.loop == null) {
            PinKey key = new PinKey(inst.id, name);
            Reg reg = states.get(key);
            if (reg == null) {
                objectImage.add(new RigProgram.ObjectInit(null, null, factory));
                reg = new Reg(null, objectImage.size() - 1, false);
                states.put(key, reg);
                stateSymbols.add(new RigProgram.State(inst.function, inst.inner, inst.frame, reg.index, -1));
            }
            return reg.index;
        }
        // one state a turn: picked into a register of its own just before the node runs
        objectImage.add(new RigProgram.ObjectInit(null, null, null));
        int reg = objectImage.size() - 1;
        SliceKey sliceKey = new SliceKey(inst.id, name, scope.loop);
        Integer known = sliceSlotOf.get(sliceKey);
        int slot;
        if (known != null) {
            slot = known;
        } else {
            slot = sliceSlots++;
            sliceSlotOf.put(sliceKey, slot);
            stateSymbols.add(new RigProgram.State(inst.function, inst.inner, inst.frame, -1, slot));
        }
        call(RigBuiltinOps.selectSlice(factory), "state", reg, slot, scope.loop.sliceReg);
        return reg;
    }

    private boolean choose(Inst inst, Scope scope, Map<String, Reg> regs) {
        RigType<?> type = typeArgument(inst);
        Reg condition = input(inst, RigNodeKinds.CONDITION, RigType.BOOL, null, scope);
        if (condition.constant) {
            // known already: the side not chosen is not compiled at all
            String side = intImage[condition.index] != 0 ? RigNodeKinds.TRUE : RigNodeKinds.FALSE;
            Reg chosen = input(inst, side, type, null, scope);
            regs.put(RigNodeKinds.RESULT, chosen);
            return chosen.constant;
        }
        Reg result = fresh(type);
        int toFalse = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {condition.index, 0});
        copy(result, input(inst, RigNodeKinds.TRUE, type, null, new Scope(scope.loop)));
        int toEnd = emitJump(RigProgram.JUMP, new int[] {0});
        aim(toFalse);
        copy(result, input(inst, RigNodeKinds.FALSE, type, null, new Scope(scope.loop)));
        aim(toEnd);
        regs.put(RigNodeKinds.RESULT, result);
        return false;
    }

    private boolean select(Inst inst, Scope scope, Map<String, Reg> regs) {
        RigType<?> type = typeArgument(inst);
        if (inst.count < 1) {
            throw error(inst, "a choice needs at least one value to choose from");
        }
        Reg index = input(inst, RigNodeKinds.INDEX, RigType.INT, null, scope);
        if (index.constant) {
            int at = intImage[index.index];
            Reg chosen = input(inst, Integer.toString(at >= 0 && at < inst.count ? at : 0), type, null, scope);
            regs.put(RigNodeKinds.RESULT, chosen);
            return chosen.constant;
        }
        Reg result = fresh(type);
        List<Integer> toEnd = new ArrayList<>();
        // the first value last: it is also what an index that is none of them comes to
        for (int k = 1; k < inst.count; k++) {
            int toNext = emitJump(RigProgram.JUMP_IF_NOT, new int[] {index.index, k, 0});
            copy(result, input(inst, Integer.toString(k), type, null, new Scope(scope.loop)));
            toEnd.add(emitJump(RigProgram.JUMP, new int[] {0}));
            aim(toNext);
        }
        copy(result, input(inst, "0", type, null, new Scope(scope.loop)));
        toEnd.forEach(this::aim);
        regs.put(RigNodeKinds.RESULT, result);
        return false;
    }

    private boolean makeArray(Inst inst, Scope scope, Map<String, Reg> regs) {
        RigType<?> element = typeArgument(inst);
        RigType<RigArray> type = RigType.arrayOf(element);
        if (inst.count > RigArray.MAX_SIZE) {
            throw error(inst, "an array is no longer than " + RigArray.MAX_SIZE);
        }
        List<Reg> elements = new ArrayList<>();
        boolean allConstant = true;
        for (int k = 0; k < inst.count; k++) {
            Reg reg = input(inst, Integer.toString(k), element, null, scope);
            allConstant &= reg.constant;
            elements.add(reg);
        }
        Reg array = fresh(type);
        regs.put(RigNodeKinds.ARRAY, array);
        if (allConstant) {
            RigArray made = new RigArray(element);
            for (Reg reg : elements) {
                switch (element.lane()) {
                    case FLOAT -> made.addFloat(floatImage[reg.index]);
                    case INT -> made.addInt(intImage[reg.index]);
                    case OBJECT -> made.add(objectImage.get(reg.index).make());
                }
            }
            array.constant = true;
            store(array, made);
            return true;
        }
        call(RigBuiltinOps.ARRAY_CLEAR, "array clear", array.index);
        RigOp add = RigBuiltinOps.arrayAdd(element);
        for (Reg reg : elements) {
            call(add, "array add", array.index, reg.index);
        }
        return false;
    }

    // -------------------------------------------------------------------------------------------- the steps

    /** Compiles a node and everything its execution wire leads to after it, in one block. */
    private void chain(@Nullable Inst first, Scope scope) {
        List<Integer> entered = new ArrayList<>();
        // What a step writes after a block of its own (a branch's jump over its other side, a loop's count) is
        // the step's still, and of the same compiling of it.
        Inst currentBefore = current;
        int copyBefore = copy;
        try {
            for (Inst inst = first; inst != null; ) {
                if (!onPath.add(inst.id)) {
                    throw error(inst, "the execution wire comes back round to this node");
                }
                entered.add(inst.id);
                reached.add(inst.id);
                current = inst;
                copy = nextCopy++;
                inst.compiled = copy;
                inst = step(inst, scope);
            }
            // Only when the block was compiled: when something threw, the node it threw at is left where whoever
            // catches it finds out which it was.
            current = currentBefore;
            copy = copyBefore;
        } finally {
            entered.forEach(onPath::remove);
        }
    }

    /** Compiles one step. @return the node its execution goes on to in the same block, or null */
    @Nullable
    private Inst step(Inst inst, Scope scope) {
        switch (inst.kind) {
            case PASS -> {
                if (inst.isReturn) {
                    // a path through the function's body ends here; the call goes on from its entry, below
                    return null;
                }
                // A call: the function's body, and then whatever follows the call. Once, and whichever way the body
                // went: a body that branches and reaches its return down one side only, down both, or not at all is
                // still a call that comes back.
                chain(next(inst, RigNodeKinds.THEN), scope);
                Inst returns = insts.get(inst.returns);
                reached.add(returns.id);
                current = inst;
                return next(returns, RigNodeKinds.THEN);
            }
            case RigNodeKinds.UNIT -> {
                stepUnit(inst, scope);
                return next(inst, RigNodeKinds.THEN);
            }
            case RigNodeKinds.BRANCH -> {
                Reg condition = input(inst, RigNodeKinds.CONDITION, RigType.BOOL, null, scope);
                int toFalse = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {condition.index, 0});
                chain(next(inst, RigNodeKinds.TRUE), new Scope(scope.loop));
                int toDone = emitJump(RigProgram.JUMP, new int[] {0});
                aim(toFalse);
                chain(next(inst, RigNodeKinds.FALSE), new Scope(scope.loop));
                aim(toDone);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.SEQUENCE -> {
                // all in this block: one step after another is what any execution wire is
                for (int k = 0; k < inst.count; k++) {
                    chain(next(inst, Integer.toString(k)), scope);
                }
                return null;
            }
            case RigNodeKinds.SWITCH -> {
                // by a whole number, its ways out numbered; or by an enum's value, its ways out named for them
                Object[] constants = null;
                RigType<?> by = RigType.INT;
                if (!inst.types.isEmpty()) {
                    by = typeArgument(inst);
                    if (!by.isEnum()) {
                        throw error(inst, "a switch goes by a whole number or an enum, not a " + by);
                    }
                    constants = by.constants();
                }
                Reg index = input(inst, RigNodeKinds.INDEX, by, null, scope);
                int cases = constants == null ? inst.count : constants.length;
                List<Integer> toDone = new ArrayList<>();
                for (int k = 0; k < cases; k++) {
                    int toNext = emitJump(RigProgram.JUMP_IF_NOT, new int[] {index.index, k, 0});
                    String way = constants == null ? Integer.toString(k) : ((Enum<?>) constants[k]).name();
                    chain(next(inst, way), new Scope(scope.loop));
                    toDone.add(emitJump(RigProgram.JUMP, new int[] {0}));
                    aim(toNext);
                }
                chain(next(inst, RigNodeKinds.DEFAULT), new Scope(scope.loop));
                toDone.forEach(this::aim);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.RUN_ONCE -> {
                int state = state(inst, "state", RigBuiltinOps.RunOnceState::new, scope);
                int hasRun = freshInt();
                call(RigBuiltinOps.RUN_ONCE, "run once", hasRun, state);
                int skip = emitJump(RigProgram.JUMP_IF_NOT_ZERO, new int[] {hasRun, 0});
                chain(next(inst, RigNodeKinds.ONCE), new Scope(scope.loop));
                aim(skip);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.TIMER -> {
                timer(inst, scope);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.FOR_LOOP -> {
                Map<String, Reg> outputs = stepOutputs(inst);
                Reg count = input(inst, RigNodeKinds.COUNT, RigType.INT, null, scope);
                // kept: what the count comes from may change while the loop runs
                int turns = freshInt();
                emit(RigProgram.COPY_I, null, new int[] {turns, count.index}, inst, "copy_i");
                loop(inst, scope, turns, outputs, null, null);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.FOR_EACH -> {
                Map<String, Reg> outputs = stepOutputs(inst);
                RigType<?> element = typeArgument(inst);
                Reg array = input(inst, RigNodeKinds.ARRAY, RigType.arrayOf(element), null, scope);
                Reg count = outputs.get(RigNodeKinds.COUNT);
                call(RigBuiltinOps.ARRAY_SIZE, "array size", count.index, array.index);
                loop(inst, scope, count.index, outputs, array, element);
                return next(inst, RigNodeKinds.COMPLETED);
            }
            case RigNodeKinds.BREAK -> {
                if (scope.loop == null) {
                    throw error(inst, "there is no loop here to leave");
                }
                scope.loop.breaks.add(emitJump(RigProgram.JUMP, new int[] {0}));
                return null;
            }
            case RigNodeKinds.CONTINUE -> {
                if (scope.loop == null) {
                    throw error(inst, "there is no loop here to go on with");
                }
                scope.loop.continues.add(emitJump(RigProgram.JUMP, new int[] {0}));
                return null;
            }
            case RigNodeKinds.SET_VARIABLE -> {
                int index = variable(inst);
                RigType<?> type = settings.variables().type(index);
                Reg value = input(inst, RigNodeKinds.VALUE, type, null, scope);
                call(RigBuiltinOps.variableSet(type), "set " + inst.ref, index, value.index);
                return next(inst, RigNodeKinds.THEN);
            }
            case RigNodeKinds.INVOKE -> {
                boolean known = false;
                for (Inst other : insts.values()) {
                    known |= other.kind.equals(RigNodeKinds.EVENT) && other.ref.equals(inst.ref);
                }
                if (!known) {
                    throw error(inst, "there is no event called " + inst.ref);
                }
                int[] target = {0};
                invokes.add(target);
                invokeNames.add(inst.ref);
                invokeFrom.add(currentEvent);
                invokeOrigins.add(inst.origin);
                emit(RigProgram.INVOKE, null, target, inst, "invoke " + inst.ref);
                return next(inst, RigNodeKinds.THEN);
            }
            case RigNodeKinds.EVENT -> throw error(inst, "an event starts execution and cannot be run into");
            default -> throw error(inst, "a " + inst.kind + " has no place on an execution wire");
        }
    }

    /** The node the library's Timer Value is: what a timer on the execution wire counts with. */
    private static final String TIMER_VALUE = "sim.timer_value";

    /**
     * A timer on the execution wire: the Timer Value node's counting, and then what hangs from "just started", "is
     * running" and "just finished", each when it is so and in that order. A timer that starts and is at once not
     * running goes no further than "just started".
     */
    private void timer(Inst inst, Scope scope) {
        RigUnitInfo value = RigUnits.get(TIMER_VALUE);
        if (value == null) {
            throw error(inst, "the node library has no " + TIMER_VALUE + " for a timer to count with");
        }
        Class<?> needs = value.contextClass();
        if (needs != null && (settings.contextClass() == null || !needs.isAssignableFrom(settings.contextClass()))) {
            throw error(inst, "a timer needs a clock to run by, and what this graph runs in has none");
        }
        Map<String, Reg> outputs = stepOutputs(inst);
        int started = freshInt();
        int running = freshInt();
        int finished = freshInt();
        int[] arguments = new int[value.pins().size()];
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = value.pins().get(k);
            arguments[k] = switch (pin.direction()) {
                case INPUT -> input(inst, pin.name(), pin.type(), pin.defaultValue(), scope).index;
                case STATE -> state(inst, pin, scope);
                default ->
                    switch (pin.name()) {
                        case "justStarted" -> started;
                        case "isRunning" -> running;
                        case "justFinished" -> finished;
                        case RigNodeKinds.TIME -> outputs.get(RigNodeKinds.TIME).index;
                        default -> outputs.get(RigNodeKinds.RATIO).index;
                    };
            };
        }
        call(value.op(), "timer", arguments);
        int notStarted = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {started, 0});
        chain(next(inst, RigNodeKinds.JUST_STARTED), new Scope(scope.loop));
        int stoppedAtOnce = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {running, 0});
        int toRunning = emitJump(RigProgram.JUMP, new int[] {0});
        aim(notStarted);
        int notRunning = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {running, 0});
        aim(toRunning);
        chain(next(inst, RigNodeKinds.IS_RUNNING), new Scope(scope.loop));
        int ranOn = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {finished, 0});
        int toFinished = emitJump(RigProgram.JUMP, new int[] {0});
        aim(notRunning);
        int notFinished = emitJump(RigProgram.JUMP_IF_ZERO, new int[] {finished, 0});
        aim(toFinished);
        chain(next(inst, RigNodeKinds.JUST_FINISHED), new Scope(scope.loop));
        aim(stoppedAtOnce);
        aim(ranOn);
        aim(notFinished);
    }

    private void stepUnit(Inst inst, Scope scope) {
        RigUnitInfo unit = unit(inst);
        if (unit.isPure()) {
            throw error(inst, inst.ref + " only gives values and has no place on an execution wire");
        }
        Map<String, Reg> outputs = stepOutputs(inst);
        int[] arguments = new int[unit.pins().size()];
        Reg[] read = new Reg[arguments.length];
        // First everything the node reads, which may be nodes worked out here and now: all of their instructions
        // before any of the node's own, so that the node's own run together and "after this node" is one place.
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = unit.pins().get(k);
            switch (pin.direction()) {
                case INPUT -> read[k] = input(inst, pin.name(), pin.type(), pin.defaultValue(), scope);
                case IN_OUT -> read[k] = input(inst, pin.name(), pin.type(), null, scope);
                default -> {}
            }
        }
        current = inst;
        for (int k = 0; k < arguments.length; k++) {
            RigUnitInfo.Pin pin = unit.pins().get(k);
            switch (pin.direction()) {
                case INPUT -> arguments[k] = read[k].index;
                case OUTPUT -> arguments[k] = outputs.get(pin.name()).index;
                case IN_OUT -> {
                    // The node changes a value of its own, copied each time it runs from what is wired or typed, and
                    // hands that on. Not the wired value where it is: that is every reader's, and one changed under
                    // them would have each seeing whatever the order of things happened to leave. To change a
                    // variable, the result is wired into setting it.
                    Reg own = outputs.get(pin.name());
                    copy(own, read[k]);
                    arguments[k] = own.index;
                }
                case STATE -> arguments[k] = state(inst, pin, scope);
            }
        }
        call(unit.op(), unit.id(), arguments);
    }

    /**
     * The instructions of a loop: count from nothing to {@code turns}, each turn a block of its own.
     *
     * @param array for a loop over an array, the array, whose element of each turn is read first
     */
    private void loop(
            Inst inst,
            Scope scope,
            int turns,
            Map<String, Reg> outputs,
            @Nullable Reg array,
            @Nullable RigType<?> element) {
        int index = outputs.get(RigNodeKinds.INDEX).index;
        int ratio = outputs.get(RigNodeKinds.RATIO).index;
        emit(RigProgram.INT_SET, null, new int[] {index, 0}, inst, "int_set");
        // Which turn it is, for the nodes inside that remember something for each turn. For a loop with no loop
        // around it, the turn's own number. For a loop inside another, its turns are numbered on from where the
        // last time this loop ran left off, since the outermost loop started: turn after turn in the order they
        // happen, so that no two turns share a number however many turns each time round has. (The turn's own
        // number times the count, which is how Unreal numbers them, gives two turns the same number as soon as the
        // count differs from one time round to the next: the bones of legs of different lengths.)
        Loop loop;
        int used = -1;
        if (scope.loop == null) {
            loop = new Loop(index, freshInt());
            emit(RigProgram.INT_INC, null, new int[] {loop.startsReg}, inst, "int_inc");
        } else {
            used = freshInt();
            loop = new Loop(freshInt(), scope.loop.startsReg);
            call(RigBuiltinOps.TURNS_FROM, "turns from", loop.sliceReg, used, freshInt(), loop.startsReg);
        }
        int head = here();
        int toEnd = emitJump(RigProgram.JUMP_IF_GE, new int[] {index, turns, 0});
        if (array != null) {
            call(
                    RigBuiltinOps.arrayLoad(element),
                    "array element",
                    outputs.get(RigNodeKinds.ELEMENT).index,
                    array.index,
                    index);
        }
        call(RigBuiltinOps.RATIO, "ratio", ratio, index, turns);
        chain(next(inst, RigNodeKinds.BODY), new Scope(loop));
        current = inst;
        loop.continues.forEach(this::aim);
        emit(RigProgram.INT_INC, null, new int[] {index}, inst, "int_inc");
        if (used >= 0) {
            emit(RigProgram.INT_INC, null, new int[] {loop.sliceReg}, inst, "int_inc");
        }
        emit(RigProgram.JUMP_BACK, null, new int[] {head}, inst, "jump_back");
        aim(toEnd);
        loop.breaks.forEach(this::aim);
        if (used >= 0) {
            // however the loop was left: as many numbers used as turns begun
            call(RigBuiltinOps.TURNS_USED, "turns used", used, index, turns);
        }
    }
}
