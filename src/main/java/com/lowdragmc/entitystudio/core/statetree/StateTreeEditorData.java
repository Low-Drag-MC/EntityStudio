package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TasksCompletion;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * <b>A tree as edited</b> — Unreal's {@code UStateTreeEditorData} ({@code StateTreeEditorData.h:393-446}): the schema, the top
 * states ("subtrees"), the global evaluators and tasks, the root parameters and the bindings. {@link StateTreeCompiler} turns
 * it into a {@link StateTree}.
 */
public final class StateTreeEditorData {

    public StateTreeSchema schema = StateTreeSchema.DEFAULT;
    public final List<StateTreeEditorState> subTrees = new ArrayList<>();
    public final List<StateTreeEditorNode<?>> evaluators = new ArrayList<>();
    public final List<StateTreeEditorNode<?>> globalTasks = new ArrayList<>();
    /** Unreal's {@code GlobalTasksCompletion}. */
    public TasksCompletion globalTasksCompletion = TasksCompletion.ANY;
    public final StateTreePropertyBag rootParameters = new StateTreePropertyBag();
    /** What bindings to the root parameters name. */
    public UUID rootParametersId = UUID.randomUUID();
    /** The bindings, in the order added ({@link #addPropertyBinding(StateTreeEditorPropertyBinding)}). */
    public final List<StateTreeEditorPropertyBinding> bindings = new ArrayList<>();
    /**
     * The theme colours states are drawn in — Unreal's {@code Colors} ({@code StateTreeEditorData.h:431-433}); an emptied
     * theme gets the default one back ({@link StateTreeEditorValidation#fixColors}).
     */
    public final List<StateTreeEditorColor> colors = new ArrayList<>(List.of(StateTreeEditorColor.defaultColor()));
    /**
     * The reference of the asset this tree is, or null for one no asset holds — what a Linked Asset state of it naming the same
     * reference links: itself (Unreal's {@code LinkedAsset == StateTree}). Set by whoever loads it; not saved.
     */
    @Nullable
    public String ref;
    /** Where the trees its Linked Asset states name are found ({@link StateTreeAssets}); set by whoever loads it, not saved. */
    public StateTreeAssets assets = StateTreeAssets.NONE;

    /** The colour {@code state} is drawn in, {@code 0xRRGGBB}: its theme colour, or the default one when that is gone. */
    public int colorOf(StateTreeEditorState state) {
        StateTreeEditorColor fallback = null;
        for (StateTreeEditorColor color : colors) {
            if (color.id.equals(state.colorRef)) {
                return color.rgb;
            }
            if (color.id.equals(StateTreeEditorColor.DEFAULT_ID)) {
                fallback = color;
            }
        }
        return fallback == null ? StateTreeEditorColor.DEFAULT_RGB : fallback.rgb;
    }

    /** Unreal's {@code AddSubTree}: a new top state. */
    public StateTreeEditorState addSubTree(String name) {
        return addSubTree(name, StateType.STATE);
    }

    public StateTreeEditorState addSubTree(String name, StateType stateType) {
        StateTreeEditorState state = new StateTreeEditorState(name);
        state.type = stateType;
        subTrees.add(state);
        return state;
    }

    /** Unreal's {@code AddRootState}: a top state named Root. */
    public StateTreeEditorState addRootState() {
        return addSubTree("Root");
    }

