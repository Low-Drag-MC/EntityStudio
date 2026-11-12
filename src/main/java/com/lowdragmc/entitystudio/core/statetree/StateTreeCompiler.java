package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ConditionEvaluationMode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ExpressionOperand;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionFallback;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionPriority;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Editor data in, a runnable tree out</b> — Unreal's {@code FStateTreeCompiler} ({@code StateTreeCompiler.cpp}), ported
 * in its order and with its messages, so a tree that compiles there compiles here and lays out the same:
 *
 * <ol>
 *   <li>context data and root parameters become binding sources;</li>
 *   <li>states, depth first, pre-order — the top states that are not subtrees first, then each {@link StateType#SUBTREE}
 *       state's tree; one frame per parentless state ({@code :812-986});</li>
 *   <li>evaluators, then global tasks, their bindings and the global completion mask ({@code :1015-1118});</li>
 *   <li>per state: parameters, the required event, tasks, completion mask, bindings ({@code :1120-1420});</li>
 *   <li>the property functions bound into a struct become nodes as its bindings are made: after the nodes of its group, or
 *       before a state's tasks for its parameters ({@code :1243-1266, :1864-2098});</li>
 *   <li>per state: enter conditions, then each transition — resolved, checked, its conditions ({@code :1422-1797});</li>
 *   <li>per state: considerations ({@code :1799-1862});</li>
 *   <li>link.</li>
 * </ol>
 *
 * <p>Nodes and their data are copied ({@link StateTreeStructs#copy}): the editor data keeps its own, as Unreal's does. One
 * compiler compiles once.
 */
public final class StateTreeCompiler {

    /** {@code StateTreeTasksStatus.h}: {@code MaxNumberOfTasksPerGroup}. */
    public static final int MAX_TASKS_PER_GROUP = 32;
    /** {@code StateTreeTypes.h}: {@code MaxExpressionIndent}. */
    public static final int MAX_EXPRESSION_INDENT = 4;
    /** Where a property function is in messages — Unreal's {@code PropertyFunctionStateName}. */
    static final String PROPERTY_FUNCTIONS = "Property Functions";

    private final StateTreeCompilerLog log;
    private boolean compiled;

    private StateTreeEditorData editorData;
    private StateTreeSchema schema;
    private final StateTreePropertyBindings bindings = new StateTreePropertyBindings();
    private StateTreePropertyBindingCompiler bindingsCompiler;

    private final List<StateTreeCompactState> states = new ArrayList<>();
    private final List<StateTreeCompactTransition> transitions = new ArrayList<>();
    private final List<StateTreeNodeBase> nodes = new ArrayList<>();
    private final List<Object> instanceTemplates = new ArrayList<>();
    private final List<Object> runtimeTemplates = new ArrayList<>();
    private final List<Integer> frameRoots = new ArrayList<>();
    private final List<Integer> frameMasks = new ArrayList<>();
    private final Map<Integer, Integer> stateToFrame = new HashMap<>();
    private final List<StateTreeEditorState> sourceStates = new ArrayList<>();
    private final List<String> statePaths = new ArrayList<>();
    private final Map<UUID, Integer> idToState = new HashMap<>();
    private final Map<UUID, Integer> idToNode = new HashMap<>();
    private final Map<UUID, Integer> idToTransition = new HashMap<>();
    /** Unreal's {@code IDToStructValue}: the value of each binding source that has one (not the context, not events). */
    private final Map<UUID, Object> structValues = new HashMap<>();

    private int globalTaskEndBit;
    private StateTreeTasksStatus.Mask globalTasksMask;
    private int evaluatorsBegin;
    private int evaluatorsNum;
    private int globalTasksBegin;
    private int globalTasksNum;
    /** The property functions being made, their own being made first — a file written by hand may bind one into itself. */
    private final Set<UUID> functionsInProgress = new HashSet<>();

    public StateTreeCompiler(StateTreeCompilerLog log) {
        this.log = log;
    }

    /** Compiles; null on failure (the log says why) — Unreal's {@code Compile} returning false. */
    @Nullable
    public StateTree compile(StateTreeEditorData data) {
        if (compiled) {
            log.error("", "Internal error. The compiler has already been executed. Create a new compiler instance.");
            return null;
        }
        compiled = true;
        editorData = data;
        if (data.schema == null) {
            log.error("", "Missing Schema. Please set valid schema in the State Tree Asset settings.");
            return null;
        }
        if (data.schema instanceof StateTreeUnknownSchema unknown) {
            log.error("", "The schema '" + unknown.typeId() + "' is not registered (missing schema).");
            return null;
        }
        if (!checkNodesKnown(data)) {
            return null;
        }
        schema = data.schema;
        bindingsCompiler = new StateTreePropertyBindingCompiler(bindings, log);

        // ---- Unreal's CompilePublic: the parameters (StateTreeCompiler.cpp:752-810) ----
        // the tree's own copy: what its bindings resolve against must not change when the editor's bag does
        StateTreePropertyBag rootParameters;
        try {
            rootParameters = data.rootParameters.copy();
        } catch (RuntimeException e) {
            log.error("Parameters", "Could not copy the parameters: " + e.getMessage());
            return null;
        }
        bindingsCompiler.addSourceStruct(new StateTreeBindableStructDesc(
                "Parameters",
                new StateTreePropertyAccess.BagLayout(rootParameters),
                StateTreeDataHandle.of(Source.GLOBAL_PARAMETER, 0),
                data.rootParametersId));
        structValues.put(data.rootParametersId, rootParameters);

        // ---- Unreal's CompileInternalImpl: the context data, then the rest (StateTreeCompiler.cpp:526-678) ----
        List<StateTreeSchema.ContextDataDesc> context = schema.contextData();
        for (int i = 0; i < context.size(); i++) {
            StateTreeSchema.ContextDataDesc desc = context.get(i);
            bindingsCompiler.addSourceStruct(new StateTreeBindableStructDesc(
                    desc.name(),
                    new StateTreePropertyAccess.ClassLayout(desc.type()),
                    StateTreeDataHandle.of(Source.CONTEXT, i),
                    desc.id()));
        }
        if (!createStates()
                || !createEvaluators()
                || !createGlobalTasks()
                || !createStateTasksAndParameters()
                || !createStateTransitions()
                || !createStateConsiderations()) {
            return null;
        }

        int[] roots = new int[frameRoots.size()];
        int[] masks = new int[frameMasks.size()];
        for (int i = 0; i < roots.length; i++) {
            roots[i] = frameRoots.get(i);
            masks[i] = frameMasks.get(i);
        }
        StateTree tree = new StateTree(
                schema,
                states.toArray(new StateTreeCompactState[0]),
                transitions.toArray(new StateTreeCompactTransition[0]),
                nodes.toArray(new StateTreeNodeBase[0]),
                instanceTemplates.toArray(),
                runtimeTemplates.toArray(),
                roots,
                masks,
                evaluatorsBegin,
                evaluatorsNum,
                globalTasksBegin,
                globalTasksNum,
                globalTasksMask,
                rootParameters,
                bindings);
        tree.idToState.putAll(idToState);
        tree.idToNode.putAll(idToNode);
        tree.idToTransition.putAll(idToTransition);
        // its Linked Asset states find their trees where its editor data did, at Link and each time they are entered
        tree.assets = data.assets;
        if (!tree.link(StateTreeLog.forCompiler(log))) {
            log.error("", "Unexpected failure to link the StateTree asset. See log for more info.");
            return null;
        }
        return tree;
    }

    /**
     * Refuses a tree holding a node whose type this build does not have ({@link StateTreeUnknownNode}) — Unreal's asset with a
     * missing node struct, which does not run ({@code StateTree.cpp:817}). Every such node is named, not just the first.
     */
    private boolean checkNodesKnown(StateTreeEditorData data) {
        List<StateTreeEditorNode<?>> all = new ArrayList<>(data.evaluators);
        all.addAll(data.globalTasks);
        data.forEachState(state -> {
            all.addAll(state.enterConditions);
            all.addAll(state.tasks);
            all.addAll(state.considerations);
            if (state.singleTask != null) {
                all.add(state.singleTask);
            }
            for (StateTreeEditorTransition transition : state.transitions) {
                if (transition != null) {
                    all.addAll(transition.conditions);
                }
            }
        });
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            all.add(binding.function());
        }
        boolean ok = true;
        for (StateTreeEditorNode<?> node : all) {
            if (node != null && node.getNode() instanceof StateTreeUnknownNode unknown) {
                log.error(node.getName(), "The node type '" + unknown.typeId() + "' is not registered (missing node).");
                ok = false;
            }
        }
        return ok;
    }

    // =====================================================================================================================
    // States
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:812-851}. */
    private boolean createStates() {
        for (StateTreeEditorState subTree : editorData.subTrees) {
            if (subTree != null && subTree.type != StateType.SUBTREE) {
                if (!createStateRecursive(subTree, StateTreeStateHandle.INVALID)) {
                    return false;
                }
            }
        }
        for (StateTreeEditorState subTree : editorData.subTrees) {
            if (subTree == null) {
                continue;
            }
            Deque<StateTreeEditorState> stack = new ArrayDeque<>();
            stack.push(subTree);
            while (!stack.isEmpty()) {
                StateTreeEditorState state = stack.pop();
                if (state.type == StateType.SUBTREE && !createStateRecursive(state, StateTreeStateHandle.INVALID)) {
                    return false;
                }
                // Unreal's TArray::Pop takes the last pushed, and Append pushes the children in order; an ArrayDeque
                // takes
                // no null, where Unreal's loop skips one
                for (StateTreeEditorState child : state.children) {
                    if (child != null) {
                        stack.push(child);
                    }
                }
            }
        }
        log.scopeState(null);
        return true;
    }

    /** {@code StateTreeCompiler.cpp:853-986}. */
    private boolean createStateRecursive(StateTreeEditorState state, int parent) {
        log.scopeState(state);
        String where = state.name;
        if ((state.type == StateType.LINKED_ASSET || state.type == StateType.LINKED) && !state.children.isEmpty()) {
            log.warning(
                    where,
                    "Linked State cannot have child states, because the state selection will enter to the "
                            + "linked state on activation.");
        }
        int handle = states.size();
        StateTreeCompactState compact = new StateTreeCompactState();
        states.add(compact);
        compact.name = state.name;
        compact.tag = state.tag;
        compact.parent = parent;
        compact.enabled = state.enabled;
        compact.checkPrerequisitesWhenActivatingChildDirectly = state.checkPrerequisitesWhenActivatingChildDirectly;
        compact.weight = state.weight;
        compact.hasCustomTickRate = state.hasCustomTickRate && schema.isScheduledTickAllowed();
        compact.customTickRate = Math.max(state.customTickRate, 0.0f);
        compact.copyParameterBindingsOnTick = state.copyParameterBindingsOnTick;
        if (compact.hasCustomTickRate && state.customTickRate < 0.0f) {
            log.warning(where, "The custom tick rate has to be greater than or equal to 0.");
        }
        compact.type = state.type;
        compact.selectionBehavior = state.selectionBehavior;

        if (!StateTreeStateHandle.isValid(parent)) {
            stateToFrame.put(handle, frameRoots.size());
            frameRoots.add(handle);
            frameMasks.add(0);
        } else {
            Integer parentFrame = stateToFrame.get(parent);
            if (parentFrame != null) {
                stateToFrame.put(handle, parentFrame);
            }
        }
        if (!schema.isStateTypeAllowed(compact.type)) {
            log.warning(where, "The State '" + compact.name + "' has a restricted type for the schema.");
            return false;
        }
        if (compact.type == StateType.LINKED || compact.type == StateType.LINKED_ASSET) {
            compact.selectionBehavior = SelectionBehavior.TRY_ENTER_STATE;
        } else if (!schema.isStateSelectionAllowed(compact.selectionBehavior)) {
            log.warning(where, "The State '" + compact.name + "' has a restricted selection behavior for the schema.");
            return false;
        }
        if (StateTreeEditorStructs.linkedAssetOverrideDisabled(editorData, state)) {
            compact.canOverrideLinkedAssetAtRuntime = false;
        }
        sourceStates.add(state);
        statePaths.add(state.path());
        idToState.put(state.id, handle);

        compact.childrenBegin = states.size();
        for (StateTreeEditorState child : state.children) {
            if (child != null && child.type != StateType.SUBTREE) {
                if (!createStateRecursive(child, handle)) {
                    return false;
                }
            }
        }
        compact.childrenEnd = states.size();
        return true;
    }

    // =====================================================================================================================
    // Global nodes
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:1015-1050}. */
    private boolean createEvaluators() {
        boolean ok = true;
        evaluatorsBegin = nodes.size();
        List<StateTreeEditorNode<?>> created = new ArrayList<>();
        for (StateTreeEditorNode<?> editorNode : editorData.evaluators) {
            if (editorNode == null || editorNode.getNode() == null) {
                continue;
            }
            int index = nodes.size();
            StateTreeBindableStructDesc desc =
                    createNode(null, editorNode, Source.EVALUATOR, StateTreeStateHandle.INVALID, "Global");
            if (desc == null) {
                ok = false;
                continue;
            }
            if (!(nodes.get(index) instanceof StateTreeEvaluatorBase)) {
                log.error(desc.name(), "The node is not an evaluator.");
                ok = false;
                continue;
            }
            created.add(editorNode);
        }
        evaluatorsNum = nodes.size() - evaluatorsBegin;
        return ok && createBindingsForNodes(created, evaluatorsBegin);
    }

    /** {@code StateTreeCompiler.cpp:1052-1118}. */
    private boolean createGlobalTasks() {
        boolean ok = true;
        globalTasksBegin = nodes.size();
        List<StateTreeEditorNode<?>> created = new ArrayList<>();
        for (StateTreeEditorNode<?> editorNode : editorData.globalTasks) {
            if (editorNode == null || editorNode.getNode() == null) {
                continue;
            }
            if (!(editorNode.getNode() instanceof StateTreeTaskBase)) {
                log.error(editorNode.getName(), "The node is not a task.");
                ok = false;
                continue;
            }
            if (!createTask(null, editorNode, Source.GLOBAL_TASK, StateTreeStateHandle.INVALID)) {
                ok = false;
                continue;
            }
            created.add(editorNode);
        }
        if (created.size() > MAX_TASKS_PER_GROUP) {
            log.error("", "Exceeds the maximum number of global tasks (" + MAX_TASKS_PER_GROUP + ")");
            return false;
        }
        MaskResult mask = makeCompletionTasksMask(0, created);
        globalTaskEndBit = mask.fullEndBit();
        TasksCompletion control =
                schema.allowTasksCompletion() ? editorData.globalTasksCompletion : TasksCompletion.ANY;
        globalTasksMask =
                new StateTreeTasksStatus.Mask(mask.mask(), mask.bufferIndex(), mask.firstBitOffset(), control);
        if (mask.firstBitOffset() != 0) {
            log.error("", "Internal Error. Global task bit offset starts at 0.");
            return false;
        }
        globalTasksNum = nodes.size() - globalTasksBegin;
        return ok && createBindingsForNodes(created, globalTasksBegin);
    }

    // =====================================================================================================================
    // State tasks and parameters
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:1120-1420}. */
    private boolean createStateTasksAndParameters() {
        boolean ok = true;
        int[] nextBit = new int[states.size()];
        for (int handle = 0; handle < states.size(); handle++) {
            StateTreeCompactState compact = states.get(handle);
            StateTreeEditorState state = sourceStates.get(handle);
            log.scopeState(state);
            String where = state.name;
            if (StateTreeStateHandle.isValid(compact.parent)) {
                compact.depth = states.get(compact.parent).depth + 1;
            }

            // parameters: every state has them, as instance data
            try {
                compact.parameters = state.parameters.copy();
            } catch (RuntimeException e) {
                log.error(statePaths.get(handle) + "/Parameters", "Could not copy the parameters: " + e.getMessage());
                ok = false;
                continue;
            }
            // a subtree's are the subtree's parameters, found where its frame says (StateTreeCompiler.cpp:1177-1184)
            Source parametersSource =
                    state.type == StateType.SUBTREE ? Source.SUBTREE_PARAMETER : Source.STATE_PARAMETER;
            StateTreeBindableStructDesc paramsDesc = new StateTreeBindableStructDesc(
                    statePaths.get(handle) + "/Parameters",
                    new StateTreePropertyAccess.BagLayout(compact.parameters),
                    StateTreeDataHandle.of(parametersSource, 0, handle),
                    state.parametersId);
            bindingsCompiler.addSourceStruct(paramsDesc);
            structValues.put(state.parametersId, compact.parameters);

            if (state.hasRequiredEventToEnter) {
                compact.hasRequiredEventToEnter = true;
                compact.requiredEventToEnter = state.requiredEventToEnter.toCompact();
                compact.consumeEventOnSelect = state.requiredEventToEnter.consumeEventOnSelect;
                StateTreeBindableStructDesc eventDesc = new StateTreeBindableStructDesc(
                        statePaths.get(handle) + "/EnterConditions/Enter Event",
                        new StateTreePropertyAccess.EventLayout(state.requiredEventToEnter.payloadStruct),
                        StateTreeDataHandle.of(Source.STATE_EVENT, 0, handle),
                        state.eventId());
                bindingsCompiler.addSourceStruct(eventDesc);
                if (!compact.requiredEventToEnter.isValid()) {
                    log.error(eventDesc.name(), "Event is marked as required, but isn't set up.");
                    ok = false;
                    continue;
                }
            }
            if (compact.depth >= StateTreeActiveStates.MAX_STATES) {
                log.error(
                        paramsDesc.name(),
                        "Exceeds the maximum depth of execution (" + StateTreeActiveStates.MAX_STATES + ")");
                ok = false;
                continue;
            }
            if (state.type != StateType.SUBTREE) {
                // StateTreeCompiler.cpp:1243-1266: the functions bound into the parameters come before the state's
                // tasks
                int functionsBegin = nodes.size();
                if (!createPropertyFunctionsForStruct(state.parametersId)) {
                    ok = false;
                    continue;
                }
                int[] batch = createBindingsForStruct(
                        paramsDesc, compact.parameters, false, null, functionsBegin, nodes.size());
                if (batch == null) {
                    ok = false;
                    continue;
                }
                compact.parameterBindingsBatch = batch[0];
            }

            // tasks
            compact.tasksBegin = nodes.size();
            List<StateTreeEditorNode<?>> taskNodes = new ArrayList<>();
            if (!state.tasks.isEmpty()) {
                taskNodes.addAll(state.tasks);
            } else if (state.singleTask != null && state.singleTask.getNode() != null) {
                taskNodes.add(state.singleTask);
            }
            boolean tasksOk = true;
            int enabled = 0;
            List<StateTreeEditorNode<?>> created = new ArrayList<>();
            for (StateTreeEditorNode<?> editorNode : taskNodes) {
                if (editorNode == null || editorNode.getNode() == null) {
                    continue;
                }
                if (!(editorNode.getNode() instanceof StateTreeTaskBase task)) {
                    log.error(editorNode.getName(), "The node is not a task.");
                    ok = false;
                    tasksOk = false;
                    continue;
                }
                if (task.taskEnabled) {
                    enabled++;
                }
                if (!createTask(state, editorNode, Source.TASK, handle)) {
                    ok = false;
                    tasksOk = false;
                    continue;
                }
                created.add(editorNode);
            }
            if (!tasksOk) {
                continue;
            }
            int tasksNum = nodes.size() - compact.tasksBegin;
            if (tasksNum > MAX_TASKS_PER_GROUP) {
                log.error(paramsDesc.name(), "Exceeds the maximum number of tasks (" + MAX_TASKS_PER_GROUP + ")");
                ok = false;
                continue;
            }
            compact.tasksNum = tasksNum;
            compact.enabledTasksNum = enabled;

            int startBit = StateTreeStateHandle.isValid(compact.parent) ? nextBit[compact.parent] : globalTaskEndBit;
            MaskResult mask = makeCompletionTasksMask(startBit, created);
            TasksCompletion control = schema.allowTasksCompletion() ? state.tasksCompletion : TasksCompletion.ANY;
            compact.completionMask =
                    new StateTreeTasksStatus.Mask(mask.mask(), mask.bufferIndex(), mask.firstBitOffset(), control);
            nextBit[handle] = mask.fullEndBit();
            Integer frame = stateToFrame.get(handle);
            if (frame == null) {
                log.error(paramsDesc.name(), "The parent frame can't be found");
                ok = false;
                continue;
            }
            frameMasks.set(frame, Math.max(frameMasks.get(frame), mask.bufferIndex() + 1));

            if (!createBindingsForNodes(created, compact.tasksBegin)) {
                ok = false;
            }
        }
        log.scopeState(null);
        return ok;
    }

    // =====================================================================================================================
    // Enter conditions and transitions
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:1422-1476}. */
    private boolean createStateEnterConditions(int handle) {
        StateTreeCompactState compact = states.get(handle);
        StateTreeEditorState state = sourceStates.get(handle);
        compact.enterConditionsBegin = nodes.size();
        if (!createConditions(state, statePaths.get(handle) + "/EnterConditions", state.enterConditions)) {
            log.error(state.name, "Failed to create state enter condition.");
            return false;
        }
        compact.enterConditionsNum = nodes.size() - compact.enterConditionsBegin;
        if (!createBindingsForNodes(createdNodes(state.enterConditions), compact.enterConditionsBegin)) {
            return false;
        }
        for (int i = compact.enterConditionsBegin; i < compact.enterConditionsBegin + compact.enterConditionsNum; i++) {
            if (nodes.get(i) instanceof StateTreeConditionBase condition && condition.hasShouldCallStateChangeEvents) {
                compact.hasStateChangeConditions = true;
                break;
            }
        }
        return true;
    }

    /** {@code StateTreeCompiler.cpp:1478-1797}. */
    private boolean createStateTransitions() {
        boolean ok = true;
        for (int handle = 0; handle < states.size(); handle++) {
            StateTreeCompactState compact = states.get(handle);
            StateTreeEditorState state = sourceStates.get(handle);
            log.scopeState(state);
            String where = state.name;
            if (!createStateEnterConditions(handle)) {
                ok = false;
                continue;
            }
            if (state.type == StateType.LINKED) {
                StateTreeEditorState linkedParent = null;
                for (StateTreeEditorState s = state; s != null; s = s.parent) {
                    if (s.id.equals(state.linkedSubtree.id)) {
                        linkedParent = s;
                        break;
                    }
                }
                if (linkedParent != null) {
                    log.error(
                            where,
                            "State is linked to it's parent subtree '" + linkedParent.name
                                    + "', which will create infinite loop.");
                    ok = false;
                    continue;
                }
                Integer target = state.linkedSubtree.id == null ? null : idToState.get(state.linkedSubtree.id);
                if (target == null) {
                    log.error(where, "Failed to resolve linked subtree '" + state.linkedSubtree.name + "'.");
                    ok = false;
                    continue;
                }
                if (sourceStates.get(target).type != StateType.SUBTREE) {
                    log.error(
                            where,
                            "State '" + state.name + "' is linked to subtree '" + sourceStates.get(target).name
                                    + "', which is not a subtree.");
                    ok = false;
                    continue;
                }
                compact.linkedState = target;
            } else if (state.type == StateType.LINKED_ASSET) {
                // StateTreeCompiler.cpp:1554-1592
                if (state.linkedAsset != null && state.linkedAsset.equals(editorData.ref)) {
                    log.error(where, "It is not allowed to link to the same tree, as it might create infinite loop.");
                    ok = false;
                    continue;
                }
                // an asset not found — none, or one being compiled further up a loop of assets — is Unreal's null
                // pointer
                StateTree asset = state.linkedAsset == null ? null : editorData.assets.get(state.linkedAsset);
                if (asset != null) {
                    if (asset.schema() == null) {
                        log.error(where, "Linked State Tree asset must have valid schema.");
                        ok = false;
                        continue;
                    }
                    if (asset.schema().getClass() != schema.getClass()) {
                        log.error(
                                where,
                                "Linked State Tree asset '" + asset + "' must have same schema class as this asset. "
                                        + "Linked asset has '"
                                        + asset.schema().getClass().getSimpleName() + "', expected '"
                                        + schema.getClass().getSimpleName() + "'.");
                        ok = false;
                        continue;
                    }
                }
                compact.linkedAsset = state.linkedAsset;
            }

            compact.transitionsBegin = transitions.size();
            boolean transitionsOk = true;
            for (int t = 0; t < state.transitions.size(); t++) {
                StateTreeEditorTransition transition = state.transitions.get(t);
                int transitionIndex = transitions.size();
                idToTransition.put(transition.id, transitionIndex);
                StateTreeCompactTransition compactTransition = new StateTreeCompactTransition();
                transitions.add(compactTransition);
                compactTransition.trigger = transition.trigger;
                compactTransition.priority = transition.priority;
                if (transition.trigger == TransitionTrigger.ON_DELEGATE) {
                    // ⏳ delegates (doc 52 §2.2 point 7): nothing can be bound to one yet
                    log.error(
                            where,
                            "On Delegate Transition to '" + transition.state.name
                                    + "' requires to be bound to some delegate dispatcher.");
                    transitionsOk = false;
                    continue;
                }
                compactTransition.reactivateRule = transition.reactivateTargetState;
                compactTransition.enabled = transition.transitionEnabled;
                if (transition.delayTransition) {
                    compactTransition.delay =
                            StateTreeRandomTimeDuration.of(transition.delayDuration, transition.delayRandomVariance);
                }
                if (compact.selectionBehavior == SelectionBehavior.TRY_FOLLOW_TRANSITIONS
                        && transition.delayTransition) {
                    log.warning(
                            where,
                            "Transition to '" + transition.state.name
                                    + "' with delay will be ignored during state selection.");
                }
                if (TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_COMPLETED)) {
                    compactTransition.priority = TransitionPriority.NONE;
                    compactTransition.delay = StateTreeRandomTimeDuration.EMPTY;
                    if (transition.state.linkType == TransitionType.NONE) {
                        log.error(
                                where,
                                "State completion transition to '" + transition.state.name
                                        + "' must have transition to valid state, 'None' not accepted.");
                        transitionsOk = false;
                        continue;
                    }
                }
                compactTransition.state = StateTreeStateHandle.INVALID;
                ResolvedLink resolved = resolveTransitionStateAndFallback(state, transition.state);
                if (resolved == null) {
                    transitionsOk = false;
                    continue;
                }
                compactTransition.state = resolved.handle();
                compactTransition.fallback = resolved.fallback();
                if (StateTreeStateHandle.isValid(compactTransition.state)
                        && !StateTreeStateHandle.isCompletion(compactTransition.state)
                        && states.get(compactTransition.state).type == StateType.SUBTREE) {
                    log.warning(
                            where,
                            "Transitioning directly to a Subtree State '" + states.get(compactTransition.state).name
                                    + "' is not recommended, as it may have unexpected results. Subtree States should be used with "
                                    + "Linked States instead.");
                }
                String transitionPath = statePaths.get(handle) + "/Transition[" + t + "]";
                if (transition.trigger == TransitionTrigger.ON_EVENT) {
                    compactTransition.requiredEvent = transition.requiredEvent.toCompact();
                    compactTransition.consumeEventOnSelect = transition.requiredEvent.consumeEventOnSelect;
                    StateTreeBindableStructDesc eventDesc = new StateTreeBindableStructDesc(
                            transitionPath + "/Transition Event",
                            new StateTreePropertyAccess.EventLayout(transition.requiredEvent.payloadStruct),
                            StateTreeDataHandle.of(Source.TRANSITION_EVENT, transitionIndex),
                            transition.eventId());
                    if (!transition.requiredEvent.isValid()) {
                        log.error(
                                eventDesc.name(), "On Event Transition requires at least tag or payload to be set up.");
                        transitionsOk = false;
                        continue;
                    }
                    if (StateTreeStateHandle.isValid(compactTransition.state)
                            && !StateTreeStateHandle.isCompletion(compactTransition.state)) {
                        StateTreeCompactState target = states.get(compactTransition.state);
                        if (target.requiredEventToEnter.isValid()
                                && !target.requiredEventToEnter.isSubsetOf(compactTransition.requiredEvent)) {
                            log.error(
                                    eventDesc.name(),
                                    "On Event transition to '" + target.name
                                            + "' will never succeed as transition and state required events are incompatible.");
                            transitionsOk = false;
                            continue;
                        }
                    }
                    bindingsCompiler.addSourceStruct(eventDesc);
                }
                if (compactTransition.enabled) {
                    compact.hasTickTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_TICK);
                    compact.hasEventTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_EVENT);
                    compact.hasDelegateTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_DELEGATE);
                    compact.hasCompletedTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_COMPLETED);
                    compact.hasSucceededTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_SUCCEEDED);
                    compact.hasFailedTriggerTransitions |=
                            TransitionTrigger.hasAny(transition.trigger, TransitionTrigger.ON_STATE_FAILED);
                }
                compactTransition.conditionsBegin = nodes.size();
                if (!createConditions(state, transitionPath, transition.conditions)) {
                    log.error(where, "Failed to create condition for transition to '" + transition.state.name + "'.");
                    transitionsOk = false;
                    continue;
                }
                compactTransition.conditionsNum = nodes.size() - compactTransition.conditionsBegin;
                if (!createBindingsForNodes(createdNodes(transition.conditions), compactTransition.conditionsBegin)) {
                    transitionsOk = false;
                }
            }
            if (!transitionsOk) {
                ok = false;
                continue;
            }
            compact.transitionsNum = transitions.size() - compact.transitionsBegin;
        }
        log.scopeState(null);
        return ok;
    }

    /**
     * {@code StateTreeCompiler.cpp:988-1013}: indents clamped 0–4, the first operand Copy, the first indent 0. {@code path}
     * places them in messages and binding descriptions: the state's {@code /EnterConditions}, or its {@code /Transition[i]}.
     */
    private boolean createConditions(StateTreeEditorState state, String path, List<StateTreeEditorNode<?>> conditions) {
        boolean ok = true;
        for (int i = 0; i < conditions.size(); i++) {
            StateTreeEditorNode<?> editorNode = conditions.get(i);
            if (editorNode == null || editorNode.getNode() == null) {
                continue;
            }
            boolean first = i == 0;
            ExpressionOperand operand = first ? ExpressionOperand.COPY : editorNode.expressionOperand;
            int current = first ? 0 : clampIndent(editorNode.expressionIndent);
            int next = i + 1 < conditions.size() && conditions.get(i + 1) != null
                    ? clampIndent(conditions.get(i + 1).expressionIndent)
                    : 0;
            if (!createCondition(state, path, editorNode, operand, next - current)) {
                ok = false;
            }
        }
        return ok;
    }

    private static int clampIndent(int indent) {
        return Math.max(0, Math.min(indent, MAX_EXPRESSION_INDENT));
    }

    /** {@code StateTreeCompiler.cpp:2450-2486}. */
    private boolean createCondition(
            StateTreeEditorState state,
            String path,
            StateTreeEditorNode<?> editorNode,
            ExpressionOperand operand,
            int deltaIndent) {
        if (!(editorNode.getNode() instanceof StateTreeConditionBase)) {
            log.error(editorNode.getName(), "The node is not a condition.");
            return false;
        }
        int index = nodes.size();
        StateTreeBindableStructDesc desc =
                createNode(state, editorNode, Source.CONDITION, idToState.get(state.id), path);
        if (desc == null) {
            return false;
        }
        StateTreeConditionBase condition = (StateTreeConditionBase) nodes.get(index);
        if (condition.evaluationMode == ConditionEvaluationMode.FORCED_FALSE
                || condition.evaluationMode == ConditionEvaluationMode.FORCED_TRUE) {
            log.info(
                    desc.name(),
                    "The condition result will always be "
                            + (condition.evaluationMode == ConditionEvaluationMode.FORCED_TRUE ? "True" : "False")
                            + ".");
        }
        condition.operand = operand;
        condition.deltaIndent = deltaIndent;
        return true;
    }

    // =====================================================================================================================
    // Considerations
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:1799-1862}, {@code :2488-2551}. */
    private boolean createStateConsiderations() {
        boolean ok = true;
        for (int handle = 0; handle < states.size(); handle++) {
            StateTreeCompactState compact = states.get(handle);
            StateTreeEditorState state = sourceStates.get(handle);
            log.scopeState(state);
            compact.considerationsBegin = nodes.size();
            if (!state.considerations.isEmpty()
                    && (state.parent == null || !usesUtility(state.parent.selectionBehavior))) {
                log.warning(
                        state.name,
                        "State's Utility Considerations data are compiled but they don't have effect.The "
                                + "Utility Considerations are used only when parent State's Selection Behavior is:\"Try Select "
                                + "Children with Highest Utility\" or \"Try Select Children At Random Weighted By Utility\".");
            }
            boolean considerationsOk = true;
            for (int i = 0; i < state.considerations.size(); i++) {
                StateTreeEditorNode<?> editorNode = state.considerations.get(i);
                if (editorNode == null || editorNode.getNode() == null) {
                    continue;
                }
                if (!(editorNode.getNode() instanceof StateTreeConsiderationBase)) {
                    log.error(editorNode.getName(), "The node is not a consideration.");
                    considerationsOk = false;
                    break;
                }
                boolean first = i == 0;
                ExpressionOperand operand = first ? ExpressionOperand.COPY : editorNode.expressionOperand;
                int current = first ? 0 : clampIndent(editorNode.expressionIndent);
                int next = i + 1 < state.considerations.size() && state.considerations.get(i + 1) != null
                        ? clampIndent(state.considerations.get(i + 1).expressionIndent)
                        : 0;
                int index = nodes.size();
                if (createNode(
                                state,
                                editorNode,
                                Source.CONSIDERATION,
                                handle,
                                statePaths.get(handle) + "/Considerations")
                        == null) {
                    considerationsOk = false;
                    break;
                }
                StateTreeConsiderationBase consideration = (StateTreeConsiderationBase) nodes.get(index);
                consideration.operand = operand;
                consideration.deltaIndent = next - current;
            }
            if (!considerationsOk) {
                log.error(state.name, "Failed to create state utility considerations.");
                ok = false;
                continue;
            }
            compact.considerationsNum = nodes.size() - compact.considerationsBegin;
            if (!createBindingsForNodes(createdNodes(state.considerations), compact.considerationsBegin)) {
                ok = false;
            }
        }
        log.scopeState(null);
        return ok;
    }

    private static boolean usesUtility(SelectionBehavior behavior) {
        return behavior == SelectionBehavior.TRY_SELECT_CHILDREN_WITH_HIGHEST_UTILITY
                || behavior == SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY;
    }

    // =====================================================================================================================
    // Nodes
    // =====================================================================================================================

    /** {@code StateTreeCompiler.cpp:2622-2674}. */
    private boolean createTask(
            @Nullable StateTreeEditorState state, StateTreeEditorNode<?> editorNode, Source source, int stateHandle) {
        int index = nodes.size();
        String path = state == null ? "Global" : statePaths.get(stateHandle);
        StateTreeBindableStructDesc desc = createNode(state, editorNode, source, stateHandle, path);
        if (desc == null) {
            return false;
        }
        if (!((StateTreeTaskBase) nodes.get(index)).taskEnabled) {
            log.info(desc.name(), "Task is disabled and will have no effect.");
        }
        return true;
    }

    /**
     * {@code StateTreeCompiler.cpp:2100-2277}, {@code :2553-2620}: the data's classes checked, the node and its data copied,
     * state links resolved, the node's own {@code compile} run, and its instance data registered as a binding source.
     */
    @Nullable
    private StateTreeBindableStructDesc createNode(
            @Nullable StateTreeEditorState state,
            StateTreeEditorNode<?> editorNode,
            Source source,
            int stateHandle,
            String path) {
        StateTreeNodeBase template = editorNode.getNode();
        String name = path + "/" + editorNode.getName();
        Class<?> instanceType = template.getInstanceDataType();
        Object instance = editorNode.instanceData();
        if (instance != null) {
            if (instance.getClass() != instanceType) {
                log.error(name, "The instance data type does not match.");
                return null;
            }
        } else if (instanceType != null) {
            log.error(name, "The instance data is missing.");
            return null;
        }
        if (instance instanceof StateTreePropertyBag bag) {
            // a bag node's data must be its node's layout as it is now — what validation makes it
            StateTreePropertyBag layout = template.getInstanceDataBag();
            if (layout == null) {
                // the node says why first: one made of an asset knows whether it is unset, missing or unreadable
                if (!saysWhyItCannotCompile(name, template)) {
                    log.error(
                            name,
                            "The instance data's layout cannot be told: what the node is made from cannot be read.");
                }
                return null;
            }
            if (!bag.sameLayout(layout)) {
                log.error(name, "The instance data type does not match.");
                return null;
            }
        }
        Class<?> runtimeType = template.getExecutionRuntimeDataType();
        Object runtime = editorNode.executionRuntimeData();
        if (runtime != null) {
            if (runtime.getClass() != runtimeType) {
                log.error(name, "The execution runtime data type does not match.");
                return null;
            }
        } else if (runtimeType != null) {
            log.error(name, "The execution runtime data is missing.");
            return null;
        }
        StateTreeNodeBase node;
        Object instanceCopy;
        Object runtimeCopy;
        try {
            node = StateTreeStructs.copy(template);
            instanceCopy = instance == null ? null : StateTreeStructs.copy(instance);
            runtimeCopy = runtime == null ? null : StateTreeStructs.copy(runtime);
        } catch (RuntimeException e) {
            log.error(name, "Could not copy the node's data: " + e.getMessage());
            return null;
        }
        int index = nodes.size();
        idToNode.put(editorNode.id, index);
        node.name = editorNode.getName();
        node.nodeIndex = index;
        nodes.add(node);
        instanceTemplates.add(instanceCopy);
        runtimeTemplates.add(runtimeCopy);
        if (instanceCopy != null) {
            structValues.put(editorNode.id, instanceCopy);
        }
        StateTreePropertyAccess.Layout layout = instanceCopy instanceof StateTreePropertyBag bag
                ? new StateTreePropertyAccess.BagLayout(bag)
                : new StateTreePropertyAccess.ClassLayout(instanceType != null ? instanceType : Object.class);
        StateTreeBindableStructDesc desc = new StateTreeBindableStructDesc(
                name, layout, StateTreeDataHandle.of(source, index, stateHandle), editorNode.id);
        if (!compileAndValidateNode(state, desc, node, instanceCopy)) {
            return null;
        }
        if (instanceType != null) {
            bindingsCompiler.addSourceStruct(desc);
        }
        return desc;
    }

    /**
     * What a copy of {@code template} says as it compiles on no data — its errors logged under {@code name}; false when it
     * says none, or does not refuse.
     */
    private boolean saysWhyItCannotCompile(String name, StateTreeNodeBase template) {
        List<String> errors = new ArrayList<>();
        StateTreeNodeBase.ValidationResult result;
        try {
            result = StateTreeStructs.copy(template).compile(new StateTreeNodeBase.CompileContext() {
                @Override
                public void addValidationError(String message) {
                    errors.add(message);
                }

                @Override
                @Nullable
                public Object getInstanceData() {
                    return null;
                }

                @Override
                public boolean hasBindingForProperty(String propertyName) {
                    return false;
                }
            });
        } catch (RuntimeException e) {
            return false;
        }
        if (result != StateTreeNodeBase.ValidationResult.INVALID || errors.isEmpty()) {
            return false;
        }
        for (String error : errors) {
            log.error(name, error);
        }
        return true;
    }

    /** {@code StateTreeCompiler.cpp:2553-2620}. */
    private boolean compileAndValidateNode(
            @Nullable StateTreeEditorState state,
            StateTreeBindableStructDesc desc,
            StateTreeNodeBase node,
            @Nullable Object instance) {
        if (instance != null && !resolveStateLinks(state, instance, new IdentityHashMap<>())) {
            return false;
        }
        if (!resolveStateLinks(state, node, new IdentityHashMap<>())) {
            return false;
        }
        List<String> errors = new ArrayList<>();
        StateTreeNodeBase.ValidationResult result = node.compile(new StateTreeNodeBase.CompileContext() {
            @Override
            public void addValidationError(String message) {
                errors.add(message);
            }

            @Override
            public Object getInstanceData() {
                return instance;
            }

            @Override
            public boolean hasBindingForProperty(String propertyName) {
                for (StateTreeEditorPropertyBinding binding : editorData.bindings) {
                    if (desc.id().equals(binding.targetPath().structId())
                            && !binding.targetPath().isEmpty()
                            && binding.targetPath().segments().get(0).name().equals(propertyName)) {
                        return true;
                    }
                }
                return false;
            }
        });
        if (result == StateTreeNodeBase.ValidationResult.INVALID && errors.isEmpty()) {
            log.error(desc.name(), "Node validation failed.");
        } else {
            for (String error : errors) {
                if (result == StateTreeNodeBase.ValidationResult.INVALID) {
                    log.error(desc.name(), error);
                } else {
                    log.warning(desc.name(), error);
                }
            }
        }
        return result != StateTreeNodeBase.ValidationResult.INVALID;
    }

    /** Every {@link StateTreeStateLink} in a struct, however deep, resolved — Unreal's {@code ValidateStateLinks}. */
    private boolean resolveStateLinks(@Nullable StateTreeEditorState state, Object holder, Map<Object, Boolean> seen) {
        if (holder == null || seen.put(holder, Boolean.TRUE) != null) {
            return true;
        }
        if (holder instanceof StateTreeStateLink link) {
            ResolvedLink resolved = resolveTransitionStateAndFallback(state, link);
            if (resolved == null) {
                return false;
            }
            link.stateHandle = resolved.handle();
            link.fallback = resolved.fallback();
            return true;
        }
        if (holder instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (isStructValue(element) && !resolveStateLinks(state, element, seen)) {
                    return false;
                }
            }
            return true;
        }
        if (holder instanceof StateTreePropertyBag bag) {
            // a bag node's properties, as a Blueprint node's variables (52-research/ue-blueprint-nodes.md §7.3)
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                if (isStructValue(entry.value()) && !resolveStateLinks(state, entry.value(), seen)) {
                    return false;
                }
            }
            return true;
        }
        if (holder.getClass().isArray()) {
            if (holder.getClass().getComponentType().isPrimitive()) {
                return true;
            }
            for (Object element : (Object[]) holder) {
                if (isStructValue(element) && !resolveStateLinks(state, element, seen)) {
                    return false;
                }
            }
            return true;
        }
        for (Field field : StateTreeStructs.fields(holder.getClass())) {
            Object value;
            try {
                value = field.get(holder);
            } catch (IllegalAccessException e) {
                continue;
            }
            if (isStructValue(value) && !resolveStateLinks(state, value, seen)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isStructValue(@Nullable Object value) {
        return value instanceof StateTreeStateLink
                || value instanceof Collection<?>
                || (value != null && value.getClass().isArray())
                || (value != null && StateTreeStructs.isStruct(value.getClass()));
    }

    private record ResolvedLink(int handle, SelectionFallback fallback) {}

    /** {@code StateTreeCompiler.cpp:2326-2448}; null on an error (logged). */
    @Nullable
    private ResolvedLink resolveTransitionStateAndFallback(
            @Nullable StateTreeEditorState source, StateTreeStateLink link) {
        String where = source != null ? source.name : "";
        int handle = StateTreeStateHandle.INVALID;
        switch (link.linkType) {
            case GOTO_STATE -> {
                Integer target = link.id == null ? null : idToState.get(link.id);
                StateTreeEditorState targetState = target == null ? null : sourceStates.get(target);
                if (targetState != null) {
                    if (source != null && targetState.rootState() != source.rootState()) {
                        log.warning(
                                where,
                                "Target state '" + link.name
                                        + "' is in different subtree. Verify that this is intentional.");
                    }
                    if (targetState.selectionBehavior == SelectionBehavior.NONE) {
                        log.error(
                                where,
                                "The target State '" + link.name
                                        + "' is not selectable, it's selection behavior is set to None.");
                        return null;
                    }
                }
                if (target == null) {
                    log.error(where, "Failed to resolve transition to state '" + link.name + "'.");
                    return null;
                }
                handle = target;
            }
            case PARENT -> {
                StateTreeEditorState parent = source != null ? source.parent : null;
                if (parent == null) {
                    log.error(where, "Failed to resolve transition, there's no selectable parent state.");
                    return null;
                }
                Integer target = idToState.get(parent.id);
                if (target == null) {
                    log.error(
                            where,
                            "Failed to resolve transition parent state, no handle found for '" + parent.name + "'.");
                    return null;
                }
                handle = target;
            }
            case NEXT_STATE, NEXT_SELECTABLE_STATE -> {
                StateTreeEditorState next = source != null ? source.nextSelectableSiblingState() : null;
                if (next == null) {
                    log.error(where, "Failed to resolve transition, there's no selectable next state.");
                    return null;
                }
                Integer target = idToState.get(next.id);
                if (target == null) {
                    log.error(
                            where, "Failed to resolve transition next state, no handle found for '" + next.name + "'.");
                    return null;
                }
                handle = target;
            }
            case NEXT_PARENT, NEXT_SELECTABLE_PARENT -> {
                StateTreeEditorState next =
                        source != null && source.parent != null ? source.parent.nextSelectableSiblingState() : null;
                if (next == null) {
                    log.error(
                            where,
                            "Failed to resolve transition, there's no selectable next state for the parent state.");
                    return null;
                }
                Integer target = idToState.get(next.id);
                if (target == null) {
                    log.error(
                            where, "Failed to resolve transition next state, no handle found for '" + next.name + "'.");
                    return null;
                }
                handle = target;
            }
            case FAILED -> handle = StateTreeStateHandle.FAILED;
            case SUCCEEDED -> handle = StateTreeStateHandle.SUCCEEDED;
            case NONE -> handle = StateTreeStateHandle.INVALID;
        }
        SelectionFallback fallback = link.linkType == TransitionType.NEXT_SELECTABLE_STATE
                        || link.linkType == TransitionType.NEXT_SELECTABLE_PARENT
                ? SelectionFallback.NEXT_SELECTABLE_SIBLING
                : SelectionFallback.NONE;
        return new ResolvedLink(handle, fallback);
    }

    // =====================================================================================================================
    // Bindings
    // =====================================================================================================================

    /** The editor nodes of a list that became compiled nodes, in order. */
    private List<StateTreeEditorNode<?>> createdNodes(List<StateTreeEditorNode<?>> editorNodes) {
        List<StateTreeEditorNode<?>> created = new ArrayList<>();
        for (StateTreeEditorNode<?> editorNode : editorNodes) {
            if (editorNode != null && editorNode.getNode() != null && idToNode.containsKey(editorNode.id)) {
                created.add(editorNode);
            }
        }
        return created;
    }

    /**
     * {@code StateTreeCompiler.cpp:1864-1945}: each created node's input and output batches — the property functions bound
     * into it made first, after the group's nodes, for its input batch to run.
     */
    private boolean createBindingsForNodes(List<StateTreeEditorNode<?>> editorNodes, int nodesBegin) {
        boolean ok = true;
        int index = nodesBegin;
        for (StateTreeEditorNode<?> editorNode : editorNodes) {
            StateTreeNodeBase node = nodes.get(index);
            Object instance = instanceTemplates.get(index);
            index++;
            int functionsBegin = nodes.size();
            if (!createPropertyFunctionsForStruct(editorNode.id)) {
                ok = false;
                continue;
            }
            StateTreeBindableStructDesc desc = bindingsCompiler.sourceById(editorNode.id);
            if (desc == null) {
                // a node without instance data is no binding target
                continue;
            }
            int[] batches = createBindingsForStruct(desc, instance, true, node, functionsBegin, nodes.size());
            if (batches == null) {
                ok = false;
                continue;
            }
            node.bindingsBatch = batches[0];
            node.outputBindingsBatch = batches[1];
        }
        return ok;
    }

    /**
     * {@code StateTreeCompiler.cpp:2022-2047}: the property functions bound into {@code structId}, in the bindings' order,
     * each one's own functions made before it. False on an error (logged).
     */
    private boolean createPropertyFunctionsForStruct(UUID structId) {
        for (StateTreeEditorPropertyBinding binding : editorData.bindings) {
            StateTreeEditorNode<?> function = binding.function();
            if (function != null
                    && structId.equals(binding.targetPath().structId())
                    && !createPropertyFunction(function)) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code StateTreeCompiler.cpp:2049-2098}: a property function as a node of the tree — its own functions first, its data
     * made from its defaults for each run of it (Unreal's evaluation scope data), and its input batch, which runs no
     * functions.
     */
    private boolean createPropertyFunction(StateTreeEditorNode<?> editorNode) {
        if (!functionsInProgress.add(editorNode.id)) {
            log.error(editorNode.getName(), "The property function is bound into itself.");
            return false;
        }
        try {
            if (!createPropertyFunctionsForStruct(editorNode.id)) {
                return false;
            }
            if (!(editorNode.getNode() instanceof StateTreePropertyFunctionBase)) {
                log.error(editorNode.getName(), "The node is not a property function.");
                return false;
            }
            int index = nodes.size();
            StateTreeBindableStructDesc desc = createNode(
                    null, editorNode, Source.PROPERTY_FUNCTION, StateTreeStateHandle.INVALID, PROPERTY_FUNCTIONS);
            if (desc == null) {
                return false;
            }
            StateTreeBindableStructDesc bindable = bindingsCompiler.sourceById(editorNode.id);
            if (bindable == null) {
                log.error(desc.name(), "The property function has no instance data to work its Output out in.");
                return false;
            }
            StateTreeNodeBase function = nodes.get(index);
            int[] batches = createBindingsForStruct(bindable, instanceTemplates.get(index), false, function, -1, -1);
            if (batches == null) {
                return false;
            }
            function.bindingsBatch = batches[0];
            return true;
        } finally {
            functionsInProgress.remove(editorNode.id);
        }
    }

    /**
     * {@code StateTreeCompiler.cpp:1947-2020}: the bindings of one struct validated, then its input batch — running the tree's
     * nodes {@code [functionsBegin, functionsEnd)} first, the property functions bound into the struct — and (for a node) its
     * output batch, which runs none. Null on an error; else {input batch, output batch}, {@code -1} for none.
     */
    @Nullable
    private int[] createBindingsForStruct(
            StateTreeBindableStructDesc target,
            @Nullable Object targetValue,
            boolean withOutput,
            @Nullable StateTreeNodeBase node,
            int functionsBegin,
            int functionsEnd) {
        List<StateTreeEditorPropertyBinding> copy = new ArrayList<>();
        List<StateTreeEditorPropertyBinding> output = new ArrayList<>();
        if (!getAndValidateBindings(target, targetValue, copy, output, node)) {
            return null;
        }
        boolean functions = functionsBegin != functionsEnd;
        int input = bindingsCompiler.compileBatch(
                target, copy, false, functions ? functionsBegin : -1, functions ? functionsEnd : -1);
        if (input == -2) {
            return null;
        }
        int out = -1;
        if (withOutput) {
            out = bindingsCompiler.compileBatch(target, output, true);
            if (out == -2) {
                return null;
            }
        }
        return new int[] {input, out};
    }

    /** The path on to the value inside, when it ends at a {@link StateTreeAnyEnum}; else the path. */
    private static PropertyBindingPath toAnyEnumValue(StateTreePropertyAccess.Layout layout, PropertyBindingPath path) {
        StateTreePropertyAccess.ResolvedPath resolved =
                StateTreePropertyAccess.resolve(layout, path, new StringBuilder());
        if (resolved == null
                || resolved.isWhole()
                || resolved.leafType() == null
                || resolved.leafType().type() != StateTreeAnyEnum.class) {
            return path;
        }
        List<PropertyBindingPath.Segment> segments = new ArrayList<>(path.segments());
        segments.add(new PropertyBindingPath.Segment("value", -1));
        return path.withSegments(segments);
    }

    /** {@code StateTreeCompiler.cpp:2833-3188}. */
    private boolean getAndValidateBindings(
            StateTreeBindableStructDesc target,
            @Nullable Object targetValue,
            List<StateTreeEditorPropertyBinding> copyBindings,
            List<StateTreeEditorPropertyBinding> outputBindings,
            @Nullable StateTreeNodeBase node) {
        boolean ok = true;
        Set<UUID> accessible = null;
        for (StateTreeEditorPropertyBinding binding : editorData.bindings) {
            if (!target.id().equals(binding.targetPath().structId())) {
                continue;
            }
            UUID sourceId = binding.sourcePath().structId();
            StateTreeBindableStructDesc source = bindingsCompiler.sourceById(sourceId);
            if (source == null) {
                log.error(
                        target.name(),
                        "Failed to find binding source property '" + binding.sourcePath() + "' for target "
                                + StateTreePropertyBindingCompiler.describe(target, binding.targetPath()) + ".");
                ok = false;
                continue;
            }
            if (accessible == null) {
                accessible = accessibleStructs(target.id());
            }
            if (!accessible.contains(sourceId)) {
                StateTreeEditorStructs.Struct sourceVisit = StateTreeEditorStructs.find(editorData, sourceId);
                if (sourceVisit != null
                        && sourceVisit.kind() == Source.TASK
                        && !acceptsTaskInstanceData(target.source())) {
                    log.error(
                            target.name(),
                            "Property at " + StateTreePropertyBindingCompiler.describe(source, binding.sourcePath())
                                    + " cannot be bound to "
                                    + StateTreePropertyBindingCompiler.describe(target, binding.targetPath())
                                    + ", because the binding source " + source.name()
                                    + " is a task instance data that is possibly not instantiated before "
                                    + target.name()
                                    + " in the tree.");
                } else {
                    log.error(
                            target.name(),
                            "Property at " + StateTreePropertyBindingCompiler.describe(source, binding.sourcePath())
                                    + " cannot be bound to "
                                    + StateTreePropertyBindingCompiler.describe(target, binding.targetPath())
                                    + ", because the binding source " + source.name()
                                    + " is not updated before " + target.name() + " in the tree.");
                }
                ok = false;
                continue;
            }
            // StateTreeCompiler.cpp:2931-2963: the paths learn the classes of the objects they go through from the
            // values
            // (a binding made through an Object field holding a Foo resolves into Foo's fields)
            StringBuilder error = new StringBuilder();
            PropertyBindingPath sourcePathFromValue = binding.sourcePath();
            Object sourceValue = structValues.get(sourceId);
            if (sourceValue != null) {
                sourcePathFromValue = StateTreePropertyAccess.updateSegmentsFromValue(
                        source.layout(), sourceValue, binding.sourcePath(), error);
                if (sourcePathFromValue == null) {
                    log.error(
                            target.name(),
                            "Malformed target property path for binding source property '"
                                    + binding.sourcePath() + "' for source "
                                    + StateTreePropertyBindingCompiler.describe(target, binding.targetPath()) + ".");
                    ok = false;
                    continue;
                }
            }
            PropertyBindingPath targetPathFromValue = binding.targetPath();
            if (targetValue != null) {
                targetPathFromValue = StateTreePropertyAccess.updateSegmentsFromValue(
                        target.layout(), targetValue, binding.targetPath(), error);
                if (targetPathFromValue == null) {
                    log.error(
                            target.name(),
                            "Malformed target property path for binding source property '"
                                    + binding.sourcePath() + "' for target "
                                    + StateTreePropertyBindingCompiler.describe(target, binding.targetPath()) + ".");
                    ok = false;
                    continue;
                }
            }
            StateTreePropertyAccess.ResolvedPath targetPath =
                    StateTreePropertyAccess.resolve(target.layout(), targetPathFromValue, error);
            if (targetPath == null) {
                log.error(target.name(), "Failed to resolve binding path in " + target.name() + ": " + error);
                ok = false;
                continue;
            }
            if (targetPath.isWhole()) {
                log.error(target.name(), "Malformed target property path. Target Struct can not be bound directly.");
                ok = false;
                continue;
            }
            boolean output = binding.output();
            StateTreeProperty.Usage usage =
                    usageOf(target.layout(), targetPath.steps().get(0));
            if (usage == StateTreeProperty.Usage.OUTPUT) {
                if (!output) {
                    log.info(
                            target.name(),
                            "Automatically fixed Binding to be output one because target property "
                                    + StateTreePropertyBindingCompiler.describe(target, binding.targetPath())
                                    + " is output property.");
                    output = true;
                }
            } else if (output) {
                log.info(
                        target.name(),
                        "Automatically fixed Binding to be non output one because target property "
                                + StateTreePropertyBindingCompiler.describe(target, binding.targetPath())
                                + " is not output property.");
                output = false;
            }
            // StateTreeCompiler.cpp:3042-3057: a binding to or from an any-enum copies into or out of its value — which
            // is
            // what lets one bind an enum of any type to it
            StateTreeEditorPropertyBinding fixed = new StateTreeEditorPropertyBinding(
                    toAnyEnumValue(source.layout(), sourcePathFromValue),
                    toAnyEnumValue(target.layout(), targetPathFromValue),
                    output);
            (output ? outputBindings : copyBindings).add(fixed);
        }
        if (!ok) {
            return false;
        }
        if (target.layout() instanceof StateTreePropertyAccess.BagLayout(StateTreePropertyBag bag)) {
            // a bag node's properties: no Input of one can be optional — Unreal's Blueprint variables have no way to
            // say
            // so (52-research/ue-blueprint-nodes.md §7.3)
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                if (!PropertyBindingPath.isSegmentName(entry.name())) {
                    // a path is saved as its text: such a name would come back as other segments
                    log.error(
                            target.name(),
                            "Property '" + entry.name() + "' on " + target.name()
                                    + " has a name a binding path cannot hold ('.', '[' or ']').");
                    ok = false;
                    continue;
                }
                StateTreePropertyType type = entry.type();
                ok &= checkUsage(
                        target,
                        new PropertyBindingPath.Segment(entry.name(), -1, null, entry.id()),
                        entry.usage(),
                        false,
                        type.isContainer() ? List.class : type.type(),
                        copyBindings,
                        segment -> bag.entryFor(segment.name(), segment.id()) == entry,
                        node);
            }
            return ok;
        }
        if (!(target.layout() instanceof StateTreePropertyAccess.ClassLayout(Class<?> type))) {
            return true;
        }
        for (Field field : StateTreeStructs.fields(type)) {
            StateTreeProperty meta = field.getAnnotation(StateTreeProperty.class);
            if (meta != null) {
                String name = field.getName();
                ok &= checkUsage(
                        target,
                        new PropertyBindingPath.Segment(name, -1),
                        meta.value(),
                        meta.optional(),
                        field.getType(),
                        copyBindings,
                        segment -> segment.name().equals(name),
                        node);
            }
        }
        return ok;
    }

    /**
     * {@code StateTreeCompiler.cpp:3125-3183} for one property: an Input not bound (and not optional) is an error; a Context
     * not bound is bound to the context item of its class — its name the tie-break — unless the node finds it itself
     * ({@link StateTreeNodeBase#findsContext}); else it is an error, as one that cannot hold an object. {@code property} is
     * the segment the auto-binding's path is made of: a bag property's carries its id, so that binding follows a rename.
     */
    private boolean checkUsage(
            StateTreeBindableStructDesc target,
            PropertyBindingPath.Segment property,
            StateTreeProperty.Usage usage,
            boolean optional,
            Class<?> type,
            List<StateTreeEditorPropertyBinding> copyBindings,
            Predicate<PropertyBindingPath.Segment> names,
            @Nullable StateTreeNodeBase node) {
        String name = property.name();
        if (usage == StateTreeProperty.Usage.INPUT) {
            if (!optional && !isBound(names, copyBindings)) {
                log.error(
                        target.name(),
                        "Input property '" + name + "' on " + target.name() + " is expected to have a binding.");
                return false;
            }
        } else if (usage == StateTreeProperty.Usage.CONTEXT) {
            // Unreal takes an object or a struct property only: no number, text, enum, array or list
            if (StateTreePropertyAccess.isPlain(type) || type.isArray() || Collection.class.isAssignableFrom(type)) {
                log.error(
                        target.name(),
                        "The type of Context property '" + name + "' on " + target.name()
                                + " is expected to be Object Reference or Struct.");
                return false;
            }
            if (!isBound(names, copyBindings)) {
                StateTreeSchema.ContextDataDesc desc = findContextData(type, name);
                if (desc == null && node != null && node.findsContext(name)) {
                    return true;
                }
                if (desc == null) {
                    log.error(
                            target.name(),
                            "Could not find matching Context object for Context property '" + name + "' on '"
                                    + target.name() + "'. Property must have manual binding.");
                    return false;
                }
                copyBindings.add(new StateTreeEditorPropertyBinding(
                        PropertyBindingPath.empty(desc.id()),
                        new PropertyBindingPath(target.id(), List.of(property)),
                        false));
            }
        }
        return true;
    }

    /** Whether a binding targets the property whose segments {@code names} says name it. */
    private static boolean isBound(
            Predicate<PropertyBindingPath.Segment> names, List<StateTreeEditorPropertyBinding> bindings) {
        for (StateTreeEditorPropertyBinding binding : bindings) {
            if (!binding.targetPath().isEmpty()
                    && names.test(binding.targetPath().segments().get(0))) {
                return true;
            }
        }
        return false;
    }

    /** The usage of a path's first property: a field's annotation, a bag's entry; a Parameter when it says none. */
    private static StateTreeProperty.Usage usageOf(
            StateTreePropertyAccess.Layout layout, StateTreePropertyAccess.Step step) {
        if (step.field() != null) {
            StateTreeProperty meta = step.field().getAnnotation(StateTreeProperty.class);
            return meta == null ? StateTreeProperty.Usage.PARAMETER : meta.value();
        }
        if (layout instanceof StateTreePropertyAccess.BagLayout(StateTreePropertyBag bag)) {
            StateTreePropertyBag.Entry entry = bag.entry(step.name());
            return entry == null ? StateTreeProperty.Usage.PARAMETER : entry.usage();
        }
        return StateTreeProperty.Usage.PARAMETER;
    }

    /**
     * Unreal's {@code AcceptTaskInstanceData} ({@code StateTreePropertyBindings.cpp:21-27}) — its {@code StateParameter} is
     * the kind of both a state's and a subtree's parameters.
     */
    private static boolean acceptsTaskInstanceData(Source target) {
        return target != Source.STATE_PARAMETER
                && target != Source.SUBTREE_PARAMETER
                && target != Source.CONDITION
                && target != Source.CONSIDERATION;
    }

    /**
     * Unreal's {@code FindContextData} ({@code StateTreeEditorData.cpp:495-553}): the context items of a class the property
     * can hold; with several, the closest name.
     */
    @Nullable
    private StateTreeSchema.ContextDataDesc findContextData(Class<?> type, String nameHint) {
        List<StateTreeSchema.ContextDataDesc> candidates = new ArrayList<>();
        for (StateTreeSchema.ContextDataDesc desc : schema.contextData()) {
            if (type.isAssignableFrom(desc.type())) {
                candidates.add(desc);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        String hint = nameHint.toLowerCase();
        int best = 0;
        float bestScore = nameScore(hint, candidates.get(0).name().toLowerCase());
        for (int i = 1; i < candidates.size(); i++) {
            float score = nameScore(hint, candidates.get(i).name().toLowerCase());
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return candidates.get(best);
    }

    private static float nameScore(String name, String candidate) {
        if (candidate.isEmpty()) {
            return 1.0f;
        }
        float worst = name.length() + candidate.length();
        return 1.0f - levenshtein(name, candidate) / worst;
    }

    private static int levenshtein(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    // =====================================================================================================================
    // What a binding may read — StateTreeEditorData.cpp:340-481, :1268-1564, :1686-1808
    // =====================================================================================================================

    /** {@link StateTreeEditorStructs#accessible}, as ids. */
    private Set<UUID> accessibleStructs(UUID targetId) {
        Set<UUID> out = new HashSet<>();
        for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.accessible(editorData, targetId)) {
            out.add(struct.id());
        }
        return out;
    }

    // =====================================================================================================================
    // Completion masks — StateTreeCompiler.cpp:363-432
    // =====================================================================================================================

    private record MaskResult(int mask, int bufferIndex, int firstBitOffset, int fullEndBit) {}

    /** Unreal's {@code MakeCompletionTasksMask}, bit for bit. */
    private static MaskResult makeCompletionTasksMask(int fullStartBit, List<StateTreeEditorNode<?>> tasks) {
        int count = tasks.size();
        boolean[] considered = new boolean[count];
        boolean any = false;
        for (int i = 0; i < count; i++) {
            StateTreeTaskBase task = (StateTreeTaskBase) tasks.get(i).getNode();
            considered[i] = task.taskEnabled && task.isTaskConsideredForCompletion();
            any |= considered[i];
        }
        int mask = 0;
        int bits = count;
        if (!any) {
            mask |= 1;
            bits++;
        }
        for (int i = count - 1; i >= 0; i--) {
            mask <<= 1;
            if (considered[i]) {
                mask |= 1;
            }
        }
        int end = fullStartBit + bits;
        int buffer = (end - 1) / 32;
        if (buffer != fullStartBit / 32) {
            return new MaskResult(mask, buffer, 0, buffer * 32 + bits);
        }
        int offset = fullStartBit % 32;
        return new MaskResult(mask << offset, buffer, offset, end);
    }
}
