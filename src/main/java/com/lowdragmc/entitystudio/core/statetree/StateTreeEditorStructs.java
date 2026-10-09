package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * <b>The structs an edited tree offers to bindings</b> — Unreal's {@code UStateTreeEditorData} visitors
 * ({@code StateTreeEditorData.cpp:340-481, :1268-1564, :1686-1808}): every struct a binding can name, in Unreal's order, and
 * which of them a given target may read — what the compiler checks and what the editor's binding menu lists.
 */
public final class StateTreeEditorStructs {

    private StateTreeEditorStructs() {
    }

    /**
     * One struct: its id, what kind of data it is, the state and the transition it belongs to (null for global ones), and the
     * editor node it is the instance data of — or the node struct of, when {@code nodeStruct} — if it is a node's.
     */
    public record Struct(UUID id, Source kind, @Nullable StateTreeEditorState state,
                         @Nullable StateTreeEditorTransition transition, @Nullable StateTreeEditorNode<?> node,
                         boolean nodeStruct) {
    }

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
            if (node != null && node.getNode() != null) {
                out.add(new Struct(node.id, Source.EVALUATOR, null, null, node, false));
                out.add(new Struct(node.nodeId(), Source.EVALUATOR, null, null, node, true));
            }
        }
        for (StateTreeEditorNode<?> node : data.globalTasks) {
            if (node != null && node.getNode() != null) {
                out.add(new Struct(node.id, Source.GLOBAL_TASK, null, null, node, false));
                out.add(new Struct(node.nodeId(), Source.GLOBAL_TASK, null, null, node, true));
            }
        }
        return out;
    }

    /**
     * One state's structs in Unreal's order ({@code VisitStateNodes}): parameters, the enter event, enter conditions,
     * considerations, tasks, the single task, then per transition the transition, its event and its conditions.
     */
    public static List<Struct> ofState(StateTreeEditorState state) {
        List<Struct> out = new ArrayList<>();
        out.add(new Struct(state.parametersId, Source.STATE_PARAMETER, state, null, null, false));
        if (state.hasRequiredEventToEnter) {
            out.add(new Struct(state.eventId(), Source.STATE_EVENT, state, null, null, false));
        }
        for (StateTreeEditorNode<?> node : state.enterConditions) {
            if (node != null && node.getNode() instanceof StateTreeConditionBase) {
                addNode(out, node, Source.CONDITION, state, null);
            }
        }
        for (StateTreeEditorNode<?> node : state.considerations) {
            if (node != null && node.getNode() instanceof StateTreeConsiderationBase) {
                addNode(out, node, Source.CONSIDERATION, state, null);
            }
        }
        for (StateTreeEditorNode<?> node : state.tasks) {
            if (node != null && node.getNode() instanceof StateTreeTaskBase) {
                addNode(out, node, Source.TASK, state, null);
            }
        }
        if (state.singleTask != null && state.singleTask.getNode() instanceof StateTreeTaskBase) {
            addNode(out, state.singleTask, Source.TASK, state, null);
        }
        for (StateTreeEditorTransition transition : state.transitions) {
            out.add(new Struct(transition.id, Source.NONE, state, transition, null, false));
            if (transition.trigger == TransitionTrigger.ON_EVENT) {
                out.add(new Struct(transition.eventId(), Source.TRANSITION_EVENT, state, transition, null, false));
            }
            for (StateTreeEditorNode<?> node : transition.conditions) {
                if (node != null && node.getNode() instanceof StateTreeConditionBase) {
                    addNode(out, node, Source.CONDITION, state, transition);
                }
            }
        }
        return out;
    }

    private static void addNode(List<Struct> out, StateTreeEditorNode<?> node, Source kind, StateTreeEditorState state,
                                @Nullable StateTreeEditorTransition transition) {
        out.add(new Struct(node.id, kind, state, transition, node, false));
        out.add(new Struct(node.nodeId(), kind, state, transition, node, true));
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
                for (Struct struct : ofState(state)) {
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
     * class of a node's instance data or of the node itself, the context's class; null for a transition, which holds nothing
     * a binding names.
     */
    @Nullable
    public static StateTreePropertyAccess.Layout layoutOf(StateTreeEditorData data, Struct struct) {
        return switch (struct.kind()) {
            case GLOBAL_PARAMETER -> new StateTreePropertyAccess.BagLayout(data.rootParameters);
            case STATE_PARAMETER -> struct.state() == null ? null
                    : new StateTreePropertyAccess.BagLayout(struct.state().parameters);
            case STATE_EVENT -> struct.state() == null ? null
                    : new StateTreePropertyAccess.EventLayout(struct.state().requiredEventToEnter.payloadStruct);
            case TRANSITION_EVENT -> struct.transition() == null ? null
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
                Class<?> instanceType = node.getNode().getInstanceDataType();
                yield instanceType == null ? null : new StateTreePropertyAccess.ClassLayout(instanceType);
            }
        };
    }

    /** Every struct's id — the global ones and every state's. */
    public static Set<UUID> allIds(StateTreeEditorData data) {
        Set<UUID> out = new HashSet<>();
        for (Struct struct : global(data)) {
            out.add(struct.id());
        }
        data.forEachState(state -> {
            for (Struct struct : ofState(state)) {
                out.add(struct.id());
            }
        });
        return out;
    }

    /**
     * Unreal's {@code GetBindableStructs} / {@code GetAccessibleStructsInExecutionPath}, in its order: the global structs
     * before the target; then down the path from the top (or the subtree root) to the target's state, each state's
     * parameters, enter event and tasks before the target — and the event of the transition whose condition the target is.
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
        List<StateTreeEditorState> path = new ArrayList<>();
        for (StateTreeEditorState state = target.state(); state != null; state = state.parent) {
            path.add(0, state);
            if (state.type == StateType.SUBTREE) {
                break;
            }
        }
        List<Struct> collected = new ArrayList<>();
        for (StateTreeEditorState state : path) {
            for (Struct struct : ofState(state)) {
                if (struct.id().equals(targetId)) {
                    out.addAll(collected);
                    return out;
                }
                switch (struct.kind()) {
                    case STATE_PARAMETER, STATE_EVENT, TASK -> collected.add(struct);
                    case TRANSITION_EVENT -> {
                        if (state == path.get(path.size() - 1) && target.transition() == struct.transition()
                                && target.kind() == Source.CONDITION) {
                            collected.add(struct);
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return out;
    }
}
