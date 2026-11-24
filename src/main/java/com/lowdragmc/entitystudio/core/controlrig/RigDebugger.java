package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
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
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;

/**
 * Watches one rig run, for an editor or a debugger: how long each node of its graph takes and how often it runs,
 * the value each node gave, which node something the rig said was said from, and stopping the rig after a node and
 * stepping on from there.
 *
 * <p>It is the executor's own watching ({@link RigVmDebug}) told in the graph's terms: the executor counts and
 * times instructions and stops at one, and a person looks at nodes. A node is named by the function whose body it
 * is in and its id there ({@link Node}), which is how the program's symbols name it.
 *
 * <p>Used so: {@link #attach} to a rig, then {@link #sample} once after each of the rig's evaluations, and read. A
 * rig whose logic is not a graph (one written in Java) can be attached to and says nothing: there are no nodes.
 *
 * <p>A stop is after a node: the node has run, and nothing after it. Stopping keeps nothing of a run. The rig is
 * run from the top every frame and stops at the same place, so what it holds while stopped is what it held when
 * the node had just run, and what it shows is the rig as far as that node; a step is the stop moved on by a node.
 * A rig that is stopped runs no event after the one it stopped in.
 *
 * <p>One node of a graph may be compiled several times over: a node that only gives a value, once in each block
 * that reads it; a node of a function, once for each call of the function. What is said of the node is said of all
 * of them together (its runs, its time), a stop after it is after whichever of them runs first in the frame, and a
 * value of it is the value of one of them that ran.
 *
 * <p>Not safe to read while the rig is being evaluated on another thread: whoever uses this has the rig evaluated
 * on the thread that reads. A frame's sampling allocates nothing.
 *
 * @implNote Unreal's Preview Here and Step Forwards ({@code RigVMEditorAsset.cpp:970-1180}), its per-node profiling
 *     averaged over a number of frames ({@code RigVMEdGraphNode.cpp:2389-2425}; 64 by default,
 *     {@code RigVMEditorAsset.cpp:95}) and its node run counts. As there, the node chosen is the last that runs
 *     ({@code SetEarlyExitInstruction}'s {@code InNodeToExitEarlyAfter}). Three things are done otherwise. Unreal
 *     stops after the last of the node's first run of consecutive instructions, which a node that calls a function
 *     with a branch in it may never reach; here the stop is on leaving the node's instructions, whichever way.
 *     Unreal steps by the instruction; here a step runs a node whole, since a node is several instructions and a
 *     step that stays on the node it was on looks like nothing happened. And Unreal offers it on nodes that are
 *     steps only ({@code TogglePreviewHere}'s {@code IsMutable}, {@code :1092}); here on any node that runs, a node
 *     that only gives a value among them.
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

    /**
     * Something the rig said while it ran, and the node it was said from when that is known.
     *
     * @param callers for something said from inside a function, the nodes that call the way there, outermost first
     */
    public record Said(
            RigContext.Severity severity, String event, String text, @Nullable Node node, List<Node> callers) {}

    /**
     * A node that time goes on.
     *
     * @param label what its work is called: the instruction of it that takes longest, which for a node of the
     *              library is the library's name for it
     */
    public record Hot(Node node, String label, long runs, double averageNanos) {}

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

    // ---- the program's nodes
    /**
     * The nodes the program has something for: those it has instructions for, and after them the nodes that call a
     * function, which have none of their own (a function is compiled into each place that calls it) and are
     * credited with all that runs inside the call. For each instruction, which node it is for (-1: nobody's).
     */
    private final List<Node> nodes = new ArrayList<>();

    private final Map<Node, Integer> indexOf = new HashMap<>();
    private int[] nodeOf = new int[0];
    /** How many of {@link #nodes} have instructions of their own: those come first, the calling nodes after. */
    private int ownNodes;
    /** For a node with instructions, the first of them; for a calling node, the first compiled inside a call of it. */
    private int[] firstInstruction = new int[0];

    // ---- the compilings of each node: see the class comment
    /** For each instruction of a node, which compiling of the node it is of, numbered from nothing. */
    private int[] compilingOf = new int[0];

    private int[] compilingNode = new int[0];
    private int[] compilingFirst = new int[0];
    private int[] compilingLast = new int[0];
    /** Whether a compiling is of a step: its instructions run together. One of a value has its inputs in among them. */
    private boolean[] compilingOfStep = new boolean[0];
    /** The compilings by node and by the compiler's number for the compiling ({@link RigProgram#instructionCopy}). */
    private final Map<Long, Integer> compilingByCopy = new HashMap<>();

    private long[] compilingRuns = new long[0];

    // ---- the calls
    /** For each instruction, the calls it runs inside, innermost first: indices into the program's frames. */
    private int[][] framesOf = new int[0][];

    /** For each call the program has: its calling node, and the first and last instruction compiled inside it. */
    private int[] frameNode = new int[0];

    private int[] frameFirst = new int[0];
    private int[] frameLast = new int[0];
    private boolean[] frameRan = new boolean[0];
    private static final int[] NO_FRAMES = new int[0];

    /**
     * A function's entry and return, which nothing is compiled for: each with every call of its function. One has
     * run when any of those has.
     */
    private final Map<Node, int[]> endFrames = new HashMap<>();

    /** The entries among {@link #endFrames}: a stop at one is before the function begins, not after it ends. */
    private final Map<Node, Boolean> endIsEntry = new HashMap<>();

    /** The graph's events: for each event's node, the instruction the event starts at. */
    private final Map<Node, Integer> eventEntry = new HashMap<>();

    private final Map<Node, List<RigProgram.Value>> values = new HashMap<>();

    private final Map<Node, List<RigProgram.State>> states = new HashMap<>();

    /** The frame of the rig's last sampled: see {@link RigVmDebug#frames}. */
    private long sampledFrame = -1;

    // ---- the frame last sampled, by instruction and by node
    private long[] frameRuns = new long[0];
    private long[] nodeRuns = new long[0];
    private long[] nodeNanos = new long[0];
    private boolean[] ranInside = new boolean[0];
    // ---- the last frames: a ring of each instruction's time, and the sums by instruction and by node
    private long[][] history = new long[0][];
    private long[] historySum = new long[0];
    private long[] nodeHistorySum = new long[0];
    private int historyAt;
    private int historyLength;

    // ---- stopping
    private boolean halted;
    private int haltedAfter = -1;
    private int haltedBefore = -1;
    private boolean stepping;
    /** The compiling a step is running whole, or -1 for a step with no node to run. */
    private int steppingThrough = -1;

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
        compilingOf = new int[count];
        List<Integer> firsts = new ArrayList<>();
        List<Integer> compilingNodes = new ArrayList<>();
        List<Integer> compilingFirsts = new ArrayList<>();
        List<Integer> compilingLasts = new ArrayList<>();
        List<Boolean> compilingSteps = new ArrayList<>();
        for (int pc = 0; pc < count; pc++) {
            int inner = program.instructionInner(pc);
            if (inner < 0) {
                nodeOf[pc] = -1;
                compilingOf[pc] = -1;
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
            long key = ((long) index << 32) | (program.instructionCopy(pc) & 0xFFFFFFFFL);
            Integer compiling = compilingByCopy.get(key);
            if (compiling == null) {
                compiling = compilingNodes.size();
                compilingByCopy.put(key, compiling);
                compilingNodes.add(index);
                compilingFirsts.add(pc);
                compilingLasts.add(pc);
                compilingSteps.add(program.instructionOfStep(pc));
            }
            compilingLasts.set(compiling, pc);
            compilingOf[pc] = compiling;
        }
        compilingNode = compilingNodes.stream().mapToInt(Integer::intValue).toArray();
        compilingFirst = compilingFirsts.stream().mapToInt(Integer::intValue).toArray();
        compilingLast = compilingLasts.stream().mapToInt(Integer::intValue).toArray();
        compilingOfStep = new boolean[compilingNode.length];
        for (int c = 0; c < compilingOfStep.length; c++) {
            compilingOfStep[c] = compilingSteps.get(c);
        }
        compilingRuns = new long[compilingNode.length];
        // the calls: each calling node after the nodes that have instructions
        ownNodes = nodes.size();
        List<RigProgram.Frame> frames = program.frames();
        frameNode = new int[frames.size()];
        frameFirst = new int[frames.size()];
        frameLast = new int[frames.size()];
        frameRan = new boolean[frames.size()];
        Arrays.fill(frameFirst, -1);
        Arrays.fill(frameLast, -1);
        for (int f = 0; f < frameNode.length; f++) {
            RigProgram.Frame frame = frames.get(f);
            Node caller = new Node(frame.function(), frame.node());
            Integer index = indexOf.get(caller);
            if (index == null) {
                index = nodes.size();
                nodes.add(caller);
                indexOf.put(caller, index);
                firsts.add(-1);
            }
            frameNode[f] = index;
        }
        framesOf = new int[count][];
        for (int pc = 0; pc < count; pc++) {
            int depth = 0;
            for (int f = program.instructionFrame(pc); f >= 0; f = frames.get(f).parent()) {
                depth++;
            }
            if (depth == 0) {
                framesOf[pc] = NO_FRAMES;
                continue;
            }
            int[] inside = new int[depth];
            int k = 0;
            for (int f = program.instructionFrame(pc); f >= 0; f = frames.get(f).parent()) {
                inside[k++] = f;
                frameLast[f] = pc;
                if (frameFirst[f] < 0) {
                    frameFirst[f] = pc;
                }
                if (firsts.get(frameNode[f]) < 0) {
                    firsts.set(frameNode[f], pc);
                }
            }
            framesOf[pc] = inside;
        }
        Map<Node, List<Integer>> ends = new HashMap<>();
        for (int f = 0; f < frameNode.length; f++) {
            RigProgram.Frame frame = frames.get(f);
            if (frame.entry() >= 0) {
                Node entry = new Node(frame.calls(), frame.entry());
                ends.computeIfAbsent(entry, n -> new ArrayList<>()).add(f);
                endIsEntry.put(entry, true);
            }
            if (frame.result() >= 0) {
                Node result = new Node(frame.calls(), frame.result());
                ends.computeIfAbsent(result, n -> new ArrayList<>()).add(f);
                endIsEntry.putIfAbsent(result, false);
            }
        }
        ends.forEach((end, calls) -> {
            // a function whose entry feeds a node straight may have instructions under the entry's own name
            if (!indexOf.containsKey(end)) {
                endFrames.put(end, calls.stream().mapToInt(Integer::intValue).toArray());
            }
        });
        for (RigProgram.Event event : program.eventNodes()) {
            eventEntry.put(new Node("", event.node()), event.entry());
        }
        firstInstruction = firsts.stream().mapToInt(Integer::intValue).toArray();
        for (RigProgram.Value value : program.values()) {
            values.computeIfAbsent(new Node(value.function(), value.inner()), n -> new ArrayList<>())
                    .add(value);
        }
        for (RigProgram.State state : program.states()) {
            states.computeIfAbsent(new Node(state.function(), state.inner()), n -> new ArrayList<>())
                    .add(state);
        }
        frameRuns = new long[count];
        nodeRuns = new long[nodes.size()];
        nodeNanos = new long[nodes.size()];
        ranInside = new boolean[nodes.size()];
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
        ownNodes = 0;
        firstInstruction = new int[0];
        compilingOf = new int[0];
        compilingNode = new int[0];
        compilingFirst = new int[0];
        compilingLast = new int[0];
        compilingOfStep = new boolean[0];
        compilingByCopy.clear();
        compilingRuns = new long[0];
        framesOf = new int[0][];
        frameNode = new int[0];
        frameFirst = new int[0];
        frameLast = new int[0];
        frameRan = new boolean[0];
        endFrames.clear();
        endIsEntry.clear();
        eventEntry.clear();
        values.clear();
        states.clear();
        sampledFrame = -1;
        frameRuns = new long[0];
        nodeRuns = new long[0];
        nodeNanos = new long[0];
        ranInside = new boolean[0];
        history = new long[0][];
        historySum = new long[0];
        nodeHistorySum = new long[0];
        historyAt = 0;
        historyLength = 0;
        halted = false;
        haltedAfter = -1;
        haltedBefore = -1;
        stepping = false;
        steppingThrough = -1;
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
     * Takes in what the rig's last evaluation did. After each evaluation; called again with none in between, it
     * changes nothing, so whoever draws more often than the rig runs may ask every time it draws.
     *
     * @return whether there was another evaluation to take in
     */
    public boolean sample() {
        RigVmDebug watching = debug;
        if (watching == null) {
            return false;
        }
        RigGraphLogic graph = logic();
        if (graph != null && graph.debug() != watching) {
            // a logic the rig came by some other way than starting over: watched from here on
            graph.setDebug(watching);
        }
        if (watching.frames() == sampledFrame) {
            return false;
        }
        sampledFrame = watching.frames();
        Arrays.fill(ranInside, false);
        Arrays.fill(frameRan, false);
        Arrays.fill(compilingRuns, 0L);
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
                // one compiling of a node ran as often as its busiest instruction: its copies and its call run
                // together
                int compiling = compilingOf[pc];
                if (runs > compilingRuns[compiling]) {
                    compilingRuns[compiling] = runs;
                }
                nodeNanos[node] += nanos;
            }
            // and all of it is the time of every call it is inside
            for (int frame : framesOf[pc]) {
                int caller = frameNode[frame];
                nodeHistorySum[caller] += change;
                nodeNanos[caller] += nanos;
                if (runs > 0) {
                    ranInside[caller] = true;
                    frameRan[frame] = true;
                }
            }
        }
        // and the node as often as all its compilings together: a function's node, once for each call of it
        for (int compiling = 0; compiling < compilingNode.length; compiling++) {
            nodeRuns[compilingNode[compiling]] += compilingRuns[compiling];
        }
        // A call ran as often as the first thing inside it did, each place it is compiled into taken together.
        for (int f = 0; f < frameNode.length; f++) {
            if (frameFirst[f] >= 0) {
                nodeRuns[frameNode[f]] += frameRuns[frameFirst[f]];
            }
        }
        for (int f = 0; f < frameNode.length; f++) {
            // its first instruction down a side of a branch not taken, and the rest of it run all the same
            int caller = frameNode[f];
            if (nodeRuns[caller] == 0 && ranInside[caller]) {
                nodeRuns[caller] = 1;
            }
        }
        historyAt = (historyAt + 1) % AVERAGE_FRAMES;
        historyLength = Math.min(historyLength + 1, AVERAGE_FRAMES);
        halted = watching.halted();
        haltedAfter = halted ? watching.haltedAfter() : -1;
        haltedBefore = halted ? watching.nextInstruction() : -1;
        if (halted) {
            position = watching.executed();
            if (stepping) {
                // the node the step set out to run, and the node it is in the middle of now if that is another: a
                // step onto a node that runs another event comes to rest inside that event, after its first node
                int running = haltedAfter >= 0 ? compilingOf[haltedAfter] : -1;
                if (haltedBefore >= 0 && (isWithin(steppingThrough, haltedBefore) || isWithin(running, haltedBefore))) {
                    // it has more of itself to run: on by one more instruction, next frame
                    watching.haltAfterInstructions = position + 1;
                } else {
                    // The step has run a node. Held there from now on by the instruction and which of its passes
                    // this was, which is the same place every frame whatever the frames run before it; a count of
                    // instructions is another place as soon as a branch before it goes the other way.
                    stepping = false;
                    steppingThrough = -1;
                    watching.haltAfterInstructions = -1;
                    if (haltedAfter >= 0) {
                        watching.haltAfter = haltedAfter;
                        watching.haltAfterVisits = (int) Math.max(0L, frameRuns[haltedAfter] - 1);
                    }
                }
            }
        } else if (stepping) {
            // stepped off the end: there is nothing further to stop at
            resume();
        }
        return true;
    }

    /**
     * Whether an instruction is part of one run of a compiling: one of a step's own instructions, which run
     * together; or, for a node that only gives a value, anything from its first instruction to its last, since
     * what it reads may be worked out in among its own (the two sides of an If are).
     */
    private boolean isWithin(int compiling, int instruction) {
        if (compiling < 0 || instruction < 0 || instruction >= compilingOf.length) {
            return false;
        }
        return compilingOfStep[compiling]
                ? compilingOf[instruction] == compiling
                : instruction >= compilingFirst[compiling] && instruction <= compilingLast[compiling];
    }

    /**
     * What a node did on the frame last sampled, and how long it takes on average. A node that calls a function
     * is given all that ran inside the call; a function's entry and return, which are no work, are given how often
     * the function was called and no time; an event is given how often it was begun.
     */
    public Stats stats(Node node) {
        Integer index = indexOf.get(node);
        Integer entry = eventEntry.get(node);
        if (index == null) {
            int[] calls = endFrames.get(node);
            if (calls == null) {
                return Stats.NONE;
            }
            long runs = 0;
            for (int call : calls) {
                runs += frameFirst[call] >= 0 ? frameRuns[frameFirst[call]] : 0;
            }
            return new Stats(runs, 0, 0);
        }
        return new Stats(
                entry != null && entry < frameRuns.length ? frameRuns[entry] : nodeRuns[index],
                nodeNanos[index],
                historyLength == 0 ? 0 : (double) nodeHistorySum[index] / historyLength);
    }

    /** Whether a node ran on the frame last sampled. */
    public boolean ran(Node node) {
        Integer entry = eventEntry.get(node);
        if (entry != null && entry < frameRuns.length) {
            // An event has run as soon as it has begun: its own instruction is the one it ends on. And it has
            // begun when the rig is stopped at it, with its first node still to run.
            return frameRuns[entry] > 0 || (halted && haltedBefore == entry);
        }
        Integer index = indexOf.get(node);
        if (index != null) {
            return nodeRuns[index] > 0;
        }
        int[] calls = endFrames.get(node);
        if (calls != null) {
            boolean isEntry = Boolean.TRUE.equals(endIsEntry.get(node));
            for (int call : calls) {
                // a function's entry likewise, for a rig stopped at it
                if (frameRan[call] || (isEntry && halted && haltedBefore >= 0 && haltedBefore == frameFirst[call])) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the program has anything for a node: one it has nothing for takes no part in what runs. */
    public boolean knows(Node node) {
        return indexOf.containsKey(node) || endFrames.containsKey(node);
    }

    /**
     * Whether a node was worked out once and for all when the graph was compiled: its inputs were all typed, so
     * there is nothing of it to run, and what it gives is there whether anything runs or not.
     */
    public boolean isFolded(Node node) {
        if (indexOf.containsKey(node) || endFrames.containsKey(node)) {
            return false;
        }
        List<RigProgram.Value> known = values.get(node);
        if (known == null || known.isEmpty()) {
            return false;
        }
        for (RigProgram.Value value : known) {
            if (value.instruction() != RigProgram.Value.CONSTANT) {
                return false;
            }
        }
        return true;
    }

    /** Whether a node is one that calls a function: its time is the time of everything inside the call. */
    public boolean isCall(Node node) {
        Integer index = indexOf.get(node);
        return index != null && index >= ownNodes;
    }

    /**
     * The most any one node takes a frame on average, for telling a slow one from a quick one. A node that calls
     * a function is not counted: it is as slow as what is inside it, which is counted.
     */
    public double slowestAverageNanos() {
        if (historyLength == 0) {
            return 0;
        }
        long most = 0;
        for (int index = 0; index < ownNodes; index++) {
            most = Math.max(most, nodeHistorySum[index]);
        }
        return (double) most / historyLength;
    }

    /**
     * The nodes the graph's time goes on, slowest first, {@code count} of them at most: for saying where a rig's
     * time goes without a graph to show it on. Nodes that call a function are left out, being as slow as what is
     * inside them, which is listed.
     */
    public List<Hot> hottest(int count) {
        List<Hot> hot = new ArrayList<>();
        RigGraphLogic graph = logic();
        if (graph == null || historyLength == 0) {
            return hot;
        }
        boolean[] taken = new boolean[ownNodes];
        for (int k = 0; k < count; k++) {
            int best = -1;
            for (int index = 0; index < ownNodes; index++) {
                if (!taken[index]
                        && nodeHistorySum[index] > 0
                        && (best < 0 || nodeHistorySum[index] > nodeHistorySum[best])) {
                    best = index;
                }
            }
            if (best < 0) {
                break;
            }
            taken[best] = true;
            int longest = firstInstruction[best];
            for (int pc = 0; pc < nodeOf.length; pc++) {
                if (nodeOf[pc] == best && historySum[pc] > historySum[longest]) {
                    longest = pc;
                }
            }
            hot.add(new Hot(
                    nodes.get(best),
                    graph.program().instructionLabel(longest),
                    nodeRuns[best],
                    (double) nodeHistorySum[best] / historyLength));
        }
        return hot;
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
     * Stops the rig after a node from the next frame on: it runs up to the node, the node runs, and nothing after
     * it does. The first time the node runs in the frame, whichever of its compilings that is. A node that calls a
     * function has run when the call has come back, by whichever way through the function. Three kinds of node
     * have nothing of their own to have run, and the stop is where they stand: at an event, before the event's
     * first node; at a function's entry, before the function's first; at its return, when the call has come back.
     *
     * <p>The rig puts itself together again at its next evaluation, so that a node of its construction is one it
     * comes to.
     *
     * @return false for a node there is nowhere to stop for (it takes no part in what runs)
     */
    public boolean runTo(Node node) {
        RigVmDebug watching = debug;
        if (watching == null) {
            return false;
        }
        boolean[] before = stopsBefore(node);
        boolean[] leaving = before == null ? oneRunOf(node) : null;
        if (before == null && leaving == null) {
            return false;
        }
        watching.haltBefore = before;
        watching.haltLeaving = leaving;
        watching.haltAfter = -1;
        watching.haltAfterInstructions = -1;
        stepping = false;
        steppingThrough = -1;
        constructAgain();
        return true;
    }

    /**
     * Has the rig put itself together again at its next evaluation. A rig does that once and then only solves, so
     * a stop asked for inside its construction would otherwise be somewhere it never comes to again.
     */
    private void constructAgain() {
        ControlRig watched = rig;
        if (watched != null) {
            watched.requestConstruction();
        }
    }

    /** Whether there is somewhere to stop for a node: what {@link #runTo} would answer, without asking for it. */
    public boolean canRunTo(Node node) {
        return debug != null && (stopsBefore(node) != null || oneRunOf(node) != null);
    }

    /**
     * For a node that stands where something begins (an event, a function's entry): the instructions that begin
     * it, flagged, for stopping before them. Null for any other node.
     */
    @Nullable
    private boolean[] stopsBefore(Node node) {
        Integer entry = eventEntry.get(node);
        if (entry != null) {
            if (entry >= nodeOf.length) {
                return null;
            }
            boolean[] before = new boolean[nodeOf.length];
            before[entry] = true;
            return before;
        }
        int[] calls = endFrames.get(node);
        if (calls == null || !Boolean.TRUE.equals(endIsEntry.get(node))) {
            return null;
        }
        boolean[] before = new boolean[nodeOf.length];
        boolean any = false;
        for (int call : calls) {
            if (frameFirst[call] >= 0) {
                before[frameFirst[call]] = true;
                any = true;
            }
        }
        return any ? before : null;
    }

    /**
     * The instructions that are a run of a node, flagged, for stopping on leaving them: every compiling of the
     * node, each as what runs together of it ({@link #isWithin}); for a node that calls a function, or a
     * function's return, every call, each as what was compiled inside it and what was worked out for it in among
     * that. Null for a node the program has nothing for.
     */
    @Nullable
    private boolean[] oneRunOf(Node node) {
        boolean[] run = new boolean[nodeOf.length];
        boolean any = false;
        Integer index = indexOf.get(node);
        if (index != null && index < ownNodes) {
            for (int compiling = 0; compiling < compilingNode.length; compiling++) {
                if (compilingNode[compiling] != index) {
                    continue;
                }
                for (int pc = compilingFirst[compiling]; pc <= compilingLast[compiling]; pc++) {
                    if (isWithin(compiling, pc)) {
                        run[pc] = true;
                        any = true;
                    }
                }
            }
            return any ? run : null;
        }
        RigGraphLogic graph = logic();
        if (graph == null) {
            return null;
        }
        RigProgram program = graph.program();
        int[] calls = index != null ? null : endFrames.get(node);
        for (int f = 0; f < frameNode.length; f++) {
            boolean ofNode = index != null ? frameNode[f] == index : calls != null && contains(calls, f);
            if (!ofNode || frameFirst[f] < 0) {
                continue;
            }
            for (int pc = frameFirst[f]; pc <= frameLast[f]; pc++) {
                // Compiled inside the call; or worked out for it where it is read, which is in among what is
                // inside it. Not a step of the graph that calls: where the call's own steps have ended and the
                // caller's go on, the call has come back, though something it gives is worked out further on.
                if (contains(framesOf[pc], f) || !program.instructionOfStep(pc)) {
                    run[pc] = true;
                    any = true;
                }
            }
        }
        return any ? run : null;
    }

    private static boolean contains(int[] all, int one) {
        for (int each : all) {
            if (each == one) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stops the rig after one instruction of its program, the first time it runs in the frame: finer than
     * {@link #runTo(Node)}, as a list of instructions offers it.
     */
    public boolean runToInstruction(int instruction) {
        RigVmDebug watching = debug;
        if (watching == null || instruction < 0 || instruction >= nodeOf.length) {
            return false;
        }
        watching.haltAfter = instruction;
        watching.haltAfterVisits = 0;
        watching.haltLeaving = null;
        watching.haltBefore = null;
        watching.haltAfterInstructions = -1;
        stepping = false;
        steppingThrough = -1;
        constructAgain();
        return true;
    }

    /** Runs the next node the rig would run, and stops after it. Only while {@link #isHalted}. */
    public void stepForwards() {
        RigVmDebug watching = debug;
        if (watching == null || !halted) {
            return;
        }
        stepping = true;
        // the node whose turn it is: the step runs all of this run of it
        steppingThrough = haltedBefore >= 0 && haltedBefore < compilingOf.length ? compilingOf[haltedBefore] : -1;
        watching.haltAfter = -1;
        watching.haltLeaving = null;
        watching.haltBefore = null;
        watching.haltAfterInstructions = position + 1;
    }

    /** Lets the rig run through again. */
    public void resume() {
        RigVmDebug watching = debug;
        if (watching != null) {
            watching.haltAfter = -1;
            watching.haltLeaving = null;
            watching.haltBefore = null;
            watching.haltAfterInstructions = -1;
        }
        stepping = false;
        steppingThrough = -1;
    }

    /**
     * Whether a step asked for is still under way: the stop is moved on an instruction a frame until a node has
     * run whole, and a node of several instructions takes as many frames.
     */
    public boolean isStepping() {
        return stepping;
    }

    /** Whether the rig is being stopped somewhere, whether or not the frame last sampled got that far. */
    public boolean isStopping() {
        RigVmDebug watching = debug;
        return watching != null
                && (watching.haltAfter >= 0
                        || watching.haltLeaving != null
                        || watching.haltBefore != null
                        || watching.haltAfterInstructions >= 0);
    }

    /** Whether the frame last sampled stopped partway. */
    public boolean isHalted() {
        return halted;
    }

    /**
     * The node the rig is stopped after: the last that ran. Null when it is not stopped, and when it is stopped
     * before anything has run. For a rig stopped after a node that calls a function this is the last node that ran
     * inside the function, and the calling node is on {@link #callStack}.
     */
    @Nullable
    public Node haltedNode() {
        return halted && haltedAfter >= 0 && haltedAfter < nodeOf.length && nodeOf[haltedAfter] >= 0
                ? nodes.get(nodeOf[haltedAfter])
                : null;
    }

    /** The instruction the rig is stopped after, the last that ran; or -1. */
    public int haltedInstruction() {
        return halted ? haltedAfter : -1;
    }

    /** The instruction a stopped rig would run next; -1 when it is not stopped, or stopped at an event's end. */
    public int nextInstruction() {
        return halted ? haltedBefore : -1;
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

    /**
     * What a node remembers from one run to the next, for a tool that shows what the node did: hands over each of the
     * node's states that ran on the frame last sampled, nothing for a node that did not run. A node inside a function
     * has one for each call of it, and only those of calls that ran are handed over; one inside a loop has one for
     * each turn it has been run in, and all of those are. They are the rig's own, to be read there and then and not
     * changed or kept.
     */
    public void states(Node node, Consumer<Object> each) {
        RigGraphLogic graph = logic();
        List<RigProgram.State> known = states.get(node);
        if (graph == null || known == null || !ran(node)) {
            return;
        }
        RigMemory memory = graph.memory();
        for (RigProgram.State state : known) {
            if (state.frame() >= 0 && (state.frame() >= frameRan.length || !frameRan[state.frame()])) {
                continue;
            }
            if (state.slot() >= 0) {
                for (int turn = 0, turns = memory.sliceCount(state.slot()); turn < turns; turn++) {
                    Object made = memory.sliceAt(state.slot(), turn);
                    if (made != null) {
                        each.accept(made);
                    }
                }
            } else if (state.register() >= 0 && state.register() < memory.o.length) {
                Object made = memory.o[state.register()];
                if (made != null) {
                    each.accept(made);
                }
            }
        }
    }

    /** Whether the register a value is said to be in holds it now: whether what writes it ran on this frame. */
    private boolean holds(RigProgram.Value value, Node node) {
        if (value.instruction() == RigProgram.Value.CONSTANT) {
            return true;
        }
        if (value.frame() >= 0) {
            // through one end of a call: there when that call ran, not when some other call of the function did
            return value.frame() < frameRan.length && frameRan[value.frame()];
        }
        if (value.copy() >= 0) {
            Integer index = indexOf.get(node);
            Integer compiling =
                    index == null ? null : compilingByCopy.get(((long) index << 32) | (value.copy() & 0xFFFFFFFFL));
            if (compiling != null) {
                // of this compiling of the node, by whichever of its instructions: an If has run when either of
                // its sides was copied out, and its last instruction is the copy of one of them only
                return compilingRuns[compiling] > 0;
            }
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
        // A value's own text is for writing it down exactly, every digit of it. Here it is for reading at a
        // glance, and beside a node: a few places.
        if (value instanceof Vector3fc v) {
            return "(" + trim(v.x()) + ", " + trim(v.y()) + ", " + trim(v.z()) + ")";
        }
        if (value instanceof Quaternionfc q) {
            return "(" + trim(q.x()) + ", " + trim(q.y()) + ", " + trim(q.z()) + ", " + trim(q.w()) + ")";
        }
        if (value instanceof Trs transform) {
            return describe(type, transform.translation) + " " + describe(type, transform.rotation) + " "
                    + describe(type, transform.scale);
        }
        if (type.hasText()) {
            try {
                return ((RigType) type).format(value);
            } catch (RuntimeException e) {
                // a value of another class than the type's: said as it is, below, if it has anything to say
            }
        }
        // A value with no text of its own (several settings bundled into one, a pose) has nothing to show here:
        // what Java calls the object is its class and where it is in memory, which says nothing of the rig.
        return value instanceof CharSequence
                        || value instanceof Number
                        || value instanceof Boolean
                        || value instanceof Enum
                ? String.valueOf(value)
                : null;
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
            boolean known = pc >= 0 && pc < nodeOf.length && nodeOf[pc] >= 0;
            list.add(new Said(
                    message.severity(),
                    message.event(),
                    message.text(),
                    known ? nodes.get(nodeOf[pc]) : null,
                    known ? callStack(pc) : List.of()));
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
        int first = -1;
        if (index != null) {
            first = firstInstruction[index];
        } else {
            int[] calls = endFrames.get(node);
            if (calls != null && calls.length > 0) {
                first = frameFirst[calls[0]];
            }
        }
        return graph == null || first < 0 ? -1 : graph.program().instructionNode(first);
    }

    /**
     * The calling nodes an instruction runs inside, outermost first: how execution came to be where it is, for a
     * rig stopped inside a function. Empty for an instruction of the graph itself.
     */
    public List<Node> callStack(int instruction) {
        List<Node> stack = new ArrayList<>();
        if (instruction >= 0 && instruction < framesOf.length) {
            int[] inside = framesOf[instruction];
            for (int k = inside.length - 1; k >= 0; k--) {
                stack.add(nodes.get(frameNode[inside[k]]));
            }
        }
        return stack;
    }
}
