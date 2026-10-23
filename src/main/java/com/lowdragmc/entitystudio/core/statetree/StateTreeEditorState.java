package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>A state as edited</b> — Unreal's {@code UStateTreeState} ({@code StateTreeState.h:262-517}), fields and defaults kept.
 */
public final class StateTreeEditorState {

    public String name;
    public String description = "";
    public GameplayTag tag = GameplayTag.NONE;
    public StateType type = StateType.STATE;
    public SelectionBehavior selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;
    public TasksCompletion tasksCompletion = TasksCompletion.ANY;
    /** A Linked state's subtree (a {@link StateType#SUBTREE} state of the same tree). */
    public StateTreeStateLink linkedSubtree = new StateTreeStateLink();
    /**
     * A Linked Asset state's tree, by its asset's reference — found through the tree's {@link StateTreeEditorData#assets}
     * when it is compiled and each time the state is entered (Unreal's {@code LinkedAsset}, a live pointer to the asset).
     */
    @Nullable
    public String linkedAsset;
    public float customTickRate;
    public boolean hasCustomTickRate;
    /** Copy the parameters' bindings every tick, not only when selected ({@code StateTreeState.cpp:20}: off by default). */
    public boolean copyParameterBindingsOnTick;
    public final StateTreePropertyBag parameters = new StateTreePropertyBag();
    /**
     * Of a Linked or Linked Asset state's parameters — which follow its subtree's or its asset's — the ones given a value of
     * its own, by id: Unreal's {@code FStateTreeStateParameters::PropertyOverrides} ({@code StateTreeState.h:211-237}).
     */
    public final List<UUID> parameterOverrides = new ArrayList<>();
    /** What bindings to the parameters name. */
    public UUID parametersId = UUID.randomUUID();
    public boolean checkPrerequisitesWhenActivatingChildDirectly = true;
    public boolean hasRequiredEventToEnter;
    public final StateTreeEditorEventDesc requiredEventToEnter = new StateTreeEditorEventDesc();
    public float weight = 1.0f;
    public final List<StateTreeEditorNode<?>> enterConditions = new ArrayList<>();
    public final List<StateTreeEditorNode<?>> tasks = new ArrayList<>();
    public final List<StateTreeEditorNode<?>> considerations = new ArrayList<>();
    /** The one task of a schema that allows only one — used when {@link #tasks} is empty. */
    @Nullable
    public StateTreeEditorNode<?> singleTask;
    public final List<StateTreeEditorTransition> transitions = new ArrayList<>();
    public final List<StateTreeEditorState> children = new ArrayList<>();
    public UUID id = UUID.randomUUID();
    public boolean enabled = true;
    /**
     * The theme colour it is drawn in — Unreal's {@code ColorRef}: the id of one of {@link StateTreeEditorData#colors}, the
     * default colour's when that one is gone.
     */
    public UUID colorRef = StateTreeEditorColor.DEFAULT_ID;
    /**
     * Whether the editor shows its children — Unreal's {@code bExpanded}: kept with the tree, but no edit (Unreal leaves it
     * out of the asset's hash, {@code StateTreeState.h:502-503}).
     */
    public boolean expanded = true;
    @Nullable
    StateTreeEditorState parent;

    public StateTreeEditorState(String name) {
        this.name = name;
    }

    /** This state's transition with {@code id}, or null. */
    @Nullable
    public StateTreeEditorTransition findTransition(UUID id) {
        for (StateTreeEditorTransition transition : transitions) {
            if (transition.id.equals(id)) {
                return transition;
            }
        }
        return null;
    }

    @Nullable
    public StateTreeEditorState parent() {
        return parent;
    }

    /** What a binding to the event this state was entered with names — Unreal's {@code GetEventID}. */
    public UUID eventId() {
        return StateTreeEditorNode.combine(id, "Event");
    }

    public StateTreeEditorState addChildState(String childName) {
        return addChildState(childName, StateType.STATE);
    }

    /** Unreal's {@code AddChildState}. */
    public StateTreeEditorState addChildState(String childName, StateType stateType) {
        StateTreeEditorState child = new StateTreeEditorState(childName);
        child.parent = this;
        child.type = stateType;
        children.add(child);
        return child;
    }

    public <T extends StateTreeConditionBase> StateTreeEditorNode<T> addEnterCondition(T condition) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(condition);
        enterConditions.add(node);
        return node;
    }

    public <T extends StateTreeConsiderationBase> StateTreeEditorNode<T> addConsideration(T consideration) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(consideration);
        considerations.add(node);
        return node;
    }

    public <T extends StateTreeTaskBase> StateTreeEditorNode<T> addTask(T task) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(task);
        tasks.add(node);
        return node;
    }

    /** Unreal's {@code AddTransition}: to {@code target} when given, else of the kind {@code type}. */
    public StateTreeEditorTransition addTransition(int trigger, TransitionType type, @Nullable StateTreeEditorState target) {
        StateTreeEditorTransition transition = new StateTreeEditorTransition(trigger, type, target);
        transitions.add(transition);
        return transition;
    }

    public StateTreeEditorTransition addTransition(int trigger, TransitionType type) {
        return addTransition(trigger, type, null);
    }

    /** Unreal's {@code AddTransition} with an event tag. */
    public StateTreeEditorTransition addTransition(int trigger, GameplayTag eventTag, TransitionType type,
                                                   @Nullable StateTreeEditorState target) {
        StateTreeEditorTransition transition = addTransition(trigger, type, target);
        transition.requiredEvent.tag = eventTag == null ? GameplayTag.NONE : eventTag;
        return transition;
    }

    /** The top state of its tree — Unreal's {@code GetRootState}. */
    public StateTreeEditorState rootState() {
        StateTreeEditorState root = this;
        while (root.parent != null) {
            root = root.parent;
        }
        return root;
    }

    /** The first later sibling that is enabled and selectable — Unreal's {@code GetNextSelectableSiblingState}. */
    @Nullable
    public StateTreeEditorState nextSelectableSiblingState() {
        if (parent == null) {
            return null;
        }
        int start = parent.children.indexOf(this);
        if (start < 0) {
            return null;
        }
        for (int i = start + 1; i < parent.children.size(); i++) {
            StateTreeEditorState sibling = parent.children.get(i);
            if (sibling != null && sibling.selectionBehavior != SelectionBehavior.NONE && sibling.enabled) {
                return sibling;
            }
        }
        return null;
    }

    /** {@code Root/Child/Leaf} — Unreal's {@code GetPath}. */
    public String path() {
        StringBuilder path = new StringBuilder();
        List<StateTreeEditorState> chain = new ArrayList<>();
        for (StateTreeEditorState state = this; state != null; state = state.parent) {
            chain.add(0, state);
        }
        for (StateTreeEditorState state : chain) {
            if (!path.isEmpty()) {
                path.append('/');
            }
            path.append(state.name);
        }
        return path.toString();
    }

    @Override
    public String toString() {
        return name;
    }
}
