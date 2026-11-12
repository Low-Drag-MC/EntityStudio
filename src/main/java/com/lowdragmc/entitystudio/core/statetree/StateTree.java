package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A compiled state tree</b> — Unreal's {@code UStateTree} ({@code StateTree.h:133}): the states, transitions and nodes laid
 * out flat by {@link StateTreeCompiler}, their default data, the bindings and the schema. Shared by every entity that runs
 * it, so nothing in it changes once {@link #link} has run; per-run data lives in a {@link StateTreeInstanceData}.
 *
 * <p>Nodes are laid out evaluators, global tasks, every state's tasks in state order, then each state's enter conditions and
 * its transitions' conditions, then considerations (doc 52 research A.1) — so along any root-to-leaf path a deeper state's
 * tasks have larger indices, which the runtime's {@code activeNodeIndex} relies on. The property functions bound into a group's
 * nodes come right after the group, a state's parameters' just before its tasks ({@link #globalInstanceIndex}).
 */
public final class StateTree {

    final StateTreeSchema schema;
    final StateTreeCompactState[] states;
    final StateTreeCompactTransition[] transitions;
    final StateTreeNodeBase[] nodes;
    /** Per node: its instance data's defaults, or null. */
    final Object[] defaultInstanceData;
    /** Per node: its execution runtime data's defaults, or null. */
    final Object[] defaultRuntimeData;
    /** The root state of each frame — every parentless state. */
    final int[] frameRoots;
    /** How many mask words each frame needs. */
    final int[] frameNumMasks;

    final int evaluatorsBegin;
    final int evaluatorsNum;
    final int globalTasksBegin;
    final int globalTasksNum;
    final StateTreeTasksStatus.Mask globalTasksMask;
    final StateTreePropertyBag defaultParameters;
    final StateTreePropertyBindings bindings;

    int stateSelectionRules;
    boolean scheduledTickAllowed;
    boolean hasGlobalTransitionTasks;
    boolean hasGlobalTickTasks;
    boolean hasGlobalTickTasksOnlyOnEvents;
    boolean cachedRequestGlobalTick;
    boolean cachedRequestGlobalTickOnlyOnEvents;
    private final List<StateTreeLinker.ExternalDataDesc> externalData = new ArrayList<>();
    /** Where the trees its Linked Asset states name are found — the editor data's it was compiled from. */
    StateTreeAssets assets = StateTreeAssets.NONE;

    private boolean ready;
    /** What messages call it — Unreal's path name; the asset it was compiled from ({@link #setName}). */
    private volatile String name = "StateTree";
    /** Editor id → compiled index, for the debugger and the editor (Unreal's {@code IDToStateMappings} and the like). */
    final Map<UUID, Integer> idToState = new HashMap<>();

    final Map<UUID, Integer> idToNode = new HashMap<>();
    final Map<UUID, Integer> idToTransition = new HashMap<>();

    StateTree(
            StateTreeSchema schema,
            StateTreeCompactState[] states,
            StateTreeCompactTransition[] transitions,
            StateTreeNodeBase[] nodes,
            Object[] defaultInstanceData,
            Object[] defaultRuntimeData,
            int[] frameRoots,
            int[] frameNumMasks,
            int evaluatorsBegin,
            int evaluatorsNum,
            int globalTasksBegin,
            int globalTasksNum,
            StateTreeTasksStatus.Mask globalTasksMask,
            StateTreePropertyBag defaultParameters,
            StateTreePropertyBindings bindings) {
        this.schema = schema;
        this.states = states;
        this.transitions = transitions;
        this.nodes = nodes;
        this.defaultInstanceData = defaultInstanceData;
        this.defaultRuntimeData = defaultRuntimeData;
        this.frameRoots = frameRoots;
        this.frameNumMasks = frameNumMasks;
        this.evaluatorsBegin = evaluatorsBegin;
        this.evaluatorsNum = evaluatorsNum;
        this.globalTasksBegin = globalTasksBegin;
        this.globalTasksNum = globalTasksNum;
        this.globalTasksMask = globalTasksMask;
        this.defaultParameters = defaultParameters;
        this.bindings = bindings;
    }

    /** Names it for messages: whoever compiled it, before sharing it. */
    public void setName(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }

    /**
     * <b>Gets it ready to run</b> — Unreal's {@code Link} ({@code StateTree.cpp:783}): each node links the external data it
     * needs, the bindings' paths resolve, and the enabled tasks' flags are worked out ({@code UpdateRuntimeFlags},
     * {@code StateTree.cpp:919-1026}; the transitions' come from the compiler). False when a node or a binding cannot, or a
     * Linked or Linked Asset state's parameters are not what it links.
     */
    public boolean link(StateTreeLog log) {
        externalData.clear();
        StateTreeLinker linker = new StateTreeLinker(externalData);
        for (StateTreeNodeBase node : nodes) {
            if (node != null && !node.link(linker)) {
                log.error("node " + node + " failed to link.");
                ready = false;
                return false;
            }
        }
        if (!linker.ok()) {
            ready = false;
            return false;
        }
        if (!bindings.resolvePaths()) {
            log.error("the bindings of " + this + " do not resolve.");
            ready = false;
            return false;
        }
        // StateTree.cpp:1138-1171: a Linked state's parameters are its subtree's, a Linked Asset state's its asset's
        // root
        // parameters as compiled now — the same struct
        for (StateTreeCompactState state : states) {
            if (state.type == StateTreeTypes.StateType.LINKED && StateTreeStateHandle.isValid(state.linkedState)) {
                StateTreeCompactState linked = states[state.linkedState];
                if (state.parameters == null
                        || linked.parameters == null
                        || !state.parameters.sameStruct(linked.parameters)) {
                    log.error(this + ": The parameters on state '" + state.name + "' does not match the linked state "
                            + "parameters in state '" + linked.name + "'. Please recompile the StateTree asset.");
                    ready = false;
                    return false;
                }
            } else if (state.type == StateTreeTypes.StateType.LINKED_ASSET) {
                // an asset not found is Unreal's null pointer: nothing to check
                StateTree asset = linkedAsset(state);
                if (asset != null
                        && (state.parameters == null || !state.parameters.sameStruct(asset.defaultParameters))) {
                    log.error(this + ": The parameters on state '" + state.name + "' does not match the linked asset "
                            + "parameters '" + asset + "'. Please recompile the StateTree asset.");
                    ready = false;
                    return false;
                }
            }
        }
        stateSelectionRules = schema.stateSelectionRules();
        scheduledTickAllowed = schema.isScheduledTickAllowed();
        updateRuntimeFlags();
        ready = true;
        return true;
    }

    private void updateRuntimeFlags() {
        for (StateTreeCompactState state : states) {
            state.hasTickTasks = false;
            state.hasTickTasksOnlyOnEvents = false;
            state.hasTransitionTasks = false;
            state.cachedRequestTick = false;
            state.cachedRequestTickOnlyOnEvents = false;
            for (int i = state.tasksBegin; i < state.tasksBegin + state.tasksNum; i++) {
                StateTreeTaskBase task = (StateTreeTaskBase) nodes[i];
                if (!task.taskEnabled) {
                    continue;
                }
                state.hasTickTasks |= task.shouldCallTick;
                state.hasTickTasksOnlyOnEvents |= task.shouldCallTickOnlyOnEvents;
                state.hasTransitionTasks |= task.shouldAffectTransitions;
                if (task.consideredForScheduling) {
                    state.cachedRequestTick |= task.shouldCallTick || task.shouldAffectTransitions;
                    state.cachedRequestTickOnlyOnEvents |= task.shouldCallTickOnlyOnEvents;
                }
            }
        }
        hasGlobalTickTasks = false;
        hasGlobalTickTasksOnlyOnEvents = false;
        hasGlobalTransitionTasks = false;
        cachedRequestGlobalTick = false;
        cachedRequestGlobalTickOnlyOnEvents = false;
        for (int i = globalTasksBegin; i < globalTasksBegin + globalTasksNum; i++) {
            StateTreeTaskBase task = (StateTreeTaskBase) nodes[i];
            if (!task.taskEnabled) {
                continue;
            }
            hasGlobalTickTasks |= task.shouldCallTick;
            hasGlobalTickTasksOnlyOnEvents |= task.shouldCallTickOnlyOnEvents;
            hasGlobalTransitionTasks |= task.shouldAffectTransitions;
            if (task.consideredForScheduling) {
                cachedRequestGlobalTick |= task.shouldCallTick || task.shouldAffectTransitions;
                cachedRequestGlobalTickOnlyOnEvents |= task.shouldCallTickOnlyOnEvents;
            }
        }
    }

    /** Unreal's {@code ShouldTickGlobalTasks} ({@code StateTree.h:323-326}). */
    boolean shouldTickGlobalTasks(boolean hasEvents) {
        return hasGlobalTickTasks || (hasEvents && hasGlobalTickTasksOnlyOnEvents);
    }

    /** Unreal's {@code DoesRequestTickGlobalTasks} ({@code StateTree.h:317-320}). */
    boolean doesRequestTickGlobalTasks(boolean hasEvents) {
        return cachedRequestGlobalTick || (hasEvents && cachedRequestGlobalTickOnlyOnEvents);
    }

    /** Linked and ready to run, with a state at least — Unreal's {@code IsReadyToRun} ({@code StateTree.cpp:48-59}). */
    public boolean isReadyToRun() {
        return states.length > 0 && ready;
    }

    /**
     * Unreal's {@code HasCompatibleContextData} ({@code StateTree.cpp:245-264}): {@code other} — the tree a run started with —
     * hands this one the context it needs: as many items, each of {@code other}'s the same class as this one's or a subclass.
     */
    public boolean hasCompatibleContextData(StateTree other) {
        List<StateTreeSchema.ContextDataDesc> mine = schema.contextData();
        List<StateTreeSchema.ContextDataDesc> theirs = other.schema.contextData();
        if (mine.size() != theirs.size()) {
            return false;
        }
        for (int i = 0; i < mine.size(); i++) {
            if (theirs.get(i).type() == null
                    || !mine.get(i).type().isAssignableFrom(theirs.get(i).type())) {
                return false;
            }
        }
        return true;
    }

    /**
     * The tree a Linked Asset state of this one links, as its asset compiles now — Unreal's {@code LinkedAsset}, a live
     * pointer: null when it names none, or its asset is not found ({@link StateTreeAssets}).
     */
    @Nullable
    StateTree linkedAsset(StateTreeCompactState state) {
        return state.linkedAsset == null ? null : assets.get(state.linkedAsset);
    }

    public StateTreeSchema schema() {
        return schema;
    }

    public int numStates() {
        return states.length;
    }

    public StateTreeCompactState state(int handle) {
        return states[handle];
    }

    public int numTransitions() {
        return transitions.length;
    }

    public StateTreeCompactTransition transition(int index) {
        return transitions[index];
    }

    public int numNodes() {
        return nodes.length;
    }

    public StateTreeNodeBase node(int index) {
        return nodes[index];
    }

    /** Unreal's {@code GetDefaultParameters}: a run's global parameters unless given others. Copy, don't change. */
    public StateTreePropertyBag defaultParameters() {
        return defaultParameters;
    }

    public StateTreePropertyBindings bindings() {
        return bindings;
    }

    public List<StateTreeLinker.ExternalDataDesc> externalData() {
        return Collections.unmodifiableList(externalData);
    }

    public int stateSelectionRules() {
        return stateSelectionRules;
    }

    public boolean isScheduledTickAllowed() {
        return scheduledTickAllowed;
    }

    /** The handle of the state an editor state compiled to, or invalid. */
    public int stateHandleOf(UUID editorStateId) {
        return idToState.getOrDefault(editorStateId, StateTreeStateHandle.INVALID);
    }

    /** The index of the node an editor node compiled to, or -1. */
    public int nodeIndexOf(UUID editorNodeId) {
        return idToNode.getOrDefault(editorNodeId, -1);
    }

    /** The index of the transition an editor transition compiled to, or -1. */
    public int transitionIndexOf(UUID editorTransitionId) {
        return idToTransition.getOrDefault(editorTransitionId, -1);
    }

    /**
     * The other way round, made the first time it is asked — what the debugger names a state, a node and a transition by:
     * Unreal looks its {@code IDToStateMappings} and the like up by index for the same.
     */
    @Nullable
    private volatile UUID[][] idsByIndex;

    /** The editor id of the state {@code handle}, or null. */
    @Nullable
    public UUID stateIdOf(int handle) {
        return idAt(ids()[0], handle);
    }

    /** The editor id of the node at {@code index}, or null. */
    @Nullable
    public UUID nodeIdOf(int index) {
        return idAt(ids()[1], index);
    }

    /** The editor id of the transition at {@code index}, or null. */
    @Nullable
    public UUID transitionIdOf(int index) {
        return idAt(ids()[2], index);
    }

    @Nullable
    private static UUID idAt(UUID[] ids, int index) {
        return index >= 0 && index < ids.length ? ids[index] : null;
    }

    private UUID[][] ids() {
        UUID[][] made = idsByIndex;
        if (made == null) {
            made = new UUID[][] {
                byIndex(idToState, states.length),
                byIndex(idToNode, nodes.length),
                byIndex(idToTransition, transitions.length)
            };
            idsByIndex = made;
        }
        return made;
    }

    private static UUID[] byIndex(Map<UUID, Integer> map, int length) {
        UUID[] ids = new UUID[length];
        for (Map.Entry<UUID, Integer> entry : map.entrySet()) {
            int index = entry.getValue();
            if (index >= 0 && index < length) {
                ids[index] = entry.getKey();
            }
        }
        return ids;
    }

    /**
     * The state with this tag, matched exactly or hierarchically — Unreal's {@code GetStateHandleFromGameplayTag}
     * ({@code StateTree.cpp:100-150}): breadth first, each level in order.
     */
    public int findStateByTag(GameplayTag tag, boolean exact) {
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int root = 0; root < states.length; root = states[root].childrenEnd) {
            queue.add(root);
        }
        while (!queue.isEmpty()) {
            int handle = queue.poll();
            StateTreeCompactState state = states[handle];
            if (exact ? state.tag.matchesExact(tag) : state.tag.matches(tag)) {
                return handle;
            }
            for (int child = state.childrenBegin; child < state.childrenEnd; child = states[child].childrenEnd) {
                queue.add(child);
            }
        }
        return StateTreeStateHandle.INVALID;
    }

    int frameIndexOfRoot(int rootState) {
        for (int i = 0; i < frameRoots.length; i++) {
            if (frameRoots[i] == rootState) {
                return i;
            }
        }
        return -1;
    }

    int globalTasksEnd() {
        return globalTasksBegin + globalTasksNum;
    }

    int evaluatorsEnd() {
        return evaluatorsBegin + evaluatorsNum;
    }

    /** Whether node {@code nodeIndex} is an evaluator or a global task — not a property function between them. */
    boolean isGlobalNode(int nodeIndex) {
        return (nodeIndex >= evaluatorsBegin && nodeIndex < evaluatorsEnd())
                || (nodeIndex >= globalTasksBegin && nodeIndex < globalTasksEnd());
    }

    /**
     * Where a global node's data is among a frame's globals ({@code globalInstances}) — Unreal's {@code GlobalInstanceData}
     * index: the evaluators', then the global tasks'. The evaluators' property functions come between them in the nodes
     * ({@code StateTreeCompiler.cpp:1041-1049}) and keep no data there: theirs is made for each run of them.
     */
    int globalInstanceIndex(int nodeIndex) {
        return nodeIndex < evaluatorsEnd() ? nodeIndex - evaluatorsBegin : evaluatorsNum + nodeIndex - globalTasksBegin;
    }

    /** The node whose data is at {@code globalInstanceIndex} among a frame's globals. */
    int globalNodeIndex(int globalInstanceIndex) {
        return globalInstanceIndex < evaluatorsNum
                ? evaluatorsBegin + globalInstanceIndex
                : globalTasksBegin + globalInstanceIndex - evaluatorsNum;
    }
}
