package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * <b>What the editor does to a tree</b> — the edits of Unreal's {@code FStateTreeViewModel} ({@code StateTreeViewModel.cpp})
 * and Details panels, as operations on the edited data alone: the editor wraps each in one undo step and runs
 * {@link StateTreeEditorValidation} after it.
 */
public final class StateTreeEditorOps {

    /** Where states dropped on another go — Unreal's drop zones Above / Onto / Below. */
    public enum Drop {
        BEFORE,
        /** Onto: the first child. */
        INTO,
        AFTER
    }

    private StateTreeEditorOps() {
    }

    // =====================================================================================================================
    // adding
    // =====================================================================================================================

    /**
     * Unreal's "+ Add State" ({@code SStateTreeView.cpp:752-783}, {@code StateTreeViewModel.cpp:1622-1687}): with a top state
     * selected, a child of it (opened); with another state, a sibling right after it; with none, the last child of the first
     * top state — or the first top state itself when the tree has none.
     */
    public static StateTreeEditorState addState(StateTreeEditorData data, @Nullable StateTreeEditorState selected) {
        if (selected == null) {
            if (data.subTrees.isEmpty()) {
                StateTreeEditorState state = newState();
                data.subTrees.add(state);
                return state;
            }
            return addChildState(data.subTrees.getFirst());
        }
        if (selected.parent == null) {
            return addChildState(selected);
        }
        return addSiblingState(data, selected);
    }

    /**
     * Add Sibling State ({@code StateTreeViewModel.cpp:1655-1683}): right after {@code state}; after a top state, a new
     * top-level subtree.
     */
    public static StateTreeEditorState addSiblingState(StateTreeEditorData data, StateTreeEditorState state) {
        StateTreeEditorState added = newState();
        List<StateTreeEditorState> siblings = siblingsOf(data, state);
        int index = siblings.indexOf(state);
        siblings.add(index < 0 ? siblings.size() : index + 1, added);
        added.parent = state.parent;
        return added;
    }

    /** Add Child State ({@code StateTreeViewModel.cpp:1689-1708}): the last child; the parent opened to show it. */
    public static StateTreeEditorState addChildState(StateTreeEditorState parent) {
        StateTreeEditorState added = newState();
        added.parent = parent;
        parent.children.add(added);
        parent.expanded = true;
        return added;
    }

    /**
     * A new state: no name — Unreal's {@code None}, which the editor opens for renaming — and Unreal's defaults
     * ({@code StateTreeState.h:419-428}).
     */
    private static StateTreeEditorState newState() {
        return new StateTreeEditorState("");
    }

    // =====================================================================================================================
    // the selection
    // =====================================================================================================================

    /**
     * Unreal's {@code RemoveContainedChildren} ({@code StateTreeViewModel.cpp:208-243}): those of {@code states} none of whose
     * ancestors are among them, in the order given — the selection's, which Unreal copies, moves and duplicates in.
     */
    public static List<StateTreeEditorState> topMost(Collection<StateTreeEditorState> states) {
        Set<StateTreeEditorState> among = identitySet(states);
        Set<StateTreeEditorState> taken = identitySet(List.of());
        List<StateTreeEditorState> out = new ArrayList<>();
        for (StateTreeEditorState state : states) {
            if (!hasAncestorIn(state, among) && taken.add(state)) {
                out.add(state);
            }
        }
        return out;
    }

    /** Whether {@code ancestor} is {@code state} or one of its ancestors. */
    public static boolean isSelfOrAncestor(StateTreeEditorState ancestor, StateTreeEditorState state) {
        for (StateTreeEditorState s = state; s != null; s = s.parent) {
            if (s == ancestor) {
                return true;
            }
        }
        return false;
    }

    // =====================================================================================================================
    // removing, moving, enabling
    // =====================================================================================================================

    /**
     * Delete ({@code StateTreeViewModel.cpp:1734-1788}): the top-most of {@code states}, with everything under them. Nothing
     * that pointed at them is touched — {@link StateTreeEditorValidation} drops the bindings into what went, and a
     * transition to a state that went keeps its id, shown as one that cannot be found.
     */
    public static void deleteStates(StateTreeEditorData data, Collection<StateTreeEditorState> states) {
        for (StateTreeEditorState state : topMost(states)) {
            siblingsOf(data, state).remove(state);
            state.parent = null;
        }
    }

    /**
     * Move ({@code StateTreeViewModel.cpp:2437-2570}): the top-most of {@code states}, in their order, before, into (as the
     * first children) or after {@code target}; before or after a top state, they become top-level subtrees. Their ids stay,
     * so transitions and bindings stay valid. Refused — nothing moved — when {@code target} is one of them or under one.
     */
    public static boolean moveStates(StateTreeEditorData data, Collection<StateTreeEditorState> states,
                                     StateTreeEditorState target, Drop drop) {
        List<StateTreeEditorState> moving = topMost(states);
        if (moving.isEmpty()) {
            return false;
        }
        for (StateTreeEditorState state : moving) {
            if (isSelfOrAncestor(state, target)) {
                return false;
            }
        }
        for (StateTreeEditorState state : moving) {
            siblingsOf(data, state).remove(state);
        }
        StateTreeEditorState parent = drop == Drop.INTO ? target : target.parent;
        List<StateTreeEditorState> into = drop == Drop.INTO ? target.children : siblingsOf(data, target);
        int index = switch (drop) {
            case INTO -> 0;
            case BEFORE -> into.indexOf(target);
            case AFTER -> into.indexOf(target) + 1;
        };
        into.addAll(Math.max(0, index), moving);
        for (StateTreeEditorState state : moving) {
            state.parent = parent;
        }
        if (drop == Drop.INTO) {
            target.expanded = true;
        }
        return true;
    }

    /** State Enabled ({@code StateTreeViewModel.cpp:2033-2054}). */
    public static void setEnabled(Collection<StateTreeEditorState> states, boolean enabled) {
        for (StateTreeEditorState state : states) {
            state.enabled = enabled;
        }
    }

    // =====================================================================================================================
    // a state's own settings
    // =====================================================================================================================

    /**
     * A state's Type changed ({@code StateTreeState.cpp:125-148, 200-240}): one that was Linked or Linked Asset has its
     * parameters and overrides cleared first; a Group has no tasks; a Linked or Linked Asset state is entered itself, has no
     * tasks and its parameters follow what it links (their layout fixed — it follows the type, no flag); only a Linked state
     * keeps a subtree link, only a Linked Asset one an asset. The single task is left as it is, as Unreal leaves it.
     */
    public static void setType(StateTreeEditorData data, StateTreeEditorState state, StateTreeTypes.StateType type) {
        if (state.type == type) {
            return;
        }
        if (state.type == StateTreeTypes.StateType.LINKED || state.type == StateTreeTypes.StateType.LINKED_ASSET) {
            state.parameters.clear();
            state.parameterOverrides.clear();
        }
        state.type = type;
        switch (type) {
            case GROUP -> state.tasks.clear();
            case LINKED, LINKED_ASSET -> {
                state.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_ENTER_STATE;
                state.tasks.clear();
            }
            default -> {
            }
        }
        if (type != StateTreeTypes.StateType.LINKED) {
            state.linkedSubtree = new StateTreeStateLink();
        }
        if (type != StateTreeTypes.StateType.LINKED_ASSET) {
            state.linkedAsset = null;
        }
        if (type == StateTreeTypes.StateType.LINKED || type == StateTreeTypes.StateType.LINKED_ASSET) {
            updateParametersFromLinkedSubtree(data, state);
        }
    }

