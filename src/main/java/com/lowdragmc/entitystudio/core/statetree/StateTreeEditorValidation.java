package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * <b>What every edit of a tree is followed by</b> — Unreal's {@code ValidateStateTree} ({@code StateTreeEditingSubsystem.cpp:121-384},
 * run by every {@code UpdateAsset}): the states' parents set again, duplicated ids made unique, bindings into what is gone
 * dropped, link names caught up with the states they name, what the schema forbids cleared, the theme colours kept whole.
 * It never fixes what an author should see is broken: a binding whose <i>source</i> is gone stays (Unreal's
 * {@code AutoRemoveSourcePathInvalidEditorBindings} is off), a transition to a state that is gone keeps its id.
 */
public final class StateTreeEditorValidation {

    private StateTreeEditorValidation() {
    }

    /** Runs every step, in Unreal's order. */
    public static void validate(StateTreeEditorData data) {
        data.reparentStates();
        fixDuplicateIds(data);
        removeInvalidBindings(data);
        refreshLinkNames(data);
        enforceSchema(data);
        fixColors(data);
    }

    /**
     * Unreal's {@code FixDuplicateIDs} ({@code StateTreeEditorData.cpp:910-1074}): a node whose id another already has gets a
     * new one, and the bindings into the first are copied onto it ({@code CopyBindings}).
     *
     * <p>⚠️ States and transitions too, which Unreal leaves: its own copies always get new ones, so only a file written by
     * hand could repeat one — and a repeated state id makes every link to it ambiguous.
     */
    public static void fixDuplicateIds(StateTreeEditorData data) {
        Set<UUID> seen = new HashSet<>();
        Map<UUID, List<UUID>> copies = new HashMap<>();
        for (StateTreeEditorNode<?> node : data.evaluators) {
            fixNode(node, seen, copies);
        }
        for (StateTreeEditorNode<?> node : data.globalTasks) {
            fixNode(node, seen, copies);
        }
        data.forEachState(state -> {
            if (!seen.add(state.id)) {
                UUID old = state.id;
                state.id = UUID.randomUUID();
                copies.computeIfAbsent(old, k -> new ArrayList<>()).add(state.id);
            }
            for (StateTreeEditorNode<?> node : StateTreeEditorOps.nodesOf(state)) {
                fixNode(node, seen, copies);
            }
            for (StateTreeEditorTransition transition : state.transitions) {
                if (!seen.add(transition.id)) {
                    transition.id = UUID.randomUUID();
                }
            }
        });
        if (copies.isEmpty()) {
            return;
        }
        List<StateTreeEditorPropertyBinding> added = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            UUID target = binding.targetPath().structId();
            for (UUID copy : copies.getOrDefault(target, List.of())) {
                added.add(new StateTreeEditorPropertyBinding(binding.sourcePath(),
                        binding.targetPath().withStructId(copy), binding.output()));
            }
        }
        data.bindings.addAll(added);
    }

    private static void fixNode(StateTreeEditorNode<?> node, Set<UUID> seen, Map<UUID, List<UUID>> copies) {
        if (node == null || seen.add(node.id)) {
            return;
        }
        UUID old = node.id;
        UUID oldStruct = node.nodeId();
        node.id = UUID.randomUUID();
        copies.computeIfAbsent(old, k -> new ArrayList<>()).add(node.id);
        copies.computeIfAbsent(oldStruct, k -> new ArrayList<>()).add(node.nodeId());
    }

    /**
     * Unreal's {@code RemoveInvalidBindings} ({@code StateTreeEditorData.cpp:1230-1245}): a binding whose target struct is gone,
     * or whose target path no longer resolves in it, is dropped — resolved against the struct's value where there is one, so
     * an element past the end of a list made shorter goes, as does a path onto the struct itself
     * ({@code PropertyBindingBindingCollection.cpp:235-252}); one whose source is gone is kept, so the author sees it.
     *
     * <p>⚠️ A binding into a node of a type this build does not have is kept: the node is kept as it was read
     * ({@link StateTreeUnknownNode}) to be saved back whole, and so is what is bound into it. Unreal drops both — its node is
     * empty once its struct cannot be loaded.
     */
    public static void removeInvalidBindings(StateTreeEditorData data) {
        Map<UUID, StateTreeEditorStructs.Struct> structs = new HashMap<>();
        for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.global(data)) {
            structs.putIfAbsent(struct.id(), struct);
        }
        Set<UUID> unknown = new HashSet<>();
        unknownNodes(data.evaluators, unknown);
        unknownNodes(data.globalTasks, unknown);
        data.forEachState(state -> {
            for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.ofState(state)) {
                structs.putIfAbsent(struct.id(), struct);
            }
            unknownNodes(StateTreeEditorOps.nodesOf(state), unknown);
        });
        data.bindings.removeIf(binding -> {
            UUID target = binding.targetPath().structId();
            if (target != null && unknown.contains(target)) {
                return false;
            }
            StateTreeEditorStructs.Struct struct = target == null ? null : structs.get(target);
            if (struct == null) {
                return true;
            }
            StateTreePropertyAccess.Layout layout = StateTreeEditorStructs.layoutOf(data, struct);
            if (layout == null) {
                return true;
            }
            Object value = StateTreeEditorBindings.rootValue(data, struct);
            if (value == null) {
                return StateTreePropertyAccess.resolve(layout, binding.targetPath(), new StringBuilder()) == null;
            }
            return binding.targetPath().isEmpty() || StateTreePropertyAccess.resolveWithValue(layout, value,
                    binding.targetPath(), new StringBuilder()) == null;
        });
    }

    private static void unknownNodes(List<StateTreeEditorNode<?>> nodes, Set<UUID> into) {
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null && node.getNode() instanceof StateTreeUnknownNode) {
                into.add(node.id);
                into.add(node.nodeId());
            }
        }
    }

    /**
     * Unreal's {@code ValidateLinkedStates} ({@code StateTreeEditingSubsystem.cpp:139-190}): a link to a state takes the
     * state's name now; a link to a state that is gone is left as it is, for the picker to show it cannot be found.
     */
    public static void refreshLinkNames(StateTreeEditorData data) {
        Map<UUID, StateTreeEditorState> byId = new HashMap<>();
        data.forEachState(state -> byId.putIfAbsent(state.id, state));
        data.forEachState(state -> {
            refresh(state.linkedSubtree, byId);
            for (StateTreeEditorTransition transition : state.transitions) {
                refresh(transition.state, byId);
            }
        });
    }

    private static void refresh(StateTreeStateLink link, Map<UUID, StateTreeEditorState> byId) {
        if (link != null && link.linkType == TransitionType.GOTO_STATE && link.id != null) {
            StateTreeEditorState target = byId.get(link.id);
            if (target != null) {
                link.name = target.name;
            }
        }
    }

    /**
     * Unreal's {@code UStateTreeEditorSchema::Validate} ({@code StateTreeEditorSchema.cpp:13-76}): what the schema does not
     * allow is cleared — evaluators, enter conditions, considerations, and the task list a state does not use: with one task
     * a state its tasks (its single task named after it), with many its single task. A tree with no schema is left alone.
     */
    public static void enforceSchema(StateTreeEditorData data) {
        StateTreeSchema schema = data.schema;
        if (schema == null) {
            return;
        }
        if (!schema.allowEvaluators()) {
            data.evaluators.clear();
        }
        data.forEachState(state -> {
            if (!schema.allowEnterConditions()) {
                state.enterConditions.clear();
            }
            if (!schema.allowUtilityConsiderations()) {
                state.considerations.clear();
            }
            if (!schema.allowMultipleTasks()) {
                state.tasks.clear();
                if (state.singleTask != null && state.singleTask.getNode() instanceof StateTreeTaskBase task) {
                    task.name = state.name;
                }
            } else {
                state.singleTask = null;
            }
        });
    }

    /**
     * After an edit of the theme ({@code StateTreeEditorData.cpp:262-280}): a theme left with no colour gets the default one
     * back, and a state whose colour is gone goes back to the default one's id — drawn in the default colour even when the
     * theme no longer has it ({@link StateTreeEditorData#colorOf}).
     */
    public static void fixColors(StateTreeEditorData data) {
        if (data.colors.isEmpty()) {
            data.colors.add(StateTreeEditorColor.defaultColor());
        }
        Set<UUID> ids = new HashSet<>();
        for (StateTreeEditorColor color : data.colors) {
            ids.add(color.id);
        }
        data.forEachState(state -> {
            if (!ids.contains(state.colorRef)) {
                state.colorRef = StateTreeEditorColor.DEFAULT_ID;
            }
        });
    }
}
