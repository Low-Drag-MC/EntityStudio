package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The structs an edited tree offers to bindings</b> — Unreal's {@code UStateTreeEditorData} visitors
 * ({@code StateTreeEditorData.cpp:340-481, :1268-1610, :1686-1808}): every struct a binding can name, in Unreal's order, and
 * which of them a given target may read — what the compiler checks and what the editor's binding menu lists.
 *
 * <p>The property functions bound into a struct come right before it, each one's own before it
 * ({@code VisitStructBoundPropertyFunctions}): found through the bindings, so a function whose binding is gone is no struct.
 */
public final class StateTreeEditorStructs {

    private StateTreeEditorStructs() {}

    /**
     * One struct: its id, what kind of data it is, the state and the transition it belongs to (null for global ones), and the
     * editor node it is the instance data of — or the node struct of, when {@code nodeStruct} — if it is a node's. A
     * property function belongs where the struct it is bound into does.
     */
    public record Struct(
            UUID id,
            Source kind,
            @Nullable StateTreeEditorState state,
            @Nullable StateTreeEditorTransition transition,
            @Nullable StateTreeEditorNode<?> node,
            boolean nodeStruct) {}

    /** The global structs in Unreal's order: root parameters, context, evaluators, global tasks. */
    public static List<Struct> global(StateTreeEditorData data) {
        List<Struct> out = new ArrayList<>();
        out.add(new Struct(data.rootParametersId, Source.GLOBAL_PARAMETER, null, null, null, false));
        if (data.schema != null) {
            for (StateTreeSchema.ContextDataDesc desc : data.schema.contextData()) {
                out.add(new Struct(desc.id(), Source.CONTEXT, null, null, null, false));
            }
        }
        for (StateTreeEditorNode<?> node : data.evaluators) {
            if (node != null) {
                addFunctions(out, data, node.id, null, null);
                if (node.getNode() != null) {
                    out.add(new Struct(node.id, Source.EVALUATOR, null, null, node, false));
                    out.add(new Struct(node.nodeId(), Source.EVALUATOR, null, null, node, true));
                }
            }
        }
        for (StateTreeEditorNode<?> node : data.globalTasks) {
            if (node != null) {
                addFunctions(out, data, node.id, null, null);
                if (node.getNode() != null) {
                    out.add(new Struct(node.id, Source.GLOBAL_TASK, null, null, node, false));
                    out.add(new Struct(node.nodeId(), Source.GLOBAL_TASK, null, null, node, true));
                }
            }
        }
        return out;
    }

    /**
     * One state's structs in Unreal's order ({@code VisitStateNodes}): parameters, the enter event, enter conditions,
     * considerations, tasks, the single task, then per transition the transition, its event and its conditions.
     */
    public static List<Struct> ofState(StateTreeEditorData data, StateTreeEditorState state) {
        List<Struct> out = new ArrayList<>();
        addFunctions(out, data, state.parametersId, state, null);
        out.add(new Struct(state.parametersId, Source.STATE_PARAMETER, state, null, null, false));
        if (state.hasRequiredEventToEnter) {
            out.add(new Struct(state.eventId(), Source.STATE_EVENT, state, null, null, false));
        }
        for (StateTreeEditorNode<?> node : state.enterConditions) {
            addNode(
                    out,
                    data,
                    node,
                    node != null && node.getNode() instanceof StateTreeConditionBase,
                    Source.CONDITION,
                    state,
                    null);
        }
        for (StateTreeEditorNode<?> node : state.considerations) {
            addNode(
                    out,
                    data,
                    node,
                    node != null && node.getNode() instanceof StateTreeConsiderationBase,
                    Source.CONSIDERATION,
                    state,
                    null);
        }
        for (StateTreeEditorNode<?> node : state.tasks) {
            addNode(
                    out,
                    data,
                    node,
                    node != null && node.getNode() instanceof StateTreeTaskBase,
                    Source.TASK,
                    state,
                    null);
        }
        if (state.singleTask != null && state.singleTask.getNode() instanceof StateTreeTaskBase) {
            addNode(out, data, state.singleTask, true, Source.TASK, state, null);
        }
        for (StateTreeEditorTransition transition : state.transitions) {
            out.add(new Struct(transition.id, Source.NONE, state, transition, null, false));
            if (transition.trigger == TransitionTrigger.ON_EVENT) {
                out.add(new Struct(transition.eventId(), Source.TRANSITION_EVENT, state, transition, null, false));
            }
            for (StateTreeEditorNode<?> node : transition.conditions) {
                addNode(
                        out,
                        data,
                        node,
                        node != null && node.getNode() instanceof StateTreeConditionBase,
                        Source.CONDITION,
                        state,
                        transition);
            }
        }
        return out;
    }

