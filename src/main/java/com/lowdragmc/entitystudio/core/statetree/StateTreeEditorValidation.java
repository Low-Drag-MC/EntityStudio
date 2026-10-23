package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * <b>What every edit of a tree is followed by</b> — Unreal's {@code ValidateStateTree}
 * ({@code StateTreeEditingSubsystem.cpp:121-384}, run by every {@code UpdateAsset}): the states' parents set again,
 * duplicated ids made unique, a bag node's data made its node's layout again, linked states' parameters made what they
 * link again, bindings following renamed properties and those into what is gone dropped, link names caught up with the
 * states they name, what the schema forbids cleared, the theme colours kept whole. It never fixes what an author should
 * see is broken: a binding whose <i>source</i> is gone stays (Unreal's {@code AutoRemoveSourcePathInvalidEditorBindings}
 * is off), a transition to a state that is gone keeps its id.
 */
public final class StateTreeEditorValidation {

    private StateTreeEditorValidation() {
    }

    /**
     * Runs every step in Unreal's order but for three: bag nodes are made their layout first (Unreal does it at load,
     * {@code CallPostLoadOnNodes}); linked states' parameters follow what they link before the bindings are looked at —
     * Unreal makes them follow as it happens ({@code OnStateParametersChanged}, {@code StateTreeEditorMode.cpp:137-158}; a
     * linked asset's compile, {@code StateTreeState.cpp:115-121}), before the edit's validation, so a binding into a
     * parameter that went is dropped by that same validation; and bindings are updated before the invalid ones are dropped —
     * Unreal drops then updates ({@code StateTreeEditingSubsystem.cpp:357-358}), resolving with redirects in both; here the
     * dropping sees renames already followed, so the same bindings go.
     */
    public static void validate(StateTreeEditorData data) {
        data.reparentStates();
        fixDuplicateIds(data);
        refreshNodeBags(data);
        updateLinkedStateParameters(data);
        updateBindings(data);
        removeInvalidBindings(data);
        refreshLinkNames(data);
        enforceSchema(data);
        fixColors(data);
    }

    /**
     * Every node follows what it is made from ({@link StateTreeNodeBase#followSourceAsset}), and a node whose instance data
     * is a bag ({@link StateTreeNodeBase#getInstanceDataBag}) gets its node's layout again — properties added, gone, renamed
     * or retyped where it is made from, the values that still fit kept and those no author changed at the new defaults
     * ({@link StateTreePropertyBag#reconcile}): Unreal's {@code CallPostLoadOnNodes} making a node's instance object again
     * for a class that changed ({@code StateTreeEditorData.cpp:1247-1266}). A node that cannot tell its layout now keeps the
     * bag it has.
     */
    public static void refreshNodeBags(StateTreeEditorData data) {
        forEachNode(data, node -> {
            StateTreeNodeBase owner = node.getNode();
            if (owner == null) {
                return;
            }
            owner.followSourceAsset();
            if (owner.getInstanceDataType() != StateTreePropertyBag.class) {
                return;
            }
            StateTreePropertyBag layout = owner.getInstanceDataBag();
            if (layout == null) {
                return;
            }
            if (node.instanceData() instanceof StateTreePropertyBag bag) {
                bag.reconcile(layout);
            } else {
                node.setInstanceData(layout.newInstance());
            }
        });
    }

    /**
     * Unreal's {@code UpdateBindings} ({@code StateTreeEditorData.cpp:1179-1228}): every binding's paths resolved with
     * redirects and written back — a segment through a bag names its property as it is called now, by its id
     * ({@link StateTreePropertyAccess#refresh}) — so a property renamed keeps what is bound to and from it. A path that does
     * not resolve is left as it is, for the next steps and the compiler to judge.
     */
    public static void updateBindings(StateTreeEditorData data) {
        Map<UUID, StateTreeEditorStructs.Struct> structs = structsById(data);
        for (int i = 0; i < data.bindings.size(); i++) {
            StateTreeEditorPropertyBinding binding = data.bindings.get(i);
            PropertyBindingPath source = refreshed(data, structs, binding.sourcePath());
            PropertyBindingPath target = refreshed(data, structs, binding.targetPath());
            if (source != binding.sourcePath() || target != binding.targetPath()) {
                data.bindings.set(i, binding.withPaths(source, target));
            }
        }
    }