    /**
     * A Linked state pointed at {@code link}'s subtree — Unreal's {@code SetLinkedState} ({@code StateTreeState.cpp:658-673}):
     * no tasks, no asset, entered itself, and its parameters made its subtree's ({@link #updateParametersFromLinkedSubtree}).
     */
    public static void setLinkedState(StateTreeEditorData data, StateTreeEditorState state, StateTreeStateLink link) {
        state.linkedSubtree = link;
        state.tasks.clear();
        state.linkedAsset = null;
        updateParametersFromLinkedSubtree(data, state);
        state.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_ENTER_STATE;
    }

    /**
     * A Linked Asset state pointed at the asset {@code ref} — Unreal's {@code SetLinkedStateAsset}
     * ({@code StateTreeState.cpp:675-690}): no tasks, no subtree, entered itself, and its parameters made the asset's
     * ({@link #updateParametersFromLinkedSubtree}). Another asset not found now is Unreal's null pointer: no parameters —
     * what the last one gave is not this one's.
     */
    public static void setLinkedStateAsset(StateTreeEditorData data, StateTreeEditorState state, @Nullable String ref) {
        boolean another = !Objects.equals(state.linkedAsset, ref);
        state.linkedAsset = ref;
        state.tasks.clear();
        state.linkedSubtree = new StateTreeStateLink();
        if (another && defaultParameters(data, state) == null) {
            state.parameters.clear();
            state.parameterOverrides.clear();
        } else {
            updateParametersFromLinkedSubtree(data, state);
        }
        state.selectionBehavior = StateTreeTypes.SelectionBehavior.TRY_ENTER_STATE;
    }

    /**
     * The parameters a Linked or Linked Asset state's follow — Unreal's {@code GetDefaultParameters}
     * ({@code StateTreeState.cpp:533-553}): its subtree's, its asset's root parameters as compiled now, or none.
     */
    @Nullable
    public static StateTreePropertyBag defaultParameters(StateTreeEditorData data, StateTreeEditorState state) {
        switch (state.type) {
            case LINKED -> {
                StateTreeEditorState subtree = state.linkedSubtree.id == null ? null : data.findState(state.linkedSubtree.id);
                return subtree != null ? subtree.parameters : null;
            }
            case LINKED_ASSET -> {
                StateTree asset = state.linkedAsset == null ? null : data.assets.get(state.linkedAsset);
                return asset != null ? asset.defaultParameters : null;
            }
            default -> {
                return null;
            }
        }
    }

    /**
     * A Linked or Linked Asset state's parameters made the ones it follows again — Unreal's
     * {@code UpdateParametersFromLinkedSubtree} ({@code StateTreeState.cpp:482-493}): their layout and ids, its overridden
     * values kept and the overrides of properties gone dropped; nothing to follow, none at all. ⚠️ A Linked Asset state
     * whose asset is named but not found now keeps what it has: Unreal's pointer is null only once the asset is gone, our
     * reference also finds nothing while the asset is not on this side, does not compile, or is being compiled further up
     * (assets linking each other) — clearing then would lose its overrides (doc 52 §4.19.7).
     */
    public static void updateParametersFromLinkedSubtree(StateTreeEditorData data, StateTreeEditorState state) {
        StateTreePropertyBag defaults = defaultParameters(data, state);
        if (defaults != null) {
            state.parameters.migrateWithOverrides(defaults, state.parameterOverrides);
            state.parameterOverrides.removeIf(id -> state.parameters.entry(id) == null);
        } else if (state.type != StateTreeTypes.StateType.LINKED_ASSET || state.linkedAsset == null) {
            state.parameters.clear();
            state.parameterOverrides.clear();
        }
    }

    /**
     * A Linked or Linked Asset state's parameter given a value of its own, or given back to the one it follows — Unreal's
     * {@code SetParametersPropertyOverridden} ({@code StateTreeState.cpp:495-531}): given back, it takes the followed value
     * again and the binding into exactly it goes (one into a part of it stays, as Unreal's).
     */
    public static void setParametersPropertyOverridden(StateTreeEditorData data, StateTreeEditorState state, UUID id,
                                                       boolean overridden) {
        if (overridden) {
            if (!state.parameterOverrides.contains(id)) {
                state.parameterOverrides.add(id);
            }
            return;
        }
        state.parameterOverrides.remove(id);
        updateParametersFromLinkedSubtree(data, state);
        StateTreePropertyBag.Entry entry = state.parameters.entry(id);
        if (entry != null) {
            PropertyBindingPath target = PropertyBindingPath.parse(state.parametersId, entry.name());
            if (target != null) {
                data.removePropertyBindingExact(target);
            }
        }
    }

    /**
     * A new transition ({@code StateTreeState.cpp:289-316}): when the state completes, to the top state it hangs from —
     * Unreal's {@code GetRootState} (:556-564), which walks past a Subtree state too.
     */
    public static StateTreeEditorTransition addTransition(StateTreeEditorState state) {
        StateTreeEditorTransition transition = new StateTreeEditorTransition();
        transition.trigger = StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED;
        transition.state = StateTreeStateLink.to(state.rootState());
        state.transitions.add(transition);
        return transition;
    }

    /**
     * Whether a leaf state with no transition of its own for a completion {@code trigger} is shown leaving it to its parent
     * rather than going back to the root — Unreal's {@code HasParentTransitionForTrigger}
     * ({@code SStateTreeViewRow.cpp:1809-1820}): the triggers of every ancestor's transitions together, switched off or not,
     * cover all of {@code trigger}.
     */
    public static boolean parentHandles(StateTreeEditorState state, int trigger) {
        int combined = 0;
        for (StateTreeEditorState s = state.parent; s != null; s = s.parent) {
            for (StateTreeEditorTransition transition : s.transitions) {
                combined |= transition.trigger;
            }
        }
        return (combined & trigger) == trigger;
    }

    /** A transition's trigger changed: a completion trigger has no delay ({@code StateTreeState.cpp:275-279}). */
    public static void setTrigger(StateTreeEditorTransition transition, int trigger) {
        transition.trigger = trigger;
        if ((trigger & StateTreeTypes.TransitionTrigger.ON_STATE_COMPLETED) != 0) {
            transition.delayTransition = false;
        }
    }

    // =====================================================================================================================
    // copies — paste and duplicate
    // =====================================================================================================================

