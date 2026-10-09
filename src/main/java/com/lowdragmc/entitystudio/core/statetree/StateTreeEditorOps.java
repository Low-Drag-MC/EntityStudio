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
import java.util.Set;
import java.util.UUID;

/**
 * <b>What the editor does to a tree's states</b> — Unreal's {@code UStateTreeViewModel} state edits
 * ({@code StateTreeViewModel.cpp}), as operations on the edited data alone: the editor wraps each in one undo step and runs
 * {@link StateTreeEditorValidation} after it. Unreal's rules for where a state goes are kept, and so is what is not done: a
 * delete rewrites nothing that pointed at the deleted states (a transition to one keeps its id and says it cannot be found).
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
     * Unreal's "+ Add State" ({@code StateTreeView.cpp:752-783}, {@code StateTreeViewModel.cpp:1622-1687}): with a top state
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
     * ({@code StateTreeState.h:419-428}): a state that tries its children in order, completed by any task.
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
     * Delete ({@code StateTreeViewModel.cpp:1734-1788}): the top-most of {@code states}, with everything under them. Nothing that
     * pointed at them is touched — {@link StateTreeEditorValidation} drops the bindings into what went, and a transition to a
     * state that went keeps its id, shown as one that cannot be found.
     */
    public static void deleteStates(StateTreeEditorData data, Collection<StateTreeEditorState> states) {
        for (StateTreeEditorState state : topMost(states)) {
            siblingsOf(data, state).remove(state);
            state.parent = null;
        }
    }

    /**
     * Move ({@code StateTreeViewModel.cpp:2437-2570}): the top-most of {@code states}, in their order, before, into (as the first
     * children) or after {@code target}; before or after a top state, they become top-level subtrees. Their ids stay, so
     * transitions and bindings stay valid. Refused — nothing moved — when {@code target} is one of them or under one.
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
     * A state's Type changed ({@code StateTreeState.cpp:200-224}): a Group has no tasks; a Linked or Linked Asset state is
     * entered itself and has no tasks; only a Linked state keeps a subtree link, only a Linked Asset one an asset. The single
     * task is left as it is, as Unreal leaves it.
     */
    public static void setType(StateTreeEditorState state, StateTreeTypes.StateType type) {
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
                for (StateTreeEditorStructs.Struct struct : StateTreeEditorStructs.ofState(s)) {
                    ids.add(struct.id());
                }
            });
        }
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
     * <p>⚠️ Unlike Unreal's, transitions and node structs are mapped too: Unreal leaves a binding from a copied transition's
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
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (binding.targetPath().structId() != null && ids.contains(binding.targetPath().structId())) {
                out.add(binding);
            }
        }
        return out;
    }

    /**
     * New ids for copies of transitions — Unreal's {@code FScopedEditorDataFixer}
     * ({@code StateTreeEditorDataClipboardHelpers.cpp:99-181}): each transition, its event and its conditions; of
     * {@code bindings}, those into them come back moved, a source inside them moved too and one outside left as it was.
     */
    public static List<StateTreeEditorPropertyBinding> reidentifyTransitions(List<StateTreeEditorTransition> copies,
                                                                             List<StateTreeEditorPropertyBinding> bindings) {
        Map<UUID, UUID> map = new HashMap<>();
        for (StateTreeEditorTransition transition : copies) {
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

    private static List<StateTreeEditorPropertyBinding> remapBindings(Map<UUID, UUID> map,
                                                                      List<StateTreeEditorPropertyBinding> bindings) {
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : bindings) {
            UUID target = binding.targetPath().structId();
            if (target == null || !map.containsKey(target)) {
                continue;
            }
            UUID source = binding.sourcePath().structId();
            PropertyBindingPath sourcePath = source != null && map.containsKey(source)
                    ? binding.sourcePath().withStructId(map.get(source)) : binding.sourcePath();
            out.add(new StateTreeEditorPropertyBinding(sourcePath, binding.targetPath().withStructId(map.get(target)),
                    binding.output()));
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
        if (holder != null) {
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
        } else if (StateTreeStructs.isStruct(value.getClass()) && !(value instanceof StateTreePropertyBag)) {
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