    private static PropertyBindingPath refreshed(StateTreeEditorData data, Map<UUID, StateTreeEditorStructs.Struct> structs,
                                                 PropertyBindingPath path) {
        StateTreeEditorStructs.Struct struct = path.structId() == null ? null : structs.get(path.structId());
        StateTreePropertyAccess.Layout layout = struct == null ? null : StateTreeEditorStructs.layoutOf(data, struct);
        PropertyBindingPath refreshed = layout == null ? null : StateTreePropertyAccess.refresh(layout, path);
        return refreshed == null ? path : refreshed;
    }

    private static Map<UUID, StateTreeEditorStructs.Struct> structsById(StateTreeEditorData data) {
        Map<UUID, StateTreeEditorStructs.Struct> structs = new HashMap<>();
        for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.global(data)) {
            structs.putIfAbsent(struct.id(), struct);
        }
        data.forEachState(state -> {
            for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.ofState(data, state)) {
                structs.putIfAbsent(struct.id(), struct);
            }
        });
        return structs;
    }

    /**
     * What each node is made from now ({@link StateTreeNodeBase#getSourceAsset}), by the node's id — those made of nothing
     * else left out: what an open editor holds on to, to see by identity that an asset of its tree's was saved.
     */
    public static Map<UUID, Object> sourceAssets(StateTreeEditorData data) {
        Map<UUID, Object> assets = new HashMap<>();
        forEachNode(data, node -> {
            Object asset = node.getNode() == null ? null : node.getNode().getSourceAsset();
            if (asset != null) {
                assets.put(node.id, asset);
            }
        });
        return assets;
    }

    private static void forEachNode(StateTreeEditorData data, Consumer<StateTreeEditorNode<?>> action) {
        for (StateTreeEditorNode<?> node : data.evaluators) {
            if (node != null) {
                action.accept(node);
            }
        }
        for (StateTreeEditorNode<?> node : data.globalTasks) {
            if (node != null) {
                action.accept(node);
            }
        }
        data.forEachState(state -> {
            for (StateTreeEditorNode<?> node : StateTreeEditorOps.nodesOf(state)) {
                if (node != null) {
                    action.accept(node);
                }
            }
        });
        // the property functions, which the bindings hold
        for (StateTreeEditorPropertyBinding binding : List.copyOf(data.bindings)) {
            if (binding.function() != null) {
                action.accept(binding.function());
            }
        }
    }

    /**
     * Unreal's {@code FixDuplicateIDs} ({@code StateTreeEditorData.cpp:910-1074}): a node whose id another already has gets a
     * new one, and the bindings into the first are copied onto it ({@code CopyBindings}).
     *
     * <p>States and transitions too, which Unreal leaves: its own copies always get new ones, so only a file written by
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
        // Unreal's CopyBindingsInternal (StateTreeEditorPropertyBindings.cpp:123-157): a function binding is made again with a
        // new function of the same type, as its defaults, and what was bound into the old function copied onto the new one
        List<UUID[]> pending = new ArrayList<>();
        copies.forEach((from, tos) -> tos.forEach(to -> pending.add(new UUID[]{from, to})));
        List<StateTreeEditorPropertyBinding> existing = List.copyOf(data.bindings);
        List<StateTreeEditorPropertyBinding> added = new ArrayList<>();
        for (int i = 0; i < pending.size(); i++) {
            UUID from = pending.get(i)[0];
            UUID to = pending.get(i)[1];
            for (StateTreeEditorPropertyBinding binding : existing) {
                if (!from.equals(binding.targetPath().structId())) {
                    continue;
                }
                PropertyBindingPath target = binding.targetPath().withStructId(to);
                StateTreeEditorNode<?> function = binding.function();
                if (function == null) {
                    added.add(new StateTreeEditorPropertyBinding(binding.sourcePath(), target, binding.output()));
                    continue;
                }
                StateTreeEditorNode<?> fresh = freshFunction(function);
                added.add(new StateTreeEditorPropertyBinding(binding.sourcePath().withStructId(fresh.id), target, false,
                        fresh));
                pending.add(new UUID[]{function.id, fresh.id});
            }
        }
        data.bindings.addAll(added);
    }

    /** A new function of {@code function}'s type, as its defaults — one of a type this build does not have, a copy. */
    private static StateTreeEditorNode<?> freshFunction(StateTreeEditorNode<?> function) {
        StateTreeNodeBase node = function.getNode();
        StateTreeNodeTypes.Type type = node == null || node instanceof StateTreeUnknownNode ? null
                : StateTreeNodeTypes.byClass(node.getClass());
        if (type != null) {
            return new StateTreeEditorNode<>(type.create());
        }
        StateTreeEditorNode<?> copy = StateTreeEditorOps.copyNode(function);
        copy.id = UUID.randomUUID();
        return copy;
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
     * Unreal's {@code RemoveInvalidBindings} ({@code StateTreeEditorData.cpp:1230-1245}): a binding whose target struct is
     * gone, or whose target path no longer resolves in it, is dropped — resolved against the struct's value where there is
     * one, so an element past the end of a list made shorter goes, as does a path onto the struct itself
     * ({@code PropertyBindingBindingCollection.cpp:235-252}).
     *
     * <p>A binding into a node of a type this build does not have is kept: the node is kept as it was read
     * ({@link StateTreeUnknownNode}) to be saved back whole, and so is what is bound into it. Unreal drops both — its node is
     * empty once its struct cannot be loaded. So is one into the data of a bag node whose layout cannot be told now (what it
     * is made from cannot be read): its bag holds only what its file kept, the values that differed from the defaults.
     */
    public static void removeInvalidBindings(StateTreeEditorData data) {
        Map<UUID, StateTreeEditorStructs.Struct> structs = structsById(data);
        Set<UUID> unknown = new HashSet<>();
        forEachNode(data, node -> {
            StateTreeNodeBase owner = node.getNode();
            if (owner instanceof StateTreeUnknownNode) {
                unknown.add(node.id);
                unknown.add(node.nodeId());
            } else if (owner != null && owner.getInstanceDataType() == StateTreePropertyBag.class
                    && owner.getInstanceDataBag() == null) {
                unknown.add(node.id);
            }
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

    /**
     * Unreal's {@code ValidateLinkedStates} ({@code StateTreeEditingSubsystem.cpp:139-190}): a link to a state takes the
     * state's current name; a link to a state that is gone is left as it is, for the picker to show it cannot be found.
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
     * Unreal's {@code UpdateLinkedStateParameters} ({@code StateTreeEditingSubsystem.cpp:283-296}): every Linked and Linked
     * Asset state's parameters made what it links again ({@link StateTreeEditorOps#updateParametersFromLinkedSubtree}) — a
     * subtree's parameter added, renamed, retyped or taken away, an asset compiled with others; a Linked state whose subtree
     * is gone has none. ⚠️ A Linked Asset state whose asset is named but not found now keeps what it has: Unreal's pointer
     * is null only once the asset is gone, our reference also finds nothing while the asset is not on this side, does not
     * compile, or is being compiled further up (assets linking each other) — clearing then would lose its overrides.
     */
    public static void updateLinkedStateParameters(StateTreeEditorData data) {
        data.forEachState(state -> {
            boolean follows = state.type == StateTreeTypes.StateType.LINKED
                    || state.type == StateTreeTypes.StateType.LINKED_ASSET
                    && (state.linkedAsset == null || data.assets.get(state.linkedAsset) != null);
            if (follows) {
                StateTreeEditorOps.updateParametersFromLinkedSubtree(data, state);
            }
        });
    }

    /**
     * Unreal's {@code UStateTreeEditorSchema::Validate} ({@code StateTreeEditorSchema.cpp:13-76}): what the schema does not
     * allow is cleared — evaluators, enter conditions, considerations, and the task list a state does not use: under a
     * one-task schema its tasks (its single task named after the state), else its single task. No schema, no change.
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