    /**
     * What a copy of {@code states} takes along — Unreal's {@code UStateTreeClipboardBindings}: every binding whose target is
     * in them or under them.
     */
    public static List<StateTreeEditorPropertyBinding> bindingsInto(StateTreeEditorData data,
                                                                    Collection<StateTreeEditorState> states) {
        Set<UUID> ids = new java.util.HashSet<>();
        for (StateTreeEditorState state : states) {
            forEachIn(state, s -> {
                for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.ofState(data, s)) {
                    ids.add(struct.id());
                }
            });
        }
        return bindingsIntoIds(data, ids);
    }

    /** The bindings into a property function's inputs, and into its own functions', however deep — in order. */
    public static List<StateTreeEditorPropertyBinding> bindingsIntoFunction(StateTreeEditorData data,
                                                                            StateTreeEditorNode<?> function) {
        Set<UUID> ids = new java.util.HashSet<>();
        ids.add(function.id);
        ids.add(function.nodeId());
        return bindingsIntoIds(data, ids);
    }

    /**
     * A copied function binding and the bindings into its functions' inputs ({@code chain}, the first the function binding)
     * as pasted onto {@code target} — Unreal's Paste Binding ({@code StateTreeBindingExtension.cpp:1236-1258}) of a clipboard
     * whose function nodes got new ids ({@code StateTreeEditorDataClipboardHelpers.cpp:99-181}): each function a copy of its
     * own, its inputs as they were set, the bindings into it moved onto the copy; what they read is left as it was.
     */
    public static List<StateTreeEditorPropertyBinding> pastedFunctionBindings(List<StateTreeEditorPropertyBinding> chain,
                                                                              PropertyBindingPath target) {
        Map<UUID, UUID> map = new HashMap<>();
        List<StateTreeEditorNode<?>> functions = new ArrayList<>(chain.size());
        for (StateTreeEditorPropertyBinding binding : chain) {
            StateTreeEditorNode<?> function = null;
            if (binding.function() != null) {
                function = copyNode(binding.function());
                UUID oldStruct = function.nodeId();
                function.id = remap(map, function.id);
                map.put(oldStruct, function.nodeId());
            }
            functions.add(function);
        }
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            StateTreeEditorPropertyBinding binding = chain.get(i);
            UUID source = binding.sourcePath().structId();
            PropertyBindingPath sourcePath = source != null && map.containsKey(source)
                    ? binding.sourcePath().withStructId(map.get(source)) : binding.sourcePath();
            UUID into = binding.targetPath().structId();
            PropertyBindingPath targetPath = i == 0 ? target : binding.targetPath().withStructId(map.get(into));
            if (i > 0 && (into == null || !map.containsKey(into))) {
                continue;
            }
            out.add(new StateTreeEditorPropertyBinding(sourcePath, targetPath, false, functions.get(i)));
        }
        return out;
    }

    /**
     * The bindings into {@code ids}, in order — and into the functions bound into them, however deep, as Unreal's clipboard
     * takes a copied node's functions' bindings along ({@code StateTreeEditorDataClipboardHelpers.cpp:215-233}).
     */
    private static List<StateTreeEditorPropertyBinding> bindingsIntoIds(StateTreeEditorData data, Set<UUID> ids) {
        boolean grew;
        do {
            grew = false;
            for (StateTreeEditorPropertyBinding binding : data.bindings) {
                StateTreeEditorNode<?> function = binding.function();
                if (function != null && ids.contains(binding.targetPath().structId()) && ids.add(function.id)) {
                    ids.add(function.nodeId());
                    grew = true;
                }
            }
        } while (grew);
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (binding.targetPath().structId() != null && ids.contains(binding.targetPath().structId())) {
                out.add(binding);
            }
        }
        return out;
    }

    /**
     * New ids for copies of states ({@code StateTreeViewModel.cpp:139-205}): each state, its parameters, every node in it and
     * every transition get new ids, the ids derived from them (a node's struct, an event) moving with them; the links among
     * the copies follow — transition targets, linked subtrees, a link a node holds — and links to states outside the copies
     * are left as they were. Of {@code bindings}, those whose target is in the copies come back with both ends moved to the
     * new ids where they were in the copies.
     *
     * <p>Unlike Unreal's, transitions and node structs are mapped too: Unreal leaves a binding from a copied transition's
     * event, or to a copied node's own properties, pointing at the original ({@code StateTreeViewModel.cpp:192-199}).
     */
    public static List<StateTreeEditorPropertyBinding> reidentify(List<StateTreeEditorState> copies,
                                                                  List<StateTreeEditorPropertyBinding> bindings) {
        Map<UUID, UUID> map = new HashMap<>();
        List<StateTreeEditorState> all = new ArrayList<>();
        for (StateTreeEditorState copy : copies) {
            forEachIn(copy, all::add);
        }
        for (StateTreeEditorState state : all) {
            UUID oldEvent = state.eventId();
            state.id = remap(map, state.id);
            map.put(oldEvent, state.eventId());
            state.parametersId = remap(map, state.parametersId);
            for (StateTreeEditorNode<?> node : nodesOf(state)) {
                UUID oldStruct = node.nodeId();
                node.id = remap(map, node.id);
                map.put(oldStruct, node.nodeId());
            }
            for (StateTreeEditorTransition transition : state.transitions) {
                UUID oldTransitionEvent = transition.eventId();
                transition.id = remap(map, transition.id);
                map.put(oldTransitionEvent, transition.eventId());
            }
        }
        for (StateTreeEditorState state : all) {
            relink(state.linkedSubtree, map);
            for (StateTreeEditorTransition transition : state.transitions) {
                relink(transition.state, map);
            }
            for (StateTreeEditorNode<?> node : nodesOf(state)) {
                relinkFields(node.getNode(), map);
                relinkFields(node.instanceData(), map);
                relinkFields(node.executionRuntimeData(), map);
            }
        }
        return remapBindings(map, bindings);
    }

    /** What a copy of transitions takes along: every binding into their events and their conditions. */
    public static List<StateTreeEditorPropertyBinding> bindingsIntoTransitions(StateTreeEditorData data,
                                                                               Collection<StateTreeEditorTransition> transitions) {
        Set<UUID> ids = new java.util.HashSet<>();
        for (StateTreeEditorTransition transition : transitions) {
            ids.add(transition.eventId());
            for (StateTreeEditorNode<?> node : transition.conditions) {
                if (node != null) {
                    ids.add(node.id);
                    ids.add(node.nodeId());
                }
            }
        }
        return bindingsIntoIds(data, ids);
    }

    /**
     * The bindings into the copies, moved onto them ({@link #reidentify}, {@link #reidentifyNodes}): each function bound in
     * them a copy of its own first, with new ids — Unreal's {@code FScopedEditorDataFixer} fixes a binding's function node as
     * it does a copied node ({@code StateTreeEditorDataClipboardHelpers.cpp:171-178}) — so the bindings into its inputs
     * move onto the copy as well, and the original keeps its own.
     */
    private static List<StateTreeEditorPropertyBinding> remapBindings(Map<UUID, UUID> map,
                                                                      List<StateTreeEditorPropertyBinding> bindings) {
        List<StateTreeEditorNode<?>> functions = new ArrayList<>(bindings.size());
        for (StateTreeEditorPropertyBinding binding : bindings) {
            StateTreeEditorNode<?> function = null;
            if (binding.function() != null) {
                function = copyNode(binding.function());
                UUID oldStruct = function.nodeId();
                function.id = remap(map, function.id);
                map.put(oldStruct, function.nodeId());
            }
            functions.add(function);
        }
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (int i = 0; i < bindings.size(); i++) {
            StateTreeEditorPropertyBinding binding = bindings.get(i);
            UUID target = binding.targetPath().structId();
            if (target == null || !map.containsKey(target)) {
                continue;
            }
            UUID source = binding.sourcePath().structId();
            PropertyBindingPath sourcePath = source != null && map.containsKey(source)
                    ? binding.sourcePath().withStructId(map.get(source)) : binding.sourcePath();
            out.add(new StateTreeEditorPropertyBinding(sourcePath, binding.targetPath().withStructId(map.get(target)),
                    binding.output(), functions.get(i)));
        }
        return out;
    }

    /** Paste As Siblings ({@code StateTreeViewModel.cpp:1816-1836}): right after {@code anchor}; a top state's are subtrees. */
    public static void insertAfter(StateTreeEditorData data, StateTreeEditorState anchor, List<StateTreeEditorState> copies) {
        List<StateTreeEditorState> siblings = siblingsOf(data, anchor);
        int index = siblings.indexOf(anchor);
        siblings.addAll(index < 0 ? siblings.size() : index + 1, copies);
        for (StateTreeEditorState copy : copies) {
            copy.parent = anchor.parent;
        }
    }

    /** Paste As Children ({@code StateTreeViewModel.cpp:1838-1851}): after {@code parent}'s children; the parent opened. */
    public static void insertAsChildren(StateTreeEditorState parent, List<StateTreeEditorState> copies) {
        parent.children.addAll(copies);
        for (StateTreeEditorState copy : copies) {
            copy.parent = parent;
        }
        parent.expanded = true;
    }

    // =====================================================================================================================
    // nodes
    // =====================================================================================================================

    /**
     * What the node picker offers for a list of {@code kind} — Unreal's {@code SStateTreeNodeTypePicker} candidates
     * ({@code ue-editor.md} §7.2): the entries of that kind's types the schema allows (every type when there is no schema) —
     * a type itself unless hidden, or the entries it gives instead ({@link StateTreeNodeTypes#entries}).
     */
    public static List<StateTreeNodeTypes.Entry> pickable(@Nullable StateTreeSchema schema, StateTreeNodeTypes.Kind kind) {
        List<StateTreeNodeTypes.Entry> out = new ArrayList<>();
        for (StateTreeNodeTypes.Type type : StateTreeNodeTypes.all(kind)) {
            if (schema == null || schema.isNodeAllowed(type.nodeClass())) {
                out.addAll(StateTreeNodeTypes.entries(type));
            }
        }
        return out;
    }

    /**
     * Unreal's node picker search ({@code SStateTreeNodeTypePicker.cpp:409-455}): the text split at white space, every word
     * in {@code name} — any case; no words matches everything.
     */
    public static boolean searchMatches(String search, String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        for (String word : search.trim().split("\\s+")) {
            if (!word.isEmpty() && !lower.contains(word.toLowerCase(java.util.Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    /** "Add Node" ({@code StateTreeEditorNodeUtils.cpp:657-686}): a new node of {@code entry} at the end. */
    public static StateTreeEditorNode<?> addNode(List<StateTreeEditorNode<?>> list, StateTreeNodeTypes.Entry entry) {
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(entry.create());
        list.add(node);
        return node;
    }

    /**
     * "Replace With" ({@code StateTreeEditorNodeDetails.cpp:2383-2402}, {@code StateTreeEditorNode.cpp:13-31}): the node at
     * {@code index} made anew as {@code entry}, with a new id — only its place in the expression (indent, operand) kept. What
     * was bound into the old one goes at the next validation.
     */
    public static StateTreeEditorNode<?> replaceNode(List<StateTreeEditorNode<?>> list, int index,
                                                     StateTreeNodeTypes.Entry entry) {
        StateTreeEditorNode<?> old = list.get(index);
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(entry.create());
        if (old != null) {
            node.expressionIndent = old.expressionIndent;
            node.expressionOperand = old.expressionOperand;
        }
        list.set(index, node);
        return node;
    }

    /**
     * The brackets around item {@code index} of a condition or consideration list — Unreal's {@code GetOpenParens} /
     * {@code GetCloseParens} ({@code StateTreeEditorNodeDetails.cpp:1355-1440}, {@code SStateTreeViewRow.cpp:1670-1722}): from
     * its depth and the next one's, each the indent plus one but 0 for the first item and after the last — so two conditions
     * read {@code IF (A AND B)}. {@code [open, close]}.
     */
    public static int[] parentheses(List<StateTreeEditorNode<?>> list, int index) {
        int current = index == 0 ? 0 : depth(list, index);
        int next = index + 1 >= list.size() ? 0 : depth(list, index + 1);
        return new int[]{Math.max(0, next - current), Math.max(0, current - next)};
    }

    private static int depth(List<StateTreeEditorNode<?>> list, int index) {
        StateTreeEditorNode<?> node = list.get(index);
        return (node == null ? 0 : node.expressionIndent) + 1;
    }

    /** Indent ± ({@code StateTreeEditorNodeDetails.cpp:1330-1335}): 0 to {@code MaxExpressionIndent − 1}. */
    public static void setIndent(StateTreeEditorNode<?> node, int indent) {
        node.expressionIndent = Math.max(0, Math.min(indent, StateTreeCompiler.MAX_EXPRESSION_INDENT - 1));
    }

    /** Rename ({@code StateTreeEditorNodeDetails.cpp:1839-1896}), the state names' rule: trimmed, and not empty. */
    public static boolean renameNode(StateTreeEditorNode<?> node, String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty() || node.getNode() == null) {
            return false;
        }
        node.getNode().name = trimmed;
        return true;
    }

    /**
     * A copy of a node in memory — its own and its data's fields copied by value — with the same id, for
     * {@link #reidentifyNodes} to give it a new one.
     */
    public static StateTreeEditorNode<?> copyNode(StateTreeEditorNode<?> node) {
        StateTreeEditorNode<?> copy = new StateTreeEditorNode<>(node.id, StateTreeStructs.copy(node.getNode()));
        copy.setInstanceData(StateTreeStructs.copy(node.instanceData()));
        copy.setExecutionRuntimeData(StateTreeStructs.copy(node.executionRuntimeData()));
        copy.expressionIndent = node.expressionIndent;
        copy.expressionOperand = node.expressionOperand;
        return copy;
    }

    /** What a copy of nodes takes along: every binding into them (their data or their own struct). */
    public static List<StateTreeEditorPropertyBinding> bindingsIntoNodes(StateTreeEditorData data,
                                                                        Collection<StateTreeEditorNode<?>> nodes) {
        Set<UUID> ids = new java.util.HashSet<>();
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null) {
                ids.add(node.id);
                ids.add(node.nodeId());
            }
        }
        return bindingsIntoIds(data, ids);
    }

    /**
     * New ids for copies of nodes and transitions — Unreal's {@code FScopedEditorDataFixer}
     * ({@code StateTreeEditorDataClipboardHelpers.cpp:99-181}): each node (its own struct's id with it), each transition (its
     * event's with it) and the transitions' conditions; of {@code bindings}, those into them come back moved, a source among
     * them moved too and one outside left as it was. A state a node or transition links to is left as it was.
     */
    public static List<StateTreeEditorPropertyBinding> reidentifyNodes(List<StateTreeEditorNode<?>> nodes,
                                                                       List<StateTreeEditorTransition> transitions,
                                                                       List<StateTreeEditorPropertyBinding> bindings) {
        Map<UUID, UUID> map = new HashMap<>();
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null) {
                UUID oldStruct = node.nodeId();
                node.id = remap(map, node.id);
                map.put(oldStruct, node.nodeId());
            }
        }
        for (StateTreeEditorTransition transition : transitions) {
            UUID oldEvent = transition.eventId();
            transition.id = remap(map, transition.id);
            map.put(oldEvent, transition.eventId());
            for (StateTreeEditorNode<?> node : transition.conditions) {
                if (node != null) {
                    UUID oldStruct = node.nodeId();
                    node.id = remap(map, node.id);
                    map.put(oldStruct, node.nodeId());
                }
            }
        }
        return remapBindings(map, bindings);
    }

    /**
     * Why a paste is refused — Unreal's toasts ({@code StateTreeEditorDataClipboardHelpers.cpp:293-378}) — and the node it
     * is refused for, when it is one node's fault.
     */
    public record PasteRefusal(Reason reason, @Nullable StateTreeNodeBase node) {
        public enum Reason {
            /** "Clipboard text contains invalid data." — a node that is not whole, or of a type this build does not have. */
            INVALID_DATA,
            /** "This property only accepts nodes of type {0}." */
            WRONG_KIND,
            /** "Node {0} is not supported by {1} schema." */
            NOT_ALLOWED_BY_SCHEMA
        }
    }

    /**
     * Whether what the clipboard holds can be pasted on a node of a list of {@code kind} — Unreal's
     * {@code FClipboardEditorData::ProcessBuffer} with that list's base: every node whole, of that kind and allowed by the
     * schema, and no transitions. Null when nothing is against it — an empty clipboard too, which pastes nothing.
     */
    @Nullable
    public static PasteRefusal canPasteNodes(@Nullable StateTreeSchema schema, StateTreeNodeTypes.Kind kind,
                                             List<StateTreeEditorNode<?>> nodes,
                                             List<StateTreeEditorTransition> transitions) {
        PasteRefusal refusal = checkNodes(schema, kind, false, nodes);
        if (refusal == null && !transitions.isEmpty()) {
            return new PasteRefusal(PasteRefusal.Reason.WRONG_KIND, null);
        }
        return refusal;
    }

    /**
     * {@link #canPasteNodes} for a paste on a transition — the base Unreal's {@code FStateTreeTransition}: no nodes, and the
     * transitions' conditions whole conditions the schema allows.
     */
    @Nullable
    public static PasteRefusal canPasteTransitions(@Nullable StateTreeSchema schema, List<StateTreeEditorNode<?>> nodes,
                                                   List<StateTreeEditorTransition> transitions) {
        PasteRefusal refusal = checkNodes(schema, null, true, nodes);
        return refusal != null ? refusal : checkConditions(schema, transitions);
    }

    /**
     * {@link #canPasteNodes} for Paste As Nodes and Transitions — no base ({@code StateTreeViewModel.cpp:1257-1294}): any
     * whole node the schema allows, the transitions' conditions whole conditions it allows.
     */
    @Nullable
    public static PasteRefusal canPasteIntoStates(@Nullable StateTreeSchema schema, List<StateTreeEditorNode<?>> nodes,
                                                  List<StateTreeEditorTransition> transitions) {
        PasteRefusal refusal = checkNodes(schema, null, false, nodes);
        return refusal != null ? refusal : checkConditions(schema, transitions);
    }

    /** Unreal's {@code ValidateEditorNodes}: each node whole, then of the base ({@code none}: none is), then allowed. */
    @Nullable
    private static PasteRefusal checkNodes(@Nullable StateTreeSchema schema, @Nullable StateTreeNodeTypes.Kind kind,
                                           boolean none, List<StateTreeEditorNode<?>> nodes) {
        for (StateTreeEditorNode<?> copy : nodes) {
            StateTreeNodeBase node = copy == null ? null : copy.getNode();
            if (node == null || node instanceof StateTreeUnknownNode) {
                return new PasteRefusal(PasteRefusal.Reason.INVALID_DATA, node);
            }
            if (none || (kind != null && StateTreeNodeTypes.Kind.of(node.getClass()) != kind)) {
                return new PasteRefusal(PasteRefusal.Reason.WRONG_KIND, node);
            }
            if (schema != null && !schema.isNodeAllowed(node.getClass())) {
                return new PasteRefusal(PasteRefusal.Reason.NOT_ALLOWED_BY_SCHEMA, node);
            }
        }
        return null;
    }

    /** Unreal's {@code ValidateTransitions}: each transition's conditions checked as conditions. */
    @Nullable
    private static PasteRefusal checkConditions(@Nullable StateTreeSchema schema,
                                                List<StateTreeEditorTransition> transitions) {
        for (StateTreeEditorTransition transition : transitions) {
            PasteRefusal refusal = checkNodes(schema, StateTreeNodeTypes.Kind.CONDITION, false, transition.conditions);
            if (refusal != null) {
                return refusal;
            }
        }
        return null;
    }

    /**
     * Paste on a node ({@code StateTreeEditorNodeDetails.cpp:907-1068}): the node at {@code index} overwritten by the first
     * copy, the rest put after it. The copies must have their new ids already ({@link #reidentifyNodes}).
     */
    public static void pasteNodes(List<StateTreeEditorNode<?>> list, int index, List<StateTreeEditorNode<?>> copies) {
        list.set(index, copies.getFirst());
        list.addAll(index + 1, copies.subList(1, copies.size()));
    }

    /** Paste on a transition ({@code StateTreeTransitionDetails.cpp:756-919}): {@link #pasteNodes} for transitions. */
    public static void pasteTransitions(List<StateTreeEditorTransition> list, int index,
                                        List<StateTreeEditorTransition> copies) {
        list.set(index, copies.getFirst());
        list.addAll(index + 1, copies.subList(1, copies.size()));
    }

    /**
     * Where a chip's item sits in its state — Unreal's {@code FStateTreeStateNodeEditorHandle}
     * ({@code StateTreeViewModel.cpp:265-336}): the list it is in and its place, or for the single task neither list.
     */
    public record ItemHandle(StateTreeEditorState state, @Nullable List<StateTreeEditorNode<?>> nodes,
                             @Nullable List<StateTreeEditorTransition> transitions, int index) {

        public boolean isTransition() {
            return transitions != null;
        }

        @Nullable
        public StateTreeEditorNode<?> node() {
            if (transitions != null) {
                return null;
            }
            return nodes == null ? state.singleTask : nodes.get(index);
        }

        @Nullable
        public StateTreeEditorTransition transition() {
            return transitions == null ? null : transitions.get(index);
        }
    }

    /**
     * The item {@code id} of {@code state}, looked for where Unreal's handle looks and in its order: enter conditions, tasks,
     * the single task, considerations, transitions — not a transition's conditions; null when it is in none.
     */
    @Nullable
    public static ItemHandle findItem(StateTreeEditorState state, UUID id) {
        int at = indexOf(state.enterConditions, id);
        if (at >= 0) {
            return new ItemHandle(state, state.enterConditions, null, at);
        }
        at = indexOf(state.tasks, id);
        if (at >= 0) {
            return new ItemHandle(state, state.tasks, null, at);
        }
        if (state.singleTask != null && id.equals(state.singleTask.id)) {
            return new ItemHandle(state, null, null, -1);
        }
        at = indexOf(state.considerations, id);
        if (at >= 0) {
            return new ItemHandle(state, state.considerations, null, at);
        }
        for (int i = 0; i < state.transitions.size(); i++) {
            if (id.equals(state.transitions.get(i).id)) {
                return new ItemHandle(state, null, state.transitions, i);
            }
        }
        return null;
    }

    private static int indexOf(List<StateTreeEditorNode<?>> nodes, UUID id) {
        for (int i = 0; i < nodes.size(); i++) {
            StateTreeEditorNode<?> node = nodes.get(i);
            if (node != null && id.equals(node.id)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Where Alt+click on a transition's chip, or its Navigate, goes — Unreal's {@code GetTransitionToState}
     * ({@code StateTreeViewModel.cpp:915-942}): the state a Goto names, the parent, the next selectable sibling, the parent's
     * next selectable sibling; nothing for None, Succeeded, Failed or a state that is gone.
     */
    @Nullable
    public static StateTreeEditorState navigationTarget(StateTreeEditorData data, StateTreeEditorState owner,
                                                        StateTreeEditorTransition transition) {
        StateTreeEditorState parent = owner.parent();
        return switch (transition.state.linkType) {
            case GOTO_STATE -> transition.state.id == null ? null : data.findState(transition.state.id);
            case PARENT -> parent;
            case NEXT_STATE, NEXT_SELECTABLE_STATE -> owner.nextSelectableSiblingState();
            case NEXT_PARENT, NEXT_SELECTABLE_PARENT -> parent == null ? null : parent.nextSelectableSiblingState();
            case NONE, SUCCEEDED, FAILED -> null;
        };
    }

    /**
     * Duplicate ({@code StateTreeEditorNodeDetails.cpp:2297-2364}): a copy with new ids at the node's place — so above it —
     * and the bindings into the original copied onto it.
     */
    public static StateTreeEditorNode<?> duplicateNode(StateTreeEditorData data, List<StateTreeEditorNode<?>> list,
                                                       int index) {
        StateTreeEditorNode<?> original = list.get(index);
        StateTreeEditorNode<?> copy = copyNode(original);
        List<StateTreeEditorPropertyBinding> moved = reidentifyNodes(List.of(copy), List.of(),
                bindingsIntoNodes(data, List.of(original)));
        list.add(index, copy);
        moved.forEach(data::addPropertyBinding);
        return copy;
    }

    /** The list of {@code state} a node of {@code kind} goes in when moved or pasted onto the state, or null for none. */
    @Nullable
    public static List<StateTreeEditorNode<?>> stateListFor(StateTreeEditorState state, StateTreeNodeTypes.Kind kind) {
        return switch (kind) {
            case CONDITION -> state.enterConditions;
            case CONSIDERATION -> state.considerations;
            case TASK -> state.tasks;
            case EVALUATOR, PROPERTY_FUNCTION -> null;
        };
    }

    /**
     * A node dragged onto another state's row ({@code StateTreeViewModel.cpp:1296-1372}): taken out of where it is and put at
     * the end of the target's tasks, enter conditions or considerations by its kind — the same node, its id and bindings
     * kept. False, nothing moved, onto the state it is in or for a node that has no such list.
     */
    public static boolean moveNode(StateTreeEditorData data, StateTreeEditorNode<?> node, StateTreeEditorState target) {
        StateTreeEditorState from = stateOf(data, node);
        StateTreeNodeTypes.Kind kind = node.getNode() == null ? null : StateTreeNodeTypes.Kind.of(node.getNode().getClass());
        List<StateTreeEditorNode<?>> into = kind == null ? null : stateListFor(target, kind);
        if (from == null || from == target || into == null) {
            return false;
        }
        for (StateTreeEditorNode<?> each : nodesOf(from)) {
            if (each == node) {
                removeNode(from, node);
                into.add(node);
                return true;
            }
        }
        return false;
    }

    /**
     * Paste As Nodes and Transitions ({@code StateTreeViewModel.cpp:1257-1294, 2601-2703}): into each state, copies of the
     * clipboard's conditions (as enter conditions), considerations, tasks and transitions, each state its own copies with
     * new ids; evaluators are left out. {@code copies} makes a fresh copy of what the clipboard holds for each state.
     */
    public static void pasteNodesAndTransitions(StateTreeEditorData data, List<StateTreeEditorState> states,
                                                java.util.function.Supplier<CopiedNodes> copies) {
        for (StateTreeEditorState state : states) {
            CopiedNodes copy = copies.get();
            List<StateTreeEditorNode<?>> nodes = new ArrayList<>();
            for (StateTreeEditorNode<?> node : copy.nodes()) {
                StateTreeNodeTypes.Kind kind = node == null || node.getNode() == null ? null
                        : StateTreeNodeTypes.Kind.of(node.getNode().getClass());
                // a node of no kind — a type this build does not have — has no list to go in
                if (kind != null && stateListFor(state, kind) != null) {
                    nodes.add(node);
                }
            }
            List<StateTreeEditorPropertyBinding> moved = reidentifyNodes(nodes, copy.transitions(), copy.bindings());
            for (StateTreeEditorNode<?> node : nodes) {
                stateListFor(state, StateTreeNodeTypes.Kind.of(node.getNode().getClass())).add(node);
            }
            state.transitions.addAll(copy.transitions());
            moved.forEach(data::addPropertyBinding);
        }
    }

    /** A clipboard's nodes and transitions with the bindings into them, as read — ids not yet new. */
    public record CopiedNodes(List<StateTreeEditorNode<?>> nodes, List<StateTreeEditorTransition> transitions,
                              List<StateTreeEditorPropertyBinding> bindings) {
    }

    /** The state holding {@code node} in one of its lists (its transitions' conditions too), or null. */
    @Nullable
    public static StateTreeEditorState stateOf(StateTreeEditorData data, StateTreeEditorNode<?> node) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        data.forEachState(state -> {
            if (found[0] == null) {
                for (StateTreeEditorNode<?> each : nodesOf(state)) {
                    if (each == node) {
                        found[0] = state;
                        return;
                    }
                }
            }
        });
        return found[0];
    }

    private static void removeNode(StateTreeEditorState state, StateTreeEditorNode<?> node) {
        state.enterConditions.removeIf(each -> each == node);
        state.considerations.removeIf(each -> each == node);
        state.tasks.removeIf(each -> each == node);
        if (state.singleTask == node) {
            state.singleTask = null;
        }
        for (StateTreeEditorTransition transition : state.transitions) {
            transition.conditions.removeIf(each -> each == node);
        }
    }

    // =====================================================================================================================
    // parameters
    // =====================================================================================================================

    /** What Unreal's "+" calls a new property ({@code PropertyBagDetails.cpp:3255-3277}). */
    public static final String NEW_PARAMETER = "NewProperty";

    /** Characters a name may not have — Unreal's {@code MinimalInvalidNameCharacters} ({@code PropertyBag.cpp:1378}). */
    private static final String INVALID_NAME_CHARACTERS = "\"'/.:&!?~\\\n\r\t@#(){}[]<>=;^%$`";
    /** Characters a name loses for {@code _} as it is committed — Unreal's {@code InvalidNameCharacters} (:1379). */
    private static final String SANITIZED_NAME_CHARACTERS = " \"',/.:|&!?~\\\n\r\t@#(){}[]<>=;^%$`+*";

    /**
     * Unreal's "+" on a property bag: a Bool called {@code NewProperty}, else {@code NewProperty_1}, {@code NewProperty_2}…
     * — the names compared as Unreal's {@code FName}s, case not minded — giving up, as Unreal's, after
     * {@code NewProperty_98}. The name added, or null when none was free.
     */
    @Nullable
    public static String addParameter(StateTreePropertyBag bag) {
        String name = NEW_PARAMETER;
        // Unreal's FName number: 2 reads _1; the loop ends at 100 (_99) without trying it
        int number = 1;
        while (nameTaken(bag, name, null) && number < 100) {
            number++;
            name = NEW_PARAMETER + "_" + (number - 1);
        }
        if (number == 100) {
            return null;
        }
        bag.add(name, StateTreePropertyType.of(boolean.class));
        return name;
    }

    /** Why a name is refused — Unreal's {@code OnVerifyTextChanged} ({@code PropertyBagDetails.cpp:1662-1702}). */
    public enum NameRefusal {
        /** "Name is empty". */
        EMPTY,
        /** "Invalid character(s)". */
        INVALID_CHARACTERS,
        /** "Property must have unique name". */
        NOT_UNIQUE
    }

    /** Whether {@code typed} can be the new name of {@code oldName}: null when it can — its own name too. */
    @Nullable
    public static NameRefusal checkParameterName(StateTreePropertyBag bag, String oldName, String typed) {
        if (typed.isEmpty()) {
            return NameRefusal.EMPTY;
        }
        if (!isParameterNameValid(typed)) {
            return NameRefusal.INVALID_CHARACTERS;
        }
        String name = sanitizeParameterName(typed);
        // the same name — Unreal's FName equality, so a change of case alone is no change either
        if (typed.equalsIgnoreCase(oldName) || name.equalsIgnoreCase(oldName)) {
            return null;
        }
        return nameTaken(bag, name, oldName) ? NameRefusal.NOT_UNIQUE : null;
    }

    /**
     * Unreal's {@code IsPropertyNameValid} ({@code PropertyBag.cpp:3505-3513}): not empty, none of the characters a name may
     * not have — what a name read from a file is warned about.
     */
    public static boolean isParameterNameValid(String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            if (INVALID_NAME_CHARACTERS.indexOf(name.charAt(i)) >= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Unreal's {@code SanitizePropertyName} ({@code PropertyBag.cpp:3515-3534}): each of {@code SANITIZED_NAME_CHARACTERS}
     * becomes {@code _}; an empty name becomes {@code Property}.
     */
    public static String sanitizeParameterName(String typed) {
        if (typed.isEmpty()) {
            return "Property";
        }
        StringBuilder out = new StringBuilder(typed.length());
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            out.append(SANITIZED_NAME_CHARACTERS.indexOf(c) >= 0 ? '_' : c);
        }
        return out.toString();
    }

    /** Whether another property than {@code except} has {@code name} — Unreal's {@code FName} equality, case not minded. */
    private static boolean nameTaken(StateTreePropertyBag bag, String name, @Nullable String except) {
        for (StateTreePropertyBag.Entry entry : bag.entries()) {
            if (!entry.name().equals(except) && entry.name().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A property renamed — Unreal's commit of the name ({@code PropertyBagDetails.cpp:1704-1731}): sanitized, and refused as
     * {@link #checkParameterName} says. Its id stays, so do the bindings: every binding path that starts at it — as a source or
     * a target — is renamed with it (Unreal finds them again by the segment's id in {@code UpdateBindings},
     * {@code StateTreeEditorData.cpp:1179-1228}). {@code bagId} is the bag's struct id. False when nothing changed.
     */
    public static boolean renameParameter(StateTreeEditorData data, UUID bagId, StateTreePropertyBag bag, String oldName,
                                          String typed) {
        if (checkParameterName(bag, oldName, typed) != null) {
            return false;
        }
        String name = sanitizeParameterName(typed);
        if (name.equalsIgnoreCase(oldName) || !bag.rename(oldName, name)) {
            return false;
        }
        for (int i = 0; i < data.bindings.size(); i++) {
            StateTreeEditorPropertyBinding binding = data.bindings.get(i);
            PropertyBindingPath source = renamedHead(binding.sourcePath(), bagId, oldName, name);
            PropertyBindingPath target = renamedHead(binding.targetPath(), bagId, oldName, name);
            if (source != binding.sourcePath() || target != binding.targetPath()) {
                data.bindings.set(i, binding.withPaths(source, target));
            }
        }
        return true;
    }

    private static PropertyBindingPath renamedHead(PropertyBindingPath path, UUID bagId, String oldName, String name) {
        if (!bagId.equals(path.structId()) || path.isEmpty() || !path.segments().getFirst().name().equals(oldName)) {
            return path;
        }
        List<PropertyBindingPath.Segment> segments = new ArrayList<>(path.segments());
        PropertyBindingPath.Segment head = segments.getFirst();
        // the parameter's id kept: what the path follows the parameter by
        segments.set(0, head.withNameAndId(name, head.id()));
        return new PropertyBindingPath(path.structId(), segments);
    }

    /**
     * A property's new type — Unreal's "Changed property type" ({@code PropertyBag.cpp:1191-1241}): its value kept for the same
     * type, converted between numbers (a bool counts as one; to a float as a double, else as a whole number) and kept for an
     * object of the new class; anything else the type's default. Its id stays; bindings from it are left for the compiler to
     * refuse, as Unreal's. False when there is no such property.
     */
    public static boolean retypeParameter(StateTreePropertyBag bag, String name, StateTreePropertyType type) {
        StateTreePropertyBag.Entry entry = bag.entry(name);
        if (entry == null) {
            return false;
        }
        return bag.retype(name, type, migrateValue(entry.value(), entry.type(), type));
    }

    /** A value of type {@code from} as type {@code to} would hold it — the migration {@link #retypeParameter} does. */
    @Nullable
    public static Object migrateValue(@Nullable Object value, StateTreePropertyType from, StateTreePropertyType to) {
        if (to.equals(from)) {
            return StateTreeStructs.copyValue(value);
        }
        if (value != null && !from.isContainer() && !to.isContainer()) {
            Class<?> target = StateTreeStructs.box(to.type());
            if (isNumber(from.type()) && isNumber(to.type())) {
                if (target == Double.class || target == Float.class) {
                    double number = value instanceof Boolean b ? (b ? 1 : 0) : ((Number) value).doubleValue();
                    return target == Float.class ? (Object) (float) number : (Object) number;
                }
                long whole = value instanceof Boolean b ? (b ? 1 : 0) : ((Number) value).longValue();
                if (target == Boolean.class) {
                    return whole != 0;
                }
                if (target == Integer.class) {
                    return (int) whole;
                }
                if (target == Short.class) {
                    return (short) whole;
                }
                if (target == Byte.class) {
                    return (byte) whole;
                }
                return whole;
            }
            if (!to.type().isPrimitive() && !isNumber(to.type()) && target.isInstance(value)) {
                return value;
            }
        }
        return to.defaultValue();
    }

    private static boolean isNumber(Class<?> type) {
        Class<?> boxed = StateTreeStructs.box(type);
        return boxed == Boolean.class || boxed == Byte.class || boxed == Short.class || boxed == Integer.class
                || boxed == Long.class || boxed == Float.class || boxed == Double.class;
    }

    // =====================================================================================================================
    // theme colours
    // =====================================================================================================================

    /**
     * What a new theme colour is — Unreal's {@code FStateTreeEditorColor()} ({@code StateTreeEditorTypes.h:49-53, 86}): a new
     * id, no name, grey {@code (0.4, 0.4, 0.4)} linear, which is {@code #AAAAAA}.
     */
    public static final int NEW_COLOR_RGB = 0xAAAAAA;

    /** Unreal's set "+" on the colours: a new colour at the end. */
    public static StateTreeEditorColor addColor(StateTreeEditorData data) {
        StateTreeEditorColor color = new StateTreeEditorColor(UUID.randomUUID(), "", NEW_COLOR_RGB);
        data.colors.add(color);
        StateTreeEditorValidation.fixColors(data);
        return color;
    }

    // =====================================================================================================================
    // helpers
    // =====================================================================================================================

    /** The list {@code state} is in: its parent's children, or the tree's top states. */
    public static List<StateTreeEditorState> siblingsOf(StateTreeEditorData data, StateTreeEditorState state) {
        return state.parent == null ? data.subTrees : state.parent.children;
    }

    /** Every editor node a state holds: enter conditions, considerations, tasks, its single task, transition conditions. */
    public static List<StateTreeEditorNode<?>> nodesOf(StateTreeEditorState state) {
        List<StateTreeEditorNode<?>> out = new ArrayList<>();
        addAll(out, state.enterConditions);
        addAll(out, state.considerations);
        addAll(out, state.tasks);
        if (state.singleTask != null) {
            out.add(state.singleTask);
        }
        for (StateTreeEditorTransition transition : state.transitions) {
            addAll(out, transition.conditions);
        }
        return out;
    }

    private static void addAll(List<StateTreeEditorNode<?>> out, List<StateTreeEditorNode<?>> nodes) {
        for (StateTreeEditorNode<?> node : nodes) {
            if (node != null) {
                out.add(node);
            }
        }
    }

    /** {@code state} and every state under it, depth first. */
    public static void forEachIn(StateTreeEditorState state, java.util.function.Consumer<StateTreeEditorState> visitor) {
        visitor.accept(state);
        for (StateTreeEditorState child : state.children) {
            if (child != null) {
                forEachIn(child, visitor);
            }
        }
    }

    private static UUID remap(Map<UUID, UUID> map, UUID old) {
        UUID fresh = UUID.randomUUID();
        map.put(old, fresh);
        return fresh;
    }

    private static void relink(@Nullable StateTreeStateLink link, Map<UUID, UUID> map) {
        if (link != null && link.linkType == TransitionType.GOTO_STATE && link.id != null && map.containsKey(link.id)) {
            link.id = map.get(link.id);
        }
    }

    /**
     * The links a node keeps — a task that says where to go — anywhere in its own fields, its data's or its run-time data's:
     * Unreal's {@code CollectStateLinks} ({@code StateTreeViewModel.cpp:126-158}) walks every property down, through structs,
     * arrays, sets and maps; a reference to another object is not walked into.
     */
    private static void relinkFields(@Nullable Object holder, Map<UUID, UUID> map) {
        if (holder instanceof StateTreePropertyBag) {
            relinkValue(holder, map);
        } else if (holder != null) {
            relinkFieldsOf(holder, map);
        }
    }

    private static void relinkFieldsOf(Object holder, Map<UUID, UUID> map) {
        for (Field field : StateTreeStructs.fields(holder.getClass())) {
            try {
                relinkValue(field.get(holder), map);
            } catch (IllegalAccessException ignored) {
                // fields() hands out only fields it could open
            }
        }
    }

    private static void relinkValue(@Nullable Object value, Map<UUID, UUID> map) {
        if (value == null) {
            return;
        }
        if (value instanceof StateTreeStateLink link) {
            relink(link, map);
        } else if (value instanceof Map<?, ?> values) {
            for (Object element : values.values()) {
                relinkValue(element, map);
            }
        } else if (value instanceof Collection<?> elements) {
            for (Object element : elements) {
                relinkValue(element, map);
            }
        } else if (value instanceof Object[] elements) {
            for (Object element : elements) {
                relinkValue(element, map);
            }
        } else if (value instanceof StateTreePropertyBag bag) {
            // a graph node's properties, as Unreal's CollectStateLinks walks a Blueprint node's object
            // (StateTreeViewModel.cpp:125-157)
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                relinkValue(entry.value(), map);
            }
        } else if (StateTreeStructs.isStruct(value.getClass())) {
            relinkFieldsOf(value, map);
        }
    }

    private static boolean hasAncestorIn(StateTreeEditorState state, Set<StateTreeEditorState> among) {
        for (StateTreeEditorState s = state.parent; s != null; s = s.parent) {
            if (among.contains(s)) {
                return true;
            }
        }
        return false;
    }

    private static Set<StateTreeEditorState> identitySet(Collection<StateTreeEditorState> states) {
        Set<StateTreeEditorState> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(states);
        return set;
    }
}