    /**
     * Whether a Linked Asset state's bindings keep a linked override from running another tree in its place — Unreal's
     * {@code bCanOverrideLinkedAssetAtRuntime} made false ({@code StateTreeCompiler.cpp:935-951}) and the Details warning
     * "Override will be disabled because of the binding(s)." ({@code StateTreeStateDetails.cpp:513-534}): it has a tag (an
     * override finds it by), and a binding into one of its own structs ({@code VisitStateBindings}) reads or writes its
     * parameters.
     */
    public static boolean linkedAssetOverrideDisabled(StateTreeEditorData data, StateTreeEditorState state) {
        if (state.type != StateType.LINKED_ASSET || !state.tag.isValid()) {
            return false;
        }
        for (Struct struct : ofState(data, state)) {
            for (StateTreeEditorPropertyBinding binding : data.bindings) {
                if (struct.id().equals(binding.targetPath().structId())
                        && (state.parametersId.equals(binding.sourcePath().structId())
                                || state.parametersId.equals(
                                        binding.targetPath().structId()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The functions bound into {@code node}, then — when it is of the list's kind — the node itself. */
    private static void addNode(
            List<Struct> out,
            StateTreeEditorData data,
            @Nullable StateTreeEditorNode<?> node,
            boolean ofKind,
            Source kind,
            StateTreeEditorState state,
            @Nullable StateTreeEditorTransition transition) {
        if (node == null) {
            return;
        }
        addFunctions(out, data, node.id, state, transition);
        if (ofKind) {
            out.add(new Struct(node.id, kind, state, transition, node, false));
            out.add(new Struct(node.nodeId(), kind, state, transition, node, true));
        }
    }

    /**
     * Unreal's {@code VisitStructBoundPropertyFunctions} ({@code StateTreeEditorData.cpp:1566-1610}): of the bindings into
     * {@code structId}, in order, each function's own bound functions, then its data and its node struct. A function bound
     * — by a file written by hand — into itself or one of its own is not gone into again.
     */
    private static void addFunctions(
            List<Struct> out,
            StateTreeEditorData data,
            UUID structId,
            @Nullable StateTreeEditorState state,
            @Nullable StateTreeEditorTransition transition) {
        addFunctions(out, data, structId, state, transition, new HashSet<>());
    }

    private static void addFunctions(
            List<Struct> out,
            StateTreeEditorData data,
            UUID structId,
            @Nullable StateTreeEditorState state,
            @Nullable StateTreeEditorTransition transition,
            Set<UUID> inside) {
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            StateTreeEditorNode<?> function = binding.function();
            if (function == null || !structId.equals(binding.targetPath().structId()) || !inside.add(function.id)) {
                continue;
            }
            addFunctions(out, data, function.id, state, transition, inside);
            if (function.getNode() != null) {
                out.add(new Struct(function.id, Source.PROPERTY_FUNCTION, state, transition, function, false));
                out.add(new Struct(function.nodeId(), Source.PROPERTY_FUNCTION, state, transition, function, true));
            }
            inside.remove(function.id);
        }
    }

    /** The struct with this id, or null. */
    @Nullable
    public static Struct find(StateTreeEditorData data, UUID id) {
        for (Struct struct : global(data)) {
            if (struct.id().equals(id)) {
                return struct;
            }
        }
        Struct[] found = new Struct[1];
        data.forEachState(state -> {
            if (found[0] == null) {
                for (Struct struct : ofState(data, state)) {
                    if (struct.id().equals(id)) {
                        found[0] = struct;
                        return;
                    }
                }
            }
        });
        return found[0];
    }

    /**
     * What a struct holds, for resolving a path in it: a bag for parameters, an event for an enter or transition event, the
     * class of a node's instance data (its bag, for a node whose properties are one) or of the node itself, the context's
     * class; null for a transition, which holds nothing a binding names.
     */
    @Nullable
    public static StateTreePropertyAccess.Layout layoutOf(StateTreeEditorData data, Struct struct) {
        return switch (struct.kind()) {
            case GLOBAL_PARAMETER -> new StateTreePropertyAccess.BagLayout(data.rootParameters);
            case STATE_PARAMETER ->
                struct.state() == null ? null : new StateTreePropertyAccess.BagLayout(struct.state().parameters);
            case STATE_EVENT ->
                struct.state() == null
                        ? null
                        : new StateTreePropertyAccess.EventLayout(struct.state().requiredEventToEnter.payloadStruct);
            case TRANSITION_EVENT ->
                struct.transition() == null
                        ? null
                        : new StateTreePropertyAccess.EventLayout(struct.transition().requiredEvent.payloadStruct);
            case CONTEXT -> {
                if (data.schema == null) {
                    yield null;
                }
                for (StateTreeSchema.ContextDataDesc desc : data.schema.contextData()) {
                    if (desc.id().equals(struct.id())) {
                        yield new StateTreePropertyAccess.ClassLayout(desc.type());
                    }
                }
                yield null;
            }
            default -> {
                StateTreeEditorNode<?> node = struct.node();
                if (node == null || node.getNode() == null) {
                    yield null;
                }
                if (struct.nodeStruct()) {
                    yield new StateTreePropertyAccess.ClassLayout(node.getNode().getClass());
                }
                if (node.instanceData() instanceof StateTreePropertyBag bag) {
                    yield new StateTreePropertyAccess.BagLayout(bag);
                }
                Class<?> instanceType = node.getNode().getInstanceDataType();
                yield instanceType == null ? null : new StateTreePropertyAccess.ClassLayout(instanceType);
            }
        };
    }

    /**
     * Unreal's {@code GetBindableStructs} / {@code GetAccessibleStructsInExecutionPath}, in its order: the global structs
     * before the target; then down the path from the top (or the subtree root) to the target's state, each state's
     * parameters, enter event and tasks before the target — and in the target's own state, the event of the transition
     * whose condition the target is (or whose condition a function the target is belongs to), and the functions before the
     * target that belong to it.
     */
    public static List<Struct> accessible(StateTreeEditorData data, UUID targetId) {
        List<Struct> out = new ArrayList<>();
        for (Struct struct : global(data)) {
            if (struct.id().equals(targetId)) {
                return out;
            }
            out.add(struct);
        }
        Struct target = find(data, targetId);
        if (target == null || target.state() == null) {
            return out;
        }
        boolean targetIsFunction = target.kind() == Source.PROPERTY_FUNCTION;
        List<StateTreeEditorState> path = new ArrayList<>();
        for (StateTreeEditorState state = target.state(); state != null; state = state.parent) {
            path.add(0, state);
            if (state.type == StateType.SUBTREE) {
                break;
            }
        }
        StateTreeEditorState last = path.get(path.size() - 1);
        List<Struct> collected = new ArrayList<>();
        for (StateTreeEditorState state : path) {
            for (Struct struct : ofState(data, state)) {
                if (struct.id().equals(targetId)) {
                    out.addAll(collected);
                    return out;
                }
                switch (struct.kind()) {
                    case STATE_PARAMETER, STATE_EVENT, TASK -> collected.add(struct);
                    case TRANSITION_EVENT -> {
                        if (state == last
                                && owningTransition(data, state, targetId, targetIsFunction) == struct.transition()) {
                            collected.add(struct);
                        }
                    }
                    case PROPERTY_FUNCTION -> {
                        if (state == last && isPropertyFunctionOwnedByNode(data, targetId, struct.id())) {
                            collected.add(struct);
                        }
                    }
                    default -> {}
                }
            }
        }
        return out;
    }

    /**
     * {@code StateTreeEditorData.cpp:419-447}: the first of the state's transitions with a condition that is the target — or,
     * for a function, that the function belongs to ({@link #isPropertyFunctionOwnedByNode}) — or null.
     */
    @Nullable
    private static StateTreeEditorTransition owningTransition(
            StateTreeEditorData data, StateTreeEditorState state, UUID targetId, boolean targetIsFunction) {
        for (StateTreeEditorTransition transition : state.transitions) {
            for (StateTreeEditorNode<?> condition : transition.conditions) {
                if (condition != null
                        && (condition.id.equals(targetId)
                                || (targetIsFunction && isPropertyFunctionOwnedByNode(data, condition.id, targetId)))) {
                    return transition;
                }
            }
        }
        return null;
    }

    /**
     * Unreal's {@code IsPropertyFunctionOwnedByNode} ({@code StateTreeEditorData.cpp:58-77}), as it is: up the chain from the
     * function, a binding at a time in order — and true as soon as any binding at all is into {@code nodeId}, whether or not
     * it is on that chain. ⚠️ Unreal's own slip, kept (doc 52 §4.18.5): a function's inputs are offered the event of the
     * first transition whose condition has any binding, not only their own one's.
     */
    static boolean isPropertyFunctionOwnedByNode(StateTreeEditorData data, UUID nodeId, UUID functionId) {
        UUID chain = functionId;
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            UUID target = binding.targetPath().structId();
            if (nodeId.equals(target)) {
                return true;
            }
            if (binding.function() != null && binding.function().id.equals(chain)) {
                chain = target;
            }
        }
        return false;
    }
}