    public <T extends StateTreeEvaluatorBase> StateTreeEditorNode<T> addEvaluator(T evaluator) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(evaluator);
        evaluators.add(node);
        return node;
    }

    public <T extends StateTreeTaskBase> StateTreeEditorNode<T> addGlobalTask(T task) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(task);
        globalTasks.add(node);
        return node;
    }

    /** Unreal's {@code AddPropertyBinding}: a binding replaces one with the same target. */
    public void addPropertyBinding(PropertyBindingPath source, PropertyBindingPath target) {
        addPropertyBinding(new StateTreeEditorPropertyBinding(source, target, false));
    }

    /**
     * A binding: an input one replaces any with the same target ({@code PropertyBindingBindingCollection.cpp:45-53}); an output
     * one is only added — one Output may be copied out to several places ({@code AddOutputBinding},
     * {@code StateTreeEditorPropertyBindings.cpp:48-60}).
     */
    public void addPropertyBinding(StateTreeEditorPropertyBinding binding) {
        if (!binding.output()) {
            bindings.removeIf(existing -> existing.targetPath().equals(binding.targetPath()));
        }
        bindings.add(binding);
    }

    /**
     * Unreal's {@code AddFunctionBinding} ({@code StateTreeEditorPropertyBindings.cpp:23-46}): {@code function} bound in place
     * of where {@code target} is bound from — a binding to {@code target} itself replaced — the binding's source the path
     * {@code sourceSegments} in the function's data. What was bound into a function it replaces goes at the next validation.
     *
     * @return the function's node, to set and bind its inputs on
     */
    public <T extends StateTreePropertyFunctionBase> StateTreeEditorNode<T> addFunctionBinding(
            T function, List<PropertyBindingPath.Segment> sourceSegments, PropertyBindingPath target) {
        StateTreeEditorNode<T> node = new StateTreeEditorNode<>(function);
        bindings.removeIf(existing -> existing.targetPath().equals(target));
        bindings.add(new StateTreeEditorPropertyBinding(new PropertyBindingPath(node.id, sourceSegments), target, false,
                node));
        return node;
    }

    /**
     * {@link #addFunctionBinding(StateTreePropertyFunctionBase, List, PropertyBindingPath)} from the function's one Output
     * ({@link StateTreePropertyFunctionBase#singleOutput}).
     *
     * @throws IllegalArgumentException when its data has no single Output
     */
    public <T extends StateTreePropertyFunctionBase> StateTreeEditorNode<T> addFunctionBinding(T function,
                                                                                            PropertyBindingPath target) {
        java.lang.reflect.Field output = StateTreePropertyFunctionBase.singleOutput(function.getInstanceDataType());
        if (output == null) {
            throw new IllegalArgumentException(function.getClass().getName() + " has no single Output to bind from");
        }
        return addFunctionBinding(function, List.of(new PropertyBindingPath.Segment(output.getName(), -1)), target);
    }

    /** {@link #addFunctionBinding(StateTreePropertyFunctionBase, PropertyBindingPath)} into {@code targetPath} of a node. */
    public <T extends StateTreePropertyFunctionBase> StateTreeEditorNode<T> addFunctionBinding(
            T function, StateTreeEditorNode<?> target, String targetPath) {
        PropertyBindingPath path = PropertyBindingPath.parse(target.id, targetPath);
        if (path == null) {
            throw new IllegalArgumentException("not a property path: " + targetPath);
        }
        return addFunctionBinding(function, path);
    }

    /** Unreal's {@code AddPropertyBinding(SourceNode, "Path", TargetNode, "Path")}; false when a path does not parse. */
    public boolean addPropertyBinding(StateTreeEditorNode<?> source, String sourcePath, StateTreeEditorNode<?> target,
                                      String targetPath) {
        return addPropertyBinding(source.id, sourcePath, target.id, targetPath);
    }

    /** A binding between two structs named by their ids; false when a path does not parse. */
    public boolean addPropertyBinding(UUID sourceId, String sourcePath, UUID targetId, String targetPath) {
        PropertyBindingPath source = PropertyBindingPath.parse(sourceId, sourcePath);
        PropertyBindingPath target = PropertyBindingPath.parse(targetId, targetPath);
        if (source == null || target == null) {
            return false;
        }
        addPropertyBinding(source, target);
        return true;
    }

    /**
     * Unreal's {@code RemovePropertyBinding} with {@code ESearchMode::Includes}: every binding whose target is {@code target}
     * or under it — an element's under its array ({@link PropertyBindingPath#includes}).
     */
    public void removePropertyBinding(PropertyBindingPath target) {
        bindings.removeIf(existing -> existing.targetPath().includes(target));
    }

    /** Unreal's {@code RemovePropertyBinding} with {@code ESearchMode::Exact}: the bindings whose target is {@code target}. */
    public void removePropertyBindingExact(PropertyBindingPath target) {
        bindings.removeIf(existing -> existing.targetPath().equals(target));
    }

    /**
     * Unreal's {@code ReparentStates}: every state's parent set from the children lists — what a tree read from a file or
     * pasted needs before anything walks up it.
     */
    public void reparentStates() {
        for (StateTreeEditorState subTree : subTrees) {
            if (subTree != null) {
                subTree.parent = null;
                reparent(subTree);
            }
        }
    }

    private static void reparent(StateTreeEditorState state) {
        for (StateTreeEditorState child : state.children) {
            if (child != null) {
                child.parent = state;
                reparent(child);
            }
        }
    }

    /** Every state, depth first. */
    public void forEachState(Consumer<StateTreeEditorState> visitor) {
        for (StateTreeEditorState subTree : subTrees) {
            visit(subTree, visitor);
        }
    }

    private static void visit(@Nullable StateTreeEditorState state, Consumer<StateTreeEditorState> visitor) {
        if (state == null) {
            return;
        }
        visitor.accept(state);
        for (StateTreeEditorState child : state.children) {
            visit(child, visitor);
        }
    }

    /** The state with this id, or null — Unreal's {@code GetStateByID}. */
    @Nullable
    public StateTreeEditorState findState(UUID id) {
        StateTreeEditorState[] found = new StateTreeEditorState[1];
        forEachState(state -> {
            if (found[0] == null && state.id.equals(id)) {
                found[0] = state;
            }
        });
        return found[0];
    }
}
