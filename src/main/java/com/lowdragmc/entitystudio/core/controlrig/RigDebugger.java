package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVmDebug;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Watches one rig run, for an editor or a debugger: how long each node of its graph takes and how often it runs,
 * the value each node gave, which node something the rig said was said from, and stopping the rig at a node and
 * stepping on from there.
 *
 * <p>It is the executor's own watching ({@link RigVmDebug}) told in the graph's terms: the executor counts and
 * times instructions and stops at one, and a person looks at nodes. A node is named by the function whose body it
 * is in and its id there ({@link Node}), which is how the program's symbols name it.
 *
 * <p>Used so: {@link #attach} to a rig, then {@link #sample} once after each of the rig's evaluations, and read. A
 * rig whose logic is not a graph (one written in Java) can be attached to and says nothing: there are no nodes.
 *
 * <p>Stopping keeps nothing of a run. The rig is run from the top every frame and stops at the same place, so what
 * it holds while stopped is what it held when execution got there; a step is the stop moved on. A rig that is
 * stopped runs no event after the one it stopped in.
 *
 * <p>Not safe to read while the rig is being evaluated on another thread: whoever uses this has the rig evaluated
 * on the thread that reads. A frame's sampling allocates nothing.
 *
 * @implNote Unreal's Preview Here and Step Forwards ({@code RigVMEditorAsset.cpp:970-1180}), its per-node profiling
 *     averaged over a number of frames ({@code RigVMEdGraphNode.cpp:2369-2420}, 64 by default) and its node run
 *     counts. Unreal steps by the instruction; here a step goes on until another node is reached, since a node is
 *     several instructions and a step that stays on the node it was on looks like nothing happened.
 */
public final class RigDebugger {

    /** How many frames a node's time is averaged over. */
    public static final int AVERAGE_FRAMES = 64;

    /**
     * A node of the rig's graph, as the program knows it.
     *
     * @param function the function whose body it is in, by name; empty for the graph itself
     * @param id       its id in that graph
     */
    public record Node(String function, int id) {}

    /**
     * What one node did.
     *
     * @param runs         how many times it ran on the frame last sampled
     * @param nanos        how long it took in all on that frame
     * @param averageNanos how long it takes a frame, over the last {@link #AVERAGE_FRAMES}
     */
    public record Stats(long runs, long nanos, double averageNanos) {
        public static final Stats NONE = new Stats(0, 0, 0);
    }

    /** One instruction of the program, for a list of them. */
    public record Instruction(int index, String label, @Nullable Node node, long runs, double averageNanos) {}

    /** Something the rig said while it ran, and the node it was said from when that is known. */
    public record Said(RigContext.Severity severity, String event, String text, @Nullable Node node) {}

    @Nullable
    private ControlRig rig;

    @Nullable
    private RigVmDebug debug;

    /**
     * The rig's logic as it is now. Asked for each time and not kept: a rig makes its logic anew when it starts
     * over, which every rig does the first time it is evaluated, and the new one is watched as the old one was.
     */
    @Nullable
    private RigGraphLogic logic() {
        ControlRig watched = rig;
        return watched != null && debug != null && watched.logic() instanceof RigGraphLogic graph ? graph : null;
    }

    /** The nodes the program has instructions for, and for each instruction which of them it is for (-1: nobody's). */
    private final List<Node> nodes = new ArrayList<>();

    private final Map<Node, Integer> indexOf = new HashMap<>();
    private int[] nodeOf = new int[0];
    private int[] firstInstruction = new int[0];
    private final Map<Node, List<RigProgram.Value>> values = new HashMap<>();

    // ---- the frame last sampled, by instruction and by node
    private long[] frameRuns = new long[0];
    private long[] nodeRuns = new long[0];
    private long[] nodeNanos = new long[0];
    // ---- the last frames: a ring of each instruction's time, and the sums by instruction and by node
    private long[][] history = new long[0][];
    private long[] historySum = new long[0];
    private long[] nodeHistorySum = new long[0];
    private int historyAt;
    private int historyLength;

    // ---- stopping
    private boolean halted;
    private int haltedAt = -1;
    private int steppingFrom = -1;
    private boolean stepping;
    private long position;

    /**
     * Starts watching a rig, in place of any watched before. Its runs are counted and timed from the next one.
     *
     * @return whether the rig has a graph to watch
     */
    public boolean attach(ControlRig rig) {
        detach();
        this.rig = rig;
        if (!(rig.logic() instanceof RigGraphLogic graph)) {
            return false;
        }
        RigProgram program = graph.program();
        debug = new RigVmDebug(program);
        int count = program.instructionCount();
        nodeOf = new int[count];
        List<Integer> firsts = new ArrayList<>();
        for (int pc = 0; pc < count; pc++) {
            int inner = program.instructionInner(pc);
            if (inner < 0) {
                nodeOf[pc] = -1;
                continue;
            }
            Node node = new Node(program.instructionFunction(pc), inner);
            Integer index = indexOf.get(node);
            if (index == null) {
                index = nodes.size();
                nodes.add(node);
                indexOf.put(node, index);
                firsts.add(pc);
            }
            nodeOf[pc] = index;
        }
        firstInstruction = firsts.stream().mapToInt(Integer::intValue).toArray();
        for (RigProgram.Value value : program.values()) {
            values.computeIfAbsent(new Node(value.function(), value.inner()), n -> new ArrayList<>())
                    .add(value);
        }
        frameRuns = new long[count];
        nodeRuns = new long[nodes.size()];
        nodeNanos = new long[nodes.size()];
        history = new long[count][AVERAGE_FRAMES];
        historySum = new long[count];
        nodeHistorySum = new long[nodes.size()];
        graph.setDebug(debug);
        return true;
    }

    /** Stops watching: the rig runs as it does with nobody looking. */
    public void detach() {
        RigGraphLogic watched = logic();
        if (watched != null && watched.debug() == debug) {
            watched.setDebug(null);
        }
        rig = null;
        debug = null;
        nodes.clear();
        indexOf.clear();
        nodeOf = new int[0];
        firstInstruction = new int[0];
        values.clear();
        frameRuns = new long[0];
        nodeRuns = new long[0];
        nodeNanos = new long[0];
        history = new long[0][];
        historySum = new long[0];
        nodeHistorySum = new long[0];
        historyAt = 0;
        historyLength = 0;
        halted = false;
        haltedAt = -1;
        steppingFrom = -1;
        stepping = false;
        position = 0;
    }

    @Nullable
    public ControlRig rig() {
        return rig;
    }

    /** Whether a rig with a graph is being watched. */
    public boolean isWatching() {
        return debug != null;
    }

    // ------------------------------------------------------------------------------------------------ sampling

    /**
     * Takes in what the rig's last evaluation did. Once after each evaluation; called without one in between, it
     * says the rig did nothing that frame.
     */
    public void sample() {
        RigVmDebug watching = debug;
        if (watching == null) {
            return;
        }
        RigGraphLogic graph = logic();
        if (graph != null && graph.debug() != watching) {
            // a logic the rig came by some other way than starting over: watched from here on
            graph.setDebug(watching);
        }
        Arrays.fill(nodeRuns, 0L);
        Arrays.fill(nodeNanos, 0L);
        for (int pc = 0, count = nodeOf.length; pc < count; pc++) {
            long runs = watching.visits[pc];
            long nanos = watching.nanos[pc];
            frameRuns[pc] = runs;
            long[] ring = history[pc];
            long change = nanos - ring[historyAt];
            ring[historyAt] = nanos;
            historySum[pc] += change;
            int node = nodeOf[pc];
            if (node >= 0) {
                nodeHistorySum[node] += change;
                // a node's runs are those of its busiest instruction: its copies and its call run together
                if (runs > nodeRuns[node]) {
                    nodeRuns[node] = runs;
                }
                nodeNanos[node] += nanos;
            }
        }
        historyAt = (historyAt + 1) % AVERAGE_FRAMES;
        historyLength = Math.min(historyLength + 1, AVERAGE_FRAMES);
        halted = watching.halted();
        haltedAt = halted ? watching.haltedAt() : -1;
        if (halted) {
            position = watching.executed();
            int at = haltedAt >= 0 && haltedAt < nodeOf.length ? nodeOf[haltedAt] : -1;
            if (stepping && at == steppingFrom) {
                // still inside the node the step started on: on by one more instruction, next frame
                watching.haltAfterInstructions = position + 1;
            } else {
                stepping = false;
            }
        } else if (stepping) {
            // stepped off the end: there is nothing further to stop at
            resume();
        }
        watching.reset();
    }

    /** What a node did on the frame last sampled, and how long it takes on average. */
    public Stats stats(Node node) {
        Integer index = indexOf.get(node);
        if (index == null) {
            return Stats.NONE;
        }
        return new Stats(
                nodeRuns[index],
                nodeNanos[index],
                historyLength == 0 ? 0 : (double) nodeHistorySum[index] / historyLength);
    }

    /** Whether a node ran on the frame last sampled. */
    public boolean ran(Node node) {
        Integer index = indexOf.get(node);
        return index != null && nodeRuns[index] > 0;
    }

    /** Whether the program has anything for a node: one it has nothing for takes no part in what runs. */
    public boolean knows(Node node) {
        return indexOf.containsKey(node);
    }

    /** The most any node takes a frame on average, for telling a slow one from a quick one. */
    public double slowestAverageNanos() {
        if (historyLength == 0) {
            return 0;
        }
        long most = 0;
        for (long sum : nodeHistorySum) {
            most = Math.max(most, sum);
        }
        return (double) most / historyLength;
    }

    /** How long the whole graph takes a frame on average. */
    public double totalAverageNanos() {
        if (historyLength == 0) {
            return 0;
        }
        long all = 0;
        for (long sum : historySum) {
            all += sum;
        }
        return (double) all / historyLength;
    }

    /** The program's instructions in their order, each with the node it is for and what it did. */
    public List<Instruction> instructions() {
        List<Instruction> list = new ArrayList<>(nodeOf.length);
        RigGraphLogic graph = logic();
        if (graph == null) {
            return list;
        }
        RigProgram program = graph.program();
        for (int pc = 0; pc < nodeOf.length; pc++) {
            list.add(new Instruction(
                    pc,
                    program.instructionLabel(pc),
                    nodeOf[pc] < 0 ? null : nodes.get(nodeOf[pc]),
                    frameRuns[pc],
                    historyLength == 0 ? 0 : (double) historySum[pc] / historyLength));
        }
        return list;
    }

    public int instructionCount() {
        return nodeOf.length;
    }

    // ------------------------------------------------------------------------------------------------- stopping

    /**
     * Stops the rig at a node from the next frame on: it runs up to the node and no further.
     *
     * @return false for a node the program has nothing for (it takes no part in what runs)
     */
    public boolean runTo(Node node) {
        RigVmDebug watching = debug;
        Integer index = indexOf.get(node);
        if (watching == null || index == null) {
            return false;
        }
        watching.haltAt = firstInstruction[index];
        watching.haltAfterVisits = 0;
        watching.haltAfterInstructions = -1;
        stepping = false;
        return true;
    }

    /** {@link #runTo(Node)} for an instruction, as a list of instructions offers it. */
    public boolean runToInstruction(int instruction) {
        RigVmDebug watching = debug;
        if (watching == null || instruction < 0 || instruction >= nodeOf.length) {
            return false;
        }
        watching.haltAt = instruction;
        watching.haltAfterVisits = 0;
        watching.haltAfterInstructions = -1;
        stepping = false;
        return true;
    }

    /** Moves the stop on to the next node the rig runs. Only while {@link #isHalted}. */
    public void stepForwards() {
        RigVmDebug watching = debug;
        if (watching == null || !halted) {
            return;
        }
        stepping = true;
        steppingFrom = haltedAt >= 0 && haltedAt < nodeOf.length ? nodeOf[haltedAt] : -1;
        watching.haltAt = -1;
        watching.haltAfterInstructions = position + 1;
    }

    /** Lets the rig run through again. */
    public void resume() {
        RigVmDebug watching = debug;
        if (watching != null) {
            watching.haltAt = -1;
            watching.haltAfterInstructions = -1;
        }
        stepping = false;
    }

    /** Whether the rig is being stopped somewhere, whether or not the frame last sampled got that far. */
    public boolean isStopping() {
        RigVmDebug watching = debug;
        return watching != null && (watching.haltAt >= 0 || watching.haltAfterInstructions >= 0);
    }

    /** Whether the frame last sampled stopped partway. */
    public boolean isHalted() {
        return halted;
    }

    /** The node the rig is stopped at: the one that would have run next. Null when it is not stopped. */
    @Nullable
    public Node haltedNode() {
        return halted && haltedAt >= 0 && haltedAt < nodeOf.length && nodeOf[haltedAt] >= 0
                ? nodes.get(nodeOf[haltedAt])
                : null;
    }

    /** The instruction the rig is stopped at, or -1. */
    public int haltedInstruction() {
        return halted ? haltedAt : -1;
    }

    // --------------------------------------------------------------------------------------------------- values

    /**
     * What a node gave on one of its outputs the last time it ran, as text; null when it has not run, when it has
     * no such output, and when the value is of a kind with nothing to show.
     */
    @Nullable
    public String value(Node node, String pin) {
        RigGraphLogic graph = logic();
        List<RigProgram.Value> known = values.get(node);
        if (graph == null || known == null) {
            return null;
        }
        for (RigProgram.Value value : known) {
            if (!value.pin().equals(pin) || !holds(value, node)) {
                continue;
            }
            return describe(value.type(), graph.memory().read(value.type(), value.register()));
        }
        return null;
    }

    /** The outputs of a node that have a value to show now, by pin. */
    public Map<String, String> values(Node node) {
        Map<String, String> shown = new LinkedHashMap<>();
        List<RigProgram.Value> known = values.get(node);
        if (known != null) {
            for (RigProgram.Value value : known) {
                if (!shown.containsKey(value.pin())) {
                    String text = value(node, value.pin());
                    if (text != null) {
                        shown.put(value.pin(), text);
                    }
                }
            }
        }
        return shown;
    }

    /** Whether the register a value is said to be in holds it now: whether what writes it has run. */
    private boolean holds(RigProgram.Value value, Node node) {
        if (value.instruction() == RigProgram.Value.CONSTANT) {
            return true;
        }
        if (value.instruction() == RigProgram.Value.WHEN_ITS_NODE_RAN) {
            return ran(node);
        }
        return value.instruction() >= 0 && value.instruction() < frameRuns.length && frameRuns[value.instruction()] > 0;
    }

    /** A value as a line of text a person reads; null for none. */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static String describe(RigType<?> type, @Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof RigArray array) {
            StringBuilder text = new StringBuilder("[" + array.size() + "]");
            RigType element = array.elementType();
            for (int i = 0; i < Math.min(array.size(), 4); i++) {
                Object each =
                        switch (element.lane()) {
                            case FLOAT -> array.getFloat(i);
                            case INT ->
                                element == RigType.BOOL
                                        ? (Object) (array.getInt(i) != 0)
                                        : element.isEnum() ? enumOf(element, array.getInt(i)) : array.getInt(i);
                            default -> array.get(i);
                        };
                String shown = each == null ? null : describe(element, each);
                text.append(i == 0 ? " " : ", ").append(shown == null ? "?" : shown);
            }
            return array.size() > 4 ? text + ", …" : text.toString();
        }
        if (value instanceof Float number) {
            return trim(number);
        }
        if (type.hasText()) {
            try {
                return ((RigType) type).format(value);
            } catch (RuntimeException e) {
                // a value of another class than the type's: said as it is
            }
        }
        return String.valueOf(value);
    }

    @Nullable
    private static Object enumOf(RigType<?> type, int ordinal) {
        Object[] constants = type.constants();
        return ordinal >= 0 && ordinal < constants.length ? constants[ordinal] : null;
    }

    /** A number to four places, without the zeros that say nothing. */
    private static String trim(float number) {
        if (Float.isNaN(number) || Float.isInfinite(number)) {
            return String.valueOf(number);
        }
        String text = String.format(Locale.ROOT, "%.4f", number);
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && text.charAt(end - 1) == '.') {
            end--;
        }
        text = text.substring(0, end);
        return text.equals("-0") ? "0" : text;
    }

    // ------------------------------------------------------------------------------------------------- messages

    /** What the rig has said since its messages were last cleared, each with the node it was said from. */
    public List<Said> said() {
        ControlRig watched = rig;
        List<Said> list = new ArrayList<>();
        if (watched == null) {
            return list;
        }
        List<RigContext.Message> messages = watched.context().messages();
        for (int i = 0, n = messages.size(); i < n; i++) {
            RigContext.Message message = messages.get(i);
            int pc = message.instruction();
            list.add(new Said(
                    message.severity(),
                    message.event(),
                    message.text(),
                    pc >= 0 && pc < nodeOf.length && nodeOf[pc] >= 0 ? nodes.get(nodeOf[pc]) : null));
        }
        return list;
    }

    /**
     * The node of the graph itself that leads to a node: itself, or for one inside a function the node that calls
     * it. -1 for a node the program has nothing for.
     */
    public int callerOf(Node node) {
        RigGraphLogic graph = logic();
        Integer index = indexOf.get(node);
        return graph == null || index == null ? -1 : graph.program().instructionNode(firstInstruction[index]);
    }
}
