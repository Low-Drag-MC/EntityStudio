package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>The Statistics tab's lines</b> — Unreal's {@code UStateTree::CalculateEstimatedMemoryUsage} ({@code StateTree.cpp:1357-1572})
 * as its tab prints it ({@code StateTreeEditorModeToolkit.cpp:589-619}), counts without the memory (doc 52 §3.6, §3.9): State
 * Tree Max, Evaluators, GlobalTask, Shared Data, then a state's line for each top state and each linked subtree. Nothing until a
 * compile has made a tree that can run (Unreal's text is empty then).
 */
public final class StateTreeEditorStatistics {

    private StateTreeEditorStatistics() {
    }

    /** What a line counts — Unreal's names, which the tab translates. */
    public enum Kind {
        TREE_MAX, EVALUATORS, GLOBAL_TASKS, SHARED_DATA, STATE
    }

    /** One line: what it counts, the state's name for a {@link Kind#STATE} line ({@code ""} otherwise), and how many. */
    public record Line(Kind kind, String state, int nodes) {
    }

    /**
     * The lines for {@code compiled}:
     * <ul>
     *     <li>State Tree Max — what one run holds at most: the tree's own state, its evaluators and global tasks, and the
     *     heaviest state line with the linked subtrees under it;</li>
     *     <li>Evaluators, GlobalTask — how many there are;</li>
     *     <li>Shared Data — always 0: Unreal 5.8 gives conditions, considerations and property functions evaluation-scope data
     *     ({@code StateTreeCompiler.cpp:76-95}), as this runtime does, so nothing is shared;</li>
     *     <li>State &lt;name&gt; — a compiled top state (a subtree is one wherever it sits, {@code StateTreeCompiler.cpp:829-846}),
     *     in the order Unreal's walk first needs it — a linked subtree's at the first state linking to it: its tasks (once —
     *     Unreal counts them twice), one for its parameters (every state's are instance data,
     *     {@code StateTreeCompiler.cpp:1162-1175}), and its heaviest child's, down the tree. Unreal picks the heaviest child by
     *     memory; here by nodes. A subtree linked from under a top state is not in that state's line — only in State Tree Max
     *     ({@code StateTree.cpp:1471-1482}).</li>
     * </ul>
     * Unreal's Instance Overhead (memory only) and Extensions (none here) are left out.
     */
    public static List<Line> lines(@Nullable StateTree compiled) {
        if (compiled == null || !compiled.isReadyToRun() || compiled.states.length == 0) {
            return List.of();
        }
        StateTreeCompactState[] states = compiled.states;
        // a state's nodes and its heaviest child's — children come after their parent
        int[] rolled = new int[states.length];
        for (int i = states.length - 1; i >= 0; i--) {
            int child = 0;
            for (int at = states[i].childrenBegin; at < states[i].childrenEnd; at = states[at].childrenEnd) {
                child = Math.max(child, rolled[at]);
            }
            rolled[i] = states[i].tasksNum + (states[i].parameters != null ? 1 : 0) + child;
        }
        // a line for each state the walk needs, in that order, with the linked subtrees hidden under it (StateTree.cpp:1386-1421)
        Map<Integer, Integer> linked = new LinkedHashMap<>();
        List<int[]> links = new ArrayList<>();
        for (int i = 0; i < states.length; i++) {
            int top = i;
            while (StateTreeStateHandle.isValid(states[top].parent)) {
                top = states[top].parent;
            }
            linked.putIfAbsent(top, 0);
            if (states[i].type == StateType.LINKED && StateTreeStateHandle.isValid(states[i].linkedState)) {
                linked.putIfAbsent(states[i].linkedState, 0);
                links.add(new int[]{top, states[i].linkedState});
            }
        }
        // the heaviest link of a top state, last link first (StateTree.cpp:1471-1482)
        for (int k = links.size() - 1; k >= 0; k--) {
            int[] link = links.get(k);
            linked.put(link[0], Math.max(linked.get(link[0]), rolled[link[1]] + linked.get(link[1])));
        }
        List<Line> stateLines = new ArrayList<>();
        int heaviest = 0;
        for (Map.Entry<Integer, Integer> line : linked.entrySet()) {
            stateLines.add(new Line(Kind.STATE, states[line.getKey()].name, rolled[line.getKey()]));
            heaviest = Math.max(heaviest, rolled[line.getKey()] + line.getValue());
        }
        List<Line> out = new ArrayList<>();
        out.add(new Line(Kind.TREE_MAX, "", 1 + compiled.evaluatorsNum + compiled.globalTasksNum + heaviest));
        out.add(new Line(Kind.EVALUATORS, "", compiled.evaluatorsNum));
        out.add(new Line(Kind.GLOBAL_TASKS, "", compiled.globalTasksNum));
        out.add(new Line(Kind.SHARED_DATA, "", 0));
        out.addAll(stateLines);
        return out;
    }
}
